package org.simplepoint.plugin.mail.service;

import java.util.LinkedHashSet;
import java.util.Set;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.mail.api.MailException;
import org.simplepoint.plugin.mail.api.model.MailScopeType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Resolves the active mail actor, authorization scope ({@code SYSTEM}, {@code PLATFORM}, or
 * {@code TENANT}), tenant boundary, and fine-grained mail capabilities.
 */
@Component
class MailActorAccess {

  private static final Set<String> ACCOUNT_VIEW_AUTHORITIES =
      Set.of("mail.accounts.view", "mail.accounts.manage", "mail.accounts.test");

  private static final Set<String> ACCOUNT_MANAGE_AUTHORITIES = Set.of("mail.accounts.manage");

  private static final Set<String> ACCOUNT_TEST_AUTHORITIES =
      Set.of("mail.accounts.test", "mail.accounts.manage");

  private static final Set<String> ACCOUNT_OPTION_AUTHORITIES =
      Set.of(
          "mail.management.view",
          "mail.manage",
          "mail.send",
          "mail.accounts.options",
          "mail.accounts.view",
          "mail.accounts.manage",
          "mail.messages.send",
          "mail.messages.view",
          "mail.templates.manage",
          "mail.templates.view");

  private static final Set<String> TEMPLATE_VIEW_AUTHORITIES =
      Set.of(
          "mail.management.view",
          "mail.manage",
          "mail.send",
          "mail.templates.manage",
          "mail.templates.view",
          "mail.messages.send");

  private static final Set<String> TEMPLATE_MANAGE_AUTHORITIES =
      Set.of("mail.manage", "mail.templates.manage");

  private static final Set<String> MESSAGE_VIEW_AUTHORITIES =
      Set.of(
          "mail.management.view",
          "mail.manage",
          "mail.send",
          "mail.messages.view",
          "mail.messages.send");

  private static final Set<String> MESSAGE_SEND_AUTHORITIES =
      Set.of("mail.manage", "mail.send", "mail.messages.send");

