package org.simplepoint.plugin.infra.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.InfraException;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerBindingView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerExchangeView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerMessageView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerOverviewView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerQueueView;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.MessageBrokerType;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConnectionTestResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderRuntimeConfig;
import org.simplepoint.plugin.infra.api.model.InfraModels.PublishBrokerMessageRequest;
import org.simplepoint.plugin.infra.api.spi.MessageBrokerProvider;
import org.springframework.stereotype.Component;

/**
 * Production {@link MessageBrokerProvider} backed by Kafka REST Proxy v3 / Admin HTTP API ({@code
 * /v3/clusters}, {@code /v3/clusters/{id}/topics}, {@code /v3/clusters/{id}/consumer-groups}, and
 * {@code /topics/{topic}}). Always invoked outside database transactions.
 */
@Component
class KafkaBrokerAdapter implements MessageBrokerProvider {

  private static final int MAX_CONSUMER_GROUPS_PROBE = 20;

  private final InfraHttpClientSupport http;
  private final ObjectMapper mapper = new ObjectMapper();

  KafkaBrokerAdapter(final InfraHttpClientSupport http) {
    this.http = http;
  }

  @Override
  public MessageBrokerType brokerType() {
    return MessageBrokerType.KAFKA;
  }

  @Override
  public String displayName() {
    return "Apache Kafka (REST Proxy / Admin API)";
  }

  @Override
  public ProviderConnectionTestResult testConnection(final ProviderRuntimeConfig config) {
    Instant now = Instant.now();
    String base = resolveBaseOrNull(config);
    if (base == null) {
      return new ProviderConnectionTestResult(
          config.code(), brokerType().name(), HealthStatus.UNKNOWN, 0L, "未配置合法的 Kafka REST 端点", now);
    }
    var res = sendGet(base + "/v3/clusters", config);
    if (res.is2xx()) {
      return new ProviderConnectionTestResult(
          config.code(),
          brokerType().name(),
          HealthStatus.UP,
          res.latencyMs(),
          "Kafka REST Admin API 连接正常",
          now);
    }
    if (res.statusCode() == 404) {
      var fallback = sendGet(base + "/topics", config);
      if (fallback.is2xx()) {
        return new ProviderConnectionTestResult(
            config.code(),
            brokerType().name(),
            HealthStatus.UP,
            fallback.latencyMs(),
            "Kafka REST Proxy 连接正常",
            now);
      }
    }
    String reason =
        res.transportError() != null
            ? "连接失败: " + res.transportError()
            : "HTTP 状态码: " + res.statusCode();
    return new ProviderConnectionTestResult(
        config.code(), brokerType().name(), HealthStatus.DOWN, res.latencyMs(), reason, now);
  }

  @Override
  public BrokerOverviewView getOverview(final ProviderRuntimeConfig config) {
    Instant now = Instant.now();
    String base = resolveBaseOrNull(config);
    if (base == null) {
      return degradedOverview(config, "未配置合法的 Kafka REST 端点", now);
    }
    ClusterInfo cluster = discoverCluster(base, config, null);
    if (cluster == null) {
      return degradedOverview(config, "无法连接 Kafka REST Admin API 或未发现集群", now);
    }
    int brokerCount = fetchBrokerCount(base, config, cluster.clusterId());
    List<TopicMeta> topics = fetchTopics(base, config, cluster.clusterId());
    ConsumerLagSummary lagSummary = fetchConsumerGroupSummary(base, config, cluster.clusterId());
    int totalPartitions = topics.stream().mapToInt(TopicMeta::partitions).sum();
    long totalLag = lagSummary.totalLag();
    if (totalLag == 0L) {
      totalLag = topics.stream().mapToLong(TopicMeta::directLag).sum();
    }
    return new BrokerOverviewView(
        config.code(),
        brokerType().name(),
        HealthStatus.UP,
        cluster.clusterName(),
        cluster.version(),
        brokerCount,
        topics.size(),
        topics.size(),
        brokerCount,
        totalPartitions,
        lagSummary.groupCount(),
        totalLag,
        0L,
        0.0,
        0.0,
        "OK",
        now);
  }

