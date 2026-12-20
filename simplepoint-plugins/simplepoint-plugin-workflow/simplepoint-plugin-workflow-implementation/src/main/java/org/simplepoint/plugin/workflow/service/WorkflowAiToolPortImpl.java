package org.simplepoint.plugin.workflow.service;

import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.conflict;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.escapeLike;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.hasText;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.invalid;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.notFound;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.optional;
import static org.simplepoint.plugin.workflow.service.WorkflowServiceSupport.required;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.flowable.common.engine.api.FlowableException;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.task.api.Task;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.plugin.rbac.tenant.api.service.TenantDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.OrganizationLeadershipVo;
import org.simplepoint.plugin.workflow.api.WorkflowException;
import org.simplepoint.plugin.workflow.api.WorkflowException.Code;
import org.simplepoint.plugin.workflow.api.constants.WorkflowVariableNames;
import org.simplepoint.plugin.workflow.api.model.WorkflowLinks;
import org.simplepoint.plugin.workflow.api.service.WorkflowAiToolPort;
import org.simplepoint.plugin.workflow.entity.WorkflowActionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowDefinitionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowDefinitionVersionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceEntity;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Trusted RPC provider implementing {@link WorkflowAiToolPort} on top of Flowable runtime/task/
 * history services and platform workflow projections with strict tenant isolation.
 */
@Slf4j
@Service
@RemoteProvider
public class WorkflowAiToolPortImpl implements WorkflowAiToolPort {

  private static final int MAX_VARIABLE_BYTES = 128 * 1024;
  private static final int DEFAULT_LIMIT = 20;
  private static final int MAX_LIMIT = 50;

  private final EntityManager entityManager;
  private final RepositoryService repositoryService;
  private final RuntimeService runtimeService;
  private final TaskService taskService;
  private final HistoryService historyService;
  private final ObjectMapper objectMapper;
  private final @Nullable TenantDirectory tenantDirectory;
  private final @Nullable WorkflowContentCallbackHook contentCallbacks;
  private final @Nullable PlatformTransactionManager transactionManager;

  /** Creates the workflow AI tool and business process trigger provider. */
  @Autowired
  public WorkflowAiToolPortImpl(
      final EntityManager entityManager,
      final RepositoryService repositoryService,
      final RuntimeService runtimeService,
      final TaskService taskService,
      final HistoryService historyService,
      final ObjectMapper objectMapper,
      @Autowired(required = false) @Nullable final TenantDirectory tenantDirectory,
      @Autowired(required = false) @Nullable final WorkflowContentCallbackHook contentCallbacks,
      @Autowired(required = false) @Nullable final PlatformTransactionManager transactionManager) {
    this.entityManager = entityManager;
    this.repositoryService = repositoryService;
    this.runtimeService = runtimeService;
    this.taskService = taskService;
    this.historyService = historyService;
    this.objectMapper = objectMapper == null ? new ObjectMapper() : objectMapper;
    this.tenantDirectory = tenantDirectory;
    this.contentCallbacks = contentCallbacks;
    this.transactionManager = transactionManager;
  }

  @Override
  public List<Map<String, Object>> listStartableDefinitions(
      final @Nullable String tenantId,
      final @Nullable String userId,
      final @Nullable String keyword,
      final int limit) {
    String tenant = required(tenantId, "租户标识不能为空", 64);
    int safeLimit = clampLimit(limit);
    String trimmedKeyword = hasText(keyword) ? keyword.trim() : "";
    String pattern =
        trimmedKeyword.isEmpty()
            ? ""
            : "%" + escapeLike(trimmedKeyword.toLowerCase(Locale.ROOT)) + "%";
    return inReadTx(
        () -> {
          List<WorkflowDefinitionEntity> rows =
              entityManager
                  .createQuery(
                      "select d from WorkflowDefinitionEntity d"
                          + " where d.tenantId = :tenant and d.status = 'PUBLISHED'"
                          + " and d.latestVersion >= 1"
                          + " and (:search = '' or lower(d.key) like :pattern escape '!'"
                          + " or lower(d.name) like :pattern escape '!'"
                          + " or lower(coalesce(d.category, '')) like :pattern escape '!'"
                          + " or lower(coalesce(d.description, '')) like :pattern escape '!')"
                          + " order by d.updatedAt desc, d.id desc",
                      WorkflowDefinitionEntity.class)
                  .setParameter("tenant", tenant)
                  .setParameter("search", trimmedKeyword)
                  .setParameter("pattern", pattern)
                  .setMaxResults(safeLimit)
                  .getResultList();
          List<Map<String, Object>> result = new ArrayList<>(rows.size());
          for (WorkflowDefinitionEntity def : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", def.getId());
            item.put("definitionKey", def.getKey());
            item.put("key", def.getKey());
            item.put("name", def.getName());
            item.put("category", def.getCategory());
            item.put("description", def.getDescription());
            item.put("latestVersion", def.getLatestVersion());
            item.put("status", def.getStatus());
            item.put("updatedAt", def.getUpdatedAt());
            result.add(item);
          }
          return result;
        });
  }

