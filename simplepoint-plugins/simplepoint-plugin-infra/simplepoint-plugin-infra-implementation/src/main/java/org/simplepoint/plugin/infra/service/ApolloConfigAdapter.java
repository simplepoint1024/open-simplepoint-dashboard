package org.simplepoint.plugin.infra.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * Production {@link ConfigCenterProvider} backed by Ctrip Apollo OpenAPI v1 ({@code
 * /openapi/v1/envs/{env}/apps/{appId}/clusters/{cluster}/namespaces/{ns}}) using raw {@code
 * Authorization: <token>} authentication, item upsert, namespace release, and item deletion.
 */
@Component
class ApolloConfigAdapter implements ConfigCenterProvider {

  private final InfraHttpClientSupport http;
  private final ObjectMapper mapper = new ObjectMapper();

  ApolloConfigAdapter(final InfraHttpClientSupport http) {
    this.http = http;
  }

  @Override
  public ConfigCenterType configCenterType() {
    return ConfigCenterType.APOLLO;
  }

  @Override
  public String displayName() {
    return "Ctrip Apollo OpenAPI";
  }

  @Override
  public ProviderConnectionTestResult testConnection(final ProviderRuntimeConfig config) {
    Instant now = Instant.now();
    String base = resolveBaseOrNull(config);
    if (base == null) {
      return new ProviderConnectionTestResult(
          config.code(), configCenterType().name(), HealthStatus.UNKNOWN, 0L, "未配置合法的 Apollo 端点地址", now);
    }
    ApolloCoordinates coords = resolveCoordinates(config, null, null);
    String url = namespaceUrl(base, coords);
    var res = http.send("GET", url, null, null, apolloHeaders(config, false), null);
    if (res.is2xx()) {
      return new ProviderConnectionTestResult(
          config.code(),
          configCenterType().name(),
          HealthStatus.UP,
          res.latencyMs(),
          "Apollo OpenAPI 连接正常",
          now);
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
    String base = resolveBaseOrNull(config);
    if (base == null) {
      return List.of();
    }
    ApolloCoordinates coords = resolveCoordinates(config, namespace, groupName);
    var res = http.send("GET", namespaceUrl(base, coords), null, null, apolloHeaders(config, false), null);
    if (!res.is2xx()) {
      return List.of();
    }
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<RawConfigEntry> out = new ArrayList<>();
    try {
      JsonNode root = mapper.readTree(res.body());
      String nsName = root.path("namespaceName").asText(coords.namespace());
      String clusterName = root.path("clusterName").asText(coords.cluster());
      String nsFormat = root.path("format").asText(null);
      JsonNode items = root.path("items");
      if (items.isArray()) {
        for (JsonNode item : items) {
          String key = item.path("key").asText("");
          if (key.isBlank()) {
            continue;
          }
          if (!kw.isEmpty()
              && !key.toLowerCase(Locale.ROOT).contains(kw)
              && !nsName.toLowerCase(Locale.ROOT).contains(kw)
              && !clusterName.toLowerCase(Locale.ROOT).contains(kw)) {
            continue;
          }
          String value = item.path("value").asText("");
          ConfigFormat fmt = inferFormat(nsFormat, nsName, key);
          out.add(new RawConfigEntry(nsName, clusterName, key, fmt, value));
        }
      }
    } catch (IOException | RuntimeException ignored) {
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
    String base = resolveBaseOrNull(config);
    if (base == null) {
      return Optional.empty();
    }
    ApolloCoordinates coords = resolveCoordinates(config, namespace, groupName);
    String url =
        namespaceUrl(base, coords) + "/items/" + InfraHttpClientSupport.encodeSegment(dataId);
    var res = http.send("GET", url, null, null, apolloHeaders(config, false), null);
    if (!res.is2xx()) {
      return Optional.empty();
    }
    try {
      JsonNode item = mapper.readTree(res.body());
      String key = item.path("key").asText(dataId);
      String value = item.path("value").asText("");
      return Optional.of(
          new RawConfigEntry(
              coords.namespace(),
              coords.cluster(),
              key,
              inferFormat(null, coords.namespace(), key),
              value));
    } catch (IOException | RuntimeException ignored) {
      return Optional.empty();
    }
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
    ApolloCoordinates coords = resolveCoordinates(config, namespace, groupName);
    String operator = resolveOperator(config);
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("key", dataId);
    payload.put("value", content == null ? "" : content);
    payload.put("comment", "Updated via SimplePoint Infra");
    payload.put("dataChangeCreatedBy", operator);
    payload.put("dataChangeLastModifiedBy", operator);
    try {
      String upsertUrl =
          namespaceUrl(base, coords)
              + "/items/"
              + InfraHttpClientSupport.encodeSegment(dataId)
              + "?createIfNotExists=true";
      var upsertRes =
          http.send(
              "PUT",
              upsertUrl,
              null,
              null,
              apolloHeaders(config, true),
              mapper.writeValueAsString(payload));
      if (!upsertRes.is2xx()) {
        throw new InfraException(
            502,
            "INFRA_CONFIG_WRITE_FAILED",
            "infra.error.configWriteFailed",
            "写入 Apollo 配置项失败，请检查 OpenAPI Token 与命名空间权限");
      }
      if (isAutoReleaseEnabled(config)) {
        releaseNamespace(base, config, coords, operator);
      }
    } catch (InfraException ex) {
      throw ex;
    } catch (IOException | RuntimeException ex) {
      throw new InfraException(
          502, "INFRA_CONFIG_WRITE_FAILED", "infra.error.configWriteFailed", "序列化 Apollo 配置请求失败");
    }
  }

  @Override
  public boolean deleteEntry(
      final ProviderRuntimeConfig config,
      final String namespace,
      final String groupName,
      final String dataId) {
    String base = requireBaseUrl(config);
    ApolloCoordinates coords = resolveCoordinates(config, namespace, groupName);
    String operator = resolveOperator(config);
    String url =
        namespaceUrl(base, coords)
            + "/items/"
            + InfraHttpClientSupport.encodeSegment(dataId)
            + "?operator="
            + InfraHttpClientSupport.encodeQuery(operator);
    var res = http.send("DELETE", url, null, null, apolloHeaders(config, false), null);
    if (!res.is2xx()) {
      throw new InfraException(
          502,
          "INFRA_CONFIG_DELETE_FAILED",
          "infra.error.configDeleteFailed",
          "删除 Apollo 配置项失败，请检查 OpenAPI Token 与操作人权限");
    }
    return true;
  }

  @Override
  public RefreshConfigResult triggerRefresh(
      final ProviderRuntimeConfig config, final @Nullable String targetService) {
    String base = resolveBaseOrNull(config);
    if (base == null) {
      return new RefreshConfigResult(
          config.code(), targetService, false, "未配置合法的 Apollo OpenAPI 端点");
    }
    ApolloCoordinates coords = resolveCoordinates(config, null, null);
    String operator = resolveOperator(config);
    try {
      releaseNamespace(base, config, coords, operator);
      return new RefreshConfigResult(
          config.code(),
          targetService,
          true,
          "Apollo 命名空间 " + coords.namespace() + " 已触发发布，客户端将通过长轮询即时拉取生效");
    } catch (InfraException ex) {
      return new RefreshConfigResult(config.code(), targetService, false, ex.getMessage());
    }
  }

  private void releaseNamespace(
      final String base,
      final ProviderRuntimeConfig config,
      final ApolloCoordinates coords,
      final String operator) {
    Map<String, Object> releaseBody = new LinkedHashMap<>();
    releaseBody.put("releaseTitle", "simplepoint-" + Instant.now().toEpochMilli());
    releaseBody.put("releaseComment", "Published via SimplePoint Infra");
    releaseBody.put("releasedBy", operator);
    try {
      String url = namespaceUrl(base, coords) + "/releases";
      var res =
          http.send(
              "POST",
              url,
              null,
              null,
              apolloHeaders(config, true),
              mapper.writeValueAsString(releaseBody));
      if (!res.is2xx()) {
        throw new InfraException(
            502,
            "INFRA_CONFIG_RELEASE_FAILED",
            "infra.error.configReleaseFailed",
            "发布 Apollo 命名空间失败，请检查发布权限与 OpenAPI Token");
      }
    } catch (InfraException ex) {
      throw ex;
    } catch (IOException | RuntimeException ex) {
      throw new InfraException(
          502,
          "INFRA_CONFIG_RELEASE_FAILED",
          "infra.error.configReleaseFailed",
          "序列化 Apollo 发布请求失败");
    }
  }

  private static String namespaceUrl(final String base, final ApolloCoordinates coords) {
    return base
        + "/openapi/v1/envs/"
        + InfraHttpClientSupport.encodeSegment(coords.env())
        + "/apps/"
        + InfraHttpClientSupport.encodeSegment(coords.appId())
        + "/clusters/"
        + InfraHttpClientSupport.encodeSegment(coords.cluster())
        + "/namespaces/"
        + InfraHttpClientSupport.encodeSegment(coords.namespace());
  }

  private static ApolloCoordinates resolveCoordinates(
      final ProviderRuntimeConfig config,
      final @Nullable String namespace,
      final @Nullable String groupName) {
    String env = optString(config, "env", "DEV");
    String fallbackApp =
        InfraActorAccess.trimToNull(config.namespaceOrVhost()) != null
            ? config.namespaceOrVhost().trim()
            : "default";
    String appId = optString(config, "appId", fallbackApp);
    String defaultCluster = optString(config, "cluster", "default");
    String defaultNamespace = optString(config, "namespace", "application");
    String effectiveCluster =
        InfraActorAccess.trimToNull(groupName) != null ? groupName.trim() : defaultCluster;
    String effectiveNs =
        InfraActorAccess.trimToNull(namespace) != null ? namespace.trim() : defaultNamespace;
    return new ApolloCoordinates(env, appId, effectiveCluster, effectiveNs);
  }

  private static String resolveOperator(final ProviderRuntimeConfig config) {
    String username = InfraActorAccess.trimToNull(config.username());
    if (username != null) {
      return username;
    }
    return optString(config, "operator", "apollo");
  }

  private static boolean isAutoReleaseEnabled(final ProviderRuntimeConfig config) {
    Object val = config.options().get("autoRelease");
    if (val instanceof Boolean b) {
      return b;
    }
    if (val != null) {
      return !"false".equalsIgnoreCase(String.valueOf(val).trim());
    }
    return true;
  }

  private static String optString(
      final ProviderRuntimeConfig config, final String key, final String fallback) {
    Object val = config.options().get(key);
    if (val == null) {
      return fallback;
    }
    String trimmed = InfraActorAccess.trimToNull(String.valueOf(val));
    return trimmed == null ? fallback : trimmed;
  }

  private static Map<String, String> apolloHeaders(
      final ProviderRuntimeConfig config, final boolean jsonBody) {
    Map<String, String> headers = new LinkedHashMap<>();
    String token = InfraActorAccess.trimToNull(config.secret());
    if (token != null) {
      headers.put("Authorization", token);
    }
    if (jsonBody) {
      headers.put("Content-Type", "application/json;charset=UTF-8");
    }
    return headers;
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
          "INFRA_CONFIG_NOT_CONFIGURED",
          "infra.error.configNotConfigured",
          "尚未配置可用的 Apollo OpenAPI 端点");
    }
    return http.validateEndpoint(ep);
  }

  private static ConfigFormat inferFormat(
      final @Nullable String nsFormat, final String namespaceName, final String key) {
    if (nsFormat != null && !nsFormat.isBlank()) {
      String lower = nsFormat.trim().toLowerCase(Locale.ROOT);
      if ("yaml".equals(lower) || "yml".equals(lower)) {
        return ConfigFormat.YAML;
      }
      if ("json".equals(lower)) {
        return ConfigFormat.JSON;
      }
      if ("properties".equals(lower)) {
        return ConfigFormat.PROPERTIES;
      }
    }
    String target = (namespaceName + " " + key).toLowerCase(Locale.ROOT);
    if (target.contains(".yaml") || target.contains(".yml")) {
      return ConfigFormat.YAML;
    }
    if (target.contains(".json")) {
      return ConfigFormat.JSON;
    }
    return ConfigFormat.PROPERTIES;
  }

  private record ApolloCoordinates(String env, String appId, String cluster, String namespace) {}
}
