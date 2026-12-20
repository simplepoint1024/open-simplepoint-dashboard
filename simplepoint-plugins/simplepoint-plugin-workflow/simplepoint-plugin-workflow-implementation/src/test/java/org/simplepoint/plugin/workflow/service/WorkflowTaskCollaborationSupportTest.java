package org.simplepoint.plugin.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.workflow.api.WorkflowException;
import org.simplepoint.plugin.workflow.api.WorkflowException.Code;
import org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes;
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
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceWatcherEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowNotificationOutboxEntity;
import org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.PageBounds;
import org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.Search;
import org.springframework.orm.jpa.SharedEntityManagerCreator;

/** Edge-case, validation, authorization, and tenant-isolation tests for workflow collaboration. */
class WorkflowTaskCollaborationSupportTest extends WorkflowEngineFixture {

  private void allowMembers(final String... members) {
    allowMembers(Set.of(members));
  }

  private void allowMembers(final Set<String> allowed) {
    when(tenants.resolveActiveMemberIds(eq("tenant"), anyCollection()))
        .thenAnswer(
            invocation -> {
              Collection<String> requested = invocation.getArgument(1);
              return requested.stream().filter(allowed::contains).toList();
            });
  }

  private String publishAssigned(final String key, final String assigneeExpression) {
    return transaction.execute(
        status -> {
          var created =
              service.createDefinition(
                  new CreateDefinitionCommand(key, "Collab Process", "oa", "desc"));
          String xml = created.bpmnXml().replace("${initiator}", assigneeExpression);
          service.updateDraft(
              created.definition().id(),
              new UpdateDraftCommand(
                  created.definition().draftRevision(), "Collab Process", "oa", "desc", xml, null));
          service.publish(
              created.definition().id(),
              new PublishDefinitionCommand(created.definition().draftRevision() + 1, "v1"));
          return created.definition().id();
        });
  }

  private ProcessInstanceSummary startOne(final String definitionId) {
    return transaction.execute(
        status ->
            service.start(
                definitionId,
                new StartProcessCommand(1, "BIZ-COLLAB", "协作测试单", Map.of(), List.of())));
  }

  private String singleActiveTaskId(final String processInstanceId) {
    return engine
        .getTaskService()
        .createTaskQuery()
        .processInstanceId(processInstanceId)
        .singleResult()
        .getId();
  }

  private List<WorkflowActionEntity> actionsOf(final String instanceId, final String type) {
    var em = SharedEntityManagerCreator.createSharedEntityManager(factory);
    return em.createQuery(
            "select a from WorkflowActionEntity a where a.processInstanceId = :id"
                + " and a.actionType = :type order by a.occurredAt asc",
            WorkflowActionEntity.class)
        .setParameter("id", instanceId)
        .setParameter("type", type)
        .getResultList();
  }

