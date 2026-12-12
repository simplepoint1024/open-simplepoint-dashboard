package org.simplepoint.plugin.scheduler.engine;

import java.time.Instant;

/** Abstraction over the persistent JDBC task queue (db-scheduler) for testability and lifecycle. */
public interface SchedulerDispatchBackend {

  /** Replaces any pending execution for {@code instanceId} with a new scheduled fire instant. */
  void schedule(String instanceId, SchedulerTaskPayload payload, Instant executionTime);

  /** Cancels any pending execution for {@code instanceId}; no-op if absent. */
  void cancel(String instanceId);

  /** Returns the executor node name recorded in execution history. */
  String nodeName();
}
