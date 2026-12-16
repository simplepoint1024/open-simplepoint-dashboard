package org.simplepoint.plugin.workflow.service;

import static org.simplepoint.plugin.workflow.service.WorkflowAccess.requireAuthority;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.roles;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.tenantId;
import static org.simplepoint.plugin.workflow.service.WorkflowAccess.userId;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.escapeLike;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.hasText;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.instant;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.invalid;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.notFound;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.requireRuntimeView;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.value;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.flowable.common.engine.api.FlowableObjectNotFoundException;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricActivityInstance;
import org.flowable.task.api.Task;
import org.flowable.task.api.history.HistoricTaskInstance;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes;
import org.simplepoint.plugin.workflow.api.model.WorkflowAuditTrail;
import org.simplepoint.plugin.workflow.api.model.WorkflowMatter;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.ActivityState;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.InstanceDiagram;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.PageResult;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.ProcessInstanceSummary;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.TaskSummary;
import org.simplepoint.plugin.workflow.api.model.WorkflowProgress;
import org.simplepoint.plugin.workflow.api.model.WorkflowProgress.NodeExecution;
import org.simplepoint.plugin.workflow.entity.WorkflowDefinitionVersionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceEntity;
import org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.PageBounds;
import org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.Search;

/**
 * Instance/task summaries, diagram highlighting, progress, node history, and audit trail mapping
 * helpers owned by {@link WorkflowCenterServiceImpl}.
 */
final class WorkflowInstanceViewSupport {

  private final EntityManager entityManager;
  private final RuntimeService runtimeService;
  private final TaskService taskService;
  private final HistoryService historyService;
  private final WorkflowRuntimeDetails runtimeDetails;
  private final WorkflowEngineSyncSupport engineSync;

  WorkflowInstanceViewSupport(
      final EntityManager entityManager,
      final RuntimeService runtimeService,
      final TaskService taskService,
      final HistoryService historyService,
      final AuditIdentityDirectory auditIdentities,
      final WorkflowEngineSyncSupport engineSync) {
    this.entityManager = entityManager;
    this.runtimeService = runtimeService;
    this.taskService = taskService;
    this.historyService = historyService;
    this.runtimeDetails = new WorkflowRuntimeDetails(entityManager, historyService, auditIdentities);
    this.engineSync = engineSync;
  }

  PageResult<TaskSummary> pendingTasks(final String keyword, final int page, final int size) {
    final String tenant = tenantId();
    final String user = userId();
    final PageBounds bounds = PageBounds.of(page, size);
    final List<String> groups = roles();
    var query =
        taskService
            .createTaskQuery()
            .taskTenantId(tenant)
            .active()
            .or()
            .taskAssignee(user)
            .taskCandidateUser(user);
    if (!groups.isEmpty()) {
      query.taskCandidateGroupIn(groups);
    }
    query.endOr();
    if (hasText(keyword)) {
      query.taskNameLikeIgnoreCase("%" + escapeLike(keyword.trim()) + "%");
    }
    long total = query.count();
    List<Task> tasks =
        query.orderByTaskCreateTime().desc().listPage(bounds.offset(), bounds.size());
    Map<String, WorkflowInstanceEntity> instances =
        engineSync.instancesByIds(tasks.stream().map(Task::getProcessInstanceId).toList());
    return new PageResult<>(
        tasks.stream()
            .map(
                task -> taskSummary(task, instances.get(task.getProcessInstanceId()), user, groups))
            .toList(),
        bounds.page(),
        bounds.size(),
        total);
  }

  PageResult<TaskSummary> completedTasks(final String keyword, final int page, final int size) {
    final String tenant = tenantId();
    String user = userId();
    final PageBounds bounds = PageBounds.of(page, size);
    var query =
        historyService
            .createHistoricTaskInstanceQuery()
            .taskTenantId(tenant)
            .taskAssignee(user)
            .finished();
    if (hasText(keyword)) {
      query.taskNameLikeIgnoreCase("%" + escapeLike(keyword.trim()) + "%");
    }
    long total = query.count();
    List<HistoricTaskInstance> tasks =
        query.orderByHistoricTaskInstanceEndTime().desc().listPage(bounds.offset(), bounds.size());
    Map<String, WorkflowInstanceEntity> instances =
        engineSync.instancesByIds(
            tasks.stream().map(HistoricTaskInstance::getProcessInstanceId).toList());
    return new PageResult<>(
        tasks.stream()
            .map(task -> taskSummary(task, instances.get(task.getProcessInstanceId())))
            .toList(),
        bounds.page(),
        bounds.size(),
        total);
  }

