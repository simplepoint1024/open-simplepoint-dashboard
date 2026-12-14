package org.simplepoint.plugin.ai.core.api.service;

import java.util.List;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.BillingQuotaView;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.SaveBillingQuotaRequest;

/** Manages AI token/cost budget quotas and enforces them on the model gateway. */
public interface AiBillingQuotaService {

  /** Lists all quotas in the caller's management scope with live period utilization. */
  List<BillingQuotaView> listQuotas();

  /** Creates a new AI budget quota in the caller's management scope. */
  BillingQuotaView createQuota(SaveBillingQuotaRequest request);

  /** Updates an existing AI budget quota in the caller's management scope. */
  BillingQuotaView updateQuota(String id, SaveBillingQuotaRequest request);

  /** Soft-deletes an existing AI budget quota in the caller's management scope. */
  void deleteQuota(String id);

  /**
   * Evaluates all matching active quotas and throws {@code AiGatewayAccessException(RATE_LIMIT)}
   * when any enabled {@code BLOCK} quota is exceeded.
   */
  void enforceGatewayQuotas(
      AiResourceScope scopeType,
      String tenantId,
      String apiKeyId,
      String modelDefinitionId);
}
