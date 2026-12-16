package org.simplepoint.plugin.portal.service;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetLayoutSpec;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetMobileSpec;
import org.simplepoint.plugin.portal.api.PortalWidgetContributor;
import org.springframework.stereotype.Component;

/**
 * Registers all standardized platform built-in widgets and low-code declarative widgets (23 total),
 * including embedded Analytics Cockpits, KPI slices, business form micro-lists, quick form launch,
 * lightweight KPI metric cards, approval workbench, tab aggregation containers, AI copilot entry,
 * banner carousels, personal agendas, team directory, featured policy docs, platform ops overview,
 * and allowlisted trusted embeds — each backed by strict server-side configuration validation.
 */
@Component
public class BuiltinPortalWidgetContributor implements PortalWidgetContributor {

  private static final Pattern UNSAFE_MARKDOWN_HTML =
      Pattern.compile(
          "(?is)<\\s*/?\\s*(script|iframe|object|embed|style|form|input|svg|math|link|meta|base)\\b"
              + "|\\bon[a-z]+\\s*="
              + "|javascript\\s*:"
              + "|vbscript\\s*:"
              + "|data\\s*:\\s*text/html");

  private static final Pattern SAFE_HOST_PATTERN =
      Pattern.compile("^[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)*$");

  private static final int MAX_MARKDOWN_CODE_POINTS = 8000;
  private static final int MAX_QUICK_LINKS = 16;
  private static final int MAX_QUICK_CREATE_ITEMS = 16;
  private static final int MAX_SLICE_WIDGET_IDS = 12;
  private static final int MAX_TABS = 8;
  private static final int MAX_BANNER_SLIDES = 10;
  private static final int MAX_FEATURED_DOCS = 20;
  private static final int MAX_AI_PROMPTS = 8;
  private static final int MAX_PRESET_FILTERS = 5;

  private static final Set<String> VALID_FILTER_OPERATORS =
      Set.of("EQ", "NE", "CONTAINS", "IN", "GT", "GTE", "LT", "LTE", "IS_NULL", "IS_NOT_NULL");

  private static final Set<String> VALID_AGGREGATIONS = Set.of("COUNT", "SUM", "AVG");

  private static final Set<String> VALID_APPROVAL_TABS =
      Set.of("pending", "started", "copied", "completed");

  private static final Set<String> VALID_DIRECTORY_MODES = Set.of("TEAM", "FAVORITES", "ALL");

  private final List<PortalWidgetDefinition> definitions = buildDefinitions();

  @Override
  public List<PortalWidgetDefinition> widgets() {
    return definitions;
  }

  @Override
  public void validateConfig(final PortalWidgetInstance instance) {
    if (instance == null || instance.widgetType() == null) {
      return;
    }
    validateConfigByType(instance.widgetType(), instance.config(), false);
  }

  void validateConfigByType(
      final String widgetType, final Map<String, Object> config, final boolean insideTab) {
    Map<String, Object> safeConfig = config == null ? Map.of() : config;
    switch (widgetType) {
      case "analytics.dashboard" -> validateAnalyticsDashboard(safeConfig);
      case "analytics.widget-slice" -> validateAnalyticsSlice(safeConfig);
      case "app.form-list" -> validateFormList(safeConfig);
      case "app.form-quick-create" -> validateFormQuickCreate(safeConfig);
      case "app.metric-card" -> validateMetricCard(safeConfig);
      case "workflow.approval-center" -> validateApprovalCenter(safeConfig);
      case "layout.tabs" -> validateTabContainer(safeConfig, insideTab);
      case "ai.assistant-entry" -> validateAiAssistant(safeConfig);
      case "content.markdown" -> validateMarkdown(safeConfig);
      case "content.banner-carousel" -> validateBannerCarousel(safeConfig);
      case "personal.schedule-agenda" -> validateScheduleAgenda(safeConfig);
      case "contacts.team-directory" -> validateTeamDirectory(safeConfig);
      case "storage.featured-docs" -> validateFeaturedDocs(safeConfig);
      case "extension.trusted-embed" -> validateTrustedEmbed(safeConfig);
      case "platform.quick-links" -> validateQuickLinks(safeConfig);
      default -> {
        // Other built-in widgets use bounded optional properties.
      }
    }
  }

  /** Performs security-critical validation even on draft saves (XSS, URLs, iframe allowlist). */
  void validateDraftSecurity(final PortalWidgetInstance instance) {
    if (instance == null || instance.widgetType() == null) {
      return;
    }
    Map<String, Object> config = instance.config() == null ? Map.of() : instance.config();
    switch (instance.widgetType()) {
      case "content.markdown" -> validateMarkdown(config);
      case "platform.quick-links" -> validateQuickLinks(config);
      case "content.banner-carousel" -> validateBannerCarousel(config);
      case "extension.trusted-embed" -> {
        if (stringValue(config.get("url")) != null) {
          validateTrustedEmbed(config);
        }
      }
      case "layout.tabs" -> {
        Object rawTabs = config.get("tabs");
        if (rawTabs instanceof List<?> list) {
          if (list.size() > MAX_TABS) {
            throw badConfig("PORTAL_TABS_LIMIT", "portal.error.tabsLimit", "多页签容器最多配置 8 个页签");
          }
          for (Object entry : list) {
            if (entry instanceof Map<?, ?> tab) {
              String childType = stringValue(tab.get("widgetType"));
              if ("layout.tabs".equals(childType)) {
                throw badConfig(
                    "PORTAL_TABS_NESTING_FORBIDDEN",
                    "portal.error.tabsNestingForbidden",
                    "多页签容器不支持嵌套多页签容器");
              }
              if (childType != null && tab.get("config") instanceof Map<?, ?> rawChildCfg) {
                @SuppressWarnings("unchecked")
                Map<String, Object> childCfg = (Map<String, Object>) rawChildCfg;
                if ("content.markdown".equals(childType)) {
                  validateMarkdown(childCfg);
                } else if ("platform.quick-links".equals(childType)) {
                  validateQuickLinks(childCfg);
                } else if ("content.banner-carousel".equals(childType)) {
                  validateBannerCarousel(childCfg);
                } else if ("extension.trusted-embed".equals(childType)
                    && stringValue(childCfg.get("url")) != null) {
                  validateTrustedEmbed(childCfg);
                }
              }
            }
          }
        }
      }
      default -> {
        // Non-HTML/non-URL widgets require full target checks only at publish time.
      }
    }
  }

