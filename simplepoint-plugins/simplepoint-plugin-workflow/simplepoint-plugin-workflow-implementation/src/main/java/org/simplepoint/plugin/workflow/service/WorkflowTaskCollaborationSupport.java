package org.simplepoint.plugin.workflow.service;

import static org.simplepoint.plugin.workflow.service.WorkflowAccess.allowed;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.requireAuthority;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.roles;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.tenantId;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.userId;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.KEY;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.conflict;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.forbidden;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.hasText;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.invalid;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.notFound;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.optional;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.requireRunning;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.requireRuntimeView;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.required;

import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.flowable.engine.TaskService;
import org.flowable.task.api.DelegationState;
import org.flowable.task.api.Task;
import org.simplepoint.plugin.rbac.tenant.api.service.TenantDirectory;
import org.simplepoint.plugin.workflow.api.WorkflowException;
import org.simplepoint.plugin.workflow.api.WorkflowException.Code;
import org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes;
import org.simplepoint.plugin.workflow.api.model.WorkflowLinks;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.AddCcCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DelegateTaskCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DelegationView;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.PageResult;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.ProcessInstanceSummary;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.RemindInstanceCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.RemindResult;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.SaveDelegationCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.TaskSummary;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.TransferTaskCommand;
import org.simplepoint.plugin.workflow.entity.WorkflowDelegationEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceEntity;
import org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.PageBounds;

/**
 * OA collaboration helpers (task transfer, delegation, CC watchers, reminders, and delegation rule
 * CRUD + validation) owned by {@link WorkflowCenterServiceImpl}.
 */
final class WorkflowTaskCollaborationSupport {

  private static final Duration REMIND_COOLDOWN = Duration.ofMinutes(10);
  private static final int MAX_ADD_CC_BATCH = 20;
  private static final int MAX_TOTAL_WATCHERS = 100;

  private final EntityManager entityManager;
  private final TaskService taskService;
  private final TenantDirectory tenantService;
  private final WorkflowEngineSyncSupport engineSync;
  private final WorkflowInstanceViewSupport instanceViews;

  WorkflowTaskCollaborationSupport(
      final EntityManager entityManager,
      final TaskService taskService,
      final TenantDirectory tenantService,
      final WorkflowEngineSyncSupport engineSync,
      final WorkflowInstanceViewSupport instanceViews) {
    this.entityManager = entityManager;
    this.taskService = taskService;
    this.tenantService = tenantService;
    this.engineSync = engineSync;
    this.instanceViews = instanceViews;
  }

  TaskSummary transfer(final String taskId, final TransferTaskCommand command) {
    requireAuthority(WorkflowResourceCodes.TASKS_COMPLETE);
    if (command == null) {
      throw invalid("请指定转交目标处理人");
    }
    final String targetUser = required(command.targetUserId(), "转交目标处理人不能为空", 64);
    final String reason = optional(command.reason(), 500, "转交说明");
    final String tenant = tenantId();
    final String user = userId();
    final List<String> groups = roles();
    WorkflowInstanceEntity instance =
        engineSync.requireLockedInstance(
            engineSync.requireTask(taskId, tenant).getProcessInstanceId());
    requireRunning(instance);
    Task task = engineSync.requireTask(taskId, tenant);
    if (task.getDelegationState() == DelegationState.PENDING) {
      throw conflict("委派中的任务需先处理并返回原办理人，不能直接转交");
    }
    boolean operator = allowed(WorkflowResourceCodes.INSTANCES_VIEW);
    boolean isAssignee = hasText(task.getAssignee()) && user.equals(task.getAssignee());
    boolean isUnassignedCandidate =
        !hasText(task.getAssignee()) && engineSync.isCandidate(taskId, user, groups);
    if (!operator && !isAssignee && !isUnassignedCandidate) {
      throw forbidden("仅当前办理人或流程管理员可以转交该任务");
    }
    if (targetUser.equals(task.getAssignee())) {
      throw invalid("目标处理人已是当前办理人");
    }
    if (!new LinkedHashSet<>(tenantService.resolveActiveMemberIds(tenant, List.of(targetUser)))
        .contains(targetUser)) {
      throw invalid("转交目标处理人必须是当前组织的有效成员");
    }
    taskService.setAssignee(taskId, targetUser);
    if (hasText(reason)) {
      var comment = taskService.addComment(taskId, instance.getProcessInstanceId(), reason);
      comment.setUserId(user);
      taskService.saveComment(comment);
    }
    Map<String, String> names = engineSync.resolveUserDisplayNames(tenant, List.of(targetUser));
    String targetLabel = names.getOrDefault(targetUser, targetUser);
    String auditComment =
        hasText(reason) ? "转交给 " + targetLabel + " · " + reason : "转交给 " + targetLabel;
    engineSync.recordAction(instance, task, "TRANSFERRED", auditComment);
    engineSync.enqueueNotification(
        tenant,
        "task:" + taskId + ":transferred:" + UUID.randomUUID(),
        targetUser,
        "有流程任务转交给你办理",
        instance.getTitle() + " · " + task.getName() + (hasText(reason) ? " · " + reason : ""),
        WorkflowLinks.task(instance.getProcessInstanceId(), taskId));
    return instanceViews.taskSummary(engineSync.requireTask(taskId, tenant), instance, user, groups);
  }

