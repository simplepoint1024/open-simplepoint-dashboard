package org.simplepoint.plugin.app.form.api.model;

/**
 * Result returned by APP form domain after executing a scheduled callback.
 *
 * <p>When {@code cancelJob} is {@code true}, the scheduler immediately cancels the managed job
 * instead of retrying (for example, when the target record was deleted or the page went offline).
 */
public record FormScheduleCallbackResult(
    boolean succeeded, String summary, String resultRecordId, boolean cancelJob) {

  /** Creates a standard callback result without requesting permanent job cancellation. */
  public FormScheduleCallbackResult(
      final boolean succeeded, final String summary, final String resultRecordId) {
    this(succeeded, summary, resultRecordId, false);
  }
}
