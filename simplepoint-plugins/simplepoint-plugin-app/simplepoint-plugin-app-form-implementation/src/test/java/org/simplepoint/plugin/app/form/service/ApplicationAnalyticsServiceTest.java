package org.simplepoint.plugin.app.form.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.ResourceDataScope;
import org.simplepoint.core.permission.PermissionPageDescriptor;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.Aggregation;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.ChartType;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DashboardDefinition;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DashboardStatus;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DateRangePreset;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.TimeGranularity;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.Tone;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetKind;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetSpec;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordFilter;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordFilterOperator;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageQuery;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormChoiceOption;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceSnapshot;
import org.simplepoint.plugin.app.form.entity.ApplicationAnalyticsDashboardEntity;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedTenantResourceCommand;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedTenantResourceView;
import org.simplepoint.plugin.rbac.tenant.api.service.ManagedTenantResourceService;
import org.simplepoint.security.entity.ResourceType;

class ApplicationAnalyticsServiceTest {
  private static final String TENANT = "tenant-1";
  private static final String APP_ID = "app-scm";
  private static final String PAGE_ID = "page-inv";
  private static final String MODEL_ID = "model-inv";

  private PublishedApplicationFormResolver resolver;
  private FormRecordQueries queries;
  private DnaInvocationContextFactory contexts;
  private ApplicationAnalyticsServiceImpl service;
  private PublishedApplicationForm inventoryForm;

  @BeforeEach
  void setUp() {
    resolver = mock(PublishedApplicationFormResolver.class);
    queries = mock(FormRecordQueries.class);
    contexts = mock(DnaInvocationContextFactory.class);
    service =
        new ApplicationAnalyticsServiceImpl(
            mock(EntityManager.class),
            mock(FormRequestContext.class),
            resolver,
            queries,
            contexts,
            new ObjectMapper(),
            Clock.fixed(Instant.parse("2026-12-13T12:00:00Z"), ZoneOffset.UTC));

    var doc =
        new ApplicationFormDocument(
            "1.0",
            List.of(
                field("skuCode", "物料编码", FormFieldType.STRING, List.of()),
                field("warehouseId", "仓库", FormFieldType.UUID, List.of()),
                field(
                    "stockStatus",
                    "库存状态",
                    FormFieldType.STRING,
                    List.of(
                        new FormChoiceOption("NORMAL", "正常"),
                        new FormChoiceOption("LOW", "低库存"),
                        new FormChoiceOption("OUT_OF_STOCK", "缺货"))),
                field("inventoryValue", "库存货值", FormFieldType.DECIMAL, List.of()),
                field("unitCost", "成本单价", FormFieldType.DECIMAL, List.of()),
                field("bizDate", "业务日期", FormFieldType.DATE, List.of())),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of());
    inventoryForm =
        new PublishedApplicationForm(
            TENANT,
            APP_ID,
            PAGE_ID,
            "库存台账",
            "form-inv",
            "库存台账",
            1,
            "app.page.inv",
            MODEL_ID,
            1,
            "chk-1",
            doc);
  }

  @Test
  void kpiSumAndBreakdownEvaluateAuthorizedRecordsWithLabels() {
    when(resolver.resolve(APP_ID, PAGE_ID)).thenReturn(inventoryForm);
    var ctx = contextWithFieldPolicy(Map.of());
    when(contexts.forForm(inventoryForm)).thenReturn(ctx);
    String wh1 = UUID.randomUUID().toString();
    String wh2 = UUID.randomUUID().toString();
    String rec1 = UUID.randomUUID().toString();
    String rec2 = UUID.randomUUID().toString();
    String rec3 = UUID.randomUUID().toString();
    var rows =
        List.of(
            record(
                rec1,
                Map.of("warehouseId", wh1, "stockStatus", "NORMAL", "inventoryValue", new BigDecimal("1000.00")),
                List.of(new FormReferenceSnapshot("rel-wh", null, rec1, "warehouseId", wh1, 1, "name", "上海总仓"))),
            record(
                rec2,
                Map.of("warehouseId", wh1, "stockStatus", "LOW", "inventoryValue", new BigDecimal("500.50")),
                List.of(new FormReferenceSnapshot("rel-wh", null, rec2, "warehouseId", wh1, 1, "name", "上海总仓"))),
            record(
                rec3,
                Map.of("warehouseId", wh2, "stockStatus", "LOW", "inventoryValue", new BigDecimal("250.00")),
                List.of(new FormReferenceSnapshot("rel-wh", null, rec3, "warehouseId", wh2, 1, "name", "华南分仓"))));
    when(queries.page(eq(inventoryForm), any(), isNull(), eq(false)))
        .thenReturn(new ApplicationFormRecordPageView(0, 500, 3L, rows));

    WidgetSpec kpiSpec =
        new WidgetSpec(
            "kpi_inv_val",
            "实时库存总货值",
            WidgetKind.KPI,
            APP_ID,
            PAGE_ID,
            Aggregation.SUM,
            "inventoryValue",
            null,
            List.of(),
            null,
            null,
            null,
            null,
            "元",
            null,
            6);
    WidgetResult kpi = service.evaluateWidget(kpiSpec, "供应链管理");
    assertTrue(kpi.accessible());
    assertEquals(0, new BigDecimal("1750.50").compareTo(kpi.value()));
    assertEquals(3L, kpi.recordCount());
    assertEquals("供应链管理", kpi.applicationName());

    WidgetSpec breakdownSpec =
        new WidgetSpec(
            "bd_wh",
            "各仓库货值分布",
            WidgetKind.BREAKDOWN,
            APP_ID,
            PAGE_ID,
            Aggregation.SUM,
            "inventoryValue",
            "warehouseId",
            List.of(),
            null,
            null,
            null,
            10,
            "元",
            null,
            12);
    WidgetResult bd = service.evaluateWidget(breakdownSpec, "供应链管理");
    assertTrue(bd.accessible());
    assertEquals(2, bd.buckets().size());
    assertEquals("上海总仓", bd.buckets().get(0).label());
    assertEquals(0, new BigDecimal("1500.50").compareTo(bd.buckets().get(0).value()));
    assertEquals(2L, bd.buckets().get(0).count());
    assertEquals("华南分仓", bd.buckets().get(1).label());
  }

