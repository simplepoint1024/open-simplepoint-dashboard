package org.simplepoint.plugin.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.content.api.service.ContentLifecycleCallbackPort;
import org.simplepoint.plugin.workflow.api.WorkflowException;
import org.simplepoint.plugin.workflow.api.WorkflowException.Code;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.CompleteTaskCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.CreateDefinitionCommand;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Verifies {@link WorkflowAiToolPortImpl} and {@link WorkflowContentCallbackHook} against a real
 * Flowable engine and JPA transaction manager with strict tenant and transaction isolation.
 */
class WorkflowAiToolPortImplTest extends WorkflowEngineFixture {

  @Test
  void listsStartableDefinitionsStartsProcessListsPendingTasksAndTracksStatusWithTenantIsolation() {
    publish("actor", null);
    // Create an unpublished draft definition that must NOT appear in startable definitions.
    transaction.executeWithoutResult(
        status ->
            service.createDefinition(
                new CreateDefinitionCommand("draftOnly", "Draft Flow", null, null)));

    EntityManager em = SharedEntityManagerCreator.createSharedEntityManager(factory);
    ContentLifecycleCallbackPort contentCallback = mock(ContentLifecycleCallbackPort.class);
    WorkflowContentCallbackHook hook = new WorkflowContentCallbackHook(contentCallback);
    WorkflowAiToolPortImpl port =
        new WorkflowAiToolPortImpl(
            em,
            engine.getRepositoryService(),
            engine.getRuntimeService(),
            engine.getTaskService(),
            engine.getHistoryService(),
            new ObjectMapper(),
            tenants,
            hook,
            manager);

    // 1. listStartableDefinitions filters by tenant, PUBLISHED status, and keyword.
    List<Map<String, Object>> defs = port.listStartableDefinitions("tenant", "actor", "Approv", 10);
    assertThat(defs).hasSize(1);
    assertThat(defs.getFirst()).containsEntry("definitionKey", "approval").containsEntry("status", "PUBLISHED");
    assertThat(port.listStartableDefinitions("other-tenant", "actor", null, 10)).isEmpty();

    // 2. startProcessByKey rejects unpublished draft and reserved variables.
    assertThatThrownBy(
            () -> port.startProcessByKey("tenant", "actor", "draftOnly", "k1", "t1", Map.of()))
        .isInstanceOf(WorkflowException.class)
        .extracting(ex -> ((WorkflowException) ex).getCode())
        .isEqualTo(Code.CONFLICT);
    assertThatThrownBy(
            () ->
                port.startProcessByKey(
                    "tenant", "actor", "approval", "k1", "t1", Map.of("initiator", "spoof")))
        .isInstanceOf(WorkflowException.class)
        .extracting(ex -> ((WorkflowException) ex).getCode())
        .isEqualTo(Code.VALIDATION);

    // 3. startProcessByKey starts a real Flowable process and persists WorkflowInstanceEntity.
    Map<String, Object> started =
        port.startProcessByKey(
            "tenant",
            "actor",
            "approval",
            "content:ANNOUNCEMENT:ann-100",
            "[公告审批] 安全升级通知",
            Map.of("contentType", "ANNOUNCEMENT", "contentId", "ann-100"));
    String instanceId = (String) started.get("processInstanceId");
    assertThat(instanceId).isNotBlank();
    assertThat(started)
        .containsEntry("definitionKey", "approval")
        .containsEntry("businessKey", "content:ANNOUNCEMENT:ann-100")
        .containsEntry("status", "RUNNING");

    // 4. listMyPendingTasks returns the live Flowable user task for actor, isolated by tenant.
    List<Map<String, Object>> tasks = port.listMyPendingTasks("tenant", "actor", 10);
    assertThat(tasks).hasSize(1);
    assertThat(tasks.getFirst())
        .containsEntry("processInstanceId", instanceId)
        .containsEntry("businessKey", "content:ANNOUNCEMENT:ann-100")
        .containsEntry("assignee", "actor");
    assertThat(port.listMyPendingTasks("other-tenant", "actor", 10)).isEmpty();

    // 5. getProcessInstanceStatus returns live status + active tasks and enforces tenant isolation.
    Map<String, Object> runningStatus = port.getProcessInstanceStatus("tenant", "actor", instanceId);
    assertThat(runningStatus)
        .containsEntry("processInstanceId", instanceId)
        .containsEntry("status", "RUNNING")
        .containsEntry("businessKey", "content:ANNOUNCEMENT:ann-100");
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> activeTasks =
        (List<Map<String, Object>>) runningStatus.get("activeTasks");
    assertThat(activeTasks).hasSize(1);

    assertThatThrownBy(() -> port.getProcessInstanceStatus("other-tenant", "actor", instanceId))
        .isInstanceOf(WorkflowException.class)
        .extracting(ex -> ((WorkflowException) ex).getCode())
        .isEqualTo(Code.NOT_FOUND);
  }

