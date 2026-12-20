package org.simplepoint.plugin.invoice.service;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.permission.PermissionExpression;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCapabilitiesView;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Resolves the active authenticated invoice actor, authorization scope ({@code TENANT},
 * {@code PLATFORM}, or {@code SYSTEM}), tenant boundary, verified department memberships, and
 * fine-grained finance/settings capabilities from {@link AuthorizationContextHolder}.
 */
@Component
public class InvoiceActorAccess {

  private static final String ORG_DEPT_ID_ATTRIBUTE = "X-Org-Dept-Id";

  private static final Set<String> POOL_VIEW_AUTHORITIES =
      Set.of("invoice.pool.view", "invoice.pool.manage", "invoice.admin");

  private static final Set<String> FINANCE_AUTHORITIES = POOL_VIEW_AUTHORITIES;

  private static final Set<String> POOL_MANAGE_AUTHORITIES =
      Set.of("invoice.pool.manage", "invoice.admin");

  private static final Set<String> RISKS_VIEW_AUTHORITIES =
      Set.of("invoice.risks.view", "invoice.risks.manage", "invoice.admin");

  private static final Set<String> RISKS_MANAGE_AUTHORITIES =
      Set.of("invoice.risks.manage", "invoice.admin");

  private static final Set<String> VERIFY_AUTHORITIES =
      Set.of("invoice.verify", "invoice.pool.manage", "invoice.admin");

  private static final Set<String> ENTITIES_VIEW_AUTHORITIES =
      Set.of(
          "invoice.entities.view",
          "invoice.entities.manage",
          "invoice.settings.manage",
          "invoice.admin");

  private static final Set<String> ENTITIES_MANAGE_AUTHORITIES =
      Set.of("invoice.entities.manage", "invoice.settings.manage", "invoice.admin");

  private static final Set<String> PROVIDERS_VIEW_AUTHORITIES =
      Set.of(
          "invoice.providers.view",
          "invoice.providers.manage",
          "invoice.settings.manage",
          "invoice.admin");

  private static final Set<String> PROVIDERS_MANAGE_AUTHORITIES =
      Set.of("invoice.providers.manage", "invoice.settings.manage", "invoice.admin");

  private static final Set<String> SETTINGS_MANAGE_AUTHORITIES =
      Set.of("invoice.settings.manage", "invoice.admin");

  private static final Set<String> PATROL_SCHEDULE_AUTHORITIES =
      Set.of("invoice.settings.manage", "invoice.risks.manage", "invoice.admin");

