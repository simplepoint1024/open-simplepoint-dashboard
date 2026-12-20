package org.simplepoint.plugin.registry.service;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCapabilitiesView;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Resolves the active actor and authorization scope ({@code SYSTEM}/{@code PLATFORM} vs {@code
 * TENANT}) from {@link AuthorizationContextHolder} and enforces platform-governance vs
 * tenant-workspace capability boundaries.
 */
@Component
class PluginActorAccess {

  private static final Set<String> PLATFORM_VIEW_AUTHORITIES =
      Set.of("plugins.platform.view", "plugins.platform.manage", "plugins.manage");

  private static final Set<String> PLATFORM_AUDIT_VIEW_AUTHORITIES =
      Set.of(
          "plugins.platform.audits.view",
          "plugins.platform.view",
          "plugins.platform.manage",
          "plugins.manage");

  private static final Set<String> PLATFORM_MANAGE_AUTHORITIES =
      Set.of("plugins.platform.manage", "plugins.manage");

  private static final Set<String> TENANT_VIEW_AUTHORITIES =
      Set.of("plugins.tenant.view", "plugins.tenant.manage", "plugins.manage");

  private static final Set<String> TENANT_MANAGE_AUTHORITIES =
      Set.of("plugins.tenant.manage", "plugins.manage");

  /** Requires platform or system governance privileges for mutating the global plugin catalog. */
  ActorScope requirePlatformAdmin() {
    AuthorizationContext context = requireContext();
    ActorScope actor = toActorScope(context);
    if (!actor.platformScope()) {
      throw new AccessDeniedException("仅系统或平台治理工作台允许管理全局插件目录");
    }
    if (!actor.platformElevated() && !hasAnyAuthority(actor.authorities(), PLATFORM_MANAGE_AUTHORITIES)) {
      throw new AccessDeniedException("缺少平台级插件治理管理权限");
    }
    return actor;
  }

  /** Requires platform or system scope with at least read access to plugin governance views. */
  ActorScope requirePlatformViewer() {
    AuthorizationContext context = requireContext();
    ActorScope actor = toActorScope(context);
    if (!actor.platformScope()) {
      throw new AccessDeniedException("仅系统或平台治理工作台允许查看平台插件目录与审计");
    }
    if (!actor.platformElevated() && !hasAnyAuthority(actor.authorities(), PLATFORM_VIEW_AUTHORITIES)) {
      throw new AccessDeniedException("缺少平台级插件治理查看权限");
    }
    return actor;
  }

  /** Requires platform or system scope with read access to plugin lifecycle audit trails. */
  ActorScope requirePlatformAuditViewer() {
    AuthorizationContext context = requireContext();
    ActorScope actor = toActorScope(context);
    if (!actor.platformScope()) {
      throw new AccessDeniedException("仅系统或平台治理工作台允许查看平台插件审计日志");
    }
    if (!actor.platformElevated()
        && !hasAnyAuthority(actor.authorities(), PLATFORM_AUDIT_VIEW_AUTHORITIES)) {
      throw new AccessDeniedException("缺少平台级插件审计查看权限");
    }
    return actor;
  }

  /** Requires tenant workspace owner/admin privileges for installing or uninstalling tenant plugins. */
  ActorScope requireTenantAdmin() {
    AuthorizationContext context = requireContext();
    ActorScope actor = toActorScope(context);
    if (actor.scopeType() != AuthorizationScopeType.TENANT || actor.tenantId() == null) {
      throw new AccessDeniedException("仅租户工作空间允许执行租户插件启停与装卸操作");
    }
    if (!actor.tenantElevated() && !hasAnyAuthority(actor.authorities(), TENANT_MANAGE_AUTHORITIES)) {
      throw new AccessDeniedException("仅租户管理员或拥有插件管理权限的成员可执行该操作");
    }
    return actor;
  }

  /** Requires tenant workspace privileges to browse the tenant plugin center catalog. */
  ActorScope requireTenantViewer() {
    AuthorizationContext context = requireContext();
    ActorScope actor = toActorScope(context);
    if (actor.scopeType() != AuthorizationScopeType.TENANT || actor.tenantId() == null) {
      throw new AccessDeniedException("仅租户工作空间允许查看租户插件中心");
    }
    if (!actor.tenantElevated()
        && !hasAnyAuthority(actor.authorities(), TENANT_VIEW_AUTHORITIES)) {
      throw new AccessDeniedException("缺少租户插件中心查看权限");
    }
    return actor;
  }

  /** Requires an authenticated member inside a tenant workspace (for runtime extension discovery). */
  ActorScope requireTenantMember() {
    AuthorizationContext context = requireContext();
    ActorScope actor = toActorScope(context);
    if (actor.scopeType() != AuthorizationScopeType.TENANT || actor.tenantId() == null) {
      throw new AccessDeniedException("缺少有效的租户工作空间上下文");
    }
    return actor;
  }

  /**
   * Resolves the current tenant member scope when the authenticated actor is inside a tenant
   * workspace, or returns {@link Optional#empty()} for non-tenant workspaces ({@code SYSTEM},
   * {@code PLATFORM}, {@code PERSONAL}) where tenant-installed plugins do not apply.
   */
  Optional<ActorScope> findCurrentTenantMember() {
    AuthorizationContext context = requireContext();
    if (context.getScopeType() != AuthorizationScopeType.TENANT) {
      return Optional.empty();
    }
    ActorScope actor = toActorScope(context);
    if (actor.tenantId() == null) {
      return Optional.empty();
    }
    return Optional.of(actor);
  }

