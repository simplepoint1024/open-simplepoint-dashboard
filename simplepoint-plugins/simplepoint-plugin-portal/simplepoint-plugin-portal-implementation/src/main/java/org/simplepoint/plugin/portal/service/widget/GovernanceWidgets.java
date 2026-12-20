package org.simplepoint.plugin.portal.service.widget;

import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.stringValue;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.validateBoundedInt;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.validateTrustedEmbedConfig;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.simplepoint.plugin.portal.api.PortalModels.AuthorityMatch;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.declarative.PortalWidget;
import org.simplepoint.plugin.portal.api.declarative.PortalWidgetSpec;
import org.springframework.core.annotation.Order;

/**
 * Declarative {@link PortalWidget} specifications for cross-module governance, operations,
 * infrastructure summaries, and trusted external embeds.
 */
public final class GovernanceWidgets {

  private GovernanceWidgets() {}

  /** Config DTO for {@code ops.admin-health}. */
  public static class OpsAdminHealthConfig {
    @Order(0)
    @Schema(title = "展示调度任务摘要")
    public boolean showScheduler = true;

    @Order(1)
    @Schema(title = "展示近期异常告警")
    public boolean showErrors = true;

    @Order(2)
    @Schema(title = "展示流程运行概览")
    public boolean showWorkflow = true;
  }

  /** Declarative spec for {@code ops.admin-health}. */
  @PortalWidget(
      type = "ops.admin-health",
      category = WidgetCategory.GOVERNANCE,
      title = "系统运维与风控概览",
      titleEn = "System Ops & Risk Overview",
      description = "面向管理员与运维负责人，聚合定时调度任务状态、近期异常审计日志与运行概览",
      descriptionEn =
          "Admin operations cockpit aggregating scheduler health, recent error audits, and runtime overview",
      icon = "SafetyCertificateOutlined",
      order = 21,
      defaultSpan = 12,
      defaultMinHeight = 260,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      defaultRefreshIntervalSeconds = 60,
      scopes = {"SYSTEM", "PLATFORM", "TENANT"},
      clients = {ClientType.WEB},
      requiredAuthorities = {
        "portal.manage",
        "portal.manage.view",
        "error.logs.view",
        "scheduler.jobs.view"
      },
      authorityMatch = AuthorityMatch.ANY,
      configClass = OpsAdminHealthConfig.class)
  public static final class OpsAdminHealthWidget implements PortalWidgetSpec<OpsAdminHealthConfig> {}

  /** Config DTO for {@code extension.trusted-embed}. */
  public static class TrustedEmbedConfig {
    @Order(0)
    @Schema(title = "目标 HTTPS 地址")
    public String url;

    @Order(1)
    @Schema(title = "受信任域名白名单")
    public List<String> allowedHosts = List.of();

    @Order(2)
    @Schema(title = "嵌入高度(180-1200px)", minimum = "180", maximum = "1200")
    public int height = 360;

    @Order(3)
    @Schema(title = "允许表单提交")
    public boolean allowForms = false;

    @Order(4)
    @Schema(title = "允许新窗口打开")
    public boolean allowPopups = true;
  }

