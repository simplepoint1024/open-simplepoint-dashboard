package org.simplepoint.plugin.app.form.api.model;

import java.time.Instant;
import java.util.Map;

/** Trusted scheduler callback command targeting a published APP form step or periodic rule. */
public record FormScheduleCallbackCommand(
    String executionId,
    String jobId,
    String tenantId,
    String applicationId,
    String pageId,
    String formId,
    Integer formVersion,
    String recordId,
    String submissionId,
    String triggerKey,
    String callbackKind,
    String actorId,
    Instant scheduledAt,
    Map<String, String> parameters) {

  /** Copies optional parameters into an immutable map and validates required fields. */
  public FormScheduleCallbackCommand {
    if (executionId == null || executionId.isBlank() || executionId.length() > 128) {
      throw new IllegalArgumentException("executionId is required");
    }
    if (jobId == null || jobId.isBlank() || jobId.length() > 64) {
      throw new IllegalArgumentException("jobId is required");
    }
    if (tenantId == null || tenantId.isBlank() || tenantId.length() > 64) {
      throw new IllegalArgumentException("tenantId is required");
    }
    if (applicationId == null || applicationId.isBlank() || applicationId.length() > 64) {
      throw new IllegalArgumentException("applicationId is required");
    }
    if (pageId == null || pageId.isBlank() || pageId.length() > 64) {
      throw new IllegalArgumentException("pageId is required");
    }
    if (triggerKey == null || triggerKey.isBlank() || triggerKey.length() > 64) {
      throw new IllegalArgumentException("triggerKey is required");
    }
    parameters = parameters == null ? Map.of() : Map.copyOf(parameters);
  }
}
