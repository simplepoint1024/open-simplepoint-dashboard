package org.simplepoint.plugin.rbac.core.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.rbac.core.api.pojo.command.PermissionAutomationSource;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.PermissionAutomationLedgerView;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.PermissionAutomationRoleSummary;
import org.simplepoint.plugin.rbac.core.api.service.PermissionAutomationLedgerService;
import org.simplepoint.plugin.rbac.core.entity.PermissionAutomationLedgerEntity;
import org.simplepoint.plugin.rbac.tenant.api.entity.Organization;
import org.simplepoint.security.entity.Role;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.identity.UserDisplayName;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only query service for tenant-scoped automated permission change audit history. */
@Service
public class PermissionAutomationLedgerServiceImpl implements PermissionAutomationLedgerService {

  private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};

  private final EntityManager em;
  private final ObjectMapper json;

  /** Creates the ledger query service backed by the identity persistence unit. */
  public PermissionAutomationLedgerServiceImpl(final EntityManager em) {
    this.em = em;
    this.json = new ObjectMapper();
  }

  @Override
  @Transactional(readOnly = true)
  public Page<PermissionAutomationLedgerView> listCurrentTenant(
      final @Nullable Map<String, String> filters, final Pageable pageable) {
    String tenantId = requireTenantScope();
    validatePage(pageable);

    StringBuilder where = new StringBuilder(" where l.tenantId = :tenantId");
    Map<String, Object> params = new LinkedHashMap<>();
    params.put("tenantId", tenantId);

    String operation = filterValue(filters, "operation");
    if (operation != null) {
      where.append(" and l.operation = :operation");
      params.put("operation", operation.toUpperCase(Locale.ROOT));
    }
    String status = filterValue(filters, "status");
    if (status != null) {
      where.append(" and l.status = :status");
      params.put("status", status.toUpperCase(Locale.ROOT));
    }
    String targetUserId = filterValue(filters, "targetUserId");
    if (targetUserId != null) {
      where.append(" and l.targetUserId = :targetUserId");
      params.put("targetUserId", targetUserId);
    }
    String keyword = filterValue(filters, "keyword");
    if (keyword != null) {
      where.append(
          " and (lower(l.operationId) like :kw escape '!'"
              + " or lower(l.targetUserId) like :kw escape '!'"
              + " or lower(coalesce(l.sourceJson, '')) like :kw escape '!'"
              + " or exists (select 1 from User u where u.id = l.targetUserId"
              + " and (lower(coalesce(u.nickname, '')) like :kw escape '!'"
              + " or lower(coalesce(u.name, '')) like :kw escape '!'"
              + " or lower(coalesce(u.email, '')) like :kw escape '!')))");
      params.put("kw", likePattern(keyword));
    }

    var countQuery =
        em.createQuery(
            "select count(l.operationId) from PermissionAutomationLedgerEntity l" + where,
            Long.class);
    params.forEach(countQuery::setParameter);
    long total = countQuery.getSingleResult();
    if (total == 0L) {
      return Page.empty(pageable);
    }

    var listQuery =
        em.createQuery(
            "select l from PermissionAutomationLedgerEntity l"
                + where
                + " order by l.completedAt desc, l.operationId desc",
            PermissionAutomationLedgerEntity.class);
    params.forEach(listQuery::setParameter);
    listQuery.setFirstResult((int) pageable.getOffset());
    listQuery.setMaxResults(pageable.getPageSize());
    List<PermissionAutomationLedgerEntity> rows = listQuery.getResultList();

    return new PageImpl<>(enrichRows(tenantId, rows), pageable, total);
  }

  private List<PermissionAutomationLedgerView> enrichRows(
      final String tenantId, final List<PermissionAutomationLedgerEntity> rows) {
    Set<String> userIds = new LinkedHashSet<>();
    Set<String> roleIds = new LinkedHashSet<>();
    Set<String> orgIds = new LinkedHashSet<>();

    Map<String, List<String>> beforeMap = new LinkedHashMap<>();
    Map<String, List<String>> grantedMap = new LinkedHashMap<>();
    Map<String, List<String>> revokedMap = new LinkedHashMap<>();
    Map<String, List<String>> afterMap = new LinkedHashMap<>();
    Map<String, PermissionAutomationSource> sourceMap = new LinkedHashMap<>();

    for (PermissionAutomationLedgerEntity row : rows) {
      if (row.getTargetUserId() != null && !row.getTargetUserId().isBlank()) {
        userIds.add(row.getTargetUserId());
      }
      if (row.getActorId() != null && !row.getActorId().isBlank()) {
        userIds.add(row.getActorId());
      }
      if (row.getOrganizationId() != null && !row.getOrganizationId().isBlank()) {
        orgIds.add(row.getOrganizationId());
      }
      final List<String> before = readIds(row.getBeforeRoleIdsJson());
      final List<String> granted = readIds(row.getGrantedRoleIdsJson());
      final List<String> revoked = readIds(row.getRevokedRoleIdsJson());
      final List<String> after = readIds(row.getAfterRoleIdsJson());
      beforeMap.put(row.getOperationId(), before);
      grantedMap.put(row.getOperationId(), granted);
      revokedMap.put(row.getOperationId(), revoked);
      afterMap.put(row.getOperationId(), after);
      roleIds.addAll(before);
      roleIds.addAll(granted);
      roleIds.addAll(revoked);
      roleIds.addAll(after);
      sourceMap.put(row.getOperationId(), readSource(row.getSourceJson()));
    }

    Map<String, User> usersById = loadUsers(userIds);
    Map<String, PermissionAutomationRoleSummary> rolesById = loadRoles(tenantId, roleIds);
    Map<String, String> orgNamesById = loadOrganizationNames(tenantId, orgIds);

    return rows.stream()
        .map(
            row -> {
              User target = usersById.get(row.getTargetUserId());
              User actor = row.getActorId() == null ? null : usersById.get(row.getActorId());
              PermissionAutomationSource src = sourceMap.get(row.getOperationId());
              return new PermissionAutomationLedgerView(
                  row.getOperationId(),
                  row.getTenantId(),
                  row.getOperation(),
                  row.getStatus(),
                  row.getTargetUserId(),
                  target == null ? null : UserDisplayName.display(target),
                  target == null ? null : target.getEmail(),
                  row.getActorId(),
                  actor == null ? row.getActorId() : UserDisplayName.display(actor),
                  row.isMembershipCreated(),
                  row.isMembershipRemoved(),
                  row.isOrganizationUpdated(),
                  row.getOrganizationId(),
                  row.getOrganizationId() == null
                      ? null
                      : orgNamesById.get(row.getOrganizationId()),
                  resolveRoles(beforeMap.get(row.getOperationId()), rolesById),
                  resolveRoles(grantedMap.get(row.getOperationId()), rolesById),
                  resolveRoles(revokedMap.get(row.getOperationId()), rolesById),
                  resolveRoles(afterMap.get(row.getOperationId()), rolesById),
                  row.getSourceModule(),
                  src == null ? null : src.applicationId(),
                  src == null ? null : src.pageId(),
                  src == null ? null : src.formId(),
                  src == null ? null : src.recordId(),
                  src == null ? null : src.stepKey(),
                  row.getCompletedAt());
            })
        .toList();
  }

  private Map<String, User> loadUsers(final Collection<String> ids) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    List<User> list =
        em.createQuery("select u from User u where u.id in :ids", User.class)
            .setParameter("ids", ids)
            .getResultList();
    Map<String, User> map = new LinkedHashMap<>();
    for (User user : list) {
      map.put(user.getId(), user);
    }
    return map;
  }

  private Map<String, PermissionAutomationRoleSummary> loadRoles(
      final String tenantId, final Collection<String> ids) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    List<Role> list =
        em.createQuery(
                "select r from Role r where r.tenantId = :tenantId and r.id in :ids", Role.class)
            .setParameter("tenantId", tenantId)
            .setParameter("ids", ids)
            .getResultList();
    Map<String, PermissionAutomationRoleSummary> map = new LinkedHashMap<>();
    for (Role role : list) {
      map.put(
          role.getId(),
          new PermissionAutomationRoleSummary(
              role.getId(),
              role.getRoleName(),
              role.getAuthority(),
              IdentityPermissionAutomationServiceImpl.isProtectedAdminRole(role)));
    }
    return map;
  }

  private Map<String, String> loadOrganizationNames(
      final String tenantId, final Collection<String> ids) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    List<Organization> list =
        em.createQuery(
                "select o from Organization o where o.tenantId = :tenantId and o.id in :ids",
                Organization.class)
            .setParameter("tenantId", tenantId)
            .setParameter("ids", ids)
            .getResultList();
    Map<String, String> map = new LinkedHashMap<>();
    for (Organization org : list) {
      map.put(org.getId(), org.getName());
    }
    return map;
  }

  private static List<PermissionAutomationRoleSummary> resolveRoles(
      final @Nullable List<String> ids,
      final Map<String, PermissionAutomationRoleSummary> rolesById) {
    if (ids == null || ids.isEmpty()) {
      return List.of();
    }
    return ids.stream()
        .map(
            id ->
                rolesById.getOrDefault(
                    id, new PermissionAutomationRoleSummary(id, id, "", false)))
        .toList();
  }

  private List<String> readIds(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return List.of();
    }
    try {
      List<String> parsed = json.readValue(raw, STRING_LIST);
      return parsed == null ? List.of() : parsed;
    } catch (Exception ignored) {
      return List.of();
    }
  }

  private @Nullable PermissionAutomationSource readSource(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return json.readValue(raw, PermissionAutomationSource.class);
    } catch (Exception ignored) {
      return null;
    }
  }

  private static String requireTenantScope() {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    if (ctx == null || ctx.getUserId() == null || ctx.getUserId().isBlank()) {
      throw new AccessDeniedException("Authentication required");
    }
    if (ctx.getScopeType() != AuthorizationScopeType.TENANT) {
      throw new AccessDeniedException("Permission automation ledger requires a tenant workspace");
    }
    String tenantId = ctx.getAttribute("X-Tenant-Id");
    if (tenantId == null || tenantId.isBlank()) {
      throw new AccessDeniedException("Active tenant identifier is required");
    }
    return tenantId.trim();
  }

  private static void validatePage(final Pageable pageable) {
    if (pageable == null
        || pageable.isUnpaged()
        || pageable.getPageSize() < 1
        || pageable.getPageSize() > TablePagination.MAX_PAGE_SIZE
        || pageable.getOffset() > Integer.MAX_VALUE) {
      throw new IllegalArgumentException(
          "Invalid page parameters (max page size: " + TablePagination.MAX_PAGE_SIZE + ")");
    }
  }

  private static @Nullable String filterValue(
      final @Nullable Map<String, String> filters, final String key) {
    if (filters == null) {
      return null;
    }
    String raw = filters.get(key);
    if (raw == null || raw.isBlank()) {
      return null;
    }
    return raw.trim();
  }

  private static String likePattern(final String keyword) {
    String lower = keyword.trim().toLowerCase(Locale.ROOT);
    if (lower.length() > 128) {
      lower = lower.substring(0, 128);
    }
    return "%" + lower.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
  }
}
