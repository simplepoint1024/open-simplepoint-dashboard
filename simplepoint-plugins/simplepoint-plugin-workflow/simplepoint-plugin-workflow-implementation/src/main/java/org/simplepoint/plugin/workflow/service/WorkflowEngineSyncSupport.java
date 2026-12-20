package org.simplepoint.plugin.workflow.service;

import static org.simplepoint.plugin.workflow.service.WorkflowAccess.allowed;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.roles;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.tenantId;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.userId;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.checksum;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.conflict;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.forbidden;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.hasText;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.invalid;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.notFound;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.required;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.io.IOException;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.flowable.engine.HistoryService;
import org.flowable.engine.TaskService;
import org.flowable.task.api.Task;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.TenantDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.AuditIdentityRequest;
import org.simplepoint.plugin.workflow.api.WorkflowException;
import org.simplepoint.plugin.workflow.api.WorkflowException.Code;
import org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes;
import org.simplepoint.plugin.workflow.api.constants.WorkflowVariableNames;
import org.simplepoint.plugin.workflow.api.model.WorkflowFormContext;
import org.simplepoint.plugin.workflow.api.model.WorkflowFormContract;
import org.simplepoint.plugin.workflow.api.model.WorkflowInvocationContext;
import org.simplepoint.plugin.workflow.api.model.WorkflowLinks;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.RuntimeForm;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.StartProcessCommand;
import org.simplepoint.plugin.workflow.api.service.WorkflowFormProvider;
import org.simplepoint.plugin.workflow.entity.WorkflowActionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowDelegationEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceWatcherEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowNotificationOutboxEntity;

/**
 * Engine assignment validation, state synchronization, task/candidate lookup, variable/form
 * validation, and notification outbox helpers owned by {@link WorkflowCenterServiceImpl}.
 */
final class WorkflowEngineSyncSupport {

  private static final int MAX_VARIABLE_BYTES = 128 * 1024;

  private final EntityManager entityManager;
  private final TaskService taskService;
  private final HistoryService historyService;
  private final ObjectMapper objectMapper;
  private final TenantDirectory tenantService;
  private final AuditIdentityDirectory auditIdentities;
  private final WorkflowFormContracts formContracts;
  private final @Nullable WorkflowSubmissionJournal submissions;
  private final Map<String, WorkflowFormProvider> formProviders;
  private final @Nullable WorkflowContentCallbackHook contentCallbacks;

  WorkflowEngineSyncSupport(
      final EntityManager entityManager,
      final TaskService taskService,
      final HistoryService historyService,
      final ObjectMapper objectMapper,
      final TenantDirectory tenantService,
      final AuditIdentityDirectory auditIdentities,
      final WorkflowFormContracts formContracts,
      final @Nullable WorkflowSubmissionJournal submissions,
      final Map<String, WorkflowFormProvider> formProviders) {
    this(
        entityManager,
        taskService,
        historyService,
        objectMapper,
        tenantService,
        auditIdentities,
        formContracts,
        submissions,
        formProviders,
        null);
  }

  WorkflowEngineSyncSupport(
      final EntityManager entityManager,
      final TaskService taskService,
      final HistoryService historyService,
      final ObjectMapper objectMapper,
      final TenantDirectory tenantService,
      final AuditIdentityDirectory auditIdentities,
      final WorkflowFormContracts formContracts,
      final @Nullable WorkflowSubmissionJournal submissions,
      final Map<String, WorkflowFormProvider> formProviders,
      final @Nullable WorkflowContentCallbackHook contentCallbacks) {
    this.entityManager = entityManager;
    this.taskService = taskService;
    this.historyService = historyService;
    this.objectMapper = objectMapper;
    this.tenantService = tenantService;
    this.auditIdentities = auditIdentities;
    this.formContracts = formContracts;
    this.submissions = submissions;
    this.formProviders = formProviders;
    this.contentCallbacks = contentCallbacks;
  }

