package org.simplepoint.plugin.notification.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.notification.api.WebhookException;
import org.simplepoint.plugin.notification.api.entity.WebhookDelivery;
import org.simplepoint.plugin.notification.api.entity.WebhookSubscription;
import org.simplepoint.plugin.notification.api.model.WebhookDeliveryStatus;
import org.simplepoint.plugin.notification.api.model.WebhookScopeType;
import org.simplepoint.plugin.notification.api.repository.WebhookDeliveryRepository;
import org.simplepoint.plugin.notification.api.repository.WebhookSubscriptionRepository;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookDeliveryView;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookDispatchSummary;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookSubscriptionInput;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookSubscriptionView;
import org.simplepoint.plugin.notification.service.webhook.WebhookCredentialCipher;
import org.simplepoint.plugin.notification.service.webhook.WebhookEndpointValidator;
import org.simplepoint.plugin.notification.service.webhook.WebhookSignatureSupport;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** Unit and local HttpServer integration tests for {@link WebhookSubscriptionServiceImpl}. */
class WebhookSubscriptionServiceImplTest {

  private static final Instant FIXED_NOW = Instant.parse("2026-12-20T06:30:00Z");

  private WebhookSubscriptionRepository subscriptionRepository;
  private WebhookDeliveryRepository deliveryRepository;
  private WebhookCredentialCipher cipher;
  private WebhookEndpointValidator allowlistedValidator;
  private WebhookSubscriptionServiceImpl service;
  private MockedStatic<AuthorizationContextHolder> holderMock;
  private Map<String, WebhookSubscription> subStore;
  private Map<String, WebhookDelivery> deliveryStore;
  private HttpServer server;

  @BeforeEach
  void setUp() {
    subscriptionRepository = mock(WebhookSubscriptionRepository.class);
    deliveryRepository = mock(WebhookDeliveryRepository.class);
    cipher = new WebhookCredentialCipher("test-webhook-master-key-2026");
    allowlistedValidator = new WebhookEndpointValidator(Set.of("127.0.0.1"));
    subStore = new LinkedHashMap<>();
    deliveryStore = new LinkedHashMap<>();

    when(subscriptionRepository.save(any()))
        .thenAnswer(
            inv -> {
              WebhookSubscription s = inv.getArgument(0);
              subStore.put(s.getId(), s);
              return s;
            });
    when(subscriptionRepository.findById(any()))
        .thenAnswer(inv -> Optional.ofNullable(subStore.get(inv.getArgument(0))));
    when(subscriptionRepository.findActiveByScopeAndCode(any(), any(), any()))
        .thenAnswer(
            inv -> {
              WebhookScopeType scope = inv.getArgument(0);
              String tenantId = inv.getArgument(1);
              String code = inv.getArgument(2);
              return subStore.values().stream()
                  .filter(
                      w ->
                          w.getDeletedAt() == null
                              && w.getScopeType() == scope
                              && java.util.Objects.equals(w.getTenantId(), tenantId)
                              && w.getCode().equalsIgnoreCase(code))
                  .findFirst();
            });
    when(subscriptionRepository.findEnabledForDispatch(any()))
        .thenAnswer(
            inv -> {
              String tenantId = inv.getArgument(0);
              return subStore.values().stream()
                  .filter(
                      w ->
                          w.getDeletedAt() == null
                              && w.isEnabled()
                              && (w.getScopeType() == WebhookScopeType.PLATFORM
                                  || (tenantId != null && tenantId.equals(w.getTenantId()))))
                  .toList();
            });

    when(deliveryRepository.save(any()))
        .thenAnswer(
            inv -> {
              WebhookDelivery d = inv.getArgument(0);
              deliveryStore.put(d.getId(), d);
              return d;
            });
    when(deliveryRepository.findById(any()))
        .thenAnswer(inv -> Optional.ofNullable(deliveryStore.get(inv.getArgument(0))));

    service =
        new WebhookSubscriptionServiceImpl(
            subscriptionRepository,
            deliveryRepository,
            cipher,
            allowlistedValidator,
            HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build(),
            null,
            Clock.fixed(FIXED_NOW, ZoneOffset.UTC),
            10L);
    holderMock = mockStatic(AuthorizationContextHolder.class);
  }

  @AfterEach
  void tearDown() {
    if (server != null) {
      server.stop(0);
      server = null;
    }
    if (holderMock != null) {
      holderMock.close();
    }
    SecurityContextHolder.clearContext();
  }

