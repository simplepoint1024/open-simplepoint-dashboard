package org.simplepoint.plugin.notification.api.push;

/** Transport operating modes for outbound mobile push delivery. */
public enum MobilePushMode {
  /** Disables outbound push (falls back to foreground SSE/polling). */
  DISABLED,
  /** Forwards sanitized wakeup payloads to a stateless Push Relay service. */
  RELAY,
  /** Sends directly to vendor push gateways using customer-owned credentials. */
  DIRECT
}