  /** Native-job pre-commit boundary; does not acquire any platform lock or create a message. */
  void validateEngineAssignments(final String processInstanceId) {
    Map<String, Set<String>> usersByTenant = new LinkedHashMap<>();
    Map<String, Set<String>> rolesByTenant = new LinkedHashMap<>();
    for (Task task :
        taskService.createTaskQuery().processInstanceId(processInstanceId).active().list()) {
      String tenant = task.getTenantId();
      if (!hasText(tenant)) {
        throw invalid("工作流任务必须属于有效组织");
      }
      Set<String> users = usersByTenant.computeIfAbsent(tenant, ignored -> new LinkedHashSet<>());
      Set<String> roles = rolesByTenant.computeIfAbsent(tenant, ignored -> new LinkedHashSet<>());
      if (hasText(task.getAssignee())) {
        users.add(task.getAssignee());
      }
      taskService.getIdentityLinksForTask(task.getId()).stream()
          .filter(link -> "candidate".equals(link.getType()))
          .forEach(
              link -> {
                if (hasText(link.getUserId())) {
                  users.add(link.getUserId());
                }
                if (hasText(link.getGroupId())) {
                  roles.add(link.getGroupId());
                }
              });
    }
    usersByTenant.forEach(
        (tenant, users) -> validateTaskDirectory(tenant, users, rolesByTenant.get(tenant)));
  }

  /**
   * Internal queue consumer; derives tenant ownership from persisted data, never a request context.
   */
  void synchronizeEngineState(final String processInstanceId) {
    WorkflowInstanceEntity instance =
        entityManager.find(
            WorkflowInstanceEntity.class, processInstanceId, LockModeType.PESSIMISTIC_WRITE);
    if (instance == null || !"RUNNING".equals(instance.getStatus())) {
      return;
    }
    var history =
        historyService
            .createHistoricProcessInstanceQuery()
            .processInstanceId(processInstanceId)
            .processInstanceTenantId(instance.getTenantId())
            .singleResult();
    if (history == null) {
      throw new IllegalStateException("Workflow instance has no engine history");
    }
    if (history.getEndTime() != null) {
      instance.setStatus(history.getDeleteReason() == null ? "COMPLETED" : "CANCELED");
      instance.setEndedAt(history.getEndTime().toInstant());
      publishTerminal(instance);
      if ("COMPLETED".equals(instance.getStatus())) {
        enqueueInstanceCompleted(instance);
      }
    } else {
      enqueueTaskNotifications(instance);
    }
  }

  void publishTerminal(final WorkflowInstanceEntity instance) {
    if (submissions != null) {
      submissions.terminal(instance);
    }
    notifyContentTerminal(instance);
  }

  void notifyContentTerminal(final WorkflowInstanceEntity instance) {
    if (contentCallbacks != null) {
      contentCallbacks.notifyTerminal(instance);
    }
  }

  boolean isCandidate(final String taskId, final String user, final List<String> groups) {
    if (taskService.createTaskQuery().taskId(taskId).taskCandidateUser(user).count() > 0L) {
      return true;
    }
    return !groups.isEmpty()
        && taskService.createTaskQuery().taskId(taskId).taskCandidateGroupIn(groups).count() > 0L;
  }

  Task requireTask(final String taskId, final String tenant) {
    Task task =
        taskService
            .createTaskQuery()
            .taskId(required(taskId, "任务 ID 不能为空", 64))
            .taskTenantId(tenant)
            .singleResult();
    if (task == null) {
      throw notFound("任务不存在或已办理");
    }
    return task;
  }

  Task claimForDecision(
      final String taskId, final String tenant, final String user, final List<String> groups) {
    Task task = requireTask(taskId, tenant);
    if (!hasText(task.getAssignee())) {
      if (!isCandidate(taskId, user, groups)) {
        throw forbidden("当前用户不在任务候选范围内");
      }
      taskService.claim(taskId, user);
    } else if (!user.equals(task.getAssignee())) {
      throw forbidden("仅当前办理人可以处理任务");
    }
    return task;
  }

