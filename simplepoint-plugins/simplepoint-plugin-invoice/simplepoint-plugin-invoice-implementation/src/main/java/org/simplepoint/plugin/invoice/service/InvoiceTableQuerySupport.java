package org.simplepoint.plugin.invoice.service;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.query.FilterCondition;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.core.query.QueryCapabilities;
import org.simplepoint.core.query.QueryDocument;
import org.simplepoint.core.query.QueryValues;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.data.jpa.QueryExpressions;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePageView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.query.EscapeCharacter;

/**
 * Shared DB-bounded pagination, structured {@code $query} AST / column filter compilation,
 * alias normalization, and SQL {@code NULLS LAST} sorting helpers for invoice table list endpoints.
 */
final class InvoiceTableQuerySupport {

  private static final int MAX_MULTI_VALUES = 100;
  private static final int MAX_SORT_FIELDS = 3;
  private static final Set<String> RESERVED_PAGE_PARAMS = Set.of("page", "size", "sort");
  private static final Set<String> LOGICAL_OPERATORS = Set.of("and", "or", "not");
  private static final Set<String> MULTI_VALUE_OPERATORS =
      Set.of("in", "not:in", "between", "not:between");
  private static final List<Sort.Order> DEFAULT_CREATED_DESC_ORDER =
      List.of(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

  private InvoiceTableQuerySupport() {}

  /** Resolves custom/computed SQL expressions (such as {@code availableGross}) for a field name. */
  @FunctionalInterface
  interface ExpressionResolver<E> {
    @Nullable
    Expression<?> resolve(
        Root<E> root, CriteriaQuery<?> query, CriteriaBuilder cb, String field);
  }

  @FunctionalInterface
  private interface CompiledPredicate<E> {
    Predicate toPredicate(
        Root<E> root,
        CriteriaQuery<?> query,
        CriteriaBuilder cb,
        @Nullable ExpressionResolver<E> customExpressions);
  }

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

  /** Clamps page/size parameters to {@link TablePagination} limits. */
  static Pageable boundedPageable(final int page, final int size) {
    int safePage = Math.max(0, page);
    int safeSize =
        Math.max(
            1,
            Math.min(
                TablePagination.MAX_PAGE_SIZE,
                size <= 0 ? TablePagination.DEFAULT_PAGE_SIZE : size));
    return PageRequest.of(safePage, safeSize);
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
          if (key.isEmpty() || value.isEmpty()) {
            return;
          }
          if (excludedKeys.contains(key)) {
            return;
          }
          String mappedKey = aliases.getOrDefault(key, key);
          if (!mappedKey.equals(key) && rawFilters.containsKey(mappedKey)) {
            String primaryVal = rawFilters.get(mappedKey);
            if (primaryVal != null && !primaryVal.isBlank()) {
              return;
            }
          }
          String normalizedValue = normalizeFilterValue(mappedKey, value, bareLikeFields);
          result.put(mappedKey, normalizedValue);
        });
    return result;
  }

  /**
   * Executes a DB-bounded {@link JpaSpecificationExecutor} query validated against the declared
   * {@link TableQuery} view model contract with SQL-level filtering, {@code NULLS LAST} sorting,
   * stable tie-breaker ordering, and 64-bit overflow-safe pagination.
   */
  static <E, V> Page<E> executeJpaPage(
      final JpaSpecificationExecutor<E> repository,
      final Class<V> viewModelType,
      final Map<String, String> filters,
      final Pageable requestedPageable,
      final Specification<E> baseSpec,
      final @Nullable ExpressionResolver<E> customExpressions,
      final @Nullable List<Sort.Order> defaultOrders) {
    TableQuery declaration = QueryCapabilities.declaration(viewModelType);
    Pageable normalized = normalizePageable(requestedPageable);
    if (declaration == null
        || normalized.getSort().stream().count() > MAX_SORT_FIELDS
        || normalized.getPageSize() > declaration.maxPageSize()) {
      throw new InvalidQueryException("查询或分页范围超限");
    }

    Set<String> sortedFields = new HashSet<>();
    for (Sort.Order order : normalized.getSort()) {
      if (!sortedFields.add(order.getProperty())) {
        throw new InvalidQueryException("排序字段不能重复");
      }
      QueryCapabilities.require(viewModelType, order.getProperty(), null, true);
    }

    QueryDocument.validateBudget(filters);
    List<CompiledPredicate<E>> compiledFilters = compileAllFilters(viewModelType, filters);

    Specification<E> filterOnlySpec =
        (root, query, cb) -> {
          List<Predicate> allPredicates = new ArrayList<>();
          if (baseSpec != null) {
            Predicate basePredicate = baseSpec.toPredicate(root, query, cb);
            if (basePredicate != null) {
              allPredicates.add(basePredicate);
            }
          }
          for (CompiledPredicate<E> compiled : compiledFilters) {
            allPredicates.add(compiled.toPredicate(root, query, cb, customExpressions));
          }
          return allPredicates.isEmpty()
              ? cb.conjunction()
              : cb.and(allPredicates.toArray(Predicate[]::new));
        };

    long offset = (long) normalized.getPageNumber() * normalized.getPageSize();
    if (offset > Integer.MAX_VALUE) {
      long total = repository.count(filterOnlySpec);
      return new PageImpl<>(List.of(), normalized, total);
    }

    List<Sort.Order> effectiveOrders = resolveOrders(normalized.getSort(), defaultOrders);
    Specification<E> orderedSpec =
        (root, query, cb) -> {
          Predicate where = filterOnlySpec.toPredicate(root, query, cb);
          if (query != null && !isCountQuery(query)) {
            List<Order> jpaOrders = new ArrayList<>();
            boolean hasIdOrder = false;
            for (Sort.Order order : effectiveOrders) {
              if ("id".equals(order.getProperty())) {
                hasIdOrder = true;
              }
              Expression<?> expr =
                  QueryExpressions.scalar(
                      cb, resolveExpression(root, query, cb, order.getProperty(), customExpressions));
              jpaOrders.add(cb.asc(cb.selectCase().when(cb.isNull(expr), 1).otherwise(0)));
              jpaOrders.add(order.isAscending() ? cb.asc(expr) : cb.desc(expr));
            }
            if (!hasIdOrder) {
              jpaOrders.add(cb.desc(root.get("id")));
            }
            query.orderBy(jpaOrders);
          }
          return where;
        };

    Pageable dbPageable = PageRequest.of(normalized.getPageNumber(), normalized.getPageSize());
    Page<E> dbPage = repository.findAll(orderedSpec, dbPageable);
    return new PageImpl<>(dbPage.getContent(), normalized, dbPage.getTotalElements());
  }

  /** Converts a Spring Data {@link Page} into {@link InvoicePageView}. */
  static <T> InvoicePageView<T> toPageView(final Page<T> page) {
    return new InvoicePageView<>(
        page.getContent(),
        page.getNumber(),
        page.getSize(),
        page.getTotalElements(),
        page.getTotalPages());
  }

  /** Builds a case-insensitive escaped SQL {@code LIKE} contains pattern. */
  static String containsLikePattern(final String rawText) {
    char ch = EscapeCharacter.DEFAULT.getEscapeCharacter();
    String escaped =
        rawText
            .trim()
            .toLowerCase(Locale.ROOT)
            .replace(String.valueOf(ch), "" + ch + ch)
            .replace("%", ch + "%")
            .replace("_", ch + "_");
    return "%" + escaped + "%";
  }

  /** Returns the standard escape character used by {@link #containsLikePattern(String)}. */
  static char likeEscapeChar() {
    return EscapeCharacter.DEFAULT.getEscapeCharacter();
  }

  private static <E> List<CompiledPredicate<E>> compileAllFilters(
      final Class<?> viewModelType, final @Nullable Map<String, String> filters) {
    if (filters == null || filters.isEmpty()) {
      return List.of();
    }
    List<CompiledPredicate<E>> compiled = new ArrayList<>();
    filters.forEach(
        (field, value) -> {
          if (field == null || RESERVED_PAGE_PARAMS.contains(field)) {
            return;
          }
          if (QueryDocument.PARAMETER.equals(field) || (value != null && value.startsWith("{"))) {
            QueryDocument.Node node = QueryDocument.parse(value).where();
            if (!QueryDocument.PARAMETER.equals(field)
                && (!node.children().isEmpty()
                    || node.field() == null
                    || !field.equals(node.field()))) {
              throw new InvalidQueryException("无效的列筛选");
            }
            compiled.add(compileNode(viewModelType, node));
          } else {
            compiled.add(compileFlatCondition(viewModelType, field, value));
          }
        });
    return compiled;
  }

  private static <E> CompiledPredicate<E> compileNode(
      final Class<?> viewModelType, final QueryDocument.Node node) {
    if (node == null || node.op() == null) {
      throw new InvalidQueryException("无效的筛选条件");
    }
    String op = node.op();
    if (LOGICAL_OPERATORS.contains(op)) {
      List<QueryDocument.Node> children = node.children();
      if (children == null || children.isEmpty()) {
        throw new InvalidQueryException("组合筛选条件不能为空");
      }
      if ("not".equals(op) && children.size() != 1) {
        throw new InvalidQueryException("取反筛选仅支持单个子条件");
      }
      List<CompiledPredicate<E>> compiledChildren =
          children.stream().map(child -> InvoiceTableQuerySupport.<E>compileNode(viewModelType, child)).toList();
      return (root, query, cb, resolver) -> {
        Predicate[] predicates =
            compiledChildren.stream()
                .map(c -> c.toPredicate(root, query, cb, resolver))
                .toArray(Predicate[]::new);
        if ("not".equals(op)) {
          return cb.not(predicates[0]);
        }
        return "or".equals(op) ? cb.or(predicates) : cb.and(predicates);
      };
    }

    String field = node.field();
    if (field == null || field.isBlank()) {
      throw new InvalidQueryException("筛选字段不能为空");
    }
    QueryCapabilities.require(viewModelType, field, op, false);
    if ("is:null".equals(op) || "is:not:null".equals(op)) {
      return (root, query, cb, resolver) -> {
        Expression<?> expr = resolveExpression(root, query, cb, field, resolver);
        return "is:null".equals(op) ? cb.isNull(expr) : cb.isNotNull(expr);
      };
    }

    JsonNode rawNode = node.value();
    if (rawNode == null || rawNode.isNull()) {
      throw new InvalidQueryException("筛选值不能为空");
    }
    if ("like".equals(op) || "not:like".equals(op)) {
      if (!rawNode.isTextual()) {
        throw new InvalidQueryException("文本筛选需要字符串");
      }
      String text = rawNode.textValue();
      if (text == null || text.isBlank() || text.length() > FilterCondition.MAX_VALUE_LENGTH) {
        throw new InvalidQueryException("筛选值不能为空或超过长度限制");
      }
      return (root, query, cb, resolver) ->
          buildLikePredicate(
              cb,
              QueryExpressions.scalar(cb, resolveExpression(root, query, cb, field, resolver)),
              text,
              "not:like".equals(op));
    }

    final Class<?> viewType = QueryCapabilities.scalarType(viewModelType, field);
    List<JsonNode> items = new ArrayList<>();
    if (rawNode.isArray()) {
      rawNode.forEach(items::add);
    } else {
      items.add(rawNode);
    }
    if (items.isEmpty() || items.size() > MAX_MULTI_VALUES) {
      throw new InvalidQueryException("单列筛选值数量超限");
    }
    List<Object> converted = new ArrayList<>(items.size());
    for (JsonNode item : items) {
      if (item == null || item.isNull()) {
        throw new InvalidQueryException("筛选值不能为空");
      }
      if (viewType == String.class && !item.isTextual()) {
        throw new InvalidQueryException("文本字段需要字符串");
      }
      if ((viewType == Boolean.class || viewType == boolean.class) && !item.isBoolean()) {
        throw new InvalidQueryException("布尔字段需要布尔值");
      }
      converted.add(
          viewType == String.class
              ? item.textValue()
              : QueryValues.convert(viewType, item.asText()));
    }
    validateRangeValues(op, converted);
    return (root, query, cb, resolver) ->
        buildComparisonPredicate(
            cb,
            QueryExpressions.scalar(cb, resolveExpression(root, query, cb, field, resolver)),
            op,
            converted);
  }

  private static <E> CompiledPredicate<E> compileFlatCondition(
      final Class<?> viewModelType, final String field, final String rawValue) {
    FilterCondition condition = FilterCondition.parse(rawValue);
    String op = condition.operator();
    QueryCapabilities.require(viewModelType, field, op, false);
    if ("is:null".equals(op) || "is:not:null".equals(op)) {
      return (root, query, cb, resolver) -> {
        Expression<?> expr = resolveExpression(root, query, cb, field, resolver);
        return "is:null".equals(op) ? cb.isNull(expr) : cb.isNotNull(expr);
      };
    }

    String text = condition.value();
    if (text == null || text.isBlank() || text.length() > FilterCondition.MAX_VALUE_LENGTH) {
      throw new InvalidQueryException("筛选值不能为空或超过长度限制");
    }
    if ("like".equals(op) || "not:like".equals(op)) {
      return (root, query, cb, resolver) ->
          buildLikePredicate(
              cb,
              QueryExpressions.scalar(cb, resolveExpression(root, query, cb, field, resolver)),
              text,
              "not:like".equals(op));
    }

    Class<?> viewType = QueryCapabilities.scalarType(viewModelType, field);
    String[] parts =
        MULTI_VALUE_OPERATORS.contains(op) ? text.split(",", -1) : new String[] {text};
    if (parts.length == 0 || parts.length > MAX_MULTI_VALUES) {
      throw new InvalidQueryException("单列筛选值数量超限");
    }
    List<Object> converted = new ArrayList<>(parts.length);
    for (String part : parts) {
      if (part.isBlank()) {
        throw new InvalidQueryException("筛选值不能为空");
      }
      converted.add(QueryValues.convert(viewType, part));
    }
    validateRangeValues(op, converted);
    return (root, query, cb, resolver) ->
        buildComparisonPredicate(
            cb,
            QueryExpressions.scalar(cb, resolveExpression(root, query, cb, field, resolver)),
            op,
            converted);
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  private static void validateRangeValues(final String op, final List<Object> values) {
    if (!"between".equals(op) && !"not:between".equals(op)) {
      return;
    }
    if (values.size() != 2
        || !(values.get(0) instanceof Comparable left)
        || !(values.get(1) instanceof Comparable right)
        || left.compareTo(right) > 0) {
      throw new InvalidQueryException("区间需要两个按升序排列的值");
    }
  }

  @SuppressWarnings("unchecked")
  private static Predicate buildLikePredicate(
      final CriteriaBuilder cb,
      final Expression<?> path,
      final String text,
      final boolean negated) {
    if (QueryExpressions.javaType(path) != String.class) {
      throw new InvalidQueryException("包含筛选仅支持文本字段");
    }
    Predicate match =
        cb.like(cb.lower((Expression<String>) path), containsLikePattern(text), likeEscapeChar());
    return negated ? cb.not(match) : match;
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  private static Predicate buildComparisonPredicate(
      final CriteriaBuilder cb,
      final Expression<?> path,
      final String op,
      final List<Object> rawValues) {
    Class<?> sqlType = QueryExpressions.javaType(path);
    List<Object> values = adaptValuesForSqlType(sqlType, rawValues);
    Object first = values.getFirst();
    if ("equals".equals(op)) {
      return cb.equal(path, first);
    }
    if ("not:equals".equals(op)) {
      return cb.notEqual(path, first);
    }
    if ("in".equals(op)) {
      return path.in(values);
    }
    if ("not:in".equals(op)) {
      return cb.not(path.in(values));
    }
    if (!(first instanceof Comparable comparable)
        || first instanceof Boolean
        || sqlType.isEnum()
        || sqlType == UUID.class) {
      throw new InvalidQueryException("此字段不支持大小或区间比较");
    }
    Expression expression = path;
    return switch (op) {
      case "than:greater" -> cb.greaterThan(expression, comparable);
      case "than:less" -> cb.lessThan(expression, comparable);
      case "than:equal:greater" -> cb.greaterThanOrEqualTo(expression, comparable);
      case "than:equal:less" -> cb.lessThanOrEqualTo(expression, comparable);
      case "between", "not:between" -> {
        Predicate range = cb.between(expression, comparable, (Comparable) values.get(1));
        yield "between".equals(op) ? range : cb.not(range);
      }
      default -> throw new InvalidQueryException("不支持的筛选操作符");
    };
  }

  private static List<Object> adaptValuesForSqlType(
      final Class<?> sqlType, final List<Object> values) {
    if (sqlType != String.class) {
      return values;
    }
    boolean hasEnum = false;
    for (Object value : values) {
      if (value instanceof Enum<?>) {
        hasEnum = true;
        break;
      }
    }
    if (!hasEnum) {
      return values;
    }
    List<Object> adapted = new ArrayList<>(values.size());
    for (Object value : values) {
      adapted.add(value instanceof Enum<?> enumValue ? enumValue.name() : value);
    }
    return adapted;
  }

  private static <E> Expression<?> resolveExpression(
      final Root<E> root,
      final CriteriaQuery<?> query,
      final CriteriaBuilder cb,
      final String field,
      final @Nullable ExpressionResolver<E> customExpressions) {
    if (customExpressions != null) {
      Expression<?> custom = customExpressions.resolve(root, query, cb, field);
      if (custom != null) {
        return custom;
      }
    }
    return root.get(field);
  }

  private static List<Sort.Order> resolveOrders(
      final Sort requestedSort, final @Nullable List<Sort.Order> defaultOrders) {
    if (requestedSort != null && requestedSort.isSorted()) {
      List<Sort.Order> orders = new ArrayList<>();
      requestedSort.forEach(orders::add);
      return orders;
    }
    if (defaultOrders != null && !defaultOrders.isEmpty()) {
      return defaultOrders;
    }
    return DEFAULT_CREATED_DESC_ORDER;
  }

  private static boolean isCountQuery(final CriteriaQuery<?> query) {
    Class<?> resultType = query.getResultType();
    return resultType == Long.class || resultType == long.class;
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