  ActorScope requireSystemAdmin() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    AuthorizationScopeGuards.requireSystemAdministrator(context);
    return toActorScope(context);
  }

  ActorScope requireAccountViewAccess() {
    return requireSystemScopeAuthority(ACCOUNT_VIEW_AUTHORITIES, "缺少查看发信账号的权限");
  }

  ActorScope requireAccountManageAccess() {
    return requireSystemScopeAuthority(ACCOUNT_MANAGE_AUTHORITIES, "缺少维护发信账号的权限");
  }

  ActorScope requireAccountTestAccess() {
    return requireSystemScopeAuthority(ACCOUNT_TEST_AUTHORITIES, "缺少测试发信账号的权限");
  }

  ActorScope requireAccountOptionsAccess() {
    return requireAnyAuthority(ACCOUNT_OPTION_AUTHORITIES, "缺少查看发信账号选项的权限");
  }

  ActorScope requireTemplateViewAccess() {
    return requireAnyAuthority(TEMPLATE_VIEW_AUTHORITIES, "缺少查看邮件模板的权限");
  }

  ActorScope requireTemplateManageAccess() {
    return requireAnyAuthority(TEMPLATE_MANAGE_AUTHORITIES, "缺少管理邮件模板的权限");
  }

  ActorScope requireMessageViewAccess() {
    return requireAnyAuthority(MESSAGE_VIEW_AUTHORITIES, "缺少查看邮件发送记录的权限");
  }

  ActorScope requireMessageSendAccess() {
    return requireAnyAuthority(MESSAGE_SEND_AUTHORITIES, "缺少发送邮件的权限");
  }

  boolean canManageAccounts(final ActorScope actor) {
    return actor.elevated() || hasAnyAuthority(actor.authorities(), ACCOUNT_MANAGE_AUTHORITIES);
  }

  boolean canTestAccounts(final ActorScope actor) {
    return actor.elevated() || hasAnyAuthority(actor.authorities(), ACCOUNT_TEST_AUTHORITIES);
  }

  boolean canViewMessages(final ActorScope actor) {
    return actor.elevated() || hasAnyAuthority(actor.authorities(), MESSAGE_VIEW_AUTHORITIES);
  }

  boolean canSendMessages(final ActorScope actor) {
    return actor.elevated() || hasAnyAuthority(actor.authorities(), MESSAGE_SEND_AUTHORITIES);
  }

  boolean canViewTemplates(final ActorScope actor) {
    return actor.elevated() || hasAnyAuthority(actor.authorities(), TEMPLATE_VIEW_AUTHORITIES);
  }

  boolean canManageTemplates(final ActorScope actor) {
    return actor.elevated() || hasAnyAuthority(actor.authorities(), TEMPLATE_MANAGE_AUTHORITIES);
  }

  private ActorScope requireSystemScopeAuthority(
      final Set<String> allowedAuthorities, final String deniedMessage) {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null || context.getScopeType() != AuthorizationScopeType.SYSTEM) {
      throw new AccessDeniedException("仅系统工作台允许维护邮件发信账号");
    }
    ActorScope actor = toActorScope(context);
    if (!actor.elevated() && !hasAnyAuthority(actor.authorities(), allowedAuthorities)) {
      throw new AccessDeniedException(deniedMessage);
    }
    return actor;
  }

  private ActorScope requireAnyAuthority(
      final Set<String> allowedAuthorities, final String deniedMessage) {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    ActorScope actor = toActorScope(context);
    if (!actor.elevated() && !hasAnyAuthority(actor.authorities(), allowedAuthorities)) {
      throw new AccessDeniedException(deniedMessage);
    }
    return actor;
  }

  private ActorScope toActorScope(final AuthorizationContext context) {
    if (context == null || context.getUserId() == null || context.getScopeType() == null) {
      throw new AccessDeniedException("缺少当前用户或工作空间上下文");
    }
    AuthorizationScopeType rawScope = context.getScopeType();
    if (rawScope == AuthorizationScopeType.PERSONAL) {
      throw new MailException(
          403,
          "MAIL_SCOPE_UNSUPPORTED",
          "mail.error.scopeUnsupported",
          "个人空间不支持邮件管理与发送功能");
    }
    MailScopeType scopeType = mapScope(rawScope);
    String tenantId = null;
    if (scopeType == MailScopeType.TENANT) {
      tenantId = trimToNull(context.getAttribute("X-Tenant-Id"));
      if (tenantId == null) {
        throw new AccessDeniedException("缺少工作空间租户标识");
      }
    }
    Set<String> authorities = collectAuthorities(context);
    boolean elevated = isElevated(context, scopeType);
    String operatorName = resolveOperatorName(context);
    return new ActorScope(
        context.getUserId(), operatorName, scopeType, tenantId, elevated, Set.copyOf(authorities));
  }

  private static MailScopeType mapScope(final AuthorizationScopeType scopeType) {
    return switch (scopeType) {
      case SYSTEM -> MailScopeType.SYSTEM;
      case PLATFORM -> MailScopeType.PLATFORM;
      case TENANT -> MailScopeType.TENANT;
      default -> throw new MailException(
          403,
          "MAIL_SCOPE_UNSUPPORTED",
          "mail.error.scopeUnsupported",
          "不支持的授权作用域: " + scopeType);
    };
  }

  private static boolean isElevated(
      final AuthorizationContext context, final MailScopeType scopeType) {
    if (scopeType == MailScopeType.SYSTEM) {
      return AuthorizationScopeGuards.isSystemAdministrator(context);
    }
    if (scopeType == MailScopeType.PLATFORM) {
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

  record ActorScope(
      String userId,
      String operatorName,
      MailScopeType scopeType,
      String tenantId,
      boolean elevated,
      Set<String> authorities) {}
}
