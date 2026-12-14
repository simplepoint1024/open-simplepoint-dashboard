package org.simplepoint.plugin.notification.api.model;

/** Delivery lifecycle states for the transactional mobile push outbox. */
public enum MobilePushOutboxStatus {
  PENDING,
  RETRY,
  SENT,
  DEAD
}