  /** Resolves server-derived plugin capabilities for the current authenticated actor and scope. */
  PluginCapabilitiesView resolveCapabilities() {
    AuthorizationContext context = requireContext();
    AuthorizationScopeType scopeType = context.getScopeType();
    if (scopeType == AuthorizationScopeType.PERSONAL) {
      return new PluginCapabilitiesView(false, false, false, false, false, scopeType.name());
    }
    Set<String> authorities = collectAuthorities(context);
    if (scopeType == AuthorizationScopeType.SYSTEM || scopeType == AuthorizationScopeType.PLATFORM) {
      boolean elevated = AuthorizationScopeGuards.isGlobalAdministrator(context);
      boolean canManagePlatform =
          elevated || hasAnyAuthority(authorities, PLATFORM_MANAGE_AUTHORITIES);
      boolean canViewPlatform =
          canManagePlatform || hasAnyAuthority(authorities, PLATFORM_VIEW_AUTHORITIES);
      boolean canViewAudits =
          canViewPlatform || hasAnyAuthority(authorities, PLATFORM_AUDIT_VIEW_AUTHORITIES);
      return new PluginCapabilitiesView(
          canViewPlatform, canManagePlatform, canViewAudits, false, false, scopeType.name());
    }
    if (scopeType == AuthorizationScopeType.TENANT) {
      String tenantId = trimToNull(context.getAttribute("X-Tenant-Id"));
      if (tenantId == null) {
        return new PluginCapabilitiesView(false, false, false, false, false, scopeType.name());
      }
      boolean elevated =
          Boolean.TRUE.equals(context.getIsAdministrator())
              || context.getActorRole() == AuthorizationActorRole.TENANT_OWNER
              || context.getActorRole() == AuthorizationActorRole.TENANT_ADMIN;
      boolean canManageTenant = elevated || hasAnyAuthority(authorities, TENANT_MANAGE_AUTHORITIES);
      boolean canViewTenant =
          canManageTenant || hasAnyAuthority(authorities, TENANT_VIEW_AUTHORITIES);
      return new PluginCapabilitiesView(
          false, false, false, canViewTenant, canManageTenant, scopeType.name());
    }
    return new PluginCapabilitiesView(false, false, false, false, false, scopeType.name());
  }

  /**
   * Resolves the authorized target tenant ID for tenant-scoped discovery endpoints, enforcing
   * strict tenant isolation for tenant actors while permitting platform viewers to inspect a
   * specific tenant.
   */
  @Nullable
  String resolveTenantForDiscovery(final @Nullable String requestedTenantId) {
    AuthorizationContext context = requireContext();
    ActorScope actor = toActorScope(context);
    String normalizedRequested = trimToNull(requestedTenantId);
    if (actor.scopeType() == AuthorizationScopeType.TENANT) {
      if (actor.tenantId() == null) {
        throw new AccessDeniedException("缺少有效的租户工作空间上下文");
      }
      if (normalizedRequested != null && !actor.tenantId().equals(normalizedRequested)) {
        throw new AccessDeniedException("不允许跨租户查询插件远程扩展清单");
      }
      return actor.tenantId();
    }
    if (!actor.platformScope()) {
      throw new AccessDeniedException("缺少有效的租户或平台治理上下文");
    }
    if (!actor.platformElevated()
        && !hasAnyAuthority(actor.authorities(), PLATFORM_VIEW_AUTHORITIES)) {
      throw new AccessDeniedException("缺少平台级插件治理查看权限");
    }
    return normalizedRequested;
  }

  private AuthorizationContext requireContext() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null || trimToNull(context.getUserId()) == null || context.getScopeType() == null) {
      throw new AccessDeniedException("缺少当前用户或工作空间上下文");
    }
    return context;
  }

  private ActorScope toActorScope(final AuthorizationContext context) {
    AuthorizationScopeType scopeType = context.getScopeType();
    if (scopeType == AuthorizationScopeType.PERSONAL) {
      throw new PluginRegistryException(
          403,
          "PLUGIN_SCOPE_UNSUPPORTED",
          "plugin.error.scopeUnsupported",
          "个人空间不支持插件安装与扩展治理功能");
    }
    String tenantId = null;
    if (scopeType == AuthorizationScopeType.TENANT) {
      tenantId = trimToNull(context.getAttribute("X-Tenant-Id"));
      if (tenantId == null) {
        throw new AccessDeniedException("缺少工作空间租户标识");
      }
    }
    boolean platformScope =
        scopeType == AuthorizationScopeType.SYSTEM || scopeType == AuthorizationScopeType.PLATFORM;
    boolean platformElevated =
        platformScope && AuthorizationScopeGuards.isGlobalAdministrator(context);
    boolean tenantElevated =
        scopeType == AuthorizationScopeType.TENANT
            && (Boolean.TRUE.equals(context.getIsAdministrator())
                || context.getActorRole() == AuthorizationActorRole.TENANT_OWNER
                || context.getActorRole() == AuthorizationActorRole.TENANT_ADMIN);
    Set<String> authorities = collectAuthorities(context);
    String operatorName = resolveOperatorName(context);
    return new ActorScope(
        context.getUserId().trim(),
        operatorName,
        scopeType,
        tenantId,
        platformScope,
        platformElevated,
        tenantElevated,
        Set.copyOf(authorities));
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

  private static String resolveOperatorName(final AuthorizationContext context) {
    String fromAttr = trimToNull(context.getAttribute("X-User-Name"));
    if (fromAttr != null) {
      return fromAttr;
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && trimToNull(authentication.getName()) != null) {
      return authentication.getName().trim();
    }
    return context.getUserId().trim();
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

  record ActorScope(
      String userId,
      String operatorName,
      AuthorizationScopeType scopeType,
      String tenantId,
      boolean platformScope,
      boolean platformElevated,
      boolean tenantElevated,
      Set<String> authorities) {}
}