  @Test
  void ssrfValidatorBlocksMetadataPrivateLoopbackAndNonHttpsEndpoints() {
    WebhookEndpointValidator strict = new WebhookEndpointValidator(Set.of());
    assertThrows(WebhookException.class, () -> strict.validate("http://hooks.example.com/events"));
    assertThrows(
        WebhookException.class, () -> strict.validate("https://169.254.169.254/latest/meta-data"));
    assertThrows(
        WebhookException.class, () -> strict.validate("https://metadata.google.internal/compute"));
    assertThrows(WebhookException.class, () -> strict.validate("https://127.0.0.1:8080/hook"));
    assertThrows(WebhookException.class, () -> strict.validate("https://localhost/hook"));
    assertThrows(WebhookException.class, () -> strict.validate("https://10.0.0.5/hook"));
    assertThrows(WebhookException.class, () -> strict.validate("https://172.16.0.10/hook"));
    assertThrows(WebhookException.class, () -> strict.validate("https://192.168.1.20/hook"));
    assertThrows(WebhookException.class, () -> strict.validate("https://100.64.0.1/hook"));
    assertThrows(WebhookException.class, () -> strict.validate("https://[::1]/hook"));
    assertThrows(WebhookException.class, () -> strict.validate("https://[fc00::1]/hook"));
    assertThrows(
        WebhookException.class, () -> strict.validate("https://user:pass@hooks.example.com/hook"));

    assertNotNull(strict.validate("https://hooks.example.com/v1/simplepoint"));
  }

  @Test
  void crudMasksSecretsRejectsForbiddenHeadersAndEnforcesTenantIsolation() {
    setScope("u-admin", AuthorizationScopeType.TENANT, "t-alpha", "notifications.publish");

    WebhookSubscriptionView created =
        service.createSubscription(
            new WebhookSubscriptionInput(
                "erp-hook",
                "ERP 通知回调",
                "http://127.0.0.1:9999/webhook",
                "whsec_super_secret_1234",
                List.of("WORKFLOW_COMPLETED", "NOTIFICATION_SENT"),
                Map.of("X-App-Source", "simplepoint"),
                5000,
                2,
                true));

    assertEquals(WebhookScopeType.TENANT, created.scopeType());
    assertEquals("t-alpha", created.tenantId());
    assertTrue(created.signingSecretConfigured());
    assertEquals("whs****1234", created.signingSecretPreview());
    assertFalse(created.signingSecretPreview().contains("super_secret"));
    assertTrue(subStore.get(created.id()).getEncryptedSigningSecret().startsWith("v1:"));
    assertNotEquals("whsec_super_secret_1234", subStore.get(created.id()).getEncryptedSigningSecret());

    // Duplicate code rejected with 409
    WebhookException dup =
        assertThrows(
            WebhookException.class,
            () ->
                service.createSubscription(
                    new WebhookSubscriptionInput(
                        "erp-hook",
                        "Dup",
                        "http://127.0.0.1:9999/webhook",
                        null,
                        List.of("INFRA_ALERT"),
                        null,
                        null,
                        null,
                        true)));
    assertEquals(409, dup.httpStatus());

    // Forbidden signature header override rejected
    assertThrows(
        WebhookException.class,
        () ->
            service.createSubscription(
                new WebhookSubscriptionInput(
                    "bad-header",
                    "Bad Header",
                    "http://127.0.0.1:9999/webhook",
                    null,
                    List.of("INFRA_ALERT"),
                    Map.of("X-SimplePoint-Signature", "fake"),
                    null,
                    null,
                    true)));

    // Update omitting secret preserves existing encrypted secret
    String encryptedBefore = subStore.get(created.id()).getEncryptedSigningSecret();
    service.updateSubscription(
        created.id(),
        new WebhookSubscriptionInput(
            "erp-hook",
            "ERP 通知回调 V2",
            "http://127.0.0.1:9999/webhook-v2",
            null,
            List.of("WORKFLOW_COMPLETED"),
            null,
            6000,
            3,
            true));
    assertEquals(encryptedBefore, subStore.get(created.id()).getEncryptedSigningSecret());

    // Another tenant cannot view or delete t-alpha's webhook
    setScope("u-other", AuthorizationScopeType.TENANT, "t-beta", "notifications.publish");
    assertThrows(AccessDeniedException.class, () -> service.getSubscription(created.id()));
    assertThrows(AccessDeniedException.class, () -> service.deleteSubscription(created.id()));

    // Query contract rejects secret inference fields
    assertThrows(
        InvalidQueryException.class,
        () ->
            service.querySubscriptionsPage(
                Map.of("encryptedSigningSecret", "like:v1:"), PageRequest.of(0, 50)));
  }

