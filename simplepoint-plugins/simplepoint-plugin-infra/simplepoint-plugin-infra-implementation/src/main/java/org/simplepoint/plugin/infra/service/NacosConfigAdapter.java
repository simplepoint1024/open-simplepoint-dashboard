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
 * Production {@link ConfigCenterProvider} backed by Alibaba Nacos Config OpenAPI ({@code
 * /nacos/v1/cs/configs}) supporting optional {@code /nacos/v1/auth/login} or direct access tokens,
 * namespace/group/dataId 3D mapping, publish, and delete.
 */
@Component
class NacosConfigAdapter implements ConfigCenterProvider {

  private static final int MAX_CONFIG_PAGE_SIZE = 200;

  private final InfraHttpClientSupport http;
  private final ObjectMapper mapper = new ObjectMapper();

  NacosConfigAdapter(final InfraHttpClientSupport http) {
    this.http = http;
  }

  @Override
  public ConfigCenterType configCenterType() {
    return ConfigCenterType.NACOS;
  }

  @Override
  public String displayName() {
    return "Alibaba Nacos Config";
  }

  @Override
  public ProviderConnectionTestResult testConnection(final ProviderRuntimeConfig config) {
    Instant now = Instant.now();
    String base = resolveNacosBaseOrNull(config);
    if (base == null) {
      return new ProviderConnectionTestResult(
          config.code(), configCenterType().name(), HealthStatus.UNKNOWN, 0L, "未配置合法的 Nacos 端点地址", now);
    }
    AuthResult auth = authenticate(base, config);
    if (!auth.success()) {
      return new ProviderConnectionTestResult(
          config.code(), configCenterType().name(), HealthStatus.DOWN, auth.latencyMs(), auth.error(), now);
    }
    Map<String, String> headers = tokenHeaders(auth.token());
    String readinessUrl = appendToken(base + "/v1/console/health/readiness", auth.token());
    var res = http.send("GET", readinessUrl, null, null, headers, null);
    if (res.is2xx()) {
      return new ProviderConnectionTestResult(
          config.code(),
          configCenterType().name(),
          HealthStatus.UP,
          res.latencyMs(),
          "Nacos 配置中心连接正常",
          now);
    }
    if (res.statusCode() == 404) {
      String listUrl = buildListUrl(base, resolveTenant(config, null), null, auth.token(), 1);
      var probe = http.send("GET", listUrl, null, null, headers, null);
      if (probe.is2xx()) {
        return new ProviderConnectionTestResult(
            config.code(),
            configCenterType().name(),
            HealthStatus.UP,
            probe.latencyMs(),
            "Nacos 配置中心连接正常",
            now);
      }
      return new ProviderConnectionTestResult(
          config.code(),
          configCenterType().name(),
          HealthStatus.DOWN,
          probe.latencyMs(),
          probe.transportError() != null
              ? "连接失败: " + probe.transportError()
              : "HTTP " + probe.statusCode(),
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
    String base = resolveNacosBaseOrNull(config);
    if (base == null) {
      return List.of();
    }
    AuthResult auth = authenticate(base, config);
    if (!auth.success()) {
      return List.of();
    }
    String tenant = resolveTenant(config, namespace);
    String grpFilter = InfraActorAccess.trimToNull(groupName);
    String url = buildListUrl(base, tenant, grpFilter, auth.token(), MAX_CONFIG_PAGE_SIZE);
    var res = http.send("GET", url, null, null, tokenHeaders(auth.token()), null);
    if (!res.is2xx()) {
      return List.of();
    }
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<RawConfigEntry> out = new ArrayList<>();
    try {
      JsonNode root = mapper.readTree(res.body());
      JsonNode items = root.path("pageItems");
      if (!items.isArray() && root.isArray()) {
        items = root;
      }
      if (items.isArray()) {
        for (JsonNode item : items) {
          String dataId = item.path("dataId").asText("");
          if (dataId.isBlank()) {
            continue;
          }
          String grp = item.path("group").asText("DEFAULT_GROUP");
          String itemTenant = InfraActorAccess.trimToNull(item.path("tenant").asText(null));
          String effectiveNs =
              itemTenant != null
                  ? itemTenant
                  : (InfraActorAccess.trimToNull(namespace) != null
                      ? namespace.trim()
                      : (tenant.isEmpty() ? "public" : tenant));
          if (grpFilter != null && !grpFilter.equals(grp)) {
            continue;
          }
          if (!kw.isEmpty()
              && !dataId.toLowerCase(Locale.ROOT).contains(kw)
              && !grp.toLowerCase(Locale.ROOT).contains(kw)
              && !effectiveNs.toLowerCase(Locale.ROOT).contains(kw)) {
            continue;
          }
          ConfigFormat fmt = parseFormat(item.path("type").asText(null), dataId);
          String content = item.path("content").asText("");
          out.add(new RawConfigEntry(effectiveNs, grp, dataId, fmt, content));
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
    String base = resolveNacosBaseOrNull(config);
    if (base == null) {
      return Optional.empty();
    }
    AuthResult auth = authenticate(base, config);
    if (!auth.success()) {
      return Optional.empty();
    }
    String tenant = resolveTenant(config, namespace);
    StringBuilder url =
        new StringBuilder(base)
            .append("/v1/cs/configs?dataId=")
            .append(InfraHttpClientSupport.encodeQuery(dataId))
            .append("&group=")
            .append(InfraHttpClientSupport.encodeQuery(groupName));
    if (!tenant.isEmpty()) {
      url.append("&tenant=").append(InfraHttpClientSupport.encodeQuery(tenant));
    }
    if (auth.token() != null && !auth.token().isBlank()) {
      url.append("&accessToken=").append(InfraHttpClientSupport.encodeQuery(auth.token()));
    }
    var res = http.send("GET", url.toString(), null, null, tokenHeaders(auth.token()), null);
    if (!res.is2xx()) {
      return Optional.empty();
    }
    return Optional.of(
        new RawConfigEntry(
            namespace, groupName, dataId, inferFormat(dataId), res.body() == null ? "" : res.body()));
  }

  @Override
  public void putEntry(
      final ProviderRuntimeConfig config,
      final String namespace,
      final String groupName,
      final String dataId,
      final ConfigFormat format,
      final String content) {
    String base = requireNacosBase(config);
    AuthResult auth = authenticate(base, config);
    if (!auth.success()) {
      throw new InfraException(
          502,
          "INFRA_NACOS_AUTH_FAILED",
          "infra.error.nacosAuthFailed",
          auth.error() == null ? "Nacos 认证失败" : auth.error());
    }
    String tenant = resolveTenant(config, namespace);
    StringBuilder body =
        new StringBuilder("dataId=")
            .append(InfraHttpClientSupport.encodeQuery(dataId))
            .append("&group=")
            .append(InfraHttpClientSupport.encodeQuery(groupName))
            .append("&content=")
            .append(InfraHttpClientSupport.encodeQuery(content == null ? "" : content))
            .append("&type=")
            .append(InfraHttpClientSupport.encodeQuery(toNacosType(format)));
    if (!tenant.isEmpty()) {
      body.append("&tenant=").append(InfraHttpClientSupport.encodeQuery(tenant));
    }
    if (auth.token() != null && !auth.token().isBlank()) {
      body.append("&accessToken=").append(InfraHttpClientSupport.encodeQuery(auth.token()));
    }
    Map<String, String> headers = new LinkedHashMap<>(tokenHeaders(auth.token()));
    headers.put("Content-Type", "application/x-www-form-urlencoded");
    var res = http.send("POST", base + "/v1/cs/configs", null, null, headers, body.toString());
    if (!res.is2xx() || "false".equalsIgnoreCase(res.body().trim())) {
      throw new InfraException(
          502,
          "INFRA_CONFIG_WRITE_FAILED",
          "infra.error.configWriteFailed",
          "写入 Nacos 配置失败，请检查端点连通性、命名空间与账号写权限");
    }
  }

  @Override
  public boolean deleteEntry(
      final ProviderRuntimeConfig config,
      final String namespace,
      final String groupName,
      final String dataId) {
    String base = requireNacosBase(config);
    AuthResult auth = authenticate(base, config);
    if (!auth.success()) {
      throw new InfraException(
          502,
          "INFRA_NACOS_AUTH_FAILED",
          "infra.error.nacosAuthFailed",
          auth.error() == null ? "Nacos 认证失败" : auth.error());
    }
    String tenant = resolveTenant(config, namespace);
    StringBuilder url =
        new StringBuilder(base)
            .append("/v1/cs/configs?dataId=")
            .append(InfraHttpClientSupport.encodeQuery(dataId))
            .append("&group=")
            .append(InfraHttpClientSupport.encodeQuery(groupName));
    if (!tenant.isEmpty()) {
      url.append("&tenant=").append(InfraHttpClientSupport.encodeQuery(tenant));
    }
    if (auth.token() != null && !auth.token().isBlank()) {
      url.append("&accessToken=").append(InfraHttpClientSupport.encodeQuery(auth.token()));
    }
    var res = http.send("DELETE", url.toString(), null, null, tokenHeaders(auth.token()), null);
    if (!res.is2xx() || "false".equalsIgnoreCase(res.body().trim())) {
      throw new InfraException(
          502,
          "INFRA_CONFIG_DELETE_FAILED",
          "infra.error.configDeleteFailed",
          "删除 Nacos 配置失败，请检查端点连通性与账号删除权限");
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
        "Nacos 配置变更已提交，长轮询客户端将自动拉取并动态刷新配置");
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

  private String requireNacosBase(final ProviderRuntimeConfig config) {
    String raw = InfraActorAccess.trimToNull(config.endpoint());
    if (raw == null) {
      throw new InfraException(
          400,
          "INFRA_CONFIG_NOT_CONFIGURED",
          "infra.error.configNotConfigured",
          "尚未配置可用的 Nacos 配置中心端点");
    }
    String validated = http.validateEndpoint(raw);
    return validated.endsWith("/nacos") ? validated : validated + "/nacos";
  }

  private static String buildListUrl(
      final String base,
      final String tenant,
      final @Nullable String groupName,
      final @Nullable String token,
      final int pageSize) {
    StringBuilder url =
        new StringBuilder(base)
            .append("/v1/cs/configs?search=accurate&dataId=&group=")
            .append(groupName == null ? "" : InfraHttpClientSupport.encodeQuery(groupName))
            .append("&pageNo=1&pageSize=")
            .append(pageSize);
    if (!tenant.isEmpty()) {
      url.append("&tenant=").append(InfraHttpClientSupport.encodeQuery(tenant));
    }
    if (token != null && !token.isBlank()) {
      url.append("&accessToken=").append(InfraHttpClientSupport.encodeQuery(token));
    }
    return url.toString();
  }

  private static String resolveTenant(
      final ProviderRuntimeConfig config, final @Nullable String namespace) {
    String requested = InfraActorAccess.trimToNull(namespace);
    if (requested != null) {
      return isPublicNamespace(requested) ? "" : requested;
    }
    String configured = InfraActorAccess.trimToNull(config.namespaceOrVhost());
    if (configured != null) {
      return isPublicNamespace(configured) ? "" : configured;
    }
    return "";
  }

  private static boolean isPublicNamespace(final String ns) {
    return "public".equalsIgnoreCase(ns) || "default".equalsIgnoreCase(ns);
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

  private static String toNacosType(final @Nullable ConfigFormat format) {
    if (format == null) {
      return "properties";
    }
    return switch (format) {
      case YAML -> "yaml";
      case JSON -> "json";
      case TEXT -> "text";
      case PROPERTIES -> "properties";
    };
  }

  private static ConfigFormat parseFormat(final @Nullable String rawType, final String dataId) {
    if (rawType != null && !rawType.isBlank()) {
      String lower = rawType.trim().toLowerCase(Locale.ROOT);
      if ("yaml".equals(lower) || "yml".equals(lower)) {
        return ConfigFormat.YAML;
      }
      if ("json".equals(lower)) {
        return ConfigFormat.JSON;
      }
      if ("properties".equals(lower)) {
        return ConfigFormat.PROPERTIES;
      }
      if ("text".equals(lower)) {
        return ConfigFormat.TEXT;
      }
    }
    return inferFormat(dataId);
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

  private record AuthResult(
      boolean success, @Nullable String token, long latencyMs, @Nullable String error) {}
}
