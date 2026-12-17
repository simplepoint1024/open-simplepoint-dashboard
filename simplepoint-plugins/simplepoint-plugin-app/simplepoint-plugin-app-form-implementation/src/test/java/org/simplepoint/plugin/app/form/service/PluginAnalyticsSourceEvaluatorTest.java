package org.simplepoint.plugin.app.form.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.Aggregation;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.ChartType;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DateRangePreset;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.Tone;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetKind;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetSpec;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceTaxAnalyticsView;
import org.simplepoint.plugin.invoice.api.service.InvoiceAnalyticsPort;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PlatformPluginStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantActivationStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UninstallPolicyMode;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;

class PluginAnalyticsSourceEvaluatorTest {

  @AfterEach
  void clearContext() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  private static void setTenantMemberContext(final Set<String> resources) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("user-1");
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setActorRole(AuthorizationActorRole.TENANT_MEMBER);
    ctx.setIsAdministrator(false);
    ctx.setResources(resources);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static void setTenantAdminContext() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("admin-1");
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setActorRole(AuthorizationActorRole.TENANT_ADMIN);
    ctx.setIsAdministrator(false);
    ctx.setResources(Set.of());
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  @Test
  void listsTargetsAndEvaluatesTaxAndComplianceWidgetsWhenActive() {
    setTenantMemberContext(
        Set.of(
            PluginAnalyticsSourceEvaluator.INVOICE_POOL_VIEW_AUTHORITY,
            PluginAnalyticsSourceEvaluator.INVOICE_RISKS_VIEW_AUTHORITY));
    PluginRegistryPort registry = mock(PluginRegistryPort.class);
    InvoiceAnalyticsPort analyticsPort = mock(InvoiceAnalyticsPort.class);
    when(registry.isPluginActiveForTenant("tenant-1", "com.simplepoint.invoice")).thenReturn(true);
    when(analyticsPort.evaluateTaxSummary("tenant-1", "THIS_MONTH"))
        .thenReturn(
            new InvoiceTaxAnalyticsView(
                "tenant-1",
                "THIS_MONTH",
                12L,
                new BigDecimal("10600.00"),
                new BigDecimal("10000.00"),
                new BigDecimal("600.00"),
                new BigDecimal("480.00"),
                new BigDecimal("120.00"),
                Map.of(
                    "DIGITAL_VAT_SPECIAL", new BigDecimal("8480.00"),
                    "DIGITAL_VAT_NORMAL", new BigDecimal("2120.00")),
                Map.of(
                    "DIGITAL_VAT_SPECIAL", new BigDecimal("480.00"),
                    "DIGITAL_VAT_NORMAL", new BigDecimal("120.00"))));
    when(analyticsPort.evaluateComplianceMetrics("tenant-1", "THIS_MONTH"))
        .thenReturn(
            new InvoiceComplianceAnalyticsView(
                "tenant-1",
                "THIS_MONTH",
                12L,
                10L,
                new BigDecimal("0.8333"),
                1L,
                3L,
                2L,
                2L,
                Map.of("RED_FLUSHED", 1L, "SENSITIVE_GOODS", 1L)));

    PluginAnalyticsSourceEvaluator evaluator =
        new PluginAnalyticsSourceEvaluator(registry, analyticsPort);

    var targets = evaluator.listPluginTargets("tenant-1");
    assertEquals(2, targets.size());
    assertEquals("plugin:com.simplepoint.invoice", targets.getFirst().applicationId());

    // Tax KPI
    WidgetSpec taxKpi =
        new WidgetSpec(
            "inv-ded-tax",
            "本月已核验可抵扣进项税",
            WidgetKind.KPI,
            PluginAnalyticsSourceEvaluator.INVOICE_APP_ID,
            PluginAnalyticsSourceEvaluator.INVOICE_TAX_SUMMARY_SOURCE,
            Aggregation.SUM,
            "verifiedDeductibleTaxTotal",
            null,
            List.of(),
            null,
            null,
            null,
            null,
            "元",
            Tone.SUCCESS,
            6,
            ChartType.NUMBER,
            null,
            null,
            null,
            null);
    WidgetResult taxKpiRes = evaluator.evaluateWidget("tenant-1", taxKpi, DateRangePreset.THIS_MONTH);
    assertTrue(taxKpiRes.accessible());
    assertEquals(new BigDecimal("480.00"), taxKpiRes.value());
    assertEquals(12L, taxKpiRes.recordCount());

    // Tax Breakdown
    WidgetSpec taxBreakdown =
        new WidgetSpec(
            "inv-cat-breakdown",
            "各品类发票价税占比",
            WidgetKind.BREAKDOWN,
            PluginAnalyticsSourceEvaluator.INVOICE_APP_ID,
            PluginAnalyticsSourceEvaluator.INVOICE_TAX_SUMMARY_SOURCE,
            Aggregation.SUM,
            "totalGrossAmount",
            "invoiceCategory",
            List.of(),
            null,
            null,
            null,
            10,
            "元",
            Tone.PRIMARY,
            12,
            ChartType.DONUT,
            null,
            null,
            null,
            null);
    WidgetResult breakdownRes =
        evaluator.evaluateWidget("tenant-1", taxBreakdown, DateRangePreset.THIS_MONTH);
    assertTrue(breakdownRes.accessible());
    assertEquals(2, breakdownRes.buckets().size());
    assertEquals("数电专票", breakdownRes.buckets().getFirst().label());

    // Compliance Rate KPI
    WidgetSpec rateKpi =
        new WidgetSpec(
            "inv-verify-rate",
            "发票验真覆盖率",
            WidgetKind.KPI,
            PluginAnalyticsSourceEvaluator.INVOICE_APP_ID,
            PluginAnalyticsSourceEvaluator.INVOICE_COMPLIANCE_SOURCE,
            Aggregation.AVG,
            "verificationRate",
            null,
            List.of(),
            null,
            null,
            null,
            null,
            "%",
            Tone.PRIMARY,
            6,
            ChartType.NUMBER,
            null,
            null,
            null,
            null);
    WidgetResult rateRes = evaluator.evaluateWidget("tenant-1", rateKpi, DateRangePreset.THIS_MONTH);
    assertTrue(rateRes.accessible());
    assertEquals(new BigDecimal("83.33"), rateRes.value());

    // Compliance Alert List
    WidgetSpec alertList =
        new WidgetSpec(
            "inv-alerts",
            "发票风险预警分布",
            WidgetKind.ALERT_LIST,
            PluginAnalyticsSourceEvaluator.INVOICE_APP_ID,
            PluginAnalyticsSourceEvaluator.INVOICE_COMPLIANCE_SOURCE,
            Aggregation.COUNT,
            null,
            null,
            List.of(),
            null,
            null,
            null,
            10,
            "条",
            Tone.DANGER,
            12,
            null,
            null,
            null,
            null,
            null);
    WidgetResult alertRes =
        evaluator.evaluateWidget("tenant-1", alertList, DateRangePreset.THIS_MONTH);
    assertTrue(alertRes.accessible());
    assertEquals(2, alertRes.rows().size());
  }

