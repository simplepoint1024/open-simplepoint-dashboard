package org.simplepoint.plugin.contacts.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactScope;
import org.simplepoint.plugin.contacts.api.ContactsModels.FavoriteTargetType;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.simplepoint.plugin.contacts.api.entity.ContactFavoriteEntity;
import org.simplepoint.plugin.contacts.api.entity.ContactMemberProfileEntity;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/** Shared actor/scope checks, paging, indexing, and validation utilities for contacts service. */
final class ContactsServiceSupport {

  static final int DEFAULT_PAGE_SIZE = 50;
  static final int MAX_PAGE_SIZE = 500;
  static final Pattern SIMPLE_EMAIL =
      Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

  private ContactsServiceSupport() {}

  static ActorScope currentActor() {
    var context = AuthorizationContextHolder.getContext();
    if (context == null || context.getUserId() == null || context.getScopeType() == null) {
      throw new AccessDeniedException("缺少当前用户或工作空间上下文");
    }
    boolean globalScope =
        context.getScopeType() == AuthorizationScopeType.SYSTEM
            || context.getScopeType() == AuthorizationScopeType.PLATFORM;
    String tenantId = globalScope ? null : trimToNull(context.getAttribute("X-Tenant-Id"));
    if (!globalScope && tenantId == null) {
      throw new AccessDeniedException("缺少工作空间租户标识");
    }
    String workspace =
        context.getScopeType() == AuthorizationScopeType.SYSTEM
            ? "SYSTEM:__system__"
            : context.getScopeType() == AuthorizationScopeType.PLATFORM
                ? "PLATFORM:__platform__"
                : context.getScopeType().name() + ":" + tenantId;
    return new ActorScope(context.getUserId(), context.getScopeType(), tenantId, workspace);
  }

  static TenantSummary requireOrganizationDirectory(
      final ContactsDirectory directory, final ActorScope actor) {
    TenantSummary tenant = requireExternalContactsWorkspace(directory, actor);
    if (!isOrganizationTenant(actor, tenant)) {
      throw new ContactsException(
          403,
          "CONTACTS_ORG_DIRECTORY_UNAVAILABLE",
          "contacts.error.orgDirectoryUnavailable",
          "当前个人空间不包含企业组织通讯录");
    }
    return tenant;
  }

  static TenantSummary requireExternalContactsWorkspace(
      final ContactsDirectory directory, final ActorScope actor) {
    if (actor.scopeType() == AuthorizationScopeType.SYSTEM
        || actor.scopeType() == AuthorizationScopeType.PLATFORM) {
      throw new ContactsException(
          403,
          "CONTACTS_SCOPE_UNSUPPORTED",
          "contacts.error.scopeUnsupported",
          "平台管理视图不支持通讯录，请切换到企业或个人工作空间");
    }
    return requireTenant(directory, actor);
  }

  static TenantSummary requireTenant(final ContactsDirectory directory, final ActorScope actor) {
    return directory
        .findTenant(actor.tenantId())
        .orElseThrow(
            () ->
                new ContactsException(
                    404,
                    "CONTACTS_TENANT_NOT_FOUND",
                    "contacts.error.tenantNotFound",
                    "未找到当前工作空间"));
  }

  static boolean isOrganizationTenant(final ActorScope actor, final TenantSummary tenant) {
    return actor.scopeType() == AuthorizationScopeType.TENANT
        && tenant != null
        && "ORGANIZATION".equalsIgnoreCase(tenant.tenantType());
  }

  static boolean hasMemberProfileManageAccess(final ActorScope actor, final TenantSummary tenant) {
    if (tenant != null && actor.userId().equals(tenant.ownerId())) {
      return true;
    }
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    if (ctx != null) {
      if (AuthorizationScopeGuards.isTenantManager(
          ctx, tenant == null ? null : tenant.ownerId())) {
        return true;
      }
      if (ctx.hasResource("contacts.manage") || ctx.hasResource("users.member.edit")) {
        return true;
      }
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || authentication.getAuthorities() == null) {
      return false;
    }
    for (GrantedAuthority authority : authentication.getAuthorities()) {
      String value = authority.getAuthority();
      if ("ROLE_Administrator".equals(value)
          || "contacts.manage".equals(value)
          || "users.member.edit".equals(value)
          || "users.edit".equals(value)) {
        return true;
      }
    }
    return false;
  }

