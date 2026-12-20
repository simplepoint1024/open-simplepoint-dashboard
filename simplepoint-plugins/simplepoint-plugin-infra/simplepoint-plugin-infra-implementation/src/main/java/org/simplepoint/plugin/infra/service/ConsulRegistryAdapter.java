package org.simplepoint.plugin.infra.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConnectionTestResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderRuntimeConfig;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceMetricsView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRegistryType;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceSummaryView;
import org.simplepoint.plugin.infra.api.spi.ServiceRegistryProvider;
import org.springframework.stereotype.Component;

/**
 * First-party {@link ServiceRegistryProvider} querying HashiCorp Consul Catalog & Health HTTP APIs
 * and proxying Spring Boot Actuator health/metrics endpoints on discovered service instances.
 */
@Component
class ConsulRegistryAdapter implements ServiceRegistryProvider {

  private final InfraHttpClientSupport http;
  private final ObjectMapper mapper = new ObjectMapper();

  ConsulRegistryAdapter(final InfraHttpClientSupport http) {
    this.http = http;
  }

  @Override
  public ServiceRegistryType registryType() {
    return ServiceRegistryType.CONSUL;
  }

  @Override
  public String displayName() {
    return "HashiCorp Consul";
  }

  @Override
  public ProviderConnectionTestResult testConnection(final ProviderRuntimeConfig config) {
    Instant now = Instant.now();
    String base = resolveBaseUrl(config);
    if (base == null) {
      return new ProviderConnectionTestResult(
          config.code(), registryType().name(), HealthStatus.UNKNOWN, 0L, "未配置 Consul 端点地址", now);
    }
    var res = http.send("GET", base + "/v1/status/leader", null, null, consulHeaders(config), null);
    if (res.is2xx()) {
      return new ProviderConnectionTestResult(
          config.code(), registryType().name(), HealthStatus.UP, res.latencyMs(), "Consul 连接正常", now);
    }
    return new ProviderConnectionTestResult(
        config.code(),
        registryType().name(),
        HealthStatus.DOWN,
        res.latencyMs(),
        res.transportError() != null ? "连接失败: " + res.transportError() : "HTTP " + res.statusCode(),
        now);
  }

  @Override
  public List<ServiceSummaryView> listServices(
      final ProviderRuntimeConfig config, final @Nullable String keyword) {
    String base = resolveBaseUrl(config);
    if (base == null) {
      return List.of();
    }
    var res = http.send("GET", base + "/v1/catalog/services", null, null, consulHeaders(config), null);
    if (!res.is2xx()) {
      return List.of();
    }
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<ServiceSummaryView> out = new ArrayList<>();
    try {
      JsonNode root = mapper.readTree(res.body());
      if (root.isObject()) {
        Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
        while (fields.hasNext()) {
          Map.Entry<String, JsonNode> entry = fields.next();
          String serviceId = entry.getKey();
          if ("consul".equalsIgnoreCase(serviceId)) {
            continue;
          }
          if (!kw.isEmpty() && !serviceId.toLowerCase(Locale.ROOT).contains(kw)) {
            continue;
          }
          List<String> tags = new ArrayList<>();
          if (entry.getValue().isArray()) {
            entry.getValue().forEach(t -> tags.add(t.asText("")));
          }
          List<ServiceInstanceView> instances = listInstances(config, serviceId);
          int healthy =
              (int) instances.stream().filter(i -> i.healthStatus() == HealthStatus.UP).count();
          HealthStatus status =
              instances.isEmpty()
                  ? HealthStatus.DOWN
                  : healthy == instances.size()
                      ? HealthStatus.UP
                      : healthy > 0 ? HealthStatus.DEGRADED : HealthStatus.DOWN;
          int capCount =
              (int)
                  instances.stream()
                      .flatMap(i -> i.capabilities().stream())
                      .distinct()
                      .count();
          out.add(
              new ServiceSummaryView(
                  serviceId,
                  status,
                  healthy,
                  instances.size(),
                  capCount,
                  registryType().name(),
                  tags,
                  instances));
        }
      }
    } catch (java.io.IOException | RuntimeException ignored) {
      return List.of();
    }
    return out;
  }

