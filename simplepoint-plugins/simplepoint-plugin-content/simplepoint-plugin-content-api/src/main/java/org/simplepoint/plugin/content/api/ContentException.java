package org.simplepoint.plugin.content.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Typed domain exception carrying stable error code and i18n messageKey. */
public final class ContentException extends RuntimeException {

  private final ContentErrorCode errorCode;
  private final Map<String, Object> details;

  /** Creates an exception using the default message for the given error code. */
  public ContentException(final ContentErrorCode errorCode) {
    this(errorCode, errorCode.defaultMessage(), Map.of());
  }

  /** Creates an exception with the given error code and custom message. */
  public ContentException(final ContentErrorCode errorCode, final String message) {
    this(errorCode, message, Map.of());
  }

  /** Creates an exception with the given error code, custom message, and structured details. */
  public ContentException(
      final ContentErrorCode errorCode, final String message, final Map<String, Object> details) {
    super(message == null || message.isBlank() ? errorCode.defaultMessage() : message);
    this.errorCode = errorCode;
    this.details =
        details == null || details.isEmpty()
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(details));
  }

  /** Returns the stable error code string. */
  public String code() {
    return errorCode.code();
  }

  /** Returns the HTTP status code mapped to this exception. */
  public int httpStatus() {
    return errorCode.httpStatus();
  }

  /** Returns the i18n message key for this exception. */
  public String messageKey() {
    return errorCode.messageKey();
  }

  /** Returns an unmodifiable map of diagnostic details associated with this exception. */
  public Map<String, Object> details() {
    return details;
  }
}