  @Override
  public List<BrokerQueueView> listQueues(
      final ProviderRuntimeConfig config,
      final @Nullable String vhost,
      final @Nullable String keyword) {
    String base = resolveBaseOrNull(config);
    if (base == null) {
      return List.of();
    }
    ClusterInfo cluster = discoverCluster(base, config, vhost);
    if (cluster == null) {
      return List.of();
    }
    List<TopicMeta> topics = fetchTopics(base, config, cluster.clusterId());
    ConsumerLagSummary lagSummary = fetchConsumerGroupSummary(base, config, cluster.clusterId());
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<BrokerQueueView> out = new ArrayList<>();
    for (TopicMeta topic : topics) {
      if (!kw.isEmpty() && !topic.name().toLowerCase(Locale.ROOT).contains(kw)) {
        continue;
      }
      long topicLag =
          lagSummary.lagByTopic().containsKey(topic.name())
              ? lagSummary.lagByTopic().get(topic.name())
              : topic.directLag();
      int consumers =
          lagSummary.groupsByTopic().containsKey(topic.name())
              ? lagSummary.groupsByTopic().get(topic.name()).size()
              : topic.directConsumers();
      boolean dlq = isDlqTopic(topic.name());
      String type =
          dlq
              ? "dlq"
              : (topic.internal()
                  ? "internal-topic"
                  : "topic(p=" + topic.partitions() + ",rf=" + topic.replicationFactor() + ")");
      out.add(
          new BrokerQueueView(
              cluster.clusterId(),
              topic.name(),
              type,
              topic.internal() ? "internal" : "running",
              true,
              Math.max(0L, topicLag),
              0L,
              consumers,
              "partitions=" + topic.partitions()));
    }
    return out;
  }

  @Override
  public List<BrokerExchangeView> listExchanges(
      final ProviderRuntimeConfig config,
      final @Nullable String vhost,
      final @Nullable String keyword) {
    String base = resolveBaseOrNull(config);
    if (base == null) {
      return List.of();
    }
    ClusterInfo cluster = discoverCluster(base, config, vhost);
    if (cluster == null) {
      return List.of();
    }
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<BrokerExchangeView> exchanges = new ArrayList<>();
    for (TopicMeta topic : fetchTopics(base, config, cluster.clusterId())) {
      if (!kw.isEmpty() && !topic.name().toLowerCase(Locale.ROOT).contains(kw)) {
        continue;
      }
      exchanges.add(
          new BrokerExchangeView(
              cluster.clusterId(), topic.name(), "kafka-topic", true, false, topic.internal()));
    }
    return exchanges;
  }

  @Override
  public List<BrokerBindingView> listBindings(
      final ProviderRuntimeConfig config,
      final @Nullable String vhost,
      final @Nullable String targetName) {
    String base = resolveBaseOrNull(config);
    if (base == null) {
      return List.of();
    }
    ClusterInfo cluster = discoverCluster(base, config, vhost);
    if (cluster == null) {
      return List.of();
    }
    ConsumerLagSummary lagSummary = fetchConsumerGroupSummary(base, config, cluster.clusterId());
    String filter = targetName == null ? "" : targetName.trim().toLowerCase(Locale.ROOT);
    List<BrokerBindingView> bindings = new ArrayList<>();
    for (Map.Entry<String, Set<String>> entry : lagSummary.groupsByTopic().entrySet()) {
      String topic = entry.getKey();
      for (String group : entry.getValue()) {
        if (!filter.isEmpty()
            && !topic.toLowerCase(Locale.ROOT).contains(filter)
            && !group.toLowerCase(Locale.ROOT).contains(filter)) {
          continue;
        }
        bindings.add(
            new BrokerBindingView(
                cluster.clusterId(),
                topic,
                group,
                "consumer-group",
                "lag=" + lagSummary.lagByTopic().getOrDefault(topic, 0L)));
      }
    }
    return bindings;
  }

