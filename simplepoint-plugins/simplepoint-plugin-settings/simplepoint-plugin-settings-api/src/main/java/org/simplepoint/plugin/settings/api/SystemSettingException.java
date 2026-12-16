package org.simplepoint.plugin.settings.api;

/**
 * Typed domain exception for system settings management and lookup operations carrying a stable
 * machine-readable error code and namespaced {@code settings.error.*} i18n messageKey.
 */
public class SystemSettingException extends RuntimeException {

  private final int httpStatus;
  private final String code;
  private final String messageKey;

  /**
   * Creates a system setting domain exception.
   *
   * @param httpStatus HTTP status code for the failure
   * @param code stable machine-readable domain error code
   * @param messageKey namespaced i18n message key
   * @param message human-readable diagnostic message
   */
  public SystemSettingException(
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
   * Creates a system setting domain exception with an underlying cause.
   *
   * @param httpStatus HTTP status code for the failure
   * @param code stable machine-readable domain error code
   * @param messageKey namespaced i18n message key
   * @param message human-readable diagnostic message
   * @param cause underlying exception cause
   */
  public SystemSettingException(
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

  /** Returns the HTTP status code associated with this setting error. */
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

  /** Creates an HTTP 400 validation or bad-request domain exception. */
  public static SystemSettingException badRequest(
      final String code, final String messageKey, final String message) {
    return new SystemSettingException(400, code, messageKey, message);
  }

  /** Creates an HTTP 403 authorization or scope-violation domain exception. */
  public static SystemSettingException forbidden(
      final String code, final String messageKey, final String message) {
    return new SystemSettingException(403, code, messageKey, message);
  }

  /** Creates an HTTP 404 not-found domain exception. */
  public static SystemSettingException notFound(
      final String code, final String messageKey, final String message) {
    return new SystemSettingException(404, code, messageKey, message);
  }

  /** Creates an HTTP 409 conflict or state-protection domain exception. */
  public static SystemSettingException conflict(
      final String code, final String messageKey, final String message) {
    return new SystemSettingException(409, code, messageKey, message);
  }
}
