package org.simplepoint.plugin.scheduler.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.simplepoint.plugin.scheduler.api.error.SchedulerErrorCode;
import org.simplepoint.plugin.scheduler.api.error.SchedulerException;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.SchedulePreviewResult;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobCommand;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobExecutionView;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobStatus;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobUpsertRequest;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobView;
import org.simplepoint.plugin.scheduler.api.model.SchedulerScope;
import org.simplepoint.plugin.scheduler.config.SchedulerProperties;
import org.simplepoint.plugin.scheduler.engine.SchedulerDispatchBackend;
import org.simplepoint.plugin.scheduler.engine.SchedulerTaskPayload;
import org.simplepoint.plugin.scheduler.entity.ScheduledJobDefinitionEntity;
import org.simplepoint.plugin.scheduler.entity.ScheduledJobExecutionEntity;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dual-scope (PLATFORM & TENANT) scheduled job lifecycle manager with tenant isolation, quotas,
 * calendar-aware scheduling, execution history, and deterministic managed-job upserts.
 */
@Service
public class SchedulerJobService {

  private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

  private final EntityManager em;
  private final SchedulerCalendarService calendars;
  private final SchedulerProperties properties;
  private final ObjectProvider<SchedulerDispatchBackend> backendProvider;
  private final SchedulerExecutionService executionService;
  private final ObjectMapper json;

  /** Creates the scheduler management service. */
  @Autowired
  public SchedulerJobService(
      final EntityManager em,
      final SchedulerCalendarService calendars,
      final SchedulerProperties properties,
      final ObjectProvider<SchedulerDispatchBackend> backendProvider,
      final SchedulerExecutionService executionService) {
    this.em = em;
    this.calendars = calendars;
    this.properties = properties;
    this.backendProvider = backendProvider;
    this.executionService = executionService;
    this.json = new ObjectMapper();
  }

  /** Resolved workspace boundary derived strictly from the server-side authorization context. */
  public record WorkspaceScope(SchedulerScope scope, @Nullable String tenantId, String actorId) {}

  /** Resolves the active PLATFORM or TENANT workspace from the authenticated request context. */
  public WorkspaceScope resolveWorkspaceScope() {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    if (ctx == null || ctx.getUserId() == null || ctx.getUserId().isBlank()) {
      throw new SchedulerException(SchedulerErrorCode.ACCESS_DENIED, "请先登录后访问调度中心");
    }
    if (ctx.getScopeType() == AuthorizationScopeType.PLATFORM) {
      if (!AuthorizationScopeGuards.isPlatformAdministrator(ctx)
          && (ctx.getResources() == null || !ctx.getResources().contains("scheduler.jobs.view"))) {
        throw new SchedulerException(SchedulerErrorCode.ACCESS_DENIED, "缺少平台调度中心访问权限");
      }
      return new WorkspaceScope(SchedulerScope.PLATFORM, null, ctx.getUserId());
    }
    if (ctx.getScopeType() == AuthorizationScopeType.TENANT) {
      String tenantId = ctx.getAttribute("X-Tenant-Id");
      if (tenantId == null || tenantId.isBlank()) {
        throw new SchedulerException(SchedulerErrorCode.ACCESS_DENIED, "请先选择组织租户");
      }
      return new WorkspaceScope(SchedulerScope.TENANT, tenantId.trim(), ctx.getUserId());
    }
    throw new SchedulerException(
        SchedulerErrorCode.ACCESS_DENIED, "调度中心仅支持平台工作台和组织租户工作空间");
  }