  @Test
  void hiddenMetricOrFilterFieldFailsClosedWithoutQueryingDna() {
    when(resolver.resolve(APP_ID, PAGE_ID)).thenReturn(inventoryForm);
    var ctx =
        contextWithFieldPolicy(
            Map.of(
                org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel.key(MODEL_ID)
                    + "#"
                    + org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel.field(
                        "unitCost"),
                "HIDDEN"));
    when(contexts.forForm(inventoryForm)).thenReturn(ctx);

    WidgetSpec hiddenMetric =
        new WidgetSpec(
            "kpi_cost",
            "成本合计",
            WidgetKind.KPI,
            APP_ID,
            PAGE_ID,
            Aggregation.SUM,
            "unitCost",
            null,
            List.of(),
            null,
            null,
            null,
            null,
            "元",
            null,
            6);
    WidgetResult metricResult = service.evaluateWidget(hiddenMetric, "供应链管理");
    assertFalse(metricResult.accessible());
    assertEquals("FIELD_ACCESS_DENIED", metricResult.errorReason());
    assertNull(metricResult.value());

    WidgetSpec hiddenFilter =
        new WidgetSpec(
            "kpi_filter_probe",
            "高成本计数",
            WidgetKind.KPI,
            APP_ID,
            PAGE_ID,
            Aggregation.COUNT,
            null,
            null,
            List.of(),
            new ApplicationFormRecordFilter(
                ApplicationFormRecordFilterOperator.GREATER_THAN,
                "unitCost",
                List.of(100),
                List.of()),
            null,
            null,
            null,
            null,
            null,
            6);
    WidgetResult filterResult = service.evaluateWidget(hiddenFilter, "供应链管理");
    assertFalse(filterResult.accessible());
    assertEquals("FIELD_ACCESS_DENIED", filterResult.errorReason());
    verifyNoInteractions(queries);
  }

  @Test
  void unauthorizedPageReturnsInaccessibleWidgetResultWithoutThrowing() {
    when(resolver.resolve(APP_ID, PAGE_ID))
        .thenThrow(
            new ApplicationFormException(
                ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED, "Denied"));
    WidgetSpec spec =
        new WidgetSpec(
            "kpi_count",
            "记录数",
            WidgetKind.KPI,
            APP_ID,
            PAGE_ID,
            Aggregation.COUNT,
            null,
            null,
            List.of(),
            null,
            null,
            null,
            null,
            null,
            null,
            6);
    WidgetResult result = service.evaluateWidget(spec, "供应链管理");
    assertFalse(result.accessible());
    assertEquals("RESOURCE_ACCESS_DENIED", result.errorReason());
  }

  @Test
  void alertListResolvesChoiceAndReferenceLabelsAndSkipsHiddenColumns() {
    when(resolver.resolve(APP_ID, PAGE_ID)).thenReturn(inventoryForm);
    var ctx =
        contextWithFieldPolicy(
            Map.of(
                org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel.key(MODEL_ID)
                    + "#"
                    + org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel.field(
                        "unitCost"),
                "MASKED"));
    when(contexts.forForm(inventoryForm)).thenReturn(ctx);
    String rec1 = UUID.randomUUID().toString();
    String wh1 = UUID.randomUUID().toString();
    when(queries.page(eq(inventoryForm), any(), isNull(), eq(false)))
        .thenReturn(
            new ApplicationFormRecordPageView(
                0,
                10,
                1L,
                List.of(
                    record(
                        rec1,
                        Map.of(
                            "skuCode", "SKU-001",
                            "warehouseId", wh1,
                            "stockStatus", "LOW",
                            "inventoryValue", new BigDecimal("300.00")),
                        List.of(
                            new FormReferenceSnapshot(
                                "rel-wh", null, rec1, "warehouseId", wh1, 1, "name", "上海总仓"))))));

    WidgetSpec spec =
        new WidgetSpec(
            "alert_low_stock",
            "低库存预警",
            WidgetKind.ALERT_LIST,
            APP_ID,
            PAGE_ID,
            Aggregation.COUNT,
            null,
            null,
            List.of("skuCode", "warehouseId", "stockStatus", "unitCost"),
            null,
            "inventoryValue",
            null,
            10,
            null,
            null,
            24);
    WidgetResult result = service.evaluateWidget(spec, "供应链管理");
    assertTrue(result.accessible());
    assertEquals(3, result.columns().size());
    assertEquals("上海总仓", result.rows().get(0).get("warehouseId"));
    assertEquals("低库存", result.rows().get(0).get("stockStatus"));
    assertFalse(result.rows().get(0).containsKey("unitCost"));
  }

