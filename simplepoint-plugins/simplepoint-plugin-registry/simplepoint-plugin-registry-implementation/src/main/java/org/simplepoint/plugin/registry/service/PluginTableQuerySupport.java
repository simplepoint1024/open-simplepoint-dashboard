package org.simplepoint.plugin.registry.service;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.core.query.CollectionQuery;
import org.simplepoint.core.query.FilterCondition;
import org.simplepoint.core.query.QueryDocument;
import org.simplepoint.core.query.TablePagination;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/**
 * Shared overflow-safe pagination, filter aliasing/normalization, and {@link CollectionQuery}
 * execution helpers for plugin registry table list endpoints.
 */
final class PluginTableQuerySupport {

  private PluginTableQuerySupport() {}

  /** Normalizes a nullable or unbounded {@link Pageable} to {@link TablePagination} bounds. */
  static Pageable normalizePageable(final Pageable pageable) {
    if (pageable == null) {
      return PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE);
    }
    if (pageable.isUnpaged()) {
      return PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE, pageable.getSort());
    }
    int safePage = Math.max(0, pageable.getPageNumber());
    int rawSize = pageable.getPageSize();
    int safeSize =
        Math.max(
            1,
            Math.min(
                TablePagination.MAX_PAGE_SIZE,
                rawSize <= 0 ? TablePagination.DEFAULT_PAGE_SIZE : rawSize));
    return PageRequest.of(safePage, safeSize, pageable.getSort());
  }

  /**
   * Strips non-column query parameters, drops blank values, maps convenience aliases, and wraps
   * bare text search values on designated text columns as {@code like:} filters while leaving
   * platform operator prefixes ({@code like:}, {@code equals:}, {@code in:}, etc.) untouched.
   */
  static Map<String, String> prepareFilters(
      final Map<String, String> rawFilters,
      final Set<String> excludedKeys,
      final Map<String, String> aliases,
      final Set<String> bareLikeFields) {
    if (rawFilters == null || rawFilters.isEmpty()) {
      return Map.of();
    }
    Map<String, String> result = new LinkedHashMap<>();
    rawFilters.forEach(
        (rawKey, rawValue) -> {
          if (rawKey == null || rawValue == null) {
            return;
          }
          String key = rawKey.trim();
          String value = rawValue.trim();
          if (key.isEmpty() || value.isEmpty() || excludedKeys.contains(key)) {
            return;
          }
          String mappedKey = aliases.getOrDefault(key, key);
          if (!mappedKey.equals(key) && rawFilters.containsKey(mappedKey)) {
            String primaryVal = rawFilters.get(mappedKey);
            if (primaryVal != null && !primaryVal.isBlank()) {
              return;
            }
          }
          result.put(mappedKey, normalizeFilterValue(mappedKey, value, bareLikeFields));
        });
    return result;
  }

  /**
   * Executes a validated {@link CollectionQuery} over {@code rows} with overflow-safe slicing even
   * when {@code page * size > Integer.MAX_VALUE}.
   */
  static <T> Page<T> executePage(
      final Class<T> modelType,
      final Map<String, String> filters,
      final Pageable requestedPageable,
      final Comparator<T> stableOrder,
      final List<T> rows) {
    Pageable normalized = normalizePageable(requestedPageable);
    long offset = (long) normalized.getPageNumber() * normalized.getPageSize();
    if (offset > Integer.MAX_VALUE) {
      Pageable validationPageable =
          PageRequest.of(0, normalized.getPageSize(), normalized.getSort());
      Page<T> validated =
          CollectionQuery.prepare(modelType, filters, validationPageable, stableOrder).page(rows);
      return new PageImpl<>(List.of(), normalized, validated.getTotalElements());
    }
    return CollectionQuery.prepare(modelType, filters, normalized, stableOrder).page(rows);
  }

  private static String normalizeFilterValue(
      final String field, final String value, final Set<String> bareLikeFields) {
    if (QueryDocument.PARAMETER.equals(field) || value.startsWith("{")) {
      return value;
    }
    if (!bareLikeFields.contains(field)) {
      return value;
    }
    if ("is:null".equals(value) || "is:not:null".equals(value)) {
      return value;
    }
    for (String operator : FilterCondition.OPERATORS) {
      if (value.startsWith(operator + ":")) {
        return value;
      }
    }
    return "like:" + value;
  }
}
