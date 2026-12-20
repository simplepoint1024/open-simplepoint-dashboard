package org.simplepoint.plugin.infra.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.InfraException;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceMetricsView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceView;
import org.springframework.stereotype.Component;

/**
 * Bounded, timeout-hardened HTTP helper for infrastructure middleware management APIs (RabbitMQ,
 * Kafka, RocketMQ, Consul, Nacos, Apollo, Actuator probes, and alert webhooks). Always called
 * outside database transactions.
 */
@Component
class InfraHttpClientSupport {

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

  private final HttpClient httpClient;

  InfraHttpClientSupport() {
    this.httpClient =
        HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
  }

  /** Validates and normalizes an http/https middleware endpoint URL. */
  String validateEndpoint(final String rawEndpoint) {
    URI uri = parseHttpUri(rawEndpoint, "INFRA_ENDPOINT_REQUIRED", "infra.error.endpointRequired");
    String host = normalizeHost(uri.getHost());
    if (isCloudMetadataOrUnsafeHost(host)) {
      throw new InfraException(
          400,
          "INFRA_ENDPOINT_FORBIDDEN",
          "infra.error.endpointForbidden",
          "禁止访问链路本地地址或云元数据端点");
    }
    String normalized = uri.toString();
    return normalized.endsWith("/") ? normalized.substring(0, normalized.length() - 1) : normalized;
  }

  /**
   * Validates an outbound alert webhook URL with SSRF protection (blocks cloud metadata, link-local,
   * any-local, multicast, and loopback addresses unless {@code allowLoopback} is enabled).
   */
  String validateWebhookUrl(
      final String rawUrl, final boolean allowLoopback, final boolean resolveDns) {
    URI uri =
        parseHttpUri(rawUrl, "INFRA_WEBHOOK_URL_INVALID", "infra.error.webhookUrlInvalid");
    String host = normalizeHost(uri.getHost());
    if (isCloudMetadataOrUnsafeHost(host)) {
      throw new InfraException(
          400,
          "INFRA_WEBHOOK_URL_FORBIDDEN",
          "infra.error.webhookUrlForbidden",
          "Webhook 地址不允许指向内网元数据或链路本地地址");
    }
    if (!allowLoopback && isLoopbackHostLiteral(host)) {
      throw new InfraException(
          400,
          "INFRA_WEBHOOK_URL_FORBIDDEN",
          "infra.error.webhookUrlForbidden",
          "Webhook 地址不允许指向本机回环地址");
    }
    if (resolveDns || isIpLiteral(host)) {
      try {
        for (InetAddress address : InetAddress.getAllByName(host)) {
          if (address.isLinkLocalAddress()
              || address.isAnyLocalAddress()
              || address.isMulticastAddress()
              || (!allowLoopback && address.isLoopbackAddress())) {
            throw new InfraException(
                400,
                "INFRA_WEBHOOK_URL_FORBIDDEN",
                "infra.error.webhookUrlForbidden",
                "Webhook 目标主机解析结果属于受限地址");
          }
        }
      } catch (UnknownHostException ex) {
        if (resolveDns) {
          throw new InfraException(
              400,
              "INFRA_WEBHOOK_HOST_UNRESOLVABLE",
              "infra.error.webhookHostUnresolvable",
              "无法解析 Webhook 目标主机地址");
        }
      }
    }
    return uri.toString();
  }