  /** Resolves an active TENANT actor required by wallet, allocation, and tenant-scoped operations. */
  public ActorScope requireTenantActor() {
    ActorScope actor = resolveActor();
    if (actor.scopeType() != AuthorizationScopeType.TENANT || actor.tenantId() == null) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_SCOPE_UNSUPPORTED, "该发票业务操作仅支持在租户工作空间内执行");
    }
    return actor;
  }

  /** Resolves an actor permitted to view the enterprise invoice pool and tax summary. */
  public ActorScope requirePoolViewer() {
    ActorScope actor = requireTenantActor();
    if (!canViewPool(actor)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少企业收票池或进项税额查看权限");
    }
    return actor;
  }

  /** Resolves an actor permitted to manage enterprise pool invoices and settle allocations. */
  public ActorScope requirePoolManager() {
    ActorScope actor = requireTenantActor();
    if (!canManagePool(actor)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少企业收票池管理或发票分摊结算权限");
    }
    return actor;
  }

  /** Resolves an actor permitted to view financial risk alerts and compliance analytics. */
  public ActorScope requireRisksViewer() {
    ActorScope actor = requireTenantActor();
    if (!canViewRisks(actor)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少发票风险预警或合规指标查看权限");
    }
    return actor;
  }

  /** Resolves an actor permitted to resolve risk alert tickets and execute manual patrols. */
  public ActorScope requireRisksManager() {
    ActorScope actor = requireTenantActor();
    if (!canManageRisks(actor)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少发票风险工单处置或手动巡检执行权限");
    }
    return actor;
  }

  /** Resolves an actor permitted to view tenant accounting entity headers. */
  public ActorScope requireEntityViewer() {
    ActorScope actor = requireTenantActor();
    if (!canViewEntities(actor)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少查看企业核算主体抬头的权限");
    }
    return actor;
  }

  /** Resolves an actor permitted to create, update, or delete tenant accounting entities. */
  public ActorScope requireEntityManager() {
    ActorScope actor = requireTenantActor();
    if (!canManageEntities(actor)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少维护企业核算主体抬头的权限");
    }
    return actor;
  }

  /** Resolves an actor permitted to manage tenant invoice compliance rules and settings. */
  public ActorScope requireTenantSettingsManager() {
    ActorScope actor = requireTenantActor();
    if (!canManageSettings(actor)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少维护发票合规规则或系统配置的权限");
    }
    return actor;
  }

  /** Resolves an actor permitted to view or update the scheduled red-flush patrol configuration. */
  public ActorScope requirePatrolScheduleAccess() {
    ActorScope actor = requireTenantActor();
    if (!actor.elevated() && !hasAnyAuthority(actor.authorities(), PATROL_SCHEDULE_AUTHORITIES)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少查看或维护发票红冲定时巡检计划的权限");
    }
    return actor;
  }

  /** Resolves an actor permitted to view or resolve finance risk alerts and enterprise pool. */
  public ActorScope requireFinanceAccess() {
    ActorScope actor = requireTenantActor();
    if (!actor.elevated() && !actor.financeReviewer()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少财务票据池或风险工单处理权限");
    }
    return actor;
  }

  /** Resolves an actor allowed to view or configure providers in TENANT, PLATFORM, or SYSTEM scope. */
  public ActorScope requireProviderAccess(final boolean writeOperation) {
    ActorScope actor = resolveActor();
    if (actor.scopeType() == AuthorizationScopeType.PERSONAL) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_SCOPE_UNSUPPORTED, "个人空间不支持维护发票识别与验真通道");
    }
    if (writeOperation) {
      if (!canManageProviders(actor)) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少配置发票识别或验真通道的权限");
      }
    } else if (!canViewProviders(actor)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少查看发票识别或验真通道配置的权限");
    }
    return actor;
  }

  /** Computes server-derived invoice UI and action capabilities for the active actor. */
  public InvoiceCapabilitiesView capabilities() {
    ActorScope actor = resolveActor();
    boolean tenantScope = actor.scopeType() == AuthorizationScopeType.TENANT;
    return new InvoiceCapabilitiesView(
        tenantScope,
        tenantScope,
        tenantScope,
        canVerify(actor),
        canViewPool(actor),
        canManagePool(actor),
        canViewRisks(actor),
        canManageRisks(actor),
        canViewEntities(actor),
        canManageEntities(actor),
        canViewProviders(actor),
        canManageProviders(actor),
        canManagePlatformProviders(actor),
        canManageSettings(actor),
        actor.scopeType().name());
  }

  /** Returns whether the actor can trigger verification across non-owned or pool invoices. */
  public boolean canVerify(final ActorScope actor) {
    return actor != null
        && actor.scopeType() == AuthorizationScopeType.TENANT
        && (actor.elevated() || hasAnyAuthority(actor.authorities(), VERIFY_AUTHORITIES));
  }

  /** Returns whether the actor can view the enterprise pool and tax summary. */
  public boolean canViewPool(final ActorScope actor) {
    return hasPoolViewAuthority(actor);
  }

  static boolean hasPoolViewAuthority(final ActorScope actor) {
    return actor != null
        && actor.scopeType() == AuthorizationScopeType.TENANT
        && (actor.elevated()
            || (actor.authorities() != null
                && hasAnyAuthority(actor.authorities(), POOL_VIEW_AUTHORITIES)));
  }

  /** Returns whether the actor can manage enterprise pool invoices and settlement actions. */
  public boolean canManagePool(final ActorScope actor) {
    return actor != null
        && actor.scopeType() == AuthorizationScopeType.TENANT
        && (actor.elevated() || hasAnyAuthority(actor.authorities(), POOL_MANAGE_AUTHORITIES));
  }

  /** Returns whether the actor can view risk alerts and compliance analytics. */
  public boolean canViewRisks(final ActorScope actor) {
    return actor != null
        && actor.scopeType() == AuthorizationScopeType.TENANT
        && (actor.elevated() || hasAnyAuthority(actor.authorities(), RISKS_VIEW_AUTHORITIES));
  }

  /** Returns whether the actor can resolve risk alerts and run manual patrols. */
  public boolean canManageRisks(final ActorScope actor) {
    return actor != null
        && actor.scopeType() == AuthorizationScopeType.TENANT
        && (actor.elevated() || hasAnyAuthority(actor.authorities(), RISKS_MANAGE_AUTHORITIES));
  }

  /** Returns whether the actor can view tenant accounting entities. */
  public boolean canViewEntities(final ActorScope actor) {
    return actor != null
        && actor.scopeType() == AuthorizationScopeType.TENANT
        && (actor.elevated() || hasAnyAuthority(actor.authorities(), ENTITIES_VIEW_AUTHORITIES));
  }

  /** Returns whether the actor can manage tenant accounting entities. */
  public boolean canManageEntities(final ActorScope actor) {
    return actor != null
        && actor.scopeType() == AuthorizationScopeType.TENANT
        && (actor.elevated() || hasAnyAuthority(actor.authorities(), ENTITIES_MANAGE_AUTHORITIES));
  }

  /** Returns whether the actor can view provider channel configurations. */
  public boolean canViewProviders(final ActorScope actor) {
    return actor != null
        && actor.scopeType() != AuthorizationScopeType.PERSONAL
        && (actor.elevated() || hasAnyAuthority(actor.authorities(), PROVIDERS_VIEW_AUTHORITIES));
  }

  /** Returns whether the actor can create, edit, test, or delete provider channels. */
  public boolean canManageProviders(final ActorScope actor) {
    return actor != null
        && actor.scopeType() != AuthorizationScopeType.PERSONAL
        && (actor.elevated() || hasAnyAuthority(actor.authorities(), PROVIDERS_MANAGE_AUTHORITIES));
  }

  /** Returns whether the actor can manage PLATFORM-scoped provider channels. */
  public boolean canManagePlatformProviders(final ActorScope actor) {
    return actor != null
        && (actor.scopeType() == AuthorizationScopeType.PLATFORM
            || actor.scopeType() == AuthorizationScopeType.SYSTEM)
        && canManageProviders(actor);
  }

  /** Returns whether the actor can manage tenant compliance rules and general settings. */
  public boolean canManageSettings(final ActorScope actor) {
    return actor != null
        && actor.scopeType() == AuthorizationScopeType.TENANT
        && (actor.elevated() || hasAnyAuthority(actor.authorities(), SETTINGS_MANAGE_AUTHORITIES));
  }

  /** Resolves the current actor across supported scopes without checking specific capabilities. */
  public ActorScope resolveActor() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null || context.getUserId() == null || context.getScopeType() == null) {
      throw new AccessDeniedException("缺少当前用户或工作空间上下文");
    }
    AuthorizationScopeType scopeType = context.getScopeType();
    if (scopeType == AuthorizationScopeType.PERSONAL) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_SCOPE_UNSUPPORTED, "个人空间不支持企业发票管理功能");
    }
    String tenantId = null;
    if (scopeType == AuthorizationScopeType.TENANT) {
      tenantId = trimToNull(context.getAttribute("X-Tenant-Id"));
      if (tenantId == null) {
        throw new AccessDeniedException("缺少工作空间租户标识");
      }
    }
    Set<String> authorities = collectAuthorities(context);
    Set<String> departmentIds = collectDepartments(context);
    boolean elevated = isElevated(context, scopeType);
    boolean financeReviewer = elevated || hasAnyAuthority(authorities, FINANCE_AUTHORITIES);
    return new ActorScope(
        context.getUserId(),
        resolveOperatorName(context),
        scopeType,
        tenantId,
        Set.copyOf(departmentIds),
        elevated,
        financeReviewer,
        Set.copyOf(authorities));
  }

  /**
   * Builds a synthetic actor context for trusted remote contract invocations. Ambient privileges
   * and department memberships are inherited ONLY when the active {@link AuthorizationContext}
   * matches both {@code tenantId} and {@code actorId}.
   */
  public ActorScope forRemoteCall(final String tenantId, final String actorId) {
    String normalizedTenant = trimToNull(tenantId);
    String normalizedActor = trimToNull(actorId);
    if (normalizedTenant == null || normalizedActor == null) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST, "远程调用必须提供有效的 tenantId 与 actorId");
    }
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    boolean matchesAmbient =
        context != null
            && context.getScopeType() == AuthorizationScopeType.TENANT
            && Objects.equals(normalizedTenant, trimToNull(context.getAttribute("X-Tenant-Id")))
            && Objects.equals(normalizedActor, trimToNull(context.getUserId()));
    Set<String> departments = matchesAmbient ? collectDepartments(context) : Set.of();
    Set<String> authorities = matchesAmbient ? collectAuthorities(context) : Set.of();
    boolean elevated = matchesAmbient && isElevated(context, AuthorizationScopeType.TENANT);
    boolean financeReviewer = elevated || hasAnyAuthority(authorities, FINANCE_AUTHORITIES);
    String operatorName = matchesAmbient ? resolveOperatorName(context) : normalizedActor;
    return new ActorScope(
        normalizedActor,
        operatorName,
        AuthorizationScopeType.TENANT,
        normalizedTenant,
        Set.copyOf(departments),
        elevated,
        financeReviewer,
        Set.copyOf(authorities));
  }

  private static boolean isElevated(
      final AuthorizationContext context, final AuthorizationScopeType scopeType) {
    if (scopeType == AuthorizationScopeType.SYSTEM) {
      return AuthorizationScopeGuards.isSystemAdministrator(context);
    }
    if (scopeType == AuthorizationScopeType.PLATFORM) {
      return AuthorizationScopeGuards.isPlatformAdministrator(context);
    }
    return Boolean.TRUE.equals(context.getIsAdministrator())
        || context.getActorRole() == AuthorizationActorRole.TENANT_OWNER
        || context.getActorRole() == AuthorizationActorRole.TENANT_ADMIN;
  }

  private static Set<String> collectAuthorities(final AuthorizationContext context) {
    Set<String> authorities = new LinkedHashSet<>();
    if (context.getResources() != null) {
      authorities.addAll(context.getResources());
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && authentication.getAuthorities() != null) {
      for (GrantedAuthority granted : authentication.getAuthorities()) {
        if (granted != null && granted.getAuthority() != null) {
          authorities.add(granted.getAuthority());
        }
      }
    }
    return authorities;
  }

  private static Set<String> collectDepartments(final AuthorizationContext context) {
    Set<String> departments = new LinkedHashSet<>();
    String primaryOrg = trimToNull(context.getAttribute(ORG_DEPT_ID_ATTRIBUTE));
    if (primaryOrg != null) {
      departments.add(primaryOrg);
    }
    String subtree = trimToNull(context.getAttribute(PermissionExpression.ORG_SUBTREE_IDS_ATTRIBUTE));
    if (subtree != null) {
      for (String part : subtree.split(",")) {
        String trimmed = trimToNull(part);
        if (trimmed != null) {
          departments.add(trimmed);
        }
      }
    }
    return departments;
  }

  private static String resolveOperatorName(final AuthorizationContext context) {
    String fromAttr = trimToNull(context.getAttribute("X-User-Name"));
    if (fromAttr != null) {
      return fromAttr;
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && trimToNull(authentication.getName()) != null) {
      return authentication.getName().trim();
    }
    return context.getUserId();
  }

  private static boolean hasAnyAuthority(
      final Set<String> owned, final Set<String> requiredAny) {
    for (String candidate : requiredAny) {
      if (owned.contains(candidate)) {
        return true;
      }
    }
    return false;
  }

  static String trimToNull(final String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  /** Resolved security actor context for an invoice operation. */
  public record ActorScope(
      String userId,
      String operatorName,
      AuthorizationScopeType scopeType,
      String tenantId,
      Set<String> departmentIds,
      boolean elevated,
      boolean financeReviewer,
      Set<String> authorities) {}
}
