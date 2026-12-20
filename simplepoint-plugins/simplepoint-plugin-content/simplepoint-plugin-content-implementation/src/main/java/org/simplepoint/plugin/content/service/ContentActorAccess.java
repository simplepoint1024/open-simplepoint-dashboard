package org.simplepoint.plugin.content.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.content.api.ContentErrorCode;
import org.simplepoint.plugin.content.api.ContentException;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Resolves the authenticated actor's authoritative workspace scope, tenant ID, display identity,
 * department membership, and granted authorities without ever trusting client-supplied headers.
 */
@Component
public class ContentActorAccess {

  private final ContactsDirectory contactsDirectory;

  /** Creates the actor access resolver backed by the contacts directory. */
  public ContentActorAccess(final ContactsDirectory contactsDirectory) {
    this.contactsDirectory = contactsDirectory;
  }

  /** Immutable snapshot of the current authenticated actor. */
  public record Actor(
      String userId,
      String displayName,
      @Nullable String departmentId,
      @Nullable String departmentName,
      String scopeType,
      @Nullable String tenantId,
      boolean administrator,
      Set<String> authorities,
      Set<String> roles) {

    /** Returns whether the actor holds the requested authority or is a global administrator. */
    public boolean hasAuthority(final String authority) {
      return administrator || (authority != null && authorities.contains(authority));
    }

    /** Returns whether the actor can read content belonging to the given scope and tenant. */
    public boolean canAccessScope(final String entityScope, final @Nullable String entityTenantId) {
      if ("PLATFORM".equalsIgnoreCase(entityScope)) {
        return true;
      }
      return tenantId != null && tenantId.equals(entityTenantId);
    }

    /** Returns whether the actor can manage content belonging to the given scope and tenant. */
    public boolean canManageScope(final String entityScope, final @Nullable String entityTenantId) {
      if ("PLATFORM".equalsIgnoreCase(scopeType)) {
        return "PLATFORM".equalsIgnoreCase(entityScope);
      }
      return "TENANT".equalsIgnoreCase(entityScope)
          && tenantId != null
          && tenantId.equals(entityTenantId);
    }
  }

  /** Resolves the current actor and rejects unauthenticated or unsupported scopes. */
  public Actor requireActor() {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    if (ctx == null || isBlank(ctx.getUserId())) {
      throw new ContentException(ContentErrorCode.CONTENT_ACCESS_DENIED, "请先登录后访问企业内容中心");
    }
    AuthorizationScopeType rawScope = ctx.getScopeType();
    String tenantId = trimToNull(ctx.getAttribute("X-Tenant-Id"));
    String scopeType;
    if (rawScope == AuthorizationScopeType.PLATFORM || rawScope == AuthorizationScopeType.SYSTEM) {
      scopeType = "PLATFORM";
      tenantId = null;
    } else if (tenantId != null) {
      scopeType = "TENANT";
    } else {
      scopeType = "PLATFORM";
    }
    Set<String> authorities = new LinkedHashSet<>();
    if (ctx.getResources() != null) {
      authorities.addAll(ctx.getResources());
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && authentication.getAuthorities() != null) {
      for (GrantedAuthority ga : authentication.getAuthorities()) {
        if (ga != null && ga.getAuthority() != null) {
          authorities.add(ga.getAuthority());
        }
      }
    }
    boolean admin =
        AuthorizationScopeGuards.isGlobalAdministrator(ctx)
            || authorities.contains("ROLE_Administrator");
    Set<String> roles = new LinkedHashSet<>();
    if (ctx.getRoles() != null) {
      roles.addAll(ctx.getRoles());
    }

    String displayName = firstNonBlank(ctx.getAttribute("X-User-Name"), ctx.getUserId());
    String departmentId = trimToNull(ctx.getAttribute("X-Org-Dept-Id"));
    String departmentName = null;

    if (tenantId != null && contactsDirectory != null) {
      try {
        MemberSnapshot member =
            contactsDirectory.findActiveMember(tenantId, ctx.getUserId()).orElse(null);
        if (member != null) {
          displayName =
              firstNonBlank(member.explicitName(), member.nickname(), member.email(), displayName);
          if (isBlank(departmentId)) {
            departmentId = trimToNull(member.orgId());
          }
          departmentName = trimToNull(member.orgName());
        }
      } catch (RuntimeException ignored) {
        // Degrade cleanly if directory is temporarily unreachable.
      }
    }

    return new Actor(
        ctx.getUserId().trim(),
        displayName,
        departmentId,
        departmentName,
        scopeType,
        tenantId,
        admin,
        Set.copyOf(authorities),
        Set.copyOf(roles));
  }

  /** Checks whether the actor is included in a published item's audience targeting. */
  public boolean matchesAudience(
      final Actor actor, final String audienceType, final List<String> audienceIds) {
    if (actor.administrator()) {
      return true;
    }
    String normalized = audienceType == null ? "ALL" : audienceType.trim().toUpperCase(Locale.ROOT);
    if ("ALL".equals(normalized) || audienceIds == null || audienceIds.isEmpty()) {
      return true;
    }
    return switch (normalized) {
      case "USER" -> audienceIds.contains(actor.userId());
      case "DEPARTMENT" ->
          actor.departmentId() != null && audienceIds.contains(actor.departmentId());
      case "ROLE" -> audienceIds.stream().anyMatch(actor.roles()::contains);
      default -> true;
    };
  }

  /** Resolves the list of target member snapshots for notification fan-out and ack target counts. */
  public List<MemberSnapshot> resolveTargetMembers(
      final @Nullable String tenantId, final String audienceType, final List<String> audienceIds) {
    if (tenantId == null || contactsDirectory == null) {
      return List.of();
    }
    try {
      List<MemberSnapshot> all = contactsDirectory.listActiveMembers(tenantId);
      if (all == null || all.isEmpty()) {
        return List.of();
      }
      String normalized = audienceType == null ? "ALL" : audienceType.trim().toUpperCase(Locale.ROOT);
      if ("ALL".equals(normalized) || audienceIds == null || audienceIds.isEmpty()) {
        return all;
      }
      return switch (normalized) {
        case "USER" -> all.stream().filter(m -> audienceIds.contains(m.userId())).toList();
        case "DEPARTMENT" ->
            all.stream().filter(m -> m.orgId() != null && audienceIds.contains(m.orgId())).toList();
        default -> all;
      };
    } catch (RuntimeException ignored) {
      return List.of();
    }
  }

  /** Resolves department name by ID inside a tenant when issuing department is selected by ID. */
  public @Nullable String resolveDepartmentName(
      final @Nullable String tenantId, final @Nullable String departmentId) {
    if (tenantId == null || isBlank(departmentId) || contactsDirectory == null) {
      return null;
    }
    try {
      return contactsDirectory.listEnabledOrganizations(tenantId).stream()
          .filter(org -> Objects.equals(org.id(), departmentId.trim()))
          .map(org -> org.name())
          .findFirst()
          .orElse(null);
    } catch (RuntimeException ignored) {
      return null;
    }
  }

  private static String firstNonBlank(final String... values) {
    for (String value : values) {
      if (!isBlank(value)) {
        return value.trim();
      }
    }
    return "未知用户";
  }

  private static boolean isBlank(final @Nullable String value) {
    return value == null || value.isBlank();
  }

  private static @Nullable String trimToNull(final @Nullable String value) {
    return isBlank(value) ? null : value.trim();
  }
}