  /** Lists scheduled jobs visible to the active workspace ordered by creation time descending. */
  @Transactional(readOnly = true)
  public Page<ScheduledJobView> list(
      final @Nullable Map<String, String> filters, final Pageable pageable) {
    WorkspaceScope ws = resolveWorkspaceScope();
    validatePage(pageable);
    StringBuilder where = new StringBuilder(" where j.deletedAt is null");
    Map<String, Object> params = new LinkedHashMap<>();
    if (ws.scope() == SchedulerScope.TENANT) {
      where.append(" and j.scope = :scope and j.tenantId = :tenantId");
      params.put("scope", SchedulerScope.TENANT);
      params.put("tenantId", ws.tenantId());
    } else {
      String scopeFilter = filterValue(filters, "scope");
      if (scopeFilter != null) {
        where.append(" and j.scope = :scopeFilter");
        params.put("scopeFilter", parseScope(scopeFilter));
      }
    }
    String keyword = filterValue(filters, "keyword");
    if (keyword == null) {
      keyword = filterValue(filters, "name");
    }
    if (keyword != null) {
      where.append(
          " and (lower(j.name) like :kw escape '!' or lower(j.code) like :kw escape '!'"
              + " or lower(coalesce(j.description, '')) like :kw escape '!')");
      params.put("kw", likePattern(keyword));
    }
    String status = filterValue(filters, "status");
    if (status != null) {
      where.append(" and j.status = :status");
      params.put("status", parseStatus(status));
    }
    String handlerType = filterValue(filters, "handlerType");
    if (handlerType != null) {
      where.append(" and j.handlerType = :handlerType");
      params.put("handlerType", parseHandlerType(handlerType));
    }
    String sourceModule = filterValue(filters, "sourceModule");
    if (sourceModule != null) {
      where.append(" and j.sourceModule = :sourceModule");
      params.put("sourceModule", sourceModule);
    }

    var dataQuery =
        em.createQuery(
            "select j from ScheduledJobDefinitionEntity j"
                + where
                + " order by j.createdAt desc, j.id desc",
            ScheduledJobDefinitionEntity.class);
    var countQuery =
        em.createQuery(
            "select count(j) from ScheduledJobDefinitionEntity j" + where, Long.class);
    params.forEach(
        (key, val) -> {
          dataQuery.setParameter(key, val);
          countQuery.setParameter(key, val);
        });
    List<ScheduledJobView> rows =
        dataQuery
            .setFirstResult((int) pageable.getOffset())
            .setMaxResults(pageable.getPageSize())
            .getResultList()
            .stream()
            .map(this::toView)
            .toList();
    long total = countQuery.getSingleResult();
    return new PageImpl<>(rows, pageable, total);
  }

  /** Reads one scheduled job visible in the active workspace. */
  @Transactional(readOnly = true)
  public ScheduledJobView get(final String jobId) {
    WorkspaceScope ws = resolveWorkspaceScope();
    return toView(requireVisibleJob(ws, jobId, false));
  }

  /** Creates a user-authored scheduled job inside the active workspace. */
  @Transactional(rollbackFor = Exception.class)
  public ScheduledJobView create(final ScheduledJobCommand command) {
    WorkspaceScope ws = resolveWorkspaceScope();
    validateCommand(ws.scope(), command);
    if (ws.scope() == SchedulerScope.TENANT) {
      enforceTenantQuota(ws.tenantId(), null);
    }
    String normalizedCode = normalizeCode(command.code());
    assertCodeAvailable(ws.tenantId(), normalizedCode, null);

    Instant now = Instant.now();
    boolean active = !Boolean.FALSE.equals(command.enabled());
    WorkCalendarSnapshot calendar =
        calendars.resolve(ws.tenantId(), command.schedule().calendarCode());
    Instant nextFireAt =
        active
            ? ScheduleCalculator.nextFireTime(command.schedule(), now, calendar, ws.scope())
                .orElse(null)
            : null;
    if (active && nextFireAt == null) {
      throw new SchedulerException(
          SchedulerErrorCode.JOB_INVALID, "当前调度规则在有效期内无可执行时间，请检查触发时间或结束时间");
    }

    ScheduledJobDefinitionEntity entity = new ScheduledJobDefinitionEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setScope(ws.scope());
    entity.setTenantId(ws.tenantId());
    entity.setCode(normalizedCode);
    entity.setName(command.name().trim());
    entity.setDescription(trimBounded(command.description(), 500));
    entity.setSourceModule("scheduler");
    entity.setHandlerType(command.handlerType());
    entity.setPayloadJson(writePayload(command.payload()));
    applyRule(entity, command.schedule(), ws.scope());
    entity.setMaxRetries(boundedInt(command.maxRetries(), 3, 0, 10));
    entity.setRetryBackoffSeconds(boundedInt(command.retryBackoffSeconds(), 30, 5, 3600));
    entity.setCircuitBreakerThreshold(boundedInt(command.circuitBreakerThreshold(), 5, 1, 50));
    entity.setConsecutiveFailures(0);
    entity.setStatus(active ? ScheduledJobStatus.ACTIVE : ScheduledJobStatus.PAUSED);
    entity.setNextFireAt(nextFireAt);
    entity.setGeneration(1L);
    entity.setCreatedBy(ws.actorId());
    entity.setUpdatedBy(ws.actorId());
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    em.persist(entity);
    em.flush();

    if (active && nextFireAt != null) {
      scheduleInBackend(entity, nextFireAt);
    }
    return toView(entity);
  }

