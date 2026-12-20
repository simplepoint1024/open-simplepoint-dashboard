package org.simplepoint.plugin.workflow.service;

import static org.simplepoint.plugin.workflow.service.WorkflowAccess.allowed;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.requireAuthority;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.roles;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.tenantId;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.userId;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.conflict;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.forbidden;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.hasText;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.invalid;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.optional;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.requireRunning;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.required;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.flowable.common.engine.api.FlowableException;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.task.api.DelegationState;
import org.flowable.task.api.Task;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.TenantDirectory;
import org.simplepoint.plugin.workflow.api.WorkflowException;
import org.simplepoint.plugin.workflow.api.WorkflowException.Code;
import org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes;
import org.simplepoint.plugin.workflow.api.model.WorkflowAuditTrail;
import org.simplepoint.plugin.workflow.api.model.WorkflowAutomationTopology;
import org.simplepoint.plugin.workflow.api.model.WorkflowFormContext;
import org.simplepoint.plugin.workflow.api.model.WorkflowFormContract;
import org.simplepoint.plugin.workflow.api.model.WorkflowLinks;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.AddCcCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.BoundDefinition;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.BoundVersion;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.CompleteTaskCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.CreateDefinitionCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DefinitionDetail;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DefinitionPermissions;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DefinitionRevision;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DefinitionSummary;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DelegateTaskCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.DelegationView;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.InstanceDiagram;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.PageResult;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.ProcessInstanceSummary;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.PublishDefinitionCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.RemindInstanceCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.RemindResult;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.RuntimeForm;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.RuntimePermissions;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.SaveDelegationCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.StartProcessCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.TaskSummary;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.TransferTaskCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.UpdateDraftCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.VersionDetail;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.VersionSummary;
import org.simplepoint.plugin.workflow.api.model.WorkflowProgress;
import org.simplepoint.plugin.workflow.api.model.WorkflowProgress.NodeExecution;
import org.simplepoint.plugin.workflow.api.model.WorkflowResubmission;
import org.simplepoint.plugin.workflow.api.service.WorkflowCenterService;
import org.simplepoint.plugin.workflow.api.service.WorkflowFormProvider;
import org.simplepoint.plugin.workflow.entity.WorkflowBusinessLinkEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowDefinitionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowDefinitionVersionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceEntity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Flowable-backed implementation with platform-owned version and tenancy semantics. */
@Service
@Transactional(readOnly = true)
public class WorkflowCenterServiceImpl implements WorkflowCenterService {

  private final EntityManager entityManager;
  private final RuntimeService runtimeService;
  private final TaskService taskService;
  private final TenantDirectory tenantService;
  private final WorkflowFormContracts formContracts;
  private final WorkflowOperationJournal operations;
  private final @Nullable WorkflowSubmissionJournal submissions;
  private final Map<String, WorkflowFormProvider> formProviders;
  private final WorkflowEngineSyncSupport engineSync;
  private final WorkflowDefinitionLifecycleSupport definitions;
  private final WorkflowInstanceViewSupport instanceViews;
  private final WorkflowRuntimeFormSupport runtimeForms;
  private final WorkflowTaskCollaborationSupport collaboration;

  /** Creates the workflow domain service (test-compatible constructor without content callback hook). */
  public WorkflowCenterServiceImpl(
      final EntityManager entityManager,
      final RepositoryService repositoryService,
      final RuntimeService runtimeService,
      final TaskService taskService,
      final HistoryService historyService,
      final BpmnDefinitionValidator bpmnValidator,
      final ObjectMapper objectMapper,
      final TenantDirectory tenantService,
      final AuditIdentityDirectory auditIdentities,
      final List<WorkflowFormProvider> formProviders,
      @Nullable final WorkflowSubmissionJournal submissions) {
    this(
        entityManager,
        repositoryService,
        runtimeService,
        taskService,
        historyService,
        bpmnValidator,
        objectMapper,
        tenantService,
        auditIdentities,
        formProviders,
        submissions,
        null);
  }

