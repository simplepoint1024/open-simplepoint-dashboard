package org.simplepoint.plugin.ai.core.api.vo;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Scope-isolated model billing report contracts. */
public final class AiBillingModels {

  private AiBillingModels() {
  }

  /** Billing totals for one currency. Different currencies are never combined. */
  public record CurrencySummary(
      String currency,
      long invocationCount,
      long inputTokens,
      long cachedInputTokens,
      long outputTokens,
      BigDecimal inputCost,
      BigDecimal cachedInputCost,
      BigDecimal outputCost,
      BigDecimal requestCost,
      BigDecimal totalCost
  ) {
  }

  /** Per-model billing totals within one currency. */
  public record ModelSummary(
      String modelDefinitionId,
      String modelId,
      String currency,
      long invocationCount,
      long inputTokens,
      long outputTokens,
      BigDecimal totalCost
  ) {
  }

  /** Complete billing overview for a validated time range. */
  public record BillingSummary(
      Instant from,
      Instant to,
      long invocationCount,
      long pricedInvocationCount,
      long unpricedInvocationCount,
      List<CurrencySummary> currencies,
      List<ModelSummary> models
  ) {
  }

  /** Enforcement target granularity of an AI budget quota. */
  public enum QuotaTargetType {
    WORKSPACE,
    API_KEY,
    MODEL
  }

  /** Rolling UTC calendar period of an AI budget quota. */
  public enum QuotaPeriod {
    DAILY,
    MONTHLY
  }

  /** Action taken once an AI budget quota is exceeded. */
  public enum QuotaActionMode {
    WARN,
    BLOCK
  }

  /** Live quota policy view enriched with current-period token and cost consumption. */
  public record BillingQuotaView(
      String id,
      String name,
      QuotaTargetType targetType,
      String targetRef,
      QuotaPeriod period,
      Long tokenLimit,
      BigDecimal costLimit,
      String currency,
      QuotaActionMode actionMode,
      boolean enabled,
      String description,
      long currentTokens,
      BigDecimal currentCost,
      boolean breached,
      Instant periodStart,
      Instant periodEnd,
      Instant updatedAt
  ) {
  }

  /** Request payload for creating or updating an AI budget quota. */
  public record SaveBillingQuotaRequest(
      String name,
      QuotaTargetType targetType,
      String targetRef,
      QuotaPeriod period,
      Long tokenLimit,
      BigDecimal costLimit,
      String currency,
      QuotaActionMode actionMode,
      Boolean enabled,
      String description
  ) {
  }
}
