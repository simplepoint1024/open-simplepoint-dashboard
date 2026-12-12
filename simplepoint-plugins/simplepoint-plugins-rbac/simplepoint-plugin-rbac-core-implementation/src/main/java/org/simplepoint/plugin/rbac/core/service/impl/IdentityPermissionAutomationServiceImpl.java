package org.simplepoint.plugin.rbac.core.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.core.security.ServiceClientIdentity;
import org.simplepoint.plugin.auditing.logging.api.pojo.command.ResourceGrantLogRecordCommand;
import org.simplepoint.plugin.auditing.logging.api.service.ResourceGrantLogRemoteService;
import org.simplepoint.plugin.rbac.core.api.pojo.command.PermissionAutomationCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.PermissionAutomationCandidate;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.PermissionAutomationResult;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.PermissionAutomationRoleSummary;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.PermissionAutomationValidation;
import org.simplepoint.plugin.rbac.core.api.service.IdentityPermissionAutomationPort;
import org.simplepoint.plugin.rbac.core.entity.PermissionAutomationLedgerEntity;
import org.simplepoint.plugin.rbac.core.service.configuration.IdentityPermissionAutomationProperties;
import org.simplepoint.plugin.rbac.tenant.api.constants.BuiltInTenantCodes;
import org.simplepoint.plugin.rbac.tenant.api.entity.Tenant;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantType;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantUserRelevance;
import org.simplepoint.plugin.rbac.tenant.api.service.ResourceAuthorizationVersionService;
import org.simplepoint.remoting.RemoteProvider;
import org.simplepoint.security.entity.Role;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.entity.UserRoleRelevance;
import org.simplepoint.security.identity.UserDisplayName;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Identity-owned, idempotent executor for tenant-scoped membership and role automation.
 *
 * <p>Enforces five layers of protection: trusted OAuth2 service caller allowlist, active
 * organization-tenant boundary, anti-escalation role guardrails, deterministic idempotency ledger
 * with payload fingerprint verification, and immediate authorization-version invalidation plus
 * grant audit logging.
 */
@Slf4j
@Service
@RemoteProvider
public class IdentityPermissionAutomationServiceImpl implements IdentityPermissionAutomationPort {