  @Override
  public List<BrokerMessageView> peekMessages(
      final ProviderRuntimeConfig config,
      final @Nullable String vhost,
      final String queue,
      final int limit) {
    String base = requireBaseUrl(config);
    int safeLimit = Math.max(1, Math.min(20, limit));
    String encodedTopic = InfraHttpClientSupport.encodeSegment(queue);
    var res = sendGet(base + "/topics/" + encodedTopic + "/messages?limit=" + safeLimit, config);
    if (!res.is2xx() && (res.statusCode() == 404 || res.statusCode() == 405)) {
      ClusterInfo cluster = discoverCluster(base, config, vhost);
      if (cluster != null) {
        String recordsUrl =
            base
                + "/v3/clusters/"
                + InfraHttpClientSupport.encodeSegment(cluster.clusterId())
                + "/topics/"
                + encodedTopic
                + "/records?limit="
                + safeLimit;
        res = sendGet(recordsUrl, config);
      }
    }
    if (!res.is2xx()) {
      throw new InfraException(
          502,
          "INFRA_MQ_PEEK_FAILED",
          "infra.error.mqPeekFailed",
          "无法预览 Kafka Topic 消息，请检查 REST Proxy 端点与 Topic 权限");
    }
    try {
      JsonNode root = mapper.readTree(res.body());
      JsonNode array = root;
      if (root.isObject()) {
        if (root.path("data").isArray()) {
          array = root.path("data");
        } else if (root.path("records").isArray()) {
          array = root.path("records");
        }
      }
      List<BrokerMessageView> out = new ArrayList<>();
      if (array.isArray()) {
        for (JsonNode item : array) {
          if (out.size() >= safeLimit) {
            break;
          }
          final String key = item.path("key").isNull() ? "" : item.path("key").asText("");
          JsonNode valueNode = item.path("value");
          final String payload =
              valueNode.isMissingNode() || valueNode.isNull()
                  ? ""
                  : (valueNode.isTextual() ? valueNode.asText("") : valueNode.toString());
          Map<String, Object> props = new LinkedHashMap<>();
          if (item.has("partition")) {
            props.put("partition", item.path("partition").asInt(0));
          }
          if (item.has("offset")) {
            props.put("offset", item.path("offset").asLong(0L));
          }
          if (item.has("timestamp")) {
            props.put("timestamp", item.path("timestamp").asText(""));
          }
          out.add(
              new BrokerMessageView(
                  item.path("topic").asText(queue),
                  key.isBlank() ? "partition-" + item.path("partition").asInt(0) : key,
                  false,
                  payload.getBytes(StandardCharsets.UTF_8).length,
                  "string",
                  payload,
                  props));
        }
      }
      return out;
    } catch (IOException | RuntimeException ex) {
      throw new InfraException(
          502, "INFRA_MQ_PEEK_FAILED", "infra.error.mqPeekFailed", "解析 Kafka Topic 预览消息失败");
    }
  }

  @Override
  public boolean publishMessage(
      final ProviderRuntimeConfig config, final PublishBrokerMessageRequest request) {
    String base = requireBaseUrl(config);
    String exchange = InfraActorAccess.trimToNull(request.exchange());
    String routingKey = InfraActorAccess.trimToNull(request.routingKey());
    String topic;
    String key;
    if (exchange != null && !"amq.default".equalsIgnoreCase(exchange)) {
      topic = exchange;
      key = routingKey;
    } else {
      topic = routingKey;
      key = null;
    }
    if (topic == null) {
      throw new InfraException(
          400, "INFRA_MQ_TOPIC_REQUIRED", "infra.error.mqTopicRequired", "目标 Kafka Topic 不能为空");
    }
    Map<String, Object> record = new LinkedHashMap<>();
    if (key != null) {
      record.put("key", key);
    }
    record.put("value", request.payload() == null ? "" : request.payload());
    Map<String, Object> body = Map.of("records", List.of(record));
    try {
      Map<String, String> headers = new LinkedHashMap<>(authHeaders(config));
      headers.put("Content-Type", "application/vnd.kafka.json.v2+json");
      headers.put("Accept", "application/vnd.kafka.v2+json, application/json");
      String url = base + "/topics/" + InfraHttpClientSupport.encodeSegment(topic);
      var res =
          http.send(
              "POST",
              url,
              basicUser(config),
              basicPassword(config),
              headers,
              mapper.writeValueAsString(body));
      if (!res.is2xx()) {
        throw new InfraException(
            502,
            "INFRA_MQ_PUBLISH_FAILED",
            "infra.error.mqPublishFailed",
            "向 Kafka Topic 发送消息失败，请检查 REST Proxy 端点与写权限");
      }
      if (res.body() != null && !res.body().isBlank()) {
        JsonNode node = mapper.readTree(res.body());
        JsonNode offsets = node.path("offsets");
        if (offsets.isArray() && !offsets.isEmpty()) {
          JsonNode errCode = offsets.get(0).path("error_code");
          if (!errCode.isMissingNode() && !errCode.isNull() && errCode.asInt(0) != 0) {
            throw new InfraException(
                502,
                "INFRA_MQ_PUBLISH_FAILED",
                "infra.error.mqPublishFailed",
                "Kafka Broker 拒绝写入目标 Topic");
          }
        }
      }
      return true;
    } catch (InfraException ex) {
      throw ex;
    } catch (IOException | RuntimeException ex) {
      throw new InfraException(
          502, "INFRA_MQ_PUBLISH_FAILED", "infra.error.mqPublishFailed", "发送 Kafka 消息时发生序列化或解析异常");
    }
  }

