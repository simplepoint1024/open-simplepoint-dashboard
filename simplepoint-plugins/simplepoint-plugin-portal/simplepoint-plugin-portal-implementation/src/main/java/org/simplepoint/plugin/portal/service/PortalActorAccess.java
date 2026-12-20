package org.simplepoint.plugin.portal.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels.AuthorityMatch;
import org.simplepoint.plugin.portal.api.PortalModels.PortalCapabilitiesView;
import org.simplepoint.plugin.portal.api.entity.PortalDefinitionEntity;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Resolves the active portal actor, workspace scope, fine-grained portal capabilities, and tenant
 * organization membership ancestry.
 */
final class PortalActorAccess {

  private final ContactsDirectory directory;

  PortalActorAccess(final ContactsDirectory directory) {
    this.directory = directory;
  }

  ActorScope currentActor() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null || context.getUserId() == null || context.getScopeType() == null) {
      throw new AccessDeniedException("缺少当前用户或工作空间上下文");
    }
    AuthorizationScopeType scopeType = context.getScopeType();
    String tenantId = resolveTenantId(context, scopeType);
    final String workspace = scopeType.name() + ":" + tenantId;

    Set<String> authorities = collectAuthorities(context);
    Set<String> roles = new LinkedHashSet<>();
    if (context.getRoles() != null) {
      roles.addAll(context.getRoles());
    }
    boolean isAdmin =
        Boolean.TRUE.equals(context.getIsAdministrator())
            || authorities.contains("ROLE_Administrator");
    return new ActorScope(
        context.getUserId(),
        scopeType,
        context.getActorRole(),
        tenantId,
        workspace,
        isAdmin,
        Set.copyOf(roles),
        Set.copyOf(authorities));
  }

  PortalCapabilitiesView buildCapabilities(final ActorScope actor) {
    if (actor.scopeType() == AuthorizationScopeType.PERSONAL) {
      return PortalCapabilitiesView.runtimeOnly("PERSONAL", true, true, true);
    }
    boolean elevated =
        actor.isAdministrator()
            || (actor.scopeType() == AuthorizationScopeType.TENANT
                && (actor.actorRole() == AuthorizationActorRole.TENANT_OWNER
                    || isTenantOwner(actor)));
    Set<String> auth = actor.authorities();
    boolean hasAnyGranularManage =
        auth.contains("portal.manage.view")
            || auth.contains("portal.manage.create")
            || auth.contains("portal.manage.edit")
            || auth.contains("portal.manage.publish")
            || auth.contains("portal.manage.archive")
            || auth.contains("portal.manage.delete")
            || auth.contains("portal.manage.duplicate")
            || auth.contains("portal.manage.preview")
            || auth.contains("portal.manage.revisions")
            || auth.contains("portal.manage.navigation");
    boolean runtimeSwitch = elevated || auth.contains("portal.runtime.switch");
    boolean runtimeCustomize = elevated || auth.contains("portal.runtime.customize");
    boolean runtimeReset = elevated || auth.contains("portal.runtime.reset");
    return new PortalCapabilitiesView(
        actor.scopeType().name(),
        true,
        runtimeSwitch,
        runtimeCustomize,
        runtimeReset,
        elevated || auth.contains("portal.manage") || hasAnyGranularManage,
        elevated || auth.contains("portal.manage.create"),
        elevated || auth.contains("portal.manage.edit"),
        elevated || auth.contains("portal.manage.publish"),
        elevated || auth.contains("portal.manage.archive"),
        elevated || auth.contains("portal.manage.delete"),
        elevated || auth.contains("portal.manage.duplicate"),
        elevated || auth.contains("portal.manage.preview"),
        elevated || auth.contains("portal.manage.revisions"),
        actor.scopeType() == AuthorizationScopeType.TENANT
            && (elevated || auth.contains("portal.manage.navigation")));
  }

  boolean hasPortalCustomizePermission(
      final ActorScope actor,
      final PortalDefinitionEntity portal,
      final PortalCapabilitiesView caps) {
    return caps.runtimeCustomize();
  }

  ActorScope requirePortalPermission(final String permissionCode) {
    ActorScope actor = currentActor();
    if (actor.scopeType() == AuthorizationScopeType.PERSONAL) {
      throw new PortalException(
          403,
          "PORTAL_SCOPE_UNSUPPORTED",
          "portal.error.scopeUnsupported",
          "个人空间不支持管理企业级门户配置");
    }
    PortalCapabilitiesView caps = buildCapabilities(actor);
    boolean allowed =
        switch (permissionCode) {
          case "portal.manage.view" -> caps.manageView();
          case "portal.manage.create" -> caps.manageCreate();
          case "portal.manage.edit" -> caps.manageEdit();
          case "portal.manage.publish" -> caps.managePublish();
          case "portal.manage.archive" -> caps.manageArchive();
          case "portal.manage.delete" -> caps.manageDelete();
          case "portal.manage.duplicate" -> caps.manageDuplicate();
          case "portal.manage.preview" -> caps.managePreview();
          case "portal.manage.revisions" -> caps.manageRevisions();
          case "portal.manage.navigation" -> caps.manageNavigation();
          default -> false;
        };
    if (!allowed) {
      throw new AccessDeniedException("缺少门户操作权限: " + permissionCode);
    }
    return actor;
  }

  boolean isTenantOwner(final ActorScope actor) {
    if (actor.scopeType() != AuthorizationScopeType.TENANT || actor.tenantId() == null) {
      return false;
    }
    Optional<TenantSummary> tenant = directory.findTenant(actor.tenantId());
    return tenant.isPresent() && actor.userId().equals(tenant.get().ownerId());
  }

  boolean hasAllRequiredAuthorities(
      final ActorScope actor, final List<String> requiredAuthorities) {
    return hasRequiredAuthorities(actor, requiredAuthorities, AuthorityMatch.ALL);
  }

  boolean hasRequiredAuthorities(
      final ActorScope actor,
      final List<String> requiredAuthorities,
      final AuthorityMatch matchMode) {
    if (requiredAuthorities == null || requiredAuthorities.isEmpty()) {
      return true;
    }
    List<String> normalized =
        requiredAuthorities.stream()
            .filter(auth -> auth != null && !auth.isBlank())
            .map(String::trim)
            .toList();
    if (normalized.isEmpty()) {
      return true;
    }
    if (actor.isAdministrator() || actor.actorRole() == AuthorizationActorRole.TENANT_OWNER) {
      return true;
    }
    AuthorityMatch effectiveMode = matchMode == null ? AuthorityMatch.ALL : matchMode;
    if (effectiveMode == AuthorityMatch.ANY) {
      for (String required : normalized) {
        if (actor.authorities().contains(required)) {
          return true;
        }
      }
      return false;
    }
    for (String required : normalized) {
      if (!actor.authorities().contains(required)) {
        return false;
      }
    }
    return true;
  }

  Set<String> resolveActorRoleTokens(final ActorScope actor) {
    Set<String> tokens = new HashSet<>();
    for (String role : actor.roles()) {
      String norm = normalizeRoleToken(role);
      if (norm != null) {
        tokens.add(norm);
      }
    }
    for (String auth : actor.authorities()) {
      if (auth != null && auth.startsWith("ROLE_")) {
        String norm = normalizeRoleToken(auth);
        if (norm != null) {
          tokens.add(norm);
        }
      }
    }
    if (actor.actorRole() == AuthorizationActorRole.TENANT_OWNER) {
      tokens.add("TENANT_OWNER");
      tokens.add("OWNER");
    }
    if (actor.isAdministrator()) {
      tokens.add("ADMINISTRATOR");
    }
    return tokens;
  }

  MemberOrgContext resolveMemberOrgContext(final ActorScope actor) {
    if (actor.tenantId() == null) {
      return new MemberOrgContext(null, Set.of());
    }
    Optional<MemberSnapshot> member = directory.findActiveMember(actor.tenantId(), actor.userId());
    String directOrgId =
        member.map(MemberSnapshot::orgId).map(PortalDocumentSupport::trimToNull).orElse(null);
    return resolveOrgAncestors(actor.tenantId(), directOrgId);
  }

  MemberOrgContext resolveSimulatedOrgContext(final String tenantId, final String directOrgId) {
    return resolveOrgAncestors(tenantId, directOrgId);
  }

  static String normalizeRoleToken(final String raw) {
    String trimmed = PortalDocumentSupport.trimToNull(raw);
    if (trimmed == null) {
      return null;
    }
    String upper = trimmed.toUpperCase(Locale.ROOT);
    if (upper.startsWith("ROLE_")) {
      upper = upper.substring(5);
    }
    return upper.isEmpty() ? null : upper;
  }

  private MemberOrgContext resolveOrgAncestors(final String tenantId, final String directOrgId) {
    if (tenantId == null || directOrgId == null) {
      return new MemberOrgContext(null, Set.of());
    }
    List<OrganizationNode> allOrgs = directory.listEnabledOrganizations(tenantId);
    Map<String, OrganizationNode> byId = new HashMap<>();
    for (OrganizationNode node : allOrgs) {
      byId.put(node.id(), node);
    }
    Set<String> chain = new LinkedHashSet<>();
    String cursor = directOrgId;
    int guard = 0;
    while (cursor != null && chain.add(cursor) && guard++ < 64) {
      OrganizationNode node = byId.get(cursor);
      cursor = node == null ? null : PortalDocumentSupport.trimToNull(node.parentId());
    }
    return new MemberOrgContext(directOrgId, Set.copyOf(chain));
  }

  private static String resolveTenantId(
      final AuthorizationContext context, final AuthorizationScopeType scopeType) {
    if (scopeType == AuthorizationScopeType.SYSTEM) {
      return "__system__";
    }
    if (scopeType == AuthorizationScopeType.PLATFORM) {
      return "__platform__";
    }
    String tenantId = PortalDocumentSupport.trimToNull(context.getAttribute("X-Tenant-Id"));
    if (tenantId == null) {
      throw new AccessDeniedException("缺少工作空间租户标识");
    }
    return tenantId;
  }

  private static Set<String> collectAuthorities(final AuthorizationContext context) {
    Set<String> authorities = new LinkedHashSet<>();
    if (context.getResources() != null) {
      authorities.addAll(context.getResources());
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && authentication.getAuthorities() != null) {
      for (GrantedAuthority ga : authentication.getAuthorities()) {
        if (ga != null && ga.getAuthority() != null) {
          authorities.add(ga.getAuthority());
        }
      }
    }
    return authorities;
  }

  record ActorScope(
      String userId,
      AuthorizationScopeType scopeType,
      AuthorizationActorRole actorRole,
      String tenantId,
      String workspace,
      boolean isAdministrator,
      Set<String> roles,
      Set<String> authorities) {}

  record MemberOrgContext(String directOrgId, Set<String> selfAndAncestorOrgIds) {}
}
