package org.simplepoint.plugin.ai.core.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.ai.core.api.entity.AiBillingQuota;
import org.simplepoint.plugin.ai.core.api.exception.AiGatewayAccessException;
import org.simplepoint.plugin.ai.core.api.exception.AiGatewayAccessException.FailureType;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.QuotaActionMode;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.QuotaPeriod;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.QuotaTargetType;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.SaveBillingQuotaRequest;
import org.simplepoint.plugin.ai.core.repository.JpaAiBillingQuotaRepository;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy.ScopeAssignment;

class AiBillingQuotaServiceTest {

  @Test
  void createAndEnforceBlockAndWarnQuotas() {
    JpaAiBillingQuotaRepository repo = mock(JpaAiBillingQuotaRepository.class);
    AiScopeAccessPolicy policy = mock(AiScopeAccessPolicy.class);
    when(policy.currentManagementScope())
        .thenReturn(new ScopeAssignment(AiResourceScope.TENANT, "t-1"));
    when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
    when(repo.sumTokens(any(), any(), any(), any(), any(), any())).thenReturn(5000L);
    when(repo.sumCost(any(), any(), any(), any(), any(), any(), any()))
        .thenReturn(new BigDecimal("12.50"));

    AiBillingQuotaServiceImpl service = new AiBillingQuotaServiceImpl(repo, policy);
    var created =
        service.createQuota(
            new SaveBillingQuotaRequest(
                "月度租户硬限额",
                QuotaTargetType.WORKSPACE,
                null,
                QuotaPeriod.MONTHLY,
                10_000L,
                new BigDecimal("10.00"),
                "USD",
                QuotaActionMode.BLOCK,
                true,
                "控制月度 AI 预算"));
    assertEquals("月度租户硬限额", created.name());
    assertTrue(created.breached()); // 12.50 >= 10.00

    AiBillingQuota blockQuota = new AiBillingQuota();
    blockQuota.setId("q-block");
    blockQuota.setScopeType(AiResourceScope.TENANT);
    blockQuota.setTenantId("t-1");
    blockQuota.setName("月度租户硬限额");
    blockQuota.setTargetType(QuotaTargetType.WORKSPACE);
    blockQuota.setPeriod(QuotaPeriod.MONTHLY);
    blockQuota.setTokenLimit(10_000L);
    blockQuota.setCostLimit(new BigDecimal("10.00"));
    blockQuota.setCurrency("USD");
    blockQuota.setActionMode(QuotaActionMode.BLOCK);
    blockQuota.setEnabled(true);

    when(repo.findByScope(eq(AiResourceScope.TENANT), eq("t-1"), eq(true)))
        .thenReturn(List.of(blockQuota));

    AiGatewayAccessException blocked =
        assertThrows(
            AiGatewayAccessException.class,
            () -> service.enforceGatewayQuotas(AiResourceScope.TENANT, "t-1", "key-1", null));
    assertEquals(FailureType.RATE_LIMIT, blocked.getFailureType());

    // Switch to WARN mode -> does not throw
    blockQuota.setActionMode(QuotaActionMode.WARN);
    service.enforceGatewayQuotas(AiResourceScope.TENANT, "t-1", "key-1", null);

    // Below threshold -> not breached
    when(repo.sumCost(any(), any(), any(), any(), any(), any(), any()))
        .thenReturn(new BigDecimal("2.00"));
    when(repo.findByScope(eq(AiResourceScope.TENANT), eq("t-1"), anyBoolean()))
        .thenReturn(List.of(blockQuota));
    assertFalse(service.listQuotas().get(0).breached());
  }
}