  TaskSummary delegate(final String taskId, final DelegateTaskCommand command) {
    requireAuthority(WorkflowResourceCodes.TASKS_COMPLETE);
    if (command == null) {
      throw invalid("请指定委派目标处理人");
    }
    final String targetUser = required(command.targetUserId(), "委派目标处理人不能为空", 64);
    final String reason = optional(command.reason(), 500, "委派说明");
    final String tenant = tenantId();
    final String user = userId();
    final List<String> groups = roles();
    WorkflowInstanceEntity instance =
        engineSync.requireLockedInstance(
            engineSync.requireTask(taskId, tenant).getProcessInstanceId());
    requireRunning(instance);
    Task task = engineSync.claimForDecision(taskId, tenant, user, groups);
    if (task.getDelegationState() == DelegationState.PENDING) {
      throw conflict("该任务已处于委派状态，不能重复委派");
    }
    if (targetUser.equals(user)) {
      throw invalid("不能将任务委派给自己");
    }
    if (!new LinkedHashSet<>(tenantService.resolveActiveMemberIds(tenant, List.of(targetUser)))
        .contains(targetUser)) {
      throw invalid("委派目标处理人必须是当前组织的有效成员");
    }
    taskService.delegateTask(taskId, targetUser);
    if (hasText(reason)) {
      var comment = taskService.addComment(taskId, instance.getProcessInstanceId(), reason);
      comment.setUserId(user);
      taskService.saveComment(comment);
    }
    Map<String, String> names = engineSync.resolveUserDisplayNames(tenant, List.of(targetUser));
    String targetLabel = names.getOrDefault(targetUser, targetUser);
    String auditComment =
        hasText(reason) ? "委派给 " + targetLabel + " · " + reason : "委派给 " + targetLabel;
    engineSync.recordAction(instance, task, "DELEGATED", auditComment);
    engineSync.enqueueNotification(
        tenant,
        "task:" + taskId + ":delegated:" + UUID.randomUUID(),
        targetUser,
        "有流程任务委派给你协助处理",
        instance.getTitle() + " · " + task.getName() + (hasText(reason) ? " · " + reason : ""),
        WorkflowLinks.task(instance.getProcessInstanceId(), taskId));
    return instanceViews.taskSummary(engineSync.requireTask(taskId, tenant), instance, user, groups);
  }