  @Test
  void gracefullyDegradesToPluginUninstalledWhenInactive() {
    PluginRegistryPort registry = mock(PluginRegistryPort.class);
    InvoiceAnalyticsPort analyticsPort = mock(InvoiceAnalyticsPort.class);
    when(registry.isPluginActiveForTenant("tenant-1", "com.simplepoint.invoice")).thenReturn(false);

    PluginAnalyticsSourceEvaluator evaluator =
        new PluginAnalyticsSourceEvaluator(registry, analyticsPort);
    assertTrue(evaluator.listPluginTargets("tenant-1").isEmpty());

    WidgetSpec spec =
        new WidgetSpec(
            "inv-ded-tax",
            "进项税",
            WidgetKind.KPI,
            PluginAnalyticsSourceEvaluator.INVOICE_APP_ID,
            PluginAnalyticsSourceEvaluator.INVOICE_TAX_SUMMARY_SOURCE,
            Aggregation.SUM,
            "verifiedDeductibleTaxTotal",
            null,
            List.of(),
            null,
            null,
            null,
            null,
            "元",
            Tone.PRIMARY,
            6,
            ChartType.NUMBER,
            null,
            null,
            null,
            null);
    WidgetResult degraded = evaluator.evaluateWidget("tenant-1", spec, DateRangePreset.ALL);
    assertFalse(degraded.accessible());
    assertEquals("PLUGIN_UNINSTALLED", degraded.errorReason());
  }

