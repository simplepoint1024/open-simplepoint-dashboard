package org.simplepoint.plugin.notification.api.service;

import java.util.Map;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookCapabilitiesView;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookDeliveryView;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookDispatchSummary;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookSubscriptionInput;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookSubscriptionView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Management and delivery service for outbound platform and tenant webhook subscriptions. */
public interface WebhookSubscriptionService {

  /** Returns server-derived webhook capabilities for the current authorization scope. */
  WebhookCapabilitiesView capabilities();

  /** Queries accessible webhook subscriptions using DB-bounded pagination and column filters. */
  Page<WebhookSubscriptionView> querySubscriptionsPage(
      Map<String, String> filters, Pageable pageable);

  /** Reads one accessible webhook subscription with masked signing secret metadata. */
  WebhookSubscriptionView getSubscription(String id);

  /** Creates a new webhook subscription with strict SSRF validation and encrypted signing secret. */
  WebhookSubscriptionView createSubscription(WebhookSubscriptionInput input);

  /** Updates an existing webhook subscription, preserving existing secret when omitted. */
  WebhookSubscriptionView updateSubscription(String id, WebhookSubscriptionInput input);

  /** Soft-deletes an existing webhook subscription. */
  void deleteSubscription(String id);

  /** Sends a signed synthetic {@code WEBHOOK_TEST_PING} event outside any database transaction. */
  WebhookDeliveryView testPing(String id);

  /** Replays a {@code FAILED} or {@code DEAD} delivery record outside any database transaction. */
  WebhookDeliveryView replayDelivery(String deliveryId);

  /** Queries accessible webhook delivery logs using DB-bounded pagination and column filters. */
  Page<WebhookDeliveryView> queryDeliveriesPage(
      String webhookId, Map<String, String> filters, Pageable pageable);

  /** Dispatches a business event to all matching enabled webhook subscriptions. */
  WebhookDispatchSummary dispatchEvent(
      String tenantId, String eventType, String eventId, Map<String, Object> payload);
}
