package org.simplepoint.plugin.scheduler.api.model;

import java.util.Map;

/** User-authored command for creating or updating a scheduled job in the active workspace. */
public record ScheduledJobCommand(
    String code,
    String name,
    String description,
    ScheduledJobHandlerType handlerType,
    Map<String, Object> payload,
    ScheduleRuleSpec schedule,
    Integer maxRetries,
    Integer retryBackoffSeconds,
    Integer circuitBreakerThreshold,
    Boolean enabled) {

  /** Copies optional payload map into an immutable map. */
  public ScheduledJobCommand {
    payload = payload == null ? Map.of() : Map.copyOf(payload);
  }
}