  HttpCallResult send(
      final String method,
      final String url,
      final @Nullable String basicUser,
      final @Nullable String basicPassword,
      final Map<String, String> headers,
      final @Nullable String body) {
    long started = System.nanoTime();
    try {
      HttpRequest.Builder builder =
          HttpRequest.newBuilder().uri(URI.create(url)).timeout(REQUEST_TIMEOUT);
      if (basicUser != null && !basicUser.isBlank()) {
        String raw = basicUser + ":" + (basicPassword == null ? "" : basicPassword);
        String encoded = Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
        builder.header("Authorization", "Basic " + encoded);
      }
      if (headers != null) {
        headers.forEach(builder::header);
      }
      HttpRequest.BodyPublisher publisher =
          body == null
              ? HttpRequest.BodyPublishers.noBody()
              : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8);
      builder.method(method, publisher);
      HttpResponse<String> response =
          httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      long latencyMs = Math.max(1L, (System.nanoTime() - started) / 1_000_000L);
      return new HttpCallResult(response.statusCode(), response.body(), latencyMs, null);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      long latencyMs = Math.max(1L, (System.nanoTime() - started) / 1_000_000L);
      return new HttpCallResult(0, "", latencyMs, "请求被中断");
    } catch (IOException | IllegalArgumentException | SecurityException ex) {
      long latencyMs = Math.max(1L, (System.nanoTime() - started) / 1_000_000L);
      return new HttpCallResult(0, "", latencyMs, ex.getClass().getSimpleName());
    }
  }

  /** Probes Spring Boot Actuator health &amp; JVM metrics on a discovered service instance. */
  ServiceInstanceMetricsView probeActuatorMetrics(
      final ObjectMapper mapper, final ServiceInstanceView instance) {
    Instant now = Instant.now();
    String base = validateEndpoint(instance.uri());
    Map<String, Object> healthDetails = new LinkedHashMap<>();
    HealthStatus healthStatus = instance.healthStatus();
    var healthRes = send("GET", base + "/actuator/health", null, null, Map.of(), null);
    if (healthRes.is2xx()) {
      try {
        JsonNode root = mapper.readTree(healthRes.body());
        String statusText = root.path("status").asText("UNKNOWN").toUpperCase(Locale.ROOT);
        healthStatus = mapActuatorStatus(statusText);
        @SuppressWarnings("unchecked")
        Map<String, Object> parsed = mapper.convertValue(root, Map.class);
        healthDetails.putAll(parsed);
      } catch (IOException | RuntimeException ignored) {
        // Keep registry health status
      }
    }
    Double usedBytes = fetchMetricValue(mapper, base, "jvm.memory.used");
    Double maxBytes = fetchMetricValue(mapper, base, "jvm.memory.max");
    Double cpuUsage = fetchMetricValue(mapper, base, "process.cpu.usage");
    Double uptimeSec = fetchMetricValue(mapper, base, "process.uptime");
    Double threadsLive = fetchMetricValue(mapper, base, "jvm.threads.live");
    return new ServiceInstanceMetricsView(
        instance.serviceId(),
        instance.instanceId(),
        healthStatus,
        usedBytes == null ? null : Math.round((usedBytes / (1024.0 * 1024.0)) * 10.0) / 10.0,
        maxBytes == null ? null : Math.round((maxBytes / (1024.0 * 1024.0)) * 10.0) / 10.0,
        cpuUsage == null ? null : Math.round(cpuUsage * 10000.0) / 100.0,
        uptimeSec == null ? null : uptimeSec.longValue(),
        threadsLive == null ? null : threadsLive.intValue(),
        healthDetails,
        now);
  }

  static String encodeSegment(final String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
  }

  static String encodeQuery(final String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  private @Nullable Double fetchMetricValue(
      final ObjectMapper mapper, final String baseUrl, final String metricName) {
    var res = send("GET", baseUrl + "/actuator/metrics/" + metricName, null, null, Map.of(), null);
    if (!res.is2xx()) {
      return null;
    }
    try {
      JsonNode root = mapper.readTree(res.body());
      JsonNode measurements = root.path("measurements");
      if (measurements.isArray() && !measurements.isEmpty()) {
        return measurements.get(0).path("value").asDouble();
      }
    } catch (IOException | RuntimeException ignored) {
      return null;
    }
    return null;
  }

  private static HealthStatus mapActuatorStatus(final String statusText) {
    if ("UP".equals(statusText)) {
      return HealthStatus.UP;
    }
    if ("DOWN".equals(statusText) || "OUT_OF_SERVICE".equals(statusText)) {
      return HealthStatus.DOWN;
    }
    return HealthStatus.DEGRADED;
  }

  private static URI parseHttpUri(
      final String raw, final String requiredCode, final String requiredKey) {
    String trimmed = InfraActorAccess.trimToNull(raw);
    if (trimmed == null) {
      throw new InfraException(400, requiredCode, requiredKey, "端点地址不能为空");
    }
    URI uri;
    try {
      uri = URI.create(trimmed);
    } catch (IllegalArgumentException ex) {
      throw new InfraException(
          400, "INFRA_ENDPOINT_INVALID", "infra.error.endpointInvalid", "端点地址格式无效");
    }
    String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
    if (!"http".equals(scheme) && !"https".equals(scheme)) {
      throw new InfraException(
          400,
          "INFRA_ENDPOINT_SCHEME_INVALID",
          "infra.error.endpointSchemeInvalid",
          "仅支持 http 或 https 协议端点");
    }
    if (uri.getHost() == null || uri.getHost().isBlank() || uri.getUserInfo() != null) {
      throw new InfraException(
          400,
          "INFRA_ENDPOINT_INVALID",
          "infra.error.endpointInvalid",
          "端点地址必须包含合法主机名且不允许内嵌明文凭据");
    }
    return uri;
  }

  private static String normalizeHost(final String host) {
    String lower = host.trim().toLowerCase(Locale.ROOT);
    if (lower.startsWith("[") && lower.endsWith("]")) {
      return lower.substring(1, lower.length() - 1);
    }
    return lower;
  }

  private static boolean isCloudMetadataOrUnsafeHost(final String host) {
    return host.startsWith("169.254.")
        || host.startsWith("fe80:")
        || "0.0.0.0".equals(host)
        || "::".equals(host)
        || "metadata.google.internal".equals(host)
        || "metadata".equals(host);
  }

  private static boolean isLoopbackHostLiteral(final String host) {
    return "localhost".equals(host)
        || host.endsWith(".localhost")
        || host.startsWith("127.")
        || "::1".equals(host)
        || "0:0:0:0:0:0:0:1".equals(host);
  }

  private static boolean isIpLiteral(final String host) {
    return host.contains(":") || host.matches("^\\d{1,3}(\\.\\d{1,3}){3}$");
  }

  record HttpCallResult(
      int statusCode, String body, long latencyMs, @Nullable String transportError) {
    boolean is2xx() {
      return transportError == null && statusCode >= 200 && statusCode < 300;
    }
  }
}
