package org.simplepoint.plugin.notification.api.push;

/**
 * Pluggable SPI for delivering sanitized mobile push wakeups via a stateless Push Relay or direct
 * enterprise vendor credentials.
 */
public interface MobilePushTransport {

  /** Transport mode supported by this implementation. */
  MobilePushMode mode();

  /** Sends one sanitized mobile push payload synchronously. */
  MobilePushSendResult send(MobilePushPayload payload);
}
