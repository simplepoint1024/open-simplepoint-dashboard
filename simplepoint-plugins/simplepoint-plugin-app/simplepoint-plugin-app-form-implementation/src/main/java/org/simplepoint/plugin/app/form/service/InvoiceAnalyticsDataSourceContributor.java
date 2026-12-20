package org.simplepoint.plugin.app.form.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsFieldOption;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsTargetPage;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.BreakdownBucket;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.ColumnMeta;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DateRangePreset;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetKind;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetSpec;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.spi.AnalyticsDataSourceContributor;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceTaxAnalyticsView;
import org.simplepoint.plugin.invoice.api.service.InvoiceAnalyticsPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * First-party {@link AnalyticsDataSourceContributor} exposing invoice tax summary and compliance
 * risk analytics for tenants with the Invoice Management plugin enabled.
 */
@Component
public class InvoiceAnalyticsDataSourceContributor implements AnalyticsDataSourceContributor {

  private static final BigDecimal HUNDRED = new BigDecimal("100");

  private static final Set<String> TAX_SUMMARY_AUTHORITIES =
      Set.of(
          PluginAnalyticsSourceEvaluator.INVOICE_POOL_VIEW_AUTHORITY,
          PluginAnalyticsSourceEvaluator.INVOICE_POOL_MANAGE_AUTHORITY,
          PluginAnalyticsSourceEvaluator.INVOICE_ADMIN_AUTHORITY);

  private static final Set<String> COMPLIANCE_AUTHORITIES =
      Set.of(
          PluginAnalyticsSourceEvaluator.INVOICE_RISKS_VIEW_AUTHORITY,
          PluginAnalyticsSourceEvaluator.INVOICE_RISKS_MANAGE_AUTHORITY,
          PluginAnalyticsSourceEvaluator.INVOICE_ADMIN_AUTHORITY);

  private static final Map<String, String> CATEGORY_LABELS =
      Map.of(
          "DIGITAL_VAT_SPECIAL", "数电专票",
          "DIGITAL_VAT_NORMAL", "数电普票",
          "TRAD_VAT_SPECIAL", "传统专票",
          "TRAD_VAT_NORMAL", "传统普票",
          "RAIL", "铁路电子客票",
          "AIR", "航空运输电子客票行程单",
          "TOLL", "通行费电子发票",
          "QUOTA", "定额发票",
          "FISCAL", "财政票据",
          "OTHER", "其他票据");

  private static final Map<String, String> ALERT_TYPE_LABELS =
      Map.of(
          "RED_FLUSHED", "发票红冲",
          "VOIDED", "发票作废",
          "PARTIAL_RED_FLUSHED", "部分红冲",
          "SUSPECTED_DUPLICATE", "疑似重复报销",
          "BUYER_MISMATCH", "抬头/税号不符",
          "SENSITIVE_GOODS", "敏感商品明细",
          "VERIFY_FAILED", "验真失败");

  private final @Nullable InvoiceAnalyticsPort invoiceAnalyticsPort;

  /** Creates the invoice analytics contributor with an optional remote/local invoice port. */
  @Autowired
  public InvoiceAnalyticsDataSourceContributor(
      @Autowired(required = false) @Nullable final InvoiceAnalyticsPort invoiceAnalyticsPort) {
    this.invoiceAnalyticsPort = invoiceAnalyticsPort;
  }

  @Override
  public String pluginId() {
    return PluginAnalyticsSourceEvaluator.INVOICE_PLUGIN_ID;
  }

  @Override
  public String displayName() {
    return "发票管理（插件数据源）";
  }

