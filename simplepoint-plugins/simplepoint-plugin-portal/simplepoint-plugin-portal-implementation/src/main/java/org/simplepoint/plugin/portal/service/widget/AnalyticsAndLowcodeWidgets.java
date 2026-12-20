package org.simplepoint.plugin.portal.service.widget;

import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.MAX_QUICK_CREATE_ITEMS;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.MAX_SLICE_WIDGET_IDS;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.badConfig;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.stringValue;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.validateBoundedInt;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.validateDateRangePreset;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.validatePresetFilters;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.simplepoint.plugin.portal.api.PortalModels.AuthorityMatch;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.declarative.PortalWidget;
import org.simplepoint.plugin.portal.api.declarative.PortalWidgetSpec;
import org.springframework.core.annotation.Order;

/**
 * Declarative {@link PortalWidget} specifications for Analytics Cockpit embeds, KPI slices,
 * lightweight business metric cards, quick form launches, and business form micro-lists.
 */
public final class AnalyticsAndLowcodeWidgets {

  private static final Set<String> VALID_AGGREGATIONS = Set.of("COUNT", "SUM", "AVG");

  private AnalyticsAndLowcodeWidgets() {}

  /** Config DTO for {@code analytics.dashboard}. */
  public static class AnalyticsDashboardConfig {
    @Order(0)
    @Schema(title = "目标驾驶舱")
    public String dashboardId;

    @Order(1)
    @Schema(
        title = "默认时间范围",
        allowableValues = {
          "ALL",
          "TODAY",
          "LAST_7_DAYS",
          "LAST_30_DAYS",
          "THIS_MONTH",
          "THIS_QUARTER",
          "THIS_YEAR"
        })
    public String defaultDateRange = "ALL";

    @Order(2)
    @Schema(title = "显示驾驶舱标题栏")
    public boolean showHeader = true;

    @Order(3)
    @Schema(title = "允许切换时间范围")
    public boolean allowDateRangeSwitch = true;

    @Order(4)
    @Schema(title = "最大展示高度(px)", minimum = "200", maximum = "2000")
    public Integer maxHeight;
  }

