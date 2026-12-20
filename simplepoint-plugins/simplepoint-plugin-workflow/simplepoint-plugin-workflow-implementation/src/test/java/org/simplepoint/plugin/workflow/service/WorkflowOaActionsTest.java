package org.simplepoint.plugin.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.workflow.api.WorkflowException;
import org.simplepoint.plugin.workflow.api.WorkflowException.Code;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.AddCcCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.CompleteTaskCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.CreateDefinitionCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DelegateTaskCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.ProcessInstanceSummary;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.PublishDefinitionCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.RemindInstanceCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.SaveDelegationCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.StartProcessCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.TransferTaskCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.UpdateDraftCommand;
import org.simplepoint.plugin.workflow.entity.WorkflowActionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowNotificationOutboxEntity;
import org.springframework.orm.jpa.SharedEntityManagerCreator;

/** Real JPA/Flowable tests for OA workflow actions: transfer, delegate, CC, remind, delegations. */
class WorkflowOaActionsTest extends WorkflowEngineFixture {

  private void allowMembers(String... members) {
    Set<String> allowed = Set.of(members);
    when(tenants.resolveActiveMemberIds(eq("tenant"), anyCollection()))
        .thenAnswer(
            invocation -> {
              Collection<String> requested = invocation.getArgument(1);
              return requested.stream().filter(allowed::contains).toList();
            });
  }

  private String publishApprovalProcess(String key, String assigneeExpression) {
    return transaction.execute(
        status -> {
          var created =
              service.createDefinition(
                  new CreateDefinitionCommand(key, "OA Approval", "oa", "desc"));
          String xml = created.bpmnXml().replace("${initiator}", assigneeExpression);
          service.updateDraft(
              created.definition().id(),
              new UpdateDraftCommand(
                  created.definition().draftRevision(),
                  "OA Approval",
                  "oa",
                  "desc",
                  xml,
                  null));
          service.publish(
              created.definition().id(),
              new PublishDefinitionCommand(created.definition().draftRevision() + 1, "v1"));
          return created.definition().id();
        });
  }

  private ProcessInstanceSummary startProcess(String definitionId) {
    return transaction.execute(
        status ->
            service.start(
                definitionId,
                new StartProcessCommand(1, "BIZ-1", "测试申请单", Map.of(), List.of())));
  }

  private String activeTaskId(String processInstanceId) {
    return engine
        .getTaskService()
        .createTaskQuery()
        .processInstanceId(processInstanceId)
        .singleResult()
        .getId();
  }

  private List<WorkflowActionEntity> actionsFor(String instanceId, String type) {
    var em = SharedEntityManagerCreator.createSharedEntityManager(factory);
    return em.createQuery(
            "select a from WorkflowActionEntity a where a.processInstanceId = :id and"
                + " a.actionType = :type order by a.occurredAt asc",
            WorkflowActionEntity.class)
        .setParameter("id", instanceId)
        .setParameter("type", type)
        .getResultList();
  }

  @Test
  void transferReassignsTaskRecordsAuditAndNotifiesTarget() {
    allowMembers("actor", "bob");
    String defId = publishApprovalProcess("oa_transfer", "${initiator}");
    var instance = startProcess(defId);
    String taskId = activeTaskId(instance.id());

    var transferred =
        transaction.execute(
            status -> service.transfer(taskId, new TransferTaskCommand("bob", "请代为审批")));
    assertThat(transferred.assignee()).isEqualTo("bob");
    assertThat(actionsFor(instance.id(), "TRANSFERRED")).hasSize(1);

    var em = SharedEntityManagerCreator.createSharedEntityManager(factory);
    var notices =
        em.createQuery(
                "select o from WorkflowNotificationOutboxEntity o where o.targetUserId = 'bob'",
                WorkflowNotificationOutboxEntity.class)
            .getResultList();
    assertThat(notices).anySatisfy(n -> assertThat(n.getTitle()).contains("转交"));

    authorize("bob", "tenant", false, List.of("workflow.tasks.complete", "workflow.tasks.handle"));
    var done =
        transaction.execute(
            status -> service.complete(taskId, new CompleteTaskCommand(Map.of(), "已审批")));
    assertThat(done.status()).isEqualTo("COMPLETED");
  }

