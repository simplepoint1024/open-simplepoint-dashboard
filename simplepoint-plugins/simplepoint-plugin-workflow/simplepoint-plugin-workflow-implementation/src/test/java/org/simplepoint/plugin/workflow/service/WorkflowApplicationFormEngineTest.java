package org.simplepoint.plugin.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.FormWorkflowStartInput;
import org.simplepoint.plugin.app.form.api.model.FormWorkflowSubmissionCheck;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormWorkflowPort;
import org.simplepoint.plugin.workflow.api.WorkflowException;
import org.simplepoint.plugin.workflow.api.event.WorkflowFormActionEvents;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.simplepoint.plugin.workflow.api.model.WorkflowFormContract;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.CompleteTaskCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.CreateDefinitionCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.PublishDefinitionCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.StartProcessCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.UpdateDraftCommand;
import org.simplepoint.plugin.workflow.api.service.WorkflowFormProvider;
import org.simplepoint.plugin.workflow.configuration.WorkflowBusinessRemoteProperties;

/**
 * Real engine, transaction and business-link constraints, with the remote APP authority as the only
 * stub.
 */
class WorkflowApplicationFormEngineTest extends WorkflowEngineFixture {
  private final ApplicationFormWorkflowPort forms = mock(ApplicationFormWorkflowPort.class);

  @Override
  protected List<WorkflowFormProvider> formProviders() {
    return List.of(new ApplicationFormWorkflowProvider(forms));
  }

  @Test
  void activeDraftMappingsExcludeOtherTenantsAndOfflineDefinitions() {
    final String definition = publishBound();
    authorize("drafter", "other-tenant", false, List.of("form.records.create"));
    var foreign =
        transaction.execute(status -> service.activeFormBindings("simplepoint-app", "form", 1));
    assertThat(foreign).isEmpty();
    authorize("drafter", "tenant", false, List.of("form.records.create"));
    var own =
        transaction.execute(status -> service.activeFormBindings("simplepoint-app", "form", 1));
    assertThat(own)
        .containsExactly(
            new org.simplepoint.plugin.workflow.api.model.WorkflowModels.BoundVersion(
                definition, 1));
    assertThatThrownBy(
            () ->
                transaction.execute(
                    status -> service.boundDefinitions("simplepoint-app", "form", 1, "", 0, 20)))
        .isInstanceOf(WorkflowException.class);
    authorize("actor", "tenant", true, List.of());
    transaction.executeWithoutResult(status -> service.offlineDefinition(definition, 1));
    var retired =
        transaction.execute(status -> service.activeFormBindings("simplepoint-app", "form", 1));
    assertThat(retired).isEmpty();
  }

