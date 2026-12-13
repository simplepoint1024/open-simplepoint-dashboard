package org.simplepoint.plugin.app.form.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.Aggregation;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetKind;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetSpec;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordFilter;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordFilterOperator;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormChoiceOption;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceSnapshot;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;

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
                field("unitCost", "成本单价", FormFieldType.DECIMAL, List.of())),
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
    when(queries.page(eq(inventoryForm), any()))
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
    when(queries.page(eq(inventoryForm), any()))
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
