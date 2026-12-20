package org.simplepoint.plugin.scheduler.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.schema.ReferenceLabel;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.jackson.FieldPermissionPolicy;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.data.jpa.ProjectionQuery;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityLabels;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityRequest;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Dual-scope (PLATFORM & TENANT) scheduled job lifecycle manager with tenant isolation, quotas,
 * calendar-aware scheduling, execution history, and deterministic managed-job upserts.
 */
@Service
public class SchedulerJobService {

  private final EntityManager em;
  private final SchedulerCalendarService calendars;
  private final SchedulerProperties properties;
  private final ObjectProvider<SchedulerDispatchBackend> backendProvider;
  private final SchedulerExecutionService executionService;
  private final @Nullable PlatformTransactionManager transactionManager;
  private final @Nullable AuditIdentityDirectory auditIdentityDirectory;
  private final ObjectMapper json;

  /** Creates the scheduler management service without an explicit transaction manager (test convenience). */
  public SchedulerJobService(
      final EntityManager em,
      final SchedulerCalendarService calendars,
      final SchedulerProperties properties,
      final ObjectProvider<SchedulerDispatchBackend> backendProvider,
      final SchedulerExecutionService executionService) {
    this(em, calendars, properties, backendProvider, executionService, null, null);
  }

  /** Creates the scheduler management service without identity label enrichment. */
  public SchedulerJobService(
      final EntityManager em,
      final SchedulerCalendarService calendars,
      final SchedulerProperties properties,
      final ObjectProvider<SchedulerDispatchBackend> backendProvider,
      final SchedulerExecutionService executionService,
      final @Nullable PlatformTransactionManager transactionManager) {
    this(em, calendars, properties, backendProvider, executionService, transactionManager, null);
  }

