package org.simplepoint.plugin.infra.service;

import java.util.LinkedHashSet;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraCapabilitiesView;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Enforces strict {@code SYSTEM}-workspace access and authority gates for infrastructure APIs. */
@Component
class InfraActorAccess {

  InfraCapabilitiesView resolveCapabilities() {
    ActorScope actor = currentActorOrNull();
    if (actor == null || actor.scopeType() != AuthorizationScopeType.SYSTEM) {
      return new InfraCapabilitiesView(
          actor == null ? "NONE" : actor.scopeType().name(),
          false,
          false,
          false,
          false,
          false,
          false,
          false,
          false,
          false,
          false,
          false,
          false,
          false,
          false);
    }
    return new InfraCapabilitiesView(
        actor.scopeType().name(),
        hasAuthority(actor, "infra.cockpit.view"),
        hasAuthority(actor, "infra.providers.view"),
        hasAuthority(actor, "infra.providers.manage"),
        hasAuthority(actor, "infra.services.view"),
        hasAuthority(actor, "infra.routes.view"),
        hasAuthority(actor, "infra.routes.refresh"),
        hasAuthority(actor, "infra.mq.view"),
        hasAuthority(actor, "infra.mq.operate"),
        hasAuthority(actor, "infra.events.replay"),
        hasAuthority(actor, "infra.config.view"),
        hasAuthority(actor, "infra.config.edit"),
        hasAuthority(actor, "infra.config.delete"),
        hasAuthority(actor, "infra.config.rollback"),
        hasAuthority(actor, "infra.config.refresh"));
  }

  ActorScope requireSystemAuthority(final String requiredAuthority) {
    ActorScope actor = currentActorOrNull();
    if (actor == null || actor.scopeType() != AuthorizationScopeType.SYSTEM) {
      throw new AccessDeniedException("基础设施监控与运维功能仅限 SYSTEM 系统工作空间访问");
    }
    if (!hasAuthority(actor, requiredAuthority)) {
      throw new AccessDeniedException("缺少系统运维权限: " + requiredAuthority);
    }
    return actor;
  }

  ActorScope requireAnySystemView() {
    ActorScope actor = currentActorOrNull();
    if (actor == null || actor.scopeType() != AuthorizationScopeType.SYSTEM) {
      throw new AccessDeniedException("基础设施监控与运维功能仅限 SYSTEM 系统工作空间访问");
    }
    if (actor.administrator()
        || actor.authorities().contains("infra.cockpit.view")
        || actor.authorities().contains("infra.services.view")
        || actor.authorities().contains("infra.routes.view")
        || actor.authorities().contains("infra.mq.view")
        || actor.authorities().contains("infra.config.view")
        || actor.authorities().contains("infra.providers.view")) {
      return actor;
    }
    throw new AccessDeniedException("缺少系统基础设施监控查看权限");
  }

  boolean hasAuthority(final ActorScope actor, final String authority) {
    if (actor == null || actor.scopeType() != AuthorizationScopeType.SYSTEM) {
      return false;
    }
    return actor.administrator() || actor.authorities().contains(authority);
  }

  @Nullable ActorScope currentActorOrNull() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null || context.getUserId() == null || context.getScopeType() == null) {
      return null;
    }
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
    boolean admin =
        Boolean.TRUE.equals(context.getIsAdministrator())
            || authorities.contains("ROLE_Administrator");
    String operatorName = trimToNull(context.getAttribute("X-User-Name"));
    if (operatorName == null) {
      operatorName = context.getUserId();
    }
    return new ActorScope(
        context.getUserId(),
        operatorName,
        context.getScopeType(),
        admin,
        Set.copyOf(authorities));
  }

  static @Nullable String trimToNull(final @Nullable String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    return value.trim();
  }

  record ActorScope(
      String userId,
      String operatorName,
      AuthorizationScopeType scopeType,
      boolean administrator,
      Set<String> authorities) {}
}