  /** Updates a scheduled job definition and reschedules its pending timer atomically. */
  @Transactional(rollbackFor = Exception.class)
  public ScheduledJobView update(final String jobId, final ScheduledJobCommand command) {
    WorkspaceScope ws = resolveWorkspaceScope();
    ScheduledJobDefinitionEntity entity = requireVisibleJob(ws, jobId, true);
    validateCommand(entity.getScope(), command);
    String normalizedCode = normalizeCode(command.code());
    assertCodeAvailable(entity.getTenantId(), normalizedCode, entity.getId());

    Instant now = Instant.now();
    boolean active =
        command.enabled() != null
            ? command.enabled()
            : entity.getStatus() == ScheduledJobStatus.ACTIVE;
    WorkCalendarSnapshot calendar =
        calendars.resolve(entity.getTenantId(), command.schedule().calendarCode());
    Instant nextFireAt =
        active
            ? ScheduleCalculator.nextFireTime(command.schedule(), now, calendar, entity.getScope())
                .orElse(null)
            : null;
    if (active && nextFireAt == null) {
      throw new SchedulerException(
          SchedulerErrorCode.JOB_INVALID, "当前调度规则在有效期内无可执行时间，请检查触发时间或结束时间");
    }

    entity.setCode(normalizedCode);
    entity.setName(command.name().trim());
    entity.setDescription(trimBounded(command.description(), 500));
    entity.setHandlerType(command.handlerType());
    entity.setPayloadJson(writePayload(command.payload()));
    applyRule(entity, command.schedule(), entity.getScope());
    entity.setMaxRetries(boundedInt(command.maxRetries(), entity.getMaxRetries(), 0, 10));
    entity.setRetryBackoffSeconds(
        boundedInt(command.retryBackoffSeconds(), entity.getRetryBackoffSeconds(), 5, 3600));
    entity.setCircuitBreakerThreshold(
        boundedInt(command.circuitBreakerThreshold(), entity.getCircuitBreakerThreshold(), 1, 50));
    entity.setConsecutiveFailures(0);
    entity.setGeneration(entity.getGeneration() + 1L);
    entity.setStatus(active ? ScheduledJobStatus.ACTIVE : ScheduledJobStatus.PAUSED);
    entity.setNextFireAt(nextFireAt);
    entity.setUpdatedBy(ws.actorId());
    entity.setUpdatedAt(now);
    em.merge(entity);
    em.flush();

    if (active && nextFireAt != null) {
      scheduleInBackend(entity, nextFireAt);
    } else {
      cancelInBackend(entity.getId());
    }
    return toView(entity);
  }

  /** Soft-deletes a scheduled job and cancels its pending timer. */
  @Transactional(rollbackFor = Exception.class)
  public void delete(final String jobId) {
    WorkspaceScope ws = resolveWorkspaceScope();
    ScheduledJobDefinitionEntity entity = requireVisibleJob(ws, jobId, true);
    Instant now = Instant.now();
    entity.setStatus(ScheduledJobStatus.CANCELLED);
    entity.setNextFireAt(null);
    entity.setGeneration(entity.getGeneration() + 1L);
    entity.setDeletedAt(now);
    entity.setUpdatedBy(ws.actorId());
    entity.setUpdatedAt(now);
    em.merge(entity);
    em.flush();
    cancelInBackend(entity.getId());
  }

  /** Pauses an active scheduled job and cancels its pending db-scheduler timer. */
  @Transactional(rollbackFor = Exception.class)
  public ScheduledJobView pause(final String jobId) {
    WorkspaceScope ws = resolveWorkspaceScope();
    ScheduledJobDefinitionEntity entity = requireVisibleJob(ws, jobId, true);
    Instant now = Instant.now();
    entity.setStatus(ScheduledJobStatus.PAUSED);
    entity.setNextFireAt(null);
    entity.setGeneration(entity.getGeneration() + 1L);
    entity.setUpdatedBy(ws.actorId());
    entity.setUpdatedAt(now);
    em.merge(entity);
    em.flush();
    cancelInBackend(entity.getId());
    return toView(entity);
  }

