package org.simplepoint.plugin.notification.api.service;

/** Dispatches bounded batches of due mobile push outbox records through the configured transport. */
public interface MobilePushDispatcher {

  /** Processes one bounded batch of due mobile push records and returns the count inspected. */
  int dispatchDueBatch();
}
