package org.simplepoint.plugin.notification.api.model;

/** Terminal or replayable delivery state for an outbound webhook dispatch attempt. */
public enum WebhookDeliveryStatus {
  SUCCEEDED,
  FAILED,
  DEAD
}