  /** Creates the workflow domain service with optional content lifecycle completion hook. */
  @Autowired
  public WorkflowCenterServiceImpl(
      final EntityManager entityManager,
      final RepositoryService repositoryService,
      final RuntimeService runtimeService,
      final TaskService taskService,
      final HistoryService historyService,
      final BpmnDefinitionValidator bpmnValidator,
      final ObjectMapper objectMapper,
      final TenantDirectory tenantService,
      final AuditIdentityDirectory auditIdentities,
      final List<WorkflowFormProvider> formProviders,
      @Autowired(required = false) @Nullable final WorkflowSubmissionJournal submissions,
      @Autowired(required = false) @Nullable final WorkflowContentCallbackHook contentCallbacks) {
    this.entityManager = entityManager;
    this.runtimeService = runtimeService;
    this.taskService = taskService;
    this.tenantService = tenantService;
    this.formContracts = new WorkflowFormContracts(objectMapper);
    this.operations = new WorkflowOperationJournal(entityManager, objectMapper);
    this.submissions = submissions;
    this.formProviders =
        formProviders.stream()
            .collect(
                Collectors.toUnmodifiableMap(WorkflowFormProvider::provider, Function.identity()));
    this.engineSync =
        new WorkflowEngineSyncSupport(
            entityManager,
            taskService,
            historyService,
            objectMapper,
            tenantService,
            auditIdentities,
            this.formContracts,
            submissions,
            this.formProviders,
            contentCallbacks);
    this.definitions =
        new WorkflowDefinitionLifecycleSupport(
            entityManager,
            repositoryService,
            bpmnValidator,
            objectMapper,
            this.formContracts,
            this.engineSync);
    this.instanceViews =
        new WorkflowInstanceViewSupport(
            entityManager,
            runtimeService,
            taskService,
            historyService,
            auditIdentities,
            this.engineSync);
    this.runtimeForms =
        new WorkflowRuntimeFormSupport(
            entityManager,
            repositoryService,
            runtimeService,
            historyService,
            this.formContracts,
            this.engineSync,
            this.definitions,
            this.instanceViews);
    this.collaboration =
        new WorkflowTaskCollaborationSupport(
            entityManager, taskService, tenantService, this.engineSync, this.instanceViews);
  }

  @Override
  public PageResult<DefinitionSummary> definitions(
      final String keyword, final int page, final int size) {
    return definitions.definitions(keyword, page, size);
  }

  @Override
  public PageResult<DefinitionSummary> queryDefinitions(
      final Map<String, String> filters, final Pageable page) {
    return definitions.queryDefinitions(filters, page);
  }

  @Override
  public Map<String, Object> definitionsSchema() {
    return definitions.definitionsSchema();
  }

  @Override
  public DefinitionPermissions definitionPermissions() {
    return definitions.definitionPermissions();
  }

  @Override
  public RuntimePermissions runtimePermissions() {
    tenantId();
    return new RuntimePermissions(
        allowed(WorkflowResourceCodes.TASKS_CLAIM),
        allowed(WorkflowResourceCodes.TASKS_COMPLETE),
        allowed(WorkflowResourceCodes.INSTANCES_VIEW),
        allowed(WorkflowResourceCodes.INSTANCES_CANCEL),
        allowed(WorkflowResourceCodes.INSTANCES_START));
  }

  @Override
  @Transactional
  public DefinitionDetail createDefinition(final CreateDefinitionCommand command) {
    return definitions.createDefinition(command);
  }

  @Override
  public DefinitionDetail definition(final String definitionId) {
    return definitions.definition(definitionId);
  }

  @Override
  @Transactional
  public DefinitionDetail updateDraft(final String definitionId, final UpdateDraftCommand command) {
    return definitions.updateDraft(definitionId, command);
  }

  @Override
  @Transactional
  public void deleteDefinition(final String definitionId, final long expectedRevision) {
    definitions.deleteDefinition(definitionId, expectedRevision);
  }