  WorkflowInstanceEntity requireInstance(final String processInstanceId) {
    WorkflowInstanceEntity instance =
        entityManager.find(
            WorkflowInstanceEntity.class, required(processInstanceId, "流程实例 ID 不能为空", 64));
    if (instance == null || !tenantId().equals(instance.getTenantId())) {
      throw notFound("流程实例不存在");
    }
    return instance;
  }

  WorkflowInstanceEntity requireLockedInstance(final String id) {
    WorkflowInstanceEntity instance = requireInstance(id);
    // Refresh after acquiring the lock: a concurrent transaction may have ended the process
    // since the first authorization-scoped read. Every platform mutation uses this boundary.
    entityManager.refresh(instance, LockModeType.PESSIMISTIC_WRITE);
    return instance;
  }

  void lockTaskInstance(final String taskId) {
    var task =
        historyService
            .createHistoricTaskInstanceQuery()
            .taskId(taskId)
            .taskTenantId(tenantId())
            .singleResult();
    if (task == null) {
      throw new WorkflowException(Code.NOT_FOUND, "流程任务不存在");
    }
    requireLockedInstance(task.getProcessInstanceId());
  }

  void requireInstanceVisibility(final WorkflowInstanceEntity instance) {
    String user = userId();
    if (allowed(WorkflowResourceCodes.INSTANCES_VIEW) || user.equals(instance.getStarterId())) {
      return;
    }
    boolean involved =
        historyService
                .createHistoricTaskInstanceQuery()
                .processInstanceId(instance.getProcessInstanceId())
                .taskInvolvedUser(user)
                .count()
            > 0;
    if (!involved) {
      involved =
          entityManager
                  .createQuery(
                      "select count(w) from WorkflowInstanceWatcherEntity w"
                          + " where w.tenantId = :tenant and w.processInstanceId = :instance"
                          + " and w.userId = :user",
                      Long.class)
                  .setParameter("tenant", instance.getTenantId())
                  .setParameter("instance", instance.getProcessInstanceId())
                  .setParameter("user", user)
                  .getSingleResult()
              > 0L;
    }
    if (!involved && "RUNNING".equals(instance.getStatus())) {
      involved =
          taskService
                  .createTaskQuery()
                  .processInstanceId(instance.getProcessInstanceId())
                  .taskCandidateOrAssigned(user)
                  .count()
              > 0;
      List<String> groups = roles();
      if (!involved && !groups.isEmpty()) {
        involved =
            taskService
                    .createTaskQuery()
                    .processInstanceId(instance.getProcessInstanceId())
                    .taskCandidateGroupIn(groups)
                    .count()
                > 0;
      }
    }
    if (!involved) {
      throw forbidden("当前用户不能查看该流程实例");
    }
  }

  Map<String, WorkflowInstanceEntity> instancesByIds(final Collection<String> ids) {
    Set<String> normalized =
        ids == null
            ? Set.of()
            : ids.stream()
                .filter(WorkflowServiceSupport::hasText)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    if (normalized.isEmpty()) {
      return Map.of();
    }
    return entityManager
        .createQuery(
            "select i from WorkflowInstanceEntity i"
                + " where i.tenantId = :tenant and i.processInstanceId in :ids",
            WorkflowInstanceEntity.class)
        .setParameter("tenant", tenantId())
        .setParameter("ids", normalized)
        .getResultList()
        .stream()
        .collect(
            Collectors.toMap(WorkflowInstanceEntity::getProcessInstanceId, Function.identity()));
  }