  @Override
  public List<AnalyticsTargetPage> listTargets(
      final String tenantId, final String resolvedDisplayName) {
    if (invoiceAnalyticsPort == null) {
      return List.of();
    }
    boolean canViewTax = hasInvoiceAnalyticsAuthority(TAX_SUMMARY_AUTHORITIES);
    boolean canViewCompliance = hasInvoiceAnalyticsAuthority(COMPLIANCE_AUTHORITIES);
    if (!canViewTax && !canViewCompliance) {
      return List.of();
    }
    List<AnalyticsTargetPage> targets = new ArrayList<>(2);
    if (canViewTax) {
      targets.add(
          new AnalyticsTargetPage(
              PluginAnalyticsSourceEvaluator.INVOICE_APP_ID,
              resolvedDisplayName,
              PluginAnalyticsSourceEvaluator.INVOICE_TAX_SUMMARY_SOURCE,
              "进项税与发票金额分析",
              PluginAnalyticsSourceEvaluator.INVOICE_TAX_SUMMARY_SOURCE,
              "进项税与发票金额分析",
              List.of(
                  numericField("totalGrossAmount", "发票价税合计", FormFieldType.DECIMAL),
                  numericField("totalNetAmount", "不含税金额", FormFieldType.DECIMAL),
                  numericField("totalTaxAmount", "进项税额合计", FormFieldType.DECIMAL),
                  numericField("verifiedDeductibleTaxTotal", "已核验可抵扣进项税", FormFieldType.DECIMAL),
                  numericField("nonDeductibleTaxTotal", "不可抵扣进项税", FormFieldType.DECIMAL),
                  numericField("invoiceCount", "发票总张数", FormFieldType.INT64),
                  groupField("invoiceCategory", "发票品类"))));
    }
    if (canViewCompliance) {
      targets.add(
          new AnalyticsTargetPage(
              PluginAnalyticsSourceEvaluator.INVOICE_APP_ID,
              resolvedDisplayName,
              PluginAnalyticsSourceEvaluator.INVOICE_COMPLIANCE_SOURCE,
              "发票合规与风控指标",
              PluginAnalyticsSourceEvaluator.INVOICE_COMPLIANCE_SOURCE,
              "发票合规与风控指标",
              List.of(
                  numericField("totalInvoices", "发票总张数", FormFieldType.INT64),
                  numericField("verifiedCount", "已验真张数", FormFieldType.INT64),
                  numericField("verificationRate", "验真覆盖率(%)", FormFieldType.DECIMAL),
                  numericField("redFlushedOrVoidedCount", "红冲/作废张数", FormFieldType.INT64),
                  numericField("multiClaimInvoiceCount", "一票多用张数", FormFieldType.INT64),
                  numericField("activeReservationCount", "在途占用笔数", FormFieldType.INT64),
                  numericField("openRiskAlerts", "待处置风控预警数", FormFieldType.INT64),
                  groupField("alertType", "风控预警类型"))));
    }
    return List.copyOf(targets);
  }

  @Override
  public WidgetResult evaluate(
      final String tenantId,
      final String resolvedDisplayName,
      final WidgetSpec spec,
      final @Nullable DateRangePreset dateRange) {
    if (invoiceAnalyticsPort == null) {
      return WidgetResult.inaccessible(spec, "PLUGIN_UNAVAILABLE");
    }
    String range = dateRange == null ? DateRangePreset.ALL.name() : dateRange.name();
    try {
      if (PluginAnalyticsSourceEvaluator.INVOICE_TAX_SUMMARY_SOURCE.equals(spec.pageId())) {
        if (!hasInvoiceAnalyticsAuthority(TAX_SUMMARY_AUTHORITIES)) {
          return WidgetResult.inaccessible(spec, "ACCESS_DENIED");
        }
        return evaluateTaxSummary(
            spec, resolvedDisplayName, invoiceAnalyticsPort.evaluateTaxSummary(tenantId, range));
      }
      if (PluginAnalyticsSourceEvaluator.INVOICE_COMPLIANCE_SOURCE.equals(spec.pageId())) {
        if (!hasInvoiceAnalyticsAuthority(COMPLIANCE_AUTHORITIES)) {
          return WidgetResult.inaccessible(spec, "ACCESS_DENIED");
        }
        return evaluateCompliance(
            spec,
            resolvedDisplayName,
            invoiceAnalyticsPort.evaluateComplianceMetrics(tenantId, range));
      }
      return WidgetResult.inaccessible(spec, "PLUGIN_SOURCE_NOT_FOUND");
    } catch (RuntimeException ex) {
      return WidgetResult.inaccessible(spec, "PLUGIN_EVALUATION_FAILED");
    }
  }