  @Test
  void gatesTaxAndComplianceSourcesByAuthoritiesAndAdminRole() {
    PluginRegistryPort registry = mock(PluginRegistryPort.class);
    InvoiceAnalyticsPort analyticsPort = mock(InvoiceAnalyticsPort.class);
    when(registry.isPluginActiveForTenant("tenant-1", "com.simplepoint.invoice")).thenReturn(true);
    when(analyticsPort.evaluateTaxSummary("tenant-1", "ALL"))
        .thenReturn(
            new InvoiceTaxAnalyticsView(
                "tenant-1",
                "ALL",
                3L,
                new BigDecimal("300.00"),
                new BigDecimal("280.00"),
                new BigDecimal("20.00"),
                new BigDecimal("20.00"),
                BigDecimal.ZERO,
                Map.of(),
                Map.of()));
    when(analyticsPort.evaluateComplianceMetrics("tenant-1", "ALL"))
        .thenReturn(
            new InvoiceComplianceAnalyticsView(
                "tenant-1", "ALL", 3L, 3L, BigDecimal.ONE, 0L, 0L, 0L, 1L, Map.of()));

    PluginAnalyticsSourceEvaluator evaluator =
        new PluginAnalyticsSourceEvaluator(registry, analyticsPort);

    WidgetSpec taxSpec =
        new WidgetSpec(
            "w-tax",
            "税额",
            WidgetKind.KPI,
            PluginAnalyticsSourceEvaluator.INVOICE_APP_ID,
            PluginAnalyticsSourceEvaluator.INVOICE_TAX_SUMMARY_SOURCE,
            Aggregation.SUM,
            "totalTaxAmount",
            null,
            List.of(),
            null,
            null,
            null,
            null,
            "元",
            Tone.PRIMARY,
            6,
            ChartType.NUMBER,
            null,
            null,
            null,
            null);
    final WidgetSpec complianceSpec =
        new WidgetSpec(
            "w-risk",
            "预警",
            WidgetKind.KPI,
            PluginAnalyticsSourceEvaluator.INVOICE_APP_ID,
            PluginAnalyticsSourceEvaluator.INVOICE_COMPLIANCE_SOURCE,
            Aggregation.COUNT,
            "openRiskAlerts",
            null,
            List.of(),
            null,
            null,
            null,
            null,
            "条",
            Tone.DANGER,
            6,
            ChartType.NUMBER,
            null,
            null,
            null,
            null);

    // No authorization context -> fail closed
    assertTrue(evaluator.listPluginTargets("tenant-1").isEmpty());
    WidgetResult noCtxTax = evaluator.evaluateWidget("tenant-1", taxSpec, DateRangePreset.ALL);
    assertFalse(noCtxTax.accessible());
    assertEquals("ACCESS_DENIED", noCtxTax.errorReason());

    // Ordinary member with no invoice grants -> denied on both
    setTenantMemberContext(Set.of("app.analytics.view"));
    assertTrue(evaluator.listPluginTargets("tenant-1").isEmpty());
    assertEquals(
        "ACCESS_DENIED",
        evaluator.evaluateWidget("tenant-1", taxSpec, DateRangePreset.ALL).errorReason());
    assertEquals(
        "ACCESS_DENIED",
        evaluator.evaluateWidget("tenant-1", complianceSpec, DateRangePreset.ALL).errorReason());
    verify(analyticsPort, never()).evaluateTaxSummary("tenant-1", "ALL");
    verify(analyticsPort, never()).evaluateComplianceMetrics("tenant-1", "ALL");

    // Pool viewer -> only tax_summary
    setTenantMemberContext(Set.of(PluginAnalyticsSourceEvaluator.INVOICE_POOL_VIEW_AUTHORITY));
    var poolOnlyTargets = evaluator.listPluginTargets("tenant-1");
    assertEquals(1, poolOnlyTargets.size());
    assertEquals(
        PluginAnalyticsSourceEvaluator.INVOICE_TAX_SUMMARY_SOURCE,
        poolOnlyTargets.getFirst().pageId());
    assertTrue(evaluator.evaluateWidget("tenant-1", taxSpec, DateRangePreset.ALL).accessible());
    assertEquals(
        "ACCESS_DENIED",
        evaluator.evaluateWidget("tenant-1", complianceSpec, DateRangePreset.ALL).errorReason());

    // Risks viewer -> only compliance_metrics
    setTenantMemberContext(Set.of(PluginAnalyticsSourceEvaluator.INVOICE_RISKS_VIEW_AUTHORITY));
    var risksOnlyTargets = evaluator.listPluginTargets("tenant-1");
    assertEquals(1, risksOnlyTargets.size());
    assertEquals(
        PluginAnalyticsSourceEvaluator.INVOICE_COMPLIANCE_SOURCE,
        risksOnlyTargets.getFirst().pageId());
    assertEquals(
        "ACCESS_DENIED",
        evaluator.evaluateWidget("tenant-1", taxSpec, DateRangePreset.ALL).errorReason());
    assertTrue(
        evaluator.evaluateWidget("tenant-1", complianceSpec, DateRangePreset.ALL).accessible());

    // Pool manager -> tax_summary without requiring separate view authority
    setTenantMemberContext(Set.of(PluginAnalyticsSourceEvaluator.INVOICE_POOL_MANAGE_AUTHORITY));
    var poolManagerTargets = evaluator.listPluginTargets("tenant-1");
    assertEquals(1, poolManagerTargets.size());
    assertEquals(
        PluginAnalyticsSourceEvaluator.INVOICE_TAX_SUMMARY_SOURCE,
        poolManagerTargets.getFirst().pageId());
    assertTrue(evaluator.evaluateWidget("tenant-1", taxSpec, DateRangePreset.ALL).accessible());
    assertEquals(
        "ACCESS_DENIED",
        evaluator.evaluateWidget("tenant-1", complianceSpec, DateRangePreset.ALL).errorReason());

    // Risks manager -> compliance_metrics without requiring separate view authority
    setTenantMemberContext(Set.of(PluginAnalyticsSourceEvaluator.INVOICE_RISKS_MANAGE_AUTHORITY));
    var risksManagerTargets = evaluator.listPluginTargets("tenant-1");
    assertEquals(1, risksManagerTargets.size());
    assertEquals(
        PluginAnalyticsSourceEvaluator.INVOICE_COMPLIANCE_SOURCE,
        risksManagerTargets.getFirst().pageId());
    assertEquals(
        "ACCESS_DENIED",
        evaluator.evaluateWidget("tenant-1", taxSpec, DateRangePreset.ALL).errorReason());
    assertTrue(
        evaluator.evaluateWidget("tenant-1", complianceSpec, DateRangePreset.ALL).accessible());

    // Invoice admin -> both tax_summary and compliance_metrics
    setTenantMemberContext(Set.of(PluginAnalyticsSourceEvaluator.INVOICE_ADMIN_AUTHORITY));
    assertEquals(2, evaluator.listPluginTargets("tenant-1").size());
    assertTrue(evaluator.evaluateWidget("tenant-1", taxSpec, DateRangePreset.ALL).accessible());
    assertTrue(
        evaluator.evaluateWidget("tenant-1", complianceSpec, DateRangePreset.ALL).accessible());

    // Tenant admin -> both
    setTenantAdminContext();
    assertEquals(2, evaluator.listPluginTargets("tenant-1").size());
  }