  @Test
  void trendGaugeSparklineSectionAndDateRangeEvaluateAccurately() {
    when(resolver.resolve(APP_ID, PAGE_ID)).thenReturn(inventoryForm);
    var ctx = contextWithFieldPolicy(Map.of());
    when(contexts.forForm(inventoryForm)).thenReturn(ctx);
    var rows =
        List.of(
            record(
                UUID.randomUUID().toString(),
                Map.of("bizDate", "2026-10-05", "inventoryValue", new BigDecimal("100")),
                List.of()),
            record(
                UUID.randomUUID().toString(),
                Map.of("bizDate", "2026-10-18", "inventoryValue", new BigDecimal("150")),
                List.of()),
            record(
                UUID.randomUUID().toString(),
                Map.of("bizDate", "2026-11-02", "inventoryValue", new BigDecimal("400")),
                List.of()),
            record(
                UUID.randomUUID().toString(),
                Map.of("bizDate", "2026-12-09", "inventoryValue", new BigDecimal("350")),
                List.of()));
    when(queries.page(eq(inventoryForm), any(), isNull(), eq(false)))
        .thenReturn(new ApplicationFormRecordPageView(0, 500, 4L, rows));

    WidgetSpec trendSpec =
        new WidgetSpec(
            "trend_val",
            "月度货值趋势",
            WidgetKind.TREND,
            APP_ID,
            PAGE_ID,
            Aggregation.SUM,
            "inventoryValue",
            null,
            List.of(),
            null,
            null,
            null,
            12,
            "元",
            Tone.PRIMARY,
            12,
            ChartType.AREA,
            "bizDate",
            TimeGranularity.MONTH,
            new BigDecimal("500"),
            "按月统计");
    WidgetResult trend = service.evaluateWidget(trendSpec, "供应链管理", DateRangePreset.THIS_QUARTER);
    assertTrue(trend.accessible());
    assertEquals(ChartType.AREA, trend.chartType());
    assertEquals(3, trend.buckets().size());
    assertEquals("2026-10", trend.buckets().get(0).key());
    assertEquals(0, new BigDecimal("250").compareTo(trend.buckets().get(0).value()));
    assertEquals("2026-11", trend.buckets().get(1).key());
    assertEquals("2026-12", trend.buckets().get(2).key());
    assertEquals(0, new BigDecimal("1000").compareTo(trend.value()));

    ArgumentCaptor<ApplicationFormRecordPageQuery> captor =
        ArgumentCaptor.forClass(ApplicationFormRecordPageQuery.class);
    verify(queries).page(eq(inventoryForm), captor.capture(), isNull(), eq(false));
    assertEquals(
        ApplicationFormRecordFilterOperator.GREATER_THAN_OR_EQUAL,
        captor.getValue().filter().operator());
    assertEquals("bizDate", captor.getValue().filter().fieldId());
    assertEquals(List.of("2026-10-01"), captor.getValue().filter().values());

    WidgetSpec gaugeSpec =
        new WidgetSpec(
            "gauge_val",
            "货值目标达成",
            WidgetKind.GAUGE,
            APP_ID,
            PAGE_ID,
            Aggregation.SUM,
            "inventoryValue",
            null,
            List.of(),
            null,
            null,
            null,
            12,
            "元",
            Tone.SUCCESS,
            6,
            ChartType.RING,
            null,
            null,
            new BigDecimal("2000"),
            null);
    WidgetResult gauge = service.evaluateWidget(gaugeSpec, "供应链管理");
    assertTrue(gauge.accessible());
    assertEquals(ChartType.RING, gauge.chartType());
    assertEquals(0, new BigDecimal("1000").compareTo(gauge.value()));
    assertEquals(0, new BigDecimal("2000").compareTo(gauge.targetValue()));

    WidgetSpec sparklineSpec =
        new WidgetSpec(
            "kpi_spark",
            "近期货值",
            WidgetKind.KPI,
            APP_ID,
            PAGE_ID,
            Aggregation.SUM,
            "inventoryValue",
            null,
            List.of(),
            null,
            null,
            null,
            12,
            "元",
            Tone.PRIMARY,
            6,
            ChartType.SPARKLINE,
            "bizDate",
            TimeGranularity.MONTH,
            null,
            null);
    WidgetResult sparkline = service.evaluateWidget(sparklineSpec, "供应链管理");
    assertTrue(sparkline.accessible());
    assertEquals(ChartType.SPARKLINE, sparkline.chartType());
    assertEquals(3, sparkline.buckets().size());
    assertEquals(0, new BigDecimal("1000").compareTo(sparkline.value()));

    WidgetSpec sectionSpec =
        new WidgetSpec(
            "sec_supply",
            "供应链核心监控",
            WidgetKind.SECTION,
            null,
            null,
            null,
            null,
            null,
            List.of(),
            null,
            null,
            null,
            null,
            null,
            Tone.PRIMARY,
            24,
            null,
            null,
            null,
            null,
            "库存、采购与出库实时联动");
    WidgetResult section = service.evaluateWidget(sectionSpec, null);
    assertTrue(section.accessible());
    assertEquals("供应链核心监控", section.title());
    assertEquals("库存、采购与出库实时联动", section.subtitle());
  }