  @Test
  void transferEnforcesValidationAuthorizationPendingDelegationAndManagerOverride() {
    allowMembers("actor", "bob", "carol", "manager");
    String defId = publishAssigned("oa_transfer_guards", "bob");
    var instance = startOne(defId);
    String taskId = singleActiveTaskId(instance.id());

    // Null command and blank target user fail validation before engine mutation.
    assertWorkflowCode(Code.VALIDATION, () -> service.transfer(taskId, null));
    assertWorkflowCode(
        Code.VALIDATION, () -> service.transfer(taskId, new TransferTaskCommand("   ", null)));

    // Non-assignee without manager view authority cannot transfer.
    authorize("carol", "tenant", false, List.of(WorkflowResourceCodes.TASKS_COMPLETE));
    assertWorkflowCode(
        Code.FORBIDDEN, () -> service.transfer(taskId, new TransferTaskCommand("actor", "越权转交")));

    // Assignee cannot transfer to self or to an external non-member user.
    authorize("bob", "tenant", false, List.of(WorkflowResourceCodes.TASKS_COMPLETE));
    assertWorkflowCode(
        Code.VALIDATION, () -> service.transfer(taskId, new TransferTaskCommand("bob", "转给自己")));
    assertWorkflowCode(
        Code.VALIDATION,
        () -> service.transfer(taskId, new TransferTaskCommand("outsider", "跨租户成员")));

    // While delegated (PENDING), direct transfer is blocked with CONFLICT.
    transaction.executeWithoutResult(
        status -> service.delegate(taskId, new DelegateTaskCommand("carol", "请先核对")));
    authorize(
        "manager",
        "tenant",
        false,
        List.of(WorkflowResourceCodes.TASKS_COMPLETE, WorkflowResourceCodes.INSTANCES_VIEW));
    assertWorkflowCode(
        Code.CONFLICT, () -> service.transfer(taskId, new TransferTaskCommand("actor", "委派中转交")));

    // After helper resolves delegation, manager can transfer task on assignee's behalf.
    authorize("carol", "tenant", false, List.of(WorkflowResourceCodes.TASKS_COMPLETE));
    transaction.executeWithoutResult(
        status -> service.complete(taskId, new CompleteTaskCommand(Map.of(), "核对完成")));

    authorize(
        "manager",
        "tenant",
        false,
        List.of(WorkflowResourceCodes.TASKS_COMPLETE, WorkflowResourceCodes.INSTANCES_VIEW));
    var transferred =
        transaction.execute(
            status -> service.transfer(taskId, new TransferTaskCommand("actor", "管理员调配")));
    assertThat(transferred.assignee()).isEqualTo("actor");
    assertThat(actionsOf(instance.id(), "TRANSFERRED")).hasSize(1);
  }

  @Test
  void delegateValidatesTargetsBlocksDoubleDelegationAndAllowsUnassignedCandidate() {
    allowMembers("actor", "cand1", "helper", "helper2");
    String defId = publish(null, "cand1");
    var instance = startOne(defId);
    String taskId = singleActiveTaskId(instance.id());

    // Non-candidate fails closed.
    authorize("helper", "tenant", false, List.of(WorkflowResourceCodes.TASKS_COMPLETE));
    assertWorkflowCode(
        Code.FORBIDDEN, () -> service.delegate(taskId, new DelegateTaskCommand("helper2", null)));

    // Candidate validates null/blank/self/non-member inputs.
    authorize("cand1", "tenant", false, List.of(WorkflowResourceCodes.TASKS_COMPLETE));
    assertWorkflowCode(Code.VALIDATION, () -> service.delegate(taskId, null));
    assertWorkflowCode(
        Code.VALIDATION, () -> service.delegate(taskId, new DelegateTaskCommand(" ", null)));
    assertWorkflowCode(
        Code.VALIDATION, () -> service.delegate(taskId, new DelegateTaskCommand("cand1", "自委派")));
    assertWorkflowCode(
        Code.VALIDATION,
        () -> service.delegate(taskId, new DelegateTaskCommand("outsider", "非成员")));

    // Unassigned candidate delegating claims ownership and sets PENDING delegation.
    var delegated =
        transaction.execute(
            status -> service.delegate(taskId, new DelegateTaskCommand("helper", "协助处理")));
    assertThat(delegated.owner()).isEqualTo("cand1");
    assertThat(delegated.assignee()).isEqualTo("helper");
    assertThat(delegated.delegationState()).isEqualTo("PENDING");

    // Helper cannot delegate an already PENDING task again.
    authorize("helper", "tenant", false, List.of(WorkflowResourceCodes.TASKS_COMPLETE));
    assertWorkflowCode(
        Code.CONFLICT, () -> service.delegate(taskId, new DelegateTaskCommand("helper2", "二次委派")));
  }