  ProcessInstanceSummary addCc(final String processInstanceId, final AddCcCommand command) {
    requireRuntimeView();
    if (command == null || command.userIds() == null || command.userIds().isEmpty()) {
      throw invalid("请至少选择一位抄送人");
    }
    WorkflowInstanceEntity instance = engineSync.requireLockedInstance(processInstanceId);
    engineSync.requireInstanceVisibility(instance);
    final String tenant = instance.getTenantId();
    final String comment = optional(command.comment(), 500, "抄送附言");
    Set<String> requested =
        command.userIds().stream()
            .filter(Objects::nonNull)
            .map(String::trim)
            .filter(WorkflowServiceSupport::hasText)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    if (requested.isEmpty()) {
      throw invalid("请至少选择一位有效抄送人");
    }
    if (requested.size() > MAX_ADD_CC_BATCH) {
      throw invalid("单次最多追加抄送 " + MAX_ADD_CC_BATCH + " 人");
    }
    Set<String> members =
        new LinkedHashSet<>(tenantService.resolveActiveMemberIds(tenant, requested));
    if (!members.containsAll(requested)) {
      throw invalid("抄送人必须是当前组织的有效成员");
    }
    Set<String> existing =
        new LinkedHashSet<>(
            entityManager
                .createQuery(
                    "select w.userId from WorkflowInstanceWatcherEntity w"
                        + " where w.tenantId = :tenant and w.processInstanceId = :instance",
                    String.class)
                .setParameter("tenant", tenant)
                .setParameter("instance", processInstanceId)
                .getResultList());
    Set<String> newlyAdded =
        requested.stream()
            .filter(id -> !existing.contains(id))
            .collect(Collectors.toCollection(LinkedHashSet::new));
    if (existing.size() + newlyAdded.size() > MAX_TOTAL_WATCHERS) {
      throw invalid("单个流程实例抄送人数不能超过 " + MAX_TOTAL_WATCHERS + " 人");
    }
    if (!newlyAdded.isEmpty()) {
      engineSync.persistWatchers(instance, newlyAdded);
      engineSync.enqueueCopiedNotifications(instance, newlyAdded);
      String summary =
          "追加抄送 " + newlyAdded.size() + " 人" + (hasText(comment) ? " · " + comment : "");
      engineSync.recordAction(instance, null, "ADDED_CC", summary);
    }
    return instanceViews.instanceSummary(instance);
  }

  RemindResult remind(final String processInstanceId, final RemindInstanceCommand command) {
    requireRuntimeView();
    WorkflowInstanceEntity instance = engineSync.requireLockedInstance(processInstanceId);
    if (!allowed(WorkflowResourceCodes.INSTANCES_VIEW)
        && !userId().equals(instance.getStarterId())) {
      throw forbidden("仅流程发起人或流程管理员可以催办该事项");
    }
    requireRunning(instance);
    final Instant now = Instant.now();
    List<Instant> recentReminds =
        entityManager
            .createQuery(
                "select a.occurredAt from WorkflowActionEntity a"
                    + " where a.tenantId = :tenant and a.processInstanceId = :instance"
                    + " and a.actionType = 'REMINDED' order by a.occurredAt desc",
                Instant.class)
            .setParameter("tenant", instance.getTenantId())
            .setParameter("instance", processInstanceId)
            .setMaxResults(1)
            .getResultList();
    if (!recentReminds.isEmpty()) {
      Instant nextAllowed = recentReminds.getFirst().plus(REMIND_COOLDOWN);
      if (nextAllowed.isAfter(now)) {
        throw new WorkflowException(
            Code.CONFLICT,
            "workflow.error.REMIND_COOLDOWN",
            "催办过于频繁，请在冷却时间结束后再试",
            null);
      }
    }
    final String message = command == null ? null : optional(command.message(), 500, "催办附言");
    List<Task> activeTasks =
        taskService
            .createTaskQuery()
            .processInstanceId(processInstanceId)
            .taskTenantId(instance.getTenantId())
            .active()
            .list();
    if (activeTasks.isEmpty()) {
      throw conflict("当前没有待审批任务可以催办");
    }
    Map<String, String> recipientTaskLink = new LinkedHashMap<>();
    for (Task task : activeTasks) {
      String link = WorkflowLinks.task(processInstanceId, task.getId());
      if (hasText(task.getAssignee())) {
        recipientTaskLink.putIfAbsent(task.getAssignee(), link);
        continue;
      }
      Set<String> candidateRoles = new LinkedHashSet<>();
      for (var identityLink : taskService.getIdentityLinksForTask(task.getId())) {
        if ("candidate".equals(identityLink.getType())) {
          if (hasText(identityLink.getUserId())) {
            recipientTaskLink.putIfAbsent(identityLink.getUserId(), link);
          }
          if (hasText(identityLink.getGroupId())) {
            candidateRoles.add(identityLink.getGroupId());
          }
        }
      }
      if (!candidateRoles.isEmpty()) {
        Collection<String> roleMembers =
            tenantService.resolveActiveRoleMemberIds(
                instance.getTenantId(), List.copyOf(candidateRoles), null, 200);
        for (String member : roleMembers) {
          recipientTaskLink.putIfAbsent(member, link);
        }
      }
    }
    recipientTaskLink.remove(userId());
    if (recipientTaskLink.isEmpty()) {
      throw conflict("未找到可通知的当前待办处理人");
    }
    String batchId = UUID.randomUUID().toString();
    String content =
        instance.getTitle()
            + " · "
            + instance.getDefinitionName()
            + (hasText(message) ? " · " + message : " · 请尽快处理审批");
    recipientTaskLink.forEach(
        (recipient, link) ->
            engineSync.enqueueNotification(
                instance.getTenantId(),
                "instance:" + processInstanceId + ":remind:" + batchId + ":" + recipient,
                recipient,
                "【催办】你有待处理的审批事项",
                content,
                link));
    engineSync.recordAction(
        instance,
        null,
        "REMINDED",
        "已催办 " + recipientTaskLink.size() + " 位处理人" + (hasText(message) ? " · " + message : ""));
    return new RemindResult(
        processInstanceId, recipientTaskLink.size(), now, now.plus(REMIND_COOLDOWN));
  }

