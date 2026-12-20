package org.simplepoint.plugin.infra.service;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.InfraException;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerBindingView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerExchangeView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerMessageView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerOverviewView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerQueueView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventJobView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventLedgerSummaryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventQuarantineView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventReplayAuditView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderCategory;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderRuntimeConfig;
import org.simplepoint.plugin.infra.api.model.InfraModels.PublishBrokerMessageRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.PurgeBrokerQueueRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.ReplayEventsRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.ReplayEventsResult;
import org.simplepoint.plugin.infra.api.service.InfraMessageBrokerService;
import org.simplepoint.plugin.infra.api.spi.MessageBrokerProvider;
import org.simplepoint.plugin.infra.service.InfraActorAccess.ActorScope;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Coordinates extensible {@link MessageBrokerProvider} operations and broker-agnostic platform
 * durable event ledger views, executing all remote broker HTTP calls outside DB transactions.
 */
@Service
public class InfraMessageBrokerServiceImpl implements InfraMessageBrokerService {

  private final InfraProviderConfigServiceImpl providerService;
  private final PlatformEventLedgerService eventLedger;
  private final InfraActorAccess actorAccess;
  private final @Nullable TransactionTemplate writeTx;
  private final Clock clock;

  /** Creates the message queue and durable event ledger service. */
  @Autowired
  public InfraMessageBrokerServiceImpl(
      final InfraProviderConfigServiceImpl providerService,
      final PlatformEventLedgerService eventLedger,
      final InfraActorAccess actorAccess,
      @Autowired(required = false) @Nullable final PlatformTransactionManager txManager) {
    this(providerService, eventLedger, actorAccess, txManager, Clock.systemUTC());
  }

  InfraMessageBrokerServiceImpl(
      final InfraProviderConfigServiceImpl providerService,
      final PlatformEventLedgerService eventLedger,
      final InfraActorAccess actorAccess,
      final @Nullable PlatformTransactionManager txManager,
      final Clock clock) {
    this.providerService = providerService;
    this.eventLedger = eventLedger;
    this.actorAccess = actorAccess;
    this.writeTx = txManager == null ? null : new TransactionTemplate(txManager);
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  @Override
  public BrokerOverviewView overview(final @Nullable String providerCode) {
    actorAccess.requireSystemAuthority("infra.mq.view");
    return overviewInternal(providerCode);
  }

  BrokerOverviewView overviewInternal(final @Nullable String providerCode) {
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.MESSAGE_BROKER, providerCode);
    MessageBrokerProvider adapter = providerService.resolveBrokerProvider(runtime.providerType());
    return adapter.getOverview(runtime);
  }