  @Test
  void addCcEnforcesVisibilityBatchCapsMemberValidationIdempotencyAndTotalWatcherLimit() {
    Set<String> members = new java.util.LinkedHashSet<>();
    members.add("actor");
    members.add("approver");
    IntStream.rangeClosed(1, 105).forEach(index -> members.add("cc-" + index));
    allowMembers(members);

    String defId = publishAssigned("oa_cc_limits", "approver");
    var instance = startOne(defId);

    // Null, empty, and blank-only requests fail validation.
    assertWorkflowCode(Code.VALIDATION, () -> service.addCc(instance.id(), null));
    assertWorkflowCode(
        Code.VALIDATION, () -> service.addCc(instance.id(), new AddCcCommand(List.of(), null)));
    assertWorkflowCode(
        Code.VALIDATION,
        () -> service.addCc(instance.id(), new AddCcCommand(List.of("  ", ""), "附言")));

    // Batch > 20 fails validation.
    List<String> oversizedBatch =
        IntStream.rangeClosed(1, 21).mapToObj(index -> "cc-" + index).toList();
    assertWorkflowCode(
        Code.VALIDATION, () -> service.addCc(instance.id(), new AddCcCommand(oversizedBatch, null)));

    // Out-of-tenant member fails validation.
    assertWorkflowCode(
        Code.VALIDATION,
        () -> service.addCc(instance.id(), new AddCcCommand(List.of("outsider"), null)));

    // Non-participant without instance visibility fails closed.
    authorize("cc-1", "tenant", false, List.of(WorkflowResourceCodes.TASKS_HANDLE));
    assertWorkflowCode(
        Code.FORBIDDEN, () -> service.addCc(instance.id(), new AddCcCommand(List.of("cc-2"), null)));

    // Starter adds 20 watchers at a time up to 100, and duplicate re-adds produce no extra audit.
    authorize("actor", "tenant", false, List.of(WorkflowResourceCodes.INSTANCES_PARTICIPATE));
    for (int batch = 0; batch < 5; batch++) {
      int start = batch * 20 + 1;
      List<String> ids = IntStream.range(start, start + 20).mapToObj(i -> "cc-" + i).toList();
      transaction.executeWithoutResult(
          status -> service.addCc(instance.id(), new AddCcCommand(ids, "批次" + start)));
    }
    assertThat(count(WorkflowInstanceWatcherEntity.class)).isEqualTo(100L);
    assertThat(actionsOf(instance.id(), "ADDED_CC")).hasSize(5);

    // Re-adding already present watchers is idempotent (no new row or action).
    transaction.executeWithoutResult(
        status -> service.addCc(instance.id(), new AddCcCommand(List.of("cc-1", "cc-2"), "重复")));
    assertThat(actionsOf(instance.id(), "ADDED_CC")).hasSize(5);

    // Adding the 101st distinct watcher exceeds MAX_TOTAL_WATCHERS (100).
    assertWorkflowCode(
        Code.VALIDATION,
        () -> service.addCc(instance.id(), new AddCcCommand(List.of("cc-101"), "超限")));
  }

