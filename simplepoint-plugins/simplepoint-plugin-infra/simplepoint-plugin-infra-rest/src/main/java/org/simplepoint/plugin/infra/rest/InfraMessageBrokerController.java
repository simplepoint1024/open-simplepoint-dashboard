package org.simplepoint.plugin.infra.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerBindingView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerExchangeView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerMessageView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerOverviewView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerQueueView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventJobView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventLedgerSummaryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventQuarantineView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventReplayAuditView;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraCapabilitiesView;
import org.simplepoint.plugin.infra.api.model.InfraModels.PublishBrokerMessageRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.PurgeBrokerQueueRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.ReplayEventsRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.ReplayEventsResult;
import org.simplepoint.plugin.infra.api.service.InfraMessageBrokerService;
import org.simplepoint.plugin.infra.api.service.InfraProviderConfigService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** System-level message queue monitoring, audited broker actions, and platform event ledger APIs. */
@RestController
@RequestMapping("/infra")
@Tag(name = "消息队列与事务事件监控", description = "监控消息队列、交换机、绑定、预览/发送/清空与事务事件死信重放")
public class InfraMessageBrokerController {

  private final InfraMessageBrokerService brokerService;
  private final InfraProviderConfigService providerConfigService;
  private final AnnotatedTableSchemaProvider schemas;

  /** Test helper constructor without a schema provider. */
  public InfraMessageBrokerController(
      final InfraMessageBrokerService brokerService,
      final InfraProviderConfigService providerConfigService) {
    this(brokerService, providerConfigService, null);
  }

