package org.simplepoint.plugin.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.simplepoint.events.api.EventSubscription;
import org.simplepoint.events.jdbc.EventCodec;
import org.simplepoint.events.jdbc.EventDispatcher;
import org.simplepoint.events.jdbc.EventRetryPolicy;
import org.simplepoint.events.jdbc.JdbcEventStore;
import org.simplepoint.events.rabbit.RabbitEventReceiver;
import org.simplepoint.events.rabbit.RabbitEventTransport;
import org.simplepoint.plugin.app.form.api.model.FormWorkflowStartInput;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormWorkflowPort;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.simplepoint.plugin.workflow.api.service.WorkflowFormProvider;
import org.simplepoint.plugin.workflow.configuration.WorkflowBusinessRemoteProperties;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.support.DefaultMessagePropertiesConverter;

/** Actual broker routes and transaction receipts, with an isolated Workflow database. */
@EnabledIfEnvironmentVariable(named = "SP_FORM_WORKFLOW_RABBIT_PORT", matches = "[0-9]+")
@EnabledIfEnvironmentVariable(named = "WORKFLOW_TEST_POSTGRES", matches = "1")
class WorkflowSubmissionBrokerTest extends WorkflowEngineFixture {
  private final ApplicationFormWorkflowPort forms = mock(ApplicationFormWorkflowPort.class);

  @Override
  protected List<WorkflowFormProvider> formProviders() {
    return List.of(new ApplicationFormWorkflowProvider(forms));
  }

  @Test
  void recoversStartAfterBrokerUnavailableAndCommitsOneInstanceDespiteRedelivery() {
    String definition = publishBound();
    String submission = "e".repeat(64);
    when(forms.startInput("tenant", submission, 1))
        .thenReturn(
            new FormWorkflowStartInput(
                definition,
                null,
                "actor",
                "采购申请",
                Map.of("amount", "20.01"),
                List.of(),
                true,
                Set.of(),
                Set.of()));
    var codec = new EventCodec();
    var clock = Clock.tickMillis(java.time.ZoneOffset.UTC);
    var retry =
        new EventRetryPolicy(3, Duration.ofSeconds(5), Duration.ofMillis(1), Duration.ofMillis(1));
    var appStore = new JdbcEventStore(source, manager, codec, "app", clock, retry);
    var workflowStore = new JdbcEventStore(source, manager, codec, "workflow", clock, retry);
    doAnswer(
            call -> {
              workflowStore.publish(call.getArgument(0));
              return null;
            })
        .when(events)
        .publish(any());
    var app = connection("app");
    var workflow = connection("workflow");
    try {
      var appTemplate = new RabbitTemplate(app);
      var workflowTemplate = new RabbitTemplate(workflow);
      var appTransport = new RabbitEventTransport(appTemplate, codec, Duration.ofSeconds(2));
      var workflowTransport =
          new RabbitEventTransport(workflowTemplate, codec, Duration.ofSeconds(2));
      var appDispatcher = new EventDispatcher(appStore, appTransport, List.of());
      final var workflowDispatcher =
          new EventDispatcher(workflowStore, workflowTransport, List.of(submissions));
      var request = WorkflowSubmissionEvents.requested("tenant", submission, 1, clock.instant());

      app.setAddresses("127.0.0.1:9");
      transaction.executeWithoutResult(status -> appStore.publish(request));
      assertThat(appDispatcher.dispatch("OUTBOX", 1)).isEqualTo(1);
      assertThat(engine.getRuntimeService().createProcessInstanceQuery().count()).isZero();
      app.setAddresses("127.0.0.1:" + System.getenv("SP_FORM_WORKFLOW_RABBIT_PORT"));
      assertThat(appDispatcher.dispatch("OUTBOX", 1)).isEqualTo(1);
      appTransport.send(request);
      receive(workflowTemplate, "workflow", WorkflowSubmissionEvents.START, workflowStore, codec);
      receive(workflowTemplate, "workflow", WorkflowSubmissionEvents.START, workflowStore, codec);
      assertThat(workflowDispatcher.dispatch("INBOX", 20)).isEqualTo(1);

      var worker =
          new WorkflowSubmissionWorker(
              submissions,
              forms,
              new WorkflowBusinessRuntimeServiceImpl(
                  service, new WorkflowBusinessRemoteProperties(), submissions),
              manager);
      worker.dispatch();
      worker.dispatch();
      var running = transaction.execute(status -> submissions.outcome("tenant", submission, 1));
      assertThat(engine.getRuntimeService().createProcessInstanceQuery().count()).isEqualTo(1);
      String task =
          engine
              .getTaskService()
              .createTaskQuery()
              .processInstanceId(running.instanceId())
              .singleResult()
              .getId();
      transaction.execute(status -> service.withdraw(running.instanceId(), "取消采购", "withdraw"));
      assertThat(engine.getTaskService().createTaskQuery().taskId(task).count()).isZero();
      assertThat(workflowDispatcher.dispatch("OUTBOX", 20)).isEqualTo(2);
      receive(appTemplate, "app", WorkflowSubmissionEvents.PROJECT, appStore, codec);
      receive(appTemplate, "app", WorkflowSubmissionEvents.PROJECT, appStore, codec);
      var projected = new java.util.ArrayList<String>();
      var receiver =
          new org.simplepoint.events.api.EventHandler() {
            @Override
            public EventSubscription subscription() {
              return WorkflowSubmissionEvents.PROJECT;
            }

            @Override
            public void handle(org.simplepoint.events.api.EventMessage event) {
              projected.add(WorkflowSubmissionEvents.outcome(event).state());
            }
          };
      assertThat(
              new EventDispatcher(appStore, appTransport, List.of(receiver)).dispatch("INBOX", 20))
          .isEqualTo(2);
      assertThat(projected).containsExactlyInAnyOrder("RUNNING", "WITHDRAWN");
    } finally {
      app.destroy();
      workflow.destroy();
    }
  }