  Map<String, Object> safeVariables(final Map<String, Object> requested) {
    Map<String, Object> variables = new LinkedHashMap<>();
    if (requested == null || requested.isEmpty()) {
      return variables;
    }
    if (requested.size() > 100) {
      throw invalid("流程变量不能超过 100 个");
    }
    requested.forEach(
        (key, value) -> {
          String name = required(key, "流程变量名不能为空", 80);
          if (!name.matches("[A-Za-z_][A-Za-z0-9_.-]{0,79}")
              || WorkflowVariableNames.isReserved(name)) {
            throw invalid("流程变量名不允许使用: " + name);
          }
          variables.put(name, safeValue(value, 0));
        });
    try {
      if (objectMapper.writeValueAsBytes(variables).length > MAX_VARIABLE_BYTES) {
        throw invalid("流程变量总大小不能超过 128 KB");
      }
    } catch (IOException exception) {
      throw new WorkflowException(Code.VALIDATION, "流程变量无法序列化", exception);
    }
    return variables;
  }

  void validateExternalForm(
      final WorkflowFormContract.Binding binding,
      final String stage,
      final String taskDefinitionKey,
      final Map<String, Object> variables,
      final WorkflowFormContext context) {
    if (binding == null) {
      return;
    }
    WorkflowFormProvider provider = formProviders.get(binding.provider());
    if (provider == null) {
      throw conflict("此流程绑定的表单提供方尚未接入，暂时不能提交");
    }
    provider.validateSubmission(
        binding,
        stage,
        taskDefinitionKey,
        Collections.unmodifiableMap(variables),
        context);
  }

  WorkflowInvocationContext formAuthority() {
    var authority = AuthorizationContextHolder.getContext();
    return new WorkflowInvocationContext(
        tenantId(),
        userId(),
        AuthorizationScopeGuards.isPlatformAdministrator(authority),
        authority.getResources() == null ? Set.of() : Set.copyOf(authority.getResources()),
        Set.copyOf(roles()));
  }

  RuntimeForm runtimeForm(
      final int version,
      final WorkflowFormContract contract,
      final WorkflowFormContract.Binding initialBinding,
      final Map<String, Object> source,
      final String stage,
      final String definition,
      final String instance,
      final String businessKey) {
    var projected = formContracts.project(contract, source, stage);
    var binding = initialBinding;
    Set<String> protectedVariables = Set.of();
    if (contract.startBinding() != null) {
      var provider = formProviders.get(contract.startBinding().provider());
      if (provider == null || provider.protectsMappedVariables()) {
        if (binding == null && "task".equals(stage)) {
          binding = contract.startBinding();
        }
        protectedVariables = Set.copyOf(contract.startBinding().variableMappings().values());
        protectedVariables.forEach(projected::remove);
      }
    }
    return new RuntimeForm(
        version,
        contract,
        binding,
        projected,
        instance,
        businessKey,
        definition,
        protectedVariables);
  }

  void validatePublishedBindings(final WorkflowFormContract contract) {
    if (contract.startBinding() != null) {
      validatePublishedBinding(contract.startBinding(), "start", null, contract);
    }
    contract
        .taskBindings()
        .forEach((task, binding) -> validatePublishedBinding(binding, "task", task, contract));
  }

  private void validatePublishedBinding(
      final WorkflowFormContract.Binding binding,
      final String stage,
      final String task,
      final WorkflowFormContract contract) {
    var provider = formProviders.get(binding.provider());
    if (provider == null) {
      throw conflict("此流程绑定的表单提供方尚未接入，暂时不能发布");
    }
    provider.validateBinding(binding, stage, task, contract, tenantId());
  }

  String businessLink(final WorkflowFormContract.Binding binding, final String businessKey) {
    if (binding == null || !formProviders.get(binding.provider()).requiresBusinessReference()) {
      return null;
    }
    if (businessKey == null) {
      throw invalid("绑定业务表单的流程必须引用已接受的表单提交");
    }
    try {
      return checksum(
          objectMapper.writeValueAsString(List.of(tenantId(), binding.provider(), businessKey)));
    } catch (IOException failure) {
      throw new WorkflowException(Code.VALIDATION, "业务提交标识无效", failure);
    }
  }

