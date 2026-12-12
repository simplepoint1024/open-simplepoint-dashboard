package org.simplepoint.plugin.scheduler.engine;

/** JSON-serialized task payload stored in {@code sp_scheduler_tasks.task_data}. */
public record SchedulerTaskPayload(
    String jobId, long generation, String triggerType, int attempt, String triggeredBy) {}