  @Test
  void delegateReturnsTaskToOwnerOnResolveAndBlocksDirectReject() {
    allowMembers("actor", "helper");
    String defId = publishApprovalProcess("oa_delegate", "${initiator}");
    var instance = startProcess(defId);
    String taskId = activeTaskId(instance.id());

    var delegated =
        transaction.execute(
            status -> service.delegate(taskId, new DelegateTaskCommand("helper", "请先核对金额")));
    assertThat(delegated.assignee()).isEqualTo("helper");
    assertThat(delegated.owner()).isEqualTo("actor");
    assertThat(delegated.delegationState()).isEqualTo("PENDING");
    assertThat(actionsFor(instance.id(), "DELEGATED")).hasSize(1);

    // Helper cannot directly reject/kill the instance while delegated
    authorize("helper", "tenant", false, List.of("workflow.tasks.complete", "workflow.tasks.handle"));
    assertThatThrownBy(
            () -> transaction.execute(status -> service.reject(taskId, "尝试驳回")))
        .isInstanceOf(WorkflowException.class)
        .extracting(e -> ((WorkflowException) e).getCode())
        .isEqualTo(Code.CONFLICT);

    // Helper completes -> resolves delegation back to owner; instance stays RUNNING
    var afterResolve =
        transaction.execute(
            status -> service.complete(taskId, new CompleteTaskCommand(Map.of(), "金额核对无误")));
    assertThat(afterResolve.status()).isEqualTo("RUNNING");
    assertThat(actionsFor(instance.id(), "DELEGATE_RESOLVED")).hasSize(1);

    var taskAfterResolve =
        engine.getTaskService().createTaskQuery().taskId(taskId).singleResult();
    assertThat(taskAfterResolve.getAssignee()).isEqualTo("actor");

    // Original owner completes -> instance finishes cleanly
    authorize("actor", "tenant", false, List.of("workflow.tasks.complete", "workflow.tasks.handle"));
    var finished =
        transaction.execute(
            status -> service.complete(taskId, new CompleteTaskCommand(Map.of(), "同意")));
    assertThat(finished.status()).isEqualTo("COMPLETED");
  }

  @Test
  void addCcAppendsWatchersIdempotentlyAndRemindEnforcesCooldown() {
    allowMembers("actor", "approver", "cc1", "cc2");
    String defId = publishApprovalProcess("oa_cc_remind", "approver");
    var instance = startProcess(defId);

    transaction.execute(
        status ->
            service.addCc(instance.id(), new AddCcCommand(List.of("cc1", "cc2", "cc1"), "请知悉")));
    assertThat(actionsFor(instance.id(), "ADDED_CC")).hasSize(1);

    authorize("cc1", "tenant", false, List.of("workflow.instances.participate"));
    var copied = transaction.execute(status -> service.copiedInstances(null, 0, 20));
    assertThat(copied.content()).extracting(ProcessInstanceSummary::id).contains(instance.id());

    // Starter reminds current approver
    authorize("actor", "tenant", false, List.of("workflow.instances.participate"));
    var result =
        transaction.execute(
            status -> service.remind(instance.id(), new RemindInstanceCommand("客户催单，请优先处理")));
    assertThat(result.notifiedCount()).isEqualTo(1);
    assertThat(actionsFor(instance.id(), "REMINDED")).hasSize(1);

    // Immediate second remind hits cooldown conflict
    assertThatThrownBy(
            () ->
                transaction.execute(
                    status -> service.remind(instance.id(), new RemindInstanceCommand("再催一次"))))
        .isInstanceOf(WorkflowException.class)
        .satisfies(
            err -> {
              WorkflowException ex = (WorkflowException) err;
              assertThat(ex.getCode()).isEqualTo(Code.CONFLICT);
              assertThat(ex.getMessageKey()).isEqualTo("workflow.error.REMIND_COOLDOWN");
            });
  }

  @Test
  void activeDelegationRuleAutomaticallyRoutesNewTasksToProxy() {
    allowMembers("actor", "proxy");
    Instant now = Instant.now();
    var rule =
        transaction.execute(
            status ->
                service.createDelegation(
                    new SaveDelegationCommand(
                        "actor",
                        "proxy",
                        "oa_proxy_auto",
                        now.minus(1, ChronoUnit.HOURS),
                        now.plus(4, ChronoUnit.HOURS),
                        true,
                        "出差代理")));
    assertThat(rule.activeNow()).isTrue();
    assertThat(transaction.execute(status -> service.delegations(false, 0, 20)).totalElements())
        .isEqualTo(1L);

    String defId = publishApprovalProcess("oa_proxy_auto", "${initiator}");
    var instance = startProcess(defId);
    var task =
        engine
            .getTaskService()
            .createTaskQuery()
            .processInstanceId(instance.id())
            .singleResult();
    assertThat(task.getAssignee()).isEqualTo("proxy");
    assertThat(task.getOwner()).isEqualTo("actor");
    assertThat(actionsFor(instance.id(), "AUTO_DELEGATED")).hasSize(1);

    // Proxy can directly approve and complete the instance
    authorize("proxy", "tenant", false, List.of("workflow.tasks.complete", "workflow.tasks.handle"));
    var finished =
        transaction.execute(
            status -> service.complete(task.getId(), new CompleteTaskCommand(Map.of(), "代理批准")));
    assertThat(finished.status()).isEqualTo("COMPLETED");
  }
}
