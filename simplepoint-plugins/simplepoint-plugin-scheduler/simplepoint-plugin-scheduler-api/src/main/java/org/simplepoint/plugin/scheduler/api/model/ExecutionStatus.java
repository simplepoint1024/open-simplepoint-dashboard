package org.simplepoint.plugin.scheduler.api.model;

/** Execution outcome status for one scheduled or manual run attempt. */
public enum ExecutionStatus {
  RUNNING,
  SUCCEEDED,
  FAILED,
  SKIPPED,
  RETRYING
}