  PageResult<ProcessInstanceSummary> startedInstances(
      final String keyword, final int page, final int size) {
    requireAuthority(WorkflowResourceCodes.INSTANCES_STARTED_VIEW);
    return instancePage(keyword, null, userId(), page, size);
  }

  PageResult<ProcessInstanceSummary> copiedInstances(
      final String keyword, final int page, final int size) {
    requireAuthority(WorkflowResourceCodes.INSTANCES_STARTED_VIEW);
    final String tenant = tenantId();
    final String user = userId();
    final PageBounds bounds = PageBounds.of(page, size);
    Search search = Search.of(keyword);
    String where =
        "w.tenantId = :tenant and w.userId = :user"
            + " and w.processInstanceId = i.processInstanceId"
            + " and (:search = '' or lower(i.title) like :pattern escape '!'"
            + " or lower(i.definitionName) like :pattern escape '!'"
            + " or lower(coalesce(i.businessKey, '')) like :pattern escape '!')";
    List<WorkflowInstanceEntity> rows =
        entityManager
            .createQuery(
                "select i from WorkflowInstanceEntity i, WorkflowInstanceWatcherEntity w where "
                    + where
                    + " order by i.startedAt desc, i.processInstanceId desc",
                WorkflowInstanceEntity.class)
            .setParameter("tenant", tenant)
            .setParameter("user", user)
            .setParameter("search", search.value())
            .setParameter("pattern", search.pattern())
            .setFirstResult(bounds.offset())
            .setMaxResults(bounds.size())
            .getResultList();
    long total =
        entityManager
            .createQuery(
                "select count(i) from WorkflowInstanceEntity i, WorkflowInstanceWatcherEntity w"
                    + " where "
                    + where,
                Long.class)
            .setParameter("tenant", tenant)
            .setParameter("user", user)
            .setParameter("search", search.value())
            .setParameter("pattern", search.pattern())
            .getSingleResult();
    return new PageResult<>(
        rows.stream().map(this::instanceSummary).toList(), bounds.page(), bounds.size(), total);
  }

  PageResult<ProcessInstanceSummary> instances(
      final String keyword, final String status, final int page, final int size) {
    requireAuthority(WorkflowResourceCodes.INSTANCES_VIEW);
    return instancePage(keyword, status, null, page, size);
  }

  InstanceDiagram diagram(final String processInstanceId) {
    WorkflowInstanceEntity instance = engineSync.requireInstance(processInstanceId);
    engineSync.requireInstanceVisibility(instance);
    WorkflowDefinitionVersionEntity version =
        entityManager.find(
            WorkflowDefinitionVersionEntity.class, instance.getDefinitionVersionId());
    if (version == null || !instance.getTenantId().equals(version.getTenantId())) {
      throw notFound("流程版本不存在");
    }
    ProcessInstanceSummary effective = effectiveInstanceSummary(instance);
    List<String> activeIds = List.of();
    if ("RUNNING".equals(effective.status())) {
      try {
        activeIds = runtimeService.getActiveActivityIds(processInstanceId);
      } catch (FlowableObjectNotFoundException endedWhileReading) {
        // An asynchronous engine completion can commit between the historic and runtime reads.
        effective = effectiveInstanceSummary(instance);
      }
    }
    final String effectiveStatus = effective.status();
    final Set<String> activeSet = Set.copyOf(activeIds);
    var activityQuery =
        historyService
            .createHistoricActivityInstanceQuery()
            .processInstanceId(processInstanceId)
            .tenantIdIn(List.of(instance.getTenantId()))
            .orderByHistoricActivityInstanceStartTime()
            .desc()
            .orderByHistoricActivityInstanceId()
            .desc();
    long totalActivities = activityQuery.count();
    // Canvas is a bounded snapshot; selecting a node pages its complete execution timeline.
    List<HistoricActivityInstance> history = activityQuery.listPage(0, 500).reversed();
    List<ActivityState> activities =
        history.stream()
            .map(
                activity ->
                    new ActivityState(
                        activity.getActivityId(),
                        activity.getActivityName(),
                        activity.getActivityType(),
                        activityStatus(activity, activeSet, effectiveStatus),
                        instant(activity.getStartTime()),
                        instant(activity.getEndTime()),
                        activity.getAssignee(),
                        activity.getId(),
                        activity.getTaskId()))
            .toList();
    return new InstanceDiagram(
        effective,
        version.getBpmnXml(),
        activities,
        activeIds,
        totalActivities,
        totalActivities > 500);
  }

