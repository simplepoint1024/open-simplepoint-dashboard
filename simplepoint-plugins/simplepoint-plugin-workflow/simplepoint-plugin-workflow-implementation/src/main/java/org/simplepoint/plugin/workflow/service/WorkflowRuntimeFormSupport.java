package org.simplepoint.plugin.workflow.service;

import static org.simplepoint.plugin.workflow.service.WorkflowAccess.requireAuthority;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.roles;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.tenantId;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.userId;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.conflict;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.forbidden;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.hasText;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.requireRuntimeView;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.task.api.Task;
import org.simplepoint.plugin.workflow.api.WorkflowException;
import org.simplepoint.plugin.workflow.api.WorkflowException.Code;
import org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes;
import org.simplepoint.plugin.workflow.api.model.WorkflowFormContract;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.RuntimeForm;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.StartProcessCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowResubmission;
import org.simplepoint.plugin.workflow.entity.WorkflowDefinitionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowDefinitionVersionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowHistoryRemovalEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceEntity;

/**
 * Runtime form preparation, start-form preflight validation, task-form authorization, and
 * resubmission eligibility/hydration helpers owned by {@link WorkflowCenterServiceImpl}.
 */
final class WorkflowRuntimeFormSupport {

  private final EntityManager entityManager;
  private final RepositoryService repositoryService;
  private final RuntimeService runtimeService;
  private final HistoryService historyService;
  private final WorkflowFormContracts formContracts;
  private final WorkflowEngineSyncSupport engineSync;
  private final WorkflowDefinitionLifecycleSupport definitions;
  private final WorkflowInstanceViewSupport instanceViews;

  WorkflowRuntimeFormSupport(
      final EntityManager entityManager,
      final RepositoryService repositoryService,
      final RuntimeService runtimeService,
      final HistoryService historyService,
      final WorkflowFormContracts formContracts,
      final WorkflowEngineSyncSupport engineSync,
      final WorkflowDefinitionLifecycleSupport definitions,
      final WorkflowInstanceViewSupport instanceViews) {
    this.entityManager = entityManager;
    this.repositoryService = repositoryService;
    this.runtimeService = runtimeService;
    this.historyService = historyService;
    this.formContracts = formContracts;
    this.engineSync = engineSync;
    this.definitions = definitions;
    this.instanceViews = instanceViews;
  }

  RuntimeForm startForm(final String definitionId, final Integer requestedVersion) {
    requireAuthority(WorkflowResourceCodes.INSTANCES_START);
    WorkflowDefinitionEntity definition = definitions.requireDefinition(definitionId, false);
    WorkflowDefinitionVersionEntity version =
        definitions.requireVersion(
            definition,
            requestedVersion == null ? definition.getLatestVersion() : requestedVersion);
    definitions.requireExecutableVersion(version);
    WorkflowFormContract contract = formContracts.read(version.getFormContract());
    return engineSync.runtimeForm(
        version.getVersion(),
        contract,
        contract.startBinding(),
        Map.of(),
        "start",
        definitionId,
        null,
        null);
  }

  RuntimeForm validateStartForm(
      final String definitionId,
      final int version,
      final Map<String, Object> variables,
      final List<String> ccUserIds) {
    requireRuntimeView();
    RuntimeForm form = startForm(definitionId, version);
    var validated =
        formContracts.submission(
            form.formContract(), engineSync.safeVariables(variables), Map.of(), "start");
    engineSync.validateDirectoryVariables(form.formContract(), validated, tenantId());
    engineSync.copiedUsers(
        new StartProcessCommand(version, null, null, Map.of(), ccUserIds), tenantId(), userId());
    return new RuntimeForm(
        form.definitionVersion(), form.formContract(), form.binding(), validated);
  }