  /** Resumes a paused or circuit-open job, resetting failure counter and computing next fire. */
  @Transactional(rollbackFor = Exception.class)
  public ScheduledJobView resume(final String jobId) {
    WorkspaceScope ws = resolveWorkspaceScope();
    ScheduledJobDefinitionEntity entity = requireVisibleJob(ws, jobId, true);
    Instant now = Instant.now();
    ScheduleRuleSpec rule = SchedulerExecutionService.toRuleSpec(entity);
    WorkCalendarSnapshot calendar = calendars.resolve(entity.getTenantId(), entity.getCalendarCode());
    Instant nextFireAt =
        ScheduleCalculator.nextFireTime(rule, now, calendar, entity.getScope())
            .orElseThrow(
                () ->
                    new SchedulerException(
                        SchedulerErrorCode.JOB_INVALID, "任务规则已过期，无后续可执行时间"));
    entity.setStatus(ScheduledJobStatus.ACTIVE);
    entity.setConsecutiveFailures(0);
    entity.setLastError(null);
    entity.setNextFireAt(nextFireAt);
    entity.setGeneration(entity.getGeneration() + 1L);
    entity.setUpdatedBy(ws.actorId());
    entity.setUpdatedAt(now);
    em.merge(entity);
    em.flush();
    scheduleInBackend(entity, nextFireAt);
    return toView(entity);
  }

  /** Triggers one immediate manual execution of the job and returns its updated state. */
  @Transactional(rollbackFor = Exception.class)
  public ScheduledJobView triggerNow(final String jobId) {
    WorkspaceScope ws = resolveWorkspaceScope();
    ScheduledJobDefinitionEntity entity = requireVisibleJob(ws, jobId, true);
    Instant now = Instant.now();
    executionService.executeTask(
        new SchedulerTaskPayload(entity.getId(), entity.getGeneration(), "MANUAL", 1, ws.actorId()),
        now);
    ScheduledJobDefinitionEntity refreshed =
        em.find(ScheduledJobDefinitionEntity.class, entity.getId());
    return toView(refreshed == null ? entity : refreshed);
  }

  /** Pages durable execution history for one job in the active workspace. */
  @Transactional(readOnly = true)
  public Page<ScheduledJobExecutionView> executions(final String jobId, final Pageable pageable) {
    WorkspaceScope ws = resolveWorkspaceScope();
    requireVisibleJob(ws, jobId, false);
    validatePage(pageable);
    List<ScheduledJobExecutionView> rows =
        em.createQuery(
                "select e from ScheduledJobExecutionEntity e where e.jobId = :jobId"
                    + " order by e.startedAt desc, e.id desc",
                ScheduledJobExecutionEntity.class)
            .setParameter("jobId", jobId)
            .setFirstResult((int) pageable.getOffset())
            .setMaxResults(pageable.getPageSize())
            .getResultList()
            .stream()
            .map(SchedulerJobService::toExecutionView)
            .toList();
    long total =
        em.createQuery(
                "select count(e) from ScheduledJobExecutionEntity e where e.jobId = :jobId",
                Long.class)
            .setParameter("jobId", jobId)
            .getSingleResult();
    return new PageImpl<>(rows, pageable, total);
  }

  /** Computes the next N fire times for the active workspace using real WorkCalendar rules. */
  @Transactional(readOnly = true)
  public SchedulePreviewResult previewForCurrentWorkspace(
      final ScheduleRuleSpec rule, final int count) {
    WorkspaceScope ws = resolveWorkspaceScope();
    return previewForScope(ws.scope(), ws.tenantId(), rule, count);
  }

  /** Computes the next N fire times for an explicit scope/tenant (used by RPC and REST). */
  public SchedulePreviewResult previewForScope(
      final SchedulerScope scope,
      final @Nullable String tenantId,
      final ScheduleRuleSpec rule,
      final int count) {
    ScheduleCalculator.validateRule(rule, scope);
    WorkCalendarSnapshot calendar = calendars.resolve(tenantId, rule.calendarCode());
    List<Instant> times = ScheduleCalculator.preview(rule, Instant.now(), calendar, scope, count);
    return new SchedulePreviewResult(
        rule.timeZone(),
        rule.calendarCode(),
        rule.holidayPolicy(),
        times);
  }

