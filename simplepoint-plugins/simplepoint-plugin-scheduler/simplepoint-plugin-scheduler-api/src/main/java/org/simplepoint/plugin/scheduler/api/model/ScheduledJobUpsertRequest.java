package org.simplepoint.plugin.scheduler.api.model;

import java.util.Map;
import java.util.Objects;

/** Idempotent managed-job upsert request invoked by trusted platform modules such as app-form. */
public record ScheduledJobUpsertRequest(
    String tenantId,
    String sourceModule,
    String businessKey,
    String sourceRecordId,
    String name,
    String description,
    ScheduledJobHandlerType handlerType,
    Map<String, Object> payload,
    ScheduleRuleSpec schedule,
    Integer maxRetries,
    Integer retryBackoffSeconds,
    String actorId) {

  /** Validates required managed-job ownership and schedule metadata. */
  public ScheduledJobUpsertRequest {
    if (sourceModule == null || sourceModule.isBlank() || sourceModule.length() > 64) {
      throw new IllegalArgumentException("sourceModule is required");
    }
    if (businessKey == null || businessKey.isBlank() || businessKey.length() > 160) {
      throw new IllegalArgumentException("businessKey is required");
    }
    if (name == null || name.isBlank() || name.length() > 160) {
      throw new IllegalArgumentException("name is required");
    }
    Objects.requireNonNull(handlerType, "handlerType");
    Objects.requireNonNull(schedule, "schedule");
    payload = payload == null ? Map.of() : Map.copyOf(payload);
  }
}
