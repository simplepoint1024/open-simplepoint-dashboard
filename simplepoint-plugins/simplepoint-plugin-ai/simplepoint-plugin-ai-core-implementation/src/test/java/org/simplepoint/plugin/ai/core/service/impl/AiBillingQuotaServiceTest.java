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
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.core.query.TablePagination;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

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

  @Test
  void queryQuotasSupportsFilteringSortingPaginationAndRejectsOversizedPage() {
    JpaAiBillingQuotaRepository repo = mock(JpaAiBillingQuotaRepository.class);
    AiScopeAccessPolicy policy = mock(AiScopeAccessPolicy.class);
    when(policy.currentManagementScope())
        .thenReturn(new ScopeAssignment(AiResourceScope.TENANT, "t-1"));
    when(repo.sumTokens(any(), any(), any(), any(), any(), any())).thenReturn(1000L);
    when(repo.sumCost(any(), any(), any(), any(), any(), any(), any()))
        .thenReturn(new BigDecimal("1.50"));

    AiBillingQuota daily = new AiBillingQuota();
    daily.setId("q-1");
    daily.setScopeType(AiResourceScope.TENANT);
    daily.setTenantId("t-1");
    daily.setName("Daily Block Quota");
    daily.setTargetType(QuotaTargetType.WORKSPACE);
    daily.setPeriod(QuotaPeriod.DAILY);
    daily.setTokenLimit(5000L);
    daily.setCurrency("USD");
    daily.setActionMode(QuotaActionMode.BLOCK);
    daily.setEnabled(true);
    daily.setUpdatedAt(Instant.parse("2026-10-01T00:00:00Z"));

    AiBillingQuota monthly = new AiBillingQuota();
    monthly.setId("q-2");
    monthly.setScopeType(AiResourceScope.TENANT);
    monthly.setTenantId("t-1");
    monthly.setName("Monthly Warn Quota");
    monthly.setTargetType(QuotaTargetType.API_KEY);
    monthly.setTargetRef("key-1");
    monthly.setPeriod(QuotaPeriod.MONTHLY);
    monthly.setCostLimit(new BigDecimal("50.00"));
    monthly.setCurrency("CNY");
    monthly.setActionMode(QuotaActionMode.WARN);
    monthly.setEnabled(true);
    monthly.setUpdatedAt(Instant.parse("2026-10-02T00:00:00Z"));

    when(repo.findByScope(eq(AiResourceScope.TENANT), eq("t-1"), eq(false)))
        .thenReturn(List.of(daily, monthly));

    AiBillingQuotaServiceImpl service = new AiBillingQuotaServiceImpl(repo, policy);

    var filtered =
        service.queryQuotas(
            Map.of("actionMode", "equals:WARN"),
            PageRequest.of(0, 50, Sort.by(Sort.Direction.ASC, "name")));
    assertEquals(1, filtered.getTotalElements());
    assertEquals("q-2", filtered.getContent().get(0).id());

    var paged = service.queryQuotas(Map.of(), PageRequest.of(0, 1));
    assertEquals(2, paged.getTotalElements());
    assertEquals(1, paged.getContent().size());
    assertEquals("q-2", paged.getContent().get(0).id());

    assertThrows(
        InvalidQueryException.class,
        () -> service.queryQuotas(Map.of(), PageRequest.of(0, TablePagination.MAX_PAGE_SIZE + 1)));
  }
}
