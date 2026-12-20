package org.simplepoint.plugin.infra.api.service;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerBindingView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerExchangeView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerMessageView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerOverviewView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerQueueView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventJobView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventLedgerSummaryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventQuarantineView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventReplayAuditView;
import org.simplepoint.plugin.infra.api.model.InfraModels.PublishBrokerMessageRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.PurgeBrokerQueueRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.ReplayEventsRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.ReplayEventsResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** System-level message queue monitoring, audited broker actions, and durable event ledger service. */
public interface InfraMessageBrokerService {

  /** Returns broker cluster overview from the active or specified provider. */
  BrokerOverviewView overview(@Nullable String providerCode);

  /** Server-paginated queues/topics listing from the active broker provider. */
  Page<BrokerQueueView> queryQueues(
      @Nullable String providerCode,
      @Nullable String vhost,
      Map<String, String> filters,
      Pageable pageable);

  /** Lists exchanges/routers from the active broker provider. */
  List<BrokerExchangeView> listExchanges(
      @Nullable String providerCode, @Nullable String vhost, @Nullable String keyword);

  /** Lists bindings for an optional queue/exchange target. */
  List<BrokerBindingView> listBindings(
      @Nullable String providerCode, @Nullable String vhost, @Nullable String targetName);

  /** Peeks up to {@code limit} messages non-destructively from a queue. */
  List<BrokerMessageView> peekMessages(
      @Nullable String providerCode, @Nullable String vhost, String queue, int limit);

  /** Publishes an audited test/operational message through the broker provider. */
  boolean publishMessage(PublishBrokerMessageRequest request);

  /** Purges a queue with mandatory audit reason. */
  long purgeQueue(PurgeBrokerQueueRequest request);

  /** Cross-broker summary counts of {@code sp_event_jobs_v1} and {@code sp_event_quarantine_v1}. */
  EventLedgerSummaryView eventSummary();

  /** Server-paginated query over {@code sp_event_jobs_v1}. */
  Page<EventJobView> queryEventJobs(Map<String, String> filters, Pageable pageable);

  /** Server-paginated query over {@code sp_event_quarantine_v1}. */
  Page<EventQuarantineView> queryQuarantine(Pageable pageable);

  /** Server-paginated query over {@code sp_event_replays_v1}. */
  Page<EventReplayAuditView> queryReplayAudits(Pageable pageable);

  /** Atomically replays one or more DEAD event jobs and records durable replay audits. */
  ReplayEventsResult replayDeadEvents(ReplayEventsRequest request);
}