  PageResult<DelegationView> delegations(
      final boolean includeAll, final int page, final int size) {
    requireRuntimeView();
    final String tenant = tenantId();
    final String user = userId();
    boolean manager = allowed(WorkflowResourceCodes.INSTANCES_VIEW);
    if (includeAll && !manager) {
      throw forbidden("仅流程管理员可以查看全部审批代理规则");
    }
    final PageBounds bounds = PageBounds.of(page, size);
    String where =
        includeAll
            ? "d.tenantId = :tenant"
            : "d.tenantId = :tenant and (d.delegatorId = :user or d.delegateId = :user)";
    var query =
        entityManager
            .createQuery(
                "select d from WorkflowDelegationEntity d where "
                    + where
                    + " order by d.updatedAt desc, d.id desc",
                WorkflowDelegationEntity.class)
            .setParameter("tenant", tenant);
    var countQuery =
        entityManager
            .createQuery(
                "select count(d) from WorkflowDelegationEntity d where " + where, Long.class)
            .setParameter("tenant", tenant);
    if (!includeAll) {
      query.setParameter("user", user);
      countQuery.setParameter("user", user);
    }
    List<WorkflowDelegationEntity> rows =
        query.setFirstResult(bounds.offset()).setMaxResults(bounds.size()).getResultList();
    long total = countQuery.getSingleResult();
    Set<String> userIds = new LinkedHashSet<>();
    for (WorkflowDelegationEntity row : rows) {
      userIds.add(row.getDelegatorId());
      userIds.add(row.getDelegateId());
    }
    Map<String, String> names = engineSync.resolveUserDisplayNames(tenant, userIds);
    Instant now = Instant.now();
    return new PageResult<>(
        rows.stream().map(row -> delegationView(row, names, now)).toList(),
        bounds.page(),
        bounds.size(),
        total);
  }

  DelegationView createDelegation(final SaveDelegationCommand command) {
    requireRuntimeView();
    final String tenant = tenantId();
    final String actor = userId();
    ValidatedDelegation validated = validateDelegationCommand(tenant, actor, command);
    Instant now = Instant.now();
    WorkflowDelegationEntity entity = new WorkflowDelegationEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setTenantId(tenant);
    entity.setDelegatorId(validated.delegatorId());
    entity.setDelegateId(validated.delegateId());
    entity.setDefinitionKey(validated.definitionKey());
    entity.setStartAt(validated.startAt());
    entity.setEndAt(validated.endAt());
    entity.setEnabled(validated.enabled());
    entity.setReason(validated.reason());
    entity.setCreatedBy(actor);
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entityManager.persist(entity);
    Map<String, String> names =
        engineSync.resolveUserDisplayNames(
            tenant, List.of(entity.getDelegatorId(), entity.getDelegateId()));
    return delegationView(entity, names, now);
  }

