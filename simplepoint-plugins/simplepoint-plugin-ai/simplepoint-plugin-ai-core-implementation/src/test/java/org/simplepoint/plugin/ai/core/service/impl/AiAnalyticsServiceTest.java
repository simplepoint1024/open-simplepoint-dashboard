package org.simplepoint.plugin.ai.core.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.ai.core.api.entity.AiInvocationRecord;
import org.simplepoint.plugin.ai.core.api.entity.AiModelDefinition;
import org.simplepoint.plugin.ai.core.api.entity.AiProviderDefinition;
import org.simplepoint.plugin.ai.core.api.model.AiBillingStatus;
import org.simplepoint.plugin.ai.core.api.model.AiInvocationOperation;
import org.simplepoint.plugin.ai.core.api.model.AiInvocationStatus;
import org.simplepoint.plugin.ai.core.api.model.AiModelType;
import org.simplepoint.plugin.ai.core.api.model.AiProviderType;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.repository.AiAnalyticsAggregationRepository;
import org.simplepoint.plugin.ai.core.api.repository.AiAnalyticsAggregationRepository.GroupedMetricsRow;
import org.simplepoint.plugin.ai.core.api.repository.AiModelDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.repository.AiProviderDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.CostAttributionGroupBy;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.ModelResilienceUpdateRequest;
import org.simplepoint.plugin.ai.core.repository.JpaAiAnalyticsAggregationRepository;
import org.simplepoint.plugin.ai.core.service.support.AiModelCircuitBreaker;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy.ScopeAssignment;

/** Tests for {@link AiAnalyticsServiceImpl} and {@link JpaAiAnalyticsAggregationRepository}. */
class AiAnalyticsServiceTest {

  @AfterEach
  void clearContext() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void aggregatesByAllDimensionsAndExportsFormulaSafeBomCsv() {
    final AiAnalyticsAggregationRepository aggRepo = mock(AiAnalyticsAggregationRepository.class);
    final AiModelDefinitionRepository modelRepo = mock(AiModelDefinitionRepository.class);
    final AiProviderDefinitionRepository providerRepo = mock(AiProviderDefinitionRepository.class);
    final AiScopeAccessPolicy policy = mock(AiScopeAccessPolicy.class);
    final AiModelCircuitBreaker breaker = new AiModelCircuitBreaker();
    Clock fixedClock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC);

    when(policy.currentManagementScope())
        .thenReturn(new ScopeAssignment(AiResourceScope.TENANT, "tenant-a"));
    when(aggRepo.aggregate(
            eq(AiResourceScope.TENANT),
            eq("tenant-a"),
            any(),
            any(),
            eq(CostAttributionGroupBy.MODEL)))
        .thenReturn(
            List.of(
                new GroupedMetricsRow(
                    "m-1",
                    "=SUM(A1:A2)",
                    10,
                    9,
                    1,
                    2,
                    320.5,
                    5000,
                    2500,
                    new BigDecimal("1.234567"),
                    "USD"),
                new GroupedMetricsRow(
                    "m-2",
                    "claude-3-7",
                    10,
                    10,
                    0,
                    0,
                    180.0,
                    3000,
                    1500,
                    new BigDecimal("0.765433"),
                    "USD")));

    AiAnalyticsServiceImpl service =
        new AiAnalyticsServiceImpl(aggRepo, modelRepo, providerRepo, policy, breaker, fixedClock);

    var report = service.costAttribution(30, CostAttributionGroupBy.MODEL);
    assertEquals("TENANT", report.scopeType());
    assertEquals("tenant-a", report.tenantId());
    assertEquals(20L, report.totalCalls());
    assertEquals(19L, report.succeededCalls());
    assertEquals(1L, report.failedCalls());
    assertEquals(2L, report.fallbackCalls());
    assertEquals(95.0D, report.successRate());
    assertEquals(250.25D, report.avgLatencyMs());
    assertEquals(8000L, report.totalInputTokens());
    assertEquals(4000L, report.totalOutputTokens());
    assertEquals(12000L, report.totalTokens());
    assertEquals(new BigDecimal("2.000000"), report.estimatedCost());
    assertEquals("USD", report.currency());
    assertEquals(2, report.groups().size());

