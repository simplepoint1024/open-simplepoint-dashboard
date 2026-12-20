package org.simplepoint.plugin.infra.api.spi;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerBindingView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerExchangeView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerMessageView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerOverviewView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerQueueView;
import org.simplepoint.plugin.infra.api.model.InfraModels.MessageBrokerType;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConnectionTestResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderRuntimeConfig;
import org.simplepoint.plugin.infra.api.model.InfraModels.PublishBrokerMessageRequest;

/**
 * Extensible SPI for message broker monitoring and audited operations.
 *
 * <p>Implementations plug in via Spring DI for RabbitMQ (first-party), Kafka, RocketMQ, Pulsar, etc.
 */
public interface MessageBrokerProvider {

  /** Broker middleware type owned by this adapter. */
  MessageBrokerType brokerType();

  /** Human-readable adapter label. */
  String displayName();

  /** Whether this adapter supports write operations (publish / purge). */
  default boolean supportsWrite() {
    return true;
  }

  /** Tests connectivity and credentials without holding database locks. */
  ProviderConnectionTestResult testConnection(ProviderRuntimeConfig config);

  /** Fetches cluster overview metrics (connections, queues, ready/unacked counts, rates). */
  BrokerOverviewView getOverview(ProviderRuntimeConfig config);

  /** Lists queues or topics matching optional vhost and keyword filters. */
  List<BrokerQueueView> listQueues(
      ProviderRuntimeConfig config, @Nullable String vhost, @Nullable String keyword);

  /** Lists exchanges / routers matching optional vhost and keyword filters. */
  List<BrokerExchangeView> listExchanges(
      ProviderRuntimeConfig config, @Nullable String vhost, @Nullable String keyword);

  /** Lists bindings filtered by optional vhost and queue/exchange name. */
  List<BrokerBindingView> listBindings(
      ProviderRuntimeConfig config, @Nullable String vhost, @Nullable String targetName);

  /** Non-destructively peeks up to {@code limit} messages from a queue. */
  List<BrokerMessageView> peekMessages(
      ProviderRuntimeConfig config, @Nullable String vhost, String queue, int limit);

  /** Publishes an audited test or recovery message. */
  boolean publishMessage(ProviderRuntimeConfig config, PublishBrokerMessageRequest request);

  /** Purges all ready messages from the target queue (audited by caller). */
  long purgeQueue(ProviderRuntimeConfig config, @Nullable String vhost, String queue);
}
