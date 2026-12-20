package org.simplepoint.plugin.infra.api;

import java.util.Map;

/** Domain exception carrying HTTP status, stable diagnostic code, and localized message key. */
public class InfraException extends RuntimeException {

  private final int httpStatus;
  private final String code;
  private final String messageKey;
  private final Map<String, Object> messageParams;

  /** Creates a domain exception without message parameters. */
  public InfraException(
      final int httpStatus,
      final String code,
      final String messageKey,
      final String defaultMessage) {
    this(httpStatus, code, messageKey, Map.of(), defaultMessage);
  }

  /** Creates a domain exception with safe structured message parameters. */
  public InfraException(
      final int httpStatus,
      final String code,
      final String messageKey,
      final Map<String, Object> messageParams,
      final String defaultMessage) {
    super(defaultMessage);
    this.httpStatus = httpStatus;
    this.code = code;
    this.messageKey = messageKey;
    this.messageParams = messageParams == null ? Map.of() : Map.copyOf(messageParams);
  }

  /** Returns the HTTP status code associated with this error. */
  public int httpStatus() {
    return httpStatus;
  }

  /** Returns the stable machine-readable diagnostic code. */
  public String code() {
    return code;
  }

  /** Returns the stable namespaced i18n message key. */
  public String messageKey() {
    return messageKey;
  }

  /** Returns structured non-sensitive parameters for message interpolation. */
  public Map<String, Object> messageParams() {
    return messageParams;
  }
}