    String csv = service.exportCostAttributionCsv(30, CostAttributionGroupBy.MODEL);
    assertTrue(csv.startsWith("\uFEFFGroupKey,GroupLabel,"));
    // Formula injection neutralized with leading apostrophe.
    assertTrue(csv.contains("\"'=SUM(A1:A2)\""));
    assertTrue(csv.contains("\"claude-3-7\""));

    assertThrows(
        IllegalArgumentException.class,
        () -> service.costAttribution(400, CostAttributionGroupBy.MODEL));
  }

  @Test
  void capabilitiesCircuitHealthUpdateAndResetEnforceScope() {
    final AiAnalyticsAggregationRepository aggRepo = mock(AiAnalyticsAggregationRepository.class);
    final AiModelDefinitionRepository modelRepo = mock(AiModelDefinitionRepository.class);
    final AiProviderDefinitionRepository providerRepo = mock(AiProviderDefinitionRepository.class);
    final AiScopeAccessPolicy policy = mock(AiScopeAccessPolicy.class);
    final AiModelCircuitBreaker breaker = new AiModelCircuitBreaker();

    when(policy.currentManagementScope())
        .thenReturn(new ScopeAssignment(AiResourceScope.TENANT, "tenant-a"));
    when(policy.canConfigureCurrentScope()).thenReturn(true);
    when(policy.canUseResource(AiResourceScope.SYSTEM, null)).thenReturn(true);

    AiModelDefinition primary = new AiModelDefinition();
    primary.setId("m-1");
    primary.setModelId("gpt-4o");
    primary.setDisplayName("GPT-4o");
    primary.setProviderId("p-1");
    primary.setModelType(AiModelType.LLM);
    primary.setScopeType(AiResourceScope.TENANT);
    primary.setTenantId("tenant-a");
    primary.setEnabled(true);
    primary.setAvailable(true);

    AiModelDefinition fallback = new AiModelDefinition();
    fallback.setId("m-2");
    fallback.setModelId("claude-3-7");
    fallback.setProviderId("p-1");
    fallback.setModelType(AiModelType.LLM);
    fallback.setScopeType(AiResourceScope.SYSTEM);
    fallback.setEnabled(true);
    fallback.setAvailable(true);

    AiProviderDefinition p1 = new AiProviderDefinition();
    p1.setId("p-1");
    p1.setName("Primary OpenAI");

    when(modelRepo.findAllAvailableForTenant("tenant-a")).thenReturn(List.of(primary, fallback));
    when(modelRepo.findActiveById("m-1")).thenReturn(Optional.of(primary));
    when(modelRepo.findActiveById("m-2")).thenReturn(Optional.of(fallback));
    when(modelRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(providerRepo.findActiveById("p-1")).thenReturn(Optional.of(p1));

    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setUserId("u-1");
    ctx.setResources(List.of("ai.workbench.analytics", "ai.workbench.models.edit"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);

    AiAnalyticsServiceImpl service =
        new AiAnalyticsServiceImpl(aggRepo, modelRepo, providerRepo, policy, breaker);

    var caps = service.capabilities();
    assertTrue(caps.canView());
    assertTrue(caps.canExport());
    assertTrue(caps.canManageResilience());

    var updated =
        service.updateModelResilience(
            "m-1", new ModelResilienceUpdateRequest(List.of("m-2"), 4, 90, 8000));
    assertEquals(List.of("m-2"), updated.fallbackModelIds());
    assertEquals(4, updated.circuitErrorThreshold());
    assertEquals(90, updated.circuitOpenSeconds());
    assertEquals(8000, updated.latencyThresholdMs());
    assertEquals("Primary OpenAI", updated.providerName());

    var healthList = service.listCircuitHealth();
    assertEquals(2, healthList.size());

    var reset = service.resetCircuit("m-1");
    assertEquals("HEALTHY", reset.healthStatus());
  }

  @Test
  void jpaAnalyticsAggregationRepositoryGroupsAcrossModelDepartmentDayAndProviderInH2() {
    var registry =
        new StandardServiceRegistryBuilder()
            .applySetting("hibernate.connection.url", "jdbc:h2:mem:ai-analytics-" + UUID.randomUUID())
            .applySetting("hibernate.hbm2ddl.auto", "create-drop")
            .applySetting(
                "hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl")
            .build();
    try (SessionFactory factory =
            new MetadataSources(registry)
                .addAnnotatedClass(AiInvocationRecord.class)
                .buildMetadata()
                .buildSessionFactory();
        Session session = factory.openSession()) {
      session.beginTransaction();
      Instant t1 = Instant.parse("2026-12-18T10:00:00Z");
      Instant t2 = Instant.parse("2026-12-19T14:00:00Z");

      session.persist(
          invocation(
              AiResourceScope.TENANT,
              "tenant-a",
              "dept-rd",
              "p-1",
              AiProviderType.OPENAI,
              "m-1",
              "gpt-4o",
              AiInvocationStatus.SUCCEEDED,
              false,
              200L,
              100,
              50,
              new BigDecimal("0.015000"),
              t1));
      session.persist(
          invocation(
              AiResourceScope.TENANT,
              "tenant-a",
              "dept-fin",
              "p-2",
              AiProviderType.ANTHROPIC,
              "m-2",
              "claude-3-7",
              AiInvocationStatus.FAILED,
              true,
              400L,
              200,
              0,
              BigDecimal.ZERO,
              t2));
      // Foreign tenant must be excluded!
      session.persist(
          invocation(
              AiResourceScope.TENANT,
              "tenant-b",
              "dept-other",
              "p-1",
              AiProviderType.OPENAI,
              "m-1",
              "gpt-4o",
              AiInvocationStatus.SUCCEEDED,
              false,
              100L,
              999,
              999,
              new BigDecimal("9.99"),
              t2));
      session.flush();

      JpaAiAnalyticsAggregationRepository repo = new JpaAiAnalyticsAggregationRepository(session);
      Instant from = Instant.parse("2026-12-01T00:00:00Z");
      Instant to = Instant.parse("2026-12-21T00:00:00Z");

      var byModel =
          repo.aggregate(AiResourceScope.TENANT, "tenant-a", from, to, CostAttributionGroupBy.MODEL);
      assertEquals(2, byModel.size());
      assertEquals("m-1", byModel.get(0).groupKey());
      assertEquals(1L, byModel.get(0).succeededCalls());

      var byDept =
          repo.aggregate(
              AiResourceScope.TENANT, "tenant-a", from, to, CostAttributionGroupBy.DEPARTMENT);
      assertEquals(2, byDept.size());
      assertTrue(byDept.stream().anyMatch(r -> "dept-rd".equals(r.groupKey())));
      assertTrue(byDept.stream().anyMatch(r -> "dept-fin".equals(r.groupKey())));
      assertFalse(byDept.stream().anyMatch(r -> "dept-other".equals(r.groupKey())));

      var byProvider =
          repo.aggregate(
              AiResourceScope.TENANT, "tenant-a", from, to, CostAttributionGroupBy.PROVIDER);
      assertEquals(2, byProvider.size());

      var byDay =
          repo.aggregate(AiResourceScope.TENANT, "tenant-a", from, to, CostAttributionGroupBy.DAY);
      assertEquals(2, byDay.size());
      assertEquals("2026-12-18", byDay.get(0).groupKey());
      assertEquals("2026-12-19", byDay.get(1).groupKey());
      assertEquals(1L, byDay.get(1).fallbackCalls());

      session.getTransaction().rollback();
    }
  }

  private static AiInvocationRecord invocation(
      final AiResourceScope scope,
      final String tenantId,
      final String deptId,
      final String providerId,
      final AiProviderType providerType,
      final String modelDefId,
      final String modelId,
      final AiInvocationStatus status,
      final boolean fallbackUsed,
      final long durationMs,
      final int inTokens,
      final int outTokens,
      final BigDecimal cost,
      final Instant startedAt) {
    AiInvocationRecord rec = new AiInvocationRecord();
    rec.setId(UUID.randomUUID().toString());
    rec.setScopeType(scope);
    rec.setTenantId(tenantId);
    rec.setCreateOrgDeptId(deptId);
    rec.setProviderDefinitionId(providerId);
    rec.setProviderType(providerType);
    rec.setModelDefinitionId(modelDefId);
    rec.setModelId(modelId);
    rec.setOperation(AiInvocationOperation.GENERATION);
    rec.setStatus(status);
    rec.setFallbackUsed(fallbackUsed);
    rec.setDurationMillis(durationMs);
    rec.setInputTokens(inTokens);
    rec.setOutputTokens(outTokens);
    rec.setTotalTokens(inTokens + outTokens);
    rec.setBillingStatus(AiBillingStatus.CALCULATED);
    rec.setBillingCurrency("USD");
    rec.setTotalCost(cost);
    rec.setStartedAt(startedAt);
    return rec;
  }
}
