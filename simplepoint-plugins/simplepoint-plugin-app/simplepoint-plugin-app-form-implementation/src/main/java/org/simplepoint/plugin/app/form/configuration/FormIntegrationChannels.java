package org.simplepoint.plugin.app.form.configuration;

import java.util.List;
import java.util.Optional;
import org.simplepoint.events.api.EventMessage;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/** Identities and broker audiences are installed by operators, outside subscription management. */
@ConfigurationProperties("simplepoint.app.form.integration")
public record FormIntegrationChannels(List<Channel> channels) {
  /** Validates channel count limits and uniqueness of client, audience, and producer identities. */
  public FormIntegrationChannels {
    channels = channels == null ? List.of() : List.copyOf(channels);
    if (channels.size() > 64
        || channels.stream().map(Channel::clientId).distinct().count() != channels.size()
        || channels.stream().map(Channel::audience).distinct().count() != channels.size()
        || channels.stream()
                .map(Channel::externalProducer)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .count()
            != channels.stream().filter(channel -> channel.externalProducer() != null).count()) {
      throw new IllegalArgumentException(
          "Integration channels require bounded, unique client and audience identities");
    }
  }

  /** Finds the configured integration channel for the given client identifier. */
  public Optional<Channel> client(String clientId) {
    return channels.stream().filter(channel -> channel.clientId().equals(clientId)).findFirst();
  }

  /** Finds the configured integration channel for the given external broker producer. */
  public Optional<Channel> producer(String producer) {
    return channels.stream()
        .filter(channel -> producer.equals(channel.externalProducer()))
        .findFirst();
  }

  /** Operator-configured integration channel binding tenant, client, audience, and producer. */
  public record Channel(
      String tenantId, String clientId, String audience, String externalProducer) {
    /** Creates an outbound-only integration channel without an external inbound producer. */
    public Channel(String tenantId, String clientId, String audience) {
      this(tenantId, clientId, audience, null);
    }

    /** Validates tenant, client, audience, and optional external producer identifiers. */
    @ConstructorBinding
    public Channel {
      if (tenantId == null
          || !tenantId.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,63}")
          || clientId == null
          || !clientId.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}")) {
        throw new IllegalArgumentException("Invalid integration channel identity");
      }
      EventMessage.token(audience, "integration audience");
      if (externalProducer != null && !externalProducer.matches("ext-[a-z0-9][a-z0-9-]{0,55}")) {
        throw new IllegalArgumentException("Invalid trusted external broker identity");
      }
    }
  }
}