  @Test
  void bindingDirectoryTaskSnapshotAndImmutableFactsShareOneVersionedBusinessIdentity() {
    String definition = publishBound();
    verify(forms).validateBinding(any());
    var choices =
        transaction.execute(
            status -> service.boundDefinitions("simplepoint-app", "form", 1, "", 0, 20));
    var current =
        transaction.execute(status -> service.activeFormBindings("simplepoint-app", "form", 1));
    assertThat(current)
        .containsExactly(
            new org.simplepoint.plugin.workflow.api.model.WorkflowModels.BoundVersion(
                definition, 1));
    assertThat(
            transaction
                .execute(status -> service.activeFormBindings("simplepoint-app", "form", 2))
                .size())
        .isZero();
    assertThat(choices.totalElements()).isEqualTo(1);
    assertThat(choices.content().getFirst().id()).isEqualTo(definition);
    assertThat(
            transaction
                .execute(
                    status -> service.boundDefinitions("simplepoint-app", "other", 1, "", 0, 20))
                .totalElements())
        .isZero();
    String business = "app-form:" + "a".repeat(64);
    var command =
        new StartProcessCommand(
            1, business, "采购申请", Map.of("amount", "9007199254740993.01"), List.of(), "start");
    var instance = start(definition, command);
    var replay = start(definition, command);
    assertThat(replay).isEqualTo(instance);
    assertThatThrownBy(
            () ->
                start(
                    definition,
                    new StartProcessCommand(
                        1, business, "重复业务", command.variables(), List.of(), "other-key")))
        .isInstanceOf(WorkflowException.class);
    var task =
        engine.getTaskService().createTaskQuery().processInstanceId(instance.id()).singleResult();
    var runtime = transaction.execute(status -> service.taskForm(task.getId()));
    assertThat(runtime.binding().provider()).isEqualTo("simplepoint-app");
    assertThat(runtime.values()).doesNotContainKey("amount");
    assertThat(runtime.protectedVariables()).containsExactly("amount");
    assertThatThrownBy(
            () ->
                transaction.execute(
                    status ->
                        service.complete(
                            task.getId(),
                            new CompleteTaskCommand(Map.of("amount", "1"), "篡改金额", "bad"))))
        .isInstanceOf(WorkflowException.class);
    assertThat(engine.getTaskService().createTaskQuery().taskId(task.getId()).count()).isEqualTo(1);
    var completed =
        transaction.execute(
            status ->
                service.complete(task.getId(), new CompleteTaskCommand(Map.of(), "同意", "approve")));
    assertThat(completed.status()).isEqualTo("COMPLETED");
    assertThat(
            engine
                .getHistoryService()
                .createHistoricVariableInstanceQuery()
                .processInstanceId(instance.id())
                .variableName("amount")
                .singleResult()
                .getValue())
        .isEqualTo(new java.math.BigDecimal("9007199254740993.01"));
  }

  @Test
  void revokedBusinessPageAuthorityPreventsTheTaskTransactionFromCommitting() {
    String definition = publishBound();
    doAnswer(
            invocation -> {
              FormWorkflowSubmissionCheck check = invocation.getArgument(0);
              if ("task".equals(check.stage())) {
                throw new ApplicationFormException(
                    ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED, "Page access revoked");
              }
              return null;
            })
        .when(forms)
        .validateSubmission(any());
    var instance =
        start(
            definition,
            new StartProcessCommand(
                1,
                "app-form:" + "b".repeat(64),
                "权限验证",
                Map.of("amount", "10.00"),
                List.of(),
                "start"));
    String task =
        engine
            .getTaskService()
            .createTaskQuery()
            .processInstanceId(instance.id())
            .singleResult()
            .getId();
    assertThatThrownBy(
            () ->
                transaction.execute(
                    status ->
                        service.complete(task, new CompleteTaskCommand(Map.of(), "同意", "approve"))))
        .isInstanceOfSatisfying(
            WorkflowException.class,
            failure -> assertThat(failure.getCode()).isEqualTo(WorkflowException.Code.FORBIDDEN));
    assertThat(engine.getTaskService().createTaskQuery().taskId(task).count()).isEqualTo(1);
  }