  void validateDirectoryVariables(
      final WorkflowFormContract contract, final Map<String, Object> values, final String tenant) {
    Set<String> users = new LinkedHashSet<>();
    Set<String> roles = new LinkedHashSet<>();
    for (WorkflowFormContract.Variable variable : contract.variables()) {
      Object value = values.get(variable.name());
      if (value instanceof String id && "user".equals(variable.type())) {
        users.add(id);
      } else if (value instanceof List<?> ids && "users".equals(variable.type())) {
        ids.forEach(id -> users.add((String) id));
      } else if (value instanceof String authority && "role".equals(variable.type())) {
        roles.add(authority);
      } else if (value instanceof List<?> authorities && "roles".equals(variable.type())) {
        authorities.forEach(authority -> roles.add((String) authority));
      }
    }
    List<String> requested = List.copyOf(users);
    for (int offset = 0; offset < requested.size(); offset += 50) {
      List<String> batch = requested.subList(offset, Math.min(offset + 50, requested.size()));
      if (!new LinkedHashSet<>(tenantService.resolveActiveMemberIds(tenant, batch))
          .containsAll(batch)) {
        throw invalid("流程变量中的用户必须是当前组织的有效成员");
      }
    }
    validateRoleAuthorities(tenant, roles);
  }

  void validateRoleAuthorities(final String tenant, final Collection<String> roles) {
    List<String> requested = List.copyOf(roles);
    for (int offset = 0; offset < requested.size(); offset += 50) {
      List<String> batch = requested.subList(offset, Math.min(offset + 50, requested.size()));
      if (!new LinkedHashSet<>(tenantService.resolveActiveRoleAuthorities(tenant, batch))
          .containsAll(batch)) {
        throw invalid("任务候选角色和流程变量中的角色必须属于当前组织且未被删除");
      }
    }
  }

  private void validateTaskDirectory(
      final String tenant, final Collection<String> users, final Collection<String> roles) {
    List<String> requested = List.copyOf(users);
    for (int offset = 0; offset < requested.size(); offset += 50) {
      List<String> batch = requested.subList(offset, Math.min(offset + 50, requested.size()));
      if (!new LinkedHashSet<>(tenantService.resolveActiveMemberIds(tenant, batch))
          .containsAll(batch)) {
        throw invalid("任务办理人和候选用户必须是当前组织的有效成员");
      }
    }
    validateRoleAuthorities(tenant, roles);
  }

  Set<String> copiedUsers(
      final StartProcessCommand command, final String tenant, final String starter) {
    if (command == null || command.ccUserIds() == null || command.ccUserIds().isEmpty()) {
      return Set.of();
    }
    Set<String> requested =
        command.ccUserIds().stream()
            .filter(Objects::nonNull)
            .map(String::trim)
            .filter(WorkflowServiceSupport::hasText)
            .filter(user -> !starter.equals(user))
            .collect(Collectors.toCollection(LinkedHashSet::new));
    if (requested.size() > 50) {
      throw invalid("每个流程实例最多抄送 50 人");
    }
    Set<String> members =
        new LinkedHashSet<>(tenantService.resolveActiveMemberIds(tenant, requested));
    if (!members.containsAll(requested)) {
      throw invalid("抄送人必须是当前组织的有效成员");
    }
    return requested;
  }

  Map<String, String> resolveUserDisplayNames(
      final String tenant, final Collection<String> userIds) {
    if (auditIdentities == null || userIds == null || userIds.isEmpty()) {
      return Map.of();
    }
    Set<String> unique =
        userIds.stream()
            .filter(WorkflowServiceSupport::hasText)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    if (unique.isEmpty()) {
      return Map.of();
    }
    Map<String, String> result = new LinkedHashMap<>();
    List<String> list = List.copyOf(unique);
    for (int offset = 0; offset < list.size(); offset += 50) {
      Set<String> batch = Set.copyOf(list.subList(offset, Math.min(offset + 50, list.size())));
      var response =
          auditIdentities.resolve(
              new AuditIdentityRequest(tenant, false, batch, Set.of(), Set.of()));
      if (response != null
          && tenant.equals(response.tenantId())
          && response.users() != null) {
        response.users().forEach(
            (id, label) -> {
              if (hasText(label)) {
                result.put(id, label);
              }
            });
      }
    }
    return result;
  }