  private static boolean hasInvoiceAnalyticsAuthority(final Set<String> allowedAuthorities) {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null) {
      return false;
    }
    if (AuthorizationScopeGuards.isGlobalAdministrator(context)
        || AuthorizationScopeGuards.isTenantManager(context, null)) {
      return true;
    }
    for (String authority : allowedAuthorities) {
      if (context.hasResource(authority)) {
        return true;
      }
    }
    return false;
  }

  private WidgetResult evaluateTaxSummary(
      final WidgetSpec spec, final String displayName, final InvoiceTaxAnalyticsView view) {
    if (spec.kind() == WidgetKind.BREAKDOWN) {
      boolean useTax =
          spec.metricFieldId() != null
              && spec.metricFieldId().toLowerCase(Locale.ROOT).contains("tax");
      Map<String, BigDecimal> map = useTax ? view.taxByCategory() : view.grossByCategory();
      List<BreakdownBucket> buckets = buildMoneyBuckets(map, CATEGORY_LABELS);
      return accessibleResult(
          spec,
          displayName,
          "进项税与发票金额分析",
          view.invoiceCount(),
          useTax ? view.totalTaxAmount() : view.totalGrossAmount(),
          buckets,
          List.of(),
          List.of());
    }
    BigDecimal metricValue = resolveTaxMetric(view, spec.metricFieldId());
    return accessibleResult(
        spec,
        displayName,
        "进项税与发票金额分析",
        view.invoiceCount(),
        metricValue,
        List.of(),
        List.of(),
        List.of());
  }

  private WidgetResult evaluateCompliance(
      final WidgetSpec spec, final String displayName, final InvoiceComplianceAnalyticsView view) {
    if (spec.kind() == WidgetKind.BREAKDOWN) {
      List<BreakdownBucket> buckets = buildCountBuckets(view.riskAlertsByType(), ALERT_TYPE_LABELS);
      return accessibleResult(
          spec,
          displayName,
          "发票合规与风控指标",
          view.totalInvoices(),
          BigDecimal.valueOf(view.openRiskAlerts()),
          buckets,
          List.of(),
          List.of());
    }
    if (spec.kind() == WidgetKind.ALERT_LIST) {
      List<ColumnMeta> columns =
          List.of(
              new ColumnMeta("alertType", "风险类型", FormFieldType.STRING),
              new ColumnMeta("count", "待处置数量", FormFieldType.INT64));
      List<Map<String, Object>> rows = new ArrayList<>();
      view.riskAlertsByType().entrySet().stream()
          .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()))
          .forEach(
              entry ->
                  rows.add(
                      Map.of(
                          "alertType",
                          ALERT_TYPE_LABELS.getOrDefault(entry.getKey(), entry.getKey()),
                          "count",
                          entry.getValue())));
      return accessibleResult(
          spec,
          displayName,
          "发票合规与风控指标",
          view.openRiskAlerts(),
          BigDecimal.valueOf(view.openRiskAlerts()),
          List.of(),
          columns,
          rows);
    }
    BigDecimal metricValue = resolveComplianceMetric(view, spec.metricFieldId());
    return accessibleResult(
        spec,
        displayName,
        "发票合规与风控指标",
        view.totalInvoices(),
        metricValue,
        List.of(),
        List.of(),
        List.of());
  }

  private static BigDecimal resolveTaxMetric(
      final InvoiceTaxAnalyticsView view, @Nullable final String metricFieldId) {
    if (metricFieldId == null) {
      return BigDecimal.valueOf(view.invoiceCount());
    }
    return switch (metricFieldId) {
      case "totalGrossAmount" -> nonNull(view.totalGrossAmount());
      case "totalNetAmount" -> nonNull(view.totalNetAmount());
      case "totalTaxAmount" -> nonNull(view.totalTaxAmount());
      case "verifiedDeductibleTaxTotal" -> nonNull(view.verifiedDeductibleTaxTotal());
      case "nonDeductibleTaxTotal" -> nonNull(view.nonDeductibleTaxTotal());
      case "invoiceCount" -> BigDecimal.valueOf(view.invoiceCount());
      default -> nonNull(view.verifiedDeductibleTaxTotal());
    };
  }

  private static BigDecimal resolveComplianceMetric(
      final InvoiceComplianceAnalyticsView view, @Nullable final String metricFieldId) {
    if (metricFieldId == null) {
      return BigDecimal.valueOf(view.totalInvoices());
    }
    return switch (metricFieldId) {
      case "verifiedCount" -> BigDecimal.valueOf(view.verifiedCount());
      case "verificationRate" ->
          nonNull(view.verificationRate())
              .multiply(HUNDRED)
              .setScale(2, RoundingMode.HALF_UP);
      case "redFlushedOrVoidedCount" -> BigDecimal.valueOf(view.redFlushedOrVoidedCount());
      case "multiClaimInvoiceCount" -> BigDecimal.valueOf(view.multiClaimInvoiceCount());
      case "activeReservationCount" -> BigDecimal.valueOf(view.activeReservationCount());
      case "openRiskAlerts" -> BigDecimal.valueOf(view.openRiskAlerts());
      default -> BigDecimal.valueOf(view.totalInvoices());
    };
  }

  private static List<BreakdownBucket> buildMoneyBuckets(
      final Map<String, BigDecimal> source, final Map<String, String> labels) {
    if (source == null || source.isEmpty()) {
      return List.of();
    }
    BigDecimal total =
        source.values().stream()
            .filter(v -> v != null && v.signum() > 0)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    List<BreakdownBucket> buckets = new ArrayList<>(source.size());
    source.entrySet().stream()
        .sorted(
            Comparator.<Map.Entry<String, BigDecimal>, BigDecimal>comparing(
                    e -> nonNull(e.getValue()))
                .reversed())
        .forEach(
            entry -> {
              BigDecimal val = nonNull(entry.getValue());
              BigDecimal share =
                  total.signum() == 0
                      ? BigDecimal.ZERO
                      : val.divide(total, 4, RoundingMode.HALF_UP);
              buckets.add(
                  new BreakdownBucket(
                      entry.getKey(),
                      labels.getOrDefault(entry.getKey(), entry.getKey()),
                      1L,
                      val,
                      share));
            });
    return buckets;
  }

  private static List<BreakdownBucket> buildCountBuckets(
      final Map<String, Long> source, final Map<String, String> labels) {
    if (source == null || source.isEmpty()) {
      return List.of();
    }
    long total =
        source.values().stream().filter(v -> v != null && v > 0).mapToLong(Long::longValue).sum();
    List<BreakdownBucket> buckets = new ArrayList<>(source.size());
    source.entrySet().stream()
        .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()))
        .forEach(
            entry -> {
              long count = entry.getValue() == null ? 0L : entry.getValue();
              BigDecimal share =
                  total == 0
                      ? BigDecimal.ZERO
                      : BigDecimal.valueOf(count)
                          .divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP);
              buckets.add(
                  new BreakdownBucket(
                      entry.getKey(),
                      labels.getOrDefault(entry.getKey(), entry.getKey()),
                      count,
                      BigDecimal.valueOf(count),
                      share));
            });
    return buckets;
  }

  private static WidgetResult accessibleResult(
      final WidgetSpec spec,
      final String applicationName,
      final String pageName,
      final long recordCount,
      @Nullable final BigDecimal value,
      final List<BreakdownBucket> buckets,
      final List<ColumnMeta> columns,
      final List<Map<String, Object>> rows) {
    return new WidgetResult(
        spec.widgetId(),
        spec.title(),
        spec.kind(),
        spec.applicationId(),
        spec.pageId(),
        applicationName,
        pageName,
        spec.aggregation(),
        spec.unit(),
        spec.tone(),
        spec.span(),
        true,
        null,
        recordCount,
        false,
        value,
        buckets,
        columns,
        rows,
        spec.chartType(),
        spec.timeGranularity(),
        spec.targetValue(),
        spec.subtitle());
  }

  private static AnalyticsFieldOption numericField(
      final String fieldId, final String label, final FormFieldType type) {
    return new AnalyticsFieldOption(fieldId, label, type, true, false, false, List.of());
  }

  private static AnalyticsFieldOption groupField(final String fieldId, final String label) {
    return new AnalyticsFieldOption(
        fieldId, label, FormFieldType.STRING, false, true, false, List.of());
  }

  private static BigDecimal nonNull(@Nullable final BigDecimal value) {
    return value == null ? BigDecimal.ZERO : value;
  }
}
