package org.simplepoint.plugin.ai.core.api.vo;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Contracts for AI cost attribution analytics, CSV export, and model circuit-breaker telemetry. */
public final class AiAnalyticsModels {

  private AiAnalyticsModels() {}

  /** Supported grouping dimensions for AI cost attribution reports. */
  public enum CostAttributionGroupBy {
    MODEL,
    DEPARTMENT,
    DAY,
    PROVIDER
  }

  /** Circuit breaker state for one configured AI model definition. */
  public enum ModelCircuitState {
    CLOSED,
    OPEN,
    HALF_OPEN
  }

  /** Caller capabilities on the AI analytics & routing governance workbench. */
  public record AiAnalyticsCapabilitiesView(
      String scopeType,
      @Nullable String tenantId,
      boolean canView,
      boolean canExport,
      boolean canManageResilience) {}

  /** One aggregated cost and performance breakdown row. */
  public record CostAttributionRow(
      String groupKey,
      String groupLabel,
      long calls,
      long succeededCalls,
      long failedCalls,
      long fallbackCalls,
      double successRate,
      double avgLatencyMs,
      long inputTokens,
      long outputTokens,
      long totalTokens,
      BigDecimal estimatedCost,
      String currency) {}

  /** Scope-isolated AI cost attribution summary and grouped breakdown report. */
  public record CostAttributionReport(
      String scopeType,
      @Nullable String tenantId,
      int days,
      CostAttributionGroupBy groupBy,
      Instant from,
      Instant to,
      long totalCalls,
      long succeededCalls,
      long failedCalls,
      long fallbackCalls,
      double successRate,
      double avgLatencyMs,
      long totalInputTokens,
      long totalOutputTokens,
      long totalTokens,
      BigDecimal estimatedCost,
      String currency,
      List<CostAttributionRow> groups) {}

  /** Live circuit-breaker telemetry and resilience configuration for one model definition. */
  public record ModelCircuitHealthView(
      String modelDefinitionId,
      String modelId,
      String displayName,
      String providerId,
      String providerName,
      String modelType,
      boolean enabled,
      boolean available,
      ModelCircuitState state,
      String healthStatus,
      int consecutiveFailures,
      long totalFailures,
      long totalSuccesses,
      long slowCallCount,
      @Nullable Long lastLatencyMs,
      @Nullable Instant openUntil,
      @Nullable Instant lastFailureAt,
      @Nullable String lastErrorSummary,
      List<String> fallbackModelIds,
      int circuitErrorThreshold,
      int circuitOpenSeconds,
      int latencyThresholdMs) {}

  /** Request payload updating fallback chain and circuit-breaker thresholds on a model definition. */
  public record ModelResilienceUpdateRequest(
      @Nullable List<String> fallbackModelIds,
      @Nullable Integer circuitErrorThreshold,
      @Nullable Integer circuitOpenSeconds,
      @Nullable Integer latencyThresholdMs) {}
}