  @Test
  void resolvesPluginDisplayNameDynamicallyFromRegistry() {
    PluginRegistryPort registry = mock(PluginRegistryPort.class);
    when(registry.listTenantPlugins("tenant-1"))
        .thenReturn(
            List.of(
                new TenantPluginView(
                    "com.acme.crm",
                    PluginTier.REMOTE_SERVICE,
                    "Acme 客户关系",
                    null,
                    null,
                    null,
                    "Acme",
                    null,
                    "1.0.0",
                    "1.0.0",
                    PlatformPluginStatus.ENABLED,
                    TenantActivationStatus.ACTIVE,
                    false,
                    false,
                    null,
                    null,
                    null,
                    null,
                    null,
                    UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
                    false,
                    null,
                    List.of(),
                    null,
                    null,
                    null,
                    null)));

    PluginAnalyticsSourceEvaluator evaluator = new PluginAnalyticsSourceEvaluator(registry, null);
    assertEquals(
        "Acme 客户关系（插件数据源）",
        evaluator.resolvePluginDisplayName("tenant-1", "plugin:com.acme.crm"));
    assertEquals(
        "com.acme.erp（插件数据源）",
        evaluator.resolvePluginDisplayName("tenant-1", "plugin:com.acme.erp"));
    assertEquals(
        "发票管理（插件数据源）",
        evaluator.resolvePluginDisplayName("tenant-1", PluginAnalyticsSourceEvaluator.INVOICE_APP_ID));
  }
}