  @Override
  public long purgeQueue(
      final ProviderRuntimeConfig config, final @Nullable String vhost, final String queue) {
    throw new InfraException(
        501,
        "INFRA_MQ_PURGE_UNSUPPORTED",
        "infra.error.mqPurgeUnsupported",
        "Kafka Topic 为追加日志模型，不支持直接清空，请通过保留策略或消费偏移量重置治理");
  }

  private @Nullable ClusterInfo discoverCluster(
      final String base, final ProviderRuntimeConfig config, final @Nullable String vhost) {
    String configuredId = InfraActorAccess.trimToNull(vhost);
    if (configuredId == null) {
      Object optId = config.options().get("clusterId");
      if (optId != null) {
        configuredId = InfraActorAccess.trimToNull(String.valueOf(optId));
      }
    }
    if (configuredId == null) {
      configuredId = InfraActorAccess.trimToNull(config.namespaceOrVhost());
    }
    var res = sendGet(base + "/v3/clusters", config);
    if (!res.is2xx()) {
      return configuredId == null ? null : new ClusterInfo(configuredId, configuredId, "kafka");
    }
    try {
      JsonNode root = mapper.readTree(res.body());
      JsonNode data = root.path("data");
      if (data.isArray() && !data.isEmpty()) {
        JsonNode chosen = data.get(0);
        if (configuredId != null) {
          for (JsonNode candidate : data) {
            if (configuredId.equals(candidate.path("cluster_id").asText(""))) {
              chosen = candidate;
              break;
            }
          }
        }
        String cid = chosen.path("cluster_id").asText(configuredId == null ? "default" : configuredId);
        String cname = chosen.path("cluster_name").asText(cid);
        String ver = chosen.path("kafka_version").asText("kafka-v3");
        return new ClusterInfo(cid, cname, ver);
      }
    } catch (IOException | RuntimeException ignored) {
      return configuredId == null ? null : new ClusterInfo(configuredId, configuredId, "kafka");
    }
    return configuredId == null ? null : new ClusterInfo(configuredId, configuredId, "kafka");
  }

  private int fetchBrokerCount(
      final String base, final ProviderRuntimeConfig config, final String clusterId) {
    var res =
        sendGet(
            base + "/v3/clusters/" + InfraHttpClientSupport.encodeSegment(clusterId) + "/brokers",
            config);
    if (!res.is2xx()) {
      return 1;
    }
    try {
      JsonNode data = mapper.readTree(res.body()).path("data");
      return data.isArray() ? Math.max(1, data.size()) : 1;
    } catch (IOException | RuntimeException ignored) {
      return 1;
    }
  }

  private List<TopicMeta> fetchTopics(
      final String base, final ProviderRuntimeConfig config, final String clusterId) {
    var res =
        sendGet(
            base + "/v3/clusters/" + InfraHttpClientSupport.encodeSegment(clusterId) + "/topics",
            config);
    if (!res.is2xx()) {
      return List.of();
    }
    List<TopicMeta> out = new ArrayList<>();
    try {
      JsonNode root = mapper.readTree(res.body());
      JsonNode data = root.path("data");
      if (!data.isArray() && root.isArray()) {
        data = root;
      }
      if (data.isArray()) {
        for (JsonNode node : data) {
          if (node.isTextual()) {
            out.add(new TopicMeta(node.asText(""), 1, 1, false, 0L, 0));
          } else {
            String name = node.path("topic_name").asText(node.path("name").asText(""));
            if (name.isBlank()) {
              continue;
            }
            int partitions = node.path("partitions_count").asInt(node.path("partitions").asInt(1));
            int rf = node.path("replication_factor").asInt(1);
            boolean internal = node.path("is_internal").asBoolean(name.startsWith("__"));
            long directLag = node.path("lag").asLong(node.path("messages_ready").asLong(0L));
            int directConsumers = node.path("consumers").asInt(0);
            out.add(new TopicMeta(name, Math.max(1, partitions), Math.max(1, rf), internal, directLag, directConsumers));
          }
        }
      }
    } catch (IOException | RuntimeException ignored) {
      return List.of();
    }
    return out;
  }

