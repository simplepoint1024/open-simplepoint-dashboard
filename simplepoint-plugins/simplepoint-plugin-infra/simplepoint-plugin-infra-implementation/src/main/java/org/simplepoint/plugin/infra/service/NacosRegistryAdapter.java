package org.simplepoint.plugin.infra.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.InfraException;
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
 * Production {@link ServiceRegistryProvider} querying Alibaba Nacos OpenAPI ({@code
 * /nacos/v1/auth/login}, {@code /nacos/v1/ns/service/list}, {@code /nacos/v1/ns/instance/list}, and
 * {@code /nacos/v1/console/health/readiness}) strictly outside database transactions.
 */
@Component
class NacosRegistryAdapter implements ServiceRegistryProvider {

  private static final int MAX_SERVICES_PAGE_SIZE = 200;

  private final InfraHttpClientSupport http;
  private final ObjectMapper mapper = new ObjectMapper();

  NacosRegistryAdapter(final InfraHttpClientSupport http) {
    this.http = http;
  }

  @Override
  public ServiceRegistryType registryType() {
    return ServiceRegistryType.NACOS;
  }

  @Override
  public String displayName() {
    return "Alibaba Nacos";
  }

  @Override
  public ProviderConnectionTestResult testConnection(final ProviderRuntimeConfig config) {
    Instant now = Instant.now();
    String base = resolveNacosBaseOrNull(config);
    if (base == null) {
      return new ProviderConnectionTestResult(
          config.code(), registryType().name(), HealthStatus.UNKNOWN, 0L, "未配置合法的 Nacos 端点地址", now);
    }
    AuthResult auth = authenticate(base, config);
    if (!auth.success()) {
      return new ProviderConnectionTestResult(
          config.code(), registryType().name(), HealthStatus.DOWN, auth.latencyMs(), auth.error(), now);
    }
    Map<String, String> headers = tokenHeaders(auth.token());
    String readinessUrl = appendToken(base + "/v1/console/health/readiness", auth.token());
    var res = http.send("GET", readinessUrl, null, null, headers, null);
    if (res.is2xx()) {
      return new ProviderConnectionTestResult(
          config.code(),
          registryType().name(),
          HealthStatus.UP,
          res.latencyMs(),
          "Nacos 注册中心连接正常",
          now);
    }
    if (res.statusCode() == 404) {
      String probeUrl = buildServiceListUrl(base, config, auth.token(), 1, 1);
      var probe = http.send("GET", probeUrl, null, null, headers, null);
      if (probe.is2xx()) {
        return new ProviderConnectionTestResult(
            config.code(),
            registryType().name(),
            HealthStatus.UP,
            probe.latencyMs(),
            "Nacos 注册中心连接正常",
            now);
      }
      return new ProviderConnectionTestResult(
          config.code(),
          registryType().name(),
          HealthStatus.DOWN,
          probe.latencyMs(),
          probe.transportError() != null
              ? "连接失败: " + probe.transportError()
              : "HTTP " + probe.statusCode(),
          now);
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
    String base = resolveNacosBaseOrNull(config);
    if (base == null) {
      return List.of();
    }
    AuthResult auth = authenticate(base, config);
    if (!auth.success()) {
      return List.of();
    }
    String url = buildServiceListUrl(base, config, auth.token(), 1, MAX_SERVICES_PAGE_SIZE);
    var res = http.send("GET", url, null, null, tokenHeaders(auth.token()), null);
    if (!res.is2xx()) {
      return List.of();
    }
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<ServiceSummaryView> out = new ArrayList<>();
    try {
      JsonNode root = mapper.readTree(res.body());
      JsonNode doms = root.path("doms");
      if (!doms.isArray()) {
        doms = root.path("serviceList");
      }
      if (doms.isArray()) {
        for (JsonNode svcNode : doms) {
          String serviceId =
              svcNode.isTextual() ? svcNode.asText("") : svcNode.path("name").asText("");
          if (serviceId.isBlank()) {
            continue;
          }
          if (!kw.isEmpty() && !serviceId.toLowerCase(Locale.ROOT).contains(kw)) {
            continue;
          }
          List<ServiceInstanceView> instances =
              listInstancesInternal(base, config, auth.token(), serviceId);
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
          Set<String> tags = new LinkedHashSet<>();
          for (ServiceInstanceView inst : instances) {
            String cluster = inst.metadata().get("clusterName");
            if (cluster != null && !cluster.isBlank()) {
              tags.add(cluster);
            }
          }
          out.add(
              new ServiceSummaryView(
                  serviceId,
                  status,
                  healthy,
                  instances.size(),
                  capCount,
                  registryType().name(),
                  List.copyOf(tags),
                  instances));
        }
      }
    } catch (IOException | RuntimeException ignored) {
      return List.of();
    }
    return out;
  }

  @Override
  public List<ServiceInstanceView> listInstances(
      final ProviderRuntimeConfig config, final String serviceId) {
    String base = resolveNacosBaseOrNull(config);
    if (base == null || serviceId == null || serviceId.isBlank()) {
      return List.of();
    }
    AuthResult auth = authenticate(base, config);
    if (!auth.success()) {
      return List.of();
    }
    return listInstancesInternal(base, config, auth.token(), serviceId.trim());
  }

  @Override
  public ServiceInstanceMetricsView probeInstanceMetrics(
      final ProviderRuntimeConfig config, final ServiceInstanceView instance) {
    return http.probeActuatorMetrics(mapper, instance);
  }

  private List<ServiceInstanceView> listInstancesInternal(
      final String base,
      final ProviderRuntimeConfig config,
      final @Nullable String token,
      final String serviceId) {
    StringBuilder url =
        new StringBuilder(base)
            .append("/v1/ns/instance/list?serviceName=")
            .append(InfraHttpClientSupport.encodeQuery(serviceId));
    String groupName = resolveGroupName(config);
    if (groupName != null) {
      url.append("&groupName=").append(InfraHttpClientSupport.encodeQuery(groupName));
    }
    String namespaceId = resolveNamespaceId(config);
    if (namespaceId != null) {
      url.append("&namespaceId=").append(InfraHttpClientSupport.encodeQuery(namespaceId));
    }
    if (token != null && !token.isBlank()) {
      url.append("&accessToken=").append(InfraHttpClientSupport.encodeQuery(token));
    }
    var res = http.send("GET", url.toString(), null, null, tokenHeaders(token), null);
    if (!res.is2xx()) {
      return List.of();
    }
    List<ServiceInstanceView> instances = new ArrayList<>();
    try {
      JsonNode root = mapper.readTree(res.body());
      JsonNode hosts = root.path("hosts");
      if (hosts.isArray()) {
        for (JsonNode hostNode : hosts) {
          String ip = hostNode.path("ip").asText("127.0.0.1");
          int port = hostNode.path("port").asInt(80);
          String instanceId = hostNode.path("instanceId").asText(serviceId + ":" + ip + ":" + port);
          Map<String, String> meta = new LinkedHashMap<>();
          JsonNode metaNode = hostNode.path("metadata");
          if (metaNode.isObject()) {
            metaNode.properties().forEach(e -> meta.put(e.getKey(), e.getValue().asText("")));
          }
          String clusterName = hostNode.path("clusterName").asText("");
          if (!clusterName.isBlank()) {
            meta.putIfAbsent("clusterName", clusterName);
          }
          boolean secure =
              "true".equalsIgnoreCase(meta.getOrDefault("secure", "false"))
                  || "https".equalsIgnoreCase(meta.getOrDefault("protocol", ""));
          boolean healthy = hostNode.path("healthy").asBoolean(true);
          boolean enabled = hostNode.path("enabled").asBoolean(true);
          HealthStatus healthStatus =
              !healthy ? HealthStatus.DOWN : (enabled ? HealthStatus.UP : HealthStatus.DEGRADED);
          List<String> caps = parseChunkedCapabilities(meta);
          String uri = (secure ? "https://" : "http://") + ip + ":" + port;
          instances.add(
              new ServiceInstanceView(
                  serviceId, instanceId, ip, port, secure, uri, healthStatus, caps, meta));
        }
      }
    } catch (IOException | RuntimeException ignored) {
      return List.of();
    }
    return instances;
  }

  private AuthResult authenticate(final String nacosBase, final ProviderRuntimeConfig config) {
    String user = InfraActorAccess.trimToNull(config.username());
    String secret = InfraActorAccess.trimToNull(config.secret());
    if (user == null) {
      return new AuthResult(true, secret, 0L, null);
    }
    String form =
        "username="
            + InfraHttpClientSupport.encodeQuery(user)
            + "&password="
            + InfraHttpClientSupport.encodeQuery(secret == null ? "" : secret);
    var res =
        http.send(
            "POST",
            nacosBase + "/v1/auth/login",
            null,
            null,
            Map.of("Content-Type", "application/x-www-form-urlencoded"),
            form);
    if (!res.is2xx()) {
      String err =
          res.transportError() != null
              ? "Nacos 登录失败: " + res.transportError()
              : "Nacos 认证失败: HTTP " + res.statusCode();
      return new AuthResult(false, null, res.latencyMs(), err);
    }
    try {
      JsonNode node = mapper.readTree(res.body());
      String token = InfraActorAccess.trimToNull(node.path("accessToken").asText(null));
      if (token == null) {
        return new AuthResult(false, null, res.latencyMs(), "Nacos 登录响应缺少 accessToken");
      }
      return new AuthResult(true, token, res.latencyMs(), null);
    } catch (IOException | RuntimeException ex) {
      return new AuthResult(false, null, res.latencyMs(), "Nacos 登录响应解析失败");
    }
  }

  private @Nullable String resolveNacosBaseOrNull(final ProviderRuntimeConfig config) {
    String raw = InfraActorAccess.trimToNull(config.endpoint());
    if (raw == null) {
      return null;
    }
    try {
      String validated = http.validateEndpoint(raw);
      return validated.endsWith("/nacos") ? validated : validated + "/nacos";
    } catch (InfraException ex) {
      return null;
    }
  }

  private static String buildServiceListUrl(
      final String base,
      final ProviderRuntimeConfig config,
      final @Nullable String token,
      final int pageNo,
      final int pageSize) {
    StringBuilder url =
        new StringBuilder(base)
            .append("/v1/ns/service/list?pageNo=")
            .append(pageNo)
            .append("&pageSize=")
            .append(pageSize);
    String groupName = resolveGroupName(config);
    if (groupName != null) {
      url.append("&groupName=").append(InfraHttpClientSupport.encodeQuery(groupName));
    }
    String namespaceId = resolveNamespaceId(config);
    if (namespaceId != null) {
      url.append("&namespaceId=").append(InfraHttpClientSupport.encodeQuery(namespaceId));
    }
    if (token != null && !token.isBlank()) {
      url.append("&accessToken=").append(InfraHttpClientSupport.encodeQuery(token));
    }
    return url.toString();
  }

  private static String appendToken(final String url, final @Nullable String token) {
    if (token == null || token.isBlank()) {
      return url;
    }
    String sep = url.contains("?") ? "&" : "?";
    return url + sep + "accessToken=" + InfraHttpClientSupport.encodeQuery(token);
  }

  private static Map<String, String> tokenHeaders(final @Nullable String token) {
    if (token == null || token.isBlank()) {
      return Map.of();
    }
    return Map.of("accessToken", token);
  }

  private static @Nullable String resolveNamespaceId(final ProviderRuntimeConfig config) {
    String ns = InfraActorAccess.trimToNull(config.namespaceOrVhost());
    if (ns == null || "public".equalsIgnoreCase(ns)) {
      return null;
    }
    return ns;
  }

  private static @Nullable String resolveGroupName(final ProviderRuntimeConfig config) {
    Object grp = config.options().get("groupName");
    if (grp == null) {
      grp = config.options().get("group");
    }
    return grp == null ? null : InfraActorAccess.trimToNull(String.valueOf(grp));
  }

  private static List<String> parseChunkedCapabilities(final Map<String, String> meta) {
    if (meta == null || meta.isEmpty()) {
      return List.of();
    }
    List<String> out = new ArrayList<>();
    for (String key : new TreeSet<>(meta.keySet())) {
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

  private record AuthResult(
      boolean success, @Nullable String token, long latencyMs, @Nullable String error) {}
}
