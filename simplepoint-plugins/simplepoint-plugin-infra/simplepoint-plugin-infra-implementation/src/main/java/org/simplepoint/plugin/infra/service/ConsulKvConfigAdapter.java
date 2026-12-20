package org.simplepoint.plugin.infra.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.InfraException;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigCenterType;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigFormat;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConnectionTestResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderRuntimeConfig;
import org.simplepoint.plugin.infra.api.model.InfraModels.RefreshConfigResult;
import org.simplepoint.plugin.infra.api.spi.ConfigCenterProvider;
import org.springframework.stereotype.Component;

/**
 * First-party {@link ConfigCenterProvider} mapping the unified 3D key model ({@code namespace /
 * group / dataId}) onto HashiCorp Consul KV paths ({@code {prefix}/{namespace}/{group}/{dataId}}).
 */
@Component
class ConsulKvConfigAdapter implements ConfigCenterProvider {

  private final InfraHttpClientSupport http;
  private final ObjectMapper mapper = new ObjectMapper();

  ConsulKvConfigAdapter(final InfraHttpClientSupport http) {
    this.http = http;
  }

  @Override
  public ConfigCenterType configCenterType() {
    return ConfigCenterType.CONSUL_KV;
  }

  @Override
  public String displayName() {
    return "HashiCorp Consul KV";
  }

  @Override
  public ProviderConnectionTestResult testConnection(final ProviderRuntimeConfig config) {
    Instant now = Instant.now();
    String base = resolveBaseUrl(config);
    if (base == null) {
      return new ProviderConnectionTestResult(
          config.code(), configCenterType().name(), HealthStatus.UNKNOWN, 0L, "未配置 Consul KV 端点", now);
    }
    var res = http.send("GET", base + "/v1/status/leader", null, null, consulHeaders(config), null);
    if (res.is2xx()) {
      return new ProviderConnectionTestResult(
          config.code(), configCenterType().name(), HealthStatus.UP, res.latencyMs(), "Consul KV 连接正常", now);
    }
    return new ProviderConnectionTestResult(
        config.code(),
        configCenterType().name(),
        HealthStatus.DOWN,
        res.latencyMs(),
        res.transportError() != null ? "连接失败: " + res.transportError() : "HTTP " + res.statusCode(),
        now);
  }

  @Override
  public List<RawConfigEntry> listEntries(
      final ProviderRuntimeConfig config,
      final @Nullable String namespace,
      final @Nullable String groupName,
      final @Nullable String keyword) {
    String base = resolveBaseUrl(config);
    if (base == null) {
      return List.of();
    }
    String prefix = rootPrefix(config);
    String url = base + "/v1/kv/" + prefix + "?recurse=true";
    var res = http.send("GET", url, null, null, consulHeaders(config), null);
    if (!res.is2xx()) {
      return List.of();
    }
    String nsFilter = InfraActorAccess.trimToNull(namespace);
    String grpFilter = InfraActorAccess.trimToNull(groupName);
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<RawConfigEntry> out = new ArrayList<>();
    try {
      JsonNode array = mapper.readTree(res.body());
      if (array.isArray()) {
        for (JsonNode item : array) {
          String fullKey = item.path("Key").asText("");
          if (fullKey.endsWith("/")) {
            continue;
          }
          String relative =
              fullKey.startsWith(prefix + "/") ? fullKey.substring(prefix.length() + 1) : fullKey;
          String[] parts = relative.split("/", 3);
          String ns;
          String grp;
          String dataId;
          if (parts.length == 3) {
            ns = parts[0];
            grp = parts[1];
            dataId = parts[2];
          } else if (parts.length == 2) {
            ns = "default";
            grp = parts[0];
            dataId = parts[1];
          } else {
            ns = "default";
            grp = "DEFAULT_GROUP";
            dataId = relative;
          }
          if (nsFilter != null && !nsFilter.equals(ns)) {
            continue;
          }
          if (grpFilter != null && !grpFilter.equals(grp)) {
            continue;
          }
          if (!kw.isEmpty()
              && !dataId.toLowerCase(Locale.ROOT).contains(kw)
              && !grp.toLowerCase(Locale.ROOT).contains(kw)
              && !ns.toLowerCase(Locale.ROOT).contains(kw)) {
            continue;
          }
          String decoded = decodeBase64(item.path("Value").asText(null));
          out.add(new RawConfigEntry(ns, grp, dataId, inferFormat(dataId), decoded));
        }
      }
    } catch (java.io.IOException | RuntimeException ignored) {
      return List.of();
    }
    return out;
  }