  static Map<String, OrganizationNode> indexOrgs(final List<OrganizationNode> orgs) {
    Map<String, OrganizationNode> map = new LinkedHashMap<>();
    for (OrganizationNode node : orgs) {
      map.put(node.id(), node);
    }
    return map;
  }

  static Map<String, MemberSnapshot> indexMembers(final List<MemberSnapshot> members) {
    Map<String, MemberSnapshot> map = new LinkedHashMap<>();
    for (MemberSnapshot member : members) {
      map.put(member.userId(), member);
    }
    return map;
  }

  static Map<String, ContactMemberProfileEntity> indexProfiles(
      final List<ContactMemberProfileEntity> profiles) {
    Map<String, ContactMemberProfileEntity> map = new HashMap<>();
    for (ContactMemberProfileEntity profile : profiles) {
      map.put(profile.getUserId(), profile);
    }
    return map;
  }

  static Set<String> favoriteIdsOfType(
      final List<ContactFavoriteEntity> favorites, final FavoriteTargetType type) {
    Set<String> ids = new HashSet<>();
    for (ContactFavoriteEntity fav : favorites) {
      if (type.name().equals(fav.getTargetType())) {
        ids.add(fav.getTargetId());
      }
    }
    return ids;
  }

  static <T> PagedResult<T> emptyPage(final int rawPage, final int rawSize) {
    int page = Math.max(0, rawPage);
    int size = clampPageSize(rawSize);
    return new PagedResult<>(List.of(), page, size, 0L, 0, false);
  }

  static <T> PagedResult<T> paginate(final List<T> items, final int rawPage, final int rawSize) {
    int page = Math.max(0, rawPage);
    int size = clampPageSize(rawSize);
    long total = items.size();
    int totalPages = total == 0 ? 0 : (int) ((total + size - 1) / size);
    int from = (int) Math.min(items.size(), (long) page * size);
    int to = Math.min(items.size(), from + size);
    List<T> slice = from < to ? List.copyOf(items.subList(from, to)) : List.of();
    return new PagedResult<>(slice, page, size, total, totalPages, page + 1 < totalPages);
  }

  static int clampPageSize(final int rawSize) {
    if (rawSize <= 0) {
      return DEFAULT_PAGE_SIZE;
    }
    return Math.min(rawSize, MAX_PAGE_SIZE);
  }

  static ExternalContactScope parseExternalScope(final String raw) {
    if (raw == null || raw.isBlank()) {
      return ExternalContactScope.PERSONAL;
    }
    try {
      return ExternalContactScope.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return ExternalContactScope.PERSONAL;
    }
  }

  static String requireId(final String raw, final String code, final String messageKey) {
    String trimmed = trimToNull(raw);
    if (trimmed == null || trimmed.codePointCount(0, trimmed.length()) > 64) {
      throw badRequest(code, messageKey, "无效的标识参数");
    }
    return trimmed;
  }

  static void validateLength(
      final String value,
      final int maxCodePoints,
      final String code,
      final String messageKey,
      final String message) {
    String trimmed = trimToNull(value);
    if (trimmed != null && trimmed.codePointCount(0, trimmed.length()) > maxCodePoints) {
      throw badRequest(code, messageKey, message);
    }
  }

  static ContactsException badRequest(
      final String code, final String messageKey, final String message) {
    return new ContactsException(400, code, messageKey, message);
  }

  static boolean containsIgnoreCase(final String candidate, final String lowerKeyword) {
    return candidate != null && candidate.toLowerCase(Locale.ROOT).contains(lowerKeyword);
  }

  static String toLowerOrNull(final String raw) {
    String trimmed = trimToNull(raw);
    return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
  }

  static String trimToNull(final String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  static String trimMax(final String raw, final int maxCodePoints) {
    String trimmed = trimToNull(raw);
    if (trimmed == null) {
      return null;
    }
    if (trimmed.codePointCount(0, trimmed.length()) <= maxCodePoints) {
      return trimmed;
    }
    int endOffset = trimmed.offsetByCodePoints(0, maxCodePoints);
    return trimmed.substring(0, endOffset);
  }

  static String joinNonBlank(final String separator, final String first, final String second) {
    String firstPart = trimToNull(first);
    String secondPart = trimToNull(second);
    if (firstPart != null && secondPart != null) {
      return firstPart + separator + secondPart;
    }
    return firstPart != null ? firstPart : secondPart;
  }

  record ActorScope(
      String userId, AuthorizationScopeType scopeType, String tenantId, String workspace) {}
}