  @Override
  public List<Map<String, Object>> listMyPendingTasks(
      final @Nullable String tenantId, final @Nullable String userId, final int limit) {
    String tenant = required(tenantId, "租户标识不能为空", 64);
    String user = required(userId, "用户标识不能为空", 64);
    int safeLimit = clampLimit(limit);
    List<String> groups = matchingContextRoles(tenant, user);
    return inReadTx(
        () -> {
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
          List<Task> tasks = query.orderByTaskCreateTime().desc().listPage(0, safeLimit);
          if (tasks == null || tasks.isEmpty()) {
            return List.of();
          }
          Set<String> instanceIds =
              tasks.stream()
                  .map(Task::getProcessInstanceId)
                  .filter(WorkflowServiceSupport::hasText)
                  .collect(Collectors.toCollection(LinkedHashSet::new));
          Map<String, WorkflowInstanceEntity> instances = loadInstances(tenant, instanceIds);
          List<Map<String, Object>> result = new ArrayList<>(tasks.size());
          for (Task task : tasks) {
            WorkflowInstanceEntity instance = instances.get(task.getProcessInstanceId());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("taskId", task.getId());
            item.put("taskName", task.getName());
            item.put("taskDefinitionKey", task.getTaskDefinitionKey());
            item.put("processInstanceId", task.getProcessInstanceId());
            item.put("definitionKey", instance == null ? null : instance.getDefinitionKey());
            item.put("definitionName", instance == null ? null : instance.getDefinitionName());
            item.put("businessKey", instance == null ? null : instance.getBusinessKey());
            item.put("title", instance == null ? task.getName() : instance.getTitle());
            item.put("starterId", instance == null ? null : instance.getStarterId());
            item.put("assignee", task.getAssignee());
            item.put(
                "createdAt",
                task.getCreateTime() == null ? null : task.getCreateTime().toInstant());
            item.put("dueDate", task.getDueDate() == null ? null : task.getDueDate().toInstant());
            item.put("linkUrl", WorkflowLinks.task(task.getProcessInstanceId(), task.getId()));
            result.add(item);
          }
          return result;
        });
  }

  @Override
  public Map<String, Object> startProcessByKey(
      final @Nullable String tenantId,
      final @Nullable String userId,
      final String definitionKey,
      final @Nullable String businessKey,
      final @Nullable String title,
      final @Nullable Map<String, Object> variables) {
    String tenant = required(tenantId, "租户标识不能为空", 64);
    String starter = required(userId, "发起人标识不能为空", 64);
    String key = required(definitionKey, "流程定义 Key 不能为空", 128);
    String cleanBusinessKey = optional(businessKey, 160, "业务标识");
    String cleanTitle = optional(title, 240, "事项标题");
    Map<String, Object> sanitized = safeVariables(variables);

    // Resolve optional initiator leadership via RPC strictly OUTSIDE any database transaction.
    OrganizationLeadershipVo leadership = resolveLeadershipOutsideTx(tenant, starter);

    StartResult started =
        inWriteTx(
            () ->
                startInsideTx(
                    tenant, starter, key, cleanBusinessKey, cleanTitle, sanitized, leadership));

    // If the process finished immediately during start (no user tasks), fire callback outside tx.
    if (!started.running() && contentCallbacks != null) {
      contentCallbacks.notifyTerminal(
          tenant, started.businessKey(), started.processInstanceId(), "COMPLETED", null);
    }

    return started.payload();
  }