  @Override
  @Transactional
  public void deleteDefinitions(final List<DefinitionRevision> selection) {
    definitions.deleteDefinitions(selection);
  }

  @Override
  @Transactional
  public void offlineDefinition(final String definitionId, final int expectedVersion) {
    definitions.offlineDefinition(definitionId, expectedVersion);
  }

  @Override
  @Transactional
  public VersionSummary publish(final String definitionId, final PublishDefinitionCommand command) {
    return definitions.publish(definitionId, command);
  }

  @Override
  public VersionDetail version(final String definitionId, final int version) {
    return definitions.version(definitionId, version);
  }

  @Override
  @Transactional
  public DefinitionDetail copyVersionToDraft(
      final String definitionId, final int version, final long expectedRevision) {
    return definitions.copyVersionToDraft(definitionId, version, expectedRevision);
  }

  @Override
  @Transactional
  public ProcessInstanceSummary start(
      final String definitionId, final StartProcessCommand command) {
    requireAuthority(WorkflowResourceCodes.INSTANCES_START);
    return operations.execute(
        tenantId(),
        userId(),
        "START",
        definitionId,
        command == null ? null : command.idempotencyKey(),
        command,
        () -> definitions.requireDefinition(definitionId, true),
        () -> startInternal(definitionId, command, null));
  }

  private ProcessInstanceSummary startInternal(
      final String definitionId, final StartProcessCommand command, final String previousId) {
    WorkflowDefinitionEntity definition = definitions.requireDefinition(definitionId, true);
    if (!"PUBLISHED".equals(definition.getStatus()) || definition.getLatestVersion() < 1) {
      throw conflict("流程尚未发布");
    }
    int requestedVersion =
        command == null || command.version() == null
            ? definition.getLatestVersion()
            : command.version();
    WorkflowDefinitionVersionEntity version =
        definitions.requireVersion(definition, requestedVersion);
    definitions.requireExecutableVersion(version);
    if (version.getBpmnXml().contains(WorkflowAutomationTopology.RECEIPT_MESSAGE)) {
      var topology =
          BpmnApprovalActions.topology(BpmnDefinitionValidator.parse(version.getBpmnXml()));
      var waits =
          topology.waits().stream()
              .map(WorkflowAutomationTopology.Wait::id)
              .collect(Collectors.toSet());
      if (!waits.equals(WorkflowBusinessSubmissionScope.completionWaits())) {
        throw invalid("业务回执等待节点需要已发布且完整绑定的执行规则");
      }
    }
    final String businessKey =
        command == null ? null : optional(command.businessKey(), 160, "业务标识");
    String versionName =
        version.getDefinitionName() == null ? definition.getName() : version.getDefinitionName();
    String title = command == null ? versionName : optional(command.title(), 240, "事项标题");
    if (title == null) {
      title = versionName;
    }
    Map<String, Object> variables =
        engineSync.safeVariables(command == null ? null : command.variables());
    WorkflowFormContract contract = formContracts.read(version.getFormContract());
    variables = formContracts.submission(contract, variables, Map.of(), "start");
    engineSync.validateDirectoryVariables(contract, variables, definition.getTenantId());
    engineSync.validateExternalForm(
        contract.startBinding(),
        "start",
        null,
        variables,
        new WorkflowFormContext(
            tenantId(),
            userId(),
            definitionId,
            requestedVersion,
            null,
            businessKey,
            engineSync.formAuthority()));
    String businessLink = engineSync.businessLink(contract.startBinding(), businessKey);
    if (businessLink != null
        && entityManager.find(WorkflowBusinessLinkEntity.class, businessLink) != null) {
      throw conflict("此业务提交已发起流程，请使用原提交操作重试或查看已关联事项");
    }
    final String starter = userId();
    final Set<String> watchers = engineSync.copiedUsers(command, definition.getTenantId(), starter);
    var leadership =
        tenantService.resolveUserOrganizationLeadership(definition.getTenantId(), starter);
    variables.put("initiator", starter);
    variables.put("initiatorDeptId", leadership == null ? null : leadership.departmentId());
    variables.put("initiatorDeptLeader", leadership == null ? null : leadership.directLeaderId());
    variables.put(
        "initiatorParentDeptLeader", leadership == null ? null : leadership.parentLeaderId());
    variables.put("initiatorTopDeptLeader", leadership == null ? null : leadership.topLeaderId());
    variables.put("workflowDefinitionId", definition.getId());
    variables.put("workflowVersion", requestedVersion);
    variables.put("workflowTitle", title);
    try {
      ProcessInstance process =
          runtimeService.startProcessInstanceById(
              version.getFlowableProcessDefinitionId(),
              businessKey,
              formContracts.engineVariables(contract, variables));
      WorkflowInstanceEntity instance = new WorkflowInstanceEntity();
      instance.setProcessInstanceId(process.getId());
      instance.setTenantId(definition.getTenantId());
      instance.setDefinitionId(definition.getId());
      instance.setDefinitionVersionId(version.getId());
      instance.setPreviousInstanceId(previousId);
      instance.setDefinitionKey(definition.getKey());
      instance.setDefinitionName(versionName);
      instance.setDefinitionVersion(version.getVersion());
      instance.setBusinessKey(businessKey);
      instance.setTitle(title);
      instance.setStarterId(starter);
      instance.setStartedAt(Instant.now());
      boolean running =
          runtimeService
                  .createProcessInstanceQuery()
                  .processInstanceId(process.getId())
                  .singleResult()
              != null;
      instance.setStatus(running ? "RUNNING" : "COMPLETED");
      if (!running) {
        instance.setEndedAt(Instant.now());
      }
      entityManager.persist(instance);
      if (businessLink != null) {
        var link = new WorkflowBusinessLinkEntity();
        link.setId(businessLink);
        link.setTenantId(tenantId());
        link.setProvider(contract.startBinding().provider());
        link.setBusinessKey(businessKey);
        link.setProcessInstanceId(process.getId());
        entityManager.persist(link);
      }
      engineSync.recordAction(instance, null, previousId == null ? "STARTED" : "RESUBMITTED", null);
      engineSync.persistWatchers(instance, watchers);
      engineSync.enqueueCopiedNotifications(instance, watchers);
      if (running) {
        engineSync.enqueueTaskNotifications(instance);
      } else {
        engineSync.notifyContentTerminal(instance);
        engineSync.enqueueInstanceCompleted(instance);
      }
      return instanceViews.instanceSummary(instance);
    } catch (FlowableException exception) {
      throw new WorkflowException(Code.ENGINE_FAILURE, "流程启动失败", exception);
    }
  }