  WorkflowProgress progress(final String processInstanceId) {
    requireRuntimeView();
    var diagram = diagram(processInstanceId); // Includes tenant and participant authorization.
    return new WorkflowProgress(runtimeDetails.matter(processInstanceId), diagram);
  }

  PageResult<NodeExecution> nodeHistory(
      final String processInstanceId,
      final String activityId,
      final int page,
      final int size,
      final boolean activeOnly) {
    requireRuntimeView();
    var instance = engineSync.requireInstance(processInstanceId);
    engineSync.requireInstanceVisibility(instance);
    return runtimeDetails.node(instance, activityId, page, size, activeOnly);
  }

  WorkflowAuditTrail auditTrail(final String processInstanceId, final int page, final int size) {
    requireRuntimeView();
    var instance = engineSync.requireInstance(processInstanceId);
    engineSync.requireInstanceVisibility(instance);
    return runtimeDetails.audit(instance, page, size);
  }

  WorkflowMatter matter(final String processInstanceId) {
    return runtimeDetails.matter(processInstanceId);
  }

  ProcessInstanceSummary instanceSummary(final WorkflowInstanceEntity instance) {
    return new ProcessInstanceSummary(
        instance.getProcessInstanceId(),
        instance.getDefinitionId(),
        instance.getDefinitionKey(),
        instance.getDefinitionName(),
        instance.getDefinitionVersion(),
        instance.getBusinessKey(),
        instance.getTitle(),
        instance.getStarterId(),
        instance.getStatus(),
        instance.getStartedAt(),
        instance.getEndedAt());
  }

  ProcessInstanceSummary effectiveInstanceSummary(final WorkflowInstanceEntity instance) {
    if (!"RUNNING".equals(instance.getStatus())) {
      return instanceSummary(instance);
    }
    var historic =
        historyService
            .createHistoricProcessInstanceQuery()
            .processInstanceId(instance.getProcessInstanceId())
            .processInstanceTenantId(instance.getTenantId())
            .singleResult();
    if (historic == null || historic.getEndTime() == null) {
      return instanceSummary(instance);
    }
    return new ProcessInstanceSummary(
        instance.getProcessInstanceId(),
        instance.getDefinitionId(),
        instance.getDefinitionKey(),
        instance.getDefinitionName(),
        instance.getDefinitionVersion(),
        instance.getBusinessKey(),
        instance.getTitle(),
        instance.getStarterId(),
        hasText(historic.getDeleteReason()) ? "CANCELED" : "COMPLETED",
        instance.getStartedAt(),
        instant(historic.getEndTime()));
  }

  TaskSummary taskSummary(
      final Task task,
      final WorkflowInstanceEntity instance,
      final String user,
      final List<String> groups) {
    boolean assigned = user.equals(task.getAssignee());
    boolean claimable =
        !hasText(task.getAssignee()) && engineSync.isCandidate(task.getId(), user, groups);
    return new TaskSummary(
        task.getId(),
        task.getProcessInstanceId(),
        value(instance, WorkflowInstanceEntity::getDefinitionKey),
        value(instance, WorkflowInstanceEntity::getDefinitionName),
        task.getName(),
        task.getTaskDefinitionKey(),
        task.getAssignee(),
        task.getOwner(),
        instant(task.getCreateTime()),
        instant(task.getDueDate()),
        null,
        task.getPriority(),
        claimable,
        assigned || claimable,
        value(instance, WorkflowInstanceEntity::getBusinessKey),
        value(instance, WorkflowInstanceEntity::getTitle),
        task.getDelegationState() == null ? null : task.getDelegationState().name());
  }

