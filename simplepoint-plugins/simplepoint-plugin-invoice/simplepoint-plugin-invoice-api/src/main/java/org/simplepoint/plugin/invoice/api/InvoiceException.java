package org.simplepoint.plugin.invoice.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.remoting.RemoteBusinessException;

/**
 * Typed domain exception for invoice management operations carrying an HTTP status, a stable
 * machine-readable error code, a namespaced {@code invoice.error.*} i18n message key, and optional
 * structured diagnostic details.
 */
public class InvoiceException extends RemoteBusinessException {

  private final int httpStatus;
  private final String code;
  private final String messageKey;
  private final Map<String, Object> details;

  /**
   * Creates an invoice exception from a standard error code using its default Chinese message.
   *
   * @param errorCode domain error code
   */
  public InvoiceException(final InvoiceErrorCode errorCode) {
    this(errorCode, errorCode.defaultMessage(), Map.of(), null);
  }

  /**
   * Creates an invoice exception from a standard error code with a custom message.
   *
   * @param errorCode domain error code
   * @param message human-readable diagnostic message
   */
  public InvoiceException(final InvoiceErrorCode errorCode, final String message) {
    this(errorCode, message, Map.of(), null);
  }

  /**
   * Creates an invoice exception from a standard error code with custom details.
   *
   * @param errorCode domain error code
   * @param message human-readable diagnostic message
   * @param details optional structured metadata map
   */
  public InvoiceException(
      final InvoiceErrorCode errorCode, final String message, final Map<String, Object> details) {
    this(errorCode, message, details, null);
  }

  /**
   * Creates an invoice exception from a standard error code with an underlying cause.
   *
   * @param errorCode domain error code
   * @param message human-readable diagnostic message
   * @param cause root cause
   */
  public InvoiceException(
      final InvoiceErrorCode errorCode, final String message, final Throwable cause) {
    this(errorCode, message, Map.of(), cause);
  }

  /**
   * Creates an invoice exception from a standard error code with details and an underlying cause.
   *
   * @param errorCode domain error code
   * @param message human-readable diagnostic message
   * @param details optional structured metadata map
   * @param cause root cause
   */
  public InvoiceException(
      final InvoiceErrorCode errorCode,
      final String message,
      final Map<String, Object> details,
      final Throwable cause) {
    this(
        errorCode.httpStatus(),
        errorCode.code(),
        errorCode.messageKey(),
        message == null || message.isBlank() ? errorCode.defaultMessage() : message,
        details,
        cause);
  }

  /**
   * Creates an invoice exception with explicit status, code, and message key.
   *
   * @param httpStatus HTTP status code
   * @param code stable machine-readable error code
   * @param messageKey namespaced i18n message key
   * @param message human-readable diagnostic message
   */
  public InvoiceException(
      final int httpStatus,
      final String code,
      final String messageKey,
      final String message) {
    this(httpStatus, code, messageKey, message, Map.of(), null);
  }

  /**
   * Creates an invoice exception with explicit status, code, message key, details, and cause.
   *
   * @param httpStatus HTTP status code
   * @param code stable machine-readable error code
   * @param messageKey namespaced i18n message key
   * @param message human-readable diagnostic message
   * @param details optional structured metadata map
   * @param cause optional root cause
   */
  public InvoiceException(
      final int httpStatus,
      final String code,
      final String messageKey,
      final String message,
      final Map<String, Object> details,
      final Throwable cause) {
    super(message, cause);
    this.httpStatus = httpStatus;
    this.code = code;
    this.messageKey = messageKey;
    this.details = copyDetails(details);
  }

  private static Map<String, Object> copyDetails(final Map<String, Object> source) {
    if (source == null || source.isEmpty()) {
      return Map.of();
    }
    Map<String, Object> copy = new LinkedHashMap<>();
    source.forEach(
        (key, value) -> {
          if (key != null) {
            copy.put(key, value);
          }
        });
    return Collections.unmodifiableMap(copy);
  }

  /** Returns the HTTP status code associated with this error. */
  public int httpStatus() {
    return httpStatus;
  }

  /** Returns the stable machine-readable domain error code. */
  public String code() {
    return code;
  }

  /** Returns the namespaced {@code invoice.error.*} i18n message key. */
  public String messageKey() {
    return messageKey;
  }

  /** Returns optional immutable diagnostic details attached to this error. */
  public Map<String, Object> details() {
    return details;
  }

  @Override
  public String remoteErrorCode() {
    return InvoiceErrorDecoder.PREFIX + code;
  }
}