  private static void receive(
      RabbitTemplate template,
      String owner,
      EventSubscription subscription,
      JdbcEventStore store,
      EventCodec codec) {
    var receiver = new RabbitEventReceiver(subscription, store, codec);
    template.execute(
        channel -> {
          var response = channel.basicGet("sp.events." + owner + "." + subscription.id(), false);
          assertThat(response).isNotNull();
          var properties =
              new DefaultMessagePropertiesConverter()
                  .toMessageProperties(response.getProps(), response.getEnvelope(), "UTF-8");
          receiver.onMessage(new Message(response.getBody(), properties), channel);
          return null;
        });
  }

  private static CachingConnectionFactory connection(String owner) {
    var connection =
        new CachingConnectionFactory(
            "127.0.0.1", Integer.parseInt(System.getenv("SP_FORM_WORKFLOW_RABBIT_PORT")));
    connection.setUsername(owner);
    connection.setPassword(System.getenv("SP_FORM_WORKFLOW_RABBIT_PASSWORD"));
    connection.setVirtualHost("/simplepoint");
    connection.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
    connection.setPublisherReturns(true);
    return connection;
  }

  private String publishBound() {
    return transaction.execute(
        status -> {
          var draft =
              service.createDefinition(
                  new org.simplepoint.plugin.workflow.api.model.WorkflowModels
                      .CreateDefinitionCommand("brokerApproval", "表单审批", null, null));
          var binding =
              new org.simplepoint.plugin.workflow.api.model.WorkflowFormContract.Binding(
                  "simplepoint-app", "form", 1, Map.of("total", "amount"), "main");
          var contract =
              new org.simplepoint.plugin.workflow.api.model.WorkflowFormContract(
                  1,
                  List.of(
                      new org.simplepoint.plugin.workflow.api.model.WorkflowFormContract.Variable(
                          "amount", "金额", "decimal", "both", true, null)),
                  binding,
                  Map.of());
          service.updateDraft(
              draft.definition().id(),
              new org.simplepoint.plugin.workflow.api.model.WorkflowModels.UpdateDraftCommand(
                  1, "表单审批", null, null, draft.bpmnXml(), contract));
          service.publish(
              draft.definition().id(),
              new org.simplepoint.plugin.workflow.api.model.WorkflowModels.PublishDefinitionCommand(
                  2, null));
          return draft.definition().id();
        });
  }
}
