package org.simplepoint.plugin.rbac.core.service.impl;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.rbac.core.api.pojo.command.PlatformAccountCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.command.SystemAccountCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.vo.SystemAccountView;
import org.simplepoint.plugin.rbac.core.api.service.SystemAccountService;
import org.simplepoint.plugin.rbac.tenant.api.repository.TenantRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.ResourceAuthorizationVersionService;
import org.simplepoint.security.entity.PlatformSecurityAudit;
import org.simplepoint.security.entity.PlatformSecurityState;
import org.simplepoint.security.entity.SystemIdentity;
import org.simplepoint.security.entity.SystemRole;
import org.simplepoint.security.entity.User;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** SYSTEM workspace identity & delegated role control plane. */
@Service
@Transactional(readOnly = true)
public class SystemAccountServiceImpl implements SystemAccountService {
  private final EntityManager em;
  private final PlatformStepUpService stepUp;
  private final TenantRepository tenants;
  private final ResourceAuthorizationVersionService versions;
  private final AnnotatedTableSchemaProvider tableSchemas;
  private final SystemAccountQueries queries;

  /** Wires persisted SYSTEM identity verification, step-up protection, and audit logging. */
  public SystemAccountServiceImpl(
      EntityManager em,
      PlatformStepUpService stepUp,
      TenantRepository tenants,
      ResourceAuthorizationVersionService versions,
      DetailsProviderService detailsProviderService) {
    this.em = em;
    this.stepUp = stepUp;
    this.tenants = tenants;
    this.versions = versions;
    this.tableSchemas = new AnnotatedTableSchemaProvider(detailsProviderService);
    this.queries = new SystemAccountQueries(em);
  }

  @Override
  public Page<SystemAccountView> list(Map<String, String> attributes, Pageable pageable) {
    require("system.accounts.view", false);
    return queries.accounts(attributes, pageable);
  }

  @Override
  public Map<String, Object> accountSchema() {
    require("system.accounts.view", false);
    return tableSchemas.schema(SystemAccountView.class, AuthorizationContextHolder.getContext());
  }

  @Override
  public Map<String, Object> auditSchema() {
    require("system.audit.view", false);
    return tableSchemas.schema(
        PlatformSecurityAudit.class, AuthorizationContextHolder.getContext());
  }

  @Override
  public Map<String, Object> capabilities() {
    var ctx = AuthorizationContextHolder.getContext();
    if (ctx == null || ctx.getScopeType() != AuthorizationScopeType.SYSTEM) {
      throw new AccessDeniedException("请切换至系统工作台");
    }
    User actor = account(ctx.getUserId());
    em.refresh(actor);
    if (!available(actor)) {
      throw new AccessDeniedException("当前账号不可用");
    }
    var identity = em.find(SystemIdentity.class, actor.getId());
    if (identity != null) {
      em.refresh(identity);
    }
    Set<String> permissions = new HashSet<>();
    roles(actor.getId()).forEach(role -> permissions.addAll(role.permissions()));
    if (Boolean.TRUE.equals(actor.getSuperAdmin())) {
      for (SystemRole role : SystemRole.values()) {
        permissions.addAll(role.permissions());
      }
      permissions.add("system.identity.manage");
    }
    return Map.of(
        "permissions",
        permissions,
        "twoFactorEnabled",
        Boolean.TRUE.equals(actor.getTwoFactorEnabled()));
  }

  @Override
  @Transactional
  public SystemAccountView assignIdentity(String userId, SystemAccountCommand command) {
    User actor = require("system.identity.manage", true);
    reason(command);
    if (command.getRoles() == null || command.getRoles().stream().anyMatch(Objects::isNull)) {
      throw new IllegalArgumentException("系统角色集合不能为空");
    }
    stepUp.verify(actor.getId(), toStepUpCommand(command));
    lock();
    actor = require("system.identity.manage", true);
    User account = account(userId);
    revision(account, command);
    final String before = snapshot(account);
    SystemIdentity identity = em.find(SystemIdentity.class, userId);
    if (identity == null) {
      identity = new SystemIdentity();
      identity.setUserId(userId);
      em.persist(identity);
    } else {
      em.refresh(identity);
    }
    identity.getRoles().clear();
    identity.getRoles().addAll(command.getRoles());
    bump(account);
    recordAudit(actor.getId(), account, before, command.getReason());
    return view(account);
  }

  @Override
  public Page<PlatformSecurityAudit> audit(Map<String, String> attributes, Pageable pageable) {
    require("system.audit.view", false);
    return queries.audits(attributes, pageable);
  }