  void recordAction(
      final WorkflowInstanceEntity instance,
      final Task task,
      final String type,
      final String comment) {
    recordAction(instance, task, type, userId(), comment);
  }

  void recordAction(
      final WorkflowInstanceEntity instance,
      final Task task,
      final String type,
      final String actorId,
      final String comment) {
    WorkflowActionEntity action = new WorkflowActionEntity();
    action.setId(UUID.randomUUID().toString());
    action.setTenantId(instance.getTenantId());
    action.setProcessInstanceId(instance.getProcessInstanceId());
    action.setTaskId(task == null ? null : task.getId());
    action.setTaskDefinitionKey(task == null ? null : task.getTaskDefinitionKey());
    action.setDecisionTaskId(
        task != null && Set.of("APPROVED", "REJECTED").contains(type) ? task.getId() : null);
    action.setTerminalInstanceId(
        Set.of("REJECTED", "WITHDRAWN", "CANCELED").contains(type)
            ? instance.getProcessInstanceId()
            : null);
    action.setActionType(type);
    action.setActorId(actorId);
    action.setComment(comment);
    action.setOccurredAt(Instant.now());
    entityManager.persist(action);
  }

  void persistWatchers(final WorkflowInstanceEntity instance, final Set<String> watchers) {
    Instant now = Instant.now();
    for (String watcher : watchers) {
      WorkflowInstanceWatcherEntity entity = new WorkflowInstanceWatcherEntity();
      entity.setId(UUID.randomUUID().toString());
      entity.setTenantId(instance.getTenantId());
      entity.setProcessInstanceId(instance.getProcessInstanceId());
      entity.setUserId(watcher);
      entity.setCreatedAt(now);
      entityManager.persist(entity);
    }
  }

  void enqueueCopiedNotifications(
      final WorkflowInstanceEntity instance, final Set<String> watchers) {
    watchers.forEach(
        user ->
            enqueueNotification(
                instance.getTenantId(),
                "instance:" + instance.getProcessInstanceId() + ":copied:" + user,
                user,
                "流程事项已抄送给你",
                instance.getTitle() + " · " + instance.getDefinitionName(),
                WorkflowLinks.copied(instance.getProcessInstanceId())));
  }

