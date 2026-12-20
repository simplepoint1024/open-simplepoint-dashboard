package org.simplepoint.plugin.notification.api.service;

import java.util.Map;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookDispatchSummary;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Trusted cross-module RPC contract for dispatching domain events to matching outbound webhook
 * subscriptions owned by the notification module.
 */
@RemoteContract(name = "notification.webhook-dispatch", version = "1")
public interface WebhookDispatchPort {

  /**
   * Dispatches an event to all enabled subscriptions matching {@code tenantId} and
   * {@code eventType} with HMAC-SHA256 signing and bounded retries.
   */
  @RemoteOperation(idempotent = false)
  WebhookDispatchSummary dispatchEvent(
      String tenantId, String eventType, String eventId, Map<String, Object> payload);
}
