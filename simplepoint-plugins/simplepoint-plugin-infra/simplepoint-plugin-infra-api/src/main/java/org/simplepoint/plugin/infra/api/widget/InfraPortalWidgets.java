package org.simplepoint.plugin.infra.api.widget;

import io.swagger.v3.oas.annotations.media.Schema;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.declarative.PortalWidget;
import org.simplepoint.plugin.portal.api.declarative.PortalWidgetSpec;
import org.springframework.core.annotation.Order;

/**
 * Declarative {@code @PortalWidget} specifications for the 4 {@code SYSTEM}-scope infrastructure
 * monitoring portal cards, automatically registered via {@code AnnotatedPortalWidgetContributor}
 * and global {@code JsonSchemaGenerator}.
 */
public final class InfraPortalWidgets {

  private InfraPortalWidgets() {}

  /** Config DTO for {@code infra.service-health}. */
  public static class ServiceHealthConfig {
    @Order(0)
    @Schema(title = "展示最多服务数", defaultValue = "6", minimum = "1", maximum = "20")
    public int maxItems = 6;

    @Order(1)
    @Schema(title = "仅展示异常或降级服务", defaultValue = "false")
    public boolean onlyUnhealthy = false;
  }

  /** Live cluster service & instance health summary widget. */
  @PortalWidget(
      type = "infra.service-health",
      category = WidgetCategory.INFRASTRUCTURE,
      title = "服务实例健康总览",
      titleEn = "Service Health Overview",
      description = "展示注册中心各微服务健康实例占比与异常告警状态",
      descriptionEn = "Shows live service instance availability and degraded service alerts",
      icon = "CloudServerOutlined",
      order = 40,
      defaultSpan = 12,
      defaultMinHeight = 240,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      defaultRefreshIntervalSeconds = 30,
      scopes = {"SYSTEM"},
      clients = {ClientType.WEB},
      requiredAuthorities = {"infra.services.view"},
      dataEndpoint = "/auditing/infra/snapshot",
      configClass = ServiceHealthConfig.class)
  public static final class ServiceHealthWidget implements PortalWidgetSpec<ServiceHealthConfig> {}

  /** Config DTO for {@code infra.service-routes}. */
  public static class ServiceRoutesConfig {
    @Order(0)
    @Schema(title = "展示 RPC 调用统计", defaultValue = "true")
    public boolean showRpcMetrics = true;
  }

  /** Three-layer service-held routes & RPC throughput summary widget. */
  @PortalWidget(
      type = "infra.service-routes",
      category = WidgetCategory.INFRASTRUCTURE,
      title = "服务路由与 RPC 概览",
      titleEn = "Service Routes & RPC Overview",
      description = "展示 RPC 能力路由、HTTP 模块路由、网关转发路由统计及调用失败告警",
      descriptionEn = "Shows RPC, HTTP, and Gateway route inventory plus RPC error counters",
      icon = "BranchesOutlined",
      order = 41,
      defaultSpan = 12,
      defaultMinHeight = 240,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      defaultRefreshIntervalSeconds = 30,
      scopes = {"SYSTEM"},
      clients = {ClientType.WEB},
      requiredAuthorities = {"infra.routes.view"},
      dataEndpoint = "/auditing/infra/snapshot",
      configClass = ServiceRoutesConfig.class)
  public static final class ServiceRoutesWidget implements PortalWidgetSpec<ServiceRoutesConfig> {}

  /** Config DTO for {@code infra.mq-overview}. */
  public static class MqOverviewConfig {
    @Order(0)
    @Schema(title = "展示事件台账统计", defaultValue = "true")
    public boolean showEventLedger = true;
  }

  /** Message queue backlog & durable Outbox/Inbox dead-letter overview widget. */
  @PortalWidget(
      type = "infra.mq-overview",
      category = WidgetCategory.INFRASTRUCTURE,
      title = "消息队列与事件积压",
      titleEn = "MQ & Event Backlog",
      description = "展示消息队列连接/堆积概况及平台事务事件 Outbox/Inbox 死信与隔离数量",
      descriptionEn = "Displays broker queue backlog and durable Outbox/Inbox dead-letter counts",
      icon = "ClusterOutlined",
      order = 42,
      defaultSpan = 12,
      defaultMinHeight = 240,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      defaultRefreshIntervalSeconds = 30,
      scopes = {"SYSTEM"},
      clients = {ClientType.WEB},
      requiredAuthorities = {"infra.mq.view"},
      dataEndpoint = "/auditing/infra/snapshot",
      configClass = MqOverviewConfig.class)
  public static final class MqOverviewWidget implements PortalWidgetSpec<MqOverviewConfig> {}

  /** Config DTO for {@code infra.config-changes}. */
  public static class ConfigChangesConfig {
    @Order(0)
    @Schema(title = "最多展示变更条数", defaultValue = "5", minimum = "1", maximum = "20")
    public int maxItems = 5;
  }

  /** Recent configuration center changes & rollback feed widget. */
  @PortalWidget(
      type = "infra.config-changes",
      category = WidgetCategory.INFRASTRUCTURE,
      title = "配置中心近期变更",
      titleEn = "Recent Config Changes",
      description = "展示配置中心近期发布、回滚与删除审计记录",
      descriptionEn = "Displays recent configuration center publications, rollbacks, and edits",
      icon = "SlidersOutlined",
      order = 43,
      defaultSpan = 12,
      defaultMinHeight = 240,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      defaultRefreshIntervalSeconds = 60,
      scopes = {"SYSTEM"},
      clients = {ClientType.WEB},
      requiredAuthorities = {"infra.config.view"},
      dataEndpoint = "/auditing/infra/snapshot",
      configClass = ConfigChangesConfig.class)
  public static final class ConfigChangesWidget implements PortalWidgetSpec<ConfigChangesConfig> {}
}