  /** Declarative spec for {@code extension.trusted-embed}. */
  @PortalWidget(
      type = "extension.trusted-embed",
      category = WidgetCategory.EXTENSION,
      title = "受控白名单外部嵌入",
      titleEn = "Allowlisted Trusted Embed",
      description = "仅允许显式配置 HTTPS 域名白名单并以严格 iframe sandbox 沙箱模式嵌入企业遗留系统或外部 BI 大屏",
      descriptionEn =
          "Sandboxed HTTPS-only iframe embed gated by an explicit administrator host allowlist",
      icon = "GlobalOutlined",
      order = 22,
      defaultSpan = 12,
      defaultMinHeight = 360,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = true,
      scopes = {"SYSTEM", "PLATFORM", "TENANT", "PERSONAL"},
      clients = {ClientType.WEB},
      configClass = TrustedEmbedConfig.class)
  public static final class TrustedEmbedWidget implements PortalWidgetSpec<TrustedEmbedConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final TrustedEmbedConfig config) {
      validateTrustedEmbedConfig(instance.config());
    }

    @Override
    public void validateDraftSecurity(
        final PortalWidgetInstance instance, final TrustedEmbedConfig config) {
      if (stringValue(instance.config().get("url")) != null) {
        validateTrustedEmbedConfig(instance.config());
      }
    }
  }

  /** Shared bounded list-size config DTO for cross-module operational summary widgets. */
  public static class OperationalListConfig {
    @Order(0)
    @Schema(title = "展示条数(1-20)", minimum = "1", maximum = "20")
    public int limit = 6;

    @Order(1)
    @Schema(title = "仅展示异常或告警项")
    public boolean alertsOnly = false;
  }

  /** Declarative spec for {@code scheduler.job-summary}. */
  @PortalWidget(
      type = "scheduler.job-summary",
      category = WidgetCategory.GOVERNANCE,
      title = "定时调度任务概览",
      titleEn = "Scheduler Jobs Summary",
      description = "汇总定时调度任务的启用、暂停、最近失败状态，支持一键钻取至调度中心",
      descriptionEn = "Summarizes active, paused, and failed scheduled jobs with direct drill-down",
      icon = "FieldTimeOutlined",
      order = 30,
      defaultSpan = 12,
      defaultMinHeight = 260,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      defaultRefreshIntervalSeconds = 60,
      scopes = {"SYSTEM", "TENANT"},
      clients = {ClientType.WEB},
      requiredAuthorities = {"scheduler.jobs.view", "scheduler.executions.view"},
      authorityMatch = AuthorityMatch.ANY,
      dataEndpoint = "/scheduler/jobs",
      configClass = OperationalListConfig.class)
  public static final class SchedulerJobSummaryWidget
      implements PortalWidgetSpec<OperationalListConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final OperationalListConfig config) {
      validateBoundedInt(
          instance.config().get("limit"),
          1,
          20,
          "PORTAL_WIDGET_INVALID_LIMIT",
          "portal.error.widgetInvalidLimit",
          "组件展示条数须在 1 到 20 之间");
    }
  }

  /** Declarative spec for {@code auditing.error-alerts}. */
  @PortalWidget(
      type = "auditing.error-alerts",
      category = WidgetCategory.GOVERNANCE,
      title = "异常审计日志告警",
      titleEn = "Error Audit Alerts",
      description = "实时聚合系统近期异常与错误日志，按级别高亮并支持快速定位异常明细",
      descriptionEn = "Surfaces recent system error logs with severity tags and quick inspection",
      icon = "AlertOutlined",
      order = 31,
      defaultSpan = 12,
      defaultMinHeight = 260,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      defaultRefreshIntervalSeconds = 60,
      scopes = {"SYSTEM"},
      clients = {ClientType.WEB},
      requiredAuthorities = {"error.logs.view"},
      authorityMatch = AuthorityMatch.ALL,
      dataEndpoint = "/auditing/logging/error-logs",
      configClass = OperationalListConfig.class)
  public static final class AuditingErrorAlertsWidget
      implements PortalWidgetSpec<OperationalListConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final OperationalListConfig config) {
      validateBoundedInt(
          instance.config().get("limit"),
          1,
          20,
          "PORTAL_WIDGET_INVALID_LIMIT",
          "portal.error.widgetInvalidLimit",
          "组件展示条数须在 1 到 20 之间");
    }
  }

  /** Declarative spec for {@code mail.delivery-overview}. */
  @PortalWidget(
      type = "mail.delivery-overview",
      category = WidgetCategory.GOVERNANCE,
      title = "邮件投递与失败概览",
      titleEn = "Mail Delivery Overview",
      description = "展示近期系统/业务邮件发送成功率、待发送与失败投递记录",
      descriptionEn = "Tracks recent email delivery counts, failures, and pending dispatches",
      icon = "MailOutlined",
      order = 32,
      defaultSpan = 12,
      defaultMinHeight = 240,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      defaultRefreshIntervalSeconds = 120,
      scopes = {"SYSTEM", "PLATFORM", "TENANT"},
      clients = {ClientType.WEB},
      requiredAuthorities = {"mail.messages.view", "mail.accounts.view"},
      authorityMatch = AuthorityMatch.ANY,
      dataEndpoint = "/common/mail/messages",
      configClass = OperationalListConfig.class)
  public static final class MailDeliveryOverviewWidget
      implements PortalWidgetSpec<OperationalListConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final OperationalListConfig config) {
      validateBoundedInt(
          instance.config().get("limit"),
          1,
          20,
          "PORTAL_WIDGET_INVALID_LIMIT",
          "portal.error.widgetInvalidLimit",
          "组件展示条数须在 1 到 20 之间");
    }
  }

  /** Config DTO for {@code ai.quota-usage}. */
  public static class AiQuotaUsageConfig {
    @Order(0)
    @Schema(title = "展示模型/配额条数(1-20)", minimum = "1", maximum = "20")
    public int limit = 6;

    @Order(1)
    @Schema(title = "显示最近调用趋势摘要")
    public boolean showRecentInvocations = true;
  }

  /** Declarative spec for {@code ai.quota-usage}. */
  @PortalWidget(
      type = "ai.quota-usage",
      category = WidgetCategory.GOVERNANCE,
      title = "AI 配额与调用消耗",
      titleEn = "AI Quota & Usage",
      description = "汇总当前工作空间的 AI Token 配额使用率、调用次数与计费状态",
      descriptionEn = "Monitors workspace AI token quota consumption, invocation volume, and billing",
      icon = "ThunderboltOutlined",
      order = 33,
      defaultSpan = 12,
      defaultMinHeight = 240,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      defaultRefreshIntervalSeconds = 120,
      scopes = {"SYSTEM", "TENANT"},
      clients = {ClientType.WEB},
      requiredAuthorities = {
        "ai.workbench.quotas.view",
        "ai.workbench.invocations.view",
        "ai.workbench.billing.view"
      },
      authorityMatch = AuthorityMatch.ANY,
      dataEndpoint = "/ai/workbench/billing/quotas",
      configClass = AiQuotaUsageConfig.class)
  public static final class AiQuotaUsageWidget implements PortalWidgetSpec<AiQuotaUsageConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final AiQuotaUsageConfig config) {
      validateBoundedInt(
          instance.config().get("limit"),
          1,
          20,
          "PORTAL_WIDGET_INVALID_LIMIT",
          "portal.error.widgetInvalidLimit",
          "组件展示条数须在 1 到 20 之间");
    }
  }

  /** Declarative spec for {@code dna.health-summary}. */
  @PortalWidget(
      type = "dna.health-summary",
      category = WidgetCategory.INFRASTRUCTURE,
      title = "DNA 数据源健康监控",
      titleEn = "DNA Data Source Health",
      description = "实时监控全部已注册 JDBC 数据源的连接池健康状态、延迟与异常告警",
      descriptionEn = "Monitors registered JDBC data source connectivity, latency, and health status",
      icon = "DatabaseOutlined",
      order = 34,
      defaultSpan = 12,
      defaultMinHeight = 260,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      defaultRefreshIntervalSeconds = 60,
      scopes = {"SYSTEM"},
      clients = {ClientType.WEB},
      requiredAuthorities = {"dna.health.view", "dna.data-sources.view"},
      authorityMatch = AuthorityMatch.ANY,
      dataEndpoint = "/dna/platform/dna/data-sources/health",
      configClass = OperationalListConfig.class)
  public static final class DnaHealthSummaryWidget
      implements PortalWidgetSpec<OperationalListConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final OperationalListConfig config) {
      validateBoundedInt(
          instance.config().get("limit"),
          1,
          20,
          "PORTAL_WIDGET_INVALID_LIMIT",
          "portal.error.widgetInvalidLimit",
          "组件展示条数须在 1 到 20 之间");
    }
  }

  /** Declarative spec for {@code plugins.status-summary}. */
  @PortalWidget(
      type = "plugins.status-summary",
      category = WidgetCategory.GOVERNANCE,
      title = "插件生态运行状态",
      titleEn = "Plugin Ecosystem Status",
      description = "展示当前平台或租户已安装/已启用的插件数量、分层分布与异常状态",
      descriptionEn = "Summarizes installed and active plugins across tiers in the current scope",
      icon = "ApiOutlined",
      order = 35,
      defaultSpan = 12,
      defaultMinHeight = 240,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      defaultRefreshIntervalSeconds = 120,
      scopes = {"SYSTEM", "PLATFORM", "TENANT"},
      clients = {ClientType.WEB},
      requiredAuthorities = {"plugins.platform.view", "plugins.tenant.view"},
      authorityMatch = AuthorityMatch.ANY,
      dataEndpoint = "/common/plugins/platform/catalog",
      configClass = OperationalListConfig.class)
  public static final class PluginsStatusSummaryWidget
      implements PortalWidgetSpec<OperationalListConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final OperationalListConfig config) {
      validateBoundedInt(
          instance.config().get("limit"),
          1,
          20,
          "PORTAL_WIDGET_INVALID_LIMIT",
          "portal.error.widgetInvalidLimit",
          "组件展示条数须在 1 到 20 之间");
    }
  }

  /** Config DTO for {@code storage.quota-summary}. */
  public static class StorageQuotaSummaryConfig {
    @Order(0)
    @Schema(title = "展示对象/配额条数(1-20)", minimum = "1", maximum = "20")
    public int limit = 6;

    @Order(1)
    @Schema(title = "显示最近上传对象")
    public boolean showRecentObjects = true;
  }

  /** Declarative spec for {@code storage.quota-summary}. */
  @PortalWidget(
      type = "storage.quota-summary",
      category = WidgetCategory.GOVERNANCE,
      title = "对象存储容量与配额",
      titleEn = "Object Storage Quota & Usage",
      description = "展示当前工作空间对象存储已用容量、配额水位与近期存储对象概览",
      descriptionEn = "Displays object storage capacity usage, quota threshold, and recent objects",
      icon = "CloudServerOutlined",
      order = 36,
      defaultSpan = 12,
      defaultMinHeight = 240,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      defaultRefreshIntervalSeconds = 120,
      scopes = {"SYSTEM", "PLATFORM", "TENANT"},
      clients = {ClientType.WEB},
      requiredAuthorities = {
        "storage.quotas.manage",
        "storage.quotas.view",
        "storage.objects.view",
        "storage.system.view"
      },
      authorityMatch = AuthorityMatch.ANY,
      dataEndpoint = "/common/object-storage",
      configClass = StorageQuotaSummaryConfig.class)
  public static final class StorageQuotaSummaryWidget
      implements PortalWidgetSpec<StorageQuotaSummaryConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final StorageQuotaSummaryConfig config) {
      validateBoundedInt(
          instance.config().get("limit"),
          1,
          20,
          "PORTAL_WIDGET_INVALID_LIMIT",
          "portal.error.widgetInvalidLimit",
          "组件展示条数须在 1 到 20 之间");
    }
  }
}