  /** Creates the message queue and event ledger controller. */
  @Autowired
  public InfraMessageBrokerController(
      final InfraMessageBrokerService brokerService,
      final InfraProviderConfigService providerConfigService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.brokerService = brokerService;
    this.providerConfigService = providerConfigService;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Broker cluster overview snapshot. */
  @GetMapping("/mq/overview")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.mq.view')")
  @Operation(summary = "查询消息队列集群总览")
  public Response<BrokerOverviewView> overview(
      @RequestParam(value = "providerCode", required = false) final String providerCode) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(brokerService.overview(providerCode)));
  }

  /** Server-paginated queues/topics query. */
  @GetMapping("/mq/queues")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.mq.view')")
  @Operation(summary = "分页查询消息队列列表")
  public Response<Page<BrokerQueueView>> queues(
      @RequestParam(value = "providerCode", required = false) final String providerCode,
      @RequestParam(value = "vhost", required = false) final String vhost,
      @RequestParam final Map<String, String> params,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    Map<String, String> filters = new LinkedHashMap<>(params);
    filters.keySet().removeAll(Set.of("providerCode", "vhost"));
    return Response.limit(
        brokerService.queryQueues(providerCode, vhost, filters, pageable), BrokerQueueView.class);
  }

  /** Platform table schema and capability-filtered action buttons for queues. */
  @GetMapping("/mq/queues/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.mq.view')")
  @Operation(summary = "查询消息队列表格 Schema 与操作权限")
  public Response<Map<String, Object>> queuesSchema() {
    InfraCapabilitiesView caps = providerConfigService.capabilities();
    if (!caps.canViewMq()) {
      throw new AccessDeniedException("缺少消息队列查看权限");
    }
    List<Map<String, Object>> buttons = new ArrayList<>();
    buttons.add(
        InfraTableSchemaSupport.button(
            "exchanges", "i18n:infra.mq.action.exchanges", "ShareAltOutlined", "default", "infra.mq.view", 1));
    buttons.add(
        InfraTableSchemaSupport.button(
            "peek", "i18n:infra.mq.action.peek", "EyeOutlined", "default", "infra.mq.view", 2));
    if (caps.canOperateMq()) {
      buttons.add(
          InfraTableSchemaSupport.button(
              "publish", "i18n:infra.mq.action.publish", "SendOutlined", "primary", "infra.mq.operate", 3));
      buttons.add(
          InfraTableSchemaSupport.button(
              "purge", "i18n:infra.mq.action.purge", "ClearOutlined", "default", "infra.mq.operate", 4));
    }
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(InfraTableSchemaSupport.schema(schemas, BrokerQueueView.class, buttons)));
  }

  /** Lists exchanges/routers for the active broker provider. */
  @GetMapping("/mq/exchanges")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.mq.view')")
  @Operation(summary = "查询交换机列表")
  public Response<List<BrokerExchangeView>> exchanges(
      @RequestParam(value = "providerCode", required = false) final String providerCode,
      @RequestParam(value = "vhost", required = false) final String vhost,
      @RequestParam(value = "keyword", required = false) final String keyword) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(brokerService.listExchanges(providerCode, vhost, keyword)));
  }

  /** Lists bindings for an optional queue or exchange. */
  @GetMapping("/mq/bindings")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.mq.view')")
  @Operation(summary = "查询交换机与队列绑定关系")
  public Response<List<BrokerBindingView>> bindings(
      @RequestParam(value = "providerCode", required = false) final String providerCode,
      @RequestParam(value = "vhost", required = false) final String vhost,
      @RequestParam(value = "target", required = false) final String target) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(brokerService.listBindings(providerCode, vhost, target)));
  }

  /** Peeks up to {@code limit} messages non-destructively from a queue. */
  @GetMapping("/mq/peek")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.mq.view')")
  @Operation(summary = "非破坏性预览队列消息")
  public Response<List<BrokerMessageView>> peek(
      @RequestParam(value = "providerCode", required = false) final String providerCode,
      @RequestParam(value = "vhost", required = false) final String vhost,
      @RequestParam("queue") final String queue,
      @RequestParam(value = "limit", defaultValue = "10") final int limit) {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(brokerService.peekMessages(providerCode, vhost, queue, limit)));
  }

  /** Publishes an audited test or operational message through the broker provider. */
  @PostMapping("/mq/publish")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.mq.operate')")
  @Operation(summary = "发布受审计测试或运维消息")
  public Response<Map<String, Object>> publish(
      @RequestBody final PublishBrokerMessageRequest request) {
    boolean routed = brokerService.publishMessage(request);
    return Response.okay(Map.of("routed", routed));
  }

  /** Purges a queue with mandatory audit reason. */
  @PostMapping("/mq/purge")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.mq.operate')")
  @Operation(summary = "受审计清空指定队列")
  public Response<Map<String, Object>> purge(@RequestBody final PurgeBrokerQueueRequest request) {
    long purgedCount = brokerService.purgeQueue(request);
    return Response.okay(Map.of("purged", true, "purgedCount", purgedCount));
  }

  /** Summary counts of platform durable event tables. */
  @GetMapping("/events/summary")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.mq.view')")
  @Operation(summary = "查询平台事务事件 Outbox/Inbox 汇总")
  public Response<EventLedgerSummaryView> eventSummary() {
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(brokerService.eventSummary()));
  }

  /** Server-paginated durable event jobs query. */
  @GetMapping("/events/jobs")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.mq.view')")
  @Operation(summary = "分页查询平台事务事件任务台账")
  public Response<Page<EventJobView>> eventJobs(
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(brokerService.queryEventJobs(filters, pageable), EventJobView.class);
  }

  /** Platform table schema and capability-filtered action buttons for event jobs. */
  @GetMapping("/events/jobs/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.mq.view')")
  @Operation(summary = "查询事务事件任务台账表格 Schema 与操作权限")
  public Response<Map<String, Object>> eventJobsSchema() {
    InfraCapabilitiesView caps = providerConfigService.capabilities();
    if (!caps.canViewMq()) {
      throw new AccessDeniedException("缺少消息队列查看权限");
    }
    List<Map<String, Object>> buttons = new ArrayList<>();
    if (caps.canReplayEvents()) {
      buttons.add(
          InfraTableSchemaSupport.button(
              "replay", "i18n:infra.event.action.replay", "RedoOutlined", "primary", "infra.events.replay", 1));
    }
    return Response.of(
        ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(InfraTableSchemaSupport.schema(schemas, EventJobView.class, buttons)));
  }

  /** Server-paginated poison quarantine records. */
  @GetMapping("/events/quarantine")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.mq.view')")
  @Operation(summary = "分页查询毒丸事件隔离区记录")
  public Response<Page<EventQuarantineView>> quarantine(
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(brokerService.queryQuarantine(pageable), EventQuarantineView.class);
  }

  /** Server-paginated event replay audit records. */
  @GetMapping("/events/replays")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.mq.view')")
  @Operation(summary = "分页查询事件死信重放审计记录")
  public Response<Page<EventReplayAuditView>> replayAudits(
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(brokerService.queryReplayAudits(pageable), EventReplayAuditView.class);
  }

  /** Atomically replays DEAD event jobs with mandatory audit reason. */
  @PostMapping("/events/replay")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('infra.events.replay')")
  @Operation(summary = "受审计重放死信事务事件")
  public Response<ReplayEventsResult> replay(@RequestBody final ReplayEventsRequest request) {
    return Response.okay(brokerService.replayDeadEvents(request));
  }
}
