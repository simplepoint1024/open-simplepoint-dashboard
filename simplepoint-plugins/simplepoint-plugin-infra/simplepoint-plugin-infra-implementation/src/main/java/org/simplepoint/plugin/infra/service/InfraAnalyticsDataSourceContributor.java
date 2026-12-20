package org.simplepoint.plugin.infra.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsFieldOption;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsTargetPage;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.BreakdownBucket;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DateRangePreset;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetKind;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetSpec;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.spi.AnalyticsDataSourceContributor;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraMonitoringSnapshot;
import org.simplepoint.plugin.infra.service.InfraActorAccess.ActorScope;
import org.springframework.stereotype.Component;

/**
 * Built-in {@code SYSTEM}-scope {@link AnalyticsDataSourceContributor} backing the unified System
 * Operations &amp; Service Monitoring Cockpit (service health, 3-layer route metrics, MQ &amp;
 * durable event backlog). Config center intentionally stays as a governance table + portal card
 * rather than a standalone cockpit.
 */
@Component
public class InfraAnalyticsDataSourceContributor implements AnalyticsDataSourceContributor {

  public static final String MODULE_ID = "com.simplepoint.infra";
  public static final String PAGE_SERVICE_AVAILABILITY = "infra.service_availability";
  public static final String PAGE_ROUTE_DISTRIBUTION = "infra.route_distribution";
  public static final String PAGE_EVENT_BACKLOG = "infra.event_backlog";
  public static final String PAGE_MQ_OVERVIEW = "infra.mq_overview";

  private final InfraMonitoringSnapshotPortImpl snapshotPort;
  private final InfraActorAccess actorAccess;

  /** Creates the system monitoring analytics data source contributor. */
  public InfraAnalyticsDataSourceContributor(
      final InfraMonitoringSnapshotPortImpl snapshotPort, final InfraActorAccess actorAccess) {
    this.snapshotPort = snapshotPort;
    this.actorAccess = actorAccess;
  }

  @Override
  public String pluginId() {
    return MODULE_ID;
  }

  @Override
  public String displayName() {
    return "系统运维与服务监控（内置数据源）";
  }

  @Override
  public Set<String> supportedScopes() {
    return Set.of(AuthorizationScopeType.SYSTEM.name());
  }

  @Override
  public boolean requiresTenantPluginActivation() {
    return false;
  }

  @Override
  public List<AnalyticsTargetPage> listTargets(
      final String tenantId, final String resolvedDisplayName) {
    ActorScope actor = actorAccess.currentActorOrNull();
    if (actor == null || actor.scopeType() != AuthorizationScopeType.SYSTEM) {
      return List.of();
    }
    String appId = "plugin:" + MODULE_ID;
    String appName =
        resolvedDisplayName == null || resolvedDisplayName.isBlank()
            ? displayName()
            : resolvedDisplayName;
    List<AnalyticsTargetPage> targets = new java.util.ArrayList<>();
    if (actorAccess.hasAuthority(actor, "infra.services.view")) {
      targets.add(
          new AnalyticsTargetPage(
              appId,
              appName,
              PAGE_SERVICE_AVAILABILITY,
              "服务实例健康状态",
              PAGE_SERVICE_AVAILABILITY,
              "服务实例健康状态",
              List.of(
                  numericField("healthyInstances", "健康实例数"),
                  numericField("totalInstances", "总实例数"),
                  groupField("serviceId", "服务名称"))));
    }
    if (actorAccess.hasAuthority(actor, "infra.routes.view")) {
      targets.add(
          new AnalyticsTargetPage(
              appId,
              appName,
              PAGE_ROUTE_DISTRIBUTION,
              "服务路由与 RPC 统计",
              PAGE_ROUTE_DISTRIBUTION,
              "服务路由与 RPC 统计",
              List.of(
                  numericField("rpcTotalCalls", "RPC 调用总数"),
                  numericField("rpcFailedCalls", "RPC 失败次数"),
                  groupField("routeLayer", "路由层级"))));
    }
    if (actorAccess.hasAuthority(actor, "infra.mq.view")) {
      targets.add(
          new AnalyticsTargetPage(
              appId,
              appName,
              PAGE_EVENT_BACKLOG,
              "平台事件积压与死信",
              PAGE_EVENT_BACKLOG,
              "平台事件积压与死信",
              List.of(
                  numericField("deadCount", "死信事件数"),
                  numericField("pendingCount", "待处理事件数"),
                  groupField("bucket", "事件分类"))));
      targets.add(
          new AnalyticsTargetPage(
              appId,
              appName,
              PAGE_MQ_OVERVIEW,
              "消息队列堆积概况",
              PAGE_MQ_OVERVIEW,
              "消息队列堆积概况",
              List.of(
                  numericField("messagesReady", "就绪消息数"),
                  numericField("messagesUnacked", "未确认消息数"),
                  groupField("metric", "队列指标"))));
    }
    return targets;
  }

