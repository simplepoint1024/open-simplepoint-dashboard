package org.simplepoint.plugin.ai.core.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.ai.core.api.model.AiInvocationStatus;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.repository.AiAnalyticsAggregationRepository;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.CostAttributionGroupBy;
import org.springframework.stereotype.Repository;

/**
 * Portable JPA implementation of AI cost attribution analytics aggregation (PostgreSQL & H2
 * compatible, fully database-side grouped).
 */
@Repository
public class JpaAiAnalyticsAggregationRepository implements AiAnalyticsAggregationRepository {

  private static final int MAX_GROUP_ROWS = 500;

  private static final String SCOPE_PERIOD = """
      r.scopeType = :scopeType
      and ((:tenantId is null and r.tenantId is null) or r.tenantId = :tenantId)
      and r.startedAt >= :from and r.startedAt < :to
      and r.deletedAt is null
      """;

  private static final String METRICS_PROJECTION = """
      count(r),
      sum(case when r.status = :succeeded then 1 else 0 end),
      sum(case when r.status = :failed then 1 else 0 end),
      sum(case when r.fallbackUsed = true then 1 else 0 end),
      coalesce(avg(r.durationMillis), 0),
      coalesce(sum(r.inputTokens), 0),
      coalesce(sum(r.outputTokens), 0),
      coalesce(sum(r.totalCost), 0),
      max(r.billingCurrency)
      """;

  private final EntityManager entityManager;

  /** Creates the JPA cost attribution aggregation repository. */
  public JpaAiAnalyticsAggregationRepository(final EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  @Override
  public List<GroupedMetricsRow> aggregate(
      final AiResourceScope scopeType,
      final @Nullable String tenantId,
      final Instant from,
      final Instant to,
      final CostAttributionGroupBy groupBy) {
    return switch (groupBy) {
      case MODEL -> aggregateByModel(scopeType, tenantId, from, to);
      case DEPARTMENT -> aggregateByDepartment(scopeType, tenantId, from, to);
      case PROVIDER -> aggregateByProvider(scopeType, tenantId, from, to);
      case DAY -> aggregateByDay(scopeType, tenantId, from, to);
    };
  }

  private List<GroupedMetricsRow> aggregateByModel(
      final AiResourceScope scopeType,
      final @Nullable String tenantId,
      final Instant from,
      final Instant to) {
    Query q =
        baseQuery(
            "select r.modelDefinitionId, r.modelId, "
                + METRICS_PROJECTION
                + " from AiInvocationRecord r where "
                + SCOPE_PERIOD
                + " group by r.modelDefinitionId, r.modelId"
                + " order by coalesce(sum(r.totalCost), 0) desc, count(r) desc",
            scopeType,
            tenantId,
            from,
            to);
    return mapStandardRows(q, 2);
  }

  private List<GroupedMetricsRow> aggregateByDepartment(
      final AiResourceScope scopeType,
      final @Nullable String tenantId,
      final Instant from,
      final Instant to) {
    Query q =
        baseQuery(
            "select coalesce(r.createOrgDeptId, 'UNASSIGNED'), coalesce(r.createOrgDeptId, 'UNASSIGNED'), "
                + METRICS_PROJECTION
                + " from AiInvocationRecord r where "
                + SCOPE_PERIOD
                + " group by r.createOrgDeptId"
                + " order by coalesce(sum(r.totalCost), 0) desc, count(r) desc",
            scopeType,
            tenantId,
            from,
            to);
    return mapStandardRows(q, 2);
  }

  private List<GroupedMetricsRow> aggregateByProvider(
      final AiResourceScope scopeType,
      final @Nullable String tenantId,
      final Instant from,
      final Instant to) {
    Query q =
        baseQuery(
            "select r.providerDefinitionId, r.providerType, "
                + METRICS_PROJECTION
                + " from AiInvocationRecord r where "
                + SCOPE_PERIOD
                + " group by r.providerDefinitionId, r.providerType"
                + " order by coalesce(sum(r.totalCost), 0) desc, count(r) desc",
            scopeType,
            tenantId,
            from,
            to);
    return mapStandardRows(q, 2);
  }

  private List<GroupedMetricsRow> aggregateByDay(
      final AiResourceScope scopeType,
      final @Nullable String tenantId,
      final Instant from,
      final Instant to) {
    Query q =
        baseQuery(
            "select year(r.startedAt), month(r.startedAt), day(r.startedAt), "
                + METRICS_PROJECTION
                + " from AiInvocationRecord r where "
                + SCOPE_PERIOD
                + " group by year(r.startedAt), month(r.startedAt), day(r.startedAt)"
                + " order by year(r.startedAt) asc, month(r.startedAt) asc, day(r.startedAt) asc",
            scopeType,
            tenantId,
            from,
            to);
    List<Object[]> rows = getRows(q);
    List<GroupedMetricsRow> out = new ArrayList<>(rows.size());
    for (Object[] row : rows) {
      int year = (int) number(row[0]);
      int month = (int) number(row[1]);
      int day = (int) number(row[2]);
      String label = String.format("%04d-%02d-%02d", year, month, day);
      out.add(toMetricsRow(label, label, row, 3));
    }
    return List.copyOf(out);
  }

  private Query baseQuery(
      final String jpql,
      final AiResourceScope scopeType,
      final @Nullable String tenantId,
      final Instant from,
      final Instant to) {
    return entityManager
        .createQuery(jpql)
        .setParameter("scopeType", scopeType)
        .setParameter("tenantId", tenantId)
        .setParameter("from", from)
        .setParameter("to", to)
        .setParameter("succeeded", AiInvocationStatus.SUCCEEDED)
        .setParameter("failed", AiInvocationStatus.FAILED)
        .setMaxResults(MAX_GROUP_ROWS);
  }

  private List<GroupedMetricsRow> mapStandardRows(final Query query, final int metricsOffset) {
    List<Object[]> rows = getRows(query);
    List<GroupedMetricsRow> out = new ArrayList<>(rows.size());
    for (Object[] row : rows) {
      String key = row[0] == null ? "UNKNOWN" : String.valueOf(row[0]);
      String label = row[1] == null ? key : String.valueOf(row[1]);
      out.add(toMetricsRow(key, label, row, metricsOffset));
    }
    return List.copyOf(out);
  }

  private GroupedMetricsRow toMetricsRow(
      final String key, final String label, final Object[] row, final int offset) {
    return new GroupedMetricsRow(
        key,
        label,
        number(row[offset]),
        number(row[offset + 1]),
        number(row[offset + 2]),
        number(row[offset + 3]),
        decimalDouble(row[offset + 4]),
        number(row[offset + 5]),
        number(row[offset + 6]),
        bigDecimal(row[offset + 7]),
        row[offset + 8] == null ? null : String.valueOf(row[offset + 8]));
  }

  @SuppressWarnings("unchecked")
  private static List<Object[]> getRows(final Query query) {
    return query.getResultList();
  }

  private static long number(final @Nullable Object value) {
    return value instanceof Number num ? num.longValue() : 0L;
  }

  private static double decimalDouble(final @Nullable Object value) {
    return value instanceof Number num ? num.doubleValue() : 0.0D;
  }

  private static BigDecimal bigDecimal(final @Nullable Object value) {
    if (value instanceof BigDecimal bd) {
      return bd;
    }
    if (value instanceof Number num) {
      return BigDecimal.valueOf(num.doubleValue());
    }
    return BigDecimal.ZERO;
  }
}
