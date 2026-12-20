package org.simplepoint.plugin.notification.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.query.FilterCondition;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.core.query.QueryCapabilities;
import org.simplepoint.core.query.QueryDocument;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.notification.api.WebhookException;
import org.simplepoint.plugin.notification.api.entity.WebhookDelivery;
import org.simplepoint.plugin.notification.api.entity.WebhookSubscription;
import org.simplepoint.plugin.notification.api.model.WebhookDeliveryStatus;
import org.simplepoint.plugin.notification.api.model.WebhookScopeType;
import org.simplepoint.plugin.notification.api.repository.WebhookDeliveryRepository;
import org.simplepoint.plugin.notification.api.repository.WebhookSubscriptionRepository;
import org.simplepoint.plugin.notification.api.service.WebhookDispatchPort;
import org.simplepoint.plugin.notification.api.service.WebhookSubscriptionService;
import org.simplepoint.plugin.notification.api.vo.WebhookModels;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookCapabilitiesView;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookDeliveryView;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookDispatchSummary;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookSubscriptionInput;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookSubscriptionView;
import org.simplepoint.plugin.notification.service.webhook.WebhookCredentialCipher;
import org.simplepoint.plugin.notification.service.webhook.WebhookEndpointValidator;
import org.simplepoint.plugin.notification.service.webhook.WebhookSignatureSupport;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Platform and tenant outbound webhook subscription center providing SSRF-validated CRUD,
 * HMAC-SHA256 payload signing, bounded retry with backoff outside transactions, test ping, and
 * dead-letter manual replay.
 */