  @Test
  void durableInboxStartsOnceAfterDelayAndPublishesRejectionInTheEngineTransaction() {
    String definition = publishBound();
    String submission = "d".repeat(64);
    var requested = WorkflowSubmissionEvents.requested("tenant", submission, 1, Instant.now());
    transaction.executeWithoutResult(status -> submissions.handle(requested));
    assertThat(engine.getRuntimeService().createProcessInstanceQuery().count()).isZero();

    var input =
        new FormWorkflowStartInput(
            definition,
            null,
            "actor",
            "采购申请",
            Map.of("amount", "19.99"),
            List.of(),
            true,
            Set.of(
                org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes
                    .INSTANCES_START),
            Set.of());
    when(forms.startInput("tenant", submission, 1))
        .thenAnswer(
            call -> {
              assertThat(
                      org.springframework.transaction.support.TransactionSynchronizationManager
                          .isActualTransactionActive())
                  .isFalse();
              return input;
            });
    var worker =
        new WorkflowSubmissionWorker(
            submissions,
            forms,
            new WorkflowBusinessRuntimeServiceImpl(
                service, new WorkflowBusinessRemoteProperties(), submissions),
            manager);
    worker.dispatch();
    transaction.executeWithoutResult(status -> submissions.handle(requested));
    worker.dispatch();
    var running = transaction.execute(status -> submissions.outcome("tenant", submission, 1));
    assertThat(running.state()).isEqualTo("RUNNING");
    assertThat(engine.getRuntimeService().createProcessInstanceQuery().count()).isEqualTo(1);
    String task =
        engine
            .getTaskService()
            .createTaskQuery()
            .processInstanceId(running.instanceId())
            .singleResult()
            .getId();
    transaction.execute(status -> service.reject(task, "不符合要求", "reject"));
    var emitted = org.mockito.ArgumentCaptor.forClass(EventMessage.class);
    verify(events, org.mockito.Mockito.times(2)).publish(emitted.capture());
    assertThat(
            emitted.getAllValues().stream()
                .map(WorkflowSubmissionEvents::outcome)
                .map(WorkflowSubmissionEvents.Outcome::state))
        .containsExactly("RUNNING", "REJECTED");
    assertThat(transaction.execute(status -> submissions.outcome("tenant", submission, 1)).state())
        .isEqualTo("REJECTED");
  }

  private org.simplepoint.plugin.workflow.api.model.WorkflowModels.ProcessInstanceSummary start(
      String definition, StartProcessCommand command) {
    return WorkflowBusinessSubmissionScope.call(
        java.util.List.of(),
        () -> transaction.execute(status -> service.start(definition, command)));
  }

  @Test
  void businessReceiptReleasesOnlyTheExactAwaitingExecution() {
    String definition = publishBoundWithReceiptWait();
    String submission = "e".repeat(64);
    transaction.executeWithoutResult(
        status ->
            submissions.handle(
                WorkflowSubmissionEvents.requested("tenant", submission, 1, Instant.now())));
    when(forms.startInput("tenant", submission, 1))
        .thenReturn(
            new FormWorkflowStartInput(
                definition,
                null,
                "actor",
                "回执验收",
                Map.of(),
                List.of(),
                true,
                Set.of(
                    org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes
                        .INSTANCES_START),
                Set.of(),
                List.of("review"),
                List.of("receipt")));
    var worker =
        new WorkflowSubmissionWorker(
            submissions,
            forms,
            new WorkflowBusinessRuntimeServiceImpl(
                service, new WorkflowBusinessRemoteProperties(), submissions),
            manager);
    worker.dispatch();
    var running = transaction.execute(status -> submissions.outcome("tenant", submission, 1));
    assertThat(running.state()).isEqualTo("RUNNING");
    var task =
        engine
            .getTaskService()
            .createTaskQuery()
            .processInstanceId(running.instanceId())
            .singleResult();
    var afterApproval =
        transaction.execute(
            status ->
                service.complete(
                    task.getId(), new CompleteTaskCommand(Map.of(), "同意", "approve-receipt")));
    assertThat(afterApproval.status()).isEqualTo("RUNNING");
    var emitted = org.mockito.ArgumentCaptor.forClass(EventMessage.class);
    verify(events, org.mockito.Mockito.times(2)).publish(emitted.capture());
    var node =
        emitted.getAllValues().stream()
            .filter(WorkflowFormActionEvents.APPROVED::accepts)
            .map(WorkflowFormActionEvents::approval)
            .findFirst()
            .orElseThrow();
    assertThat(node.task()).isEqualTo(task.getId());
    assertThat(node.waits()).containsOnlyKeys("receipt");
    var resume = new WorkflowFormResumeHandler(submissions, service, engine.getRuntimeService());
    var stale =
        WorkflowFormActionEvents.resume(
            "tenant",
            submission,
            1,
            "1".repeat(64),
            new WorkflowFormActionEvents.Wait(running.instanceId(), "receipt", "retired-token"),
            Instant.now());
    transaction.executeWithoutResult(status -> resume.handle(stale));
    assertThat(transaction.execute(status -> submissions.outcome("tenant", submission, 1)).state())
        .isEqualTo("RUNNING");
    var success =
        WorkflowFormActionEvents.resume(
            "tenant",
            submission,
            1,
            "2".repeat(64),
            new WorkflowFormActionEvents.Wait(
                running.instanceId(), "receipt", node.waits().get("receipt")),
            Instant.now());
    transaction.executeWithoutResult(status -> resume.handle(success));
    transaction.executeWithoutResult(status -> resume.handle(success));
    var completed = transaction.execute(status -> submissions.outcome("tenant", submission, 1));
    assertThat(completed.state()).isEqualTo("COMPLETED");
    assertThat(completed.approved()).isTrue();
    assertThat(completed.decidedAt()).isNotNull();
    verify(events, org.mockito.Mockito.times(3)).publish(any());
  }

