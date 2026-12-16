package org.simplepoint.plugin.mail.api;

/**
 * Typed domain exception for mail configuration, template, and dispatch operations carrying a
 * stable machine-readable code and namespaced {@code mail.error.*} i18n message key.
 */
public class MailException extends RuntimeException {

  private final int httpStatus;
  private final String code;
  private final String messageKey;

  /**
   * Creates a mail domain exception.
   *
   * @param httpStatus HTTP status code
   * @param code stable machine-readable error code
   * @param messageKey namespaced i18n message key
   * @param message human-readable diagnostic message
   */
  public MailException(
      final int httpStatus,
      final String code,
      final String messageKey,
      final String message) {
    super(message);
    this.httpStatus = httpStatus;
    this.code = code;
    this.messageKey = messageKey;
  }

  /**
   * Creates a mail domain exception with an underlying cause.
   *
   * @param httpStatus HTTP status code
   * @param code stable machine-readable error code
   * @param messageKey namespaced i18n message key
   * @param message human-readable diagnostic message
   * @param cause root cause
   */
  public MailException(
      final int httpStatus,
      final String code,
      final String messageKey,
      final String message,
      final Throwable cause) {
    super(message, cause);
    this.httpStatus = httpStatus;
    this.code = code;
    this.messageKey = messageKey;
  }

  /** Returns the HTTP status code associated with this mail error. */
  public int httpStatus() {
    return httpStatus;
  }

  /** Returns the stable machine-readable domain error code. */
  public String code() {
    return code;
  }

  /** Returns the namespaced i18n message key for client localization. */
  public String messageKey() {
    return messageKey;
  }
}