  /** Creates the scheduler management service with module-owned transaction support. */
  @Autowired
  public SchedulerJobService(
      final EntityManager em,
      final SchedulerCalendarService calendars,
      final SchedulerProperties properties,
      final ObjectProvider<SchedulerDispatchBackend> backendProvider,
      final SchedulerExecutionService executionService,
      @Autowired(required = false) @Nullable final PlatformTransactionManager transactionManager,
      final @Nullable ObjectProvider<AuditIdentityDirectory> auditIdentityDirectoryProvider) {
    this.em = em;
    this.calendars = calendars;
    this.properties = properties;
    this.backendProvider = backendProvider;
    this.executionService = executionService;
    this.transactionManager = transactionManager;
    this.auditIdentityDirectory =
        auditIdentityDirectoryProvider == null
            ? null
            : auditIdentityDirectoryProvider.getIfAvailable();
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
    if (ctx.getScopeType() == AuthorizationScopeType.SYSTEM
        || ctx.getScopeType() == AuthorizationScopeType.PLATFORM) {
      if (!AuthorizationScopeGuards.isGlobalAdministrator(ctx)
          && (ctx.getResources() == null || !ctx.getResources().contains("scheduler.jobs.view"))) {
        throw new SchedulerException(SchedulerErrorCode.ACCESS_DENIED, "缺少系统调度中心访问权限");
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
        SchedulerErrorCode.ACCESS_DENIED, "调度中心仅支持系统工作台和组织租户工作空间");
  }

  /**
   * Lists scheduled jobs visible to the active workspace supporting full {@code @TableQuery}
   * filtering, dynamic multi-column sorting, and legacy keyword search.
   */
  public Page<ScheduledJobView> list(
      final @Nullable Map<String, String> filters, final @Nullable Pageable pageable) {
    WorkspaceScope ws = resolveWorkspaceScope();
    Pageable normalized =
        pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
    validatePage(normalized);
    String keyword = filterValue(filters, "keyword");
    Map<String, String> queryFilters = copyWithoutKeyword(filters);
    ProjectionQuery prepared =
        ProjectionQuery.prepare(ScheduledJobView.class, queryFilters, normalized);

    Page<ScheduledJobView> page =
        inReadTx(
            () -> {
              CriteriaBuilder cb = em.getCriteriaBuilder();
              CriteriaQuery<ScheduledJobDefinitionEntity> dataCriteria =
                  cb.createQuery(ScheduledJobDefinitionEntity.class);
              Root<ScheduledJobDefinitionEntity> dataRoot =
                  dataCriteria.from(ScheduledJobDefinitionEntity.class);
              Map<String, Expression<?>> dataExpressions = jobQueryExpressions(dataRoot);
              dataCriteria
                  .select(dataRoot)
                  .where(buildJobPredicate(cb, dataRoot, ws, keyword, prepared, dataExpressions));
              if (normalized.getSort().isSorted()) {
                dataCriteria.orderBy(prepared.orders(cb, dataExpressions, dataRoot.get("id")));
              } else {
                dataCriteria.orderBy(
                    cb.desc(dataRoot.get("createdAt")), cb.desc(dataRoot.get("id")));
              }

              List<ScheduledJobView> rows =
                  em.createQuery(dataCriteria)
                      .setFirstResult((int) normalized.getOffset())
                      .setMaxResults(normalized.getPageSize())
                      .getResultList()
                      .stream()
                      .map(this::toView)
                      .toList();

              CriteriaQuery<Long> countCriteria = cb.createQuery(Long.class);
              Root<ScheduledJobDefinitionEntity> countRoot =
                  countCriteria.from(ScheduledJobDefinitionEntity.class);
              Map<String, Expression<?>> countExpressions = jobQueryExpressions(countRoot);
              countCriteria
                  .select(cb.count(countRoot))
                  .where(
                      buildJobPredicate(cb, countRoot, ws, keyword, prepared, countExpressions));
              long total = em.createQuery(countCriteria).getSingleResult();
              return new PageImpl<>(rows, normalized, total);
            });
    return enrichJobViews(page);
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

  /**
   * Triggers one immediate manual execution of the job strictly outside any outer database
   * transaction so remote handler callbacks never retain database connections or row locks.
   */
  public ScheduledJobView triggerNow(final String jobId) {
    WorkspaceScope ws = resolveWorkspaceScope();
    TriggerTarget target =
        inReadTx(
            () -> {
              ScheduledJobDefinitionEntity entity = requireVisibleJob(ws, jobId, false);
              return new TriggerTarget(entity.getId(), entity.getGeneration());
            });
    Instant now = Instant.now();
    executionService.executeTask(
        new SchedulerTaskPayload(target.id(), target.generation(), "MANUAL", 1, ws.actorId()),
        now);
    return inReadTx(() -> toView(requireVisibleJob(ws, target.id(), false)));
  }

  /** Pages durable execution history for one job in the active workspace. */
  public Page<ScheduledJobExecutionView> executions(
      final String jobId, final @Nullable Pageable pageable) {
    return executions(jobId, Map.of(), pageable);
  }

  /**
   * Pages durable execution history for one job in the active workspace with full
   * {@code @TableQuery} filtering and dynamic multi-column sorting.
   */
  public Page<ScheduledJobExecutionView> executions(
      final String jobId,
      final @Nullable Map<String, String> filters,
      final @Nullable Pageable pageable) {
    WorkspaceScope ws = resolveWorkspaceScope();
    Pageable normalized =
        pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
    validatePage(normalized);
    ProjectionQuery prepared =
        ProjectionQuery.prepare(
            ScheduledJobExecutionView.class, filters == null ? Map.of() : filters, normalized);

    Page<ScheduledJobExecutionView> page =
        inReadTx(
            () -> {
              ScheduledJobDefinitionEntity visibleJob = requireVisibleJob(ws, jobId, false);
              CriteriaBuilder cb = em.getCriteriaBuilder();
              CriteriaQuery<ScheduledJobExecutionEntity> dataCriteria =
                  cb.createQuery(ScheduledJobExecutionEntity.class);
              Root<ScheduledJobExecutionEntity> dataRoot =
                  dataCriteria.from(ScheduledJobExecutionEntity.class);
              Map<String, Expression<?>> dataExpressions = executionQueryExpressions(dataRoot);
              dataCriteria
                  .select(dataRoot)
                  .where(
                      cb.and(
                          cb.equal(dataRoot.get("jobId"), visibleJob.getId()),
                          prepared.predicate(cb, dataExpressions)));
              if (normalized.getSort().isSorted()) {
                dataCriteria.orderBy(prepared.orders(cb, dataExpressions, dataRoot.get("id")));
              } else {
                dataCriteria.orderBy(
                    cb.desc(dataRoot.get("startedAt")), cb.desc(dataRoot.get("id")));
              }

              List<ScheduledJobExecutionView> rows =
                  em.createQuery(dataCriteria)
                      .setFirstResult((int) normalized.getOffset())
                      .setMaxResults(normalized.getPageSize())
                      .getResultList()
                      .stream()
                      .map(SchedulerJobService::toExecutionView)
                      .toList();

              CriteriaQuery<Long> countCriteria = cb.createQuery(Long.class);
              Root<ScheduledJobExecutionEntity> countRoot =
                  countCriteria.from(ScheduledJobExecutionEntity.class);
              Map<String, Expression<?>> countExpressions = executionQueryExpressions(countRoot);
              countCriteria
                  .select(cb.count(countRoot))
                  .where(
                      cb.and(
                          cb.equal(countRoot.get("jobId"), visibleJob.getId()),
                          prepared.predicate(cb, countExpressions)));
              long total = em.createQuery(countCriteria).getSingleResult();
              return new PageImpl<>(rows, normalized, total);
            });
    return enrichExecutionViews(page);
  }

  private Page<ScheduledJobView> enrichJobViews(final Page<ScheduledJobView> page) {
    if (auditIdentityDirectory == null || page == null || page.isEmpty()) {
      return page;
    }
    String access = FieldPermissionPolicy.access(ScheduledJobView.class, "createdBy");
    if (FieldPermissionPolicy.hidden(access) || "MASKED".equals(access)) {
      return page;
    }
    Set<String> userIds = new LinkedHashSet<>();
    for (ScheduledJobView row : page.getContent()) {
      if (validIdentityId(row.createdBy()) && userIds.size() < 100) {
        userIds.add(row.createdBy());
      }
    }
    if (userIds.isEmpty()) {
      return page;
    }
    GlobalAuditIdentityLabels labels = resolveUsersSafely(userIds);
    List<ScheduledJobView> enriched =
        page.getContent().stream()
            .map(
                row ->
                    validIdentityId(row.createdBy())
                        ? new ScheduledJobView(
                            row.id(),
                            row.scope(),
                            row.tenantId(),
                            row.code(),
                            row.name(),
                            row.description(),
                            row.sourceModule(),
                            row.businessKey(),
                            row.sourceRecordId(),
                            row.handlerType(),
                            row.payload(),
                            row.schedule(),
                            row.maxRetries(),
                            row.retryBackoffSeconds(),
                            row.circuitBreakerThreshold(),
                            row.consecutiveFailures(),
                            row.status(),
                            row.nextFireAt(),
                            row.lastFireAt(),
                            row.lastStatus(),
                            row.lastError(),
                            row.createdBy(),
                            row.createdAt(),
                            row.updatedAt(),
                            Map.of(
                                "createdBy",
                                ReferenceLabel.of(
                                    row.createdBy(), labels.users().get(row.createdBy()))))
                        : row)
            .toList();
    return new PageImpl<>(enriched, page.getPageable(), page.getTotalElements());
  }

  private Page<ScheduledJobExecutionView> enrichExecutionViews(
      final Page<ScheduledJobExecutionView> page) {
    if (auditIdentityDirectory == null || page == null || page.isEmpty()) {
      return page;
    }
    String access = FieldPermissionPolicy.access(ScheduledJobExecutionView.class, "triggeredBy");
    if (FieldPermissionPolicy.hidden(access) || "MASKED".equals(access)) {
      return page;
    }
    Set<String> userIds = new LinkedHashSet<>();
    for (ScheduledJobExecutionView row : page.getContent()) {
      if (validIdentityId(row.triggeredBy()) && userIds.size() < 100) {
        userIds.add(row.triggeredBy());
      }
    }
    if (userIds.isEmpty()) {
      return page;
    }
    GlobalAuditIdentityLabels labels = resolveUsersSafely(userIds);
    List<ScheduledJobExecutionView> enriched =
        page.getContent().stream()
            .map(
                row ->
                    validIdentityId(row.triggeredBy())
                        ? new ScheduledJobExecutionView(
                            row.id(),
                            row.jobId(),
                            row.scope(),
                            row.tenantId(),
                            row.jobName(),
                            row.handlerType(),
                            row.triggerType(),
                            row.scheduledAt(),
                            row.startedAt(),
                            row.finishedAt(),
                            row.durationMs(),
                            row.attempt(),
                            row.status(),
                            row.resultSummary(),
                            row.errorMessage(),
                            row.executorNode(),
                            row.triggeredBy(),
                            Map.of(
                                "triggeredBy",
                                ReferenceLabel.of(
                                    row.triggeredBy(), labels.users().get(row.triggeredBy()))))
                        : row)
            .toList();
    return new PageImpl<>(enriched, page.getPageable(), page.getTotalElements());
  }

  private GlobalAuditIdentityLabels resolveUsersSafely(final Set<String> userIds) {
    try {
      return auditIdentityDirectory.resolveGlobal(
          new GlobalAuditIdentityRequest(userIds, Set.of(), Set.of(), Set.of()));
    } catch (RuntimeException ignored) {
      return GlobalAuditIdentityLabels.EMPTY;
    }
  }

  private static boolean validIdentityId(final @Nullable String value) {
    return value != null
        && !value.isBlank()
        && value.codePointCount(0, value.length()) <= 64
        && value.equals(value.strip())
        && !"***".equals(value);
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

  /** Cancels all active/paused managed jobs linked to one deleted business record. */
  @Transactional(rollbackFor = Exception.class)
  public int cancelManagedJobsByRecord(
      final @Nullable String tenantId,
      final String sourceModule,
      final String sourceRecordId,
      final @Nullable String actorId) {
    if (tenantId == null
        || tenantId.isBlank()
        || sourceModule == null
        || sourceModule.isBlank()
        || sourceRecordId == null
        || sourceRecordId.isBlank()) {
      return 0;
    }
    List<ScheduledJobDefinitionEntity> candidates =
        em.createQuery(
                "select j from ScheduledJobDefinitionEntity j where j.deletedAt is null"
                    + " and j.tenantId = :tenantId and j.sourceModule = :module"
                    + " and j.sourceRecordId = :recordId and j.status in :statuses",
                ScheduledJobDefinitionEntity.class)
            .setParameter("tenantId", tenantId.trim())
            .setParameter("module", sourceModule.trim())
            .setParameter("recordId", sourceRecordId.trim())
            .setParameter(
                "statuses", List.of(ScheduledJobStatus.ACTIVE, ScheduledJobStatus.PAUSED))
            .setMaxResults(200)
            .getResultList();
    return cancelEntities(candidates, actorId);
  }

  /** Cancels all active/paused managed jobs whose businessKey starts with the supplied prefix. */
  @Transactional(rollbackFor = Exception.class)
  public int cancelManagedJobsByBusinessKeyPrefix(
      final @Nullable String tenantId,
      final String sourceModule,
      final String businessKeyPrefix,
      final @Nullable String actorId) {
    if (tenantId == null
        || tenantId.isBlank()
        || sourceModule == null
        || sourceModule.isBlank()
        || businessKeyPrefix == null
        || businessKeyPrefix.isBlank()) {
      return 0;
    }
    String escapedPrefix =
        businessKeyPrefix
            .trim()
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_");
    List<ScheduledJobDefinitionEntity> candidates =
        em.createQuery(
                "select j from ScheduledJobDefinitionEntity j where j.deletedAt is null"
                    + " and j.tenantId = :tenantId and j.sourceModule = :module"
                    + " and j.businessKey like :prefix escape '\\' and j.status in :statuses",
                ScheduledJobDefinitionEntity.class)
            .setParameter("tenantId", tenantId.trim())
            .setParameter("module", sourceModule.trim())
            .setParameter("prefix", escapedPrefix + "%")
            .setParameter(
                "statuses", List.of(ScheduledJobStatus.ACTIVE, ScheduledJobStatus.PAUSED))
            .setMaxResults(500)
            .getResultList();
    return cancelEntities(candidates, actorId);
  }

  private int cancelEntities(
      final List<ScheduledJobDefinitionEntity> candidates, final @Nullable String actorId) {
    if (candidates.isEmpty()) {
      return 0;
    }
    Instant now = Instant.now();
    for (ScheduledJobDefinitionEntity entity : candidates) {
      entity.setStatus(ScheduledJobStatus.CANCELLED);
      entity.setNextFireAt(null);
      entity.setGeneration(entity.getGeneration() + 1L);
      entity.setUpdatedBy(actorId);
      entity.setUpdatedAt(now);
      em.merge(entity);
    }
    em.flush();
    for (ScheduledJobDefinitionEntity entity : candidates) {
      cancelInBackend(entity.getId());
    }
    return candidates.size();
  }

  /** Built-in platform maintenance job code for nightly execution history pruning. */
  public static final String BUILTIN_EXECUTION_PRUNE_CODE = "platform.scheduler.execution.prune";

  /**
   * Idempotently ensures default platform built-in maintenance jobs exist once without
   * resurrecting jobs that an administrator later soft-deleted or customized.
   */
  @Transactional(rollbackFor = Exception.class)
  public boolean ensureBuiltInMaintenanceJobs() {
    Long existing =
        em.createQuery(
                "select count(j.id) from ScheduledJobDefinitionEntity j"
                    + " where j.scope = :scope and j.tenantId is null and lower(j.code) = :code",
                Long.class)
            .setParameter("scope", SchedulerScope.PLATFORM)
            .setParameter("code", BUILTIN_EXECUTION_PRUNE_CODE.toLowerCase(Locale.ROOT))
            .getSingleResult();
    if (existing != null && existing > 0L) {
      return false;
    }
    ScheduleRuleSpec rule =
        new ScheduleRuleSpec(
            ScheduleMode.CRON,
            null,
            "0 0 3 * * *",
            null,
            "Asia/Shanghai",
            null,
            org.simplepoint.plugin.scheduler.api.model.HolidayPolicy.RUN,
            null,
            null);
    Instant now = Instant.now();
    final Instant nextFireAt =
        ScheduleCalculator.nextFireTime(rule, now, null, SchedulerScope.PLATFORM).orElse(null);

    ScheduledJobDefinitionEntity entity = new ScheduledJobDefinitionEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setScope(SchedulerScope.PLATFORM);
    entity.setTenantId(null);
    entity.setCode(BUILTIN_EXECUTION_PRUNE_CODE);
    entity.setName("平台调度执行历史自动清理");
    entity.setDescription("每日凌晨 03:00 自动清理超过保留天数的历史调度执行记录");
    entity.setSourceModule("scheduler");
    entity.setBusinessKey("builtin:execution-prune");
    entity.setHandlerType(ScheduledJobHandlerType.PLATFORM_BUILTIN);
    entity.setPayloadJson(
        writePayload(
            Map.of(
                "taskKey",
                "scheduler.execution.prune",
                "retentionDays",
                properties.getDefaultExecutionRetentionDays())));
    applyRule(entity, rule, SchedulerScope.PLATFORM);
    entity.setMaxRetries(2);
    entity.setRetryBackoffSeconds(60);
    entity.setCircuitBreakerThreshold(5);
    entity.setConsecutiveFailures(0);
    entity.setGeneration(1L);
    entity.setStatus(
        nextFireAt != null ? ScheduledJobStatus.ACTIVE : ScheduledJobStatus.COMPLETED);
    entity.setNextFireAt(nextFireAt);
    entity.setCreatedBy("system");
    entity.setUpdatedBy("system");
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    em.persist(entity);
    em.flush();
    if (nextFireAt != null) {
      scheduleInBackend(entity, nextFireAt);
    }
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
    SchedulerJobSupport.validateCommand(scope, command);
  }

  private void applyRule(
      final ScheduledJobDefinitionEntity entity,
      final ScheduleRuleSpec rule,
      final SchedulerScope scope) {
    SchedulerJobSupport.applyRule(entity, rule, scope);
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
    return SchedulerJobSupport.toView(entity, json);
  }

  private static ScheduledJobExecutionView toExecutionView(
      final ScheduledJobExecutionEntity entity) {
    return SchedulerJobSupport.toExecutionView(entity);
  }

  private String writePayload(final @Nullable Map<String, Object> payload) {
    return SchedulerJobSupport.writePayload(payload, json);
  }

  private static String normalizeCode(final @Nullable String raw) {
    return SchedulerJobSupport.normalizeCode(raw);
  }

  private static String managedCode(final String sourceModule, final String businessKey) {
    return SchedulerJobSupport.managedCode(sourceModule, businessKey);
  }

  private static int boundedInt(
      final @Nullable Integer raw, final int fallback, final int min, final int max) {
    return SchedulerJobSupport.boundedInt(raw, fallback, min, max);
  }

  private static void validatePage(final Pageable pageable) {
    SchedulerJobSupport.validatePage(pageable);
  }

  private static Map<String, String> copyWithoutKeyword(
      final @Nullable Map<String, String> filters) {
    if (filters == null || filters.isEmpty()) {
      return Map.of();
    }
    Map<String, String> copy = new LinkedHashMap<>();
    filters.forEach(
        (key, value) -> {
          if (!"keyword".equals(key)) {
            copy.put(key, value);
          }
        });
    return copy;
  }

  private static Predicate buildJobPredicate(
      final CriteriaBuilder cb,
      final Root<ScheduledJobDefinitionEntity> root,
      final WorkspaceScope ws,
      final @Nullable String keyword,
      final ProjectionQuery prepared,
      final Map<String, Expression<?>> expressions) {
    List<Predicate> parts = new ArrayList<>();
    parts.add(cb.isNull(root.get("deletedAt")));
    if (ws.scope() == SchedulerScope.TENANT) {
      parts.add(cb.equal(root.get("scope"), SchedulerScope.TENANT));
      parts.add(cb.equal(root.get("tenantId"), ws.tenantId()));
    }
    if (keyword != null) {
      String pattern = likePattern(keyword);
      parts.add(
          cb.or(
              cb.like(cb.lower(root.get("name")), pattern, '!'),
              cb.like(cb.lower(root.get("code")), pattern, '!'),
              cb.like(cb.lower(cb.coalesce(root.get("description"), "")), pattern, '!')));
    }
    parts.add(prepared.predicate(cb, expressions));
    return cb.and(parts.toArray(Predicate[]::new));
  }

  private static Map<String, Expression<?>> jobQueryExpressions(
      final Root<ScheduledJobDefinitionEntity> root) {
    Map<String, Expression<?>> expressions = new LinkedHashMap<>();
    expressions.put("code", root.get("code"));
    expressions.put("name", root.get("name"));
    expressions.put("description", root.get("description"));
    expressions.put("scope", root.get("scope"));
    expressions.put("sourceModule", root.get("sourceModule"));
    expressions.put("businessKey", root.get("businessKey"));
    expressions.put("handlerType", root.get("handlerType"));
    expressions.put("maxRetries", root.get("maxRetries"));
    expressions.put("retryBackoffSeconds", root.get("retryBackoffSeconds"));
    expressions.put("circuitBreakerThreshold", root.get("circuitBreakerThreshold"));
    expressions.put("consecutiveFailures", root.get("consecutiveFailures"));
    expressions.put("status", root.get("status"));
    expressions.put("nextFireAt", root.get("nextFireAt"));
    expressions.put("lastFireAt", root.get("lastFireAt"));
    expressions.put("lastStatus", root.get("lastStatus"));
    expressions.put("lastError", root.get("lastError"));
    expressions.put("createdBy", root.get("createdBy"));
    expressions.put("createdAt", root.get("createdAt"));
    expressions.put("updatedAt", root.get("updatedAt"));
    return expressions;
  }

  private static Map<String, Expression<?>> executionQueryExpressions(
      final Root<ScheduledJobExecutionEntity> root) {
    Map<String, Expression<?>> expressions = new LinkedHashMap<>();
    expressions.put("status", root.get("status"));
    expressions.put("triggerType", root.get("triggerType"));
    expressions.put("startedAt", root.get("startedAt"));
    expressions.put("scheduledAt", root.get("scheduledAt"));
    expressions.put("finishedAt", root.get("finishedAt"));
    expressions.put("durationMs", root.get("durationMs"));
    expressions.put("attempt", root.get("attempt"));
    expressions.put("resultSummary", root.get("resultSummary"));
    expressions.put("errorMessage", root.get("errorMessage"));
    expressions.put("executorNode", root.get("executorNode"));
    expressions.put("triggeredBy", root.get("triggeredBy"));
    expressions.put("scope", root.get("scope"));
    expressions.put("jobName", root.get("jobName"));
    expressions.put("handlerType", root.get("handlerType"));
    return expressions;
  }

  private static @Nullable String filterValue(
      final @Nullable Map<String, String> filters, final String key) {
    return SchedulerJobSupport.filterValue(filters, key);
  }

  private static String likePattern(final String keyword) {
    return SchedulerJobSupport.likePattern(keyword);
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

  private record TriggerTarget(String id, long generation) {}

  private static @Nullable String trimBounded(final @Nullable String value, final int max) {
    return SchedulerJobSupport.trimBounded(value, max);
  }
}