  @Override
  public Map<String, Object> getProcessInstanceStatus(
      final @Nullable String tenantId,
      final @Nullable String userId,
      final String processInstanceId) {
    String tenant = required(tenantId, "租户标识不能为空", 64);
    String instanceId = required(processInstanceId, "流程实例 ID 不能为空", 64);
    return inReadTx(
        () -> {
          WorkflowInstanceEntity instance =
              entityManager.find(WorkflowInstanceEntity.class, instanceId);
          if (instance != null && !tenant.equals(instance.getTenantId())) {
            throw notFound("流程实例不存在");
          }
          HistoricProcessInstance historic = null;
          if (instance == null) {
            historic =
                historyService
                    .createHistoricProcessInstanceQuery()
                    .processInstanceId(instanceId)
                    .processInstanceTenantId(tenant)
                    .singleResult();
            if (historic == null) {
              throw notFound("流程实例不存在");
            }
          }

          List<Task> activeTasks =
              taskService
                  .createTaskQuery()
                  .processInstanceId(instanceId)
                  .taskTenantId(tenant)
                  .active()
                  .list();
          List<Map<String, Object>> taskViews = new ArrayList<>();
          if (activeTasks != null) {
            for (Task task : activeTasks) {
              Map<String, Object> t = new LinkedHashMap<>();
              t.put("taskId", task.getId());
              t.put("taskName", task.getName());
              t.put("taskDefinitionKey", task.getTaskDefinitionKey());
              t.put("assignee", task.getAssignee());
              t.put(
                  "createdAt",
                  task.getCreateTime() == null ? null : task.getCreateTime().toInstant());
              taskViews.add(t);
            }
          }

          Map<String, Object> statusMap = new LinkedHashMap<>();
          statusMap.put("processInstanceId", instanceId);
          if (instance != null) {
            statusMap.put("definitionId", instance.getDefinitionId());
            statusMap.put("definitionKey", instance.getDefinitionKey());
            statusMap.put("definitionName", instance.getDefinitionName());
            statusMap.put("definitionVersion", instance.getDefinitionVersion());
            statusMap.put("businessKey", instance.getBusinessKey());
            statusMap.put("title", instance.getTitle());
            statusMap.put("status", instance.getStatus());
            statusMap.put("starterId", instance.getStarterId());
            statusMap.put("startedAt", instance.getStartedAt());
            statusMap.put("endedAt", instance.getEndedAt());
            statusMap.put("cancelReason", instance.getCancelReason());
          } else {
            String derivedStatus =
                historic.getEndTime() == null
                    ? "RUNNING"
                    : (historic.getDeleteReason() == null ? "COMPLETED" : "CANCELED");
            statusMap.put("definitionId", historic.getProcessDefinitionId());
            statusMap.put("definitionKey", historic.getProcessDefinitionKey());
            statusMap.put("definitionName", historic.getProcessDefinitionName());
            statusMap.put("definitionVersion", historic.getProcessDefinitionVersion());
            statusMap.put("businessKey", historic.getBusinessKey());
            statusMap.put(
                "title",
                hasText(historic.getName())
                    ? historic.getName()
                    : historic.getProcessDefinitionName());
            statusMap.put("status", derivedStatus);
            statusMap.put("starterId", historic.getStartUserId());
            statusMap.put(
                "startedAt",
                historic.getStartTime() == null ? null : historic.getStartTime().toInstant());
            statusMap.put(
                "endedAt",
                historic.getEndTime() == null ? null : historic.getEndTime().toInstant());
            statusMap.put("cancelReason", historic.getDeleteReason());
          }
          statusMap.put("activeTasks", taskViews);
          statusMap.put("linkUrl", WorkflowLinks.matter(instanceId));
          return statusMap;
        });
  }

