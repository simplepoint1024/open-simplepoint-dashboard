package org.simplepoint.plugin.infra.service;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.query.TablePagination;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Shared bounded pagination, sorting, and column-filter helper matching platform table contracts. */
final class InfraTableQuerySupport {

  private static final Set<String> SYSTEM_PARAMS =
      Set.of("page", "size", "sort", "keyword", "providerCode", "vhost", "layer", "serviceId",
          "namespace", "groupName", "direction", "state");

  private InfraTableQuerySupport() {}

  static Pageable normalizePageable(final @Nullable Pageable pageable) {
    if (pageable == null || pageable.isUnpaged()) {
      return PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE);
    }
    int page = Math.max(0, pageable.getPageNumber());
    int size =
        Math.max(1, Math.min(TablePagination.MAX_PAGE_SIZE, pageable.getPageSize()));
    return PageRequest.of(page, size, pageable.getSort());
  }

  static <T> Page<T> pageList(
      final List<T> items,
      final @Nullable Map<String, String> filters,
      final @Nullable Pageable pageable,
      final Comparator<T> defaultOrder) {
    Pageable normalized = normalizePageable(pageable);
    List<T> filtered = filterItems(items == null ? List.of() : items, filters);
    List<T> sorted = sortItems(filtered, normalized.getSort(), defaultOrder);
    int total = sorted.size();
    int offset = (int) Math.min(normalized.getOffset(), total);
    int end = Math.min(offset + normalized.getPageSize(), total);
    return new PageImpl<>(sorted.subList(offset, end), normalized, total);
  }

  private static <T> List<T> filterItems(
      final List<T> items, final @Nullable Map<String, String> filters) {
    if (items.isEmpty() || filters == null || filters.isEmpty()) {
      return items;
    }
    List<Map.Entry<String, String>> columnFilters =
        filters.entrySet().stream()
            .filter(
                e ->
                    e.getKey() != null
                        && !e.getKey().startsWith("$")
                        && !SYSTEM_PARAMS.contains(e.getKey())
                        && e.getValue() != null
                        && !e.getValue().isBlank())
            .toList();
    if (columnFilters.isEmpty()) {
      return items;
    }
    List<T> out = new ArrayList<>(items.size());
    for (T item : items) {
      if (matchesAll(item, columnFilters)) {
        out.add(item);
      }
    }
    return out;
  }

  private static boolean matchesAll(
      final Object item, final List<Map.Entry<String, String>> columnFilters) {
    for (Map.Entry<String, String> filter : columnFilters) {
      Object fieldVal = readProperty(item, filter.getKey());
      String rawExpr = filter.getValue().trim();
      String textVal = fieldVal == null ? "" : String.valueOf(fieldVal);
      if (rawExpr.startsWith("equals:")) {
        if (!textVal.equalsIgnoreCase(rawExpr.substring("equals:".length()))) {
          return false;
        }
      } else if (rawExpr.startsWith("like:")) {
        if (!textVal
            .toLowerCase(Locale.ROOT)
            .contains(rawExpr.substring("like:".length()).toLowerCase(Locale.ROOT))) {
          return false;
        }
      } else if (rawExpr.startsWith("in:")) {
        Set<String> expected = Set.of(rawExpr.substring("in:".length()).split(","));
        if (!expected.contains(textVal)) {
          return false;
        }
      } else {
        if (!textVal.toLowerCase(Locale.ROOT).contains(rawExpr.toLowerCase(Locale.ROOT))) {
          return false;
        }
      }
    }
    return true;
  }

  private static <T> List<T> sortItems(
      final List<T> items, final Sort sort, final Comparator<T> defaultOrder) {
    List<T> copy = new ArrayList<>(items);
    if (sort == null || sort.isUnsorted()) {
      if (defaultOrder != null) {
        copy.sort(defaultOrder);
      }
      return copy;
    }
    Comparator<T> comparator = null;
    for (Sort.Order order : sort) {
      Comparator<T> fieldCmp =
          (left, right) ->
              compareValues(
                  readProperty(left, order.getProperty()),
                  readProperty(right, order.getProperty()));
      if (order.isDescending()) {
        fieldCmp = fieldCmp.reversed();
      }
      comparator = comparator == null ? fieldCmp : comparator.thenComparing(fieldCmp);
    }
    if (defaultOrder != null && comparator != null) {
      comparator = comparator.thenComparing(defaultOrder);
    }
    if (comparator != null) {
      copy.sort(comparator);
    }
    return copy;
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static int compareValues(final @Nullable Object left, final @Nullable Object right) {
    if (left == right) {
      return 0;
    }
    if (left == null) {
      return 1;
    }
    if (right == null) {
      return -1;
    }
    if (left instanceof Comparable cmp && left.getClass().isInstance(right)) {
      return cmp.compareTo(right);
    }
    return String.valueOf(left).compareToIgnoreCase(String.valueOf(right));
  }

  private static @Nullable Object readProperty(final Object item, final String property) {
    if (item == null || property == null) {
      return null;
    }
    Class<?> type = item.getClass();
    if (type.isRecord()) {
      for (RecordComponent component : type.getRecordComponents()) {
        if (component.getName().equals(property)) {
          try {
            return component.getAccessor().invoke(item);
          } catch (ReflectiveOperationException ignored) {
            return null;
          }
        }
      }
    }
    return null;
  }
}
