package org.simplepoint.plugin.workflow.api.event;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventPublication;
import org.simplepoint.events.api.EventSubscription;

/** Durable protocol for starting a frozen APP submission and projecting its outcome. */
public final class WorkflowSubmissionEvents {
  public static final EventPublication REQUEST =
      new EventPublication("form.workflow.start-requested", 1);
  public static final EventPublication RESULT =
      new EventPublication("workflow.form-submission-result", 1);
  public static final EventSubscription START =
      new EventSubscription("form-submission.start", "app", REQUEST.eventType(), 1);
  public static final EventSubscription PROJECT =
      new EventSubscription("form-submission.project", "workflow", RESULT.eventType(), 1);
  public static final String REJECTED_START = "START_REJECTED";
  private static final Set<String> TERMINAL =
      Set.of("COMPLETED", "REJECTED", "WITHDRAWN", "CANCELED");

  private WorkflowSubmissionEvents() {}

  /** Creates a workflow start request event for a frozen submission. */
  public static EventMessage requested(String tenant, String submission, int version, Instant now) {
    return event(
        REQUEST,
        "app",
        tenant,
        submission,
        version,
        "start",
        now,
        JsonNodeFactory.instance.objectNode());
  }

  /** Creates a workflow submission outcome event for projection. */
  public static EventMessage result(
      String tenant, String submission, int version, Outcome outcome, Instant now) {
    var payload = JsonNodeFactory.instance.objectNode();
    payload.put("state", outcome.state());
    if (outcome.instanceId() != null) {
      payload.put("instanceId", outcome.instanceId());
    }
    if (outcome.errorCode() != null) {
      payload.put("errorCode", outcome.errorCode());
    }
    if (outcome.decidedAt() != null) {
      payload.put("decidedAt", outcome.decidedAt().toString());
    }
    if (outcome.approved() != null) {
      payload.put("approved", outcome.approved());
    }
    return event(RESULT, "workflow", tenant, submission, version, outcome.state(), now, payload);
  }

  /** Validates submission event scope invariants and returns the submission identifier. */
  public static String submission(EventMessage event) {
    if (!event.resourceId().matches("[0-9a-f]{64}")
        || !event.operationId().equals(operation(event.resourceId()))
        || !event.correlationId().equals(event.resourceId())
        || event.generation() < 1
        || event.generation() > Integer.MAX_VALUE) {
      throw new IllegalArgumentException("Invalid workflow submission event scope");
    }
    return event.resourceId();
  }

  /** Validates and extracts the submission outcome from a result event. */
  public static Outcome outcome(EventMessage event) {
    PROJECT.validate(event);
    var payload = event.payload();
    var decidedAt = payload.get("decidedAt");
    var approved = payload.get("approved");
    if (decidedAt != null && !decidedAt.isTextual() || approved != null && !approved.isBoolean()) {
      throw new IllegalArgumentException("Invalid workflow decision time");
    }
    return new Outcome(
        payload.path("state").textValue(),
        payload.path("instanceId").textValue(),
        payload.path("errorCode").textValue(),
        decidedAt == null ? null : Instant.parse(decidedAt.textValue()),
        approved == null ? null : approved.booleanValue());
  }

  /** Builds the deterministic operation identifier for a submission. */
  public static String operation(String submission) {
    return "submission:" + submission;
  }

  /** Returns whether the given workflow state represents a terminal outcome. */
  public static boolean terminal(String state) {
    return state != null && TERMINAL.contains(state);
  }

  private static EventMessage event(
      EventPublication contract,
      String producer,
      String tenant,
      String submission,
      int version,
      String phase,
      Instant now,
      com.fasterxml.jackson.databind.node.ObjectNode payload) {
    UUID id =
        UUID.nameUUIDFromBytes(
            (contract.eventType() + ":" + submission + ":" + phase)
                .getBytes(StandardCharsets.UTF_8));
    return new EventMessage(
        id,
        contract.eventType(),
        contract.schemaVersion(),
        producer,
        tenant,
        submission,
        version,
        operation(submission),
        submission,
        now,
        payload);
  }

  /** A terminal outcome is authoritative over a delayed RUNNING projection. */
  public record Outcome(
      String state,
      String instanceId,
      String errorCode,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          Instant decidedAt,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          Boolean approved) {
    /** Creates a non-terminal or rejected outcome without decision metadata. */
    public Outcome(String state, String instanceId, String errorCode) {
      this(state, instanceId, errorCode, null, null);
    }

    /** Validates state, instance, error code and decision invariants. */
    public Outcome {
      boolean rejected = REJECTED_START.equals(state);
      if (rejected
          ? instanceId != null || errorCode == null || !errorCode.matches("[A-Z_]{1,60}")
          : !("RUNNING".equals(state) || terminal(state))
              || instanceId == null
              || instanceId.isBlank()
              || instanceId.length() > 64
              || errorCode != null) {
        throw new IllegalArgumentException("Invalid workflow submission outcome");
      }
      if (decidedAt != null && !terminal(state)) {
        throw new IllegalArgumentException("A decision time requires a terminal outcome");
      }
      if (approved != null && !"COMPLETED".equals(state)) {
        throw new IllegalArgumentException("An approval decision requires a completed workflow");
      }
    }
  }
}
