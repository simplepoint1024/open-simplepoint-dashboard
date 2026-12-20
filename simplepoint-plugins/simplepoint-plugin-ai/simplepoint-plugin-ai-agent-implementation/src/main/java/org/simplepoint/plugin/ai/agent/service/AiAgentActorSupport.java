package org.simplepoint.plugin.ai.agent.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.ai.agent.api.AiAgentErrorCode;
import org.simplepoint.plugin.ai.agent.api.AiAgentException;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiPageView;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Authoritative actor resolution, scope checks, JSON codecs, and paging utilities for {@code ai-agent}. */
@Component
public class AiAgentActorSupport {

  private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

  public record Actor(
      String userId,
      String displayName,
      String scopeType,
      @Nullable String tenantId,
      @Nullable String contextId,
      boolean administrator,
      Set<String> authorities) {

    public boolean hasAuthority(final @Nullable String authority) {
      if (authority == null || authority.isBlank()) {
        return true;
      }
      return administrator || authorities.contains(authority);
    }

    public boolean canManageOwned(final String entityScope, final @Nullable String entityTenantId) {
      if ("SYSTEM".equalsIgnoreCase(scopeType)) {
        return "SYSTEM".equalsIgnoreCase(entityScope);
      }
      return "TENANT".equalsIgnoreCase(entityScope)
          && tenantId != null
          && tenantId.equals(entityTenantId);
    }
  }

  public Actor requireActor() {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    if (ctx == null || ctx.getUserId() == null || ctx.getUserId().isBlank()) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_ACCESS_DENIED, "请先登录后使用 AI 能力");
    }
    AuthorizationScopeType rawScope = ctx.getScopeType();
    String tenantId = trimToNull(ctx.getAttribute("X-Tenant-Id"));
    String scopeType =
        (rawScope == AuthorizationScopeType.SYSTEM
                || rawScope == AuthorizationScopeType.PLATFORM
                || tenantId == null)
            ? "SYSTEM"
            : "TENANT";
    if ("SYSTEM".equals(scopeType)) {
      tenantId = null;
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
    String displayName = trimToNull(ctx.getAttribute("X-User-Name"));
    if (displayName == null) {
      displayName = ctx.getUserId().trim();
    }
    return new Actor(
        ctx.getUserId().trim(),
        displayName,
        scopeType,
        tenantId,
        trimToNull(ctx.getContextId()),
        admin,
        Set.copyOf(authorities));
  }

  public static void requireAuthority(final Actor actor, final String authority) {
    if (!actor.hasAuthority(authority)) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_ACCESS_DENIED);
    }
  }

  public static String requireText(
      final @Nullable String value, final String fieldLabel, final int maxLen) {
    String trimmed = trimToNull(value);
    if (trimmed == null) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, fieldLabel + "不能为空");
    }
    if (trimmed.length() > maxLen) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, fieldLabel + "长度不能超过 " + maxLen + " 个字符");
    }
    return trimmed;
  }

  public static @Nullable String optionalText(final @Nullable String value, final int maxLen) {
    String trimmed = trimToNull(value);
    if (trimmed == null) {
      return null;
    }
    return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
  }

  public static String normalizeEnum(
      final @Nullable String value, final Set<String> allowed, final String fallback) {
    String trimmed = trimToNull(value);
    if (trimmed == null) {
      return fallback;
    }
    String upper = trimmed.toUpperCase(Locale.ROOT);
    if (!allowed.contains(upper)) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "不支持的枚举取值: " + value);
    }
    return upper;
  }

  public static String writeJson(final @Nullable Object value) {
    if (value == null) {
      return null;
    }
    try {
      return MAPPER.writeValueAsString(value);
    } catch (Exception ex) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "JSON 序列化失败");
    }
  }

  public static List<String> readStringList(final @Nullable String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      return MAPPER.readValue(json, new TypeReference<>() {});
    } catch (Exception ignored) {
      return List.of();
    }
  }

  public static Map<String, Object> readMap(final @Nullable String json) {
    if (json == null || json.isBlank()) {
      return Map.of();
    }
    try {
      return MAPPER.readValue(json, new TypeReference<>() {});
    } catch (Exception ignored) {
      return Map.of();
    }
  }

  public static <T> List<T> readList(final @Nullable String json, final TypeReference<List<T>> ref) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      return MAPPER.readValue(json, ref);
    } catch (Exception ignored) {
      return List.of();
    }
  }

  public static <T> AiPageView<T> slicePage(final List<T> all, final @Nullable Pageable pageable) {
    int page = pageable == null ? 0 : Math.max(0, pageable.getPageNumber());
    int rawSize = pageable == null ? TablePagination.DEFAULT_PAGE_SIZE : pageable.getPageSize();
    int size =
        Math.max(
            1,
            Math.min(
                TablePagination.MAX_PAGE_SIZE,
                rawSize <= 0 ? TablePagination.DEFAULT_PAGE_SIZE : rawSize));
    long total = all.size();
    int from = Math.min(all.size(), page * size);
    int to = Math.min(all.size(), from + size);
    int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / size);
    return new AiPageView<>(new ArrayList<>(all.subList(from, to)), page, size, total, totalPages);
  }

  public static String stripFilterPrefix(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return "";
    }
    String trimmed = raw.trim();
    for (String prefix : List.of("like:", "equals:", "eq:", "contains:", "ilike:")) {
      if (trimmed.toLowerCase(Locale.ROOT).startsWith(prefix)) {
        return trimmed.substring(prefix.length()).trim();
      }
    }
    return trimmed;
  }

  public static @Nullable String trimToNull(final @Nullable String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