  @Override
  public List<ServiceInstanceView> listInstances(
      final ProviderRuntimeConfig config, final String serviceId) {
    String base = resolveBaseUrl(config);
    if (base == null || serviceId == null || serviceId.isBlank()) {
      return List.of();
    }
    String encoded = URLEncoder.encode(serviceId.trim(), StandardCharsets.UTF_8).replace("+", "%20");
    var res =
        http.send("GET", base + "/v1/health/service/" + encoded, null, null, consulHeaders(config), null);
    if (!res.is2xx()) {
      return List.of();
    }
    List<ServiceInstanceView> instances = new ArrayList<>();
    try {
      JsonNode array = mapper.readTree(res.body());
      if (array.isArray()) {
        for (JsonNode entry : array) {
          JsonNode svc = entry.path("Service");
          JsonNode node = entry.path("Node");
          String host = svc.path("Address").asText("");
          if (host.isBlank()) {
            host = node.path("Address").asText("127.0.0.1");
          }
          int port = svc.path("Port").asInt(80);
          String instanceId = svc.path("ID").asText(serviceId + ":" + host + ":" + port);
          Map<String, String> meta = new LinkedHashMap<>();
          JsonNode metaNode = svc.path("Meta");
          if (metaNode.isObject()) {
            metaNode.properties().forEach(e -> meta.put(e.getKey(), e.getValue().asText("")));
          }
          boolean secure = "https".equalsIgnoreCase(meta.getOrDefault("secure", "false"));
          List<String> caps = parseChunkedCapabilities(meta);
          HealthStatus health = parseConsulChecks(entry.path("Checks"));
          String uri = (secure ? "https://" : "http://") + host + ":" + port;
          instances.add(
              new ServiceInstanceView(
                  serviceId, instanceId, host, port, secure, uri, health, caps, meta));
        }
      }
    } catch (java.io.IOException | RuntimeException ignored) {
      return List.of();
    }
    return instances;
  }

  @Override
  public ServiceInstanceMetricsView probeInstanceMetrics(
      final ProviderRuntimeConfig config, final ServiceInstanceView instance) {
    Instant now = Instant.now();
    String base = instance.uri();
    Map<String, Object> healthDetails = new LinkedHashMap<>();
    HealthStatus healthStatus = instance.healthStatus();
    var healthRes = http.send("GET", base + "/actuator/health", null, null, Map.of(), null);
    if (healthRes.is2xx()) {
      try {
        JsonNode root = mapper.readTree(healthRes.body());
        String statusText = root.path("status").asText("UNKNOWN").toUpperCase(Locale.ROOT);
        healthStatus = mapActuatorStatus(statusText);
        @SuppressWarnings("unchecked")
        Map<String, Object> parsed = mapper.convertValue(root, Map.class);
        healthDetails.putAll(parsed);
      } catch (java.io.IOException | RuntimeException ignored) {
        // Keep registry health status
      }
    }
    Double usedBytes = fetchMetricValue(base, "jvm.memory.used");
    Double maxBytes = fetchMetricValue(base, "jvm.memory.max");
    Double cpuUsage = fetchMetricValue(base, "process.cpu.usage");
    Double uptimeSec = fetchMetricValue(base, "process.uptime");
    Double threadsLive = fetchMetricValue(base, "jvm.threads.live");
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

  private @Nullable Double fetchMetricValue(final String baseUrl, final String metricName) {
    var res = http.send("GET", baseUrl + "/actuator/metrics/" + metricName, null, null, Map.of(), null);
    if (!res.is2xx()) {
      return null;
    }
    try {
      JsonNode root = mapper.readTree(res.body());
      JsonNode measurements = root.path("measurements");
      if (measurements.isArray() && !measurements.isEmpty()) {
        return measurements.get(0).path("value").asDouble();
      }
    } catch (Exception ignored) {
      return null;
    }
    return null;
  }

  private static HealthStatus parseConsulChecks(final JsonNode checks) {
    if (!checks.isArray() || checks.isEmpty()) {
      return HealthStatus.UNKNOWN;
    }
    boolean hasWarning = false;
    for (JsonNode check : checks) {
      String status = check.path("Status").asText("");
      if ("critical".equalsIgnoreCase(status)) {
        return HealthStatus.DOWN;
      }
      if ("warning".equalsIgnoreCase(status)) {
        hasWarning = true;
      }
    }
    return hasWarning ? HealthStatus.DEGRADED : HealthStatus.UP;
  }

  private static List<String> parseChunkedCapabilities(final Map<String, String> meta) {
    if (meta == null || meta.isEmpty()) {
      return List.of();
    }
    List<String> out = new ArrayList<>();
    for (String key : new java.util.TreeSet<>(meta.keySet())) {
      if (!"sp-router-capabilities".equals(key) && !key.startsWith("sp-router-capabilities-")) {
        continue;
      }
      String raw = meta.get(key);
      if (raw == null || raw.isBlank()) {
        continue;
      }
      for (String part : raw.split(",")) {
        String trimmed = part.trim();
        if (!trimmed.isEmpty()) {
          out.add(trimmed);
        }
      }
    }
    return out;
  }

  private static Map<String, String> consulHeaders(final ProviderRuntimeConfig config) {
    if (config.secret() != null && !config.secret().isBlank()) {
      return Map.of("X-Consul-Token", config.secret());
    }
    return Map.of();
  }

  private static @Nullable String resolveBaseUrl(final ProviderRuntimeConfig config) {
    String ep = InfraActorAccess.trimToNull(config.endpoint());
    if (ep == null) {
      return null;
    }
    return ep.endsWith("/") ? ep.substring(0, ep.length() - 1) : ep;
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
}