  RuntimeForm taskForm(final String taskId) {
    requireAuthority(WorkflowResourceCodes.TASKS_COMPLETE);
    Task task = engineSync.requireTask(taskId, tenantId());
    if (hasText(task.getAssignee())
        ? !userId().equals(task.getAssignee())
        : !engineSync.isCandidate(taskId, userId(), roles())) {
      throw forbidden("仅当前办理人或候选人可以读取任务表单");
    }
    WorkflowInstanceEntity instance = engineSync.requireInstance(task.getProcessInstanceId());
    WorkflowDefinitionVersionEntity version =
        definitions.requireVersion(
            definitions.requireDefinition(instance.getDefinitionId(), false),
            instance.getDefinitionVersion());
    WorkflowFormContract contract = formContracts.read(version.getFormContract());
    return engineSync.runtimeForm(
        version.getVersion(),
        contract,
        contract.taskBindings().get(task.getTaskDefinitionKey()),
        runtimeService.getVariables(instance.getProcessInstanceId()),
        "task",
        instance.getDefinitionId(),
        instance.getProcessInstanceId(),
        instance.getBusinessKey());
  }

  WorkflowResubmission resubmissionForm(final String processInstanceId) {
    WorkflowInstanceEntity source = engineSync.requireInstance(processInstanceId);
    WorkflowDefinitionVersionEntity version = requireResubmission(source);
    WorkflowFormContract contract = formContracts.read(version.getFormContract());
    HistoricProcessInstance history =
        historyService
            .createHistoricProcessInstanceQuery()
            .processInstanceId(source.getProcessInstanceId())
            .processInstanceTenantId(source.getTenantId())
            .includeProcessVariables()
            .singleResult();
    if (history == null || history.getEndTime() == null) {
      throw conflict("原流程历史尚不可用，请刷新后重试");
    }
    RuntimeForm form =
        engineSync.runtimeForm(
            version.getVersion(),
            contract,
            contract.startBinding(),
            history.getProcessVariables() == null ? Map.of() : history.getProcessVariables(),
            "start",
            source.getDefinitionId(),
            source.getProcessInstanceId(),
            source.getBusinessKey());
    List<String> watchers =
        entityManager
            .createQuery(
                "select w.userId from WorkflowInstanceWatcherEntity w where w.tenantId = :tenant"
                    + " and w.processInstanceId = :instance order by w.userId",
                String.class)
            .setParameter("tenant", source.getTenantId())
            .setParameter("instance", source.getProcessInstanceId())
            .setMaxResults(50)
            .getResultList();
    return new WorkflowResubmission(
        instanceViews.matter(source.getProcessInstanceId()), form, watchers);
  }

  WorkflowDefinitionVersionEntity requireResubmission(final WorkflowInstanceEntity source) {
    requireAuthority(WorkflowResourceCodes.INSTANCES_START);
    if (!WorkflowAccess.canViewPersonalMatters() || !userId().equals(source.getStarterId())) {
      throw forbidden("只有原发起人可以修改并重新发起事项");
    }
    if (entityManager.find(WorkflowHistoryRemovalEntity.class, source.getProcessInstanceId())
        != null) {
      throw new WorkflowException(Code.HISTORY_REMOVAL_BLOCKED, "History removal is in progress");
    }
    String state = instanceViews.effectiveInstanceSummary(source).status();
    if (!Set.of("REJECTED", "WITHDRAWN", "CANCELED").contains(state)) {
      throw conflict("只有驳回、撤回或取消的事项可以重新发起");
    }
    if (historyService
            .createHistoricProcessInstanceQuery()
            .processInstanceId(source.getProcessInstanceId())
            .processInstanceTenantId(source.getTenantId())
            .finished()
            .count()
        != 1) {
      throw conflict("原流程尚未结束，不能重新发起");
    }
    List<String> successors =
        entityManager
            .createQuery(
                "select i.processInstanceId from WorkflowInstanceEntity i where i.tenantId ="
                    + " :tenant and i.previousInstanceId = :source",
                String.class)
            .setParameter("tenant", source.getTenantId())
            .setParameter("source", source.getProcessInstanceId())
            .setMaxResults(1)
            .getResultList();
    if (!successors.isEmpty()) {
      throw conflict("该事项已经重新发起，请查看关联的新事项");
    }
    WorkflowDefinitionVersionEntity version =
        definitions.requireVersion(
            definitions.requireDefinition(source.getDefinitionId(), false),
            source.getDefinitionVersion());
    definitions.requireExecutableVersion(version);
    if (repositoryService
            .createProcessDefinitionQuery()
            .processDefinitionId(version.getFlowableProcessDefinitionId())
            .active()
            .count()
        != 1) {
      throw conflict("原流程版本当前不可用，不能重新发起");
    }
    return version;
  }
}