  /** Declarative spec for {@code analytics.dashboard}. */
  @PortalWidget(
      type = "analytics.dashboard",
      category = WidgetCategory.ANALYTICS,
      title = "嵌入经营分析驾驶舱",
      titleEn = "Embedded Analytics Cockpit",
      description = "在门户首页直接渲染完整的低代码经营分析驾驶舱，支持时间范围切换与权限隔离",
      descriptionEn =
          "Embeds a complete Analytics Cockpit with date range controls and server-side RBAC",
      icon = "DashboardOutlined",
      order = 10,
      defaultSpan = 24,
      defaultMinHeight = 420,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.FULL,
      configurable = true,
      allowMultiple = true,
      scopes = {"TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {"app.analytics.view"},
      remoteComponent = "app/PortalWidgets/AnalyticsEmbed",
      dataEndpoint = "/app/analytics/dashboards",
      configClass = AnalyticsDashboardConfig.class)
  public static final class AnalyticsDashboardWidget
      implements PortalWidgetSpec<AnalyticsDashboardConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final AnalyticsDashboardConfig config) {
      Map<String, Object> raw = instance.config();
      if (stringValue(raw.get("dashboardId")) == null) {
        throw badConfig(
            "PORTAL_ANALYTICS_DASHBOARD_REQUIRED",
            "portal.error.analyticsDashboardRequired",
            "嵌入驾驶舱组件必须选择一个经营分析驾驶舱");
      }
      validateDateRangePreset(stringValue(raw.get("defaultDateRange")));
    }
  }

  /** Config DTO for {@code analytics.widget-slice}. */
  public static class AnalyticsWidgetSliceConfig {
    @Order(0)
    @Schema(title = "来源驾驶舱")
    public String dashboardId;

    @Order(1)
    @Schema(title = "精选组件ID列表")
    public List<String> widgetIds = List.of();

    @Order(2)
    @Schema(
        title = "默认时间范围",
        allowableValues = {
          "ALL",
          "TODAY",
          "LAST_7_DAYS",
          "LAST_30_DAYS",
          "THIS_MONTH",
          "THIS_QUARTER",
          "THIS_YEAR"
        })
    public String defaultDateRange = "ALL";
  }

  /** Declarative spec for {@code analytics.widget-slice}. */
  @PortalWidget(
      type = "analytics.widget-slice",
      category = WidgetCategory.ANALYTICS,
      title = "驾驶舱关键指标切片",
      titleEn = "Analytics KPI & Chart Slice",
      description = "从指定经营分析驾驶舱中精选部分 KPI 或图表卡片嵌入门户，自动遵循服务端数据权限",
      descriptionEn =
          "Embeds selected KPI/chart cards from an Analytics Cockpit with Fail-Closed server RBAC",
      icon = "BarChartOutlined",
      order = 11,
      defaultSpan = 12,
      defaultMinHeight = 300,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = true,
      scopes = {"TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {"app.analytics.view"},
      remoteComponent = "app/PortalWidgets/AnalyticsEmbed",
      dataEndpoint = "/app/analytics/dashboards",
      configClass = AnalyticsWidgetSliceConfig.class)
  public static final class AnalyticsWidgetSliceWidget
      implements PortalWidgetSpec<AnalyticsWidgetSliceConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final AnalyticsWidgetSliceConfig config) {
      Map<String, Object> raw = instance.config();
      if (stringValue(raw.get("dashboardId")) == null) {
        throw badConfig(
            "PORTAL_ANALYTICS_DASHBOARD_REQUIRED",
            "portal.error.analyticsDashboardRequired",
            "驾驶舱指标切片必须选择所属驾驶舱");
      }
      Object rawIds = raw.get("widgetIds");
      if (rawIds instanceof List<?> list && list.size() > MAX_SLICE_WIDGET_IDS) {
        throw badConfig(
            "PORTAL_ANALYTICS_SLICE_LIMIT",
            "portal.error.analyticsSliceLimit",
            "单个切片组件最多选择 12 个驾驶舱指标卡片");
      }
    }
  }

  /** Config DTO for {@code app.metric-card}. */
  public static class MetricCardConfig {
    @Order(0)
    @Schema(title = "所属应用")
    public String applicationId;

    @Order(1)
    @Schema(title = "已发布表单页面")
    public String pageId;

    @Order(2)
    @Schema(title = "聚合方式(COUNT/SUM/AVG)", allowableValues = {"COUNT", "SUM", "AVG"})
    public String aggregation = "COUNT";

    @Order(3)
    @Schema(title = "统计数值字段")
    public String valueFieldId;

    @Order(4)
    @Schema(title = "数值前缀")
    public String prefix;

    @Order(5)
    @Schema(title = "数值单位")
    public String unit;

    @Order(6)
    @Schema(title = "目标值（用于进度条）")
    public BigDecimal targetValue;

    @Order(7)
    @Schema(
        title = "主题色板",
        allowableValues = {"PRIMARY", "INFO", "SUCCESS", "WARNING", "DANGER", "DEFAULT"})
    public String tone = "PRIMARY";

    @Order(8)
    @Schema(title = "预设筛选条件")
    public List<Map<String, Object>> presetFilters = List.of();
  }

  /** Declarative spec for {@code app.metric-card}. */
  @PortalWidget(
      type = "app.metric-card",
      category = WidgetCategory.ANALYTICS,
      title = "低代码轻量指标卡",
      titleEn = "Lightweight Business KPI Card",
      description = "无需先搭建驾驶舱，直接绑定任意已发布表单计算计数/求和/均值与目标进度，点击下钻台账（严格走服务端数据权限）",
      descriptionEn =
          "Direct KPI card over any published form (COUNT/SUM/AVG) with target progress bar and RBAC-enforced drill-through",
      icon = "FundOutlined",
      order = 12,
      defaultSpan = 6,
      defaultMinHeight = 160,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = true,
      scopes = {"TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {"app.runtime.host", "app.workbench.view", "app.analytics.view"},
      authorityMatch = AuthorityMatch.ANY,
      remoteComponent = "app/PortalWidgets/MetricCard",
      configClass = MetricCardConfig.class)
  public static final class MetricCardWidget implements PortalWidgetSpec<MetricCardConfig> {
    @Override
    public void validateConfig(final PortalWidgetInstance instance, final MetricCardConfig config) {
      Map<String, Object> raw = instance.config();
      if (stringValue(raw.get("applicationId")) == null || stringValue(raw.get("pageId")) == null) {
        throw badConfig(
            "PORTAL_METRIC_TARGET_REQUIRED",
            "portal.error.metricTargetRequired",
            "轻量指标卡必须选择已发布应用与表单页面");
      }
      String agg = stringValue(raw.get("aggregation"));
      String normalizedAgg = agg == null ? "COUNT" : agg.toUpperCase(Locale.ROOT);
      if (!VALID_AGGREGATIONS.contains(normalizedAgg)) {
        throw badConfig(
            "PORTAL_METRIC_INVALID_AGGREGATION",
            "portal.error.metricInvalidAggregation",
            "指标卡聚合方式仅支持 COUNT、SUM 或 AVG");
      }
      if (!"COUNT".equals(normalizedAgg) && stringValue(raw.get("valueFieldId")) == null) {
        throw badConfig(
            "PORTAL_METRIC_FIELD_REQUIRED",
            "portal.error.metricFieldRequired",
            "SUM 或 AVG 指标卡必须选择数值统计字段");
      }
      validatePresetFilters(raw.get("presetFilters"));
    }
  }

  /** Config DTO for {@code app.form-quick-create}. */
  public static class FormQuickCreateConfig {
    @Order(0)
    @Schema(title = "每行列数(2-6)", minimum = "2", maximum = "6")
    public int columns = 4;

    @Order(1)
    @Schema(title = "快捷表单列表")
    public List<Map<String, Object>> items = List.of();
  }

  /** Declarative spec for {@code app.form-quick-create}. */
  @PortalWidget(
      type = "app.form-quick-create",
      category = WidgetCategory.LOWCODE,
      title = "高频单据一键发起",
      titleEn = "Quick Form Launch",
      description = "配置常用业务表单（请假、报销、出差、商机、采购等），员工在门户首页直接唤起标准填报抽屉并自动带入当前人信息",
      descriptionEn =
          "One-click launch tiles opening standard published form creation drawers right from the portal",
      icon = "FormOutlined",
      order = 13,
      defaultSpan = 12,
      defaultMinHeight = 180,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = true,
      scopes = {"TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {"app.runtime.host", "app.workbench.view"},
      authorityMatch = AuthorityMatch.ANY,
      remoteComponent = "app/PortalWidgets/FormQuickCreate",
      configClass = FormQuickCreateConfig.class)
  public static final class FormQuickCreateWidget
      implements PortalWidgetSpec<FormQuickCreateConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final FormQuickCreateConfig config) {
      Object rawItems = instance.config().get("items");
      if (rawItems == null) {
        return;
      }
      if (!(rawItems instanceof List<?> list)) {
        throw badConfig(
            "PORTAL_QUICK_CREATE_INVALID",
            "portal.error.quickCreateInvalid",
            "高频单据快捷发起条目配置格式无效");
      }
      if (list.size() > MAX_QUICK_CREATE_ITEMS) {
        throw badConfig(
            "PORTAL_QUICK_CREATE_LIMIT",
            "portal.error.quickCreateLimit",
            "高频单据快捷发起最多配置 16 个业务表单入口");
      }
      for (Object item : list) {
        if (!(item instanceof Map<?, ?> map)) {
          throw badConfig(
              "PORTAL_QUICK_CREATE_INVALID",
              "portal.error.quickCreateInvalid",
              "高频单据快捷发起条目格式无效");
        }
        if (stringValue(map.get("applicationId")) == null
            || stringValue(map.get("pageId")) == null) {
          throw badConfig(
              "PORTAL_QUICK_CREATE_TARGET_REQUIRED",
              "portal.error.quickCreateTargetRequired",
              "每个快捷发起入口必须选择已发布应用与表单页面");
        }
      }
    }
  }

  /** Config DTO for {@code app.form-list}. */
  public static class FormListConfig {
    @Order(0)
    @Schema(title = "所属应用")
    public String applicationId;

    @Order(1)
    @Schema(title = "已发布表单页面")
    public String pageId;

    @Order(2)
    @Schema(title = "展示字段列表")
    public List<String> displayFieldIds = List.of();

    @Order(3)
    @Schema(title = "展示条数(1-20)", minimum = "1", maximum = "20")
    public int limit = 5;

    @Order(4)
    @Schema(title = "预设筛选条件")
    public List<Map<String, Object>> presetFilters = List.of();

    @Order(5)
    @Schema(title = "排序字段")
    public String sortField;

    @Order(6)
    @Schema(title = "排序方向(ASC/DESC)", allowableValues = {"ASC", "DESC"})
    public String sortDirection = "DESC";

    @Order(7)
    @Schema(title = "点击行在首页打开详情抽屉")
    public boolean enableDetailDrawer = true;
  }

  /** Declarative spec for {@code app.form-list}. */
  @PortalWidget(
      type = "app.form-list",
      category = WidgetCategory.LOWCODE,
      title = "业务表单微列表",
      titleEn = "Business Form Micro-List",
      description = "免开发嵌入任意已发布低代码表单页面的业务数据列表，支持预设筛选、排序与首页行点击滑出标准详情抽屉",
      descriptionEn =
          "Embeds published form records with preset filters, sorting, and inline record detail drawer",
      icon = "TableOutlined",
      order = 14,
      defaultSpan = 12,
      defaultMinHeight = 320,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.FULL,
      configurable = true,
      allowMultiple = true,
      scopes = {"TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {"app.runtime.host", "app.workbench.view"},
      authorityMatch = AuthorityMatch.ANY,
      remoteComponent = "app/PortalWidgets/FormList",
      configClass = FormListConfig.class)
  public static final class FormListWidget implements PortalWidgetSpec<FormListConfig> {
    @Override
    public void validateConfig(final PortalWidgetInstance instance, final FormListConfig config) {
      Map<String, Object> raw = instance.config();
      if (stringValue(raw.get("applicationId")) == null || stringValue(raw.get("pageId")) == null) {
        throw badConfig(
            "PORTAL_FORM_LIST_TARGET_REQUIRED",
            "portal.error.formListTargetRequired",
            "业务表单微列表组件必须选择已发布应用与页面");
      }
      validateBoundedInt(
          raw.get("limit"),
          1,
          20,
          "PORTAL_FORM_LIST_INVALID_LIMIT",
          "portal.error.formListInvalidLimit",
          "业务表单微列表每页展示条数须在 1 到 20 之间");
      validatePresetFilters(raw.get("presetFilters"));
      String sortDirection = stringValue(raw.get("sortDirection"));
      if (sortDirection != null
          && !Set.of("ASC", "DESC").contains(sortDirection.toUpperCase(Locale.ROOT))) {
        throw badConfig(
            "PORTAL_FORM_LIST_INVALID_SORT",
            "portal.error.formListInvalidSort",
            "表单微列表排序方向仅支持 ASC 或 DESC");
      }
    }
  }
}
