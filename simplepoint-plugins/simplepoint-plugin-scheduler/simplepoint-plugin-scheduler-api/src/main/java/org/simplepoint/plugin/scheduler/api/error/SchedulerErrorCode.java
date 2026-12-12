package org.simplepoint.plugin.scheduler.api.error;

/** Stable, namespaced domain error codes for the unified scheduler center. */
public enum SchedulerErrorCode {
  JOB_NOT_FOUND("scheduler.error.jobNotFound", 404),
  JOB_INVALID("scheduler.error.jobInvalid", 400),
  JOB_CONFLICT("scheduler.error.jobConflict", 409),
  TENANT_QUOTA_EXCEEDED("scheduler.error.tenantQuotaExceeded", 400),
  INTERVAL_TOO_FREQUENT("scheduler.error.intervalTooFrequent", 400),
  ACCESS_DENIED("scheduler.error.accessDenied", 403),
  ENGINE_UNAVAILABLE("scheduler.error.engineUnavailable", 503);

  private final String messageKey;
  private final int httpStatus;

  SchedulerErrorCode(String messageKey, int httpStatus) {
    this.messageKey = messageKey;
    this.httpStatus = httpStatus;
  }

  /** Returns the stable i18n message key for public error responses. */
  public String messageKey() {
    return messageKey;
  }

  /** Returns the HTTP status code associated with this error code. */
  public int httpStatus() {
    return httpStatus;
  }
}