  private static void validateAnalyticsDashboard(final Map<String, Object> config) {
    String dashboardId = stringValue(config.get("dashboardId"));
    if (dashboardId == null) {
      throw badConfig(
          "PORTAL_ANALYTICS_DASHBOARD_REQUIRED",
          "portal.error.analyticsDashboardRequired",
          "嵌入驾驶舱组件必须选择一个经营分析驾驶舱");
    }
    String dateRange = stringValue(config.get("defaultDateRange"));
    if (dateRange != null
        && !List.of("ALL", "TODAY", "LAST_7_DAYS", "LAST_30_DAYS", "THIS_MONTH", "THIS_QUARTER", "THIS_YEAR")
            .contains(dateRange)) {
      throw badConfig(
          "PORTAL_ANALYTICS_INVALID_DATE_RANGE",
          "portal.error.invalidDateRange",
          "驾驶舱默认时间范围配置无效");
    }
  }

  private static void validateAnalyticsSlice(final Map<String, Object> config) {
    String dashboardId = stringValue(config.get("dashboardId"));
    if (dashboardId == null) {
      throw badConfig(
          "PORTAL_ANALYTICS_DASHBOARD_REQUIRED",
          "portal.error.analyticsDashboardRequired",
          "驾驶舱指标切片必须选择所属驾驶舱");
    }
    Object rawIds = config.get("widgetIds");
    if (rawIds instanceof List<?> list && list.size() > MAX_SLICE_WIDGET_IDS) {
      throw badConfig(
          "PORTAL_ANALYTICS_SLICE_LIMIT",
          "portal.error.analyticsSliceLimit",
          "单个切片组件最多选择 12 个驾驶舱指标卡片");
    }
  }

  private static void validateFormList(final Map<String, Object> config) {
    String appId = stringValue(config.get("applicationId"));
    String pageId = stringValue(config.get("pageId"));
    if (appId == null || pageId == null) {
      throw badConfig(
          "PORTAL_FORM_LIST_TARGET_REQUIRED",
          "portal.error.formListTargetRequired",
          "业务表单微列表组件必须选择已发布应用与页面");
    }
    Object rawLimit = config.get("limit");
    if (rawLimit instanceof Number number) {
      int limit = number.intValue();
      if (limit < 1 || limit > 20) {
        throw badConfig(
            "PORTAL_FORM_LIST_INVALID_LIMIT",
            "portal.error.formListInvalidLimit",
            "业务表单微列表每页展示条数须在 1 到 20 之间");
      }
    }
    validatePresetFilters(config.get("presetFilters"));
    String sortDirection = stringValue(config.get("sortDirection"));
    if (sortDirection != null && !Set.of("ASC", "DESC").contains(sortDirection.toUpperCase(Locale.ROOT))) {
      throw badConfig(
          "PORTAL_FORM_LIST_INVALID_SORT",
          "portal.error.formListInvalidSort",
          "表单微列表排序方向仅支持 ASC 或 DESC");
    }
  }