  @Override
  public Page<BrokerQueueView> queryQueues(
      final @Nullable String providerCode,
      final @Nullable String vhost,
      final Map<String, String> filters,
      final Pageable pageable) {
    actorAccess.requireSystemAuthority("infra.mq.view");
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.MESSAGE_BROKER, providerCode);
    MessageBrokerProvider adapter = providerService.resolveBrokerProvider(runtime.providerType());
    String keyword = filters == null ? null : filters.get("keyword");
    List<BrokerQueueView> queues = adapter.listQueues(runtime, vhost, keyword);
    Comparator<BrokerQueueView> defaultOrder =
        Comparator.comparingLong(BrokerQueueView::messagesReady)
            .reversed()
            .thenComparing(BrokerQueueView::name);
    return InfraTableQuerySupport.pageList(queues, filters, pageable, defaultOrder);
  }

  List<BrokerQueueView> listQueuesInternal(
      final @Nullable String providerCode, final @Nullable String vhost) {
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.MESSAGE_BROKER, providerCode);
    MessageBrokerProvider adapter = providerService.resolveBrokerProvider(runtime.providerType());
    return adapter.listQueues(runtime, vhost, null);
  }

  @Override
  public List<BrokerExchangeView> listExchanges(
      final @Nullable String providerCode,
      final @Nullable String vhost,
      final @Nullable String keyword) {
    actorAccess.requireSystemAuthority("infra.mq.view");
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.MESSAGE_BROKER, providerCode);
    return providerService
        .resolveBrokerProvider(runtime.providerType())
        .listExchanges(runtime, vhost, keyword);
  }

  @Override
  public List<BrokerBindingView> listBindings(
      final @Nullable String providerCode,
      final @Nullable String vhost,
      final @Nullable String targetName) {
    actorAccess.requireSystemAuthority("infra.mq.view");
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.MESSAGE_BROKER, providerCode);
    return providerService
        .resolveBrokerProvider(runtime.providerType())
        .listBindings(runtime, vhost, targetName);
  }

  @Override
  public List<BrokerMessageView> peekMessages(
      final @Nullable String providerCode,
      final @Nullable String vhost,
      final String queue,
      final int limit) {
    actorAccess.requireSystemAuthority("infra.mq.view");
    if (queue == null || queue.isBlank()) {
      throw new InfraException(
          400, "INFRA_MQ_QUEUE_REQUIRED", "infra.error.mqQueueRequired", "目标队列名称不能为空");
    }
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.MESSAGE_BROKER, providerCode);
    return providerService
        .resolveBrokerProvider(runtime.providerType())
        .peekMessages(runtime, vhost, queue.trim(), limit);
  }

  @Override
  public boolean publishMessage(final PublishBrokerMessageRequest request) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.mq.operate");
    if (request == null || InfraActorAccess.trimToNull(request.reason()) == null) {
      throw new InfraException(
          400, "INFRA_REASON_REQUIRED", "infra.error.reasonRequired", "操作原因说明不能为空");
    }
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(
            ProviderCategory.MESSAGE_BROKER, request.providerCode());
    boolean routed =
        providerService.resolveBrokerProvider(runtime.providerType()).publishMessage(runtime, request);
    recordAuditTx(
        "MQ",
        "PUBLISH_MESSAGE",
        runtime.code() + ":" + request.exchange() + "/" + request.routingKey(),
        request.reason().trim(),
        actor);
    return routed;
  }

  @Override
  public long purgeQueue(final PurgeBrokerQueueRequest request) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.mq.operate");
    if (request == null
        || InfraActorAccess.trimToNull(request.queue()) == null
        || InfraActorAccess.trimToNull(request.reason()) == null) {
      throw new InfraException(
          400, "INFRA_MQ_PURGE_INVALID", "infra.error.mqPurgeInvalid", "队列名称与清空原因不能为空");
    }
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(
            ProviderCategory.MESSAGE_BROKER, request.providerCode());
    long purged =
        providerService
            .resolveBrokerProvider(runtime.providerType())
            .purgeQueue(runtime, request.vhost(), request.queue().trim());
    recordAuditTx(
        "MQ",
        "PURGE_QUEUE",
        runtime.code() + ":" + request.queue().trim(),
        request.reason().trim(),
        actor);
    return purged;
  }

  @Override
  public EventLedgerSummaryView eventSummary() {
    actorAccess.requireSystemAuthority("infra.mq.view");
    return eventLedger.summary();
  }

  EventLedgerSummaryView eventSummaryInternal() {
    return eventLedger.summary();
  }

  @Override
  public Page<EventJobView> queryEventJobs(
      final Map<String, String> filters, final Pageable pageable) {
    actorAccess.requireSystemAuthority("infra.mq.view");
    return eventLedger.queryJobs(filters, pageable);
  }

  @Override
  public Page<EventQuarantineView> queryQuarantine(final Pageable pageable) {
    actorAccess.requireSystemAuthority("infra.mq.view");
    return eventLedger.queryQuarantine(pageable);
  }

  @Override
  public Page<EventReplayAuditView> queryReplayAudits(final Pageable pageable) {
    actorAccess.requireSystemAuthority("infra.mq.view");
    return eventLedger.queryReplayAudits(pageable);
  }

  @Override
  public ReplayEventsResult replayDeadEvents(final ReplayEventsRequest request) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.events.replay");
    if (request == null
        || request.jobIds().isEmpty()
        || InfraActorAccess.trimToNull(request.reason()) == null) {
      throw new InfraException(
          400, "INFRA_REPLAY_INVALID", "infra.error.replayInvalid", "请选择待重放的死信事件并填写原因");
    }
    ReplayEventsResult result =
        eventLedger.replayDeadJobs(request.jobIds(), actor.userId(), request.reason().trim());
    recordAuditTx(
        "EVENTS",
        "REPLAY_DEAD",
        "count=" + result.replayed() + "/" + result.requested(),
        request.reason().trim(),
        actor);
    return result;
  }

  private void recordAuditTx(
      final String domain,
      final String action,
      final String targetKey,
      final String summary,
      final ActorScope actor) {
    Runnable save =
        () -> providerService.recordAudit(domain, action, targetKey, summary, actor, clock.instant());
    if (writeTx != null) {
      writeTx.executeWithoutResult(status -> save.run());
    } else {
      save.run();
    }
  }
}