  @Test
  void legacyJsonDeserializesWithDefaultChartTypesAndInvalidChartTypesFail() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    String legacyJson =
        """
        {
          "widgets": [
            {
              "widgetId": "legacy_bd",
              "title": "旧版分布图",
              "kind": "BREAKDOWN",
              "applicationId": "app-scm",
              "pageId": "page-inv",
              "aggregation": "COUNT",
              "groupByFieldId": "stockStatus",
              "span": 12
            }
          ]
        }
        """;
    DashboardDefinition parsed = mapper.readValue(legacyJson, DashboardDefinition.class);
    assertEquals(1, parsed.widgets().size());
    assertEquals(ChartType.PROGRESS, parsed.widgets().get(0).chartType());

    assertThrows(
        IllegalArgumentException.class,
        () ->
            new WidgetSpec(
                "bad_chart",
                "无效图表",
                WidgetKind.TREND,
                APP_ID,
                PAGE_ID,
                Aggregation.COUNT,
                null,
                null,
                List.of(),
                null,
                null,
                null,
                12,
                null,
                Tone.PRIMARY,
                12,
                ChartType.PIE,
                "bizDate",
                TimeGranularity.MONTH,
                null,
                null));
  }

  @AfterEach
  void clearContext() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  @SuppressWarnings("unchecked")
  void publishRegistersManagedResourceWithDataScopeDescriptorAndArchiveOfflinesGeneration() {
    final EntityManager mockEm = mock(EntityManager.class);
    FormRequestContext mockReqCtx = mock(FormRequestContext.class);
    final ManagedTenantResourceService mockManaged = mock(ManagedTenantResourceService.class);
    when(mockReqCtx.requireActor())
        .thenReturn(new FormRequestContext.FormActor(TENANT, "admin-1"));

    var entity = new ApplicationAnalyticsDashboardEntity();
    entity.setId("dash-001");
    entity.setTenantId(TENANT);
    entity.setCode("exec_kpi");
    entity.setName("经营总览驾驶舱");
    entity.setStatus(DashboardStatus.DRAFT.name());
    entity.setSortOrder(10);
    entity.setDefinitionJson(
        "{\"widgets\":[{\"widgetId\":\"w1\",\"title\":\"总单数\",\"kind\":\"KPI\","
            + "\"applicationId\":\"app-scm\",\"pageId\":\"page-inv\",\"aggregation\":\"COUNT\"}]}");
    entity.setCreatedAt(Instant.parse("2026-12-13T12:00:00Z"));
    entity.setUpdatedAt(Instant.parse("2026-12-13T12:00:00Z"));

    TypedQuery<ApplicationAnalyticsDashboardEntity> query = mock(TypedQuery.class);
    when(mockEm.createQuery(
            eq(
                "from ApplicationAnalyticsDashboardEntity d "
                    + "where d.tenantId = :tenant and d.id = :id"),
            eq(ApplicationAnalyticsDashboardEntity.class)))
        .thenReturn(query);
    when(query.setParameter(any(String.class), any())).thenReturn(query);
    when(query.getResultStream()).thenAnswer(inv -> java.util.stream.Stream.of(entity));

    when(mockManaged.prepare(any(ManagedTenantResourceCommand.class)))
        .thenAnswer(
            inv -> {
              ManagedTenantResourceCommand cmd = inv.getArgument(0);
              return new ManagedTenantResourceView(
                  "res-" + cmd.managedKey(),
                  cmd.tenantId(),
                  "app",
                  cmd.managedKey(),
                  cmd.resourceCode(),
                  cmd.name(),
                  cmd.type(),
                  null,
                  cmd.path(),
                  "app/AnalyticsView",
                  "item",
                  false,
                  true,
                  Instant.now());
            });
    when(mockManaged.activateWithPermissions(
            eq(TENANT),
            eq("analytics:dashboard:dash-001"),
            eq(1L),
            any(PermissionPageDescriptor.class)))
        .thenAnswer(
            inv -> {
              PermissionPageDescriptor desc = inv.getArgument(3);
              assertEquals(1, desc.models().size());
              assertTrue(desc.models().getFirst().data());
              assertFalse(desc.models().getFirst().fields());
              assertEquals("analytics.dashboard", desc.models().getFirst().model());
              return new ManagedTenantResourceView(
                  "res-dash-001",
                  TENANT,
                  "app",
                  "analytics:dashboard:dash-001",
                  "app.analytics.dashboard.abc",
                  "经营总览驾驶舱",
                  ResourceType.PAGE,
                  "res-analytics:root",
                  "/app/analytics/view/dash-001",
                  "app/AnalyticsView",
                  "item",
                  true,
                  true,
                  Instant.now());
            });

    final var svc =
        new ApplicationAnalyticsServiceImpl(
            mockEm,
            mockReqCtx,
            resolver,
            queries,
            contexts,
            new ObjectMapper(),
            Clock.fixed(Instant.parse("2026-12-13T12:00:00Z"), ZoneOffset.UTC),
            null,
            null,
            mockManaged);

    var published = svc.publishDashboard("dash-001");
    assertEquals(DashboardStatus.PUBLISHED, published.status());
    assertEquals("app.analytics.dashboard.abc", published.resourceCode());
    assertEquals("analytics:dashboard:dash-001", published.managedKey());
    assertEquals(1L, published.lifecycleGeneration());
    verify(mockManaged).activate(TENANT, "analytics:root");

    // Re-publishing after custom navigation (navigationRevision > 0) must NOT re-prepare analytics:root
    var navState = new org.simplepoint.plugin.app.form.entity.ApplicationAnalyticsNavStateEntity();
    navState.setTenantId(TENANT);
    navState.setRootName("经营分析驾驶舱");
    navState.setNavigationRevision(2L);
    when(mockEm.find(
            org.simplepoint.plugin.app.form.entity.ApplicationAnalyticsNavStateEntity.class, TENANT))
        .thenReturn(navState);
    when(mockManaged.activateWithPermissions(
            eq(TENANT),
            eq("analytics:dashboard:dash-001"),
            eq(2L),
            any(PermissionPageDescriptor.class)))
        .thenReturn(
            new ManagedTenantResourceView(
                "res-dash-001",
                TENANT,
                "app",
                "analytics:dashboard:dash-001",
                "app.analytics.dashboard.abc",
                "经营总览驾驶舱",
                ResourceType.PAGE,
                "res-analytics:root",
                "/app/analytics/view/dash-001",
                "app/AnalyticsView",
                "item",
                true,
                true,
                Instant.now()));
    var republished = svc.publishDashboard("dash-001");
    assertEquals(2L, republished.lifecycleGeneration());
    verify(mockManaged, org.mockito.Mockito.times(1))
        .prepare(
            org.mockito.ArgumentMatchers.argThat(
                cmd -> cmd != null && "analytics:root".equals(cmd.managedKey())));

    var archived = svc.archiveDashboard("dash-001");
    assertEquals(DashboardStatus.ARCHIVED, archived.status());
    verify(mockManaged).offlineGeneration(TENANT, "analytics:dashboard:dash-001", 2L);
  }

  @Test
  @SuppressWarnings("unchecked")
  void evaluateDashboardEnforcesResourceGrantAndPassesDashboardDataScopeToQueries() {
    final EntityManager mockEm = mock(EntityManager.class);
    FormRequestContext mockReqCtx = mock(FormRequestContext.class);
    when(mockReqCtx.requireActor())
        .thenReturn(new FormRequestContext.FormActor(TENANT, "user-1"));

    var entity = new ApplicationAnalyticsDashboardEntity();
    entity.setId("dash-002");
    entity.setTenantId(TENANT);
    entity.setCode("dept_kpi");
    entity.setName("部门指标驾驶舱");
    entity.setStatus(DashboardStatus.PUBLISHED.name());
    entity.setResourceCode("app.analytics.dashboard.dept01");
    entity.setDefinitionJson(
        "{\"widgets\":[{\"widgetId\":\"w1\",\"title\":\"总单数\",\"kind\":\"KPI\","
            + "\"applicationId\":\"app-scm\",\"pageId\":\"page-inv\",\"aggregation\":\"COUNT\"}]}");

    TypedQuery<ApplicationAnalyticsDashboardEntity> dashQuery = mock(TypedQuery.class);
    when(mockEm.createQuery(
            eq(
                "from ApplicationAnalyticsDashboardEntity d "
                    + "where d.tenantId = :tenant and d.id = :id"),
            eq(ApplicationAnalyticsDashboardEntity.class)))
        .thenReturn(dashQuery);
    when(dashQuery.setParameter(any(String.class), any())).thenReturn(dashQuery);
    when(dashQuery.getResultStream()).thenAnswer(inv -> java.util.stream.Stream.of(entity));

    TypedQuery<Object[]> appNameQuery = mock(TypedQuery.class);
    when(mockEm.createQuery(
            eq(
                "select a.id, a.name from WorkspaceApplication a "
                    + "where a.tenantId = :tenant and a.id in :ids"),
            eq(Object[].class)))
        .thenReturn(appNameQuery);
    when(appNameQuery.setParameter(any(String.class), any())).thenReturn(appNameQuery);
    when(appNameQuery.getResultList()).thenReturn(List.<Object[]>of(new Object[] {APP_ID, "供应链"}));

    final var svc =
        new ApplicationAnalyticsServiceImpl(
            mockEm,
            mockReqCtx,
            resolver,
            queries,
            contexts,
            new ObjectMapper(),
            Clock.fixed(Instant.parse("2026-12-13T12:00:00Z"), ZoneOffset.UTC));

    // User without the dashboard's managed resource grant is denied!
    var unauthorized = new AuthorizationContext();
    unauthorized.setUserId("user-1");
    unauthorized.setResources(Set.of(ApplicationWorkbenchResources.ANALYTICS_VIEW));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, unauthorized);
    var denied = assertThrows(ApplicationFormException.class, () -> svc.evaluateDashboard("dash-002"));
    assertEquals(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED, denied.errorCode());

    // User granted dashboard resource WITH an independent SELF DataScope gets strictly scoped query!
    var selfScope = new ResourceDataScope("SELF", Set.of(), false);
    var authorized = new AuthorizationContext();
    authorized.setUserId("user-1");
    authorized.setResources(Set.of("app.analytics.dashboard.dept01"));
    authorized.setResourceDataScopes(Map.of("app.analytics.dashboard.dept01", selfScope));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, authorized);

    var fieldCtx = contextWithFieldPolicy(Map.of());
    when(resolver.resolve(APP_ID, PAGE_ID)).thenReturn(inventoryForm);
    when(contexts.forForm(inventoryForm)).thenReturn(fieldCtx);
    when(queries.page(
            eq(inventoryForm), any(ApplicationFormRecordPageQuery.class), eq(selfScope), eq(false)))
        .thenReturn(new ApplicationFormRecordPageView(0, 1, 3L, List.of()));

    var eval = svc.evaluateDashboard("dash-002");
    assertEquals(1, eval.widgets().size());
    assertTrue(eval.widgets().getFirst().accessible());
    assertEquals(3L, eval.widgets().getFirst().recordCount());
    verify(queries)
        .page(
            eq(inventoryForm), any(ApplicationFormRecordPageQuery.class), eq(selfScope), eq(false));
  }

  @Test
  void previewDashboardCoalescesMultipleWidgetsOnSameFormIntoSingleScan() {
    FormRequestContext mockReqCtx = mock(FormRequestContext.class);
    when(mockReqCtx.requireActor()).thenReturn(new FormRequestContext.FormActor(TENANT, "user-1"));
    EntityManager mockEm = mock(EntityManager.class);
    @SuppressWarnings("unchecked")
    TypedQuery<Object[]> appQuery = mock(TypedQuery.class);
    when(mockEm.createQuery(any(String.class), eq(Object[].class))).thenReturn(appQuery);
    when(appQuery.setParameter(any(String.class), any())).thenReturn(appQuery);
    when(appQuery.getResultList()).thenReturn(List.<Object[]>of(new Object[] {APP_ID, "供应链"}));

    var svc =
        new ApplicationAnalyticsServiceImpl(
            mockEm,
            mockReqCtx,
            resolver,
            queries,
            contexts,
            new ObjectMapper(),
            Clock.fixed(Instant.parse("2026-12-13T12:00:00Z"), ZoneOffset.UTC));
    var ctx = contextWithFieldPolicy(Map.of());
    when(resolver.resolve(APP_ID, PAGE_ID)).thenReturn(inventoryForm);
    when(contexts.forForm(inventoryForm)).thenReturn(ctx);
    var rows =
        List.of(
            record(
                "r1",
                Map.of(
                    "stockStatus",
                    "NORMAL",
                    "inventoryValue",
                    new BigDecimal("100.00"),
                    "bizDate",
                    "2026-11-10"),
                List.of()),
            record(
                "r2",
                Map.of(
                    "stockStatus",
                    "LOW",
                    "inventoryValue",
                    new BigDecimal("200.00"),
                    "bizDate",
                    "2026-12-01"),
                List.of()));
    when(queries.page(eq(inventoryForm), any(), isNull(), eq(false)))
        .thenReturn(new ApplicationFormRecordPageView(0, 500, 2L, rows));

    var def =
        new DashboardDefinition(
            List.of(
                new WidgetSpec(
                    "w_count",
                    "总单数",
                    WidgetKind.KPI,
                    APP_ID,
                    PAGE_ID,
                    Aggregation.COUNT,
                    null,
                    null,
                    List.of(),
                    null,
                    null,
                    null,
                    10,
                    "笔",
                    Tone.PRIMARY,
                    6),
                new WidgetSpec(
                    "w_sum",
                    "总货值",
                    WidgetKind.KPI,
                    APP_ID,
                    PAGE_ID,
                    Aggregation.SUM,
                    "inventoryValue",
                    null,
                    List.of(),
                    null,
                    null,
                    null,
                    10,
                    "元",
                    Tone.SUCCESS,
                    6),
                new WidgetSpec(
                    "w_avg",
                    "平均货值",
                    WidgetKind.KPI,
                    APP_ID,
                    PAGE_ID,
                    Aggregation.AVG,
                    "inventoryValue",
                    null,
                    List.of(),
                    null,
                    null,
                    null,
                    10,
                    "元",
                    Tone.PRIMARY,
                    6),
                new WidgetSpec(
                    "w_bd",
                    "状态分布",
                    WidgetKind.BREAKDOWN,
                    APP_ID,
                    PAGE_ID,
                    Aggregation.SUM,
                    "inventoryValue",
                    "stockStatus",
                    List.of(),
                    null,
                    null,
                    null,
                    10,
                    "元",
                    Tone.PRIMARY,
                    12),
                new WidgetSpec(
                    "w_trend",
                    "月度趋势",
                    WidgetKind.TREND,
                    APP_ID,
                    PAGE_ID,
                    Aggregation.SUM,
                    "inventoryValue",
                    null,
                    List.of(),
                    null,
                    null,
                    null,
                    12,
                    "元",
                    Tone.PRIMARY,
                    12,
                    ChartType.LINE,
                    "bizDate",
                    TimeGranularity.MONTH,
                    null,
                    null)));

    var eval = svc.previewDashboard(def, DateRangePreset.ALL);
    assertEquals(5, eval.widgets().size());
    assertEquals(0, new BigDecimal("2").compareTo(eval.widgets().get(0).value()));
    assertEquals(0, new BigDecimal("300.00").compareTo(eval.widgets().get(1).value()));
    assertEquals(0, new BigDecimal("150.00").compareTo(eval.widgets().get(2).value()));
    assertEquals(2, eval.widgets().get(3).buckets().size());
    assertEquals(2, eval.widgets().get(4).buckets().size());

    // All 5 widgets must coalesce into exactly 1 form resolution, 1 context lookup, and 1 scan.
    verify(resolver, times(1)).resolve(APP_ID, PAGE_ID);
    verify(contexts, times(1)).forForm(inventoryForm);
    ArgumentCaptor<ApplicationFormRecordPageQuery> captor =
        ArgumentCaptor.forClass(ApplicationFormRecordPageQuery.class);
    verify(queries, times(1)).page(eq(inventoryForm), captor.capture(), isNull(), eq(false));
    assertTrue(
        captor.getValue().fieldIds().containsAll(List.of("inventoryValue", "stockStatus", "bizDate")));
  }

  @Test
  void previewDashboardExecutesIndependentScansInParallelAndPropagatesContext() {
    var auth = new AuthorizationContext();
    auth.setUserId("user-parallel");
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, auth);
    org.simplepoint.core.ResourcePolicyContext.set("app.analytics.dashboard.parallel");
    try {
      FormRequestContext mockReqCtx = mock(FormRequestContext.class);
      when(mockReqCtx.requireActor())
          .thenReturn(new FormRequestContext.FormActor(TENANT, "user-parallel"));
      EntityManager mockEm = mock(EntityManager.class);
      @SuppressWarnings("unchecked")
      TypedQuery<Object[]> appQuery = mock(TypedQuery.class);
      when(mockEm.createQuery(any(String.class), eq(Object[].class))).thenReturn(appQuery);
      when(appQuery.setParameter(any(String.class), any())).thenReturn(appQuery);
      when(appQuery.getResultList()).thenReturn(List.<Object[]>of(new Object[] {APP_ID, "供应链"}));

      var secondForm =
          new PublishedApplicationForm(
              TENANT,
              APP_ID,
              "page-second",
              "采购台账",
              "form-second",
              "采购台账",
              1,
              "app.page.second",
              "model-second",
              1,
              "chk-2",
              inventoryForm.document());
      var ctx1 = contextWithFieldPolicy(Map.of());
      var ctx2 = contextWithFieldPolicy(Map.of());
      when(resolver.resolve(APP_ID, PAGE_ID)).thenReturn(inventoryForm);
      when(resolver.resolve(APP_ID, "page-second")).thenReturn(secondForm);
      when(contexts.forForm(inventoryForm)).thenReturn(ctx1);
      when(contexts.forForm(secondForm)).thenReturn(ctx2);

      var bothRunning = new java.util.concurrent.CountDownLatch(2);
      var sawParallel = new java.util.concurrent.atomic.AtomicBoolean(false);
      var sawAuth = new java.util.concurrent.atomic.AtomicInteger(0);
      when(queries.page(any(), any(), isNull(), anyBoolean()))
          .thenAnswer(
              invocation -> {
                if (AuthorizationContextHolder.getContext() != null
                    && "user-parallel".equals(AuthorizationContextHolder.getContext().getUserId())
                    && "app.analytics.dashboard.parallel"
                        .equals(org.simplepoint.core.ResourcePolicyContext.get())) {
                  sawAuth.incrementAndGet();
                }
                bothRunning.countDown();
                if (bothRunning.await(3, java.util.concurrent.TimeUnit.SECONDS)) {
                  sawParallel.set(true);
                }
                return new ApplicationFormRecordPageView(
                    0,
                    500,
                    1L,
                    List.of(record("r1", Map.of("inventoryValue", BigDecimal.TEN), List.of())));
              });

      var svc =
          new ApplicationAnalyticsServiceImpl(
              mockEm,
              mockReqCtx,
              resolver,
              queries,
              contexts,
              new ObjectMapper(),
              Clock.fixed(Instant.parse("2026-12-13T12:00:00Z"), ZoneOffset.UTC));
      var def =
          new DashboardDefinition(
              List.of(
                  new WidgetSpec(
                      "w1",
                      "库存",
                      WidgetKind.KPI,
                      APP_ID,
                      PAGE_ID,
                      Aggregation.SUM,
                      "inventoryValue",
                      null,
                      List.of(),
                      null,
                      null,
                      null,
                      10,
                      "元",
                      Tone.PRIMARY,
                      12),
                  new WidgetSpec(
                      "w2",
                      "采购",
                      WidgetKind.KPI,
                      APP_ID,
                      "page-second",
                      Aggregation.SUM,
                      "inventoryValue",
                      null,
                      List.of(),
                      null,
                      null,
                      null,
                      10,
                      "元",
                      Tone.SUCCESS,
                      12)));

      var eval = svc.previewDashboard(def, DateRangePreset.ALL);
      assertEquals(2, eval.widgets().size());
      assertTrue(sawParallel.get(), "Independent dataset scans should execute concurrently");
      assertEquals(2, sawAuth.get(), "Worker threads must receive AuthorizationContext and ResourcePolicyContext");
      assertEquals(
          "app.analytics.dashboard.parallel",
          org.simplepoint.core.ResourcePolicyContext.get(),
          "Caller thread context must remain intact");
    } finally {
      org.simplepoint.core.ResourcePolicyContext.clear();
      RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    }
  }

  @Test
  void evaluateWidgetOnlyRequestsIdentityLabelsWhenIdentityFieldIsProjected() {
    var ownerComponent =
        new org.simplepoint.plugin.app.form.api.model.FormComponentDefinition(
            "c-owner",
            "field.user",
            "1",
            "ownerId",
            12,
            "负责人",
            null,
            null,
            null,
            false,
            Map.of(),
            List.of());
    var scene =
        new org.simplepoint.plugin.app.form.api.model.FormSceneDefinition(
            "scene-main",
            "main",
            "主表单",
            org.simplepoint.plugin.app.form.api.model.FormSceneType.MAIN,
            null,
            new org.simplepoint.plugin.app.form.api.model.FormComponentDefinition(
                "root",
                "layout.page",
                "1",
                null,
                24,
                "Root",
                null,
                null,
                null,
                false,
                Map.of(),
                List.of(ownerComponent)));
    var docWithUser =
        new ApplicationFormDocument(
            "1.0",
            List.of(
                field("ownerId", "负责人", FormFieldType.STRING, List.of()),
                field("inventoryValue", "货值", FormFieldType.DECIMAL, List.of())),
            List.of(),
            List.of(scene),
            List.of(),
            List.of(),
            List.of());
    var userForm =
        new PublishedApplicationForm(
            TENANT,
            APP_ID,
            "page-user",
            "责任台账",
            "form-user",
            "责任台账",
            1,
            "app.page.user",
            "model-user",
            1,
            "chk-u",
            docWithUser);
    var userCtx = contextWithFieldPolicy(Map.of());
    when(resolver.resolve(APP_ID, "page-user")).thenReturn(userForm);
    when(contexts.forForm(userForm)).thenReturn(userCtx);
    when(queries.page(eq(userForm), any(), isNull(), anyBoolean()))
        .thenReturn(
            new ApplicationFormRecordPageView(
                0,
                500,
                1L,
                List.of(
                    record(
                        "r1",
                        Map.of("ownerId", "u-1", "inventoryValue", new BigDecimal("50")),
                        List.of()))));

    WidgetSpec numericKpi =
        new WidgetSpec(
            "w_num",
            "货值汇总",
            WidgetKind.KPI,
            APP_ID,
            "page-user",
            Aggregation.SUM,
            "inventoryValue",
            null,
            List.of(),
            null,
            null,
            null,
            10,
            "元",
            Tone.PRIMARY,
            6);
    service.evaluateWidget(numericKpi, "应用");
    verify(queries).page(eq(userForm), any(), isNull(), eq(false));

    WidgetSpec ownerBreakdown =
        new WidgetSpec(
            "w_owner",
            "按负责人分布",
            WidgetKind.BREAKDOWN,
            APP_ID,
            "page-user",
            Aggregation.SUM,
            "inventoryValue",
            "ownerId",
            List.of(),
            null,
            null,
            null,
            10,
            "元",
            Tone.PRIMARY,
            12);
    service.evaluateWidget(ownerBreakdown, "应用");
    verify(queries).page(eq(userForm), any(), isNull(), eq(true));
  }

  private static FormFieldDefinition field(
      String fieldId, String label, FormFieldType type, List<FormChoiceOption> choices) {
    return new FormFieldDefinition(
        fieldId,
        fieldId,
        label,
        label,
        type,
        FormStorageMode.STORED,
        false,
        false,
        120,
        18,
        2,
        null,
        choices,
        null,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  private static ApplicationFormRecordView record(
      String id, Map<String, Object> values, List<FormReferenceSnapshot> snapshots) {
    return new ApplicationFormRecordView(
        id, 1L, FormRecordState.SUBMITTED, values, Map.of(), Map.of(), snapshots, Map.of());
  }

  private static DnaInvocationContext contextWithFieldPolicy(Map<String, String> fieldPolicy) {
    DnaInvocationContext ctx = mock(DnaInvocationContext.class);
    when(ctx.fieldPermissions()).thenReturn(fieldPolicy);
    return ctx;
  }
}
