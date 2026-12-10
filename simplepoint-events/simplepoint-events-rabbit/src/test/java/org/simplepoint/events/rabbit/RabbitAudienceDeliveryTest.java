package org.simplepoint.events.rabbit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventSubscription;
import org.simplepoint.events.jdbc.EventCodec;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

/** Runs against an isolated broker preloaded with form-integrations-v1.json and per-user ACLs. */
@EnabledIfEnvironmentVariable(named = "SP_FORM_INTEGRATION_RABBIT_PORT", matches = "[0-9]+")
class RabbitAudienceDeliveryTest {
  @Test
  void targetedMessageReachesOnlyTheBoundTenantAndService() {
    var app = connection("app", "APP");
    var erp = connection("erp-warehouse", "ERP");
    var audit = connection("audit-warehouse", "AUDIT");
    try {
      var codec = new EventCodec();
      var transport =
          new RabbitEventTransport(new RabbitTemplate(app), codec, Duration.ofSeconds(10));
      var event = delivery("tenant-example", "erp-warehouse", "SUBMITTED");
      var other = delivery("tenant-example", "audit-warehouse", "APPROVED");
      transport.send(event);
      transport.send(other);
      var erpTemplate = new RabbitTemplate(erp);
      var auditTemplate = new RabbitTemplate(audit);
      var received = erpTemplate.receive("sp.form.delivery.erp-warehouse", 5000);
      assertThat(received).isNotNull();
      assertThat(received.getMessageProperties().getReceivedUserId()).isEqualTo("app");
      assertThat(codec.decode(received.getBody())).isEqualTo(event);
      assertThat(erpTemplate.receive("sp.form.delivery.erp-warehouse", 100)).isNull();
      var second = auditTemplate.receive("sp.form.delivery.audit-warehouse", 5000);
      assertThat(second).isNotNull();
      assertThat(codec.decode(second.getBody())).isEqualTo(other);
      assertThat(auditTemplate.receive("sp.form.delivery.audit-warehouse", 100)).isNull();
      assertThatThrownBy(() -> auditTemplate.receive("sp.form.delivery.erp-warehouse"))
          .isInstanceOf(AmqpException.class);
      assertThatThrownBy(
              () -> transport.send(delivery("tenant-other", "erp-warehouse", "SUBMITTED")))
          .isInstanceOf(IllegalStateException.class);
    } finally {
      app.destroy();
      erp.destroy();
      audit.destroy();
    }
  }

  @Test
  void externalServiceCanWriteOnlyItsOwnRouteAndReceiveItsBusinessReceipt() {
    var app = connection("app", "APP");
    var producer = connection("ext-erp-warehouse", "ERP");
    var audit = connection("audit-warehouse", "AUDIT");
    try {
      var codec = new EventCodec();
      var producerTemplate = new RabbitTemplate(producer);
      var platformTemplate = new RabbitTemplate(app);
      var sender = new RabbitEventTransport(producerTemplate, codec, Duration.ofSeconds(10));
      final var platform =
          new RabbitEventTransport(platformTemplate, codec, Duration.ofSeconds(10));
      var contract =
          new EventSubscription(
              "form-integration.ext-erp-warehouse",
              "ext-erp-warehouse",
              "form.external.action",
              1,
              "tenant-example");
      var event =
          new EventMessage(
              UUID.randomUUID(),
              contract.eventType(),
              1,
              contract.producer(),
              "tenant-example",
              "page",
              1,
              "request",
              "grant",
              Instant.now(),
              JsonNodeFactory.instance.objectNode().put("kind", "INVOKE"));
      sender.send(event);
      var message =
          platformTemplate.receive(
              EventInfrastructureConfiguration.queueName("app", contract.id()), 5000);
      assertThat(message).isNotNull();
      assertThat(message.getMessageProperties().getReceivedUserId()).isEqualTo(contract.producer());
      assertThat(message.getMessageProperties().getReceivedExchange())
          .isEqualTo(RabbitEventTransport.exchange(contract.producer()));
      assertThat(message.getMessageProperties().getReceivedRoutingKey())
          .isEqualTo("form.external.action.v1");
      contract.validate(codec.decode(message.getBody()));
      var otherTenant =
          new EventMessage(
              UUID.randomUUID(),
              event.eventType(),
              1,
              event.producer(),
              "other",
              event.resourceId(),
              event.generation(),
              event.operationId(),
              event.correlationId(),
              event.occurredAt(),
              event.payload());
      assertThatThrownBy(() -> contract.validate(otherTenant))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(
              () -> sender.send(delivery("tenant-example", "erp-warehouse", "SUBMITTED")))
          .isInstanceOf(RuntimeException.class);
      assertThatThrownBy(() -> producerTemplate.receive("sp.form.delivery.audit-warehouse"))
          .isInstanceOf(AmqpException.class);

      var receipt =
          new EventMessage(
              UUID.randomUUID(),
              "form.external.delivery",
              1,
              "app",
              event.tenantId(),
              event.resourceId(),
              event.generation(),
              event.operationId(),
              event.correlationId(),
              Instant.now(),
              JsonNodeFactory.instance.objectNode().put("kind", "INVOCATION_RECEIPT"),
              "erp-warehouse");
      platform.send(receipt);
      var received = producerTemplate.receive("sp.form.delivery.erp-warehouse", 5000);
      assertThat(received).isNotNull();
      assertThat(codec.decode(received.getBody())).isEqualTo(receipt);
      assertThat(new RabbitTemplate(audit).receive("sp.form.delivery.audit-warehouse", 100))
          .isNull();
    } finally {
      app.destroy();
      producer.destroy();
      audit.destroy();
    }
  }

  private EventMessage delivery(String tenant, String audience, String state) {
    return new EventMessage(
        UUID.randomUUID(),
        "form.integration.delivery",
        1,
        "app",
        tenant,
        "page",
        1,
        UUID.randomUUID().toString(),
        "submission",
        Instant.now(),
        JsonNodeFactory.instance.objectNode().put("event", state),
        audience);
  }

  private CachingConnectionFactory connection(String user, String credential) {
    var connection =
        new CachingConnectionFactory(
            "127.0.0.1", Integer.parseInt(System.getenv("SP_FORM_INTEGRATION_RABBIT_PORT")));
    connection.setVirtualHost("/simplepoint");
    connection.setUsername(user);
    connection.setPassword(System.getenv("SP_FORM_INTEGRATION_" + credential + "_PASSWORD"));
    connection.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
    connection.setPublisherReturns(true);
    return connection;
  }
}