  @Test
  void remindEnforcesAuthorizationExcludesSelfSupportsRoleCandidatesAndRejectsCompleted() {
    allowMembers("actor", "approver", "outsider", "manager", "roleUser1", "roleUser2");
    String assignedDef = publishAssigned("oa_remind_guards", "${initiator}");
    var selfInstance = startOne(assignedDef);

    // Non-starter without INSTANCES_VIEW is rejected.
    authorize("outsider", "tenant", false, List.of(WorkflowResourceCodes.INSTANCES_PARTICIPATE));
    assertWorkflowCode(
        Code.FORBIDDEN,
        () -> service.remind(selfInstance.id(), new RemindInstanceCommand("无权催办")));

    // Starter cannot remind self when starter is the only assignee.
    authorize("actor", "tenant", false, List.of(WorkflowResourceCodes.INSTANCES_PARTICIPATE));
    assertWorkflowCode(
        Code.CONFLICT,
        () -> service.remind(selfInstance.id(), new RemindInstanceCommand("不能催自己")));
    assertThat(actionsOf(selfInstance.id(), "REMINDED")).isEmpty();

    // Manager can remind another starter's running instance.
    authorize("manager", "tenant", false, List.of(WorkflowResourceCodes.INSTANCES_VIEW));
    var managerRemind =
        transaction.execute(
            status -> service.remind(selfInstance.id(), new RemindInstanceCommand("管理员催办")));
    assertThat(managerRemind.notifiedCount()).isEqualTo(1);

    // Completed instance cannot be reminded.
    authorize("actor", "tenant", false, List.of(WorkflowResourceCodes.TASKS_COMPLETE));
    transaction.executeWithoutResult(
        status ->
            service.complete(
                singleActiveTaskId(selfInstance.id()), new CompleteTaskCommand(Map.of(), "完成")));
    authorize("manager", "tenant", false, List.of(WorkflowResourceCodes.INSTANCES_VIEW));
    assertWorkflowCode(
        Code.CONFLICT,
        () -> service.remind(selfInstance.id(), new RemindInstanceCommand("已结束")));

    // Unassigned candidate-group task resolves active role members for reminders.
    authorize("actor", "tenant", true, ALL_WORKFLOW_RESOURCES);
    when(tenants.resolveActiveRoleMemberIds(
            eq("tenant"), anyList(), isNull(), anyInt()))
        .thenReturn(List.of("roleUser1", "roleUser2", "actor"));
    String roleDef = publishRole("tenant.approver");
    var roleInstance = startOne(roleDef);
    var roleRemind =
        transaction.execute(
            status -> service.remind(roleInstance.id(), new RemindInstanceCommand("角色催办")));
    // Starter ("actor") is excluded from self-notification; roleUser1 & roleUser2 are notified.
    assertThat(roleRemind.notifiedCount()).isEqualTo(2);
    var em = SharedEntityManagerCreator.createSharedEntityManager(factory);
    List<String> targets =
        em.createQuery(
                "select o.targetUserId from WorkflowNotificationOutboxEntity o"
                    + " where o.title like '%催办%' and o.eventKey like :prefix",
                String.class)
            .setParameter("prefix", "instance:" + roleInstance.id() + ":remind:%")
            .getResultList();
    assertThat(targets).containsExactlyInAnyOrder("roleUser1", "roleUser2");
  }