  private String publishBoundWithReceiptWait() {
    return transaction.execute(
        status -> {
          var draft =
              service.createDefinition(
                  new CreateDefinitionCommand("formGateApproval", "回执验收", null, null));
          var binding =
              new WorkflowFormContract.Binding("simplepoint-app", "form", 1, Map.of(), "main");
          var contract = new WorkflowFormContract(1, List.of(), binding, Map.of());
          var bpmn =
              """
              <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                  xmlns:flowable="http://flowable.org/bpmn" targetNamespace="urn:simplepoint:receipt-test">
                <message id="ReceiptMessage" name="simplepoint.form-action-completed"/>
                <process id="formGateApproval" name="回执验收" isExecutable="true">
                  <startEvent id="start"/>
                  <userTask id="review" name="审批" flowable:assignee="actor"/>
                  <intermediateCatchEvent id="receipt"><messageEventDefinition messageRef="ReceiptMessage"/></intermediateCatchEvent>
                  <endEvent id="end"/>
                  <sequenceFlow id="submit" sourceRef="start" targetRef="review"/>
                  <sequenceFlow id="approve" sourceRef="review" targetRef="receipt"/>
                  <sequenceFlow id="continue" sourceRef="receipt" targetRef="end"/>
                </process>
              </definitions>
              """;
          service.updateDraft(
              draft.definition().id(),
              new UpdateDraftCommand(1, "回执验收", null, null, bpmn, contract));
          service.publish(draft.definition().id(), new PublishDefinitionCommand(2, null));
          return draft.definition().id();
        });
  }

  @Test
  void publicWorkflowStartCannotRaceOrReplaceAnAcceptedAppIntent() {
    String definition = publishBound();
    assertThatThrownBy(
            () ->
                transaction.execute(
                    status ->
                        service.start(
                            definition,
                            new StartProcessCommand(
                                1,
                                "app-form:" + "c".repeat(64),
                                "伪造业务入口",
                                Map.of("amount", "1.00"),
                                List.of(),
                                "forged"))))
        .isInstanceOfSatisfying(
            WorkflowException.class,
            failure -> assertThat(failure.getCode()).isEqualTo(WorkflowException.Code.FORBIDDEN));
    assertThat(engine.getRuntimeService().createProcessInstanceQuery().count()).isZero();
    assertThat(WorkflowBusinessSubmissionScope.active()).isFalse();
  }

  protected String publishBound() {
    return transaction.execute(
        status -> {
          var draft =
              service.createDefinition(
                  new CreateDefinitionCommand("formApproval", "表单审批", null, null));
          var binding =
              new WorkflowFormContract.Binding(
                  "simplepoint-app", "form", 1, Map.of("total", "amount"), "main");
          var contract =
              new WorkflowFormContract(
                  1,
                  List.of(
                      new WorkflowFormContract.Variable(
                          "amount", "金额", "decimal", "both", true, null)),
                  binding,
                  Map.of());
          service.updateDraft(
              draft.definition().id(),
              new UpdateDraftCommand(1, "表单审批", null, null, draft.bpmnXml(), contract));
          service.publish(draft.definition().id(), new PublishDefinitionCommand(2, null));
          return draft.definition().id();
        });
  }
}