  private StartResult startInsideTx(
      final String tenant,
      final String starter,
      final String definitionKey,
      final @Nullable String businessKey,
      final @Nullable String requestedTitle,
      final Map<String, Object> sanitizedVariables,
      final @Nullable OrganizationLeadershipVo leadership) {
    List<WorkflowDefinitionEntity> matches =
        entityManager
            .createQuery(
                "select d from WorkflowDefinitionEntity d"
                    + " where d.tenantId = :tenant and d.key = :key",
                WorkflowDefinitionEntity.class)
            .setParameter("tenant", tenant)
            .setParameter("key", definitionKey)
            .setMaxResults(1)
            .getResultList();

    WorkflowDefinitionEntity definition = matches.isEmpty() ? null : matches.getFirst();
    WorkflowDefinitionVersionEntity version = null;
    String flowableDefinitionId;
    String definitionName;
    int definitionVersion;

    if (definition != null) {
      if (!"PUBLISHED".equals(definition.getStatus()) || definition.getLatestVersion() < 1) {
        throw conflict("流程尚未发布");
      }
      List<WorkflowDefinitionVersionEntity> versions =
          entityManager
              .createQuery(
                  "select v from WorkflowDefinitionVersionEntity v"
                      + " where v.definitionId = :definitionId and v.version = :version",
                  WorkflowDefinitionVersionEntity.class)
              .setParameter("definitionId", definition.getId())
              .setParameter("version", definition.getLatestVersion())
              .setMaxResults(1)
              .getResultList();
      if (versions.isEmpty() || !hasText(versions.getFirst().getFlowableProcessDefinitionId())) {
        throw conflict("流程版本未部署，无法启动");
      }
      version = versions.getFirst();
      flowableDefinitionId = version.getFlowableProcessDefinitionId();
      definitionName =
          hasText(version.getDefinitionName()) ? version.getDefinitionName() : definition.getName();
      definitionVersion = version.getVersion();
    } else {
      ProcessDefinition flowableDef =
          repositoryService
              .createProcessDefinitionQuery()
              .processDefinitionKey(definitionKey)
              .processDefinitionTenantId(tenant)
              .active()
              .latestVersion()
              .singleResult();
      if (flowableDef == null) {
        throw notFound("未找到指定的流程定义");
      }
      flowableDefinitionId = flowableDef.getId();
      definitionName = hasText(flowableDef.getName()) ? flowableDef.getName() : definitionKey;
      definitionVersion = flowableDef.getVersion();
    }

    final String effectiveTitle = hasText(requestedTitle) ? requestedTitle : definitionName;
    Map<String, Object> engineVariables = new LinkedHashMap<>(sanitizedVariables);
    engineVariables.put("initiator", starter);
    engineVariables.put("initiatorDeptId", leadership == null ? null : leadership.departmentId());
    engineVariables.put(
        "initiatorDeptLeader", leadership == null ? null : leadership.directLeaderId());
    engineVariables.put(
        "initiatorParentDeptLeader", leadership == null ? null : leadership.parentLeaderId());
    engineVariables.put(
        "initiatorTopDeptLeader", leadership == null ? null : leadership.topLeaderId());
    if (definition != null) {
      engineVariables.put("workflowDefinitionId", definition.getId());
    }
    engineVariables.put("workflowVersion", definitionVersion);
    engineVariables.put("workflowTitle", effectiveTitle);

    try {
      ProcessInstance process =
          runtimeService.startProcessInstanceById(
              flowableDefinitionId, businessKey, engineVariables);
      Instant now = Instant.now();
      boolean running =
          runtimeService
                  .createProcessInstanceQuery()
                  .processInstanceId(process.getId())
                  .singleResult()
              != null;
      String status = running ? "RUNNING" : "COMPLETED";

      if (definition != null && version != null) {
        WorkflowInstanceEntity instance = new WorkflowInstanceEntity();
        instance.setProcessInstanceId(process.getId());
        instance.setTenantId(tenant);
        instance.setDefinitionId(definition.getId());
        instance.setDefinitionVersionId(version.getId());
        instance.setDefinitionKey(definition.getKey());
        instance.setDefinitionName(definitionName);
        instance.setDefinitionVersion(definitionVersion);
        instance.setBusinessKey(businessKey);
        instance.setTitle(effectiveTitle);
        instance.setStarterId(starter);
        instance.setStartedAt(now);
        instance.setStatus(status);
        if (!running) {
          instance.setEndedAt(now);
        }
        entityManager.persist(instance);

        WorkflowActionEntity action = new WorkflowActionEntity();
        action.setId(UUID.randomUUID().toString());
        action.setTenantId(tenant);
        action.setProcessInstanceId(process.getId());
        action.setActionType("STARTED");
        action.setActorId(starter);
        action.setOccurredAt(now);
        entityManager.persist(action);
      }

      Map<String, Object> result = new LinkedHashMap<>();
      result.put("processInstanceId", process.getId());
      result.put("definitionId", definition != null ? definition.getId() : flowableDefinitionId);
      result.put("definitionKey", definition != null ? definition.getKey() : definitionKey);
      result.put("definitionName", definitionName);
      result.put("definitionVersion", definitionVersion);
      result.put("businessKey", businessKey);
      result.put("title", effectiveTitle);
      result.put("status", status);
      result.put("starterId", starter);
      result.put("startedAt", now);
      result.put("linkUrl", WorkflowLinks.matter(process.getId()));
      return new StartResult(process.getId(), businessKey, running, result);
    } catch (FlowableException exception) {
      throw new WorkflowException(Code.ENGINE_FAILURE, "流程启动失败", exception);
    }
  }

