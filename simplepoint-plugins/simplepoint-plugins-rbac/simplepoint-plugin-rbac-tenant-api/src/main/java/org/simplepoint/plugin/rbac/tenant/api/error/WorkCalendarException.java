package org.simplepoint.plugin.rbac.tenant.api.error;

/** Domain exception for work-calendar management with stable codes and translation keys. */
public class WorkCalendarException extends RuntimeException {

  /** Stable diagnostic codes for work-calendar operations. */
  public enum Code {
    INVALID_REQUEST(400, "workCalendars.error.invalidRequest"),
    NOT_FOUND(404, "workCalendars.error.notFound"),
    ACCESS_DENIED(403, "workCalendars.error.accessDenied"),
    PLATFORM_TEMPLATE_READONLY(409, "workCalendars.error.platformTemplateReadonly"),
    BUILTIN_PROTECTED(409, "workCalendars.error.builtInProtected"),
    DUPLICATE_CODE(409, "workCalendars.error.duplicateCode"),
    DUPLICATE_DATE(409, "workCalendars.error.duplicateDate"),
    TENANT_SCOPE_REQUIRED(400, "workCalendars.error.tenantScopeRequired");

    private final int httpStatus;
    private final String messageKey;

    Code(int httpStatus, String messageKey) {
      this.httpStatus = httpStatus;
      this.messageKey = messageKey;
    }

    /** Returns the HTTP status code associated with this error. */
    public int httpStatus() {
      return httpStatus;
    }

    /** Returns the stable i18n message key associated with this error. */
    public String messageKey() {
      return messageKey;
    }
  }

  private final Code code;

  /** Creates a work-calendar exception with a fixed diagnostic code. */
  public WorkCalendarException(Code code) {
    super(code.name());
    this.code = code;
  }

  /** Creates a work-calendar exception with a fixed diagnostic code and detail message. */
  public WorkCalendarException(Code code, String message) {
    super(message);
    this.code = code;
  }

  /** Returns the diagnostic error code. */
  public Code code() {
    return code;
  }

  /** Returns the stable namespaced i18n message key. */
  public String messageKey() {
    return code.messageKey();
  }
}
