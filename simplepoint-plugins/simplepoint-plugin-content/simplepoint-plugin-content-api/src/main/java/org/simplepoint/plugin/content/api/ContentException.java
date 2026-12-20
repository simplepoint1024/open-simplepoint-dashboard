package org.simplepoint.plugin.content.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Typed domain exception carrying stable error code and i18n messageKey. */
public final class ContentException extends RuntimeException {

  private final ContentErrorCode errorCode;
  private final Map<String, Object> details;

  public ContentException(final ContentErrorCode errorCode) {
    this(errorCode, errorCode.defaultMessage(), Map.of());
  }

  public ContentException(final ContentErrorCode errorCode, final String message) {
    this(errorCode, message, Map.of());
  }

  public ContentException(
      final ContentErrorCode errorCode, final String message, final Map<String, Object> details) {
    super(message == null || message.isBlank() ? errorCode.defaultMessage() : message);
    this.errorCode = errorCode;
    this.details =
        details == null || details.isEmpty()
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(details));
  }

  public String code() {
    return errorCode.code();
  }

  public int httpStatus() {
    return errorCode.httpStatus();
  }

  public String messageKey() {
    return errorCode.messageKey();
  }

  public Map<String, Object> details() {
    return details;
  }
}
