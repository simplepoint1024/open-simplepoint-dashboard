package org.simplepoint.plugin.ai.core.api.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.CostAttributionGroupBy;

/** Database-side aggregation contract for AI cost attribution analytics. */
public interface AiAnalyticsAggregationRepository {

  /** One raw grouped aggregate row returned from the database. */
  record GroupedMetricsRow(
      String groupKey,
      String groupLabel,
      long calls,
      long succeededCalls,
      long failedCalls,
      long fallbackCalls,
      double avgLatencyMs,
      long inputTokens,
      long outputTokens,
      BigDecimal estimatedCost,
      @Nullable String currency) {}

  /** Aggregates invocation records inside the active scope and window by the requested dimension. */
  List<GroupedMetricsRow> aggregate(
      AiResourceScope scopeType,
      @Nullable String tenantId,
      Instant from,
      Instant to,
      CostAttributionGroupBy groupBy);
}