  DelegationView updateDelegation(
      final String delegationId, final SaveDelegationCommand command) {
    requireRuntimeView();
    final String tenant = tenantId();
    final String actor = userId();
    WorkflowDelegationEntity entity = requireDelegation(delegationId, tenant);
    if (!allowed(WorkflowResourceCodes.INSTANCES_VIEW) && !actor.equals(entity.getDelegatorId())) {
      throw forbidden("仅委托人本人或流程管理员可以修改审批代理规则");
    }
    ValidatedDelegation validated = validateDelegationCommand(tenant, actor, command);
    entity.setDelegatorId(validated.delegatorId());
    entity.setDelegateId(validated.delegateId());
    entity.setDefinitionKey(validated.definitionKey());
    entity.setStartAt(validated.startAt());
    entity.setEndAt(validated.endAt());
    entity.setEnabled(validated.enabled());
    entity.setReason(validated.reason());
    entity.setUpdatedAt(Instant.now());
    Map<String, String> names =
        engineSync.resolveUserDisplayNames(
            tenant, List.of(entity.getDelegatorId(), entity.getDelegateId()));
    return delegationView(entity, names, Instant.now());
  }

  void deleteDelegation(final String delegationId) {
    requireRuntimeView();
    final String tenant = tenantId();
    final String actor = userId();
    WorkflowDelegationEntity entity = requireDelegation(delegationId, tenant);
    if (!allowed(WorkflowResourceCodes.INSTANCES_VIEW) && !actor.equals(entity.getDelegatorId())) {
      throw forbidden("仅委托人本人或流程管理员可以删除审批代理规则");
    }
    entityManager.remove(entity);
  }

  private WorkflowDelegationEntity requireDelegation(final String id, final String tenant) {
    WorkflowDelegationEntity entity =
        entityManager.find(
            WorkflowDelegationEntity.class, required(id, "代理规则 ID 不能为空", 36));
    if (entity == null || !tenant.equals(entity.getTenantId())) {
      throw notFound("审批代理规则不存在");
    }
    return entity;
  }

  private record ValidatedDelegation(
      String delegatorId,
      String delegateId,
      String definitionKey,
      Instant startAt,
      Instant endAt,
      boolean enabled,
      String reason) {}

  private ValidatedDelegation validateDelegationCommand(
      final String tenant, final String actor, final SaveDelegationCommand command) {
    if (command == null) {
      throw invalid("请填写审批代理配置");
    }
    String delegator = hasText(command.delegatorId()) ? command.delegatorId().trim() : actor;
    if (!actor.equals(delegator) && !allowed(WorkflowResourceCodes.INSTANCES_VIEW)) {
      throw forbidden("仅流程管理员可以为其他成员设置审批代理");
    }
    String delegate = required(command.delegateId(), "代理人不能为空", 64);
    if (delegator.equals(delegate)) {
      throw invalid("不能将审批代理设置给自己");
    }
    if (command.startAt() == null || command.endAt() == null) {
      throw invalid("请填写代理生效时间范围");
    }
    if (!command.endAt().isAfter(command.startAt())) {
      throw invalid("代理结束时间必须晚于开始时间");
    }
    final String definitionKey = optional(command.definitionKey(), 80, "流程标识");
    if (definitionKey != null && !KEY.matcher(definitionKey).matches()) {
      throw invalid("流程标识格式不正确");
    }
    final String reason = optional(command.reason(), 500, "代理说明");
    Set<String> validMembers =
        new LinkedHashSet<>(
            tenantService.resolveActiveMemberIds(tenant, List.of(delegator, delegate)));
    if (!validMembers.contains(delegator) || !validMembers.contains(delegate)) {
      throw invalid("委托人和代理人都必须是当前组织的有效成员");
    }
    return new ValidatedDelegation(
        delegator,
        delegate,
        definitionKey,
        command.startAt(),
        command.endAt(),
        command.enabled() == null || command.enabled(),
        reason);
  }

  private static DelegationView delegationView(
      final WorkflowDelegationEntity entity,
      final Map<String, String> names,
      final Instant now) {
    boolean activeNow =
        entity.isEnabled()
            && !now.isBefore(entity.getStartAt())
            && !now.isAfter(entity.getEndAt());
    return new DelegationView(
        entity.getId(),
        entity.getDelegatorId(),
        names.getOrDefault(entity.getDelegatorId(), entity.getDelegatorId()),
        entity.getDelegateId(),
        names.getOrDefault(entity.getDelegateId(), entity.getDelegateId()),
        entity.getDefinitionKey(),
        entity.getStartAt(),
        entity.getEndAt(),
        entity.isEnabled(),
        activeNow,
        entity.getReason(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }
}