  @Override
  public WidgetResult evaluate(
      final String tenantId,
      final String resolvedDisplayName,
      final WidgetSpec spec,
      final @Nullable DateRangePreset dateRange) {
    ActorScope actor = actorAccess.currentActorOrNull();
    if (actor == null || actor.scopeType() != AuthorizationScopeType.SYSTEM) {
      return denied(spec, resolvedDisplayName, "ACCESS_DENIED");
    }
    String requiredAuthority =
        switch (spec.pageId()) {
          case PAGE_SERVICE_AVAILABILITY -> "infra.services.view";
          case PAGE_ROUTE_DISTRIBUTION -> "infra.routes.view";
          case PAGE_EVENT_BACKLOG, PAGE_MQ_OVERVIEW -> "infra.mq.view";
          default -> null;
        };
    if (requiredAuthority == null || !actorAccess.hasAuthority(actor, requiredAuthority)) {
      return denied(spec, resolvedDisplayName, "ACCESS_DENIED");
    }
    InfraMonitoringSnapshot snapshot = snapshotPort.collectSnapshotInternal();
    String appName =
        resolvedDisplayName == null || resolvedDisplayName.isBlank()
            ? displayName()
            : resolvedDisplayName;
    return switch (spec.pageId()) {
      case PAGE_SERVICE_AVAILABILITY -> evaluateServices(spec, appName, snapshot);
      case PAGE_ROUTE_DISTRIBUTION -> evaluateRoutes(spec, appName, snapshot);
      case PAGE_EVENT_BACKLOG -> evaluateEvents(spec, appName, snapshot);
      case PAGE_MQ_OVERVIEW -> evaluateMq(spec, appName, snapshot);
      default -> denied(spec, appName, "UNSUPPORTED_TARGET");
    };
  }

  private WidgetResult evaluateServices(
      final WidgetSpec spec, final String appName, final InfraMonitoringSnapshot snapshot) {
    List<BreakdownBucket> buckets =
        spec.kind() == WidgetKind.BREAKDOWN
            ? snapshot.services().stream()
                .map(
                    svc ->
                        bucket(svc.serviceId(), svc.serviceId(), svc.totalInstances(), svc.healthyInstances()))
                .toList()
            : List.of();
    long metric =
        "totalInstances".equals(spec.metricFieldId())
            ? snapshot.totalInstances()
            : snapshot.healthyInstances();
    return result(
        spec, appName, "服务实例健康状态", snapshot.totalInstances(), BigDecimal.valueOf(metric), buckets);
  }

  private WidgetResult evaluateRoutes(
      final WidgetSpec spec, final String appName, final InfraMonitoringSnapshot snapshot) {
    List<BreakdownBucket> buckets =
        spec.kind() == WidgetKind.BREAKDOWN
            ? List.of(
                bucket("RPC", "RPC 能力路由", snapshot.rpcRouteCount(), snapshot.rpcRouteCount()),
                bucket("HTTP", "HTTP 模块路由", snapshot.httpRouteCount(), snapshot.httpRouteCount()),
                bucket("GATEWAY", "网关转发路由", snapshot.gatewayRouteCount(), snapshot.gatewayRouteCount()))
            : List.of();
    long value =
        "rpcFailedCalls".equals(spec.metricFieldId())
            ? snapshot.rpcFailedCalls()
            : "rpcTotalCalls".equals(spec.metricFieldId())
                ? snapshot.rpcTotalCalls()
                : snapshot.rpcRouteCount() + snapshot.httpRouteCount() + snapshot.gatewayRouteCount();
    return result(
        spec,
        appName,
        "服务路由与 RPC 统计",
        snapshot.rpcRouteCount() + snapshot.httpRouteCount() + snapshot.gatewayRouteCount(),
        BigDecimal.valueOf(value),
        buckets);
  }

