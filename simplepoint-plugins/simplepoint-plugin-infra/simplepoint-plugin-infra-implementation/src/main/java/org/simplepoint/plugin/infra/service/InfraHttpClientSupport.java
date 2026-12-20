package org.simplepoint.plugin.infra.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.InfraException;
import org.springframework.stereotype.Component;

/**
 * Bounded, timeout-hardened HTTP helper for infrastructure middleware management APIs (RabbitMQ
 * Management, Consul HTTP, Actuator probes). Always called outside database transactions.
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
    String trimmed = InfraActorAccess.trimToNull(rawEndpoint);
    if (trimmed == null) {
      throw new InfraException(
          400,
          "INFRA_ENDPOINT_REQUIRED",
          "infra.error.endpointRequired",
          "中间件端点地址不能为空");
    }
    URI uri;
    try {
      uri = URI.create(trimmed);
    } catch (IllegalArgumentException ex) {
      throw new InfraException(
          400, "INFRA_ENDPOINT_INVALID", "infra.error.endpointInvalid", "中间件端点地址格式无效");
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
    String normalized = uri.toString();
    return normalized.endsWith("/") ? normalized.substring(0, normalized.length() - 1) : normalized;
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
    } catch (Exception ex) {
      long latencyMs = Math.max(1L, (System.nanoTime() - started) / 1_000_000L);
      return new HttpCallResult(0, "", latencyMs, ex.getClass().getSimpleName());
    }
  }

  record HttpCallResult(
      int statusCode, String body, long latencyMs, @Nullable String transportError) {
    boolean is2xx() {
      return transportError == null && statusCode >= 200 && statusCode < 300;
    }
  }
}