  @Override
  public WorkflowResubmission resubmissionForm(final String processInstanceId) {
    return runtimeForms.resubmissionForm(processInstanceId);
  }

  @Override
  @Transactional
  public ProcessInstanceSummary resubmit(
      final String processInstanceId, final StartProcessCommand command) {
    requireAuthority(WorkflowResourceCodes.INSTANCES_START);
    return operations.execute(
        tenantId(),
        userId(),
        "RESUBMIT",
        processInstanceId,
        command == null ? null : command.idempotencyKey(),
        command,
        () -> engineSync.requireLockedInstance(processInstanceId),
        () -> resubmitInternal(processInstanceId, command));
  }

  private ProcessInstanceSummary resubmitInternal(
      final String processInstanceId, final StartProcessCommand command) {
    WorkflowInstanceEntity source = engineSync.requireLockedInstance(processInstanceId);
    runtimeForms.requireResubmission(source);
    if (command == null
        || command.version() == null
        || command.version() != source.getDefinitionVersion()) {
      throw conflict("重新发起必须使用原事项的已发布版本，请刷新表单");
    }
    return startInternal(source.getDefinitionId(), command, source.getProcessInstanceId());
  }

  @Override
  public List<BoundVersion> activeFormBindings(
      final String provider, final String formId, final int formVersion) {
    return definitions.activeFormBindings(provider, formId, formVersion);
  }

