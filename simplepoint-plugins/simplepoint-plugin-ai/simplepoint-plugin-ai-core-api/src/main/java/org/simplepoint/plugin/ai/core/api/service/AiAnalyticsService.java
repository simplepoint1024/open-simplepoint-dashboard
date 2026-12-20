package org.simplepoint.plugin.ai.core.api.service;

import java.util.List;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.AiAnalyticsCapabilitiesView;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.CostAttributionGroupBy;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.CostAttributionReport;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.ModelCircuitHealthView;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.ModelResilienceUpdateRequest;

/** Scope-isolated AI cost attribution analytics and model resilience / circuit-breaker service. */
public interface AiAnalyticsService {

  /** Returns the current caller's analytics and routing-governance capabilities. */
  AiAnalyticsCapabilitiesView capabilities();

  /** Aggregates invocation cost, token usage, latency, and success rate within the active scope. */
  CostAttributionReport costAttribution(int days, CostAttributionGroupBy groupBy);

  /** Exports the cost attribution report as a UTF-8 BOM CSV string with formula neutralization. */
  String exportCostAttributionCsv(int days, CostAttributionGroupBy groupBy);

  /** Lists live circuit-breaker health and fallback routing configuration for visible models. */
  List<ModelCircuitHealthView> listCircuitHealth();

  /** Updates fallback models and circuit-breaker thresholds on one owned model definition. */
  ModelCircuitHealthView updateModelResilience(
      String modelDefinitionId, ModelResilienceUpdateRequest request);

  /** Resets an open or degraded circuit breaker back to closed for one owned model definition. */
  ModelCircuitHealthView resetCircuit(String modelDefinitionId);
}
