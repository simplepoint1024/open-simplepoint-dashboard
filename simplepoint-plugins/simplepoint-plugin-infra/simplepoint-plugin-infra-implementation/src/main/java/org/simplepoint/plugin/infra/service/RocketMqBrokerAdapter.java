package org.simplepoint.plugin.infra.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
 * Production {@link MessageBrokerProvider} backed by Apache RocketMQ Dashboard / Admin HTTP API
 * ({@code /cluster/list.query}, {@code /topic/list.query}, {@code /consumer/groupList.query},
 * {@code /message/queryMessageByTopic.query}, and {@code /topic/sendTopicMessage.do}).
 */
@Component
class RocketMqBrokerAdapter implements MessageBrokerProvider {

  private static final String DLQ_PREFIX = "%DLQ%";
  private static final String RETRY_PREFIX = "%RETRY%";
  private static final int MAX_DLQ_STATS_PROBES = 20;

  private final InfraHttpClientSupport http;
  private final ObjectMapper mapper = new ObjectMapper();

  RocketMqBrokerAdapter(final InfraHttpClientSupport http) {
    this.http = http;
  }

  @Override
  public MessageBrokerType brokerType() {
    return MessageBrokerType.ROCKETMQ;
  }

  @Override
  public String displayName() {
    return "Apache RocketMQ (Dashboard HTTP API)";
  }

  @Override
  public ProviderConnectionTestResult testConnection(final ProviderRuntimeConfig config) {
    Instant now = Instant.now();
    String base = resolveBaseOrNull(config);
    if (base == null) {
      return new ProviderConnectionTestResult(
          config.code(),
          brokerType().name(),
          HealthStatus.UNKNOWN,
          0L,
          "未配置合法的 RocketMQ Dashboard 端点",
          now);
    }
    var res = sendGet(base + "/cluster/list.query", config);
    if (res.is2xx() && isSuccessEnvelope(res.body())) {
      return new ProviderConnectionTestResult(
          config.code(),
          brokerType().name(),
          HealthStatus.UP,
          res.latencyMs(),
          "RocketMQ Dashboard API 连接正常",
          now);
    }
    String reason =
        res.transportError() != null
            ? "连接失败: " + res.transportError()
            : (!res.is2xx() ? "HTTP 状态码: " + res.statusCode() : "RocketMQ 返回非 0 状态码");
    return new ProviderConnectionTestResult(
        config.code(), brokerType().name(), HealthStatus.DOWN, res.latencyMs(), reason, now);
  }