  private User require(String permission, boolean adminRoleRequired) {
    var context = AuthorizationContextHolder.getContext();
    if (context == null
        || context.getScopeType() != AuthorizationScopeType.SYSTEM
        || context.getUserId() == null) {
      throw new AccessDeniedException("请切换至系统工作台");
    }
    User actor = account(context.getUserId());
    em.refresh(actor);
    if (!available(actor)) {
      throw new AccessDeniedException("当前账号不可用");
    }
    if (Boolean.TRUE.equals(actor.getSuperAdmin())) {
      return actor;
    }
    var currentIdentity = em.find(SystemIdentity.class, actor.getId());
    if (currentIdentity != null) {
      em.refresh(currentIdentity);
    }
    Set<SystemRole> actorRoles = roles(actor.getId());
    if (adminRoleRequired) {
      if (actorRoles.contains(SystemRole.SYSTEM_ADMIN)) {
        return actor;
      }
      throw new AccessDeniedException("仅超级管理员或系统管理员可以分配系统角色");
    }
    if (actorRoles.stream().anyMatch(role -> role.permissions().contains(permission))) {
      return actor;
    }
    throw new AccessDeniedException("缺少系统运维操作权限");
  }

  private static PlatformAccountCommand toStepUpCommand(SystemAccountCommand cmd) {
    PlatformAccountCommand adapted = new PlatformAccountCommand();
    adapted.setConfirmationPassword(cmd.getConfirmationPassword());
    adapted.setConfirmationCode(cmd.getConfirmationCode());
    adapted.setReason(cmd.getReason());
    return adapted;
  }

  private boolean available(User user) {
    return Boolean.TRUE.equals(user.getEnabled())
        && Boolean.TRUE.equals(user.getAccountNonLocked())
        && Boolean.TRUE.equals(user.getAccountNonExpired())
        && Boolean.TRUE.equals(user.getCredentialsNonExpired());
  }

  private void lock() {
    if (em.find(PlatformSecurityState.class, "platform", LockModeType.PESSIMISTIC_WRITE) == null) {
      throw new AccessDeniedException("平台安全表未初始化，请先执行迁移");
    }
  }

  private User account(String id) {
    User account = id == null ? null : em.find(User.class, id);
    if (account == null || account.getDeletedAt() != null) {
      throw new IllegalArgumentException("账号不存在");
    }
    return account;
  }

  private Set<SystemRole> roles(String id) {
    SystemIdentity identity = em.find(SystemIdentity.class, id);
    if (identity == null) {
      return Set.of();
    }
    return Set.copyOf(identity.getRoles());
  }

  private void revision(User account, SystemAccountCommand command) {
    em.refresh(account);
    if (!Objects.equals(command.getRevision(), account.getAuthorizationVersion())) {
      throw new OptimisticLockingFailureException("账号已发生变更，请刷新后重试");
    }
  }

  private void bump(User account) {
    account.setAuthorizationVersion(account.getAuthorizationVersion() + 1);
    account.setUpdatedAt(Instant.now());
    versions.refreshTenants(
        tenants.getTenantsByUserId(account.getId()).stream().map(t -> t.tenantId()).toList());
  }

  private SystemAccountView view(User user) {
    return new SystemAccountView(
        user.getId(),
        user.getName(),
        user.getEmail(),
        Boolean.TRUE.equals(user.getEnabled()),
        Boolean.TRUE.equals(user.getSuperAdmin()),
        roles(user.getId()),
        user.getAuthorizationVersion());
  }

  private String snapshot(User user) {
    return "name="
        + user.getName()
        + ";enabled="
        + Boolean.TRUE.equals(user.getEnabled())
        + ";superAdmin="
        + Boolean.TRUE.equals(user.getSuperAdmin())
        + ";systemRoles="
        + roles(user.getId()).stream().map(Enum::name).sorted().toList()
        + ";revision="
        + user.getAuthorizationVersion();
  }

  private void recordAudit(String actorId, User user, String before, String reason) {
    PlatformSecurityAudit entry = new PlatformSecurityAudit();
    entry.setActorId(actorId);
    entry.setTargetId(user.getId());
    entry.setAction("SYSTEM_IDENTITY_CHANGED");
    entry.setBeforeState(before);
    entry.setAfterState(snapshot(user));
    entry.setReason(reason.trim());
    entry.setOccurredAt(Instant.now());
    em.persist(entry);
  }

  private void reason(SystemAccountCommand command) {
    if (command == null
        || command.getReason() == null
        || command.getReason().isBlank()
        || command.getReason().length() > 500) {
      throw new IllegalArgumentException("请填写 1 至 500 字的操作原因");
    }
  }
}
