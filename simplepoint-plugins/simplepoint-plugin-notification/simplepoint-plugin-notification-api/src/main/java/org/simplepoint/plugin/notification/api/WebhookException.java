package org.simplepoint.plugin.notification.api;

/** Structured domain exception for outbound webhook subscription management and delivery. */
public final class WebhookException extends RuntimeException {

  private final int httpStatus;
  private final String code;
  private final String messageKey;

  /** Creates a structured webhook domain exception. */
  public WebhookException(
      final int httpStatus,
      final String code,
      final String messageKey,
      final String message) {
    super(message);
    this.httpStatus = httpStatus;
    this.code = code;
    this.messageKey = messageKey;
  }

  /** Returns the HTTP status code to expose. */
  public int httpStatus() {
    return httpStatus;
  }

  /** Returns the stable machine-readable diagnostic error code. */
  public String code() {
    return code;
  }

  /** Returns the namespaced i18n message key. */
  public String messageKey() {
    return messageKey;
  }
}
