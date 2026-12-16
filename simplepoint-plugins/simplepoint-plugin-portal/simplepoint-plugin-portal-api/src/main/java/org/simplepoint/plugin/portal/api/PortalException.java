package org.simplepoint.plugin.portal.api;

/**
 * Typed domain exception for portal configuration and runtime operations carrying a stable code
 * and namespaced {@code portal.error.*} i18n messageKey.
 */
public class PortalException extends RuntimeException {

  private final int httpStatus;
  private final String code;
  private final String messageKey;

  /** Creates a portal domain exception. */
  public PortalException(
      final int httpStatus,
      final String code,
      final String messageKey,
      final String message) {
    super(message);
    this.httpStatus = httpStatus;
    this.code = code;
    this.messageKey = messageKey;
  }

  /** Returns the HTTP status code associated with this portal error. */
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