  @Override
  public Optional<RawConfigEntry> getEntry(
      final ProviderRuntimeConfig config,
      final String namespace,
      final String groupName,
      final String dataId) {
    String base = resolveBaseUrl(config);
    if (base == null) {
      return Optional.empty();
    }
    String keyPath = buildKeyPath(config, namespace, groupName, dataId);
    var res = http.send("GET", base + "/v1/kv/" + keyPath, null, null, consulHeaders(config), null);
    if (!res.is2xx()) {
      return Optional.empty();
    }
    try {
      JsonNode array = mapper.readTree(res.body());
      if (array.isArray() && !array.isEmpty()) {
        String decoded = decodeBase64(array.get(0).path("Value").asText(null));
        return Optional.of(new RawConfigEntry(namespace, groupName, dataId, inferFormat(dataId), decoded));
      }
    } catch (Exception ignored) {
      return Optional.empty();
    }
    return Optional.empty();
  }

  @Override
  public void putEntry(
      final ProviderRuntimeConfig config,
      final String namespace,
      final String groupName,
      final String dataId,
      final ConfigFormat format,
      final String content) {
    String base = requireBaseUrl(config);
    String keyPath = buildKeyPath(config, namespace, groupName, dataId);
    var res =
        http.send(
            "PUT",
            base + "/v1/kv/" + keyPath,
            null,
            null,
            consulHeaders(config),
            content == null ? "" : content);
    if (!res.is2xx()) {
      throw new InfraException(
          502,
          "INFRA_CONFIG_WRITE_FAILED",
          "infra.error.configWriteFailed",
          "写入 Consul KV 配置失败，请检查端点连通性与 ACL Token 权限");
    }
  }

  @Override
  public boolean deleteEntry(
      final ProviderRuntimeConfig config,
      final String namespace,
      final String groupName,
      final String dataId) {
    String base = requireBaseUrl(config);
    String keyPath = buildKeyPath(config, namespace, groupName, dataId);
    var res =
        http.send("DELETE", base + "/v1/kv/" + keyPath, null, null, consulHeaders(config), null);
    if (!res.is2xx()) {
      throw new InfraException(
          502,
          "INFRA_CONFIG_DELETE_FAILED",
          "infra.error.configDeleteFailed",
          "删除 Consul KV 配置失败，请检查端点连通性与 ACL Token 权限");
    }
    return true;
  }

  @Override
  public RefreshConfigResult triggerRefresh(
      final ProviderRuntimeConfig config, final @Nullable String targetService) {
    return new RefreshConfigResult(
        config.code(),
        targetService,
        true,
        "Consul KV 变更已提交，已启用 Watch 的微服务实例将在轮询周期内感知刷新");
  }

  private static String buildKeyPath(
      final ProviderRuntimeConfig config,
      final String namespace,
      final String groupName,
      final String dataId) {
    return rootPrefix(config) + "/" + namespace + "/" + groupName + "/" + dataId;
  }

  private static String rootPrefix(final ProviderRuntimeConfig config) {
    String configured = InfraActorAccess.trimToNull(config.namespaceOrVhost());
    if (configured == null) {
      return "config";
    }
    String cleaned = configured.replaceAll("^/+|/+$", "");
    return cleaned.isEmpty() ? "config" : cleaned;
  }

  private static ConfigFormat inferFormat(final String dataId) {
    String lower = dataId.toLowerCase(Locale.ROOT);
    if (lower.endsWith(".yml") || lower.endsWith(".yaml")) {
      return ConfigFormat.YAML;
    }
    if (lower.endsWith(".json")) {
      return ConfigFormat.JSON;
    }
    if (lower.endsWith(".properties")) {
      return ConfigFormat.PROPERTIES;
    }
    return ConfigFormat.TEXT;
  }

  private static String decodeBase64(final @Nullable String value) {
    if (value == null || value.isBlank()) {
      return "";
    }
    return new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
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

  private String requireBaseUrl(final ProviderRuntimeConfig config) {
    String base = resolveBaseUrl(config);
    if (base == null) {
      throw new InfraException(
          400,
          "INFRA_CONFIG_NOT_CONFIGURED",
          "infra.error.configNotConfigured",
          "尚未配置可用的 Consul KV 端点");
    }
    return http.validateEndpoint(base);
  }
}