  @Test
  void delegationCrudEnforcesValidationOwnershipTenantIsolationAndAutoDelegationPrecedence() {
    allowMembers("actor", "proxyGlobal", "proxySpecific", "other", "manager");
    Instant now = Instant.now();
    Instant start = now.minus(1, ChronoUnit.HOURS);
    Instant end = now.plus(4, ChronoUnit.HOURS);

    // Non-manager cannot list all tenant delegations or create a rule for another delegator.
    authorize("actor", "tenant", false, List.of(WorkflowResourceCodes.TASKS_HANDLE));
    assertWorkflowCode(Code.FORBIDDEN, () -> service.delegations(true, 0, 20));
    assertWorkflowCode(
        Code.FORBIDDEN,
        () ->
            service.createDelegation(
                new SaveDelegationCommand("other", "proxyGlobal", null, start, end, true, null)));

    // Validation guards: null, self-delegation, missing dates, end <= start, invalid key, outsider.
    assertWorkflowCode(Code.VALIDATION, () -> service.createDelegation(null));
    assertWorkflowCode(
        Code.VALIDATION,
        () ->
            service.createDelegation(
                new SaveDelegationCommand("actor", "actor", null, start, end, true, null)));
    assertWorkflowCode(
        Code.VALIDATION,
        () ->
            service.createDelegation(
                new SaveDelegationCommand("actor", "proxyGlobal", null, null, end, true, null)));
    assertWorkflowCode(
        Code.VALIDATION,
        () ->
            service.createDelegation(
                new SaveDelegationCommand("actor", "proxyGlobal", null, end, start, true, null)));
    assertWorkflowCode(
        Code.VALIDATION,
        () ->
            service.createDelegation(
                new SaveDelegationCommand(
                    "actor", "proxyGlobal", "1-invalid", start, end, true, null)));
    assertWorkflowCode(
        Code.VALIDATION,
        () ->
            service.createDelegation(
                new SaveDelegationCommand("actor", "outsider", null, start, end, true, null)));

    // Create global rule and definition-specific rule for actor.
    var globalRule =
        transaction.execute(
            status ->
                service.createDelegation(
                    new SaveDelegationCommand(
                        null, "proxyGlobal", null, start, end, true, "全局代理")));
    final var specificRule =
        transaction.execute(
            status ->
                service.createDelegation(
                    new SaveDelegationCommand(
                        "actor", "proxySpecific", "oa_priority_def", start, end, true, "指定流程代理")));

    // Another regular user cannot update or delete actor's rule.
    authorize("other", "tenant", false, List.of(WorkflowResourceCodes.TASKS_HANDLE));
    assertWorkflowCode(
        Code.FORBIDDEN,
        () ->
            service.updateDelegation(
                globalRule.id(),
                new SaveDelegationCommand("other", "proxyGlobal", null, start, end, false, null)));
    assertWorkflowCode(Code.FORBIDDEN, () -> service.deleteDelegation(globalRule.id()));

    // Tenant isolation: another tenant receives NOT_FOUND.
    authorize("actor", "other-tenant", false, List.of(WorkflowResourceCodes.INSTANCES_VIEW));
    assertWorkflowCode(Code.NOT_FOUND, () -> service.deleteDelegation(globalRule.id()));

    // Manager can view all rules across the tenant.
    authorize("manager", "tenant", false, List.of(WorkflowResourceCodes.INSTANCES_VIEW));
    assertThat(transaction.execute(status -> service.delegations(true, 0, 20)).totalElements())
        .isEqualTo(2L);

    // Auto-delegation prefers definition-specific rule over global rule.
    authorize("actor", "tenant", true, ALL_WORKFLOW_RESOURCES);
    String defId = publishAssigned("oa_priority_def", "${initiator}");
    var specificInstance = startOne(defId);
    var specificTask =
        engine
            .getTaskService()
            .createTaskQuery()
            .processInstanceId(specificInstance.id())
            .singleResult();
    assertThat(specificTask.getAssignee()).isEqualTo("proxySpecific");
    assertThat(specificTask.getOwner()).isEqualTo("actor");

    // Disabling specific rule and deleting global rule leaves new tasks with the original assignee.
    var disabled =
        transaction.execute(
            status ->
                service.updateDelegation(
                    specificRule.id(),
                    new SaveDelegationCommand(
                        "actor", "proxySpecific", "oa_priority_def", start, end, false, "暂停代理")));
    assertThat(disabled.enabled()).isFalse();
    assertThat(disabled.activeNow()).isFalse();
    transaction.executeWithoutResult(status -> service.deleteDelegation(globalRule.id()));

    var unproxiedInstance = startOne(defId);
    var unproxiedTask =
        engine
            .getTaskService()
            .createTaskQuery()
            .processInstanceId(unproxiedInstance.id())
            .singleResult();
    assertThat(unproxiedTask.getAssignee()).isEqualTo("actor");
    assertThat(unproxiedTask.getOwner()).isNull();
    assertThat(actionsOf(unproxiedInstance.id(), "AUTO_DELEGATED")).isEmpty();
  }

  @Test
  void serviceSupportClampsPageBoundsAndEscapesSearchWildcards() {
    PageBounds clampedNegative = PageBounds.of(-5, 0);
    assertThat(clampedNegative.page()).isZero();
    assertThat(clampedNegative.size()).isEqualTo(1);
    assertThat(clampedNegative.offset()).isZero();

    PageBounds clampedOverflow = PageBounds.of(Integer.MAX_VALUE, 10_000);
    assertThat(clampedOverflow.size()).isEqualTo(WorkflowServiceSupport.MAX_PAGE_SIZE);
    assertThat(clampedOverflow.offset()).isGreaterThanOrEqualTo(0);

    Search search = Search.of("  100%_test!  ");
    assertThat(search.value()).isEqualTo("100%_test!");
    assertThat(search.pattern()).isEqualTo("%100!%!_test!!%");

    assertThatThrownBy(() -> Search.of("x".repeat(101)))
        .isInstanceOf(WorkflowException.class)
        .extracting(error -> ((WorkflowException) error).getCode())
        .isEqualTo(Code.VALIDATION);
  }

  private void assertWorkflowCode(final Code expected, final Runnable action) {
    assertThatThrownBy(() -> transaction.executeWithoutResult(status -> action.run()))
        .isInstanceOf(WorkflowException.class)
        .extracting(error -> ((WorkflowException) error).getCode())
        .isEqualTo(expected);
  }
}
