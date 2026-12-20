package org.simplepoint.plugin.content.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.content.api.ContentErrorCode;
import org.simplepoint.plugin.content.api.ContentException;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentAttachmentItem;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentPageView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

/** Shared validation, JSON serialization, safe URL checks, and DB pagination helpers for {@code content}. */
public final class ContentSupport {

  private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

  private ContentSupport() {}

  /** Validates that a text value is non-blank and within the maximum length, returning the trimmed string. */
  public static String requireText(final @Nullable String value, final String fieldLabel, final int maxLen) {
    if (value == null || value.isBlank()) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_REQUEST, fieldLabel + "不能为空");
    }
    String trimmed = value.trim();
    if (trimmed.length() > maxLen) {
      throw new ContentException(
          ContentErrorCode.CONTENT_INVALID_REQUEST, fieldLabel + "长度不能超过 " + maxLen + " 个字符");
    }
    return trimmed;
  }

  /** Trims an optional text value to {@code maxLen} characters, or returns {@code null} when blank. */
  public static @Nullable String optionalText(final @Nullable String value, final int maxLen) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
  }

  /** Normalizes an enum value against the allowed uppercase set, using {@code fallback} when blank. */
  public static String normalizeEnum(
      final @Nullable String value, final Set<String> allowed, final String fallback) {
    if (value == null || value.isBlank()) {
      return fallback;
    }
    String upper = value.trim().toUpperCase(Locale.ROOT);
    if (!allowed.contains(upper)) {
      throw new ContentException(
          ContentErrorCode.CONTENT_INVALID_REQUEST, "不支持的枚举取值: " + value);
    }
    return upper;
  }

  /** Validates that a URL is a relative site path or safe HTTP/HTTPS link within length bounds. */
  public static @Nullable String validateSafeUrl(final @Nullable String url) {
    if (url == null || url.isBlank()) {
      return null;
    }
    String trimmed = url.trim();
    if (trimmed.length() > 512) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_REQUEST, "链接长度超过限制");
    }
    if ((trimmed.startsWith("/") && !trimmed.startsWith("//"))
        || trimmed.toLowerCase(Locale.ROOT).startsWith("https://")
        || trimmed.toLowerCase(Locale.ROOT).startsWith("http://")) {
      return trimmed;
    }
    throw new ContentException(
        ContentErrorCode.CONTENT_INVALID_REQUEST, "仅支持站内路径（/ 开头）或安全的 http/https 链接");
  }

  /** Serializes a value to a JSON string, or returns {@code null} if the value is {@code null}. */
  public static String writeJson(final @Nullable Object value) {
    if (value == null) {
      return null;
    }
    try {
      return MAPPER.writeValueAsString(value);
    } catch (Exception ex) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_REQUEST, "JSON 序列化失败");
    }
  }

  /** Deserializes a JSON array into a list of strings, returning an empty list on blank or invalid input. */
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

  /** Deserializes a JSON object into a map, returning {@code null} on blank or invalid input. */
  public static @Nullable Map<String, Object> readMap(final @Nullable String json) {
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return MAPPER.readValue(json, new TypeReference<>() {});
    } catch (Exception ignored) {
      return null;
    }
  }

  /** Deserializes a JSON array of attachment items, returning an empty list on blank or invalid input. */
  public static List<ContentAttachmentItem> readAttachments(final @Nullable String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      return MAPPER.readValue(json, new TypeReference<>() {});
    } catch (Exception ignored) {
      return List.of();
    }
  }

  /** Validates and sanitizes an attachment list, enforcing item count and safe URL constraints. */
  public static List<ContentAttachmentItem> validateAttachments(
      final @Nullable List<ContentAttachmentItem> items) {
    if (items == null || items.isEmpty()) {
      return List.of();
    }
    if (items.size() > 20) {
      throw new ContentException(ContentErrorCode.CONTENT_INVALID_REQUEST, "附件数量不能超过 20 个");
    }
    List<ContentAttachmentItem> out = new ArrayList<>(items.size());
    for (ContentAttachmentItem item : items) {
      if (item == null || item.fileName() == null || item.fileName().isBlank()) {
        continue;
      }
      String safeUrl = validateSafeUrl(item.url());
      if (safeUrl == null) {
        continue;
      }
      out.add(
          new ContentAttachmentItem(
              item.fileName().trim(),
              safeUrl,
              optionalText(item.storageObjectId(), 64),
              optionalText(item.mimeType(), 128),
              item.fileSize()));
    }
    return out;
  }

  /** Clamps pagination bounds and filters requested sort orders against allowed sortable fields. */
  public static Pageable normalizePageable(
      final @Nullable Pageable pageable, final Set<String> sortableFields, final Sort defaultSort) {
    int page = pageable == null ? 0 : Math.max(0, pageable.getPageNumber());
    int requestedSize = pageable == null ? TablePagination.DEFAULT_PAGE_SIZE : pageable.getPageSize();
    int size =
        Math.max(1, Math.min(TablePagination.MAX_PAGE_SIZE, requestedSize <= 0 ? TablePagination.DEFAULT_PAGE_SIZE : requestedSize));
    Sort effectiveSort = defaultSort;
    if (pageable != null && pageable.getSort().isSorted()) {
      List<Sort.Order> safeOrders = new ArrayList<>();
      for (Sort.Order order : pageable.getSort()) {
        if (sortableFields.contains(order.getProperty())) {
          safeOrders.add(order);
        }
      }
      if (!safeOrders.isEmpty()) {
        safeOrders.add(Sort.Order.desc("id"));
        effectiveSort = Sort.by(safeOrders);
      }
    }
    return PageRequest.of(page, size, effectiveSort);
  }

  /** Builds a JPA specification enforcing soft-delete, scope visibility, and column query filters. */
  public static <T> Specification<T> buildScopeAndFilterSpec(
      final ContentActorAccess.Actor actor,
      final boolean canManage,
      final String publishedStatus,
      final Map<String, String> query,
      final Set<String> likeFields,
      final Set<String> exactFields,
      final Set<String> boolFields) {
    return (root, cq, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      predicates.add(cb.isNull(root.get("deletedAt")));
      if ("PLATFORM".equals(actor.scopeType())) {
        predicates.add(cb.equal(root.get("scopeType"), "PLATFORM"));
      } else if (actor.tenantId() != null) {
        if (canManage) {
          // Tenant managers see their own tenant items (any status) plus published platform items.
          Predicate ownTenant =
              cb.and(
                  cb.equal(root.get("scopeType"), "TENANT"),
                  cb.equal(root.get("tenantId"), actor.tenantId()));
          Predicate publishedPlatform =
              cb.and(
                  cb.equal(root.get("scopeType"), "PLATFORM"),
                  cb.equal(root.get("status"), publishedStatus));
          predicates.add(cb.or(ownTenant, publishedPlatform));
        } else {
          // Regular employees see published tenant items and published platform items.
          Predicate tenantScope =
              cb.and(
                  cb.equal(root.get("scopeType"), "TENANT"),
                  cb.equal(root.get("tenantId"), actor.tenantId()));
          Predicate platformScope = cb.equal(root.get("scopeType"), "PLATFORM");
          predicates.add(cb.or(tenantScope, platformScope));
          predicates.add(cb.equal(root.get("status"), publishedStatus));
        }
      } else {
        predicates.add(cb.equal(root.get("scopeType"), "PLATFORM"));
        if (!canManage) {
          predicates.add(cb.equal(root.get("status"), publishedStatus));
        }
      }

      if (query != null) {
        for (Map.Entry<String, String> entry : query.entrySet()) {
          String field = entry.getKey();
          String raw = entry.getValue();
          if (field == null || raw == null || raw.isBlank()) {
            continue;
          }
          String val = stripFilterPrefix(raw);
          if (val.isBlank()) {
            continue;
          }
          if (likeFields.contains(field)) {
            predicates.add(
                cb.like(cb.lower(root.get(field)), "%" + val.toLowerCase(Locale.ROOT) + "%"));
          } else if (exactFields.contains(field)) {
            predicates.add(cb.equal(root.get(field), val));
          } else if (boolFields.contains(field)) {
            predicates.add(cb.equal(root.get(field), Boolean.parseBoolean(val)));
          }
        }
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }

  /** Strips supported operator prefixes such as {@code like:} or {@code eq:} from a raw filter value. */
  public static String stripFilterPrefix(final String raw) {
    String trimmed = raw.trim();
    for (String prefix : List.of("like:", "equals:", "eq:", "contains:", "ilike:")) {
      if (trimmed.toLowerCase(Locale.ROOT).startsWith(prefix)) {
        return trimmed.substring(prefix.length()).trim();
      }
    }
    return trimmed;
  }

  /** Converts a Spring Data {@link Page} into a transportable {@link ContentPageView}. */
  public static <T> ContentPageView<T> toPageView(final Page<T> page) {
    return new ContentPageView<>(
        page.getContent(),
        page.getNumber(),
        page.getSize(),
        page.getTotalElements(),
        page.getTotalPages());
  }
}
