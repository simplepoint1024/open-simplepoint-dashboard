package org.simplepoint.plugin.settings.service;

import java.util.LinkedHashSet;
import java.util.Set;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.settings.api.SystemSettingException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Enforces {@link AuthorizationScopeType#SYSTEM} workspace isolation and fine-grained
 * {@code system.settings.*} authorities for system settings management operations.
 */
final class SystemSettingAccessGuard {

  static final String AUTHORITY_VIEW = "system.settings.view";
  static final String AUTHORITY_MANAGE = "system.settings.manage";

  private static final int MAX_ACTOR_FIELD_LENGTH = 128;

  private SystemSettingAccessGuard() {}

  static ActorIdentity requireViewAccess() {
    return requireSystemAccess(false);
  }

  static ActorIdentity requireManageAccess() {
    return requireSystemAccess(true);
  }

  private static ActorIdentity requireSystemAccess(final boolean manageRequired) {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null
        || isBlank(context.getUserId())
        || context.getScopeType() != AuthorizationScopeType.SYSTEM) {
      throw SystemSettingException.forbidden(
          "SETTINGS_SYSTEM_SCOPE_REQUIRED",
          "settings.error.systemScopeRequired",
          "仅系统工作台允许访问系统参数设置");
    }
    Set<String> authorities = collectAuthorities(context);
    boolean isSystemAdmin =
        AuthorizationScopeGuards.isSystemAdministrator(context)
            || authorities.contains("ROLE_Administrator");
    boolean permitted =
        isSystemAdmin
            || (manageRequired
                ? authorities.contains(AUTHORITY_MANAGE)
                : (authorities.contains(AUTHORITY_VIEW) || authorities.contains(AUTHORITY_MANAGE)));
    if (!permitted) {
      String missing = manageRequired ? AUTHORITY_MANAGE : AUTHORITY_VIEW;
      throw SystemSettingException.forbidden(
          "SETTINGS_FORBIDDEN",
          "settings.error.forbidden",
          "缺少系统参数操作权限: " + missing);
    }
    String userId = truncate(context.getUserId().trim(), MAX_ACTOR_FIELD_LENGTH);
    String displayName = resolveDisplayName(context, userId);
    return new ActorIdentity(userId, displayName);
  }

  private static Set<String> collectAuthorities(final AuthorizationContext context) {
    Set<String> authorities = new LinkedHashSet<>();
    if (context.getResources() != null) {
      authorities.addAll(context.getResources());
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && authentication.getAuthorities() != null) {
      for (GrantedAuthority authority : authentication.getAuthorities()) {
        if (authority != null && authority.getAuthority() != null) {
          authorities.add(authority.getAuthority());
        }
      }
    }
    return authorities;
  }

  private static String resolveDisplayName(
      final AuthorizationContext context, final String fallbackUserId) {
    String[] candidateAttributes = {
      "X-User-Name", "username", "preferred_username", "nickname", "name"
    };
    for (String attr : candidateAttributes) {
      String candidate = context.getAttribute(attr);
      if (!isBlank(candidate)) {
        return truncate(candidate.trim(), MAX_ACTOR_FIELD_LENGTH);
      }
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && !isBlank(authentication.getName())) {
      return truncate(authentication.getName().trim(), MAX_ACTOR_FIELD_LENGTH);
    }
    return fallbackUserId;
  }

  private static boolean isBlank(final String value) {
    return value == null || value.isBlank();
  }

  private static String truncate(final String value, final int maxLength) {
    return value.length() <= maxLength ? value : value.substring(0, maxLength);
  }

  record ActorIdentity(String userId, String displayName) {}
}
