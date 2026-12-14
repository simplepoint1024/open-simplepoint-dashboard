package org.simplepoint.plugin.attendance.api;

/** Domain exception carrying a stable namespaced {@code messageKey} and HTTP status code. */
public final class AttendanceException extends RuntimeException {

  private final int httpStatus;
  private final String code;
  private final String messageKey;

  /** Creates a typed attendance domain error. */
  public AttendanceException(
      final int httpStatus,
      final String code,
      final String messageKey,
      final String message) {
    super(message);
    this.httpStatus = httpStatus;
    this.code = code;
    this.messageKey = messageKey;
  }

  /** Returns the HTTP status code mapped by the REST adapter. */
  public int httpStatus() {
    return httpStatus;
  }

  /** Returns the stable diagnostic error code. */
  public String code() {
    return code;
  }

  /** Returns the stable namespaced i18n message key. */
  public String messageKey() {
    return messageKey;
  }
}
