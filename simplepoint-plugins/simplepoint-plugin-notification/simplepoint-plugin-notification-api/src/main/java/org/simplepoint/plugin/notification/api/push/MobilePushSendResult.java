package org.simplepoint.plugin.notification.api.push;

/** Delivery outcome reported by a {@link MobilePushTransport}. */
public record MobilePushSendResult(Status status, String detail) {

  /** Outcome classification controlling outbox retry and token hygiene. */
  public enum Status {
    DELIVERED,
    RETRYABLE_FAILURE,
    INVALID_TOKEN,
    PERMANENT_FAILURE
  }

  /** Creates a delivered outcome. */
  public static MobilePushSendResult delivered() {
    return new MobilePushSendResult(Status.DELIVERED, null);
  }

  /** Creates a retryable failure outcome (e.g. timeout or 5xx/429). */
  public static MobilePushSendResult retryable(final String detail) {
    return new MobilePushSendResult(Status.RETRYABLE_FAILURE, detail);
  }

  /** Creates an invalid-token outcome indicating the device binding must be deactivated. */
  public static MobilePushSendResult invalidToken(final String detail) {
    return new MobilePushSendResult(Status.INVALID_TOKEN, detail);
  }

  /** Creates a non-retryable permanent failure outcome. */
  public static MobilePushSendResult permanentFailure(final String detail) {
    return new MobilePushSendResult(Status.PERMANENT_FAILURE, detail);
  }
}