@Service
@RemoteProvider
public class WebhookSubscriptionServiceImpl
    implements WebhookSubscriptionService, WebhookDispatchPort {

  private static final int DEFAULT_TIMEOUT_MILLIS = 5_000;
  private static final int MIN_TIMEOUT_MILLIS = 1_000;
  private static final int MAX_TIMEOUT_MILLIS = 30_000;
  private static final int DEFAULT_MAX_RETRIES = 3;
  private static final int MAX_RETRIES_LIMIT = 5;
  private static final long DEFAULT_BACKOFF_BASE_MILLIS = 200L;
  private static final long MAX_BACKOFF_MILLIS = 2_000L;
  private static final int MAX_RESPONSE_EXCERPT = 1_000;
  private static final int MAX_CUSTOM_HEADERS = 20;
  private static final int MAX_EVENT_TYPES = 50;
  private static final Set<String> TRANSPORT_PARAMS = Set.of("page", "size", "sort");
  private static final Set<String> BOOLEAN_GROUP_OPS = Set.of("and", "or", "not");
  private static final Set<String> FORBIDDEN_HEADERS =
      Set.of(
          "host",
          "content-length",
          "transfer-encoding",
          "connection",
          "content-type",
          "x-simplepoint-signature",
          "x-simplepoint-timestamp",
          "x-simplepoint-event",
          "x-simplepoint-delivery-id");
  private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};
  private static final TypeReference<Map<String, String>> STRING_MAP_TYPE =
      new TypeReference<>() {};

  private final WebhookSubscriptionRepository subscriptionRepository;
  private final WebhookDeliveryRepository deliveryRepository;
  private final WebhookCredentialCipher cipher;
  private final WebhookEndpointValidator endpointValidator;
  private final HttpClient httpClient;
  private final TransactionTemplate writeTx;
  private final Clock clock;
  private final long retryBackoffBaseMillis;
  private final ObjectMapper objectMapper = new ObjectMapper();

  /** Creates the webhook service backed by the JDK HTTP client and Spring transaction manager. */
  @Autowired
  public WebhookSubscriptionServiceImpl(
      final WebhookSubscriptionRepository subscriptionRepository,
      final WebhookDeliveryRepository deliveryRepository,
      final WebhookCredentialCipher cipher,
      final WebhookEndpointValidator endpointValidator,
      @Autowired(required = false) final PlatformTransactionManager transactionManager) {
    this(
        subscriptionRepository,
        deliveryRepository,
        cipher,
        endpointValidator,
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build(),
        transactionManager,
        Clock.systemUTC(),
        DEFAULT_BACKOFF_BASE_MILLIS);
  }

  WebhookSubscriptionServiceImpl(
      final WebhookSubscriptionRepository subscriptionRepository,
      final WebhookDeliveryRepository deliveryRepository,
      final WebhookCredentialCipher cipher,
      final WebhookEndpointValidator endpointValidator,
      final HttpClient httpClient,
      final PlatformTransactionManager transactionManager,
      final Clock clock,
      final long retryBackoffBaseMillis) {
    this.subscriptionRepository = subscriptionRepository;
    this.deliveryRepository = deliveryRepository;
    this.cipher = cipher;
    this.endpointValidator = endpointValidator;
    this.httpClient = httpClient;
    this.writeTx = transactionManager == null ? null : new TransactionTemplate(transactionManager);
    this.clock = clock == null ? Clock.systemUTC() : clock;
    this.retryBackoffBaseMillis = Math.max(0L, retryBackoffBaseMillis);
  }

  @Override
  public WebhookCapabilitiesView capabilities() {
    ActorScope actor = currentActor();
    boolean canManage = hasManageAccess(actor);
    boolean canView = canManage || hasViewAccess(actor);
    return new WebhookCapabilitiesView(
        actor.scopeType().name(),
        actor.tenantId(),
        canView,
        canManage,
        WebhookModels.DEFAULT_SUPPORTED_EVENT_TYPES);
  }

  @Override
  public Page<WebhookSubscriptionView> querySubscriptionsPage(
      final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = currentActor();
    requireViewAccess(actor);
    Pageable safePageable = normalizeAndValidatePage(WebhookSubscriptionView.class, pageable);
    Map<String, String> safeFilters =
        sanitizeAndValidateFilters(WebhookSubscriptionView.class, filters);
    Map<String, String> scope = subscriptionScope(actor);
    Page<WebhookSubscription> page =
        subscriptionRepository.limitScoped(safeFilters, scope, safePageable);
    List<WebhookSubscriptionView> views = page.getContent().stream().map(this::toView).toList();
    return new PageImpl<>(views, page.getPageable(), page.getTotalElements());
  }

  @Override
  public WebhookSubscriptionView getSubscription(final String id) {
    ActorScope actor = currentActor();
    requireViewAccess(actor);
    WebhookSubscription entity = requireAccessibleSubscription(actor, id);
    return toView(entity);
  }

  @Override
  public WebhookSubscriptionView createSubscription(final WebhookSubscriptionInput input) {
    ActorScope actor = currentActor();
    requireManageAccess(actor);
    ValidatedSubscription validated = validateInput(input);
    return inWriteTx(
        () -> {
          if (subscriptionRepository
              .findActiveByScopeAndCode(actor.scopeType(), actor.tenantId(), validated.code())
              .isPresent()) {
            throw new WebhookException(
                409,
                "WEBHOOK_CODE_EXISTS",
                "notifications.webhooks.error.codeExists",
                "Webhook 订阅编码已存在");
          }
          final Instant now = clock.instant();
          WebhookSubscription entity = new WebhookSubscription();
          entity.setId(UUID.randomUUID().toString());
          entity.setScopeType(actor.scopeType());
          entity.setTenantId(actor.tenantId());
          entity.setCode(validated.code());
          applyValidated(entity, validated);
          entity.setEncryptedSigningSecret(cipher.encrypt(validated.signingSecret()));
          entity.setCreatedAt(now);
          entity.setUpdatedAt(now);
          entity.setCreatedBy(actor.userId());
          entity.setUpdatedBy(actor.userId());
          return toView(subscriptionRepository.save(entity));
        });
  }

  @Override
  public WebhookSubscriptionView updateSubscription(
      final String id, final WebhookSubscriptionInput input) {
    ActorScope actor = currentActor();
    requireManageAccess(actor);
    ValidatedSubscription validated = validateInput(input);
    return inWriteTx(
        () -> {
          WebhookSubscription entity = requireAccessibleSubscription(actor, id);
          if (!entity.getCode().equalsIgnoreCase(validated.code())) {
            subscriptionRepository
                .findActiveByScopeAndCode(actor.scopeType(), actor.tenantId(), validated.code())
                .filter(other -> !other.getId().equals(entity.getId()))
                .ifPresent(
                    other -> {
                      throw new WebhookException(
                          409,
                          "WEBHOOK_CODE_EXISTS",
                          "notifications.webhooks.error.codeExists",
                          "Webhook 订阅编码已存在");
                    });
            entity.setCode(validated.code());
          }
          applyValidated(entity, validated);
          if (validated.signingSecret() != null) {
            entity.setEncryptedSigningSecret(cipher.encrypt(validated.signingSecret()));
          }
          entity.setUpdatedAt(clock.instant());
          entity.setUpdatedBy(actor.userId());
          return toView(subscriptionRepository.save(entity));
        });
  }

  @Override
  public void deleteSubscription(final String id) {
    ActorScope actor = currentActor();
    requireManageAccess(actor);
    inWriteTx(
        () -> {
          WebhookSubscription entity = requireAccessibleSubscription(actor, id);
          final Instant now = clock.instant();
          entity.setDeletedAt(now);
          entity.setUpdatedAt(now);
          entity.setUpdatedBy(actor.userId());
          subscriptionRepository.save(entity);
          return null;
        });
  }

  /** Sends a signed synthetic {@code WEBHOOK_TEST_PING} event outside any database transaction. */
  @Override
  public WebhookDeliveryView testPing(final String id) {
    ActorScope actor = currentActor();
    requireManageAccess(actor);
    WebhookSubscription subscription = requireAccessibleSubscription(actor, id);
    String eventId = "ping-" + UUID.randomUUID();
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("eventType", "WEBHOOK_TEST_PING");
    payload.put("eventId", eventId);
    payload.put("webhookId", subscription.getId());
    payload.put("webhookCode", subscription.getCode());
    payload.put("tenantId", subscription.getTenantId());
    payload.put("timestamp", clock.instant().toString());
    payload.put("message", "SimplePoint outbound webhook connectivity test");
    String payloadJson = serializeJson(payload);
    WebhookDelivery delivered =
        deliverOutsideTx(subscription, "WEBHOOK_TEST_PING", eventId, payloadJson, 0, null);
    return toDeliveryView(delivered);
  }

  /** Replays a {@code FAILED} or {@code DEAD} delivery strictly outside any database transaction. */
  @Override
  public WebhookDeliveryView replayDelivery(final String deliveryId) {
    ActorScope actor = currentActor();
    requireManageAccess(actor);
    WebhookDelivery existing = requireAccessibleDelivery(actor, deliveryId);
    if (existing.getStatus() == WebhookDeliveryStatus.SUCCEEDED) {
      throw new WebhookException(
          409,
          "WEBHOOK_DELIVERY_ALREADY_SUCCEEDED",
          "notifications.webhooks.error.deliveryAlreadySucceeded",
          "该投递记录已成功送达，无需重放");
    }
    WebhookSubscription subscription =
        subscriptionRepository
            .findById(existing.getWebhookId())
            .filter(w -> w.getDeletedAt() == null)
            .orElseThrow(
                () ->
                    new WebhookException(
                        404,
                        "WEBHOOK_NOT_FOUND",
                        "notifications.webhooks.error.notFound",
                        "关联的 Webhook 订阅不存在或已删除"));
    if (!belongsToActor(actor, subscription)) {
      throw new AccessDeniedException("无权重放其他作用域的 Webhook 投递记录");
    }
    WebhookDelivery replayed =
        deliverOutsideTx(
            subscription,
            existing.getEventType(),
            existing.getEventId(),
            existing.getRequestPayloadJson(),
            0,
            existing);
    return toDeliveryView(replayed);
  }

  @Override
  public Page<WebhookDeliveryView> queryDeliveriesPage(
      final String webhookId, final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = currentActor();
    requireViewAccess(actor);
    String normalizedWebhookId = trimToNull(webhookId);
    if (normalizedWebhookId != null) {
      requireAccessibleSubscription(actor, normalizedWebhookId);
    }
    final Pageable safePageable = normalizeAndValidatePage(WebhookDeliveryView.class, pageable);
    final Map<String, String> safeFilters =
        sanitizeAndValidateFilters(WebhookDeliveryView.class, filters);
    Map<String, String> scope = new LinkedHashMap<>();
    scope.put("deletedAt", "is:null");
    if (actor.scopeType() == WebhookScopeType.TENANT) {
      scope.put("tenantId", "equals:" + actor.tenantId());
    }
    if (normalizedWebhookId != null) {
      scope.put("webhookId", "equals:" + normalizedWebhookId);
    }
    Page<WebhookDelivery> page = deliveryRepository.limitScoped(safeFilters, scope, safePageable);
    List<WebhookDeliveryView> views =
        page.getContent().stream().map(this::toDeliveryView).toList();
    return new PageImpl<>(views, page.getPageable(), page.getTotalElements());
  }

  /** Dispatches one domain event to all matching enabled webhooks strictly outside transactions. */
  @Override
  public WebhookDispatchSummary dispatchEvent(
      final String tenantId,
      final String eventType,
      final String eventId,
      final Map<String, Object> payload) {
    String normalizedEventType = trimToNull(eventType);
    if (normalizedEventType == null) {
      throw badRequest(
          "WEBHOOK_EVENT_TYPE_REQUIRED",
          "notifications.webhooks.error.eventTypeRequired",
          "事件类型不能为空");
    }
    String normalizedEventId =
        trimToNull(eventId) == null ? UUID.randomUUID().toString() : eventId.trim();
    String normalizedTenantId = trimToNull(tenantId);

    Map<String, Object> envelope = new LinkedHashMap<>();
    envelope.put("eventId", normalizedEventId);
    envelope.put("eventType", normalizedEventType);
    envelope.put("tenantId", normalizedTenantId);
    envelope.put("occurredAt", clock.instant().toString());
    envelope.put("data", payload == null ? Map.of() : payload);
    String payloadJson = serializeJson(envelope);

    List<WebhookSubscription> candidates =
        subscriptionRepository.findEnabledForDispatch(normalizedTenantId);
    List<WebhookSubscription> matched = new ArrayList<>();
    for (WebhookSubscription candidate : candidates) {
      if (subscribesToEvent(candidate, normalizedEventType)) {
        matched.add(candidate);
      }
    }

    int succeeded = 0;
    int failed = 0;
    int dead = 0;
    List<WebhookDeliveryView> views = new ArrayList<>(matched.size());
    for (WebhookSubscription sub : matched) {
      WebhookDelivery delivery =
          deliverOutsideTx(
              sub, normalizedEventType, normalizedEventId, payloadJson, sub.getMaxRetries(), null);
      if (delivery.getStatus() == WebhookDeliveryStatus.SUCCEEDED) {
        succeeded++;
      } else if (delivery.getStatus() == WebhookDeliveryStatus.DEAD) {
        dead++;
      } else {
        failed++;
      }
      views.add(toDeliveryView(delivery));
    }

    return new WebhookDispatchSummary(
        normalizedEventType,
        normalizedEventId,
        matched.size(),
        succeeded,
        failed,
        dead,
        List.copyOf(views));
  }

  /** Executes outbound HTTP delivery + bounded retries strictly OUTSIDE database transactions. */
  private WebhookDelivery deliverOutsideTx(
      final WebhookSubscription subscription,
      final String eventType,
      final String eventId,
      final String payloadJson,
      final int maxRetries,
      final WebhookDelivery replayTarget) {
    String deliveryId =
        replayTarget != null ? replayTarget.getId() : UUID.randomUUID().toString();
    int previousAttempts = replayTarget == null ? 0 : replayTarget.getAttemptCount();
    int allowedRetries = Math.max(0, Math.min(MAX_RETRIES_LIMIT, maxRetries));
    int maxAttempts = 1 + allowedRetries;
    int timeoutMillis = clampTimeout(subscription.getTimeoutMillis());
    String secret = cipher.decrypt(subscription.getEncryptedSigningSecret());
    Map<String, String> customHeaders = parseCustomHeaders(subscription.getCustomHeadersJson());

    URI targetUri;
    try {
      targetUri = endpointValidator.validate(subscription.getTargetUrl());
    } catch (WebhookException ex) {
      Instant now = clock.instant();
      return persistDeliveryResult(
          subscription,
          replayTarget,
          deliveryId,
          eventType,
          eventId,
          payloadJson,
          null,
          null,
          null,
          previousAttempts + 1,
          WebhookDeliveryStatus.DEAD,
          ex.getMessage(),
          0L,
          now);
    }

    Integer lastHttpStatus = null;
    String lastResponseExcerpt = null;
    String lastError = null;
    String lastSignature = null;
    long totalDurationMillis = 0L;
    int attemptsThisRun = 0;
    WebhookDeliveryStatus finalStatus = WebhookDeliveryStatus.DEAD;

    for (int attempt = 1; attempt <= maxAttempts; attempt++) {
      attemptsThisRun = attempt;
      String timestamp = String.valueOf(clock.instant().getEpochSecond());
      lastSignature = WebhookSignatureSupport.sign(secret, timestamp, payloadJson);
      long startedNanos = System.nanoTime();
      try {
        HttpRequest.Builder reqBuilder =
            HttpRequest.newBuilder(targetUri)
                .timeout(Duration.ofMillis(timeoutMillis))
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("Accept", "application/json, */*;q=0.8")
                .header(WebhookSignatureSupport.EVENT_HEADER, eventType)
                .header(WebhookSignatureSupport.DELIVERY_ID_HEADER, deliveryId)
                .header(WebhookSignatureSupport.TIMESTAMP_HEADER, timestamp)
                .POST(HttpRequest.BodyPublishers.ofString(payloadJson, StandardCharsets.UTF_8));
        if (lastSignature != null) {
          reqBuilder.header(WebhookSignatureSupport.SIGNATURE_HEADER, lastSignature);
        }
        customHeaders.forEach(reqBuilder::header);

        HttpResponse<String> response =
            httpClient.send(
                reqBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        totalDurationMillis += Math.max(1L, (System.nanoTime() - startedNanos) / 1_000_000L);
        lastHttpStatus = response.statusCode();
        lastResponseExcerpt = trimMax(response.body(), MAX_RESPONSE_EXCERPT);

        if (lastHttpStatus >= 200 && lastHttpStatus < 300) {
          finalStatus = WebhookDeliveryStatus.SUCCEEDED;
          lastError = null;
          break;
        }
        lastError = "目标服务返回 HTTP " + lastHttpStatus;
        boolean retryable =
            lastHttpStatus == 408 || lastHttpStatus == 429 || lastHttpStatus >= 500;
        if (!retryable) {
          finalStatus =
              replayTarget != null ? WebhookDeliveryStatus.DEAD : WebhookDeliveryStatus.FAILED;
          break;
        }
        if (attempt < maxAttempts) {
          sleepBackoff(attempt);
        } else {
          finalStatus = WebhookDeliveryStatus.DEAD;
        }
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        totalDurationMillis += Math.max(1L, (System.nanoTime() - startedNanos) / 1_000_000L);
        lastError = "Webhook 投递请求被中断";
        finalStatus = WebhookDeliveryStatus.DEAD;
        break;
      } catch (IOException ex) {
        totalDurationMillis += Math.max(1L, (System.nanoTime() - startedNanos) / 1_000_000L);
        lastHttpStatus = null;
        lastError = "目标服务连接失败或超时";
        if (attempt < maxAttempts) {
          sleepBackoff(attempt);
        } else {
          finalStatus = WebhookDeliveryStatus.DEAD;
        }
      }
    }

    Instant finishedAt = clock.instant();
    return persistDeliveryResult(
        subscription,
        replayTarget,
        deliveryId,
        eventType,
        eventId,
        payloadJson,
        lastSignature,
        lastHttpStatus,
        lastResponseExcerpt,
        previousAttempts + attemptsThisRun,
        finalStatus,
        lastError,
        totalDurationMillis,
        finishedAt);
  }

  private WebhookDelivery persistDeliveryResult(
      final WebhookSubscription subscription,
      final WebhookDelivery replayTarget,
      final String deliveryId,
      final String eventType,
      final String eventId,
      final String payloadJson,
      final String signatureHeader,
      final Integer httpStatus,
      final String responseExcerpt,
      final int attemptCount,
      final WebhookDeliveryStatus status,
      final String errorMessage,
      final long durationMillis,
      final Instant finishedAt) {
    return inWriteTx(
        () -> {
          WebhookDelivery entity = replayTarget != null ? replayTarget : new WebhookDelivery();
          if (replayTarget == null) {
            entity.setId(deliveryId);
            entity.setWebhookId(subscription.getId());
            entity.setTenantId(subscription.getTenantId());
            entity.setEventType(eventType);
            entity.setEventId(eventId);
            entity.setRequestPayloadJson(payloadJson);
            entity.setCreatedAt(finishedAt);
          }
          entity.setTargetUrl(subscription.getTargetUrl());
          entity.setSignatureHeader(signatureHeader);
          entity.setHttpStatus(httpStatus);
          entity.setResponseExcerpt(responseExcerpt);
          entity.setAttemptCount(attemptCount);
          entity.setStatus(status);
          entity.setErrorMessage(trimMax(errorMessage, 1000));
          entity.setDurationMillis(durationMillis);
          entity.setDeliveredAt(finishedAt);
          entity.setUpdatedAt(finishedAt);
          WebhookDelivery saved = deliveryRepository.save(entity);

          subscriptionRepository
              .findById(subscription.getId())
              .filter(s -> s.getDeletedAt() == null)
              .ifPresent(
                  stored -> {
                    stored.setLastStatus(status.name());
                    stored.setLastDeliveredAt(finishedAt);
                    stored.setUpdatedAt(finishedAt);
                    subscriptionRepository.save(stored);
                  });
          return saved;
        });
  }

  private void sleepBackoff(final int attempt) {
    if (retryBackoffBaseMillis <= 0L) {
      return;
    }
    long delay = Math.min(MAX_BACKOFF_MILLIS, retryBackoffBaseMillis * (1L << (attempt - 1)));
    try {
      Thread.sleep(delay);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }

  private ValidatedSubscription validateInput(final WebhookSubscriptionInput input) {
    if (input == null) {
      throw badRequest(
          "WEBHOOK_INVALID_REQUEST", "notifications.webhooks.error.invalidRequest", "请求参数不能为空");
    }
    String code = trimToNull(input.code());
    if (code == null || !code.matches("^[A-Za-z0-9._-]{2,64}$")) {
      throw badRequest(
          "WEBHOOK_INVALID_CODE",
          "notifications.webhooks.error.invalidCode",
          "Webhook 编码需为 2-64 位字母、数字或 ._- 字符");
    }
    String name = trimToNull(input.name());
    if (name == null || name.codePointCount(0, name.length()) > 120) {
      throw badRequest(
          "WEBHOOK_INVALID_NAME",
          "notifications.webhooks.error.invalidName",
          "Webhook 名称不能为空且长度不能超过 120 个字符");
    }
    String validatedUrl = endpointValidator.validate(input.targetUrl()).toString();
    List<String> eventTypes = validateEventTypes(input.eventTypes());
    Map<String, String> customHeaders = validateCustomHeaders(input.customHeaders());
    int timeoutMillis =
        input.timeoutMillis() == null
            ? DEFAULT_TIMEOUT_MILLIS
            : clampTimeout(input.timeoutMillis());
    int maxRetries =
        input.maxRetries() == null
            ? DEFAULT_MAX_RETRIES
            : Math.max(0, Math.min(MAX_RETRIES_LIMIT, input.maxRetries()));
    boolean enabled = input.enabled() == null || input.enabled();
    String signingSecret = trimToNull(input.signingSecret());

    return new ValidatedSubscription(
        code,
        name,
        validatedUrl,
        signingSecret,
        serializeJson(eventTypes),
        customHeaders.isEmpty() ? null : serializeJson(customHeaders),
        timeoutMillis,
        maxRetries,
        enabled);
  }

  private static List<String> validateEventTypes(final List<String> raw) {
    if (raw == null || raw.isEmpty()) {
      throw badRequest(
          "WEBHOOK_EVENTS_REQUIRED",
          "notifications.webhooks.error.eventsRequired",
          "请至少选择一个订阅事件类型");
    }
    Set<String> normalized = new LinkedHashSet<>();
    for (String item : raw) {
      String trimmed = trimToNull(item);
      if (trimmed == null) {
        continue;
      }
      if (!trimmed.matches("^[A-Za-z0-9_.*-]{1,64}$")) {
        throw badRequest(
            "WEBHOOK_INVALID_EVENT_TYPE",
            "notifications.webhooks.error.invalidEventType",
            "订阅事件类型格式无效");
      }
      normalized.add(trimmed.toUpperCase(Locale.ROOT));
      if (normalized.size() > MAX_EVENT_TYPES) {
        throw badRequest(
            "WEBHOOK_TOO_MANY_EVENTS",
            "notifications.webhooks.error.tooManyEvents",
            "订阅事件类型数量不能超过 50 个");
      }
    }
    if (normalized.isEmpty()) {
      throw badRequest(
          "WEBHOOK_EVENTS_REQUIRED",
          "notifications.webhooks.error.eventsRequired",
          "请至少选择一个订阅事件类型");
    }
    return List.copyOf(normalized);
  }

  private static Map<String, String> validateCustomHeaders(final Map<String, String> raw) {
    if (raw == null || raw.isEmpty()) {
      return Map.of();
    }
    if (raw.size() > MAX_CUSTOM_HEADERS) {
      throw badRequest(
          "WEBHOOK_TOO_MANY_HEADERS",
          "notifications.webhooks.error.tooManyHeaders",
          "自定义请求头数量不能超过 20 个");
    }
    Map<String, String> sanitized = new LinkedHashMap<>();
    for (Map.Entry<String, String> entry : raw.entrySet()) {
      String key = trimToNull(entry.getKey());
      String value = entry.getValue() == null ? "" : entry.getValue().trim();
      if (key == null || !key.matches("^[A-Za-z0-9-]{1,64}$")) {
        throw badRequest(
            "WEBHOOK_INVALID_HEADER",
            "notifications.webhooks.error.invalidHeader",
            "自定义请求头名称格式无效");
      }
      if (FORBIDDEN_HEADERS.contains(key.toLowerCase(Locale.ROOT))) {
        throw badRequest(
            "WEBHOOK_FORBIDDEN_HEADER",
            "notifications.webhooks.error.forbiddenHeader",
            "不允许覆盖系统保留或签名请求头");
      }
      if (value.length() > 512 || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
        throw badRequest(
            "WEBHOOK_INVALID_HEADER",
            "notifications.webhooks.error.invalidHeader",
            "自定义请求头内容无效或包含非法换行符");
      }
      sanitized.put(key, value);
    }
    return sanitized;
  }

  private static void applyValidated(
      final WebhookSubscription entity, final ValidatedSubscription validated) {
    entity.setName(validated.name());
    entity.setTargetUrl(validated.targetUrl());
    entity.setEventTypesJson(validated.eventTypesJson());
    entity.setCustomHeadersJson(validated.customHeadersJson());
    entity.setTimeoutMillis(validated.timeoutMillis());
    entity.setMaxRetries(validated.maxRetries());
    entity.setEnabled(validated.enabled());
  }

  private WebhookSubscription requireAccessibleSubscription(
      final ActorScope actor, final String id) {
    String normalizedId = requireId(id);
    WebhookSubscription entity =
        subscriptionRepository
            .findById(normalizedId)
            .filter(w -> w.getDeletedAt() == null)
            .orElseThrow(
                () ->
                    new WebhookException(
                        404,
                        "WEBHOOK_NOT_FOUND",
                        "notifications.webhooks.error.notFound",
                        "Webhook 订阅不存在"));
    if (!belongsToActor(actor, entity)) {
      throw new AccessDeniedException("无权访问该 Webhook 订阅");
    }
    return entity;
  }

  private WebhookDelivery requireAccessibleDelivery(
      final ActorScope actor, final String deliveryId) {
    String normalizedId = requireId(deliveryId);
    WebhookDelivery entity =
        deliveryRepository
            .findById(normalizedId)
            .filter(d -> d.getDeletedAt() == null)
            .orElseThrow(
                () ->
                    new WebhookException(
                        404,
                        "WEBHOOK_DELIVERY_NOT_FOUND",
                        "notifications.webhooks.error.deliveryNotFound",
                        "Webhook 投递记录不存在"));
    if (actor.scopeType() == WebhookScopeType.TENANT
        && !actor.tenantId().equals(entity.getTenantId())) {
      throw new AccessDeniedException("无权访问该 Webhook 投递记录");
    }
    return entity;
  }

  private static boolean belongsToActor(
      final ActorScope actor, final WebhookSubscription subscription) {
    if (actor.scopeType() == WebhookScopeType.PLATFORM) {
      return subscription.getScopeType() == WebhookScopeType.PLATFORM;
    }
    return subscription.getScopeType() == WebhookScopeType.TENANT
        && actor.tenantId().equals(subscription.getTenantId());
  }

  private boolean subscribesToEvent(
      final WebhookSubscription subscription, final String eventType) {
    List<String> subscribed = parseEventTypes(subscription.getEventTypesJson());
    for (String candidate : subscribed) {
      if ("*".equals(candidate) || candidate.equalsIgnoreCase(eventType)) {
        return true;
      }
    }
    return false;
  }

  private WebhookSubscriptionView toView(final WebhookSubscription entity) {
    boolean secretConfigured =
        entity.getEncryptedSigningSecret() != null && !entity.getEncryptedSigningSecret().isBlank();
    return new WebhookSubscriptionView(
        entity.getId(),
        entity.getScopeType(),
        entity.getTenantId(),
        entity.getCode(),
        entity.getName(),
        entity.getTargetUrl(),
        secretConfigured,
        secretConfigured ? cipher.maskEncryptedSecret(entity.getEncryptedSigningSecret()) : null,
        parseEventTypes(entity.getEventTypesJson()),
        parseCustomHeaders(entity.getCustomHeadersJson()),
        entity.getTimeoutMillis(),
        entity.getMaxRetries(),
        entity.isEnabled(),
        entity.getLastStatus(),
        entity.getLastDeliveredAt(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  private WebhookDeliveryView toDeliveryView(final WebhookDelivery entity) {
    return new WebhookDeliveryView(
        entity.getId(),
        entity.getWebhookId(),
        entity.getTenantId(),
        entity.getEventType(),
        entity.getEventId(),
        entity.getTargetUrl(),
        entity.getRequestPayloadJson(),
        entity.getSignatureHeader(),
        entity.getHttpStatus(),
        entity.getResponseExcerpt(),
        entity.getAttemptCount(),
        entity.getStatus(),
        entity.getErrorMessage(),
        entity.getDurationMillis(),
        entity.getDeliveredAt(),
        entity.getCreatedAt());
  }

  private List<String> parseEventTypes(final String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      List<String> parsed = objectMapper.readValue(json, STRING_LIST_TYPE);
      return parsed == null ? List.of() : List.copyOf(parsed);
    } catch (IOException ex) {
      return List.of();
    }
  }

  private Map<String, String> parseCustomHeaders(final String json) {
    if (json == null || json.isBlank()) {
      return Map.of();
    }
    try {
      Map<String, String> parsed = objectMapper.readValue(json, STRING_MAP_TYPE);
      return parsed == null ? Map.of() : Map.copyOf(parsed);
    } catch (IOException ex) {
      return Map.of();
    }
  }

  private String serializeJson(final Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (IOException ex) {
      throw new WebhookException(
          500,
          "WEBHOOK_SERIALIZATION_ERROR",
          "notifications.webhooks.error.serializationFailed",
          "Webhook 负载序列化失败");
    }
  }

  private static Map<String, String> subscriptionScope(final ActorScope actor) {
    Map<String, String> scope = new LinkedHashMap<>();
    scope.put("deletedAt", "is:null");
    scope.put("scopeType", "equals:" + actor.scopeType().name());
    if (actor.scopeType() == WebhookScopeType.TENANT) {
      scope.put("tenantId", "equals:" + actor.tenantId());
    }
    return scope;
  }

  private static ActorScope currentActor() {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    if (ctx == null || ctx.getUserId() == null || ctx.getScopeType() == null) {
      throw new AccessDeniedException("缺少当前用户或授权作用域上下文");
    }
    if (ctx.getScopeType() == AuthorizationScopeType.PERSONAL) {
      throw new WebhookException(
          403,
          "WEBHOOK_SCOPE_UNSUPPORTED",
          "notifications.webhooks.error.scopeUnsupported",
          "个人空间不支持出站 Webhook 订阅管理");
    }
    if (ctx.getScopeType() == AuthorizationScopeType.SYSTEM
        || ctx.getScopeType() == AuthorizationScopeType.PLATFORM) {
      return new ActorScope(ctx.getUserId(), WebhookScopeType.PLATFORM, null, ctx);
    }
    String tenantId = trimToNull(ctx.getAttribute("X-Tenant-Id"));
    if (tenantId == null) {
      throw new AccessDeniedException("缺少当前组织租户上下文");
    }
    return new ActorScope(ctx.getUserId(), WebhookScopeType.TENANT, tenantId, ctx);
  }

  private static void requireViewAccess(final ActorScope actor) {
    if (!hasManageAccess(actor) && !hasViewAccess(actor)) {
      throw new AccessDeniedException("无权查看出站 Webhook 订阅");
    }
  }

  private static void requireManageAccess(final ActorScope actor) {
    if (!hasManageAccess(actor)) {
      throw new AccessDeniedException("无权管理出站 Webhook 订阅");
    }
  }

  private static boolean hasManageAccess(final ActorScope actor) {
    AuthorizationContext ctx = actor.context();
    if (AuthorizationScopeGuards.isGlobalAdministrator(ctx)
        || AuthorizationScopeGuards.isTenantManager(ctx, null)
        || ctx.hasResource("notifications.publish")
        || ctx.hasResource("notifications.webhooks.manage")) {
      return true;
    }
    return hasAnyAuthority(
        "ROLE_Administrator", "notifications.publish", "notifications.webhooks.manage");
  }

  private static boolean hasViewAccess(final ActorScope actor) {
    AuthorizationContext ctx = actor.context();
    if (ctx.hasResource("notifications.view") || ctx.hasResource("notifications.webhooks.view")) {
      return true;
    }
    return hasAnyAuthority("notifications.view", "notifications.webhooks.view");
  }

  private static boolean hasAnyAuthority(final String... expected) {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || auth.getAuthorities() == null) {
      return false;
    }
    for (GrantedAuthority authority : auth.getAuthorities()) {
      String value = authority.getAuthority();
      for (String candidate : expected) {
        if (candidate.equals(value)) {
          return true;
        }
      }
    }
    return false;
  }

  private static Pageable normalizeAndValidatePage(
      final Class<?> modelClass, final Pageable pageable) {
    var declaration = QueryCapabilities.declaration(modelClass);
    Pageable effective =
        pageable == null
            ? PageRequest.of(
                0, TablePagination.DEFAULT_PAGE_SIZE, Sort.by(Sort.Order.desc("createdAt")))
            : pageable;
    if (declaration == null
        || effective.isUnpaged()
        || effective.getPageSize() <= 0
        || effective.getPageSize() > declaration.maxPageSize()
        || effective.getOffset() > Integer.MAX_VALUE
        || effective.getSort().stream().count() > 3) {
      throw new InvalidQueryException("查询或分页范围超限");
    }
    Set<String> seen = new HashSet<>();
    for (Sort.Order order : effective.getSort()) {
      if (!seen.add(order.getProperty())) {
        throw new InvalidQueryException("排序字段不能重复");
      }
      if (!"id".equals(order.getProperty())) {
        QueryCapabilities.require(modelClass, order.getProperty(), null, true);
      }
    }
    if (effective.getSort().isUnsorted()) {
      return PageRequest.of(
          effective.getPageNumber(), effective.getPageSize(), Sort.by(Sort.Order.desc("createdAt")));
    }
    return effective;
  }

  private static Map<String, String> sanitizeAndValidateFilters(
      final Class<?> modelClass, final Map<String, String> filters) {
    Map<String, String> safe = new LinkedHashMap<>();
    if (filters == null || filters.isEmpty()) {
      return safe;
    }
    QueryDocument.validateBudget(filters);
    for (Map.Entry<String, String> entry : filters.entrySet()) {
      String field = entry.getKey();
      String value = entry.getValue();
      if (field == null) {
        throw new InvalidQueryException("筛选字段不能为空");
      }
      if (TRANSPORT_PARAMS.contains(field)) {
        continue;
      }
      if (QueryDocument.PARAMETER.equals(field) || (value != null && value.startsWith("{"))) {
        var node = QueryDocument.parse(value).where();
        if (!QueryDocument.PARAMETER.equals(field)
            && (!field.equals(node.field()) || !node.children().isEmpty())) {
          throw new InvalidQueryException("无效的列筛选");
        }
        validateQueryNode(modelClass, node);
        safe.put(field, value);
      } else {
        var condition = FilterCondition.parse(value);
        QueryCapabilities.require(modelClass, field, condition.operator(), false);
        safe.put(field, value);
      }
    }
    return safe;
  }

  private static void validateQueryNode(
      final Class<?> modelClass, final QueryDocument.Node node) {
    if (BOOLEAN_GROUP_OPS.contains(node.op())) {
      for (var child : node.children()) {
        validateQueryNode(modelClass, child);
      }
      return;
    }
    if ("exists".equals(node.op())) {
      throw new InvalidQueryException("此关联未开放查询");
    }
    QueryCapabilities.require(modelClass, node.field(), node.op(), false);
  }

  private static int clampTimeout(final int rawMillis) {
    if (rawMillis <= 0) {
      return DEFAULT_TIMEOUT_MILLIS;
    }
    return Math.max(MIN_TIMEOUT_MILLIS, Math.min(MAX_TIMEOUT_MILLIS, rawMillis));
  }

  private static String requireId(final String id) {
    String trimmed = trimToNull(id);
    if (trimmed == null || trimmed.length() > 255) {
      throw badRequest(
          "WEBHOOK_INVALID_ID", "notifications.webhooks.error.invalidId", "无效的标识参数");
    }
    return trimmed;
  }

  private static String trimToNull(final String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static String trimMax(final String raw, final int maxChars) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.length() <= maxChars ? trimmed : trimmed.substring(0, maxChars);
  }

  private static WebhookException badRequest(
      final String code, final String messageKey, final String message) {
    return new WebhookException(400, code, messageKey, message);
  }

  private <T> T inWriteTx(final Supplier<T> action) {
    if (writeTx == null) {
      return action.get();
    }
    return writeTx.execute(status -> action.get());
  }

  private record ActorScope(
      String userId,
      WebhookScopeType scopeType,
      String tenantId,
      AuthorizationContext context) {}

  private record ValidatedSubscription(
      String code,
      String name,
      String targetUrl,
      String signingSecret,
      String eventTypesJson,
      String customHeadersJson,
      int timeoutMillis,
      int maxRetries,
      boolean enabled) {}
}
