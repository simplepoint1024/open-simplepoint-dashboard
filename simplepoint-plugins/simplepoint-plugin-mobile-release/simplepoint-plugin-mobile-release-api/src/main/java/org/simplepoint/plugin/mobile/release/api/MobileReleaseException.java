package org.simplepoint.plugin.mobile.release.api;

/**
 * Typed domain exception for mobile app release management and update checks carrying a stable
 * error code and namespaced {@code mobileRelease.error.*} i18n message key.
 */
public class MobileReleaseException extends RuntimeException {

  private final int httpStatus;
  private final String code;
  private final String messageKey;

  /**
   * Creates a mobile release domain exception.
   *
   * @param httpStatus HTTP status code
   * @param code stable machine-readable error code
   * @param messageKey namespaced i18n message key
   * @param message diagnostic message
   */
  public MobileReleaseException(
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
   * Creates a mobile release domain exception wrapping an underlying cause.
   *
   * @param httpStatus HTTP status code
   * @param code stable machine-readable error code
   * @param messageKey namespaced i18n message key
   * @param message diagnostic message
   * @param cause underlying exception
   */
  public MobileReleaseException(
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

  /** Returns the HTTP status code associated with this mobile release error. */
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