  @Override
  public PageResult<BoundDefinition> boundDefinitions(
      final String provider,
      final String formId,
      final int formVersion,
      final String keyword,
      final int page,
      final int size) {
    return definitions.boundDefinitions(provider, formId, formVersion, keyword, page, size);
  }

  @Override
  public RuntimeForm startForm(final String definitionId, final Integer requestedVersion) {
    return runtimeForms.startForm(definitionId, requestedVersion);
  }

  @Override
  public RuntimeForm validateStartForm(
      final String definitionId,
      final int version,
      final Map<String, Object> variables,
      final List<String> ccUserIds) {
    return runtimeForms.validateStartForm(definitionId, version, variables, ccUserIds);
  }

  @Override
  public WorkflowAutomationTopology automationTopology(
      final String definitionId, final int definitionVersion) {
    return definitions.automationTopology(definitionId, definitionVersion);
  }

  @Override
  public RuntimeForm taskForm(final String taskId) {
    return runtimeForms.taskForm(taskId);
  }

  @Override
  public PageResult<TaskSummary> pendingTasks(
      final String keyword, final int page, final int size) {
    return instanceViews.pendingTasks(keyword, page, size);
  }

  @Override
  public PageResult<TaskSummary> completedTasks(
      final String keyword, final int page, final int size) {
    return instanceViews.completedTasks(keyword, page, size);
  }

  @Override
  @Transactional
  public TaskSummary claim(final String taskId) {
    requireAuthority(WorkflowResourceCodes.TASKS_CLAIM);
    final String tenant = tenantId();
    final String user = userId();
    final List<String> groups = roles();
    WorkflowInstanceEntity instance =
        engineSync.requireLockedInstance(
            engineSync.requireTask(taskId, tenant).getProcessInstanceId());
    requireRunning(instance);
    Task task = engineSync.requireTask(taskId, tenant);
    if (hasText(task.getAssignee()) && !user.equals(task.getAssignee())) {
      throw forbidden("该任务已由其他用户办理");
    }
    if (!hasText(task.getAssignee()) && !engineSync.isCandidate(taskId, user, groups)) {
      throw forbidden("当前用户不在任务候选范围内");
    }
    if (!hasText(task.getAssignee())) {
      taskService.claim(taskId, user);
      task = engineSync.requireTask(taskId, tenant);
      engineSync.recordAction(instance, task, "CLAIMED", null);
    }
    return instanceViews.taskSummary(task, instance, user, groups);
  }

  @Override
  @Transactional
  public ProcessInstanceSummary complete(final String taskId, final CompleteTaskCommand command) {
    requireAuthority(WorkflowResourceCodes.TASKS_COMPLETE);
    return operations.execute(
        tenantId(),
        userId(),
        "COMPLETE",
        taskId,
        command == null ? null : command.idempotencyKey(),
        command,
        () -> engineSync.lockTaskInstance(taskId),
        () -> completeInternal(taskId, command));
  }

