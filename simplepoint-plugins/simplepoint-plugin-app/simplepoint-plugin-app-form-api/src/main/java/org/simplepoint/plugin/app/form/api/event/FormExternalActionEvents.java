package org.simplepoint.plugin.app.form.api.event;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventPublication;
import org.simplepoint.events.api.EventSubscription;

/** External action commands and receipts. The inbound actor is authenticated by the broker. */
public final class FormExternalActionEvents {
  public static final EventPublication INGRESS = new EventPublication("form.external.action", 1);
  public static final EventPublication DELIVERY = new EventPublication("form.external.delivery", 1);

  private FormExternalActionEvents() {}

  /** Builds an ingress event subscription for the given producer and tenant. */
  public static EventSubscription subscription(String producer, String tenant) {
    return new EventSubscription(
        "form-integration." + producer,
        producer,
        INGRESS.eventType(),
        INGRESS.schemaVersion(),
        tenant);
  }

  /** Outcome status reported by an external action execution. */
  public enum ResultStatus {
    SUCCEEDED,
    REJECTED
  }

  /** External action completion report with input fingerprint, status, and optional outputs. */
  public record Report(
      String inputFingerprint,
      ResultStatus status,
      java.util.Map<String, org.simplepoint.plugin.app.form.api.model.FormValue> outputs) {
    /** Creates a report with no output values. */
    public Report(String inputFingerprint, ResultStatus status) {
      this(inputFingerprint, status, java.util.Map.of());
    }

    /** Copies output values defensively to keep the report immutable. */
    public Report {
      outputs = java.util.Map.copyOf(outputs);
    }
  }

  /** External action invocation payload with input object and optional title. */
  public record Invoke(JsonNode input, String title) {}

  /** Parses and validates an inbound external invocation event. */
  public static Invoke readInvoke(EventMessage event) {
    JsonNode payload = event.payload();
    JsonNode input = payload.path("input");
    String title = payload.path("title").textValue();
    if (!INGRESS.accepts(event)
        || !"INVOKE".equals(payload.path("kind").textValue())
        || payload.size() != (payload.has("title") ? 3 : 2)
        || !input.isObject()
        || input.size() > 40
        || payload.has("title") && (title == null || title.isBlank() || title.length() > 240)
        || !digest(event.correlationId())
        || !event.operationId().matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,95}")
        || !event.resourceId().matches("[A-Za-z0-9][A-Za-z0-9-]{0,35}")
        || event.generation() < 1) {
      throw new IllegalArgumentException("Invalid external form invocation");
    }
    return new Invoke(input, title);
  }

  /** Parses and validates an inbound external action completion report event. */
  public static Report readReport(EventMessage event) {
    JsonNode payload = event.payload();
    String fingerprint = payload.path("inputFingerprint").textValue();
    String status = payload.path("status").textValue();
    var outputs = payload.path("outputs");
    if (!INGRESS.accepts(event)
        || !"REPORT".equals(payload.path("kind").textValue())
        || payload.size() != (outputs.isMissingNode() ? 3 : 4)
        || !digest(fingerprint)
        || !digest(event.operationId())
        || !digest(event.correlationId())
        || event.generation() < 1
        || status == null) {
      throw new IllegalArgumentException("Invalid external action result");
    }
    var values =
        new java.util.LinkedHashMap<String, org.simplepoint.plugin.app.form.api.model.FormValue>();
    if (!outputs.isMissingNode()) {
      if (!outputs.isObject() || outputs.size() > 16) {
        throw new IllegalArgumentException("Invalid external result outputs");
      }
      outputs
          .fields()
          .forEachRemaining(
              entry -> {
                var input = entry.getValue();
                var value = input.path("value");
                var kind = input.path("kind").textValue();
                if (!entry.getKey().matches("[A-Za-z0-9_-]{1,64}")
                    || !input.isObject()
                    || kind == null
                    || input.size() != (value.isMissingNode() ? 1 : 2)
                    || !(value.isTextual() || value.isNull() || value.isMissingNode())) {
                  throw new IllegalArgumentException("Invalid external result output");
                }
                values.put(
                    entry.getKey(),
                    new org.simplepoint.plugin.app.form.api.model.FormValue(
                        org.simplepoint.plugin.app.form.api.model.FormValueKind.valueOf(kind),
                        value.textValue()));
              });
    }
    return new Report(fingerprint, ResultStatus.valueOf(status), values);
  }

  /** Returns whether the value is a 64-character lowercase hexadecimal digest. */
  public static boolean digest(String value) {
    return value != null && value.matches("[a-f0-9]{64}");
  }

  /** Creates an outbound action-requested event message for an external audience. */
  public static EventMessage requested(
      String tenant,
      String page,
      long generation,
      String operation,
      String submission,
      String audience,
      String fingerprint,
      Instant now) {
    var payload =
        JsonNodeFactory.instance
            .objectNode()
            .put("kind", "ACTION_REQUESTED")
            .put("inputReference", operation)
            .put("inputFingerprint", fingerprint);
    return outgoing(
        tenant, page, generation, operation, submission, audience, operation, now, payload);
  }

  /** Creates an outbound receipt event message reporting external action processing status. */
  public static EventMessage receipt(
      String tenant,
      String page,
      long generation,
      String operation,
      String correlation,
      String audience,
      String identity,
      String kind,
      String status,
      String reference,
      String error,
      Instant now) {
    var payload = JsonNodeFactory.instance.objectNode().put("kind", kind).put("status", status);
    if (reference != null) {
      payload.put("reference", reference);
    }
    if (error != null) {
      payload.put("code", error);
    }
    return outgoing(
        tenant, page, generation, operation, correlation, audience, identity, now, payload);
  }

  /** Returns whether the event ID matches the deterministic delivery ID for the identity. */
  public static boolean identifiesDelivery(EventMessage event, String identity) {
    return event.eventId().equals(deliveryId(event.audience(), identity, event.payload()));
  }

  private static UUID deliveryId(String audience, String identity, JsonNode payload) {
    return UUID.nameUUIDFromBytes(
        (DELIVERY.eventType()
                + ":"
                + audience
                + ":"
                + identity
                + ":"
                + payload.path("kind").textValue())
            .getBytes(StandardCharsets.UTF_8));
  }

  private static EventMessage outgoing(
      String tenant,
      String page,
      long generation,
      String operation,
      String correlation,
      String audience,
      String identity,
      Instant now,
      JsonNode payload) {
    UUID eventId = deliveryId(audience, identity, payload);
    return new EventMessage(
        eventId,
        DELIVERY.eventType(),
        DELIVERY.schemaVersion(),
        "app",
        tenant,
        page,
        generation,
        operation,
        correlation,
        now,
        payload,
        audience);
  }
}
