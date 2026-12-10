package org.simplepoint.plugin.app.form.service;

import java.util.List;
import org.simplepoint.events.api.EventHandler;
import org.simplepoint.events.api.EventIngressProvider;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventSubscription;
import org.simplepoint.plugin.app.form.api.event.FormExternalActionEvents;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels.Channel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Installs one exact trusted inbound subscription per configured external service. */
@Component
@ConditionalOnProperty(prefix = "simplepoint.events", name = "enabled", havingValue = "true")
public class FormExternalActionIngress implements EventIngressProvider {
  private final List<EventHandler> handlers;

  /** Creates the external action ingress provider for configured external channels. */
  public FormExternalActionIngress(
      FormIntegrationChannels channels,
      FormExternalInvocationJournal invocations,
      FormExternalResultService results) {
    this.handlers =
        channels.channels().stream()
            .filter(channel -> channel.externalProducer() != null)
            .<EventHandler>map(channel -> new Handler(channel, invocations, results))
            .toList();
  }

  @Override
  public List<EventHandler> handlers() {
    return handlers;
  }

  private record Handler(
      Channel channel, FormExternalInvocationJournal invocations, FormExternalResultService results)
      implements EventHandler {
    @Override
    public EventSubscription subscription() {
      return FormExternalActionEvents.subscription(channel.externalProducer(), channel.tenantId());
    }

    @Override
    public void handle(EventMessage event) {
      subscription().validate(event);
      String kind = event.payload().path("kind").asText();
      switch (kind) {
        case "INVOKE" ->
            invocations.accept(channel, event, FormExternalActionEvents.readInvoke(event));
        case "REPORT" -> results.report(channel, event, FormExternalActionEvents.readReport(event));
        default -> throw new IllegalArgumentException("Invalid external form event kind");
      }
    }
  }
}
