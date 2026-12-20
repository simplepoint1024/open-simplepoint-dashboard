package org.simplepoint.plugin.infra.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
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
 * First-party {@link MessageBrokerProvider} backed by the RabbitMQ Management HTTP API.
 *
 * <p>All HTTP probes and operations run outside database transactions with bounded timeouts and
 * degrade gracefully when RabbitMQ Management is unavailable.
 */
@Component
class RabbitMqManagementAdapter implements MessageBrokerProvider {

  private final InfraHttpClientSupport http;
  private final ObjectMapper mapper = new ObjectMapper();

  RabbitMqManagementAdapter(final InfraHttpClientSupport http) {
    this.http = http;
  }

  @Override
  public MessageBrokerType brokerType() {
    return MessageBrokerType.RABBITMQ;
  }

  @Override
  public String displayName() {
    return "RabbitMQ (Management HTTP API)";
  }

  @Override
  public ProviderConnectionTestResult testConnection(final ProviderRuntimeConfig config) {
    Instant now = Instant.now();
    String endpoint = resolveBaseUrl(config);
    if (endpoint == null) {
      return new ProviderConnectionTestResult(
          config.code(),
          brokerType().name(),
          HealthStatus.UNKNOWN,
          0L,
          "未配置 RabbitMQ Management HTTP 端点",
          now);
    }
    var res =
        http.send("GET", endpoint + "/api/overview", config.username(), config.secret(), Map.of(), null);
    if (res.is2xx()) {
      return new ProviderConnectionTestResult(
          config.code(),
          brokerType().name(),
          HealthStatus.UP,
          res.latencyMs(),
          "RabbitMQ Management API 连接正常",
          now);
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
    String endpoint = resolveBaseUrl(config);
    if (endpoint == null) {
      return degradedOverview(config, "未配置 RabbitMQ Management HTTP 端点", now);
    }
    var res =
        http.send("GET", endpoint + "/api/overview", config.username(), config.secret(), Map.of(), null);
    if (!res.is2xx()) {
      return degradedOverview(
          config,
          res.transportError() != null
              ? "RabbitMQ Management 不可达 (" + res.transportError() + ")"
              : "RabbitMQ Management 返回 HTTP " + res.statusCode(),
          now);
    }
    try {
      JsonNode root = mapper.readTree(res.body());
      JsonNode totals = root.path("object_totals");
      JsonNode queueTotals = root.path("queue_totals");
      JsonNode msgStats = root.path("message_stats");
      int nodeCount = fetchNodeCount(endpoint, config);
      return new BrokerOverviewView(
          config.code(),
          brokerType().name(),
          HealthStatus.UP,
          root.path("cluster_name").asText("rabbitmq"),
          root.path("rabbitmq_version").asText("unknown"),
          nodeCount,
          totals.path("queues").asInt(0),
          totals.path("exchanges").asInt(0),
          totals.path("connections").asInt(0),
          totals.path("channels").asInt(0),
          totals.path("consumers").asInt(0),
          queueTotals.path("messages_ready").asLong(0L),
          queueTotals.path("messages_unacknowledged").asLong(0L),
          msgStats.path("publish_details").path("rate").asDouble(0.0),
          msgStats.path("deliver_get_details").path("rate").asDouble(0.0),
          "OK",
          now);
    } catch (Exception ex) {
      return degradedOverview(config, "RabbitMQ 概览响应解析失败", now);
    }
  }

  @Override
  public List<BrokerQueueView> listQueues(
      final ProviderRuntimeConfig config,
      final @Nullable String vhost,
      final @Nullable String keyword) {
    String endpoint = resolveBaseUrl(config);
    if (endpoint == null) {
      return List.of();
    }
    String path =
        vhost != null && !vhost.isBlank()
            ? "/api/queues/" + encodeSegment(vhost)
            : "/api/queues";
    var res = http.send("GET", endpoint + path, config.username(), config.secret(), Map.of(), null);
    if (!res.is2xx()) {
      return List.of();
    }
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<BrokerQueueView> queues = new ArrayList<>();
    try {
      JsonNode array = mapper.readTree(res.body());
      if (array.isArray()) {
        for (JsonNode node : array) {
          String name = node.path("name").asText("");
          if (!kw.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(kw)) {
            continue;
          }
          queues.add(
              new BrokerQueueView(
                  node.path("vhost").asText("/"),
                  name,
                  node.path("type").asText("classic"),
                  node.path("state").asText("running"),
                  node.path("durable").asBoolean(true),
                  node.path("messages_ready").asLong(0L),
                  node.path("messages_unacknowledged").asLong(0L),
                  node.path("consumers").asInt(0),
                  node.path("node").asText(null)));
        }
      }
    } catch (Exception ignored) {
      return List.of();
    }
    return queues;
  }

  @Override
  public List<BrokerExchangeView> listExchanges(
      final ProviderRuntimeConfig config,
      final @Nullable String vhost,
      final @Nullable String keyword) {
    String endpoint = resolveBaseUrl(config);
    if (endpoint == null) {
      return List.of();
    }
    String path =
        vhost != null && !vhost.isBlank()
            ? "/api/exchanges/" + encodeSegment(vhost)
            : "/api/exchanges";
    var res = http.send("GET", endpoint + path, config.username(), config.secret(), Map.of(), null);
    if (!res.is2xx()) {
      return List.of();
    }
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<BrokerExchangeView> exchanges = new ArrayList<>();
    try {
      JsonNode array = mapper.readTree(res.body());
      if (array.isArray()) {
        for (JsonNode node : array) {
          String name = node.path("name").asText("");
          if (!kw.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(kw)) {
            continue;
          }
          exchanges.add(
              new BrokerExchangeView(
                  node.path("vhost").asText("/"),
                  name.isEmpty() ? "(AMQP default)" : name,
                  node.path("type").asText("direct"),
                  node.path("durable").asBoolean(true),
                  node.path("auto_delete").asBoolean(false),
                  node.path("internal").asBoolean(false)));
        }
      }
    } catch (Exception ignored) {
      return List.of();
    }
    return exchanges;
  }

  @Override
  public List<BrokerBindingView> listBindings(
      final ProviderRuntimeConfig config,
      final @Nullable String vhost,
      final @Nullable String targetName) {
    String endpoint = resolveBaseUrl(config);
    if (endpoint == null) {
      return List.of();
    }
    String path =
        vhost != null && !vhost.isBlank()
            ? "/api/bindings/" + encodeSegment(vhost)
            : "/api/bindings";
    var res = http.send("GET", endpoint + path, config.username(), config.secret(), Map.of(), null);
    if (!res.is2xx()) {
      return List.of();
    }
    String filter = targetName == null ? "" : targetName.trim().toLowerCase(Locale.ROOT);
    List<BrokerBindingView> bindings = new ArrayList<>();
    try {
      JsonNode array = mapper.readTree(res.body());
      if (array.isArray()) {
        for (JsonNode node : array) {
          String source = node.path("source").asText("");
          String dest = node.path("destination").asText("");
          if (!filter.isEmpty()
              && !source.toLowerCase(Locale.ROOT).contains(filter)
              && !dest.toLowerCase(Locale.ROOT).contains(filter)) {
            continue;
          }
          bindings.add(
              new BrokerBindingView(
                  node.path("vhost").asText("/"),
                  source,
                  dest,
                  node.path("destination_type").asText("queue"),
                  node.path("routing_key").asText("")));
        }
      }
    } catch (Exception ignored) {
      return List.of();
    }
    return bindings;
  }

  @Override
  public List<BrokerMessageView> peekMessages(
      final ProviderRuntimeConfig config,
      final @Nullable String vhost,
      final String queue,
      final int limit) {
    String endpoint = requireBaseUrl(config);
    String effectiveVhost = effectiveVhost(config, vhost);
    int safeLimit = Math.max(1, Math.min(20, limit));
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("count", safeLimit);
    body.put("ackmode", "ack_requeue_true");
    body.put("encoding", "auto");
    body.put("truncate", 4096);
    try {
      String json = mapper.writeValueAsString(body);
      String url =
          endpoint
              + "/api/queues/"
              + encodeSegment(effectiveVhost)
              + "/"
              + encodeSegment(queue)
              + "/get";
      var res =
          http.send(
              "POST",
              url,
              config.username(),
              config.secret(),
              Map.of("Content-Type", "application/json"),
              json);
      if (!res.is2xx()) {
        throw new InfraException(
            502,
            "INFRA_MQ_PEEK_FAILED",
            "infra.error.mqPeekFailed",
            "无法预览目标队列消息，请检查 RabbitMQ Management 权限与队列是否存在");
      }
      JsonNode array = mapper.readTree(res.body());
      List<BrokerMessageView> out = new ArrayList<>();
      if (array.isArray()) {
        for (JsonNode item : array) {
          @SuppressWarnings("unchecked")
          Map<String, Object> props =
              item.path("properties").isObject()
                  ? mapper.convertValue(item.path("properties"), Map.class)
                  : Map.of();
          out.add(
              new BrokerMessageView(
                  item.path("exchange").asText(""),
                  item.path("routing_key").asText(""),
                  item.path("redelivered").asBoolean(false),
                  item.path("payload_bytes").asLong(0L),
                  item.path("payload_encoding").asText("string"),
                  item.path("payload").asText(""),
                  props));
        }
      }
      return out;
    } catch (InfraException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new InfraException(
          502, "INFRA_MQ_PEEK_FAILED", "infra.error.mqPeekFailed", "预览队列消息时发生解析异常");
    }
  }

  @Override
  public boolean publishMessage(
      final ProviderRuntimeConfig config, final PublishBrokerMessageRequest request) {
    String endpoint = requireBaseUrl(config);
    String effectiveVhost = effectiveVhost(config, request.vhost());
    String exchange =
        request.exchange() == null || request.exchange().isBlank()
            ? "amq.default"
            : request.exchange().trim();
    Map<String, Object> props = new LinkedHashMap<>();
    if (request.contentType() != null && !request.contentType().isBlank()) {
      props.put("content_type", request.contentType().trim());
    }
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("properties", props);
    payload.put("routing_key", request.routingKey() == null ? "" : request.routingKey());
    payload.put("payload", request.payload() == null ? "" : request.payload());
    payload.put("payload_encoding", "string");
    try {
      String url =
          endpoint
              + "/api/exchanges/"
              + encodeSegment(effectiveVhost)
              + "/"
              + encodeSegment(exchange)
              + "/publish";
      var res =
          http.send(
              "POST",
              url,
              config.username(),
              config.secret(),
              Map.of("Content-Type", "application/json"),
              mapper.writeValueAsString(payload));
      if (!res.is2xx()) {
        throw new InfraException(
            502,
            "INFRA_MQ_PUBLISH_FAILED",
            "infra.error.mqPublishFailed",
            "向消息队列发送消息失败，请确认交换机存在且账号具备写权限");
      }
      JsonNode node = mapper.readTree(res.body());
      return node.path("routed").asBoolean(true);
    } catch (InfraException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new InfraException(
          502, "INFRA_MQ_PUBLISH_FAILED", "infra.error.mqPublishFailed", "消息发送响应解析失败");
    }
  }

  @Override
  public long purgeQueue(
      final ProviderRuntimeConfig config, final @Nullable String vhost, final String queue) {
    String endpoint = requireBaseUrl(config);
    String effectiveVhost = effectiveVhost(config, vhost);
    String url =
        endpoint
            + "/api/queues/"
            + encodeSegment(effectiveVhost)
            + "/"
            + encodeSegment(queue)
            + "/contents";
    var res =
        http.send("DELETE", url, config.username(), config.secret(), Map.of(), null);
    if (!res.is2xx() && res.statusCode() != 204) {
      throw new InfraException(
          502,
          "INFRA_MQ_PURGE_FAILED",
          "infra.error.mqPurgeFailed",
          "清空队列失败，请检查目标队列是否存在及管理权限");
    }
    return 1L;
  }

  private int fetchNodeCount(final String endpoint, final ProviderRuntimeConfig config) {
    var nodesRes =
        http.send("GET", endpoint + "/api/nodes", config.username(), config.secret(), Map.of(), null);
    if (!nodesRes.is2xx()) {
      return 1;
    }
    try {
      JsonNode nodes = mapper.readTree(nodesRes.body());
      return nodes.isArray() ? nodes.size() : 1;
    } catch (Exception ignored) {
      return 1;
    }
  }

  private static @Nullable String resolveBaseUrl(final ProviderRuntimeConfig config) {
    String ep = InfraActorAccess.trimToNull(config.endpoint());
    if (ep == null) {
      return null;
    }
    return ep.endsWith("/") ? ep.substring(0, ep.length() - 1) : ep;
  }

  private String requireBaseUrl(final ProviderRuntimeConfig config) {
    String ep = resolveBaseUrl(config);
    if (ep == null) {
      throw new InfraException(
          400,
          "INFRA_MQ_NOT_CONFIGURED",
          "infra.error.mqNotConfigured",
          "尚未配置可用的 RabbitMQ Management 端点");
    }
    return http.validateEndpoint(ep);
  }

  private static String effectiveVhost(
      final ProviderRuntimeConfig config, final @Nullable String requested) {
    if (requested != null && !requested.isBlank()) {
      return requested.trim();
    }
    if (config.namespaceOrVhost() != null && !config.namespaceOrVhost().isBlank()) {
      return config.namespaceOrVhost().trim();
    }
    return "/";
  }

  private static String encodeSegment(final String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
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
}
