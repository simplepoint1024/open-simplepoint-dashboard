package org.simplepoint.plugin.invoice.service.provider;

import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderTestResult;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationOutcome;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationProvider;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationRequest;
import org.simplepoint.plugin.invoice.api.spi.ProviderRuntimeConfig;
import org.simplepoint.plugin.invoice.service.InvoiceJsonSupport;
import org.simplepoint.plugin.invoice.service.parser.InvoiceTextExtractionSupport;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Generic custom HTTP webhook verification channel ({@code HTTP_WEBHOOK}) supporting self-hosted
 * tax gateways or third-party verification adapters with SSRF validation, no auto-redirects,
 * bounded timeouts, and bounded response reads.
 */
@Slf4j
@Component
public class HttpWebhookVerificationProvider implements InvoiceVerificationProvider {

  /** Canonical provider type key for custom HTTP webhook verification channels. */
  public static final String PROVIDER_TYPE = "HTTP_WEBHOOK";

  private final WebhookEndpointValidator endpointValidator;
  private final InvoiceJsonSupport jsonSupport;
  private final HttpClient httpClient;
  private final Clock clock;

  /** Creates the webhook verification provider using a bounded Java 21 {@link HttpClient}. */
  @Autowired
  public HttpWebhookVerificationProvider(
      final WebhookEndpointValidator endpointValidator, final InvoiceJsonSupport jsonSupport) {
    this(
        endpointValidator,
        jsonSupport,
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build(),
        Clock.systemUTC());
  }

  HttpWebhookVerificationProvider(
      final WebhookEndpointValidator endpointValidator,
      final InvoiceJsonSupport jsonSupport,
      final HttpClient httpClient,
      final Clock clock) {
    this.endpointValidator = endpointValidator;
    this.jsonSupport = jsonSupport;
    this.httpClient = httpClient;
    this.clock = clock;
  }

  @Override
  public String providerType() {
    return PROVIDER_TYPE;
  }

  @Override
  public InvoiceVerificationOutcome verify(
      final InvoiceVerificationRequest request, final ProviderRuntimeConfig config) {
    URI endpoint = endpointValidator.validate(config == null ? null : config.endpointUrl());
    int timeoutMs = config == null ? 8000 : config.timeoutMs();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("invoiceNo", request.invoiceNo());
    body.put("invoiceCode", request.invoiceCode());
    body.put("checkCode", request.checkCode());
    body.put("issueDate", request.issueDate() == null ? null : request.issueDate().toString());
    body.put("amountExclTax", request.amountExclTax());
    body.put("taxAmount", request.taxAmount());
    body.put("totalAmount", request.totalAmount());
    body.put("stage", request.stage() == null ? null : request.stage().name());

    HttpRequest.Builder reqBuilder =
        HttpRequest.newBuilder(endpoint)
            .timeout(Duration.ofMillis(timeoutMs))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(jsonSupport.toJson(body)));
    applyAuthHeaders(reqBuilder, config);

