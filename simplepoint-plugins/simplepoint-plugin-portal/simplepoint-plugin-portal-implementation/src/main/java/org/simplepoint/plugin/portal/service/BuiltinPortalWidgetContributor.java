package org.simplepoint.plugin.portal.service;

import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.MAX_TABS;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.badConfig;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.stringValue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.declarative.AnnotatedPortalWidgetContributor;
import org.simplepoint.plugin.portal.api.declarative.ModulePortalWidgets;
import org.simplepoint.plugin.portal.service.widget.AnalyticsAndLowcodeWidgets;
import org.simplepoint.plugin.portal.service.widget.CollaborationWidgets;
import org.simplepoint.plugin.portal.service.widget.ContentAndLayoutWidgets;
import org.simplepoint.plugin.portal.service.widget.GovernanceWidgets;
import org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Registers all declarative platform built-in portal widgets (30 total across collaboration,
 * analytics, low-code forms, content/layout, governance, and infrastructure summaries) through
 * {@link AnnotatedPortalWidgetContributor} backed by the platform's global
 * {@link JsonSchemaGenerator}.
 */
@Component
@ModulePortalWidgets({
  CollaborationWidgets.WelcomeWidget.class,
  CollaborationWidgets.ApprovalCenterWidget.class,
  CollaborationWidgets.PersonalOverviewWidget.class,
  CollaborationWidgets.AttendanceQuickPunchWidget.class,
  CollaborationWidgets.ScheduleAgendaWidget.class,
  CollaborationWidgets.TeamDirectoryWidget.class,
  CollaborationWidgets.AiAssistantEntryWidget.class,
  CollaborationWidgets.QuickAppsWidget.class,
  CollaborationWidgets.NotificationsWidget.class,
  CollaborationWidgets.LocalContextWidget.class,
  AnalyticsAndLowcodeWidgets.AnalyticsDashboardWidget.class,
  AnalyticsAndLowcodeWidgets.AnalyticsWidgetSliceWidget.class,
  AnalyticsAndLowcodeWidgets.MetricCardWidget.class,
  AnalyticsAndLowcodeWidgets.FormQuickCreateWidget.class,
  AnalyticsAndLowcodeWidgets.FormListWidget.class,
  ContentAndLayoutWidgets.TabContainerWidget.class,
  ContentAndLayoutWidgets.BannerCarouselWidget.class,
  ContentAndLayoutWidgets.FeaturedDocsWidget.class,
  ContentAndLayoutWidgets.MarkdownWidget.class,
  ContentAndLayoutWidgets.QuickLinksWidget.class,
  ContentAndLayoutWidgets.SectionWidget.class,
  GovernanceWidgets.OpsAdminHealthWidget.class,
  GovernanceWidgets.TrustedEmbedWidget.class,
  GovernanceWidgets.SchedulerJobSummaryWidget.class,
  GovernanceWidgets.AuditingErrorAlertsWidget.class,
  GovernanceWidgets.MailDeliveryOverviewWidget.class,
  GovernanceWidgets.AiQuotaUsageWidget.class,
  GovernanceWidgets.DnaHealthSummaryWidget.class,
  GovernanceWidgets.PluginsStatusSummaryWidget.class,
  GovernanceWidgets.StorageQuotaSummaryWidget.class
})
public class BuiltinPortalWidgetContributor extends AnnotatedPortalWidgetContributor {

  /** Creates a standalone built-in widget contributor (used in unit tests without Spring). */
  public BuiltinPortalWidgetContributor() {
    super();
  }

  /**
   * Creates the Spring-managed built-in widget contributor wired to the global
   * {@link JsonSchemaGenerator} when available.
   */
  @Autowired
  public BuiltinPortalWidgetContributor(
      final ObjectProvider<JsonSchemaGenerator> schemaGeneratorProvider,
      final ObjectProvider<ObjectMapper> objectMapperProvider) {
    super(
        schemaGeneratorProvider == null ? null : schemaGeneratorProvider.getIfAvailable(),
        objectMapperProvider == null ? null : objectMapperProvider.getIfAvailable());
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
    if ("layout.tabs".equals(widgetType)) {
      validateTabContainer(safeConfig, insideTab);
      return;
    }
    validateChildConfig(widgetType, safeConfig);
  }

  @Override
  public void validateDraftSecurity(final PortalWidgetInstance instance) {
    if (instance == null || instance.widgetType() == null) {
      return;
    }
    if ("layout.tabs".equals(instance.widgetType())) {
      validateTabContainerDraftSecurity(instance.config());
      return;
    }
    super.validateDraftSecurity(instance);
  }

  private void validateTabContainer(final Map<String, Object> config, final boolean insideTab) {
    if (insideTab) {
      throw badConfig(
          "PORTAL_TABS_NESTING_FORBIDDEN",
          "portal.error.tabsNestingForbidden",
          "多页签容器不支持嵌套多页签容器");
    }
    Object rawTabs = config == null ? null : config.get("tabs");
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
      Map<String, Object> childConfig = extractChildConfig(tab.get("config"));
      validateChildConfig(childType, childConfig);
    }
  }

  private void validateTabContainerDraftSecurity(final Map<String, Object> config) {
    Object rawTabs = config == null ? null : config.get("tabs");
    if (!(rawTabs instanceof List<?> list)) {
      return;
    }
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
        if (childType != null) {
          validateChildDraftSecurity(childType, extractChildConfig(tab.get("config")));
        }
      }
    }
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> extractChildConfig(final Object raw) {
    if (raw instanceof Map<?, ?> map) {
      return (Map<String, Object>) map;
    }
    return Map.of();
  }

  /** Delegates to {@link PortalWidgetValidationSupport#validateSafeMarkdownText(String)}. */
  static void validateSafeMarkdownText(final String markdown) {
    PortalWidgetValidationSupport.validateSafeMarkdownText(markdown);
  }

  /** Delegates to {@link PortalWidgetValidationSupport#isSafeUrl(String)}. */
  static boolean isSafeUrl(final String url) {
    return PortalWidgetValidationSupport.isSafeUrl(url);
  }
}