  private ProcessInstanceSummary completeInternal(
      final String taskId, final CompleteTaskCommand command) {
    final String tenant = tenantId();
    final String user = userId();
    final List<String> groups = roles();
    WorkflowInstanceEntity instance =
        engineSync.requireLockedInstance(
            engineSync.requireTask(taskId, tenant).getProcessInstanceId());
    requireRunning(instance);
    Task task = engineSync.claimForDecision(taskId, tenant, user, groups);
    final String comment = command == null ? null : optional(command.comment(), 2000, "办理意见");
    if (comment != null) {
      var recorded = taskService.addComment(taskId, task.getProcessInstanceId(), comment);
      recorded.setUserId(user);
      taskService.saveComment(recorded);
    }
    try {
      WorkflowDefinitionVersionEntity version =
          definitions.requireVersion(
              definitions.requireDefinition(instance.getDefinitionId(), false),
              instance.getDefinitionVersion());
      WorkflowFormContract contract = formContracts.read(version.getFormContract());
      Map<String, Object> variables =
          formContracts.submission(
              contract,
              engineSync.safeVariables(command == null ? null : command.variables()),
              runtimeService.getVariables(instance.getProcessInstanceId()),
              "task");
      if (contract.startBinding() != null) {
        var provider = formProviders.get(contract.startBinding().provider());
        if (provider == null) {
          throw conflict("此流程绑定的表单提供方尚未接入");
        }
        if (provider.protectsMappedVariables()) {
          formContracts.protectMappedVariables(
              contract, variables, runtimeService.getVariables(instance.getProcessInstanceId()));
        }
      }
      engineSync.validateDirectoryVariables(contract, variables, tenant);
      var taskBinding = contract.taskBindings().get(task.getTaskDefinitionKey());
      if (taskBinding == null
          && contract.startBinding() != null
          && formProviders.get(contract.startBinding().provider()).protectsMappedVariables()) {
        taskBinding = contract.startBinding();
      }
      engineSync.validateExternalForm(
          taskBinding,
          "task",
          task.getTaskDefinitionKey(),
          variables,
          new WorkflowFormContext(
              tenantId(),
              userId(),
              instance.getDefinitionId(),
              instance.getDefinitionVersion(),
              instance.getProcessInstanceId(),
              instance.getBusinessKey(),
              engineSync.formAuthority()));
      if (task.getDelegationState() == DelegationState.PENDING) {
        String originalOwner = task.getOwner();
        taskService.resolveTask(taskId, formContracts.engineVariables(contract, variables));
        engineSync.recordAction(instance, task, "DELEGATE_RESOLVED", comment);
        if (hasText(originalOwner) && !originalOwner.equals(user)) {
          engineSync.enqueueNotification(
              tenant,
              "task:" + taskId + ":delegation-resolved:" + UUID.randomUUID(),
              originalOwner,
              "委派任务已处理，请继续审批",
              instance.getTitle() + " · " + task.getName() + (comment == null ? "" : " · " + comment),
              WorkflowLinks.task(instance.getProcessInstanceId(), taskId));
        }
        return instanceViews.instanceSummary(instance);
      }
      var approval =
          submissions == null
              ? null
              : submissions.beforeApproval(runtimeService, instance, task, version.getBpmnXml());
      taskService.complete(taskId, user, formContracts.engineVariables(contract, variables));
      engineSync.recordAction(instance, task, "APPROVED", comment);
      if (submissions != null) {
        submissions.nodeApproved(runtimeService, instance, approval);
      }
    } catch (FlowableException exception) {
      throw new WorkflowException(Code.ENGINE_FAILURE, "任务提交失败", exception);
    }
    ProcessInstance running =
        runtimeService
            .createProcessInstanceQuery()
            .processInstanceId(instance.getProcessInstanceId())
            .singleResult();
    if (running == null) {
      instance.setStatus("COMPLETED");
      instance.setEndedAt(Instant.now());
      engineSync.publishTerminal(instance);
      engineSync.enqueueInstanceCompleted(instance);
    } else {
      engineSync.enqueueTaskNotifications(instance);
    }
    return instanceViews.instanceSummary(instance);
  }

  @Override
  @Transactional
  public ProcessInstanceSummary reject(final String taskId, final String reason) {
    return reject(taskId, reason, null);
  }

  @Override
  @Transactional
  public ProcessInstanceSummary reject(
      final String taskId, final String reason, final String idempotencyKey) {
    requireAuthority(WorkflowResourceCodes.TASKS_COMPLETE);
    return operations.execute(
        tenantId(),
        userId(),
        "REJECT",
        taskId,
        idempotencyKey,
        Collections.singletonMap("reason", reason),
        () -> engineSync.lockTaskInstance(taskId),
        () -> rejectInternal(taskId, reason));
  }