  private Map<String, WorkflowInstanceEntity> loadInstances(
      final String tenant, final Set<String> ids) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    return entityManager
        .createQuery(
            "select i from WorkflowInstanceEntity i"
                + " where i.tenantId = :tenant and i.processInstanceId in :ids",
            WorkflowInstanceEntity.class)
        .setParameter("tenant", tenant)
        .setParameter("ids", ids)
        .getResultList()
        .stream()
        .collect(
            Collectors.toMap(
                WorkflowInstanceEntity::getProcessInstanceId, Function.identity(), (a, b) -> a));
  }

  private @Nullable OrganizationLeadershipVo resolveLeadershipOutsideTx(
      final String tenant, final String userId) {
    if (tenantDirectory == null) {
      return null;
    }
    try {
      return tenantDirectory.resolveUserOrganizationLeadership(tenant, userId);
    } catch (RuntimeException ex) {
      log.debug(
          "Skipping initiator leadership lookup for tenant={} user={}: {}",
          tenant,
          userId,
          ex.getMessage());
      return null;
    }
  }

  private Map<String, Object> safeVariables(final @Nullable Map<String, Object> requested) {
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

  private Object safeValue(final @Nullable Object value, final int depth) {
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
          (k, item) -> {
            if (!(k instanceof String stringKey) || stringKey.length() > 100) {
              throw invalid("流程变量对象字段名格式不正确");
            }
            result.put(stringKey, safeValue(item, depth + 1));
          });
      return result;
    }
    throw invalid("流程变量仅支持 JSON 基础类型、对象和数组");
  }

  private static List<String> matchingContextRoles(final String tenant, final String user) {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    if (ctx == null || ctx.getRoles() == null || ctx.getRoles().isEmpty()) {
      return List.of();
    }
    if (!user.equals(ctx.getUserId()) || !tenant.equals(ctx.getAttribute("X-Tenant-Id"))) {
      return List.of();
    }
    return ctx.getRoles().stream()
        .filter(WorkflowServiceSupport::hasText)
        .map(String::trim)
        .distinct()
        .toList();
  }

  private static int clampLimit(final int limit) {
    if (limit <= 0) {
      return DEFAULT_LIMIT;
    }
    return Math.min(MAX_LIMIT, limit);
  }

  private <T> T inReadTx(final Supplier<T> supplier) {
    if (transactionManager == null) {
      return supplier.get();
    }
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setReadOnly(true);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    return template.execute(status -> supplier.get());
  }

  private <T> T inWriteTx(final Supplier<T> supplier) {
    if (transactionManager == null) {
      return supplier.get();
    }
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setReadOnly(false);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    return template.execute(status -> supplier.get());
  }

  private record StartResult(
      String processInstanceId,
      @Nullable String businessKey,
      boolean running,
      Map<String, Object> payload) {}
}
