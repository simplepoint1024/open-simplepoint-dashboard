package org.simplepoint.plugin.contacts.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.simplepoint.core.query.FilterCondition;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.core.query.QueryCapabilities;
import org.simplepoint.core.query.QueryDocument;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.data.jpa.QueryPredicates;
import org.simplepoint.data.jpa.StructuredQuery;
import org.simplepoint.plugin.contacts.api.entity.DirectoryConnectorEntity;
import org.simplepoint.plugin.contacts.api.entity.DirectorySyncLogEntity;
import org.simplepoint.plugin.contacts.api.entity.ExternalContactEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.query.EscapeCharacter;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Module-owned JPA repository for external enterprise directory connectors and synchronization
 * execution logs with strictly DB-bounded pagination, filtering, and sorting.
 */
@Repository
public class ContactsDirectorySyncRepository {

  private static final Set<String> TRANSPORT_PARAMS = Set.of("page", "size", "sort");
  private static final Set<String> BOOLEAN_GROUP_OPS = Set.of("and", "or", "not");
  private static final int MAX_SORT_FIELDS = 3;

  private final EntityManager entityManager;

  /** Creates the repository using the contacts module entity manager. */
  public ContactsDirectorySyncRepository(final EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  /** Finds one non-deleted connector owned by {@code tenantId}. */
  @Transactional(readOnly = true)
  public Optional<DirectoryConnectorEntity> findConnector(
      final String tenantId, final String id) {
    List<DirectoryConnectorEntity> rows =
        entityManager
            .createQuery(
                "select c from DirectoryConnectorEntity c where c.tenantId = :tenantId"
                    + " and c.id = :id and c.deletedAt is null",
                DirectoryConnectorEntity.class)
            .setParameter("tenantId", tenantId)
            .setParameter("id", id)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Finds one non-deleted connector by code within {@code tenantId}. */
  @Transactional(readOnly = true)
  public Optional<DirectoryConnectorEntity> findConnectorByCode(
      final String tenantId, final String code) {
    List<DirectoryConnectorEntity> rows =
        entityManager
            .createQuery(
                "select c from DirectoryConnectorEntity c where c.tenantId = :tenantId"
                    + " and lower(c.code) = lower(:code) and c.deletedAt is null",
                DirectoryConnectorEntity.class)
            .setParameter("tenantId", tenantId)
            .setParameter("code", code)
            .setMaxResults(1)
            .getResultList();
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  /** Queries tenant-owned connectors using DB-bounded pagination, filtering, and sorting. */
  @Transactional(readOnly = true)
  public Page<DirectoryConnectorEntity> queryConnectorsPage(
      final String tenantId, final Map<String, String> filters, final Pageable pageable) {
    final Pageable safePageable = normalizeAndValidatePage(DirectoryConnectorEntity.class, pageable);
    Map<String, String> safeFilters =
        sanitizeAndValidateFilters(DirectoryConnectorEntity.class, filters);

    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<DirectoryConnectorEntity> query = cb.createQuery(DirectoryConnectorEntity.class);
    Root<DirectoryConnectorEntity> root = query.from(DirectoryConnectorEntity.class);
    List<Predicate> predicates = new ArrayList<>();
    predicates.add(cb.equal(root.get("tenantId"), tenantId));
    predicates.add(cb.isNull(root.get("deletedAt")));
    appendFilterPredicates(cb, query, root, safeFilters, predicates);
    query.where(predicates.toArray(Predicate[]::new));
    query.orderBy(buildOrders(cb, root, safePageable.getSort(), "createdAt"));

    final List<DirectoryConnectorEntity> rows =
        entityManager
            .createQuery(query)
            .setFirstResult((int) safePageable.getOffset())
            .setMaxResults(safePageable.getPageSize())
            .getResultList();

    CriteriaQuery<Long> countQuery = cb.createQuery(Long.class);
    Root<DirectoryConnectorEntity> countRoot = countQuery.from(DirectoryConnectorEntity.class);
    List<Predicate> countPredicates = new ArrayList<>();
    countPredicates.add(cb.equal(countRoot.get("tenantId"), tenantId));
    countPredicates.add(cb.isNull(countRoot.get("deletedAt")));
    appendFilterPredicates(cb, countQuery, countRoot, safeFilters, countPredicates);
    countQuery.select(cb.count(countRoot)).where(countPredicates.toArray(Predicate[]::new));
    long total = entityManager.createQuery(countQuery).getSingleResult();

    return new PageImpl<>(rows, safePageable, total);
  }

  /** Persists a new or modified directory connector. */
  @Transactional
  public DirectoryConnectorEntity saveConnector(final DirectoryConnectorEntity entity) {
    return entityManager.merge(entity);
  }

  /** Soft-deletes a tenant-owned directory connector. */
  @Transactional
  public void softDeleteConnector(
      final String tenantId, final String id, final Instant deletedAt) {
    findConnector(tenantId, id)
        .ifPresent(
            entity -> {
              entity.setDeletedAt(deletedAt);
              entity.setUpdatedAt(deletedAt);
              entityManager.merge(entity);
            });
  }

  /** Persists one directory sync log record. */
  @Transactional
  public DirectorySyncLogEntity saveSyncLog(final DirectorySyncLogEntity entity) {
    return entityManager.merge(entity);
  }

  /** Queries tenant-owned sync logs using DB-bounded pagination, filtering, and sorting. */
  @Transactional(readOnly = true)
  public Page<DirectorySyncLogEntity> querySyncLogsPage(
      final String tenantId,
      final String connectorId,
      final Map<String, String> filters,
      final Pageable pageable) {
    final Pageable safePageable = normalizeAndValidatePage(DirectorySyncLogEntity.class, pageable);
    Map<String, String> safeFilters =
        sanitizeAndValidateFilters(DirectorySyncLogEntity.class, filters);

    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<DirectorySyncLogEntity> query = cb.createQuery(DirectorySyncLogEntity.class);
    Root<DirectorySyncLogEntity> root = query.from(DirectorySyncLogEntity.class);
    List<Predicate> predicates = new ArrayList<>();
    predicates.add(cb.equal(root.get("tenantId"), tenantId));
    if (connectorId != null && !connectorId.isBlank()) {
      predicates.add(cb.equal(root.get("connectorId"), connectorId.trim()));
    }
    appendFilterPredicates(cb, query, root, safeFilters, predicates);
    query.where(predicates.toArray(Predicate[]::new));
    query.orderBy(buildOrders(cb, root, safePageable.getSort(), "startedAt"));

    final List<DirectorySyncLogEntity> rows =
        entityManager
            .createQuery(query)
            .setFirstResult((int) safePageable.getOffset())
            .setMaxResults(safePageable.getPageSize())
            .getResultList();

    CriteriaQuery<Long> countQuery = cb.createQuery(Long.class);
    Root<DirectorySyncLogEntity> countRoot = countQuery.from(DirectorySyncLogEntity.class);
    List<Predicate> countPredicates = new ArrayList<>();
    countPredicates.add(cb.equal(countRoot.get("tenantId"), tenantId));
    if (connectorId != null && !connectorId.isBlank()) {
      countPredicates.add(cb.equal(countRoot.get("connectorId"), connectorId.trim()));
    }
    appendFilterPredicates(cb, countQuery, countRoot, safeFilters, countPredicates);
    countQuery.select(cb.count(countRoot)).where(countPredicates.toArray(Predicate[]::new));
    long total = entityManager.createQuery(countQuery).getSingleResult();

    return new PageImpl<>(rows, safePageable, total);
  }

  /** Finds active external contacts previously synced by one connector prefix within a workspace. */
  @Transactional(readOnly = true)
  public List<ExternalContactEntity> findSyncedExternalContactsByPrefix(
      final String workspace, final String sourceKeyPrefix) {
    return entityManager
        .createQuery(
            "select e from ExternalContactEntity e where e.workspace = :workspace"
                + " and e.deletedAt is null and e.externalSourceKey like :prefix",
            ExternalContactEntity.class)
        .setParameter("workspace", workspace)
        .setParameter("prefix", sourceKeyPrefix + "%")
        .getResultList();
  }

  /** Persists a synced external contact row. */
  @Transactional
  public ExternalContactEntity saveExternalContact(final ExternalContactEntity entity) {
    return entityManager.merge(entity);
  }

  /** Validates page bounds and sort fields against the model's {@link org.simplepoint.core.query.TableQuery}. */
  public static Pageable normalizeAndValidatePage(
      final Class<?> modelClass, final Pageable pageable) {
    var declaration = QueryCapabilities.declaration(modelClass);
    Pageable effective =
        pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
    if (declaration == null
        || effective.isUnpaged()
        || effective.getPageSize() <= 0
        || effective.getPageSize() > declaration.maxPageSize()
        || effective.getOffset() > Integer.MAX_VALUE
        || effective.getSort().stream().count() > MAX_SORT_FIELDS) {
      throw new InvalidQueryException("查询或分页范围超限");
    }
    Set<String> seen = new HashSet<>();
    for (Sort.Order order : effective.getSort()) {
      if (!seen.add(order.getProperty())) {
        throw new InvalidQueryException("排序字段不能重复");
      }
      QueryCapabilities.require(modelClass, order.getProperty(), null, true);
    }
    return effective;
  }

  /** Validates column filters against the model's {@link org.simplepoint.core.query.TableQuery}. */
  public static Map<String, String> sanitizeAndValidateFilters(
      final Class<?> modelClass, final Map<String, String> filters) {
    Map<String, String> safe = new LinkedHashMap<>();
    if (filters == null || filters.isEmpty()) {
      return safe;
    }
    QueryDocument.validateBudget(filters);
    for (Map.Entry<String, String> entry : filters.entrySet()) {
      String field = entry.getKey();
      String value = entry.getValue();
      if (field == null) {
        throw new InvalidQueryException("筛选字段不能为空");
      }
      if (TRANSPORT_PARAMS.contains(field)) {
        continue;
      }
      if (QueryDocument.PARAMETER.equals(field) || (value != null && value.startsWith("{"))) {
        var node = QueryDocument.parse(value).where();
        if (!QueryDocument.PARAMETER.equals(field)
            && (!field.equals(node.field()) || !node.children().isEmpty())) {
          throw new InvalidQueryException("无效的列筛选");
        }
        validateQueryNode(modelClass, node);
        safe.put(field, value);
      } else {
        var condition = FilterCondition.parse(value);
        QueryCapabilities.require(modelClass, field, condition.operator(), false);
        safe.put(field, value);
      }
    }
    return safe;
  }

  private static void validateQueryNode(
      final Class<?> modelClass, final QueryDocument.Node node) {
    if (BOOLEAN_GROUP_OPS.contains(node.op())) {
      for (var child : node.children()) {
        validateQueryNode(modelClass, child);
      }
      return;
    }
    if ("exists".equals(node.op())) {
      throw new InvalidQueryException("此关联未开放查询");
    }
    QueryCapabilities.require(modelClass, node.field(), node.op(), false);
  }

  private static void appendFilterPredicates(
      final CriteriaBuilder cb,
      final CriteriaQuery<?> query,
      final Root<?> root,
      final Map<String, String> safeFilters,
      final List<Predicate> predicates) {
    for (Map.Entry<String, String> entry : safeFilters.entrySet()) {
      String field = entry.getKey();
      String value = entry.getValue();
      if (QueryDocument.PARAMETER.equals(field) || (value != null && value.startsWith("{"))) {
        predicates.add(StructuredQuery.compile(cb, query, root, QueryDocument.parse(value).where()));
      } else {
        FilterCondition condition = FilterCondition.parse(value);
        predicates.add(
            QueryPredicates.build(cb, root.get(field), condition, EscapeCharacter.DEFAULT, 100));
      }
    }
  }

  private static List<Order> buildOrders(
      final CriteriaBuilder cb,
      final Root<?> root,
      final Sort sort,
      final String defaultTimestampField) {
    List<Order> orders = new ArrayList<>();
    if (sort != null && sort.isSorted()) {
      for (Sort.Order order : sort) {
        orders.add(
            order.isAscending()
                ? cb.asc(root.get(order.getProperty()))
                : cb.desc(root.get(order.getProperty())));
      }
    } else {
      orders.add(cb.desc(root.get(defaultTimestampField)));
    }
    orders.add(cb.desc(root.get("id")));
    return orders;
  }
}