  /** Lists active calendars visible to the active workspace for form/scheduler dropdowns. */
  public List<WorkCalendarSnapshot> listWorkspaceCalendars() {
    WorkspaceScope ws = resolveWorkspaceScope();
    return calendars.listCalendars(ws.tenantId());
  }

  /** Idempotent managed-job upsert called by trusted internal domains such as {@code app-form}. */
  @Transactional(rollbackFor = Exception.class)
  public ScheduledJobView upsertManagedJob(final ScheduledJobUpsertRequest request) {
    SchedulerScope scope =
        request.tenantId() == null || request.tenantId().isBlank()
            ? SchedulerScope.PLATFORM
            : SchedulerScope.TENANT;
    String tenantId = scope == SchedulerScope.TENANT ? request.tenantId().trim() : null;
    if (scope == SchedulerScope.TENANT
        && request.handlerType() == ScheduledJobHandlerType.PLATFORM_BUILTIN) {
      throw new SchedulerException(
          SchedulerErrorCode.ACCESS_DENIED, "租户作用域不允许创建平台内置定时任务");
    }
    ScheduleCalculator.validateRule(request.schedule(), scope);

    ScheduledJobDefinitionEntity existing =
        findManagedJob(tenantId, request.sourceModule(), request.businessKey());
    if (existing == null && scope == SchedulerScope.TENANT) {
      enforceTenantQuota(tenantId, null);
    }

    Instant now = Instant.now();
    WorkCalendarSnapshot calendar = calendars.resolve(tenantId, request.schedule().calendarCode());
    final Instant nextFireAt =
        ScheduleCalculator.nextFireTime(request.schedule(), now, calendar, scope).orElse(null);

    ScheduledJobDefinitionEntity entity =
        existing != null ? existing : new ScheduledJobDefinitionEntity();
    if (existing == null) {
      entity.setId(UUID.randomUUID().toString());
      entity.setScope(scope);
      entity.setTenantId(tenantId);
      entity.setCode(managedCode(request.sourceModule(), request.businessKey()));
      entity.setSourceModule(request.sourceModule().trim());
      entity.setBusinessKey(request.businessKey().trim());
      entity.setCreatedBy(request.actorId());
      entity.setCreatedAt(now);
      entity.setGeneration(1L);
    } else {
      entity.setGeneration(entity.getGeneration() + 1L);
    }
    entity.setSourceRecordId(trimBounded(request.sourceRecordId(), 64));
    entity.setName(request.name().trim());
    entity.setDescription(trimBounded(request.description(), 500));
    entity.setHandlerType(request.handlerType());
    entity.setPayloadJson(writePayload(request.payload()));
    applyRule(entity, request.schedule(), scope);
    entity.setMaxRetries(boundedInt(request.maxRetries(), 3, 0, 10));
    entity.setRetryBackoffSeconds(boundedInt(request.retryBackoffSeconds(), 30, 5, 3600));
    entity.setCircuitBreakerThreshold(5);
    entity.setConsecutiveFailures(0);
    entity.setLastError(null);
    entity.setStatus(nextFireAt != null ? ScheduledJobStatus.ACTIVE : ScheduledJobStatus.COMPLETED);
    entity.setNextFireAt(nextFireAt);
    entity.setUpdatedBy(request.actorId());
    entity.setUpdatedAt(now);
    if (existing == null) {
      em.persist(entity);
    } else {
      em.merge(entity);
    }
    em.flush();

    if (nextFireAt != null) {
      scheduleInBackend(entity, nextFireAt);
    } else {
      cancelInBackend(entity.getId());
    }
    return toView(entity);
  }