  private ProcessInstanceSummary rejectInternal(final String taskId, final String reason) {
    requireAuthority(WorkflowResourceCodes.TASKS_COMPLETE);
    final String normalizedReason = required(reason, "请填写驳回原因", 500);
    final String tenant = tenantId();
    WorkflowInstanceEntity instance =
        engineSync.requireLockedInstance(
            engineSync.requireTask(taskId, tenant).getProcessInstanceId());
    requireRunning(instance);
    Task task = engineSync.claimForDecision(taskId, tenant, userId(), roles());
    if (task.getDelegationState() == DelegationState.PENDING) {
      throw conflict("委派中的任务请提交处理意见退回原办理人，不能直接驳回终止流程");
    }
    var comment = taskService.addComment(taskId, instance.getProcessInstanceId(), normalizedReason);
    comment.setUserId(userId());
    taskService.saveComment(comment);
    return terminate(instance, "REJECTED", normalizedReason, task);
  }

  @Override
  @Transactional
  public ProcessInstanceSummary withdraw(final String processInstanceId, final String reason) {
    return withdraw(processInstanceId, reason, null);
  }

  @Override
  @Transactional
  public ProcessInstanceSummary withdraw(
      final String processInstanceId, final String reason, final String idempotencyKey) {
    if (!WorkflowAccess.canViewPersonalMatters()) {
      requireAuthority(WorkflowResourceCodes.INSTANCES_PARTICIPATE);
    }
    return operations.execute(
        tenantId(),
        userId(),
        "WITHDRAW",
        processInstanceId,
        idempotencyKey,
        Collections.singletonMap("reason", reason),
        () -> engineSync.requireLockedInstance(processInstanceId),
        () -> withdrawInternal(processInstanceId, reason));
  }

  private ProcessInstanceSummary withdrawInternal(
      final String processInstanceId, final String reason) {
    if (!WorkflowAccess.canViewPersonalMatters()) {
      requireAuthority(WorkflowResourceCodes.INSTANCES_PARTICIPATE);
    }
    WorkflowInstanceEntity instance = engineSync.requireLockedInstance(processInstanceId);
    if (!userId().equals(instance.getStarterId())) {
      throw forbidden("仅流程发起人可以撤回流程");
    }
    return terminate(instance, "WITHDRAWN", required(reason, "请填写撤回原因", 500), null);
  }

  @Override
  public PageResult<ProcessInstanceSummary> startedInstances(
      final String keyword, final int page, final int size) {
    return instanceViews.startedInstances(keyword, page, size);
  }

  @Override
  public PageResult<ProcessInstanceSummary> copiedInstances(
      final String keyword, final int page, final int size) {
    return instanceViews.copiedInstances(keyword, page, size);
  }

  @Override
  public PageResult<ProcessInstanceSummary> instances(
      final String keyword, final String status, final int page, final int size) {
    return instanceViews.instances(keyword, status, page, size);
  }

  @Override
  public InstanceDiagram diagram(final String processInstanceId) {
    return instanceViews.diagram(processInstanceId);
  }

  @Override
  public WorkflowProgress progress(final String processInstanceId) {
    return instanceViews.progress(processInstanceId);
  }

  @Override
  public PageResult<NodeExecution> nodeHistory(
      final String processInstanceId,
      final String activityId,
      final int page,
      final int size,
      final boolean activeOnly) {
    return instanceViews.nodeHistory(processInstanceId, activityId, page, size, activeOnly);
  }

  @Override
  public WorkflowAuditTrail auditTrail(
      final String processInstanceId, final int page, final int size) {
    return instanceViews.auditTrail(processInstanceId, page, size);
  }

  @Override
  @Transactional
  public ProcessInstanceSummary cancel(final String processInstanceId, final String reason) {
    return cancel(processInstanceId, reason, null);
  }

  @Override
  @Transactional
  public ProcessInstanceSummary cancel(
      final String processInstanceId, final String reason, final String idempotencyKey) {
    requireAuthority(WorkflowResourceCodes.INSTANCES_CANCEL);
    return operations.execute(
        tenantId(),
        userId(),
        "CANCEL",
        processInstanceId,
        idempotencyKey,
        Collections.singletonMap("reason", reason),
        () -> engineSync.requireLockedInstance(processInstanceId),
        () -> cancelInternal(processInstanceId, reason));
  }