  @Test
  void contentCompletionHookFiresOutsideTransactionAfterApprovalAndRejectionCommit() {
    publish("actor", null);
    EntityManager em = SharedEntityManagerCreator.createSharedEntityManager(factory);
    ContentLifecycleCallbackPort contentCallback = mock(ContentLifecycleCallbackPort.class);
    WorkflowContentCallbackHook hook = new WorkflowContentCallbackHook(contentCallback);
    WorkflowCenterServiceImpl hookedCenter =
        new WorkflowCenterServiceImpl(
            em,
            engine.getRepositoryService(),
            engine.getRuntimeService(),
            engine.getTaskService(),
            engine.getHistoryService(),
            new BpmnDefinitionValidator(),
            new ObjectMapper(),
            tenants,
            auditIdentities,
            formProviders(),
            submissions,
            hook);
    WorkflowAiToolPortImpl port =
        new WorkflowAiToolPortImpl(
            em,
            engine.getRepositoryService(),
            engine.getRuntimeService(),
            engine.getTaskService(),
            engine.getHistoryService(),
            new ObjectMapper(),
            tenants,
            hook,
            manager);

    // 1. Start announcement approval process and complete the task -> APPROVED callback outside tx.
    Map<String, Object> annStart =
        port.startProcessByKey(
            "tenant",
            "actor",
            "approval",
            "content:ANNOUNCEMENT:ann-approve-1",
            "[公告审批] 放假通知",
            Map.of());
    String annInstanceId = (String) annStart.get("processInstanceId");
    String annTaskId =
        (String) port.listMyPendingTasks("tenant", "actor", 5).getFirst().get("taskId");

    AtomicBoolean txActiveDuringApproveCallback = new AtomicBoolean(true);
    when(contentCallback.onWorkflowDecision(
            eq("tenant"), eq("ANNOUNCEMENT"), eq("ann-approve-1"), eq(annInstanceId), eq("APPROVED"), any()))
        .thenAnswer(
            inv -> {
              txActiveDuringApproveCallback.set(
                  TransactionSynchronizationManager.isActualTransactionActive());
              return Map.of("applied", true, "status", "PUBLISHED");
            });

    transaction.executeWithoutResult(
        status -> hookedCenter.complete(annTaskId, new CompleteTaskCommand(Map.of(), "同意发布", null)));

    verify(contentCallback, timeout(5000))
        .onWorkflowDecision(
            eq("tenant"), eq("ANNOUNCEMENT"), eq("ann-approve-1"), eq(annInstanceId), eq("APPROVED"), any());
    assertThat(txActiveDuringApproveCallback.get())
        .as("ContentLifecycleCallbackPort.onWorkflowDecision must execute outside any DB transaction")
        .isFalse();

    Map<String, Object> finishedStatus =
        port.getProcessInstanceStatus("tenant", "actor", annInstanceId);
    assertThat(finishedStatus).containsEntry("status", "COMPLETED");

    // 2. Start policy approval process and reject the task -> REJECTED callback with reason outside tx.
    Map<String, Object> polStart =
        port.startProcessByKey(
            "tenant",
            "actor",
            "approval",
            "content:POLICY:pol-reject-1",
            "[制度审批] 报销办法",
            Map.of());
    String polInstanceId = (String) polStart.get("processInstanceId");
    String polTaskId =
        (String) port.listMyPendingTasks("tenant", "actor", 5).getFirst().get("taskId");

    AtomicBoolean txActiveDuringRejectCallback = new AtomicBoolean(true);
    when(contentCallback.onWorkflowDecision(
            eq("tenant"),
            eq("POLICY"),
            eq("pol-reject-1"),
            eq(polInstanceId),
            eq("REJECTED"),
            eq("条款细节需补充")))
        .thenAnswer(
            inv -> {
              txActiveDuringRejectCallback.set(
                  TransactionSynchronizationManager.isActualTransactionActive());
              return Map.of("applied", true, "status", "DRAFT");
            });

    transaction.executeWithoutResult(status -> hookedCenter.reject(polTaskId, "条款细节需补充"));

    verify(contentCallback, timeout(5000))
        .onWorkflowDecision(
            eq("tenant"),
            eq("POLICY"),
            eq("pol-reject-1"),
            eq(polInstanceId),
            eq("REJECTED"),
            eq("条款细节需补充"));
    assertThat(txActiveDuringRejectCallback.get())
        .as("Rejection callback must also run outside any DB transaction")
        .isFalse();
  }
}