  @Test
  void hmacSignatureVerificationTestPingRetryDeadAndManualReplayWorkAgainstHttpServer()
      throws Exception {
    List<CapturedRequest> received = new CopyOnWriteArrayList<>();
    AtomicInteger statusMode = new AtomicInteger(200);

    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/hook",
        ex -> {
          String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          received.add(
              new CapturedRequest(
                  ex.getRequestHeaders().getFirst(WebhookSignatureSupport.SIGNATURE_HEADER),
                  ex.getRequestHeaders().getFirst(WebhookSignatureSupport.TIMESTAMP_HEADER),
                  ex.getRequestHeaders().getFirst(WebhookSignatureSupport.EVENT_HEADER),
                  ex.getRequestHeaders().getFirst(WebhookSignatureSupport.DELIVERY_ID_HEADER),
                  ex.getRequestHeaders().getFirst("X-Custom-Trace"),
                  body));
          int status = statusMode.get();
          byte[] resp = (status == 200 ? "{\"ok\":true}" : "service unavailable").getBytes(StandardCharsets.UTF_8);
          ex.sendResponseHeaders(status, resp.length);
          try (var out = ex.getResponseBody()) {
            out.write(resp);
          }
        });
    server.start();

    String targetUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
    String secret = "whsec_hmac_signing_key_2026";
    setScope("u-admin", AuthorizationScopeType.TENANT, "t-org", "notifications.publish");

    WebhookSubscriptionView sub =
        service.createSubscription(
            new WebhookSubscriptionInput(
                "workflow-events",
                "流程完成回调",
                targetUrl,
                secret,
                List.of("WORKFLOW_COMPLETED", "CONTENT_PUBLISHED"),
                Map.of("X-Custom-Trace", "trace-42"),
                4000,
                2,
                true));

    // 1. Test ping succeeds with valid HMAC-SHA256 signature & headers
    WebhookDeliveryView ping = service.testPing(sub.id());
    assertEquals(WebhookDeliveryStatus.SUCCEEDED, ping.status());
    assertEquals(200, ping.httpStatus());
    assertEquals(1, ping.attemptCount());
    assertEquals(1, received.size());
    CapturedRequest pingReq = received.getFirst();
    assertEquals("WEBHOOK_TEST_PING", pingReq.event());
    assertEquals(ping.id(), pingReq.deliveryId());
    assertEquals("trace-42", pingReq.customTrace());
    assertNotNull(pingReq.signature());
    assertTrue(pingReq.signature().startsWith("sha256="));
    assertTrue(
        WebhookSignatureSupport.verify(
            secret, pingReq.timestamp(), pingReq.body(), pingReq.signature()));
    assertFalse(
        WebhookSignatureSupport.verify(
            "wrong-secret", pingReq.timestamp(), pingReq.body(), pingReq.signature()));

    // 2. Dispatch fails with HTTP 503 across initial attempt + 2 retries -> DEAD (attemptCount = 3)
    received.clear();
    statusMode.set(503);
    WebhookDispatchSummary failedSummary =
        service.dispatchEvent(
            "t-org", "WORKFLOW_COMPLETED", "evt-wf-101", Map.of("processId", "proc-9"));
    assertEquals(1, failedSummary.matchedSubscriptions());
    assertEquals(0, failedSummary.succeededCount());
    assertEquals(1, failedSummary.deadCount());
    WebhookDeliveryView deadDelivery = failedSummary.deliveries().getFirst();
    assertEquals(WebhookDeliveryStatus.DEAD, deadDelivery.status());
    assertEquals(3, deadDelivery.attemptCount());
    assertEquals(503, deadDelivery.httpStatus());
    assertEquals(3, received.size());
    assertEquals("WORKFLOW_COMPLETED", received.getFirst().event());

    // 3. Downstream recovers (HTTP 200) -> manual replayDelivery transitions DEAD -> SUCCEEDED!
    statusMode.set(200);
    WebhookDeliveryView replayed = service.replayDelivery(deadDelivery.id());
    assertEquals(WebhookDeliveryStatus.SUCCEEDED, replayed.status());
    assertEquals(200, replayed.httpStatus());
    assertEquals(4, replayed.attemptCount());
    assertEquals("SUCCEEDED", subStore.get(sub.id()).getLastStatus());

    CapturedRequest replayedReq = received.getLast();
    assertTrue(
        WebhookSignatureSupport.verify(
            secret, replayedReq.timestamp(), replayedReq.body(), replayedReq.signature()));
    assertTrue(replayedReq.body().contains("proc-9"));

    // 4. Replaying an already SUCCEEDED delivery is rejected with 409
    WebhookException alreadySucceeded =
        assertThrows(WebhookException.class, () -> service.replayDelivery(deadDelivery.id()));
    assertEquals(409, alreadySucceeded.httpStatus());
  }

  private void setScope(
      final String userId,
      final AuthorizationScopeType scopeType,
      final String tenantId,
      final String... authorities) {
    AuthorizationContext ctx = mock(AuthorizationContext.class);
    when(ctx.getUserId()).thenReturn(userId);
    when(ctx.getScopeType()).thenReturn(scopeType);
    when(ctx.getAttribute("X-Tenant-Id")).thenReturn(tenantId);
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken(userId, "n/a", authorities));
  }

  private record CapturedRequest(
      String signature,
      String timestamp,
      String event,
      String deliveryId,
      String customTrace,
      String body) {}
}
