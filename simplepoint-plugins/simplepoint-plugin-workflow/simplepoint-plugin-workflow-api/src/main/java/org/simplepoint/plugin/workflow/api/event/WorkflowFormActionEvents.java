package org.simplepoint.plugin.workflow.api.event;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventPublication;
import org.simplepoint.events.api.EventSubscription;

/** Authenticated approval occurrences and acknowledgements pinned to one engine wait occurrence. */
public final class WorkflowFormActionEvents {
  public static final EventPublication APPROVED =
      new EventPublication("workflow.form-node-approved", 1);
  public static final EventPublication RESUME =
      new EventPublication("form.workflow-resume-requested", 1);
  public static final EventSubscription PROJECT_NODE =
      new EventSubscription("form-submission.project-node", "workflow", APPROVED.eventType(), 1);
  public static final EventSubscription RESUME_WAIT =
      new EventSubscription("form-submission.resume-wait", "app", RESUME.eventType(), 1);

  private WorkflowFormActionEvents() {}

  /** Creates a node-approved event pinned to one submission and task occurrence. */
  public static EventMessage approved(
      String tenant, String submission, int definitionVersion, Approval approval, Instant at) {
    var payload = JsonNodeFactory.instance.objectNode();
    payload.put("instance", approval.instance());
    payload.put("node", approval.node());
    payload.put("task", approval.task());
    var waits = payload.putObject("waits");
    approval.waits().forEach(waits::put);
    return event(
        APPROVED, "workflow", tenant, submission, definitionVersion, approval.task(), at, payload);
  }

  /** Validates and extracts the approval payload from a node-approved event. */
  public static Approval approval(EventMessage event) {
    PROJECT_NODE.validate(event);
    scope(event);
    var payload = event.payload();
    if (!payload.path("waits").isObject()) {
      throw invalid();
    }
    Map<String, String> waits = new LinkedHashMap<>();
    payload
        .path("waits")
        .fields()
        .forEachRemaining(entry -> waits.put(entry.getKey(), entry.getValue().textValue()));
    var result =
        new Approval(
            payload.path("instance").textValue(),
            payload.path("node").textValue(),
            payload.path("task").textValue(),
            waits);
    if (!event.operationId().equals(result.task())) {
      throw invalid();
    }
    return result;
  }

  /** Creates a resume-wait event targeting a pinned engine wait occurrence. */
  public static EventMessage resume(
      String tenant,
      String submission,
      int definitionVersion,
      String operation,
      Wait wait,
      Instant at) {
    var payload = JsonNodeFactory.instance.objectNode();
    payload.put("instance", wait.instance());
    payload.put("node", wait.node());
    payload.put("token", wait.token());
    return event(RESUME, "app", tenant, submission, definitionVersion, operation, at, payload);
  }

  /** Validates and extracts the wait token payload from a resume event. */
  public static Wait wait(EventMessage event) {
    RESUME_WAIT.validate(event);
    scope(event);
    submission(event.operationId());
    var payload = event.payload();
    return new Wait(
        payload.path("instance").textValue(),
        payload.path("node").textValue(),
        payload.path("token").textValue());
  }

  private static EventMessage event(
      EventPublication publication,
      String producer,
      String tenant,
      String submission,
      int generation,
      String operation,
      Instant at,
      com.fasterxml.jackson.databind.JsonNode payload) {
    var id =
        UUID.nameUUIDFromBytes(
            (publication.eventType() + ":" + submission + ":" + operation)
                .getBytes(StandardCharsets.UTF_8));
    return new EventMessage(
        id,
        publication.eventType(),
        publication.schemaVersion(),
        producer,
        tenant,
        submission,
        generation,
        operation,
        submission,
        at,
        payload);
  }

  private static void scope(EventMessage event) {
    submission(event.resourceId());
    if (!event.resourceId().equals(event.correlationId())
        || event.generation() < 1
        || event.generation() > Integer.MAX_VALUE) {
      throw invalid();
    }
  }

  private static void submission(String id) {
    if (id == null || !id.matches("[0-9a-f]{64}")) {
      throw invalid();
    }
  }

  private static void engineId(String id) {
    if (id == null || !id.matches("[A-Za-z0-9_-]{1,64}")) {
      throw invalid();
    }
  }

  private static void node(String id) {
    if (id == null || !id.matches("[A-Za-z0-9_.:-]{1,128}")) {
      throw invalid();
    }
  }

  private static IllegalArgumentException invalid() {
    return new IllegalArgumentException("Invalid workflow form action scope");
  }

  /** Approved workflow node details and active wait tokens for projection. */
  public record Approval(String instance, String node, String task, Map<String, String> waits) {
    /** Validates identifiers and copies the wait token map defensively. */
    public Approval {
      engineId(instance);
      WorkflowFormActionEvents.node(node);
      engineId(task);
      if (waits.size() > 24) {
        throw invalid();
      }
      waits.forEach(
          (key, token) -> {
            WorkflowFormActionEvents.node(key);
            engineId(token);
          });
      waits = Map.copyOf(waits);
    }
  }

  /** Engine wait occurrence addressed by instance, node and token. */
  public record Wait(String instance, String node, String token) {
    /** Validates instance, node and wait token identifiers. */
    public Wait {
      engineId(instance);
      WorkflowFormActionEvents.node(node);
      engineId(token);
    }
  }
}