  private static void validateFormQuickCreate(final Map<String, Object> config) {
    Object rawItems = config.get("items");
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
      if (stringValue(map.get("applicationId")) == null || stringValue(map.get("pageId")) == null) {
        throw badConfig(
            "PORTAL_QUICK_CREATE_TARGET_REQUIRED",
            "portal.error.quickCreateTargetRequired",
            "每个快捷发起入口必须选择已发布应用与表单页面");
      }
    }
  }

  private static void validateMetricCard(final Map<String, Object> config) {
    String appId = stringValue(config.get("applicationId"));
    String pageId = stringValue(config.get("pageId"));
    if (appId == null || pageId == null) {
      throw badConfig(
          "PORTAL_METRIC_TARGET_REQUIRED",
          "portal.error.metricTargetRequired",
          "轻量指标卡必须选择已发布应用与表单页面");
    }
    String agg = stringValue(config.get("aggregation"));
    String normalizedAgg = agg == null ? "COUNT" : agg.toUpperCase(Locale.ROOT);
    if (!VALID_AGGREGATIONS.contains(normalizedAgg)) {
      throw badConfig(
          "PORTAL_METRIC_INVALID_AGGREGATION",
          "portal.error.metricInvalidAggregation",
          "指标卡聚合方式仅支持 COUNT、SUM 或 AVG");
    }
    if (!"COUNT".equals(normalizedAgg) && stringValue(config.get("valueFieldId")) == null) {
      throw badConfig(
          "PORTAL_METRIC_FIELD_REQUIRED",
          "portal.error.metricFieldRequired",
          "SUM 或 AVG 指标卡必须选择数值统计字段");
    }
    validatePresetFilters(config.get("presetFilters"));
  }

  private static void validateApprovalCenter(final Map<String, Object> config) {
    String defaultTab = stringValue(config.get("defaultTab"));
    if (defaultTab != null && !VALID_APPROVAL_TABS.contains(defaultTab.toLowerCase(Locale.ROOT))) {
      throw badConfig(
          "PORTAL_APPROVAL_INVALID_TAB",
          "portal.error.approvalInvalidTab",
          "审批工作台默认页签仅支持 pending/started/copied/completed");
    }
    Object rawLimit = config.get("limit");
    if (rawLimit instanceof Number number) {
      int limit = number.intValue();
      if (limit < 1 || limit > 20) {
        throw badConfig(
            "PORTAL_APPROVAL_INVALID_LIMIT",
            "portal.error.approvalInvalidLimit",
            "审批工作台每页条数须在 1 到 20 之间");
      }
    }
  }

  private void validateTabContainer(final Map<String, Object> config, final boolean insideTab) {
    if (insideTab) {
      throw badConfig(
          "PORTAL_TABS_NESTING_FORBIDDEN",
          "portal.error.tabsNestingForbidden",
          "多页签容器不支持嵌套多页签容器");
    }
    Object rawTabs = config.get("tabs");
    if (!(rawTabs instanceof List<?> list) || list.isEmpty()) {
      throw badConfig(
          "PORTAL_TABS_EMPTY", "portal.error.tabsEmpty", "多页签容器发布前请至少配置 1 个页签");
    }
    if (list.size() > MAX_TABS) {
      throw badConfig("PORTAL_TABS_LIMIT", "portal.error.tabsLimit", "多页签容器最多配置 8 个页签");
    }
    for (Object item : list) {
      if (!(item instanceof Map<?, ?> tab)) {
        throw badConfig("PORTAL_TABS_INVALID", "portal.error.tabsInvalid", "页签条目配置格式无效");
      }
      String childType = stringValue(tab.get("widgetType"));
      if (childType == null || "layout.tabs".equals(childType)) {
        throw badConfig(
            "PORTAL_TABS_CHILD_INVALID",
            "portal.error.tabsChildInvalid",
            "页签必须绑定一个有效的非容器子组件类型");
      }
      Map<String, Object> childConfig = Map.of();
      if (tab.get("config") instanceof Map<?, ?> rawChildCfg) {
        @SuppressWarnings("unchecked")
        Map<String, Object> casted = (Map<String, Object>) rawChildCfg;
        childConfig = casted;
      }
      validateConfigByType(childType, childConfig, true);
    }
  }

  private static void validateAiAssistant(final Map<String, Object> config) {
    Object rawPrompts = config.get("quickPrompts");
    if (rawPrompts == null) {
      return;
    }
    if (!(rawPrompts instanceof List<?> list)) {
      throw badConfig("PORTAL_AI_PROMPTS_INVALID", "portal.error.aiPromptsInvalid", "快捷提问配置格式无效");
    }
    if (list.size() > MAX_AI_PROMPTS) {
      throw badConfig("PORTAL_AI_PROMPTS_LIMIT", "portal.error.aiPromptsLimit", "AI 快捷提问最多配置 8 条");
    }
    for (Object prompt : list) {
      String text = stringValue(prompt);
      if (text != null && text.codePointCount(0, text.length()) > 200) {
        throw badConfig("PORTAL_AI_PROMPT_TOO_LONG", "portal.error.aiPromptTooLong", "单条 AI 快捷提问不得超过 200 字符");
      }
    }
  }

  private static void validateBannerCarousel(final Map<String, Object> config) {
    Object rawSlides = config.get("slides");
    if (rawSlides == null) {
      return;
    }
    if (!(rawSlides instanceof List<?> list)) {
      throw badConfig("PORTAL_BANNER_INVALID", "portal.error.bannerInvalid", "轮播横幅条目配置格式无效");
    }
    if (list.size() > MAX_BANNER_SLIDES) {
      throw badConfig("PORTAL_BANNER_LIMIT", "portal.error.bannerLimit", "轮播横幅最多配置 10 张幻灯片");
    }
    for (Object entry : list) {
      if (!(entry instanceof Map<?, ?> slide)) {
        throw badConfig("PORTAL_BANNER_INVALID", "portal.error.bannerInvalid", "轮播横幅条目格式无效");
      }
      String imageUrl = stringValue(slide.get("imageUrl"));
      if (imageUrl != null && !isSafeUrl(imageUrl)) {
        throw badConfig(
            "PORTAL_BANNER_UNSAFE_IMAGE",
            "portal.error.bannerUnsafeImage",
            "轮播图片地址仅支持对象存储站内路径或安全 http/https 链接");
      }
      String linkUrl = stringValue(slide.get("linkUrl"));
      if (linkUrl != null && !isSafeUrl(linkUrl)) {
        throw badConfig(
            "PORTAL_QUICK_LINKS_UNSAFE_URL",
            "portal.error.unsafeUrl",
            "跳转链接仅允许站内路由（/ 开头）或安全的 http/https 链接");
      }
    }
  }

  private static void validateScheduleAgenda(final Map<String, Object> config) {
    Object rawDays = config.get("daysAhead");
    if (rawDays instanceof Number number) {
      int days = number.intValue();
      if (days < 1 || days > 30) {
        throw badConfig(
            "PORTAL_AGENDA_INVALID_DAYS",
            "portal.error.agendaInvalidDays",
            "日程展望天数须在 1 到 30 天之间");
      }
    }
  }

  private static void validateTeamDirectory(final Map<String, Object> config) {
    String mode = stringValue(config.get("mode"));
    if (mode != null && !VALID_DIRECTORY_MODES.contains(mode.toUpperCase(Locale.ROOT))) {
      throw badConfig(
          "PORTAL_DIRECTORY_INVALID_MODE",
          "portal.error.directoryInvalidMode",
          "通讯录组件展示范围仅支持 TEAM、FAVORITES 或 ALL");
    }
    Object rawLimit = config.get("limit");
    if (rawLimit instanceof Number number) {
      int limit = number.intValue();
      if (limit < 1 || limit > 30) {
        throw badConfig(
            "PORTAL_DIRECTORY_INVALID_LIMIT",
            "portal.error.directoryInvalidLimit",
            "通讯录展示人数须在 1 到 30 之间");
      }
    }
  }

  private static void validateFeaturedDocs(final Map<String, Object> config) {
    Object rawItems = config.get("items");
    if (rawItems == null) {
      return;
    }
    if (!(rawItems instanceof List<?> list)) {
      throw badConfig("PORTAL_DOCS_INVALID", "portal.error.docsInvalid", "制度文档列表配置格式无效");
    }
    if (list.size() > MAX_FEATURED_DOCS) {
      throw badConfig("PORTAL_DOCS_LIMIT", "portal.error.docsLimit", "制度文档组件最多配置 20 份文件");
    }
    for (Object entry : list) {
      if (!(entry instanceof Map<?, ?> doc)) {
        throw badConfig("PORTAL_DOCS_INVALID", "portal.error.docsInvalid", "制度文档条目格式无效");
      }
      String objectId = stringValue(doc.get("objectId"));
      String url = stringValue(doc.get("url"));
      if (objectId == null && url == null) {
        throw badConfig(
            "PORTAL_DOCS_SOURCE_REQUIRED",
            "portal.error.docsSourceRequired",
            "每份文档必须上传对象存储文件或配置安全链接");
      }
      if (url != null && !isSafeUrl(url)) {
        throw badConfig(
            "PORTAL_QUICK_LINKS_UNSAFE_URL",
            "portal.error.unsafeUrl",
            "文档链接仅允许站内路由（/ 开头）或安全的 http/https 链接");
      }
    }
  }

  private static void validateTrustedEmbed(final Map<String, Object> config) {
    String rawUrl = stringValue(config.get("url"));
    if (rawUrl == null) {
      throw badConfig(
          "PORTAL_EMBED_URL_REQUIRED",
          "portal.error.embedUrlRequired",
          "受控外部嵌入组件必须配置 HTTPS 目标地址");
    }
    URI uri;
    try {
      uri = URI.create(rawUrl);
    } catch (IllegalArgumentException ex) {
      throw badConfig(
          "PORTAL_EMBED_INVALID_URL",
          "portal.error.embedInvalidUrl",
          "外部嵌入地址格式无效");
    }
    String scheme = uri.getScheme();
    String host = uri.getHost();
    if (scheme == null || !"https".equalsIgnoreCase(scheme) || host == null || host.isBlank()) {
      throw badConfig(
          "PORTAL_EMBED_HTTPS_REQUIRED",
          "portal.error.embedHttpsRequired",
          "受控外部嵌入仅允许配置显式 HTTPS 协议地址");
    }
    Object rawHosts = config.get("allowedHosts");
    if (!(rawHosts instanceof List<?> hostList) || hostList.isEmpty()) {
      throw badConfig(
          "PORTAL_EMBED_ALLOWLIST_REQUIRED",
          "portal.error.embedAllowlistRequired",
          "受控外部嵌入必须显式配置域名白名单");
    }
    String normalizedHost = host.toLowerCase(Locale.ROOT);
    boolean matched = false;
    for (Object item : hostList) {
      String allowed = stringValue(item);
      if (allowed == null) {
        continue;
      }
      String lowerAllowed = allowed.toLowerCase(Locale.ROOT);
      if (!SAFE_HOST_PATTERN.matcher(lowerAllowed).matches()) {
        throw badConfig(
            "PORTAL_EMBED_INVALID_HOST",
            "portal.error.embedInvalidHost",
            "外部嵌入白名单域名格式无效: " + allowed);
      }
      if (normalizedHost.equals(lowerAllowed) || normalizedHost.endsWith("." + lowerAllowed)) {
        matched = true;
      }
    }
    if (!matched) {
      throw badConfig(
          "PORTAL_EMBED_HOST_NOT_ALLOWED",
          "portal.error.embedHostNotAllowed",
          "目标嵌入地址域名不在已配置的受信任白名单内");
    }
    Object rawHeight = config.get("height");
    if (rawHeight instanceof Number number) {
      int height = number.intValue();
      if (height < 180 || height > 1200) {
        throw badConfig(
            "PORTAL_EMBED_INVALID_HEIGHT",
            "portal.error.embedInvalidHeight",
            "外部嵌入高度须在 180 到 1200 像素之间");
      }
    }
  }

  private static void validatePresetFilters(final Object rawFilters) {
    if (rawFilters == null) {
      return;
    }
    if (!(rawFilters instanceof List<?> list)) {
      throw badConfig("PORTAL_FILTER_INVALID", "portal.error.filterInvalid", "预设筛选条件格式无效");
    }
    if (list.size() > MAX_PRESET_FILTERS) {
      throw badConfig("PORTAL_FILTER_LIMIT", "portal.error.filterLimit", "单个组件最多配置 5 条预设筛选条件");
    }
    for (Object entry : list) {
      if (!(entry instanceof Map<?, ?> filter)) {
        throw badConfig("PORTAL_FILTER_INVALID", "portal.error.filterInvalid", "预设筛选条件条目格式无效");
      }
      if (stringValue(filter.get("field")) == null) {
        throw badConfig("PORTAL_FILTER_FIELD_REQUIRED", "portal.error.filterFieldRequired", "预设筛选条件必须指定字段");
      }
      String op = stringValue(filter.get("operator"));
      if (op != null && !VALID_FILTER_OPERATORS.contains(op.toUpperCase(Locale.ROOT))) {
        throw badConfig("PORTAL_FILTER_INVALID_OPERATOR", "portal.error.filterInvalidOperator", "不支持的预设筛选运算符: " + op);
      }
    }
  }

  private static void validateMarkdown(final Map<String, Object> config) {
    String content = stringValue(config.get("content"));
    if (content != null) {
      validateSafeMarkdownText(content);
    }
    Object localized = config.get("contentLocalization");
    if (localized instanceof Map<?, ?> map) {
      Object def = map.get("defaultValue");
      if (def instanceof String text && !text.isBlank()) {
        validateSafeMarkdownText(text);
      }
      Object translations = map.get("translations");
      if (translations instanceof Map<?, ?> transMap) {
        for (Object value : transMap.values()) {
          if (value instanceof String text && !text.isBlank()) {
            validateSafeMarkdownText(text);
          }
        }
      }
    }
  }

  static void validateSafeMarkdownText(final String markdown) {
    if (markdown.codePointCount(0, markdown.length()) > MAX_MARKDOWN_CODE_POINTS) {
      throw badConfig(
          "PORTAL_MARKDOWN_TOO_LONG",
          "portal.error.markdownTooLong",
          "Markdown 公告内容长度超出上限");
    }
    if (UNSAFE_MARKDOWN_HTML.matcher(markdown).find()) {
      throw badConfig(
          "PORTAL_MARKDOWN_UNSAFE",
          "portal.error.markdownUnsafe",
          "Markdown 内容禁止包含原始 HTML 脚本或不安全协议链接");
    }
  }

  private static void validateQuickLinks(final Map<String, Object> config) {
    Object rawItems = config.get("items");
    if (rawItems == null) {
      return;
    }
    if (!(rawItems instanceof List<?> list)) {
      throw badConfig(
          "PORTAL_QUICK_LINKS_INVALID",
          "portal.error.quickLinksInvalid",
          "快捷链接配置格式无效");
    }
    if (list.size() > MAX_QUICK_LINKS) {
      throw badConfig(
          "PORTAL_QUICK_LINKS_LIMIT",
          "portal.error.quickLinksLimit",
          "快捷链接组件最多配置 16 个入口");
    }
    for (Object item : list) {
      if (!(item instanceof Map<?, ?> map)) {
        throw badConfig(
            "PORTAL_QUICK_LINKS_INVALID",
            "portal.error.quickLinksInvalid",
            "快捷链接条目格式无效");
      }
      String url = stringValue(map.get("url"));
      if (url == null || !isSafeUrl(url)) {
        throw badConfig(
            "PORTAL_QUICK_LINKS_UNSAFE_URL",
            "portal.error.unsafeUrl",
            "快捷链接仅允许站内路由（/ 开头）或安全的 http/https 链接");
      }
    }
  }

  /** Allows only app-internal paths or explicit http/https URLs; blocks javascript:/data:/etc. */
  static boolean isSafeUrl(final String url) {
    String trimmed = url.trim();
    if (trimmed.isEmpty() || trimmed.length() > 500) {
      return false;
    }
    if (trimmed.startsWith("/") && !trimmed.startsWith("//")) {
      return true;
    }
    String lower = trimmed.toLowerCase(Locale.ROOT);
    return lower.startsWith("https://") || lower.startsWith("http://");
  }

  private static String stringValue(final Object raw) {
    if (raw == null) {
      return null;
    }
    String text = String.valueOf(raw).trim();
    return text.isEmpty() ? null : text;
  }

  private static PortalException badConfig(
      final String code, final String messageKey, final String message) {
    return new PortalException(400, code, messageKey, message);
  }

  private static LocalizedText zhEn(final String zh, final String en) {
    return new LocalizedText(zh, "zh-CN", Map.of("zh-CN", zh, "en-US", en));
  }

  private static final List<String> ALL_SCOPES = List.of("SYSTEM", "PLATFORM", "TENANT", "PERSONAL");
  private static final List<String> ADMIN_AND_TENANT_SCOPES = List.of("SYSTEM", "PLATFORM", "TENANT");
  private static final List<String> TENANT_AND_PERSONAL_SCOPES = List.of("TENANT", "PERSONAL");
  private static final List<String> TENANT_ONLY_SCOPES = List.of("TENANT");

  private static List<PortalWidgetDefinition> buildDefinitions() {
    return List.of(
        // === COLLABORATION ===
        new PortalWidgetDefinition(
            "platform.welcome",
            "1",
            WidgetCategory.COLLABORATION,
            "工作空间欢迎横幅",
            zhEn("工作空间欢迎横幅", "Workspace Welcome Banner"),
            "展示当前工作空间名称、个性化问候语与全局搜索入口",
            zhEn("展示当前工作空间名称、个性化问候语与全局搜索入口", "Displays workspace greeting, subtitle, and quick global search"),
            "SmileOutlined",
            new WidgetLayoutSpec(24, 108, 0),
            new WidgetMobileSpec(true, 0, MobileDisplayMode.COMPACT),
            mapOf(
                "showSearch", mapOf("type", "boolean", "title", "显示全局搜索入口"),
                "greetingSubtitle", mapOf("type", "string", "title", "欢迎副标题")),
            mapOf("showSearch", true),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            ALL_SCOPES,
            true,
            false,
            true),
        new PortalWidgetDefinition(
            "workflow.approval-center",
            "1",
            WidgetCategory.COLLABORATION,
            "审批工作台",
            zhEn("审批工作台", "Approval Workbench"),
            "页签切换待我审批、我发起的、抄送我的与已办任务，支持首页快捷同意/驳回并跳转流程详情",
            zhEn(
                "页签切换待我审批、我发起的、抄送我的与已办任务，支持首页快捷同意/驳回并跳转流程详情",
                "Tabbed workflow workbench for Pending, Started, Copied, and Completed tasks with inline approve/reject"),
            "AuditOutlined",
            new WidgetLayoutSpec(16, 340, 1),
            new WidgetMobileSpec(true, 1, MobileDisplayMode.FULL),
            mapOf(
                "defaultTab", mapOf("type", "string", "title", "默认页签"),
                "limit", mapOf("type", "integer", "title", "每页展示条数(1-20)"),
                "allowQuickActions", mapOf("type", "boolean", "title", "支持首页快捷审批")),
            mapOf("defaultTab", "pending", "limit", 6, "allowQuickActions", true),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            TENANT_ONLY_SCOPES,
            true,
            true,
            true),
        new PortalWidgetDefinition(
            "personal.overview",
            "1",
            WidgetCategory.COLLABORATION,
            "我的待办与审批概览",
            zhEn("我的待办与审批概览", "Approvals & Tasks Overview"),
            "汇总我的待处理审批、个人待办与近期跟进事项并支持一键跳转",
            zhEn("汇总我的待处理审批、个人待办与近期跟进事项并支持一键跳转", "Summarizes pending workflow approvals, personal todos, and active items"),
            "CheckSquareOutlined",
            new WidgetLayoutSpec(16, 220, 2),
            new WidgetMobileSpec(true, 2, MobileDisplayMode.FULL),
            mapOf("showTodos", mapOf("type", "boolean", "title", "展示个人待办列表")),
            mapOf("showTodos", true),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            TENANT_AND_PERSONAL_SCOPES,
            true,
            false,
            true),
        new PortalWidgetDefinition(
            "attendance.quick-punch",
            "1",
            WidgetCategory.COLLABORATION,
            "考勤快捷打卡",
            zhEn("考勤快捷打卡", "Quick Attendance Punch"),
            "展示今日排班班次、实时打卡状态并支持一键上下班打卡",
            zhEn("展示今日排班班次、实时打卡状态并支持一键上下班打卡", "Shows today's shift and supports one-tap clock-in/out"),
            "ClockCircleOutlined",
            new WidgetLayoutSpec(8, 220, 3),
            new WidgetMobileSpec(true, 3, MobileDisplayMode.COMPACT),
            mapOf("showMonthlyStats", mapOf("type", "boolean", "title", "展示本月出勤概览")),
            mapOf("showMonthlyStats", true),
            List.of("attendance.view"),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            TENANT_ONLY_SCOPES,
            true,
            false,
            true),
        new PortalWidgetDefinition(
            "personal.schedule-agenda",
            "1",
            WidgetCategory.COLLABORATION,
            "我的日程与业务日历",
            zhEn("我的日程与业务日历", "My Schedule & Agenda"),
            "聚合工作日历、个人待办截止日与跟进事项，按时间轴展示近期日程并支持快捷勾选完成",
            zhEn(
                "聚合工作日历、个人待办截止日与跟进事项，按时间轴展示近期日程并支持快捷勾选完成",
                "Aggregates work calendar, upcoming todos, and personal items with quick completion"),
            "ScheduleOutlined",
            new WidgetLayoutSpec(8, 280, 4),
            new WidgetMobileSpec(true, 4, MobileDisplayMode.FULL),
            mapOf(
                "daysAhead", mapOf("type", "integer", "title", "展望天数(1-30)"),
                "showTodos", mapOf("type", "boolean", "title", "包含个人待办"),
                "showItems", mapOf("type", "boolean", "title", "包含个人事项"),
                "showCalendar", mapOf("type", "boolean", "title", "显示今日班次/节假日")),
            mapOf("daysAhead", 7, "showTodos", true, "showItems", true, "showCalendar", true),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            TENANT_AND_PERSONAL_SCOPES,
            true,
            true,
            true),
        new PortalWidgetDefinition(
            "contacts.team-directory",
            "1",
            WidgetCategory.COLLABORATION,
            "我的团队 / 常用联系人",
            zhEn("我的团队 / 常用联系人", "Team & Quick Directory"),
            "快速检索同事、查看团队或常用联系人与联系方式，自动遵循服务端字段脱敏与可见范围",
            zhEn(
                "快速检索同事、查看团队或常用联系人与联系方式，自动遵循服务端字段脱敏与可见范围",
                "Search colleagues and view team or favorite contacts under server-side field masking"),
            "TeamOutlined",
            new WidgetLayoutSpec(8, 280, 5),
            new WidgetMobileSpec(true, 5, MobileDisplayMode.COMPACT),
            mapOf(
                "mode", mapOf("type", "string", "title", "展示范围"),
                "limit", mapOf("type", "integer", "title", "展示人数(1-30)"),
                "showSearch", mapOf("type", "boolean", "title", "显示快速搜索框")),
            mapOf("mode", "TEAM", "limit", 10, "showSearch", true),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            TENANT_ONLY_SCOPES,
            true,
            true,
            true),
        new PortalWidgetDefinition(
            "ai.assistant-entry",
            "1",
            WidgetCategory.COLLABORATION,
            "AI 智能助理入口",
            zhEn("AI 智能助理入口", "AI Copilot Entry"),
            "在门户首页直接发起制度问答、数据洞察或业务协助，支持按角色配置快捷提问芯片并联动知识库",
            zhEn(
                "在门户首页直接发起制度问答、数据洞察或业务协助，支持按角色配置快捷提问芯片并联动知识库",
                "Launch enterprise AI assistant with role-curated prompt chips and knowledge base linkage"),
            "RobotOutlined",
            new WidgetLayoutSpec(8, 280, 6),
            new WidgetMobileSpec(true, 6, MobileDisplayMode.COMPACT),
            mapOf(
                "placeholder", mapOf("type", "string", "title", "输入框引导语"),
                "knowledgeBaseId", mapOf("type", "string", "title", "默认关联知识库"),
                "quickPrompts", mapOf("type", "array", "title", "快捷提问芯片")),
            mapOf(
                "placeholder", "向企业 AI 助理提问制度规范或业务数据...",
                "quickPrompts", List.of("查询最新差旅与费用报销标准", "帮我梳理本周待办与审批优先级")),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            ADMIN_AND_TENANT_SCOPES,
            true,
            true,
            true),
        new PortalWidgetDefinition(
            "platform.quick-apps",
            "1",
            WidgetCategory.COLLABORATION,
            "常用应用与快捷入口",
            zhEn("常用应用与快捷入口", "Quick Apps & Shortcuts"),
            "整合门户推荐应用与个人常用应用分组，自动按当前角色可访问路由过滤",
            zhEn("整合门户推荐应用与个人常用应用分组，自动按当前角色可访问路由过滤", "Displays role-filtered recommended apps and personal favorite app groups"),
            "AppstoreOutlined",
            new WidgetLayoutSpec(16, 220, 7),
            new WidgetMobileSpec(true, 7, MobileDisplayMode.FULL),
            mapOf(
                "recommendedPaths", mapOf("type", "array", "title", "门户推荐路由列表"),
                "includePersonalGroups", mapOf("type", "boolean", "title", "合并员工个人分组")),
            mapOf("recommendedPaths", List.of(), "includePersonalGroups", true),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            ALL_SCOPES,
            true,
            false,
            true),
        new PortalWidgetDefinition(
            "personal.notifications",
            "1",
            WidgetCategory.COLLABORATION,
            "通知与企业公告",
            zhEn("通知与企业公告", "Notifications & Bulletins"),
            "展示最新系统通知、审批提醒与未读消息，支持一键全部已读与查看详情",
            zhEn("展示最新系统通知、审批提醒与未读消息，支持一键全部已读与查看详情", "Shows live inbox notifications with unread count and mark-all-read actions"),
            "BellOutlined",
            new WidgetLayoutSpec(16, 280, 8),
            new WidgetMobileSpec(true, 8, MobileDisplayMode.FULL),
            mapOf("limit", mapOf("type", "integer", "title", "展示条数")),
            mapOf("limit", 5),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            ALL_SCOPES,
            true,
            false,
            true),
        new PortalWidgetDefinition(
            "platform.local-context",
            "1",
            WidgetCategory.COLLABORATION,
            "工作日历与本地时间",
            zhEn("工作日历与本地时间", "Work Calendar & Local Time"),
            "展示租户工作日历、节假日状态与当前时区时钟",
            zhEn("展示租户工作日历、节假日状态与当前时区时钟", "Displays tenant work calendar, holidays, and current timezone clock"),
            "CalendarOutlined",
            new WidgetLayoutSpec(8, 280, 9),
            new WidgetMobileSpec(false, 9, MobileDisplayMode.COMPACT),
            mapOf(),
            mapOf(),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            ALL_SCOPES,
            false,
            false,
            true),

        // === ANALYTICS ===
        new PortalWidgetDefinition(
            "analytics.dashboard",
            "1",
            WidgetCategory.ANALYTICS,
            "嵌入经营分析驾驶舱",
            zhEn("嵌入经营分析驾驶舱", "Embedded Analytics Cockpit"),
            "在门户首页直接渲染完整的低代码经营分析驾驶舱，支持时间范围切换与权限隔离",
            zhEn("在门户首页直接渲染完整的低代码经营分析驾驶舱，支持时间范围切换与权限隔离", "Embeds a complete Analytics Cockpit with date range controls and server-side RBAC"),
            "DashboardOutlined",
            new WidgetLayoutSpec(24, 420, 10),
            new WidgetMobileSpec(true, 10, MobileDisplayMode.FULL),
            mapOf(
                "dashboardId", mapOf("type", "string", "title", "目标驾驶舱"),
                "defaultDateRange", mapOf("type", "string", "title", "默认时间范围"),
                "showHeader", mapOf("type", "boolean", "title", "显示驾驶舱标题栏"),
                "allowDateRangeSwitch", mapOf("type", "boolean", "title", "允许切换时间范围"),
                "maxHeight", mapOf("type", "integer", "title", "最大展示高度(px)")),
            mapOf(
                "defaultDateRange", "ALL",
                "showHeader", true,
                "allowDateRangeSwitch", true),
            List.of("app.analytics.view"),
            "app/PortalWidgets/AnalyticsEmbed",
            List.of(ClientType.WEB, ClientType.MOBILE),
            TENANT_ONLY_SCOPES,
            true,
            true,
            true),
        new PortalWidgetDefinition(
            "analytics.widget-slice",
            "1",
            WidgetCategory.ANALYTICS,
            "驾驶舱关键指标切片",
            zhEn("驾驶舱关键指标切片", "Analytics KPI & Chart Slice"),
            "从指定经营分析驾驶舱中精选部分 KPI 或图表卡片嵌入门户，自动遵循服务端数据权限",
            zhEn(
                "从指定经营分析驾驶舱中精选部分 KPI 或图表卡片嵌入门户，自动遵循服务端数据权限",
                "Embeds selected KPI/chart cards from an Analytics Cockpit with Fail-Closed server RBAC"),
            "BarChartOutlined",
            new WidgetLayoutSpec(12, 300, 11),
            new WidgetMobileSpec(true, 11, MobileDisplayMode.COMPACT),
            mapOf(
                "dashboardId", mapOf("type", "string", "title", "来源驾驶舱"),
                "widgetIds", mapOf("type", "array", "title", "精选组件ID列表"),
                "defaultDateRange", mapOf("type", "string", "title", "默认时间范围")),
            mapOf("defaultDateRange", "ALL", "widgetIds", List.of()),
            List.of("app.analytics.view"),
            "app/PortalWidgets/AnalyticsEmbed",
            List.of(ClientType.WEB, ClientType.MOBILE),
            TENANT_ONLY_SCOPES,
            true,
            true,
            true),
        new PortalWidgetDefinition(
            "app.metric-card",
            "1",
            WidgetCategory.ANALYTICS,
            "低代码轻量指标卡",
            zhEn("低代码轻量指标卡", "Lightweight Business KPI Card"),
            "无需先搭建驾驶舱，直接绑定任意已发布表单计算计数/求和/均值与目标进度，点击下钻台账（严格走服务端数据权限）",
            zhEn(
                "无需先搭建驾驶舱，直接绑定任意已发布表单计算计数/求和/均值与目标进度，点击下钻台账（严格走服务端数据权限）",
                "Direct KPI card over any published form (COUNT/SUM/AVG) with target progress bar and RBAC-enforced drill-through"),
            "FundOutlined",
            new WidgetLayoutSpec(6, 160, 12),
            new WidgetMobileSpec(true, 12, MobileDisplayMode.COMPACT),
            mapOf(
                "applicationId", mapOf("type", "string", "title", "所属应用"),
                "pageId", mapOf("type", "string", "title", "已发布表单页面"),
                "aggregation", mapOf("type", "string", "title", "聚合方式(COUNT/SUM/AVG)"),
                "valueFieldId", mapOf("type", "string", "title", "统计数值字段"),
                "prefix", mapOf("type", "string", "title", "数值前缀"),
                "unit", mapOf("type", "string", "title", "数值单位"),
                "targetValue", mapOf("type", "number", "title", "目标值（用于进度条）"),
                "tone", mapOf("type", "string", "title", "主题色板"),
                "presetFilters", mapOf("type", "array", "title", "预设筛选条件")),
            mapOf("aggregation", "COUNT", "tone", "PRIMARY", "presetFilters", List.of()),
            List.of(),
            "app/PortalWidgets/MetricCard",
            List.of(ClientType.WEB, ClientType.MOBILE),
            TENANT_ONLY_SCOPES,
            true,
            true,
            true),

        // === LOWCODE ===
        new PortalWidgetDefinition(
            "app.form-quick-create",
            "1",
            WidgetCategory.LOWCODE,
            "高频单据一键发起",
            zhEn("高频单据一键发起", "Quick Form Launch"),
            "配置常用业务表单（请假、报销、出差、商机、采购等），员工在门户首页直接唤起标准填报抽屉并自动带入当前人信息",
            zhEn(
                "配置常用业务表单（请假、报销、出差、商机、采购等），员工在门户首页直接唤起标准填报抽屉并自动带入当前人信息",
                "One-click launch tiles opening standard published form creation drawers right from the portal"),
            "FormOutlined",
            new WidgetLayoutSpec(12, 180, 13),
            new WidgetMobileSpec(true, 13, MobileDisplayMode.COMPACT),
            mapOf(
                "columns", mapOf("type", "integer", "title", "每行列数(2-6)"),
                "items", mapOf("type", "array", "title", "快捷表单列表")),
            mapOf("columns", 4, "items", List.of()),
            List.of(),
            "app/PortalWidgets/FormQuickCreate",
            List.of(ClientType.WEB, ClientType.MOBILE),
            TENANT_ONLY_SCOPES,
            true,
            true,
            true),
        new PortalWidgetDefinition(
            "app.form-list",
            "1",
            WidgetCategory.LOWCODE,
            "业务表单微列表",
            zhEn("业务表单微列表", "Business Form Micro-List"),
            "免开发嵌入任意已发布低代码表单页面的业务数据列表，支持预设筛选、排序与首页行点击滑出标准详情抽屉",
            zhEn(
                "免开发嵌入任意已发布低代码表单页面的业务数据列表，支持预设筛选、排序与首页行点击滑出标准详情抽屉",
                "Embeds published form records with preset filters, sorting, and inline record detail drawer"),
            "TableOutlined",
            new WidgetLayoutSpec(12, 320, 14),
            new WidgetMobileSpec(true, 14, MobileDisplayMode.FULL),
            mapOf(
                "applicationId", mapOf("type", "string", "title", "所属应用"),
                "pageId", mapOf("type", "string", "title", "已发布表单页面"),
                "displayFieldIds", mapOf("type", "array", "title", "展示字段列表"),
                "limit", mapOf("type", "integer", "title", "展示条数(1-20)"),
                "presetFilters", mapOf("type", "array", "title", "预设筛选条件"),
                "sortField", mapOf("type", "string", "title", "排序字段"),
                "sortDirection", mapOf("type", "string", "title", "排序方向(ASC/DESC)"),
                "enableDetailDrawer", mapOf("type", "boolean", "title", "点击行在首页打开详情抽屉")),
            mapOf(
                "limit", 5,
                "displayFieldIds", List.of(),
                "presetFilters", List.of(),
                "sortDirection", "DESC",
                "enableDetailDrawer", true),
            List.of(),
            "app/PortalWidgets/FormList",
            List.of(ClientType.WEB, ClientType.MOBILE),
            TENANT_ONLY_SCOPES,
            true,
            true,
            true),

        // === CONTENT & LAYOUT ===
        new PortalWidgetDefinition(
            "layout.tabs",
            "1",
            WidgetCategory.CONTENT,
            "多页签聚合容器",
            zhEn("多页签聚合容器", "Tabbed Aggregation Container"),
            "在单个卡片内通过多页签折叠聚合多个表单微列表、驾驶舱切片、审批或日程组件，显著提升首屏信息密度",
            zhEn(
                "在单个卡片内通过多页签折叠聚合多个表单微列表、驾驶舱切片、审批或日程组件，显著提升首屏信息密度",
                "Aggregates multiple widgets (form lists, analytics slices, approvals, agenda) inside one tabbed card"),
            "FolderOpenOutlined",
            new WidgetLayoutSpec(16, 360, 15),
            new WidgetMobileSpec(true, 15, MobileDisplayMode.FULL),
            mapOf("tabs", mapOf("type", "array", "title", "页签子组件列表(最多8个)")),
            mapOf("tabs", List.of()),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            ALL_SCOPES,
            true,
            true,
            true),
        new PortalWidgetDefinition(
            "content.banner-carousel",
            "1",
            WidgetCategory.CONTENT,
            "企业图文轮播横幅",
            zhEn("企业图文轮播横幅", "Enterprise Banner Carousel"),
            "支持上传对象存储封面图、多语言标题、生效有效期与点击跳转的企业文化与活动轮播横幅",
            zhEn(
                "支持上传对象存储封面图、多语言标题、生效有效期与点击跳转的企业文化与活动轮播横幅",
                "Rich image/gradient carousel supporting object-storage covers, schedules, and safe deep-links"),
            "PictureOutlined",
            new WidgetLayoutSpec(24, 210, 16),
            new WidgetMobileSpec(true, 16, MobileDisplayMode.COMPACT),
            mapOf(
                "autoplaySeconds", mapOf("type", "integer", "title", "自动轮播秒数(0为关闭)"),
                "height", mapOf("type", "integer", "title", "横幅高度(px)"),
                "slides", mapOf("type", "array", "title", "轮播内容列表")),
            mapOf("autoplaySeconds", 6, "height", 200, "slides", List.of()),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            ALL_SCOPES,
            true,
            true,
            true),
        new PortalWidgetDefinition(
            "storage.featured-docs",
            "1",
            WidgetCategory.CONTENT,
            "企业制度与常用模板",
            zhEn("企业制度与常用模板", "Policies & Standard Templates"),
            "挂载并分发公司规章制度、报销/合同模板等对象存储文件，支持在门户首页一键在线预览与下载",
            zhEn(
                "挂载并分发公司规章制度、报销/合同模板等对象存储文件，支持在门户首页一键在线预览与下载",
                "Distributes curated policy handbooks and document templates hosted in platform object storage"),
            "FileProtectOutlined",
            new WidgetLayoutSpec(12, 260, 17),
            new WidgetMobileSpec(true, 17, MobileDisplayMode.COMPACT),
            mapOf("items", mapOf("type", "array", "title", "文档文件列表(最多20份)")),
            mapOf("items", List.of()),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            ALL_SCOPES,
            true,
            true,
            true),
        new PortalWidgetDefinition(
            "content.markdown",
            "1",
            WidgetCategory.CONTENT,
            "企业公告 / Markdown 专栏",
            zhEn("企业公告 / Markdown 专栏", "Announcement / Markdown Card"),
            "使用安全 Markdown 编排企业通告、运营指引、值班表或文化宣导",
            zhEn("使用安全 Markdown 编排企业通告、运营指引、值班表或文化宣导", "Renders sanitized localized Markdown announcements, guides, or schedules"),
            "FileTextOutlined",
            new WidgetLayoutSpec(12, 200, 18),
            new WidgetMobileSpec(true, 18, MobileDisplayMode.FULL),
            mapOf(
                "content", mapOf("type", "string", "title", "Markdown 正文"),
                "tone", mapOf("type", "string", "title", "语义色板")),
            mapOf("content", "", "tone", "PRIMARY"),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            ALL_SCOPES,
            true,
            true,
            true),
        new PortalWidgetDefinition(
            "platform.quick-links",
            "1",
            WidgetCategory.CONTENT,
            "快捷链接卡片",
            zhEn("快捷链接卡片", "Quick Link Tiles"),
            "声明式配置站内功能入口或安全外部 HTTPS 制度/文档链接磁贴",
            zhEn("声明式配置站内功能入口或安全外部 HTTPS 制度/文档链接磁贴", "Declarative shortcut tiles to internal routes or safe HTTPS destinations"),
            "LinkOutlined",
            new WidgetLayoutSpec(8, 180, 19),
            new WidgetMobileSpec(true, 19, MobileDisplayMode.COMPACT),
            mapOf("items", mapOf("type", "array", "title", "链接列表")),
            mapOf("items", List.of()),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            ALL_SCOPES,
            true,
            true,
            true),
        new PortalWidgetDefinition(
            "platform.section",
            "1",
            WidgetCategory.CONTENT,
            "门户区块分组标题",
            zhEn("门户区块分组标题", "Section Header Divider"),
            "用于划分门户视觉区域，例如“经营指标”“日常协作”“业务台账”等",
            zhEn("用于划分门户视觉区域，例如“经营指标”“日常协作”“业务台账”等", "Visual section header dividing portal regions cleanly"),
            "BorderHorizontalOutlined",
            new WidgetLayoutSpec(24, 56, 20),
            new WidgetMobileSpec(true, 20, MobileDisplayMode.COMPACT),
            mapOf("tone", mapOf("type", "string", "title", "强调色板")),
            mapOf("tone", "PRIMARY"),
            List.of(),
            null,
            List.of(ClientType.WEB, ClientType.MOBILE),
            ALL_SCOPES,
            true,
            true,
            true),

        // === EXTENSION & GOVERNANCE ===
        new PortalWidgetDefinition(
            "ops.admin-health",
            "1",
            WidgetCategory.EXTENSION,
            "系统运维与风控概览",
            zhEn("系统运维与风控概览", "System Ops & Risk Overview"),
            "面向管理员与运维负责人，聚合定时调度任务状态、近期异常审计日志与运行概览",
            zhEn(
                "面向管理员与运维负责人，聚合定时调度任务状态、近期异常审计日志与运行概览",
                "Admin operations cockpit aggregating scheduler health, recent error audits, and runtime overview"),
            "SafetyCertificateOutlined",
            new WidgetLayoutSpec(12, 260, 21),
            new WidgetMobileSpec(false, 21, MobileDisplayMode.COMPACT),
            mapOf(
                "showScheduler", mapOf("type", "boolean", "title", "展示调度任务摘要"),
                "showErrors", mapOf("type", "boolean", "title", "展示近期异常告警"),
                "showWorkflow", mapOf("type", "boolean", "title", "展示流程运行概览")),
            mapOf("showScheduler", true, "showErrors", true, "showWorkflow", true),
            List.of("portal.manage"),
            null,
            List.of(ClientType.WEB),
            ADMIN_AND_TENANT_SCOPES,
            true,
            false,
            true),
        new PortalWidgetDefinition(
            "extension.trusted-embed",
            "1",
            WidgetCategory.EXTENSION,
            "受控白名单外部嵌入",
            zhEn("受控白名单外部嵌入", "Allowlisted Trusted Embed"),
            "仅允许显式配置 HTTPS 域名白名单并以严格 iframe sandbox 沙箱模式嵌入企业遗留系统或外部 BI 大屏",
            zhEn(
                "仅允许显式配置 HTTPS 域名白名单并以严格 iframe sandbox 沙箱模式嵌入企业遗留系统或外部 BI 大屏",
                "Sandboxed HTTPS-only iframe embed gated by an explicit administrator host allowlist"),
            "GlobalOutlined",
            new WidgetLayoutSpec(12, 360, 22),
            new WidgetMobileSpec(false, 22, MobileDisplayMode.COMPACT),
            mapOf(
                "url", mapOf("type", "string", "title", "目标 HTTPS 地址"),
                "allowedHosts", mapOf("type", "array", "title", "受信任域名白名单"),
                "height", mapOf("type", "integer", "title", "嵌入高度(180-1200px)"),
                "allowForms", mapOf("type", "boolean", "title", "允许表单提交"),
                "allowPopups", mapOf("type", "boolean", "title", "允许新窗口打开")),
            mapOf("allowedHosts", List.of(), "height", 360, "allowForms", false, "allowPopups", true),
            List.of(),
            null,
            List.of(ClientType.WEB),
            ALL_SCOPES,
            true,
            true,
            true));
  }

  private static Map<String, Object> mapOf(final Object... pairs) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i + 1 < pairs.length; i += 2) {
      map.put(String.valueOf(pairs[i]), pairs[i + 1]);
    }
    return Map.copyOf(map);
  }
}