  static TaskSummary taskSummary(
      final HistoricTaskInstance task, final WorkflowInstanceEntity instance) {
    return new TaskSummary(
        task.getId(),
        task.getProcessInstanceId(),
        value(instance, WorkflowInstanceEntity::getDefinitionKey),
        value(instance, WorkflowInstanceEntity::getDefinitionName),
        task.getName(),
        task.getTaskDefinitionKey(),
        task.getAssignee(),
        task.getOwner(),
        instant(task.getCreateTime()),
        instant(task.getDueDate()),
        instant(task.getEndTime()),
        task.getPriority(),
        false,
        false,
        value(instance, WorkflowInstanceEntity::getBusinessKey),
        value(instance, WorkflowInstanceEntity::getTitle),
        null);
  }

  private PageResult<ProcessInstanceSummary> instancePage(
      final String keyword,
      final String requestedStatus,
      final String starter,
      final int page,
      final int size) {
    final String tenant = tenantId();
    final PageBounds bounds = PageBounds.of(page, size);
    Search search = Search.of(keyword);
    String status = normalizeStatus(requestedStatus);
    String where =
        "i.tenantId = :tenant and (:starter is null or i.starterId = :starter)"
            + " and (:status is null or i.status = :status)"
            + " and (:search = '' or lower(i.title) like :pattern escape '!'"
            + " or lower(i.definitionName) like :pattern escape '!'"
            + " or lower(coalesce(i.businessKey, '')) like :pattern escape '!')";
    var query =
        entityManager.createQuery(
            "select i from WorkflowInstanceEntity i where "
                + where
                + " order by i.startedAt desc, i.processInstanceId desc",
            WorkflowInstanceEntity.class);
    bindInstanceQuery(query, tenant, starter, status, search);
    List<WorkflowInstanceEntity> rows =
        query.setFirstResult(bounds.offset()).setMaxResults(bounds.size()).getResultList();
    var countQuery =
        entityManager.createQuery(
            "select count(i) from WorkflowInstanceEntity i where " + where, Long.class);
    bindInstanceQuery(countQuery, tenant, starter, status, search);
    return new PageResult<>(
        rows.stream().map(this::instanceSummary).toList(),
        bounds.page(),
        bounds.size(),
        countQuery.getSingleResult());
  }

  private static void bindInstanceQuery(
      final Query query,
      final String tenant,
      final String starter,
      final String status,
      final Search search) {
    query
        .setParameter("tenant", tenant)
        .setParameter("starter", starter)
        .setParameter("status", status)
        .setParameter("search", search.value())
        .setParameter("pattern", search.pattern());
  }

  private static String normalizeStatus(final String value) {
    if (!hasText(value)) {
      return null;
    }
    String status = value.trim().toUpperCase(Locale.ROOT);
    if (!Set.of("RUNNING", "COMPLETED", "CANCELED").contains(status)) {
      throw invalid("不支持的流程状态");
    }
    return status;
  }

  private static String activityStatus(
      final HistoricActivityInstance activity,
      final Set<String> activeIds,
      final String instanceStatus) {
    if (hasText(activity.getDeleteReason())) {
      if (!activity.getDeleteReason().equals("simplepoint:" + instanceStatus)) {
        return "CANCELED";
      }
      return switch (instanceStatus) {
        case "REJECTED", "WITHDRAWN" -> instanceStatus;
        default -> "CANCELED";
      };
    }
    if (activity.getEndTime() != null) {
      return "COMPLETED";
    }
    return activeIds.contains(activity.getActivityId()) ? "ACTIVE" : "CANCELED";
  }
}