  @Override
  public BrokerOverviewView getOverview(final ProviderRuntimeConfig config) {
    Instant now = Instant.now();
    String base = resolveBaseOrNull(config);
    if (base == null) {
      return degradedOverview(config, "未配置合法的 RocketMQ Dashboard 端点", now);
    }
    var clusterRes = sendGet(base + "/cluster/list.query", config);
    if (!clusterRes.is2xx()) {
      return degradedOverview(
          config,
          clusterRes.transportError() != null
              ? "RocketMQ Dashboard 不可达 (" + clusterRes.transportError() + ")"
              : "RocketMQ Dashboard 返回 HTTP " + clusterRes.statusCode(),
          now);
    }
    JsonNode clusterData = unwrapData(clusterRes.body());
    if (clusterData == null) {
      return degradedOverview(config, "RocketMQ 集群概览响应无效", now);
    }
    String clusterName = resolveClusterName(clusterData, config);
    int brokerCount = 0;
    String version = "rocketmq";
    double publishTps = 0.0;
    double deliverTps = 0.0;
    JsonNode brokerServer = clusterData.path("brokerServer");
    if (brokerServer.isObject()) {
      Iterator<Map.Entry<String, JsonNode>> brokers = brokerServer.fields();
      while (brokers.hasNext()) {
        JsonNode instances = brokers.next().getValue();
        if (instances.isObject()) {
          Iterator<Map.Entry<String, JsonNode>> instIt = instances.fields();
          while (instIt.hasNext()) {
            brokerCount++;
            JsonNode stats = instIt.next().getValue();
            String ver = stats.path("brokerVersionDesc").asText("");
            if (!ver.isBlank()) {
              version = ver;
            }
            publishTps += parseFirstDouble(stats.path("putTps").asText("0"));
            deliverTps += parseFirstDouble(stats.path("getTransferedTps").asText("0"));
          }
        }
      }
    }
    List<String> topics = fetchTopicList(base, config);
    List<ConsumerGroupStats> groups = fetchConsumerGroups(base, config);
    int totalConsumers =
        groups.stream().mapToInt(g -> Math.max(1, g.count())).sum();
    long totalDiff = groups.stream().mapToLong(g -> Math.max(0L, g.diffTotal())).sum();
    return new BrokerOverviewView(
        config.code(),
        brokerType().name(),
        HealthStatus.UP,
        clusterName,
        version,
        Math.max(1, brokerCount),
        topics.size(),
        topics.size(),
        Math.max(1, brokerCount),
        Math.max(1, brokerCount),
        totalConsumers,
        totalDiff,
        0L,
        Math.round(publishTps * 100.0) / 100.0,
        Math.round(deliverTps * 100.0) / 100.0,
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
    String clusterName =
        InfraActorAccess.trimToNull(vhost) != null
            ? vhost.trim()
            : (InfraActorAccess.trimToNull(config.namespaceOrVhost()) != null
                ? config.namespaceOrVhost().trim()
                : "DefaultCluster");
    List<String> topics = fetchTopicList(base, config);
    List<ConsumerGroupStats> groups = fetchConsumerGroups(base, config);
    Map<String, ConsumerGroupStats> groupByName = new LinkedHashMap<>();
    for (ConsumerGroupStats g : groups) {
      groupByName.put(g.group(), g);
    }
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<BrokerQueueView> out = new ArrayList<>();
    int dlqProbed = 0;
    for (String topic : topics) {
      if (!kw.isEmpty() && !topic.toLowerCase(Locale.ROOT).contains(kw)) {
        continue;
      }
      boolean isDlq = topic.startsWith(DLQ_PREFIX);
      boolean isRetry = topic.startsWith(RETRY_PREFIX);
      String queueType = isDlq ? "dlq" : (isRetry ? "retry" : "topic");
      long ready = 0L;
      int consumers = 0;
      if (isDlq) {
        String groupName = topic.substring(DLQ_PREFIX.length());
        ConsumerGroupStats matched = groupByName.get(groupName);
        if (matched != null) {
          consumers = matched.count();
          ready = matched.dlqCount() >= 0 ? matched.dlqCount() : 0L;
        }
        if (ready == 0L && dlqProbed < MAX_DLQ_STATS_PROBES) {
          dlqProbed++;
          ready = fetchTopicOffsetCount(base, config, topic);
        }
      } else if (isRetry) {
        String groupName = topic.substring(RETRY_PREFIX.length());
        ConsumerGroupStats matched = groupByName.get(groupName);
        if (matched != null) {
          consumers = matched.count();
          ready = Math.max(0L, matched.diffTotal());
        }
      } else {
        for (ConsumerGroupStats g : groups) {
          if (topic.equals(g.topic())) {
            consumers += Math.max(1, g.count());
            ready += Math.max(0L, g.diffTotal());
          }
        }
      }
      out.add(
          new BrokerQueueView(
              clusterName, topic, queueType, "running", true, ready, 0L, consumers, clusterName));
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
    String clusterName =
        InfraActorAccess.trimToNull(vhost) != null
            ? vhost.trim()
            : (InfraActorAccess.trimToNull(config.namespaceOrVhost()) != null
                ? config.namespaceOrVhost().trim()
                : "DefaultCluster");
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<BrokerExchangeView> exchanges = new ArrayList<>();
    for (String topic : fetchTopicList(base, config)) {
      if (!kw.isEmpty() && !topic.toLowerCase(Locale.ROOT).contains(kw)) {
        continue;
      }
      boolean isDlq = topic.startsWith(DLQ_PREFIX);
      exchanges.add(
          new BrokerExchangeView(
              clusterName,
              topic,
              isDlq ? "dlq" : "rocketmq-topic",
              true,
              false,
              topic.startsWith("%")));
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
    String clusterName =
        InfraActorAccess.trimToNull(vhost) != null
            ? vhost.trim()
            : (InfraActorAccess.trimToNull(config.namespaceOrVhost()) != null
                ? config.namespaceOrVhost().trim()
                : "DefaultCluster");
    String filter = targetName == null ? "" : targetName.trim().toLowerCase(Locale.ROOT);
    List<BrokerBindingView> out = new ArrayList<>();
    for (ConsumerGroupStats g : fetchConsumerGroups(base, config)) {
      String source = g.topic() == null ? "*" : g.topic();
      if (!filter.isEmpty()
          && !g.group().toLowerCase(Locale.ROOT).contains(filter)
          && !source.toLowerCase(Locale.ROOT).contains(filter)) {
        continue;
      }
      out.add(
          new BrokerBindingView(
              clusterName, source, g.group(), "consumer-group", "diff=" + g.diffTotal()));
    }
    return out;
  }

  @Override
  public List<BrokerMessageView> peekMessages(
      final ProviderRuntimeConfig config,
      final @Nullable String vhost,
      final String queue,
      final int limit) {
    String base = requireBaseUrl(config);
    int safeLimit = Math.max(1, Math.min(20, limit));
    long end = System.currentTimeMillis();
    long begin = end - Duration.ofHours(24).toMillis();
    String url =
        base
            + "/message/queryMessageByTopic.query?topic="
            + InfraHttpClientSupport.encodeQuery(queue)
            + "&begin="
            + begin
            + "&end="
            + end;
    var res = sendGet(url, config);
    if (!res.is2xx()) {
      throw new InfraException(
          502,
          "INFRA_MQ_PEEK_FAILED",
          "infra.error.mqPeekFailed",
          "无法查询 RocketMQ Topic 消息，请检查 Dashboard 端点与 Topic 名称");
    }
    JsonNode data = unwrapData(res.body());
    if (data == null || !data.isArray()) {
      throw new InfraException(
          502,
          "INFRA_MQ_PEEK_FAILED",
          "infra.error.mqPeekFailed",
          "RocketMQ 消息查询返回格式异常或失败状态");
    }
    List<BrokerMessageView> out = new ArrayList<>();
    for (JsonNode item : data) {
      if (out.size() >= safeLimit) {
        break;
      }
      final String payload = item.path("messageBody").asText(item.path("body").asText(""));
      String tags = item.path("tags").asText(item.path("properties").path("TAGS").asText(""));
      String keys = item.path("keys").asText(item.path("properties").path("KEYS").asText(""));
      Map<String, Object> props = new LinkedHashMap<>();
      if (item.has("msgId")) {
        props.put("msgId", item.path("msgId").asText(""));
      }
      if (!tags.isBlank()) {
        props.put("tags", tags);
      }
      if (!keys.isBlank()) {
        props.put("keys", keys);
      }
      if (item.has("queueId")) {
        props.put("queueId", item.path("queueId").asInt(0));
      }
      if (item.has("queueOffset")) {
        props.put("queueOffset", item.path("queueOffset").asLong(0L));
      }
      if (item.has("storeHost")) {
        props.put("storeHost", item.path("storeHost").asText(""));
      }
      out.add(
          new BrokerMessageView(
              item.path("topic").asText(queue),
              !tags.isBlank() ? tags : keys,
              item.path("reconsumeTimes").asInt(0) > 0,
              payload.getBytes(StandardCharsets.UTF_8).length,
              "string",
              payload,
              props));
    }
    return out;
  }

  @Override
  public boolean publishMessage(
      final ProviderRuntimeConfig config, final PublishBrokerMessageRequest request) {
    String base = requireBaseUrl(config);
    String exchange = InfraActorAccess.trimToNull(request.exchange());
    String routingKey = InfraActorAccess.trimToNull(request.routingKey());
    String topic;
    String tag;
    if (exchange != null && !"amq.default".equalsIgnoreCase(exchange)) {
      topic = exchange;
      tag = routingKey == null ? "" : routingKey;
    } else {
      topic = routingKey;
      tag = "";
    }
    if (topic == null) {
      throw new InfraException(
          400, "INFRA_MQ_TOPIC_REQUIRED", "infra.error.mqTopicRequired", "目标 RocketMQ Topic 不能为空");
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("topic", topic);
    body.put("key", "");
    body.put("tag", tag);
    body.put("messageBody", request.payload() == null ? "" : request.payload());
    body.put("traceEnabled", false);
    try {
      Map<String, String> headers = new LinkedHashMap<>(authHeaders(config));
      headers.put("Content-Type", "application/json");
      var res =
          http.send(
              "POST",
              base + "/topic/sendTopicMessage.do",
              basicUser(config),
              basicPassword(config),
              headers,
              mapper.writeValueAsString(body));
      if (!res.is2xx()) {
        throw new InfraException(
            502,
            "INFRA_MQ_PUBLISH_FAILED",
            "infra.error.mqPublishFailed",
            "向 RocketMQ 发送消息失败，请检查 Dashboard 端点与权限");
      }
      JsonNode data = unwrapData(res.body());
      if (data == null) {
        throw new InfraException(
            502,
            "INFRA_MQ_PUBLISH_FAILED",
            "infra.error.mqPublishFailed",
            "RocketMQ 返回消息发送失败状态");
      }
      String sendStatus = data.path("sendStatus").asText("");
      return sendStatus.isBlank() || "SEND_OK".equalsIgnoreCase(sendStatus);
    } catch (InfraException ex) {
      throw ex;
    } catch (IOException | RuntimeException ex) {
      throw new InfraException(
          502, "INFRA_MQ_PUBLISH_FAILED", "infra.error.mqPublishFailed", "发送 RocketMQ 消息序列化失败");
    }
  }

  @Override
  public long purgeQueue(
      final ProviderRuntimeConfig config, final @Nullable String vhost, final String queue) {
    throw new InfraException(
        501,
        "INFRA_MQ_PURGE_UNSUPPORTED",
        "infra.error.mqPurgeUnsupported",
        "RocketMQ Topic 不支持直接清空操作，请使用消费位点重置");
  }

  private List<String> fetchTopicList(final String base, final ProviderRuntimeConfig config) {
    var res = sendGet(base + "/topic/list.query", config);
    if (!res.is2xx()) {
      return List.of();
    }
    JsonNode data = unwrapData(res.body());
    if (data == null) {
      return List.of();
    }
    JsonNode list = data.path("topicList");
    if (!list.isArray() && data.isArray()) {
      list = data;
    }
    List<String> out = new ArrayList<>();
    if (list.isArray()) {
      for (JsonNode item : list) {
        String topic = item.isTextual() ? item.asText("") : item.path("topic").asText("");
        if (!topic.isBlank()) {
          out.add(topic);
        }
      }
    }
    return out;
  }

  private List<ConsumerGroupStats> fetchConsumerGroups(
      final String base, final ProviderRuntimeConfig config) {
    var res = sendGet(base + "/consumer/groupList.query", config);
    if (!res.is2xx()) {
      return List.of();
    }
    JsonNode data = unwrapData(res.body());
    if (data == null || !data.isArray()) {
      return List.of();
    }
    List<ConsumerGroupStats> out = new ArrayList<>();
    for (JsonNode item : data) {
      String group = item.path("group").asText("");
      if (group.isBlank()) {
        continue;
      }
      int count = item.path("count").asInt(0);
      long diffTotal = item.path("diffTotal").asLong(0L);
      long dlqCount = item.has("dlqCount") ? item.path("dlqCount").asLong(0L) : -1L;
      String topic = InfraActorAccess.trimToNull(item.path("topic").asText(null));
      out.add(new ConsumerGroupStats(group, count, diffTotal, dlqCount, topic));
    }
    return out;
  }

  private long fetchTopicOffsetCount(
      final String base, final ProviderRuntimeConfig config, final String topic) {
    var res =
        sendGet(
            base + "/topic/stats.query?topic=" + InfraHttpClientSupport.encodeQuery(topic), config);
    if (!res.is2xx()) {
      return 0L;
    }
    JsonNode data = unwrapData(res.body());
    if (data == null) {
      return 0L;
    }
    JsonNode offsetTable = data.path("offsetTable");
    if (!offsetTable.isObject()) {
      return 0L;
    }
    long total = 0L;
    Iterator<Map.Entry<String, JsonNode>> entries = offsetTable.fields();
    while (entries.hasNext()) {
      JsonNode offsets = entries.next().getValue();
      long min = offsets.path("minOffset").asLong(0L);
      long max = offsets.path("maxOffset").asLong(0L);
      if (max > min) {
        total += (max - min);
      }
    }
    return total;
  }

  private boolean isSuccessEnvelope(final String body) {
    return unwrapData(body) != null;
  }

  private @Nullable JsonNode unwrapData(final String body) {
    if (body == null || body.isBlank()) {
      return null;
    }
    try {
      JsonNode root = mapper.readTree(body);
      if (root.isObject() && root.has("status")) {
        if (root.path("status").asInt(-1) != 0) {
          return null;
        }
        return root.path("data");
      }
      return root;
    } catch (IOException | RuntimeException ignored) {
      return null;
    }
  }

  private static String resolveClusterName(
      final JsonNode clusterData, final ProviderRuntimeConfig config) {
    JsonNode addrTable = clusterData.path("clusterInfo").path("clusterAddrTable");
    if (addrTable.isObject() && addrTable.fieldNames().hasNext()) {
      return addrTable.fieldNames().next();
    }
    String configured = InfraActorAccess.trimToNull(config.namespaceOrVhost());
    return configured == null ? "DefaultCluster" : configured;
  }

  private static double parseFirstDouble(final String raw) {
    if (raw == null || raw.isBlank()) {
      return 0.0;
    }
    String first = raw.trim().split("\\s+")[0];
    try {
      return Double.parseDouble(first);
    } catch (NumberFormatException ignored) {
      return 0.0;
    }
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
          "尚未配置可用的 RocketMQ Dashboard 端点");
    }
    return http.validateEndpoint(ep);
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

  private record ConsumerGroupStats(
      String group, int count, long diffTotal, long dlqCount, @Nullable String topic) {}
}