  private static final int MAX_ROLE_BATCH = 50;
  private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};
  private static final Pattern DEFAULT_APP_CALLER =
      Pattern.compile(
          "^(?:app-form|simplepoint-service-app|simplepoint-module-app-form(?:-deployment-[0-9a-f]{32})?)$");

  /** Authorities that automated business flows may never grant or revoke under any policy. */
  public static final Set<String> ALWAYS_BLOCKED_AUTHORITIES =
      Set.of("ROLE_Administrator", "ROLE_SUPER_ADMIN", BuiltInTenantCodes.OWNER_ROLE_AUTHORITY);

  /** Authorities blocked by default unless explicitly permitted by an elevated tenant policy. */
  public static final Set<String> PROTECTED_ADMIN_AUTHORITIES =
      Set.of(
          "ROLE_Administrator",
          "ROLE_SUPER_ADMIN",
          BuiltInTenantCodes.OWNER_ROLE_AUTHORITY,
          BuiltInTenantCodes.ADMIN_ROLE_AUTHORITY);

  private final EntityManager em;
  private final ResourceAuthorizationVersionService authorizationVersions;
  private final ResourceGrantLogRemoteService grantLogService;
  private final IdentityPermissionAutomationProperties properties;
  private final ObjectMapper json;

  /** Creates the permission automation service bound to identity storage and audit services. */
  @Autowired
  public IdentityPermissionAutomationServiceImpl(
      final EntityManager em,
      final ResourceAuthorizationVersionService authorizationVersions,
      @Autowired(required = false) final ResourceGrantLogRemoteService grantLogService,
      final IdentityPermissionAutomationProperties properties) {
    this.em = em;
    this.authorizationVersions = authorizationVersions;
    this.grantLogService = grantLogService;
    this.properties =
        properties == null ? new IdentityPermissionAutomationProperties() : properties;
    this.json = new ObjectMapper();
  }

  /** Returns true if a role carries platform or built-in tenant admin authority. */
  public static boolean isProtectedAdminRole(final Role role) {
    if (role == null) {
      return true;
    }
    if (role.getTenantId() == null || role.getTenantId().isBlank()) {
      return true;
    }
    String authority = role.getAuthority();
    return authority != null && PROTECTED_ADMIN_AUTHORITIES.contains(authority.trim());
  }

  /** Returns true if a role must never be modified by automation regardless of flags. */
  public static boolean isAlwaysBlockedRole(final Role role) {
    if (role == null) {
      return true;
    }
    if (role.getTenantId() == null || role.getTenantId().isBlank()) {
      return true;
    }
    String authority = role.getAuthority();
    return authority != null && ALWAYS_BLOCKED_AUTHORITIES.contains(authority.trim());
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public PermissionAutomationResult execute(final PermissionAutomationCommand command) {
    requireTrustedCaller();
    if (command == null) {
      throw new IllegalArgumentException("Permission automation command is required");
    }
    Tenant tenant = requireOrganizationTenant(command.tenantId(), true);
    String fingerprint = fingerprint(command);
    PermissionAutomationLedgerEntity existing =
        em.find(PermissionAutomationLedgerEntity.class, command.operationId());
    if (existing != null) {
      if (!Objects.equals(existing.getTenantId(), command.tenantId())
          || !Objects.equals(existing.getRequestFingerprint(), fingerprint)) {
        throw new IllegalArgumentException(
            "Operation ID was already committed with a different permission automation payload");
      }
      return toResult(existing, "REPLAYED");
    }

    User user = requireActiveUser(command.targetUserId());
    boolean isOwner = Objects.equals(user.getId(), tenant.getOwnerId());
    boolean isSuperAdmin = Boolean.TRUE.equals(user.getSuperAdmin());
    TenantUserRelevance membership = findAnyMembership(tenant.getId(), user.getId());
    boolean activeMember =
        membership != null
            && membership.getDeletedAt() == null
            && !Boolean.FALSE.equals(membership.getEnabled());

    List<Role> currentRoleEntities = loadUserTenantRoles(tenant.getId(), user.getId());
    List<String> beforeRoleIds = currentRoleEntities.stream().map(Role::getId).toList();
    Set<String> currentRoleSet = new LinkedHashSet<>(beforeRoleIds);

    boolean membershipCreated = false;
    boolean membershipRemoved = false;
    boolean organizationUpdated = false;
    String finalOrganizationId = activeMember ? membership.getOrgId() : null;
    List<String> grantedRoleIds = new ArrayList<>();
    List<String> revokedRoleIds = new ArrayList<>();

    switch (command.operation()) {
      case GRANT_ROLES -> {
        final var grantRoles =
            requireValidTenantRoles(
                tenant.getId(), command.grantRoleIds(), command.allowProtectedAdminRoles());
        MembershipOutcome outcome =
            ensureMembershipIfNeeded(
                tenant, user, isOwner, membership, activeMember, command.ensureTenantMembership(),
                command.organizationId());
        membershipCreated = outcome.created();
        organizationUpdated = outcome.orgUpdated();
        finalOrganizationId = outcome.orgId();
        grantedRoleIds = applyGrants(tenant.getId(), user.getId(), grantRoles, currentRoleSet);
      }
      case REVOKE_ROLES -> {
        var revokeRoles =
            requireValidTenantRoles(
                tenant.getId(), command.revokeRoleIds(), command.allowProtectedAdminRoles());
        if (activeMember || isOwner) {
          revokedRoleIds = applyRevokes(tenant.getId(), user.getId(), revokeRoles, currentRoleSet);
        }
      }
      case REPLACE_ROLES -> {
        final var grantRoles =
            requireValidTenantRoles(
                tenant.getId(), command.grantRoleIds(), command.allowProtectedAdminRoles());
        final var revokeRoles =
            requireValidTenantRoles(
                tenant.getId(), command.revokeRoleIds(), command.allowProtectedAdminRoles());
        MembershipOutcome outcome =
            ensureMembershipIfNeeded(
                tenant, user, isOwner, membership, activeMember, command.ensureTenantMembership(),
                command.organizationId());
        membershipCreated = outcome.created();
        organizationUpdated = outcome.orgUpdated();
        finalOrganizationId = outcome.orgId();
        Set<String> keepIds =
            grantRoles.stream().map(Role::getId).collect(java.util.stream.Collectors.toSet());
        List<Role> netRevokes =
            revokeRoles.stream().filter(role -> !keepIds.contains(role.getId())).toList();
        revokedRoleIds = applyRevokes(tenant.getId(), user.getId(), netRevokes, currentRoleSet);
        grantedRoleIds = applyGrants(tenant.getId(), user.getId(), grantRoles, currentRoleSet);
      }
      case REVOKE_ALL_NON_ADMIN_ROLES -> {
        if (isOwner) {
          throw new AccessDeniedException("不能对租户所有者执行自动全量撤权");
        }
        List<Role> removable =
            currentRoleEntities.stream()
                .filter(role -> !isProtectedAdminRole(role))
                .toList();
        revokedRoleIds = applyRevokes(tenant.getId(), user.getId(), removable, currentRoleSet);
      }
      case OFFBOARD_TENANT_MEMBER -> {
        if (isOwner) {
          throw new AccessDeniedException("不能对租户所有者执行自动离职，请先转移租户所有权");
        }
        if (isSuperAdmin) {
          throw new AccessDeniedException("不能对平台超级管理员执行租户自动离职");
        }
        if (!currentRoleEntities.isEmpty()) {
          em.createQuery(
                  "delete from UserRoleRelevance r where r.tenantId = :tenant and r.userId = :user")
              .setParameter("tenant", tenant.getId())
              .setParameter("user", user.getId())
              .executeUpdate();
          revokedRoleIds = new ArrayList<>(beforeRoleIds);
          currentRoleSet.clear();
        }
        if (membership != null) {
          em.remove(membership);
          membershipRemoved = true;
          finalOrganizationId = null;
        }
      }
      case SYNC_MEMBER_ORG -> {
        MembershipOutcome outcome =
            ensureMembershipIfNeeded(
                tenant, user, isOwner, membership, activeMember, command.ensureTenantMembership(),
                command.organizationId());
        membershipCreated = outcome.created();
        organizationUpdated = outcome.orgUpdated();
        finalOrganizationId = outcome.orgId();
      }
      default -> throw new IllegalArgumentException("Unsupported permission automation operation");
    }

    final List<String> afterRoleIds = List.copyOf(currentRoleSet);
    boolean changed =
        membershipCreated
            || membershipRemoved
            || organizationUpdated
            || !grantedRoleIds.isEmpty()
            || !revokedRoleIds.isEmpty();
    final Instant completedAt = Instant.now();

    if (changed) {
      long currentAuthVersion =
          user.getAuthorizationVersion() == null ? 0L : user.getAuthorizationVersion();
      user.setAuthorizationVersion(currentAuthVersion + 1L);
      em.merge(user);
      authorizationVersions.refreshTenant(tenant.getId());
    }

    String status = changed ? "APPLIED" : "NO_OP";
    PermissionAutomationLedgerEntity ledger = new PermissionAutomationLedgerEntity();
    ledger.setOperationId(command.operationId());
    ledger.setTenantId(tenant.getId());
    ledger.setOperation(command.operation().name());
    ledger.setTargetUserId(user.getId());
    ledger.setRequestFingerprint(fingerprint);
    ledger.setStatus(status);
    ledger.setMembershipCreated(membershipCreated);
    ledger.setMembershipRemoved(membershipRemoved);
    ledger.setOrganizationUpdated(organizationUpdated);
    ledger.setOrganizationId(finalOrganizationId);
    ledger.setBeforeRoleIdsJson(writeJson(beforeRoleIds));
    ledger.setGrantedRoleIdsJson(writeJson(grantedRoleIds));
    ledger.setRevokedRoleIdsJson(writeJson(revokedRoleIds));
    ledger.setAfterRoleIdsJson(writeJson(afterRoleIds));
    ledger.setActorId(command.actorId());
    ledger.setSourceModule(command.source() == null ? null : command.source().module());
    ledger.setSourceJson(command.source() == null ? null : writeJson(command.source()));
    ledger.setCompletedAt(completedAt);
    em.persist(ledger);
    em.flush();

    if (changed) {
      recordGrantAudit(
          command,
          tenant.getId(),
          user,
          membershipCreated,
          membershipRemoved,
          grantedRoleIds,
          revokedRoleIds,
          completedAt);
    }

    return new PermissionAutomationResult(
        command.operationId(),
        status,
        tenant.getId(),
        user.getId(),
        membershipCreated,
        membershipRemoved,
        organizationUpdated,
        finalOrganizationId,
        beforeRoleIds,
        grantedRoleIds,
        revokedRoleIds,
        afterRoleIds,
        changed,
        completedAt);
  }

  @Override
  @Transactional(readOnly = true)
  public PermissionAutomationValidation validateRoles(
      final String tenantId,
      final Collection<String> roleIds,
      final boolean allowProtectedAdminRoles) {
    requireTrustedCaller();
    Tenant tenant = requireOrganizationTenant(tenantId, false);
    if (roleIds == null || roleIds.isEmpty()) {
      return new PermissionAutomationValidation(tenant.getId(), List.of(), List.of(), List.of(), true);
    }
    LinkedHashSet<String> requested = new LinkedHashSet<>();
    for (String roleId : roleIds) {
      if (roleId == null || roleId.isBlank() || roleId.trim().length() > 64) {
        throw new IllegalArgumentException("Invalid role ID in validation batch");
      }
      requested.add(roleId.trim());
    }
    if (requested.size() > MAX_ROLE_BATCH) {
      throw new IllegalArgumentException("At most 50 role IDs may be validated at once");
    }
    Map<String, Role> byId = loadTenantRolesById(tenant.getId(), requested);
    List<PermissionAutomationRoleSummary> valid = new ArrayList<>();
    List<String> invalid = new ArrayList<>();
    List<String> blocked = new ArrayList<>();
    for (String id : requested) {
      Role role = byId.get(id);
      if (role == null) {
        invalid.add(id);
        continue;
      }
      boolean protectedAdmin = isProtectedAdminRole(role);
      if (isAlwaysBlockedRole(role) || (!allowProtectedAdminRoles && protectedAdmin)) {
        blocked.add(id);
        continue;
      }
      valid.add(toRoleSummary(role));
    }
    return new PermissionAutomationValidation(
        tenant.getId(), valid, invalid, blocked, invalid.isEmpty() && blocked.isEmpty());
  }

  @Override
  @Transactional(readOnly = true)
  public PermissionAutomationCandidate inspectCandidate(
      final String tenantId, final String userId) {
    requireTrustedCaller();
    Tenant tenant = requireOrganizationTenant(tenantId, false);
    if (userId == null || userId.isBlank() || userId.trim().length() > 64) {
      throw new IllegalArgumentException("Invalid candidate user ID");
    }
    String normalizedUserId = userId.trim();
    User user = em.find(User.class, normalizedUserId);
    if (user == null || user.getDeletedAt() != null) {
      return new PermissionAutomationCandidate(
          tenant.getId(), normalizedUserId, false, false, null, null, false, false, false, null, List.of());
    }
    TenantUserRelevance membership = findAnyMembership(tenant.getId(), user.getId());
    boolean isOwner = Objects.equals(user.getId(), tenant.getOwnerId());
    boolean activeMember =
        isOwner
            || (membership != null
                && membership.getDeletedAt() == null
                && !Boolean.FALSE.equals(membership.getEnabled()));
    List<PermissionAutomationRoleSummary> roles =
        loadUserTenantRoles(tenant.getId(), user.getId()).stream()
            .map(IdentityPermissionAutomationServiceImpl::toRoleSummary)
            .toList();
    return new PermissionAutomationCandidate(
        tenant.getId(),
        user.getId(),
        true,
        Boolean.TRUE.equals(user.getEnabled()),
        UserDisplayName.display(user),
        user.getEmail(),
        isOwner,
        Boolean.TRUE.equals(user.getSuperAdmin()),
        activeMember,
        membership != null && membership.getDeletedAt() == null ? membership.getOrgId() : null,
        roles);
  }

  private void requireTrustedCaller() {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    Set<String> configured = properties.getAllowedCallers();
    if (!configured.isEmpty()) {
      if (!ServiceClientIdentity.allowed(authentication, configured)) {
        throw new AccessDeniedException(
            "Caller is not authorized to invoke identity permission automation");
      }
      return;
    }
    String clientId =
        ServiceClientIdentity.authenticatedClientId(authentication)
            .orElseThrow(
                () ->
                    new AccessDeniedException(
                        "Permission automation requires an authenticated service client"));
    if (!DEFAULT_APP_CALLER.matcher(clientId).matches()) {
      throw new AccessDeniedException(
          "Service client is not permitted to invoke identity permission automation: " + clientId);
    }
  }

  private Tenant requireOrganizationTenant(final String tenantId, final boolean writeLock) {
    if (tenantId == null || tenantId.isBlank() || tenantId.length() > 64) {
      throw new IllegalArgumentException("Tenant ID is required");
    }
    Tenant tenant =
        em.find(
            Tenant.class,
            tenantId.trim(),
            writeLock ? LockModeType.PESSIMISTIC_WRITE : LockModeType.NONE);
    if (tenant == null
        || tenant.getDeletedAt() != null
        || tenant.getTenantType() != TenantType.ORGANIZATION) {
      throw new AccessDeniedException("目标组织租户不存在或不可用");
    }
    return tenant;
  }

  private User requireActiveUser(final String userId) {
    User user = em.find(User.class, userId);
    if (user == null || user.getDeletedAt() != null || !Boolean.TRUE.equals(user.getEnabled())) {
      throw new IllegalArgumentException("目标账号不存在或已被停用: " + userId);
    }
    return user;
  }

  private TenantUserRelevance findAnyMembership(final String tenantId, final String userId) {
    var rows =
        em.createQuery(
                "select m from TenantUserRelevance m where m.tenantId = :tenant and m.userId ="
                    + " :user order by m.deletedAt asc nulls first",
                TenantUserRelevance.class)
            .setParameter("tenant", tenantId)
            .setParameter("user", userId)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? null : rows.getFirst();
  }

  private record MembershipOutcome(boolean created, boolean orgUpdated, String orgId) {}

  private MembershipOutcome ensureMembershipIfNeeded(
      final Tenant tenant,
      final User user,
      final boolean isOwner,
      final TenantUserRelevance existing,
      final boolean activeMember,
      final boolean ensureMembership,
      final String requestedOrgId) {
    if (requestedOrgId != null) {
      validateOrganization(tenant.getId(), requestedOrgId);
    }
    if (activeMember) {
      boolean orgUpdated = false;
      String finalOrg = existing.getOrgId();
      if (requestedOrgId != null && !Objects.equals(existing.getOrgId(), requestedOrgId)) {
        existing.setOrgId(requestedOrgId);
        em.merge(existing);
        orgUpdated = true;
        finalOrg = requestedOrgId;
      }
      return new MembershipOutcome(false, orgUpdated, finalOrg);
    }
    if (isOwner) {
      return new MembershipOutcome(false, false, null);
    }
    if (!ensureMembership) {
      throw new IllegalArgumentException("目标用户尚未加入当前租户，且当前规则未启用自动拉入租户");
    }
    if (existing != null) {
      existing.setDeletedAt(null);
      existing.setEnabled(true);
      existing.setOrgId(requestedOrgId);
      if (existing.getUserType() == null || existing.getUserType().isBlank()) {
        existing.setUserType("INTERNAL");
      }
      em.merge(existing);
      return new MembershipOutcome(true, requestedOrgId != null, requestedOrgId);
    }
    TenantUserRelevance created = new TenantUserRelevance();
    created.setTenantId(tenant.getId());
    created.setUserId(user.getId());
    created.setOrgId(requestedOrgId);
    created.setEnabled(true);
    created.setUserType("INTERNAL");
    em.persist(created);
    return new MembershipOutcome(true, requestedOrgId != null, requestedOrgId);
  }

  private void validateOrganization(final String tenantId, final String orgId) {
    Long count =
        em.createQuery(
                "select count(o) from Organization o where o.id = :org and o.tenantId = :tenant"
                    + " and o.deletedAt is null and o.enabled = true",
                Long.class)
            .setParameter("org", orgId)
            .setParameter("tenant", tenantId)
            .getSingleResult();
    if (count == null || count != 1L) {
      throw new IllegalArgumentException("目标组织不存在或不属于当前租户: " + orgId);
    }
  }

  private List<Role> requireValidTenantRoles(
      final String tenantId,
      final List<String> roleIds,
      final boolean allowProtectedAdminRoles) {
    if (roleIds == null || roleIds.isEmpty()) {
      return List.of();
    }
    Map<String, Role> byId = loadTenantRolesById(tenantId, roleIds);
    List<Role> resolved = new ArrayList<>(roleIds.size());
    for (String roleId : roleIds) {
      Role role = byId.get(roleId);
      if (role == null) {
        throw new IllegalArgumentException("角色不存在或不属于当前租户: " + roleId);
      }
      if (isAlwaysBlockedRole(role)) {
        throw new AccessDeniedException("受保护的平台或所有者角色禁止自动变更: " + role.getAuthority());
      }
      if (!allowProtectedAdminRoles && isProtectedAdminRole(role)) {
        throw new AccessDeniedException("受保护的租户管理员角色禁止自动变更: " + role.getAuthority());
      }
      resolved.add(role);
    }
    return resolved;
  }

  private Map<String, Role> loadTenantRolesById(
      final String tenantId, final Collection<String> roleIds) {
    if (roleIds == null || roleIds.isEmpty()) {
      return Map.of();
    }
    List<Role> rows =
        em.createQuery(
                "select r from Role r where r.tenantId = :tenant and r.deletedAt is null"
                    + " and r.id in :ids",
                Role.class)
            .setParameter("tenant", tenantId)
            .setParameter("ids", roleIds)
            .getResultList();
    Map<String, Role> map = new LinkedHashMap<>();
    for (Role role : rows) {
      map.put(role.getId(), role);
    }
    return map;
  }

  private List<Role> loadUserTenantRoles(final String tenantId, final String userId) {
    return em.createQuery(
            "select r from Role r where r.tenantId = :tenant and r.deletedAt is null and exists"
                + " (select ur.id from UserRoleRelevance ur where ur.tenantId = :tenant and"
                + " ur.userId = :user and ur.roleId = r.id and ur.deletedAt is null) order by r.id",
            Role.class)
        .setParameter("tenant", tenantId)
        .setParameter("user", userId)
        .getResultList();
  }

  private List<String> applyGrants(
      final String tenantId,
      final String userId,
      final List<Role> rolesToGrant,
      final Set<String> currentRoleSet) {
    if (rolesToGrant.isEmpty()) {
      return List.of();
    }
    List<String> ids = rolesToGrant.stream().map(Role::getId).toList();
    List<UserRoleRelevance> existingRows =
        em.createQuery(
                "select ur from UserRoleRelevance ur where ur.tenantId = :tenant and ur.userId ="
                    + " :user and ur.roleId in :roleIds",
                UserRoleRelevance.class)
            .setParameter("tenant", tenantId)
            .setParameter("user", userId)
            .setParameter("roleIds", ids)
            .getResultList();
    Map<String, UserRoleRelevance> existingByRole = new LinkedHashMap<>();
    for (UserRoleRelevance row : existingRows) {
      existingByRole.put(row.getRoleId(), row);
    }
    List<String> granted = new ArrayList<>();
    for (Role role : rolesToGrant) {
      if (currentRoleSet.contains(role.getId())) {
        continue;
      }
      UserRoleRelevance row = existingByRole.get(role.getId());
      if (row != null) {
        row.setDeletedAt(null);
        em.merge(row);
      } else {
        UserRoleRelevance created = new UserRoleRelevance();
        created.setTenantId(tenantId);
        created.setUserId(userId);
        created.setRoleId(role.getId());
        em.persist(created);
      }
      currentRoleSet.add(role.getId());
      granted.add(role.getId());
    }
    return granted;
  }

  private List<String> applyRevokes(
      final String tenantId,
      final String userId,
      final List<Role> rolesToRevoke,
      final Set<String> currentRoleSet) {
    List<String> actualRevokeIds =
        rolesToRevoke.stream()
            .map(Role::getId)
            .filter(currentRoleSet::contains)
            .toList();
    if (actualRevokeIds.isEmpty()) {
      return List.of();
    }
    em.createQuery(
            "delete from UserRoleRelevance ur where ur.tenantId = :tenant and ur.userId = :user"
                + " and ur.roleId in :roleIds")
        .setParameter("tenant", tenantId)
        .setParameter("user", userId)
        .setParameter("roleIds", actualRevokeIds)
        .executeUpdate();
    currentRoleSet.removeAll(actualRevokeIds);
    return actualRevokeIds;
  }

  private void recordGrantAudit(
      final PermissionAutomationCommand command,
      final String tenantId,
      final User user,
      final boolean membershipCreated,
      final boolean membershipRemoved,
      final List<String> grantedRoleIds,
      final List<String> revokedRoleIds,
      final Instant changedAt) {
    if (grantLogService == null) {
      return;
    }
    try {
      Set<String> allRoleIds = new LinkedHashSet<>();
      allRoleIds.addAll(grantedRoleIds);
      allRoleIds.addAll(revokedRoleIds);
      Map<String, Role> roleMap = loadTenantRolesById(tenantId, allRoleIds);
      String grantedSummary = formatRoles(grantedRoleIds, roleMap);
      final String revokedSummary = formatRoles(revokedRoleIds, roleMap);
      StringBuilder targetSummary = new StringBuilder();
      if (membershipCreated) {
        targetSummary.append("JOIN_TENANT");
      }
      if (membershipRemoved) {
        if (!targetSummary.isEmpty()) {
          targetSummary.append("; ");
        }
        targetSummary.append("DETACH_TENANT");
      }
      if (!grantedSummary.isEmpty()) {
        if (!targetSummary.isEmpty()) {
          targetSummary.append("; ");
        }
        targetSummary.append("+[").append(grantedSummary).append("]");
      }
      if (!revokedSummary.isEmpty()) {
        if (!targetSummary.isEmpty()) {
          targetSummary.append("; ");
        }
        targetSummary.append("-[").append(revokedSummary).append("]");
      }
      String sourceInfo =
          command.source() == null
              ? "automation"
              : String.format(
                  "app=%s,page=%s,record=%s,step=%s",
                  nullSafe(command.source().applicationId()),
                  nullSafe(command.source().pageId()),
                  nullSafe(command.source().recordId()),
                  nullSafe(command.source().stepKey()));
      ResourceGrantLogRecordCommand logCmd = new ResourceGrantLogRecordCommand();
      logCmd.setChangedAt(changedAt);
      logCmd.setChangeType("PERMISSION_AUTOMATION");
      logCmd.setAction(command.operation().name());
      logCmd.setSubjectType("USER");
      logCmd.setSubjectId(user.getId());
      logCmd.setSubjectLabel(UserDisplayName.display(user));
      logCmd.setTargetType("ROLE");
      logCmd.setTargetSummary(
          targetSummary.isEmpty() ? command.operation().name() : targetSummary.toString());
      logCmd.setTargetCount(grantedRoleIds.size() + revokedRoleIds.size());
      logCmd.setOperatorId(
          command.actorId() != null && !command.actorId().isBlank()
              ? command.actorId()
              : "system:permission-automation");
      logCmd.setTenantId(tenantId);
      logCmd.setContextId(command.operationId());
      logCmd.setSourceService(
          command.source() != null && command.source().module() != null
              ? command.source().module()
              : "app-form");
      logCmd.setDescription(
          command.operation().name()
              + " ["
              + logCmd.getSubjectLabel()
              + "] "
              + logCmd.getTargetSummary()
              + " ("
              + sourceInfo
              + ")");
      grantLogService.record(logCmd);
    } catch (RuntimeException failure) {
      log.warn(
          "Permission automation grant log recording failed for operation {}: {}",
          command.operationId(),
          failure.getMessage());
    }
  }

  private static String formatRoles(final List<String> roleIds, final Map<String, Role> roleMap) {
    if (roleIds.isEmpty()) {
      return "";
    }
    return roleIds.stream()
        .map(
            id -> {
              Role r = roleMap.get(id);
              if (r == null) {
                return id;
              }
              return r.getRoleName() != null && !r.getRoleName().isBlank()
                  ? r.getRoleName()
                  : (r.getAuthority() != null ? r.getAuthority() : id);
            })
        .collect(java.util.stream.Collectors.joining(","));
  }

  private static String nullSafe(final String value) {
    return value == null ? "-" : value;
  }

  private static PermissionAutomationRoleSummary toRoleSummary(final Role role) {
    return new PermissionAutomationRoleSummary(
        role.getId(), role.getRoleName(), role.getAuthority(), isProtectedAdminRole(role));
  }

  private PermissionAutomationResult toResult(
      final PermissionAutomationLedgerEntity entity, final String status) {
    return new PermissionAutomationResult(
        entity.getOperationId(),
        status,
        entity.getTenantId(),
        entity.getTargetUserId(),
        entity.isMembershipCreated(),
        entity.isMembershipRemoved(),
        entity.isOrganizationUpdated(),
        entity.getOrganizationId(),
        readStringList(entity.getBeforeRoleIdsJson()),
        readStringList(entity.getGrantedRoleIdsJson()),
        readStringList(entity.getRevokedRoleIdsJson()),
        readStringList(entity.getAfterRoleIdsJson()),
        false,
        entity.getCompletedAt());
  }

  private String fingerprint(final PermissionAutomationCommand command) {
    Map<String, Object> canonical = new LinkedHashMap<>();
    canonical.put("tenantId", command.tenantId());
    canonical.put("operation", command.operation().name());
    canonical.put("targetUserId", command.targetUserId());
    canonical.put("grantRoleIds", new TreeSet<>(command.grantRoleIds()));
    canonical.put("revokeRoleIds", new TreeSet<>(command.revokeRoleIds()));
    canonical.put("ensureTenantMembership", command.ensureTenantMembership());
    canonical.put("organizationId", command.organizationId());
    canonical.put("allowProtectedAdminRoles", command.allowProtectedAdminRoles());
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hash = digest.digest(json.writeValueAsString(canonical).getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash);
    } catch (NoSuchAlgorithmException | com.fasterxml.jackson.core.JsonProcessingException error) {
      throw new IllegalStateException("Failed to compute permission automation fingerprint", error);
    }
  }

  private String writeJson(final Object value) {
    try {
      return json.writeValueAsString(value);
    } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
      throw new IllegalStateException("Failed to serialize permission automation ledger data", error);
    }
  }

  private List<String> readStringList(final String raw) {
    if (raw == null || raw.isBlank()) {
      return List.of();
    }
    try {
      return List.copyOf(json.readValue(raw, STRING_LIST));
    } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
      throw new IllegalStateException("Failed to deserialize permission automation ledger data", error);
    }
  }
}