  /** Idempotent managed-job cancellation called by trusted internal domains. */
  @Transactional(rollbackFor = Exception.class)
  public boolean cancelManagedJob(
      final @Nullable String tenantId,
      final String sourceModule,
      final String businessKey,
      final @Nullable String actorId) {
    String normalizedTenant = tenantId == null || tenantId.isBlank() ? null : tenantId.trim();
    ScheduledJobDefinitionEntity existing =
        findManagedJob(normalizedTenant, sourceModule, businessKey);
    if (existing == null) {
      return false;
    }
    if (existing.getStatus() == ScheduledJobStatus.CANCELLED) {
      return false;
    }
    Instant now = Instant.now();
    existing.setStatus(ScheduledJobStatus.CANCELLED);
    existing.setNextFireAt(null);
    existing.setGeneration(existing.getGeneration() + 1L);
    existing.setUpdatedBy(actorId);
    existing.setUpdatedAt(now);
    em.merge(existing);
    em.flush();
    cancelInBackend(existing.getId());
    return true;
  }

  /** Lists managed jobs associated with one business record for APP form record details. */
  @Transactional(readOnly = true)
  public List<ScheduledJobView> listManagedJobs(
      final String tenantId, final String sourceModule, final String sourceRecordId) {
    if (tenantId == null
        || tenantId.isBlank()
        || sourceModule == null
        || sourceModule.isBlank()
        || sourceRecordId == null
        || sourceRecordId.isBlank()) {
      return List.of();
    }
    return em.createQuery(
            "select j from ScheduledJobDefinitionEntity j where j.deletedAt is null"
                + " and j.tenantId = :tenantId and j.sourceModule = :module"
                + " and j.sourceRecordId = :recordId order by j.createdAt desc, j.id desc",
            ScheduledJobDefinitionEntity.class)
        .setParameter("tenantId", tenantId.trim())
        .setParameter("module", sourceModule.trim())
        .setParameter("recordId", sourceRecordId.trim())
        .setMaxResults(50)
        .getResultList()
        .stream()
        .map(this::toView)
        .toList();
  }

  private ScheduledJobDefinitionEntity requireVisibleJob(
      final WorkspaceScope ws, final String jobId, final boolean writeLock) {
    if (jobId == null || jobId.isBlank()) {
      throw new SchedulerException(SchedulerErrorCode.JOB_NOT_FOUND, "定时任务不存在");
    }
    ScheduledJobDefinitionEntity entity =
        em.find(
            ScheduledJobDefinitionEntity.class,
            jobId.trim(),
            writeLock ? LockModeType.PESSIMISTIC_WRITE : LockModeType.NONE);
    if (entity == null || entity.getDeletedAt() != null) {
      throw new SchedulerException(SchedulerErrorCode.JOB_NOT_FOUND, "定时任务不存在");
    }
    if (ws.scope() == SchedulerScope.TENANT
        && (entity.getScope() != SchedulerScope.TENANT
            || !Objects.equals(entity.getTenantId(), ws.tenantId()))) {
      throw new SchedulerException(SchedulerErrorCode.ACCESS_DENIED, "无权操作其他租户或平台级定时任务");
    }
    return entity;
  }

  private ScheduledJobDefinitionEntity findManagedJob(
      final @Nullable String tenantId, final String sourceModule, final String businessKey) {
    String hql =
        tenantId == null
            ? "select j from ScheduledJobDefinitionEntity j where j.deletedAt is null"
                + " and j.tenantId is null and j.sourceModule = :module and j.businessKey = :key"
            : "select j from ScheduledJobDefinitionEntity j where j.deletedAt is null"
                + " and j.tenantId = :tenantId and j.sourceModule = :module and j.businessKey ="
                + " :key";
    var query =
        em.createQuery(hql, ScheduledJobDefinitionEntity.class)
            .setParameter("module", sourceModule.trim())
            .setParameter("key", businessKey.trim())
            .setMaxResults(1);
    if (tenantId != null) {
      query.setParameter("tenantId", tenantId);
    }
    var list = query.getResultList();
    return list.isEmpty() ? null : list.getFirst();
  }

  private void enforceTenantQuota(
      final String tenantId, final @Nullable String excludeJobId) {
    String hql =
        "select count(j) from ScheduledJobDefinitionEntity j where j.deletedAt is null"
            + " and j.scope = :scope and j.tenantId = :tenantId"
            + " and j.status in :countedStatuses"
            + (excludeJobId == null ? "" : " and j.id <> :excludeId");
    var query =
        em.createQuery(hql, Long.class)
            .setParameter("scope", SchedulerScope.TENANT)
            .setParameter("tenantId", tenantId)
            .setParameter(
                "countedStatuses",
                List.of(
                    ScheduledJobStatus.ACTIVE,
                    ScheduledJobStatus.PAUSED,
                    ScheduledJobStatus.CIRCUIT_OPEN));
    if (excludeJobId != null) {
      query.setParameter("excludeId", excludeJobId);
    }
    long count = query.getSingleResult();
    if (count >= properties.getTenantMaxActiveJobs()) {
      throw new SchedulerException(
          SchedulerErrorCode.TENANT_QUOTA_EXCEEDED,
          "当前租户定时任务数量已达上限（" + properties.getTenantMaxActiveJobs() + " 个）");
    }
  }

