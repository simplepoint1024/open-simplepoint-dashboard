package org.simplepoint.plugin.notification.service.push;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.plugin.notification.api.push.MobilePushMode;
import org.simplepoint.plugin.notification.api.push.MobilePushPayload;
import org.simplepoint.plugin.notification.api.push.MobilePushSendResult;
import org.simplepoint.plugin.notification.api.push.MobilePushTransport;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Forwards sanitized mobile push wakeups to a stateless Push Relay gateway that owns the official
 * app's APNs and Android OEM vendor push credentials.
 */
@Component
public class RelayMobilePushTransport implements MobilePushTransport {

  private final MobilePushProperties properties;

  private final ObjectMapper objectMapper;

  private final HttpClient httpClient;

  /** Creates the relay push transport backed by the standard JDK HTTP client. */
  @Autowired
  public RelayMobilePushTransport(
      final MobilePushProperties properties,
      final ObjectMapper objectMapper
  ) {
    this(
        properties,
        objectMapper,
        HttpClient.newBuilder()
            .connectTimeout(positive(properties.getConnectTimeout(), Duration.ofSeconds(5)))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build());
  }

  RelayMobilePushTransport(
      final MobilePushProperties properties,
      final ObjectMapper objectMapper,
      final HttpClient httpClient
  ) {
    this.properties = properties;
    this.objectMapper = objectMapper;
    this.httpClient = httpClient;
  }

  @Override
  public MobilePushMode mode() {
    return MobilePushMode.RELAY;
  }

  @Override
  public MobilePushSendResult send(final MobilePushPayload payload) {
    if (!StringUtils.hasText(properties.getRelayEndpoint())) {
      return MobilePushSendResult.permanentFailure("Push relay endpoint is not configured");
    }
    URI endpoint;
    try {
      endpoint = URI.create(properties.getRelayEndpoint());
    } catch (IllegalArgumentException ex) {
      return MobilePushSendResult.permanentFailure("Invalid push relay endpoint URI");
    }
    if (!"https".equalsIgnoreCase(endpoint.getScheme())
        && !"http".equalsIgnoreCase(endpoint.getScheme())) {
      return MobilePushSendResult.permanentFailure("Push relay endpoint must use HTTP(S)");
    }

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("schemaVersion", "1");
    body.put("pushId", payload.pushId());
    body.put("serverId", payload.serverId());
    body.put("tenantId", payload.tenantId());
    body.put("platform", payload.platform().name());
    body.put("channel", payload.channel().name());
    body.put("pushToken", payload.pushToken());
    body.put("source", payload.source());
    body.put("priority", payload.priority().name());
    body.put("title", payload.title());
    body.put("routePath", payload.routePath());

    try {
      String serialized = objectMapper.writeValueAsString(body);
      HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(endpoint)
          .timeout(positive(properties.getReadTimeout(), Duration.ofSeconds(10)))
          .header("Content-Type", "application/json")
          .header("Accept", "application/json")
          .header("X-SimplePoint-Server-Id", payload.serverId())
          .POST(HttpRequest.BodyPublishers.ofString(serialized, StandardCharsets.UTF_8));
      if (StringUtils.hasText(properties.getRelayApiKey())) {
        requestBuilder.header("Authorization", "Bearer " + properties.getRelayApiKey());
      }
      HttpResponse<String> response =
          httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofString());
      return classifyResponse(response.statusCode(), response.body());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return MobilePushSendResult.retryable("Push relay request interrupted");
    } catch (IOException ex) {
      return MobilePushSendResult.retryable("Push relay transport error: " + ex.getMessage());
    }
  }

  MobilePushSendResult classifyResponse(final int statusCode, final String responseBody) {
    if (statusCode >= 200 && statusCode < 300) {
      if (isInvalidTokenBody(responseBody)) {
        return MobilePushSendResult.invalidToken("Relay reported invalid push token");
      }
      return MobilePushSendResult.delivered();
    }
    if (statusCode == 404 || statusCode == 410 || isInvalidTokenBody(responseBody)) {
      return MobilePushSendResult.invalidToken("Relay rejected unregistered token (" + statusCode + ")");
    }
    if (statusCode == 429 || statusCode >= 500) {
      return MobilePushSendResult.retryable("Push relay returned HTTP " + statusCode);
    }
    return MobilePushSendResult.permanentFailure("Push relay rejected request with HTTP " + statusCode);
  }

  private boolean isInvalidTokenBody(final String responseBody) {
    if (!StringUtils.hasText(responseBody)) {
      return false;
    }
    try {
      JsonNode node = objectMapper.readTree(responseBody);
      String status = node.path("status").asText("");
      String code = node.path("code").asText("");
      return "INVALID_TOKEN".equalsIgnoreCase(status) || "INVALID_TOKEN".equalsIgnoreCase(code);
    } catch (IOException ex) {
      return false;
    }
  }

  private static Duration positive(final Duration configured, final Duration fallback) {
    return configured == null || configured.isNegative() || configured.isZero()
        ? fallback
        : configured;
  }
}