  void enqueueTaskNotifications(final WorkflowInstanceEntity instance) {
    List<Task> tasks =
        applyActiveDelegations(
            instance,
            taskService
                .createTaskQuery()
                .processInstanceId(instance.getProcessInstanceId())
                .taskTenantId(instance.getTenantId())
                .active()
                .list());
    Map<String, Set<String>> taskRecipients = new LinkedHashMap<>();
    Map<String, Set<String>> taskRoles = new LinkedHashMap<>();
    Set<String> allRecipients = new LinkedHashSet<>();
    Set<String> candidateRoles = new LinkedHashSet<>();
    for (Task task : tasks) {
      Set<String> recipients = new LinkedHashSet<>();
      Set<String> roles = new LinkedHashSet<>();
      if (hasText(task.getAssignee())) {
        recipients.add(task.getAssignee());
      }
      taskService.getIdentityLinksForTask(task.getId()).stream()
          .filter(link -> "candidate".equals(link.getType()))
          .forEach(
              link -> {
                if (hasText(link.getUserId())) {
                  recipients.add(link.getUserId());
                }
                if (hasText(link.getGroupId())) {
                  roles.add(link.getGroupId());
                }
              });
      taskRecipients.put(task.getId(), recipients);
      taskRoles.put(task.getId(), roles);
      candidateRoles.addAll(roles);
      allRecipients.addAll(recipients);
    }
    // This also covers legacy/advanced expressions: evaluate in Flowable, then validate before
    // committing the engine transaction or creating any notification for an out-of-tenant user.
    validateTaskDirectory(instance.getTenantId(), allRecipients, candidateRoles);
    for (Task task : tasks) {
      if (hasText(task.getAssignee())) {
        // Candidate identity links may remain after assignment; only the actual assignee can act.
        enqueueTaskNotifications(instance, task, List.of(task.getAssignee()));
        continue;
      }
      enqueueTaskNotifications(instance, task, taskRecipients.get(task.getId()));
      List<String> roles = List.copyOf(taskRoles.get(task.getId()));
      for (int offset = 0; offset < roles.size(); offset += 50) {
        List<String> roleBatch = roles.subList(offset, Math.min(offset + 50, roles.size()));
        String cursor = null;
        while (true) {
          List<String> recipients =
              List.copyOf(
                  tenantService.resolveActiveRoleMemberIds(
                      instance.getTenantId(), roleBatch, cursor, 200));
          if (recipients.size() > 200) {
            throw new IllegalStateException("角色接收人查询未遵守分页契约");
          }
          enqueueTaskNotifications(instance, task, recipients);
          if (recipients.size() < 200) {
            break;
          }
          String next = recipients.getLast();
          if (next.equals(cursor)) {
            throw new IllegalStateException("角色接收人分页游标未推进");
          }
          cursor = next;
        }
      }
    }
  }

  private void enqueueTaskNotifications(
      final WorkflowInstanceEntity instance, final Task task, final Collection<String> recipients) {
    List<String> users = recipients.stream().distinct().toList();
    String prefix = "task:" + task.getId() + ":created:";
    for (int offset = 0; offset < users.size(); offset += 200) {
      List<String> batch = users.subList(offset, Math.min(offset + 200, users.size()));
      // One idempotency lookup per bounded batch, not one SELECT + flush per recipient.
      Set<String> existing =
          new LinkedHashSet<>(
              entityManager
                  .createQuery(
                      "select o.eventKey from WorkflowNotificationOutboxEntity o where o.eventKey"
                          + " in :keys",
                      String.class)
                  .setParameter("keys", batch.stream().map(user -> prefix + user).toList())
                  .getResultList());
      batch.stream()
          .filter(user -> !existing.contains(prefix + user))
          .forEach(
              user ->
                  persistNotification(
                      instance.getTenantId(),
                      prefix + user,
                      user,
                      "你有新的流程待办",
                      instance.getTitle() + " · " + task.getName(),
                      WorkflowLinks.task(instance.getProcessInstanceId(), task.getId())));
    }
  }

  private List<Task> applyActiveDelegations(
      final WorkflowInstanceEntity instance, final List<Task> tasks) {
    if (tasks.isEmpty()) {
      return tasks;
    }
    Instant now = Instant.now();
    boolean changed = false;
    for (Task task : tasks) {
      if (!hasText(task.getAssignee())
          || hasText(task.getOwner())
          || task.getDelegationState() != null) {
        continue;
      }
      String originalAssignee = task.getAssignee();
      List<WorkflowDelegationEntity> matches =
          entityManager
              .createQuery(
                  "select d from WorkflowDelegationEntity d"
                      + " where d.tenantId = :tenant and d.delegatorId = :delegator"
                      + " and d.enabled = true and d.startAt <= :now and d.endAt >= :now"
                      + " and (d.definitionKey = :defKey or d.definitionKey is null)"
                      + " order by case when d.definitionKey is not null then 0 else 1 end asc,"
                      + " d.updatedAt desc",
                  WorkflowDelegationEntity.class)
              .setParameter("tenant", instance.getTenantId())
              .setParameter("delegator", originalAssignee)
              .setParameter("now", now)
              .setParameter("defKey", instance.getDefinitionKey())
              .setMaxResults(1)
              .getResultList();
      if (matches.isEmpty()) {
        continue;
      }
      WorkflowDelegationEntity rule = matches.getFirst();
      String delegateId = rule.getDelegateId();
      if (!hasText(delegateId) || delegateId.equals(originalAssignee)) {
        continue;
      }
      if (!new LinkedHashSet<>(
              tenantService.resolveActiveMemberIds(instance.getTenantId(), List.of(delegateId)))
          .contains(delegateId)) {
        continue;
      }
      taskService.setOwner(task.getId(), originalAssignee);
      taskService.setAssignee(task.getId(), delegateId);
      String note =
          hasText(rule.getReason())
              ? "按审批代理规则自动转交代理审批人 · " + rule.getReason()
              : "按审批代理规则自动转交代理审批人";
      recordAction(instance, task, "AUTO_DELEGATED", originalAssignee, note);
      changed = true;
    }
    if (!changed) {
      return tasks;
    }
    return taskService
        .createTaskQuery()
        .processInstanceId(instance.getProcessInstanceId())
        .taskTenantId(instance.getTenantId())
        .active()
        .list();
  }

