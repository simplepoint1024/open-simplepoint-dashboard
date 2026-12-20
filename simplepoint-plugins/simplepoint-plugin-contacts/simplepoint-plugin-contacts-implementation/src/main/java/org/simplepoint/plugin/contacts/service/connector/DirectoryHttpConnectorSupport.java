package org.simplepoint.plugin.contacts.service.connector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import org.simplepoint.plugin.contacts.api.ContactsException;

/**
 * Shared bounded HTTP client and JSON parsing helper for WeCom, DingTalk, and Feishu directory
 * connectors. Always executes outside database transactions.
 */
final class DirectoryHttpConnectorSupport {

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

  private final HttpClient httpClient;
  private final ObjectMapper objectMapper;

  DirectoryHttpConnectorSupport() {
    this(
        HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build(),
        new ObjectMapper());
  }

  DirectoryHttpConnectorSupport(final HttpClient httpClient, final ObjectMapper objectMapper) {
    this.httpClient = httpClient;
    this.objectMapper = objectMapper;
  }

  JsonNode getJson(final String url, final Map<String, String> headers) {
    return sendJson("GET", url, headers, null);
  }

  JsonNode postJson(final String url, final Map<String, String> headers, final Object body) {
    try {
      String payload = body == null ? "{}" : objectMapper.writeValueAsString(body);
      return sendJson("POST", url, headers, payload);
    } catch (IOException ex) {
      throw remoteError("序列化外部目录请求体失败");
    }
  }

  private JsonNode sendJson(
      final String method,
      final String url,
      final Map<String, String> headers,
      final String jsonBody) {
    try {
      HttpRequest.Builder builder =
          HttpRequest.newBuilder()
              .uri(URI.create(url))
              .timeout(REQUEST_TIMEOUT)
              .header("Accept", "application/json");
      if (jsonBody != null) {
        builder.header("Content-Type", "application/json; charset=UTF-8");
      }
      if (headers != null) {
        headers.forEach(builder::header);
      }
      HttpRequest.BodyPublisher publisher =
          jsonBody == null
              ? HttpRequest.BodyPublishers.noBody()
              : HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8);
      builder.method(method, publisher);

      HttpResponse<String> response =
          httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      int status = response.statusCode();
      String responseBody = response.body() == null ? "" : response.body();
      if (status < 200 || status >= 300) {
        throw remoteError("外部目录服务返回异常 HTTP 状态码: " + status);
      }
      return objectMapper.readTree(responseBody);
    } catch (ContactsException ex) {
      throw ex;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw remoteError("外部目录同步请求被中断");
    } catch (IOException ex) {
      throw remoteError("无法连接外部目录服务");
    }
  }

  static String encodeQuery(final String value) {
    return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
  }

  static String mappedField(
      final JsonNode node,
      final Map<String, String> fieldMapping,
      final String logicalKey,
      final String defaultJsonKey) {
    String customKey = fieldMapping == null ? null : fieldMapping.get(logicalKey);
    if (customKey != null && !customKey.isBlank()) {
      String customVal = textOrNull(node.get(customKey.trim()));
      if (customVal != null) {
        return customVal;
      }
    }
    return textOrNull(node.get(defaultJsonKey));
  }

  static String textOrNull(final JsonNode node) {
    if (node == null || node.isNull() || node.isMissingNode()) {
      return null;
    }
    String text = node.asText();
    if (text == null) {
      return null;
    }
    String trimmed = text.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  static ContactsException remoteError(final String message) {
    return new ContactsException(
        502, "CONTACTS_DIRECTORY_REMOTE_ERROR", "contacts.error.directoryRemoteError", message);
  }
}
