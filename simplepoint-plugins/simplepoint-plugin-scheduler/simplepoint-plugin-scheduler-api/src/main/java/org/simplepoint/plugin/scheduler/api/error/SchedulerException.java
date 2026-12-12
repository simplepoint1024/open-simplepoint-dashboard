package org.simplepoint.plugin.scheduler.api.error;

/** Domain exception carrying a stable error code and messageKey for scheduler operations. */
public class SchedulerException extends RuntimeException {
  private final SchedulerErrorCode errorCode;

  /** Creates a scheduler domain exception with a diagnostic message. */
  public SchedulerException(SchedulerErrorCode errorCode, String message) {
    super(message);
    this.errorCode = errorCode;
  }

  /** Creates a scheduler domain exception preserving its cause. */
  public SchedulerException(SchedulerErrorCode errorCode, String message, Throwable cause) {
    super(message, cause);
    this.errorCode = errorCode;
  }

  /** Returns the stable scheduler error code. */
  public SchedulerErrorCode errorCode() {
    return errorCode;
  }
}