  private WidgetResult evaluateEvents(
      final WidgetSpec spec, final String appName, final InfraMonitoringSnapshot snapshot) {
    var ledger = snapshot.eventLedger();
    long dead = ledger.outboxDead() + ledger.inboxDead();
    long pending = ledger.outboxPending() + ledger.inboxPending();
    List<BreakdownBucket> buckets =
        spec.kind() == WidgetKind.BREAKDOWN
            ? List.of(
                bucket("outboxPending", "Outbox 待发", ledger.outboxPending(), ledger.outboxPending()),
                bucket("outboxDead", "Outbox 死信", ledger.outboxDead(), ledger.outboxDead()),
                bucket("inboxPending", "Inbox 待收", ledger.inboxPending(), ledger.inboxPending()),
                bucket("inboxDead", "Inbox 死信", ledger.inboxDead(), ledger.inboxDead()),
                bucket("quarantine", "毒消息隔离", ledger.quarantineCount(), ledger.quarantineCount()))
            : List.of();
    long metric = "pendingCount".equals(spec.metricFieldId()) ? pending : dead;
    return result(
        spec, appName, "平台事件积压与死信", pending + dead + ledger.quarantineCount(), BigDecimal.valueOf(metric), buckets);
  }

  private WidgetResult evaluateMq(
      final WidgetSpec spec, final String appName, final InfraMonitoringSnapshot snapshot) {
    var broker = snapshot.brokerOverview();
    List<BreakdownBucket> buckets =
        spec.kind() == WidgetKind.BREAKDOWN
            ? List.of(
                bucket("ready", "就绪消息", broker.messagesReady(), broker.messagesReady()),
                bucket("unacked", "未确认消息", broker.messagesUnacknowledged(), broker.messagesUnacknowledged()),
                bucket("queues", "队列数量", broker.queueCount(), broker.queueCount()),
                bucket("consumers", "活跃消费者", broker.consumerCount(), broker.consumerCount()))
            : List.of();
    long metric =
        "messagesUnacked".equals(spec.metricFieldId())
            ? broker.messagesUnacknowledged()
            : broker.messagesReady();
    return result(
        spec,
        appName,
        "消息队列堆积概况",
        broker.messagesReady() + broker.messagesUnacknowledged(),
        BigDecimal.valueOf(metric),
        buckets);
  }

  private static WidgetResult result(
      final WidgetSpec spec,
      final String appName,
      final String pageName,
      final long recordCount,
      final BigDecimal value,
      final List<BreakdownBucket> buckets) {
    return new WidgetResult(
        spec.widgetId(),
        spec.title(),
        spec.kind(),
        spec.applicationId(),
        spec.pageId(),
        appName,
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
        List.of(),
        List.of(),
        spec.chartType(),
        spec.timeGranularity(),
        spec.targetValue(),
        spec.subtitle());
  }

  private static WidgetResult denied(
      final WidgetSpec spec, final String appName, final String reason) {
    return new WidgetResult(
        spec.widgetId(),
        spec.title(),
        spec.kind(),
        spec.applicationId(),
        spec.pageId(),
        appName,
        spec.pageId(),
        spec.aggregation(),
        spec.unit(),
        spec.tone(),
        spec.span(),
        false,
        reason,
        0L,
        false,
        null,
        List.of(),
        List.of(),
        List.of(),
        spec.chartType(),
        spec.timeGranularity(),
        spec.targetValue(),
        spec.subtitle());
  }

  private static AnalyticsFieldOption numericField(final String id, final String label) {
    return new AnalyticsFieldOption(id, label, FormFieldType.INT64, true, false, false, List.of());
  }

  private static AnalyticsFieldOption groupField(final String id, final String label) {
    return new AnalyticsFieldOption(id, label, FormFieldType.STRING, false, true, false, List.of());
  }

  private static BreakdownBucket bucket(
      final String key, final String label, final long count, final long value) {
    return new BreakdownBucket(key, label, count, BigDecimal.valueOf(value), null);
  }
}