  private ConsumerLagSummary fetchConsumerGroupSummary(
      final String base, final ProviderRuntimeConfig config, final String clusterId) {
    String groupsUrl =
        base
            + "/v3/clusters/"
            + InfraHttpClientSupport.encodeSegment(clusterId)
            + "/consumer-groups";
    var res = sendGet(groupsUrl, config);
    if (!res.is2xx()) {
      return new ConsumerLagSummary(0, 0L, Map.of(), Map.of());
    }
    Map<String, Long> lagByTopic = new LinkedHashMap<>();
    Map<String, Set<String>> groupsByTopic = new LinkedHashMap<>();
    long totalLag = 0L;
    int groupCount = 0;
    try {
      JsonNode data = mapper.readTree(res.body()).path("data");
      if (data.isArray()) {
        groupCount = data.size();
        int inspected = 0;
        for (JsonNode group : data) {
          if (inspected >= MAX_CONSUMER_GROUPS_PROBE) {
            break;
          }
          String groupId = group.path("consumer_group_id").asText("");
          if (groupId.isBlank()) {
            continue;
          }
          inspected++;
          String lagsUrl =
              groupsUrl + "/" + InfraHttpClientSupport.encodeSegment(groupId) + "/lags";
          var lagRes = sendGet(lagsUrl, config);
          if (lagRes.is2xx()) {
            JsonNode lags = mapper.readTree(lagRes.body()).path("data");
            if (lags.isArray()) {
              for (JsonNode lagNode : lags) {
                String topicName = lagNode.path("topic_name").asText("");
                if (topicName.isBlank()) {
                  continue;
                }
                long lag = Math.max(0L, lagNode.path("lag").asLong(0L));
                lagByTopic.merge(topicName, lag, Long::sum);
                groupsByTopic.computeIfAbsent(topicName, k -> new LinkedHashSet<>()).add(groupId);
                totalLag += lag;
              }
            }
          } else if (group.has("total_lag")) {
            totalLag += Math.max(0L, group.path("total_lag").asLong(0L));
          }
        }
      }
    } catch (IOException | RuntimeException ignored) {
      return new ConsumerLagSummary(groupCount, totalLag, lagByTopic, groupsByTopic);
    }
    return new ConsumerLagSummary(groupCount, totalLag, lagByTopic, groupsByTopic);
  }

  private InfraHttpClientSupport.HttpCallResult sendGet(
      final String url, final ProviderRuntimeConfig config) {
    return http.send("GET", url, basicUser(config), basicPassword(config), authHeaders(config), null);
  }

  private static @Nullable String basicUser(final ProviderRuntimeConfig config) {
    return InfraActorAccess.trimToNull(config.username());
  }

  private static @Nullable String basicPassword(final ProviderRuntimeConfig config) {
    return basicUser(config) == null ? null : config.secret();
  }

  private static Map<String, String> authHeaders(final ProviderRuntimeConfig config) {
    if (basicUser(config) == null && config.secret() != null && !config.secret().isBlank()) {
      return Map.of("Authorization", "Bearer " + config.secret().trim());
    }
    return Map.of();
  }

  private @Nullable String resolveBaseOrNull(final ProviderRuntimeConfig config) {
    String ep = InfraActorAccess.trimToNull(config.endpoint());
    if (ep == null) {
      return null;
    }
    try {
      return http.validateEndpoint(ep);
    } catch (InfraException ex) {
      return null;
    }
  }

  private String requireBaseUrl(final ProviderRuntimeConfig config) {
    String ep = InfraActorAccess.trimToNull(config.endpoint());
    if (ep == null) {
      throw new InfraException(
          400,
          "INFRA_MQ_NOT_CONFIGURED",
          "infra.error.mqNotConfigured",
          "尚未配置可用的 Kafka REST Proxy 端点");
    }
    return http.validateEndpoint(ep);
  }

  private static boolean isDlqTopic(final String name) {
    String lower = name.toLowerCase(Locale.ROOT);
    return lower.contains("dlq") || lower.contains("dead-letter") || lower.contains("dead_letter");
  }

  private BrokerOverviewView degradedOverview(
      final ProviderRuntimeConfig config, final String message, final Instant now) {
    return new BrokerOverviewView(
        config.code(),
        brokerType().name(),
        HealthStatus.DEGRADED,
        config.name(),
        "-",
        0,
        0,
        0,
        0,
        0,
        0,
        0L,
        0L,
        0.0,
        0.0,
        message,
        now);
  }

  private record ClusterInfo(String clusterId, String clusterName, String version) {}

  private record TopicMeta(
      String name,
      int partitions,
      int replicationFactor,
      boolean internal,
      long directLag,
      int directConsumers) {}

  private record ConsumerLagSummary(
      int groupCount,
      long totalLag,
      Map<String, Long> lagByTopic,
      Map<String, Set<String>> groupsByTopic) {}
}