    try {
      HttpResponse<InputStream> response =
          httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
      String rawBody;
      try (InputStream bodyStream = response.body()) {
        rawBody =
            WebhookHttpSupport.readBoundedUtf8(bodyStream, WebhookHttpSupport.MAX_RESPONSE_BYTES);
      }
      String storedRawPayload = WebhookHttpSupport.truncateRawPayload(rawBody);
      if (response.statusCode() < 200 || response.statusCode() >= 300) {
        return new InvoiceVerificationOutcome(
            InvoiceVerifyStatus.FAILED,
            "HTTP_" + response.statusCode(),
            config.providerCode(),
            "外部验真通道返回 HTTP " + response.statusCode(),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            List.of(),
            storedRawPayload,
            false);
      }
      Map<String, Object> parsed = jsonSupport.parseObjectMap(rawBody);
      String rawStatus = stringValue(parsed.get("status"));
      InvoiceVerifyStatus mappedStatus = mapProviderStatus(rawStatus);
      String msg = stringValue(parsed.get("message"));
      BigDecimal authTotal =
          InvoiceTextExtractionSupport.parseMoney(stringValue(parsed.get("totalAmount")));
      BigDecimal authNet =
          InvoiceTextExtractionSupport.parseMoney(stringValue(parsed.get("amountExclTax")));
      BigDecimal authTax =
          InvoiceTextExtractionSupport.parseMoney(stringValue(parsed.get("taxAmount")));
      LocalDate authDate =
          InvoiceTextExtractionSupport.parseDate(stringValue(parsed.get("issueDate")));
      return new InvoiceVerificationOutcome(
          mappedStatus,
          rawStatus == null ? mappedStatus.name() : rawStatus,
          config.providerCode(),
          msg == null ? "外部验真通道返回状态：" + mappedStatus.name() : msg,
          stringValue(parsed.get("buyerName")),
          stringValue(parsed.get("buyerTaxNo")),
          stringValue(parsed.get("sellerName")),
          stringValue(parsed.get("sellerTaxNo")),
          authTotal,
          authNet,
          authTax,
          authDate,
          List.of(),
          storedRawPayload,
          false);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new InvoiceException(InvoiceErrorCode.INVOICE_PARSE_FAILED, "外部验真通道调用被中断", ex);
    } catch (Exception ex) {
      log.warn(
          "Verification webhook invocation failed for provider {} invoiceId={}: {}",
          config == null ? "unknown" : config.providerCode(),
          request.invoiceId(),
          ex.getMessage());
      return new InvoiceVerificationOutcome(
          InvoiceVerifyStatus.FAILED,
          "TRANSPORT_ERROR",
          config == null ? null : config.providerCode(),
          "外部验真通道调用失败，请检查通道地址、网络连通性或响应报文大小",
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          List.of(),
          null,
          false);
    }
  }

  @Override
  public ProviderTestResult testConnection(final ProviderRuntimeConfig config) {
    long start = System.currentTimeMillis();
    try {
      URI endpoint = endpointValidator.validate(config == null ? null : config.endpointUrl());
      int timeoutMs = config == null ? 5000 : Math.min(config.timeoutMs(), 5000);
      HttpRequest.Builder reqBuilder =
          HttpRequest.newBuilder(endpoint)
              .timeout(Duration.ofMillis(timeoutMs))
              .method("HEAD", HttpRequest.BodyPublishers.noBody());
      applyAuthHeaders(reqBuilder, config);
      HttpResponse<Void> response =
          httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.discarding());
      long latency = Math.max(1L, System.currentTimeMillis() - start);
      boolean ok = response.statusCode() >= 200 && response.statusCode() < 500;
      return new ProviderTestResult(
          ok,
          PROVIDER_TYPE,
          ok
              ? "外部验真通道连通性正常（HTTP " + response.statusCode() + "）"
              : "外部验真通道响应异常（HTTP " + response.statusCode() + "）",
          latency,
          clock.instant());
    } catch (InvoiceException ex) {
      return new ProviderTestResult(
          false,
          PROVIDER_TYPE,
          ex.getMessage(),
          Math.max(1L, System.currentTimeMillis() - start),
          clock.instant());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return new ProviderTestResult(
          false,
          PROVIDER_TYPE,
          "连通性测试被中断",
          Math.max(1L, System.currentTimeMillis() - start),
          clock.instant());
    } catch (Exception ex) {
      log.warn(
          "Verification webhook connectivity test failed for provider {}: {}",
          config == null ? "unknown" : config.providerCode(),
          ex.getMessage());
      return new ProviderTestResult(
          false,
          PROVIDER_TYPE,
          "外部验真通道连通性测试失败，请检查通道地址、网络连通性与鉴权配置",
          Math.max(1L, System.currentTimeMillis() - start),
          clock.instant());
    }
  }

  private static void applyAuthHeaders(
      final HttpRequest.Builder builder, final ProviderRuntimeConfig config) {
    if (config == null) {
      return;
    }
    if (config.appId() != null && !config.appId().isBlank()) {
      builder.header("X-App-Id", config.appId().trim());
    }
    if (config.appKey() != null && !config.appKey().isBlank()) {
      builder.header("X-App-Key", config.appKey().trim());
    }
    if (config.appSecret() != null && !config.appSecret().isBlank()) {
      builder.header("Authorization", "Bearer " + config.appSecret().trim());
    }
  }

  private static InvoiceVerifyStatus mapProviderStatus(final String raw) {
    if (raw == null || raw.isBlank()) {
      return InvoiceVerifyStatus.FAILED;
    }
    return switch (raw.trim().toUpperCase(Locale.ROOT)) {
      case "NORMAL", "VERIFIED", "VALID", "OK" -> InvoiceVerifyStatus.VERIFIED;
      case "RED_FLUSHED", "RED", "FULL_RED" -> InvoiceVerifyStatus.RED_FLUSHED;
      case "PARTIAL_RED_FLUSHED", "PARTIAL_RED" -> InvoiceVerifyStatus.PARTIAL_RED_FLUSHED;
      case "VOIDED", "CANCELLED", "INVALID" -> InvoiceVerifyStatus.VOIDED;
      case "ABNORMAL", "OUT_OF_CONTROL" -> InvoiceVerifyStatus.ABNORMAL;
      default -> InvoiceVerifyStatus.FAILED;
    };
  }

  private static String stringValue(final Object raw) {
    if (raw == null) {
      return null;
    }
    String text = String.valueOf(raw).trim();
    return text.isEmpty() ? null : text;
  }
}