  void enqueueInstanceCompleted(final WorkflowInstanceEntity instance) {
    enqueueNotification(
        instance.getTenantId(),
        "instance:" + instance.getProcessInstanceId() + ":completed:" + instance.getStarterId(),
        instance.getStarterId(),
        "流程事项已完成",
        instance.getTitle() + " · " + instance.getDefinitionName(),
        WorkflowLinks.matter(instance.getProcessInstanceId()));
  }

  void enqueueNotification(
      final String tenant,
      final String eventKey,
      final String targetUser,
      final String title,
      final String content,
      final String link) {
    Long existing =
        entityManager
            .createQuery(
                "select count(o) from WorkflowNotificationOutboxEntity o where o.eventKey = :key",
                Long.class)
            .setParameter("key", eventKey)
            .getSingleResult();
    if (existing > 0L) {
      return;
    }
    persistNotification(tenant, eventKey, targetUser, title, content, link);
  }

  private void persistNotification(
      final String tenant,
      final String eventKey,
      final String targetUser,
      final String title,
      final String content,
      final String link) {
    Instant now = Instant.now();
    WorkflowNotificationOutboxEntity item = new WorkflowNotificationOutboxEntity();
    item.setId(UUID.randomUUID().toString());
    item.setTenantId(tenant);
    item.setEventKey(eventKey);
    item.setTargetUserId(targetUser);
    item.setTitle(title);
    item.setContent(content);
    item.setLinkUrl(link);
    item.setStatus("PENDING");
    item.setAttempts(0);
    item.setNextAttemptAt(now);
    item.setCreatedAt(now);
    entityManager.persist(item);
  }

  private Object safeValue(final Object value, final int depth) {
    if (value instanceof Number number && !Double.isFinite(number.doubleValue())) {
      throw invalid("流程变量数值必须是有限数值");
    }
    if (value == null
        || value instanceof String
        || value instanceof Number
        || value instanceof Boolean) {
      return value;
    }
    if (depth >= 8) {
      throw invalid("流程变量嵌套不能超过 8 层");
    }
    if (value instanceof List<?> list) {
      if (list.size() > 500) {
        throw invalid("流程变量数组不能超过 500 项");
      }
      return list.stream().map(item -> safeValue(item, depth + 1)).toList();
    }
    if (value instanceof Map<?, ?> map) {
      if (map.size() > 200) {
        throw invalid("流程变量对象不能超过 200 个字段");
      }
      Map<String, Object> result = new LinkedHashMap<>();
      map.forEach(
          (key, item) -> {
            if (!(key instanceof String stringKey) || stringKey.length() > 100) {
              throw invalid("流程变量对象字段名格式不正确");
            }
            result.put(stringKey, safeValue(item, depth + 1));
          });
      return result;
    }
    throw invalid("流程变量仅支持 JSON 基础类型、对象和数组");
  }
}
