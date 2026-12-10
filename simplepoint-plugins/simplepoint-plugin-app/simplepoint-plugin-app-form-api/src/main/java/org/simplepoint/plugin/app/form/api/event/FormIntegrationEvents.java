package org.simplepoint.plugin.app.form.api.event;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventPublication;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Kind;

/** An audience-bound delivery. Stored outbox messages carry references only. */
public final class FormIntegrationEvents {
  public static final EventPublication DELIVERY =
      new EventPublication("form.integration.delivery", 1);

  private FormIntegrationEvents() {}

  /** Builds a reference-only integration delivery event message for an external audience. */
  public static EventMessage delivery(
      String audience,
      String tenant,
      String page,
      int formVersion,
      String submission,
      String delivery,
      String subscription,
      Kind kind,
      long recordRevision,
      String process,
      Instant occurredAt) {
    var data =
        JsonNodeFactory.instance
            .objectNode()
            .put("deliveryId", delivery)
            .put("subscriptionId", subscription)
            .put("event", kind.name())
            .put("recordRevision", recordRevision)
            .put("mode", "REFERENCE");
    if (process != null) {
      data.put("processInstanceId", process);
    }
    UUID id =
        UUID.nameUUIDFromBytes(
            (DELIVERY.eventType() + ":" + delivery).getBytes(StandardCharsets.UTF_8));
    return new EventMessage(
        id,
        DELIVERY.eventType(),
        DELIVERY.schemaVersion(),
        "app",
        tenant,
        page,
        formVersion,
        delivery,
        submission,
        occurredAt,
        data,
        audience);
  }
}
