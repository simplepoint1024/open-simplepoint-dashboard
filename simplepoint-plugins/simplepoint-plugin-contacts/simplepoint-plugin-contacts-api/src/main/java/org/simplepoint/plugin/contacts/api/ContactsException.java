package org.simplepoint.plugin.contacts.api;

/** Domain exception carrying HTTP status, stable diagnostic code, and i18n message key. */
public final class ContactsException extends RuntimeException {

  private final int httpStatus;
  private final String code;
  private final String messageKey;

  /** Creates a structured contacts domain exception. */
  public ContactsException(
      final int httpStatus,
      final String code,
      final String messageKey,
      final String message) {
    super(message);
    this.httpStatus = httpStatus;
    this.code = code;
    this.messageKey = messageKey;
  }

  /** Returns the HTTP status code to report. */
  public int httpStatus() {
    return httpStatus;
  }

  /** Returns the stable machine-readable error code. */
  public String code() {
    return code;
  }

  /** Returns the namespaced i18n translation key. */
  public String messageKey() {
    return messageKey;
  }
}