  private void assertCodeAvailable(
      final @Nullable String tenantId, final String code, final @Nullable String excludeId) {
    String hql =
        "select count(j) from ScheduledJobDefinitionEntity j where j.deletedAt is null"
            + " and lower(j.code) = :code and "
            + (tenantId == null ? "j.tenantId is null" : "j.tenantId = :tenantId")
            + (excludeId == null ? "" : " and j.id <> :excludeId");
    var query = em.createQuery(hql, Long.class).setParameter("code", code.toLowerCase(Locale.ROOT));
    if (tenantId != null) {
      query.setParameter("tenantId", tenantId);
    }
    if (excludeId != null) {
      query.setParameter("excludeId", excludeId);
    }
    if (query.getSingleResult() > 0) {
      throw new SchedulerException(SchedulerErrorCode.JOB_CONFLICT, "任务编码已存在: " + code);
    }
  }

  private void validateCommand(final SchedulerScope scope, final ScheduledJobCommand command) {
    if (command == null) {
      throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "任务配置不能为空");
    }
    if (command.name() == null || command.name().isBlank() || command.name().trim().length() > 160) {
      throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "任务名称不能为空且不超过 160 个字符");
    }
    if (command.handlerType() == null) {
      throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "请选择执行器类型");
    }
    if (scope == SchedulerScope.TENANT
        && command.handlerType() == ScheduledJobHandlerType.PLATFORM_BUILTIN) {
      throw new SchedulerException(
          SchedulerErrorCode.ACCESS_DENIED, "组织租户不允许创建平台内置维护任务");
    }
    ScheduleCalculator.validateRule(command.schedule(), scope);
  }

  private void applyRule(
      final ScheduledJobDefinitionEntity entity,
      final ScheduleRuleSpec rule,
      final SchedulerScope scope) {
    entity.setScheduleMode(rule.mode());
    entity.setCronExpression(
        rule.mode() == ScheduleMode.CRON
            ? ScheduleCalculator.normalizeCron(rule.cronExpression())
            : null);
    entity.setIntervalSeconds(rule.mode() == ScheduleMode.INTERVAL ? rule.intervalSeconds() : null);
    entity.setFireAt(rule.mode() == ScheduleMode.ONCE ? rule.fireAt() : null);
    entity.setTimeZone(rule.timeZone());
    entity.setCalendarCode(rule.calendarCode());
    entity.setHolidayPolicy(rule.holidayPolicy());
    entity.setStartAt(rule.startAt());
    entity.setEndAt(rule.endAt());
  }

  private void scheduleInBackend(
      final ScheduledJobDefinitionEntity entity, final Instant nextFireAt) {
    SchedulerDispatchBackend backend = backendProvider.getIfAvailable();
    if (backend != null) {
      SchedulerExecutionService.scheduleAfterCommit(
          backend,
          entity.getId(),
          new SchedulerTaskPayload(entity.getId(), entity.getGeneration(), "SCHEDULED", 1, null),
          nextFireAt);
    }
  }

  private void cancelInBackend(final String jobId) {
    SchedulerDispatchBackend backend = backendProvider.getIfAvailable();
    if (backend != null) {
      SchedulerExecutionService.cancelAfterCommit(backend, jobId);
    }
  }

  private ScheduledJobView toView(final ScheduledJobDefinitionEntity entity) {
    return new ScheduledJobView(
        entity.getId(),
        entity.getScope(),
        entity.getTenantId(),
        entity.getCode(),
        entity.getName(),
        entity.getDescription(),
        entity.getSourceModule(),
        entity.getBusinessKey(),
        entity.getSourceRecordId(),
        entity.getHandlerType(),
        readPayload(entity.getPayloadJson()),
        SchedulerExecutionService.toRuleSpec(entity),
        entity.getMaxRetries(),
        entity.getRetryBackoffSeconds(),
        entity.getCircuitBreakerThreshold(),
        entity.getConsecutiveFailures(),
        entity.getStatus(),
        entity.getNextFireAt(),
        entity.getLastFireAt(),
        entity.getLastStatus(),
        entity.getLastError(),
        entity.getCreatedBy(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  private static ScheduledJobExecutionView toExecutionView(
      final ScheduledJobExecutionEntity entity) {
    return new ScheduledJobExecutionView(
        entity.getId(),
        entity.getJobId(),
        entity.getScope(),
        entity.getTenantId(),
        entity.getJobName(),
        entity.getHandlerType(),
        entity.getTriggerType(),
        entity.getScheduledAt(),
        entity.getStartedAt(),
        entity.getFinishedAt(),
        entity.getDurationMs(),
        entity.getAttempt(),
        entity.getStatus(),
        entity.getResultSummary(),
        entity.getErrorMessage(),
        entity.getExecutorNode(),
        entity.getTriggeredBy());
  }

  private Map<String, Object> readPayload(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return Map.of();
    }
    try {
      return json.readValue(raw, MAP_TYPE);
    } catch (Exception ignored) {
      return Map.of();
    }
  }

  private String writePayload(final @Nullable Map<String, Object> payload) {
    if (payload == null || payload.isEmpty()) {
      return "{}";
    }
    try {
      String serialized = json.writeValueAsString(payload);
      if (serialized.length() > 16_000) {
        throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "任务参数 JSON 超过大小限制");
      }
      return serialized;
    } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
      throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "任务参数序列化失败", error);
    }
  }

  private static String normalizeCode(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return "job-" + UUID.randomUUID().toString().substring(0, 8);
    }
    String trimmed = raw.trim();
    if (!trimmed.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,95}")) {
      throw new SchedulerException(
          SchedulerErrorCode.JOB_INVALID, "任务编码仅支持字母、数字及 ._:- 且长度不超过 96");
    }
    return trimmed;
  }

  private static String managedCode(final String sourceModule, final String businessKey) {
    String base = (sourceModule + ":" + businessKey).replaceAll("[^A-Za-z0-9_.:-]", "_");
    if (base.length() <= 96) {
      return base;
    }
    return base.substring(0, 62) + "-" + Integer.toHexString(businessKey.hashCode());
  }

  private static int boundedInt(
      final @Nullable Integer raw, final int fallback, final int min, final int max) {
    if (raw == null) {
      return fallback;
    }
    return Math.max(min, Math.min(max, raw));
  }

  private static void validatePage(final Pageable pageable) {
    if (pageable == null
        || pageable.isUnpaged()
        || pageable.getPageSize() < 1
        || pageable.getPageSize() > TablePagination.MAX_PAGE_SIZE
        || pageable.getOffset() > Integer.MAX_VALUE) {
      throw new SchedulerException(
          SchedulerErrorCode.JOB_INVALID, "分页参数无效，每页最多 " + TablePagination.MAX_PAGE_SIZE + " 条");
    }
  }

  private static @Nullable String filterValue(
      final @Nullable Map<String, String> filters, final String key) {
    if (filters == null) {
      return null;
    }
    String val = filters.get(key);
    if (val == null || val.isBlank()) {
      return null;
    }
    return val.trim();
  }

  private static String likePattern(final String keyword) {
    String lower = keyword.trim().toLowerCase(Locale.ROOT);
    if (lower.length() > 128) {
      lower = lower.substring(0, 128);
    }
    return "%" + lower.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
  }

  private static SchedulerScope parseScope(final String raw) {
    try {
      return SchedulerScope.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException error) {
      throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "无效的作用域过滤条件: " + raw);
    }
  }

  private static ScheduledJobStatus parseStatus(final String raw) {
    try {
      return ScheduledJobStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException error) {
      throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "无效的状态过滤条件: " + raw);
    }
  }

  private static ScheduledJobHandlerType parseHandlerType(final String raw) {
    try {
      return ScheduledJobHandlerType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException error) {
      throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "无效的执行器过滤条件: " + raw);
    }
  }

  private static @Nullable String trimBounded(final @Nullable String value, final int max) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    if (trimmed.isEmpty()) {
      return null;
    }
    return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
  }
}