  private ProcessInstanceSummary cancelInternal(
      final String processInstanceId, final String reason) {
    requireAuthority(WorkflowResourceCodes.INSTANCES_CANCEL);
    WorkflowInstanceEntity instance = engineSync.requireLockedInstance(processInstanceId);
    if (!allowed(WorkflowResourceCodes.INSTANCES_VIEW)
        && !userId().equals(instance.getStarterId())) {
      throw forbidden("仅流程发起人或流程管理员可以终止实例");
    }
    return terminate(instance, "CANCELED", required(reason, "请填写取消原因", 500), null);
  }

  private ProcessInstanceSummary terminate(
      final WorkflowInstanceEntity instance,
      final String outcome,
      final String reason,
      final Task decisionTask) {
    requireRunning(instance);
    ProcessInstance running =
        runtimeService
            .createProcessInstanceQuery()
            .processInstanceId(instance.getProcessInstanceId())
            .processInstanceTenantId(instance.getTenantId())
            .singleResult();
    if (running == null) {
      throw conflict("流程已经结束，请刷新后查看处理结果");
    }
    runtimeService.deleteProcessInstance(
        instance.getProcessInstanceId(), "simplepoint:" + outcome);
    instance.setStatus(outcome);
    instance.setCancelReason(reason);
    instance.setEndedAt(Instant.now());
    engineSync.publishTerminal(instance);
    engineSync.recordAction(instance, decisionTask, outcome, reason);
    String title =
        switch (outcome) {
          case "REJECTED" -> "流程事项已驳回";
          case "WITHDRAWN" -> "流程事项已撤回";
          default -> "流程事项已取消";
        };
    engineSync.enqueueNotification(
        instance.getTenantId(),
        "instance:"
            + instance.getProcessInstanceId()
            + ":"
            + outcome
            + ":"
            + instance.getStarterId(),
        instance.getStarterId(),
        title,
        instance.getTitle() + " · " + reason,
        WorkflowLinks.matter(instance.getProcessInstanceId()));
    return instanceViews.instanceSummary(instance);
  }

  @Override
  @Transactional
  public TaskSummary transfer(final String taskId, final TransferTaskCommand command) {
    return collaboration.transfer(taskId, command);
  }

  @Override
  @Transactional
  public TaskSummary delegate(final String taskId, final DelegateTaskCommand command) {
    return collaboration.delegate(taskId, command);
  }

  @Override
  @Transactional
  public ProcessInstanceSummary addCc(final String processInstanceId, final AddCcCommand command) {
    return collaboration.addCc(processInstanceId, command);
  }

  @Override
  @Transactional
  public RemindResult remind(
      final String processInstanceId, final RemindInstanceCommand command) {
    return collaboration.remind(processInstanceId, command);
  }

  @Override
  public PageResult<DelegationView> delegations(
      final boolean includeAll, final int page, final int size) {
    return collaboration.delegations(includeAll, page, size);
  }

  @Override
  @Transactional
  public DelegationView createDelegation(final SaveDelegationCommand command) {
    return collaboration.createDelegation(command);
  }

  @Override
  @Transactional
  public DelegationView updateDelegation(
      final String delegationId, final SaveDelegationCommand command) {
    return collaboration.updateDelegation(delegationId, command);
  }

  @Override
  @Transactional
  public void deleteDelegation(final String delegationId) {
    collaboration.deleteDelegation(delegationId);
  }

  /** Native-job pre-commit boundary; does not acquire any platform lock or create a message. */
  public void validateEngineAssignments(final String processInstanceId) {
    engineSync.validateEngineAssignments(processInstanceId);
  }

  /**
   * Internal queue consumer; derives tenant ownership from persisted data, never a request context.
   */
  @Transactional
  public void synchronizeEngineState(final String processInstanceId) {
    engineSync.synchronizeEngineState(processInstanceId);
  }
}
