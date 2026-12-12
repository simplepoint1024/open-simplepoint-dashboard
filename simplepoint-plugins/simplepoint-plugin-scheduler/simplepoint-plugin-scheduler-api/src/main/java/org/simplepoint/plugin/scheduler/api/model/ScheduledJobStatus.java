package org.simplepoint.plugin.scheduler.api.model;

/** Lifecycle status of a scheduled job definition. */
public enum ScheduledJobStatus {
  ACTIVE,
  PAUSED,
  COMPLETED,
  CANCELLED,
  CIRCUIT_OPEN
}
