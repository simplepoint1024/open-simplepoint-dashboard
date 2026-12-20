package org.simplepoint.plugin.scheduler.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.app.form.api.model.FormScheduleCallbackCommand;
import org.simplepoint.plugin.app.form.api.service.AppFormScheduleCallbackPort;
import org.simplepoint.plugin.content.api.service.ContentLifecycleCallbackPort;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionCommand;
import org.simplepoint.plugin.invoice.api.service.InvoicePatrolCallbackPort;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.notification.api.vo.NotificationDeliveryCommand;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.simplepoint.plugin.scheduler.api.model.ExecutionStatus;
import org.simplepoint.plugin.scheduler.api.model.HolidayPolicy;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobStatus;
import org.simplepoint.plugin.scheduler.api.model.SchedulerScope;
import org.simplepoint.plugin.scheduler.config.SchedulerProperties;
import org.simplepoint.plugin.scheduler.engine.SchedulerDispatchBackend;
import org.simplepoint.plugin.scheduler.engine.SchedulerTaskPayload;
import org.simplepoint.plugin.scheduler.entity.ScheduledJobDefinitionEntity;
import org.simplepoint.plugin.scheduler.entity.ScheduledJobExecutionEntity;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Executes due scheduled tasks with generation fencing, holiday deferral, typed handler dispatch,
 * durable execution history, exponential retry backoff, and circuit breaking.
 */
@Slf4j
@Service
public class SchedulerExecutionService {

  private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

  private final EntityManager em;
  private final SchedulerCalendarService calendars;
  private final SchedulerProperties properties;
  private final ObjectProvider<SchedulerDispatchBackend> backendProvider;
  private final @Nullable NotificationDeliveryService notifications;
  private final @Nullable AppFormScheduleCallbackPort appFormCallbacks;
  private final @Nullable InvoicePatrolCallbackPort invoicePatrolCallbacks;
  private final @Nullable ContentLifecycleCallbackPort contentLifecycleCallbacks;
  private final @Nullable PlatformTransactionManager transactionManager;
  private final ObjectMapper json;

  /** Creates the scheduler task execution coordinator without invoice patrol callback (test convenience). */
  public SchedulerExecutionService(
      final EntityManager em,
      final SchedulerCalendarService calendars,
      final SchedulerProperties properties,
      final ObjectProvider<SchedulerDispatchBackend> backendProvider,
      @Nullable final NotificationDeliveryService notifications,
      @Nullable final AppFormScheduleCallbackPort appFormCallbacks) {
    this(
        em,
        calendars,
        properties,
        backendProvider,
        notifications,
        appFormCallbacks,
        null,
        null,
        null);
  }

  /** Creates the scheduler task execution coordinator without an explicit transaction manager (test convenience). */
  public SchedulerExecutionService(
      final EntityManager em,
      final SchedulerCalendarService calendars,
      final SchedulerProperties properties,
      final ObjectProvider<SchedulerDispatchBackend> backendProvider,
      @Nullable final NotificationDeliveryService notifications,
      @Nullable final AppFormScheduleCallbackPort appFormCallbacks,
      @Nullable final InvoicePatrolCallbackPort invoicePatrolCallbacks) {
    this(
        em,
        calendars,
        properties,
        backendProvider,
        notifications,
        appFormCallbacks,
        invoicePatrolCallbacks,
        null,
        null);
  }

  /** Creates the scheduler task execution coordinator without content lifecycle callback (test convenience). */
  public SchedulerExecutionService(
      final EntityManager em,
      final SchedulerCalendarService calendars,
      final SchedulerProperties properties,
      final ObjectProvider<SchedulerDispatchBackend> backendProvider,
      @Nullable final NotificationDeliveryService notifications,
      @Nullable final AppFormScheduleCallbackPort appFormCallbacks,
      @Nullable final InvoicePatrolCallbackPort invoicePatrolCallbacks,
      @Nullable final PlatformTransactionManager transactionManager) {
    this(
        em,
        calendars,
        properties,
        backendProvider,
        notifications,
        appFormCallbacks,
        invoicePatrolCallbacks,
        null,
        transactionManager);
  }

  /** Creates the scheduler task execution coordinator with module-owned transaction boundaries. */
  @Autowired
  public SchedulerExecutionService(
      final EntityManager em,
      final SchedulerCalendarService calendars,
      final SchedulerProperties properties,
      final ObjectProvider<SchedulerDispatchBackend> backendProvider,
      @Autowired(required = false) @Nullable final NotificationDeliveryService notifications,
      @Autowired(required = false) @Nullable final AppFormScheduleCallbackPort appFormCallbacks,
      @Autowired(required = false) @Nullable final InvoicePatrolCallbackPort invoicePatrolCallbacks,
      @Autowired(required = false) @Nullable
          final ContentLifecycleCallbackPort contentLifecycleCallbacks,
      @Autowired(required = false) @Nullable final PlatformTransactionManager transactionManager) {
    this.em = em;
    this.calendars = calendars;
    this.properties = properties;
    this.backendProvider = backendProvider;
    this.notifications = notifications;
    this.appFormCallbacks = appFormCallbacks;
    this.invoicePatrolCallbacks = invoicePatrolCallbacks;
    this.contentLifecycleCallbacks = contentLifecycleCallbacks;
    this.transactionManager = transactionManager;
    this.json = new ObjectMapper();
  }

  /**
   * Entry point called by db-scheduler worker threads or manual triggers.
   *
   * <p>Uses short {@link TransactionTemplate} phases so all outbound remote RPC/HTTP callbacks
   * (work calendars, invoice red-flush patrols, APP form callbacks, and notifications) execute
   * strictly outside database transactions and {@code PESSIMISTIC_WRITE} row locks.
   */
  public void executeTask(final SchedulerTaskPayload payload, final Instant scheduledAt) {
    if (payload == null || payload.jobId() == null) {
      return;
    }
    boolean manual = "MANUAL".equalsIgnoreCase(payload.triggerType());

    // Phase 0 (short read tx): check existence/generation and read calendar coordinates.
    CalendarProbe probe =
        inReadTx(
            () -> {
              ScheduledJobDefinitionEntity job =
                  em.find(ScheduledJobDefinitionEntity.class, payload.jobId());
              if (job == null || job.getDeletedAt() != null) {
                return null;
              }
              if (!manual
                  && (job.getStatus() != ScheduledJobStatus.ACTIVE
                      || payload.generation() != job.getGeneration())) {
                return null;
              }
              return new CalendarProbe(job.getTenantId(), job.getCalendarCode());
            });
    if (probe == null) {
      return;
    }

    // Resolve optional remote work calendar strictly outside any DB transaction or lock.
    WorkCalendarSnapshot calendar =
        probe.calendarCode() == null || probe.calendarCode().isBlank()
            ? null
            : calendars.resolve(probe.tenantId(), probe.calendarCode());

    SchedulerDispatchBackend backend = backendProvider.getIfAvailable();
    String node = backend == null ? "local" : backend.nodeName();

    // Phase 1 (short write tx): lock job row, evaluate holiday deferral, insert RUNNING execution.
    ClaimedExecution claimed =
        inWriteTx(() -> claimExecution(payload, scheduledAt, manual, calendar, backend, node));
    if (claimed == null) {
      return;
    }

    // Phase 2 (OUTSIDE any DB transaction / row lock): dispatch handler and remote callbacks.
    HandlerOutcome outcome = invokeHandlerOutsideTx(claimed, scheduledAt, payload.attempt());

    // Phase 3 (short write tx): finalize execution log and advance job schedule / circuit breaker.
    CircuitAlertContext circuitAlert =
        inWriteTx(
            () ->
                finalizeExecution(
                    claimed, payload, manual, calendar, backend, outcome));

    // Phase 4 (OUTSIDE any DB transaction): deliver circuit-open notification if tripped.
    if (circuitAlert != null) {
      notifyCircuitOpen(circuitAlert);
    }
  }

  private @Nullable ClaimedExecution claimExecution(
      final SchedulerTaskPayload payload,
      final Instant scheduledAt,
      final boolean manual,
      final @Nullable WorkCalendarSnapshot calendar,
      final @Nullable SchedulerDispatchBackend backend,
      final String node) {
    ScheduledJobDefinitionEntity job =
        em.find(ScheduledJobDefinitionEntity.class, payload.jobId(), LockModeType.PESSIMISTIC_WRITE);
    if (job == null || job.getDeletedAt() != null) {
      return null;
    }
    if (!manual) {
      if (job.getStatus() != ScheduledJobStatus.ACTIVE) {
        return null;
      }
      if (payload.generation() != job.getGeneration()) {
        // Stale generation from an older update or pause/resume cycle.
        return null;
      }
    }

    Instant startedAt = Instant.now();
    String executionId = UUID.randomUUID().toString();
    ScheduleRuleSpec rule = toRuleSpec(job);

    // Holiday policy evaluation for scheduled runs (manual triggers bypass holiday skip).
    if (!manual && calendar != null && rule.holidayPolicy() != HolidayPolicy.RUN) {
      var zone = ScheduleCalculator.validateRule(rule, job.getScope());
      ZonedDateTime zonedNow = scheduledAt.atZone(zone);
      if (!ScheduleCalculator.isWorkday(zonedNow.toLocalDate(), calendar)) {
        String note;
        Instant nextAt;
        if (rule.holidayPolicy() == HolidayPolicy.NEXT_WORKDAY) {
          nextAt = ScheduleCalculator.deferToNextWorkday(zonedNow, calendar).toInstant();
          note = "非工作日，已顺延至下一工作日: " + nextAt;
        } else {
          nextAt =
              ScheduleCalculator.nextFireTime(rule, startedAt, calendar, job.getScope())
                  .orElse(null);
          note = "非工作日，按节假日策略跳过本次执行";
        }
        persistExecution(
            executionId,
            job,
            "SCHEDULED",
            scheduledAt,
            startedAt,
            Instant.now(),
            payload.attempt(),
            ExecutionStatus.SKIPPED,
            note,
            null,
            node,
            payload.triggeredBy());
        job.setLastFireAt(startedAt);
        job.setLastStatus(ExecutionStatus.SKIPPED);
        job.setNextFireAt(nextAt);
        if (nextAt == null && job.getScheduleMode() == ScheduleMode.ONCE) {
          job.setStatus(ScheduledJobStatus.COMPLETED);
        }
        job.setUpdatedAt(Instant.now());
        em.merge(job);
        if (nextAt != null && backend != null) {
          scheduleAfterCommit(
              backend,
              job.getId(),
              new SchedulerTaskPayload(job.getId(), job.getGeneration(), "SCHEDULED", 1, null),
              nextAt);
        }
        return null;
      }
    }

    persistExecution(
        executionId,
        job,
        manual ? "MANUAL" : "SCHEDULED",
        scheduledAt,
        startedAt,
        null,
        payload.attempt(),
        ExecutionStatus.RUNNING,
        null,
        null,
        node,
        payload.triggeredBy());
    job.setLastFireAt(startedAt);
    job.setLastStatus(ExecutionStatus.RUNNING);
    job.setUpdatedAt(startedAt);
    em.merge(job);
    em.flush();

    return new ClaimedExecution(
        executionId,
        job.getId(),
        job.getScope(),
        job.getTenantId(),
        job.getName(),
        job.getDescription(),
        job.getHandlerType(),
        job.getPayloadJson(),
        job.getSourceRecordId(),
        job.getCreatedBy(),
        job.getGeneration(),
        job.getMaxRetries(),
        startedAt,
        node);
  }

  private HandlerOutcome invokeHandlerOutsideTx(
      final ClaimedExecution claimed, final Instant scheduledAt, final int attempt) {
    try {
      String summary = dispatchHandler(claimed, scheduledAt);
      return new HandlerOutcome(ExecutionStatus.SUCCEEDED, summary, null, false);
    } catch (TerminalJobCancelledException cancelled) {
      String errorMessage = truncate(cancelled.getMessage(), 950);
      log.info(
          "Scheduled job permanently cancelled by callback: jobId={}, name={}, reason={}",
          claimed.jobId(),
          claimed.name(),
          errorMessage);
      return new HandlerOutcome(ExecutionStatus.FAILED, null, errorMessage, true);
    } catch (RuntimeException failure) {
      String errorMessage = truncate(failure.getMessage(), 950);
      if (errorMessage == null || errorMessage.isBlank()) {
        errorMessage = failure.getClass().getSimpleName();
      }
      log.warn(
          "Scheduled job execution failed: jobId={}, name={}, attempt={}, error={}",
          claimed.jobId(),
          claimed.name(),
          attempt,
          errorMessage);
      return new HandlerOutcome(ExecutionStatus.FAILED, null, errorMessage, false);
    }
  }

  private @Nullable CircuitAlertContext finalizeExecution(
      final ClaimedExecution claimed,
      final SchedulerTaskPayload payload,
      final boolean manual,
      final @Nullable WorkCalendarSnapshot calendar,
      final @Nullable SchedulerDispatchBackend backend,
      final HandlerOutcome outcome) {
    ScheduledJobDefinitionEntity job =
        em.find(ScheduledJobDefinitionEntity.class, claimed.jobId(), LockModeType.PESSIMISTIC_WRITE);
    Instant finishedAt = Instant.now();
    int effectiveMaxRetries = job != null ? job.getMaxRetries() : claimed.maxRetries();
    boolean generationUnchanged =
        job != null
            && job.getDeletedAt() == null
            && job.getGeneration() == claimed.generation()
            && job.getStatus() == ScheduledJobStatus.ACTIVE;
    boolean circuitTripped =
        !manual
            && generationUnchanged
            && !outcome.terminalCancelled()
            && outcome.status() == ExecutionStatus.FAILED
            && (job.getConsecutiveFailures() + 1) >= job.getCircuitBreakerThreshold();
    boolean willRetry =
        !manual
            && generationUnchanged
            && !circuitTripped
            && !outcome.terminalCancelled()
            && outcome.status() == ExecutionStatus.FAILED
            && payload.attempt() <= effectiveMaxRetries;
    ExecutionStatus recordedStatus = willRetry ? ExecutionStatus.RETRYING : outcome.status();

    ScheduledJobExecutionEntity executionRow =
        em.find(ScheduledJobExecutionEntity.class, claimed.executionId());
    if (executionRow != null) {
      executionRow.setFinishedAt(finishedAt);
      executionRow.setDurationMs(
          Math.max(0L, Duration.between(claimed.startedAt(), finishedAt).toMillis()));
      executionRow.setStatus(recordedStatus);
      executionRow.setResultSummary(truncate(outcome.summary(), 500));
      executionRow.setErrorMessage(truncate(outcome.errorMessage(), 950));
      em.merge(executionRow);
    } else if (job != null) {
      persistExecution(
          claimed.executionId(),
          job,
          manual ? "MANUAL" : "SCHEDULED",
          finishedAt,
          claimed.startedAt(),
          finishedAt,
          payload.attempt(),
          recordedStatus,
          outcome.summary(),
          outcome.errorMessage(),
          claimed.node(),
          payload.triggeredBy());
    }

    if (job == null || job.getDeletedAt() != null) {
      return null;
    }

    job.setLastFireAt(claimed.startedAt());
    job.setLastStatus(recordedStatus);
    job.setLastError(outcome.status() == ExecutionStatus.SUCCEEDED ? null : outcome.errorMessage());
    job.setUpdatedAt(finishedAt);

    CircuitAlertContext circuitAlert = null;

    if (outcome.terminalCancelled()) {
      job.setStatus(ScheduledJobStatus.CANCELLED);
      job.setNextFireAt(null);
      job.setGeneration(job.getGeneration() + 1L);
      if (backend != null) {
        cancelAfterCommit(backend, job.getId());
      }
    } else if (outcome.status() == ExecutionStatus.SUCCEEDED) {
      job.setConsecutiveFailures(0);
      if (!manual && generationUnchanged) {
        advanceAfterRun(job, toRuleSpec(job), calendar, finishedAt, backend);
      }
    } else if (!manual && generationUnchanged) {
      int failures = job.getConsecutiveFailures() + 1;
      job.setConsecutiveFailures(failures);
      if (failures >= job.getCircuitBreakerThreshold()) {
        job.setStatus(ScheduledJobStatus.CIRCUIT_OPEN);
        job.setNextFireAt(null);
        circuitAlert =
            new CircuitAlertContext(
                job.getId(),
                job.getName(),
                job.getTenantId(),
                job.getCreatedBy(),
                failures,
                claimed.executionId(),
                outcome.errorMessage());
      } else if (willRetry) {
        long backoff =
            (long) job.getRetryBackoffSeconds() * (1L << Math.min(payload.attempt() - 1, 6));
        Instant retryAt = finishedAt.plusSeconds(Math.min(backoff, 3600L));
        job.setNextFireAt(retryAt);
        if (backend != null) {
          scheduleAfterCommit(
              backend,
              job.getId(),
              new SchedulerTaskPayload(
                  job.getId(), job.getGeneration(), "SCHEDULED", payload.attempt() + 1, null),
              retryAt);
        }
      } else {
        advanceAfterRun(job, toRuleSpec(job), calendar, finishedAt, backend);
      }
    }
    em.merge(job);
    return circuitAlert;
  }

  private void advanceAfterRun(
      final ScheduledJobDefinitionEntity job,
      final ScheduleRuleSpec rule,
      final @Nullable WorkCalendarSnapshot calendar,
      final Instant finishedAt,
      final @Nullable SchedulerDispatchBackend backend) {
    if (job.getScheduleMode() == ScheduleMode.ONCE) {
      job.setStatus(ScheduledJobStatus.COMPLETED);
      job.setNextFireAt(null);
      return;
    }
    Instant nextAt =
        ScheduleCalculator.nextFireTime(rule, finishedAt, calendar, job.getScope()).orElse(null);
    job.setNextFireAt(nextAt);
    if (nextAt == null) {
      job.setStatus(ScheduledJobStatus.COMPLETED);
      return;
    }
    if (backend != null) {
      scheduleAfterCommit(
          backend,
          job.getId(),
          new SchedulerTaskPayload(job.getId(), job.getGeneration(), "SCHEDULED", 1, null),
          nextAt);
    }
  }

  private String dispatchHandler(
      final ClaimedExecution claimed, final Instant scheduledAt) {
    Map<String, Object> payload = readPayload(claimed.payloadJson());
    return switch (claimed.handlerType()) {
      case NOTIFICATION_DISPATCH -> dispatchNotification(claimed, payload);
      case APP_FORM_CALLBACK -> dispatchAppFormCallback(claimed, scheduledAt, payload);
      case PLATFORM_BUILTIN -> dispatchPlatformBuiltin(claimed, payload);
      case INVOICE_RED_FLUSH_PATROL -> dispatchInvoiceRedFlushPatrol(claimed);
      case CONTENT_LIFECYCLE -> dispatchContentLifecycle(claimed, payload);
    };
  }

  private String dispatchNotification(
      final ClaimedExecution claimed, final Map<String, Object> payload) {
    if (notifications == null) {
      throw new IllegalStateException("Notification delivery service is unavailable");
    }
    String title = stringVal(payload.get("title"), claimed.name());
    String content =
        stringVal(
            payload.get("content"),
            claimed.description() != null ? claimed.description() : claimed.name());
    String priorityRaw = stringVal(payload.get("priority"), "NORMAL").toUpperCase();
    NotificationPriority priority = NotificationPriority.valueOf(priorityRaw);
    String linkUrl = stringVal(payload.get("linkUrl"), "/scheduler/jobs");
    List<String> recipients = extractRecipients(payload);
    if (recipients.isEmpty() && claimed.createdBy() != null && !claimed.createdBy().isBlank()) {
      recipients = List.of(claimed.createdBy());
    }
    if (recipients.isEmpty()) {
      throw new IllegalArgumentException("Notification job requires at least one recipient userId");
    }
    for (String recipient : recipients) {
      notifications.deliver(
          new NotificationDeliveryCommand(
              "scheduler",
              "scheduler:" + claimed.executionId() + ":" + recipient,
              recipient,
              title,
              content,
              linkUrl,
              priority,
              null,
              claimed.tenantId()));
    }
    return "已向 " + recipients.size() + " 位用户发送定时站内通知";
  }

  private String dispatchAppFormCallback(
      final ClaimedExecution claimed,
      final Instant scheduledAt,
      final Map<String, Object> payload) {
    if (appFormCallbacks == null) {
      throw new IllegalStateException("APP form schedule callback service is unavailable");
    }
    String applicationId = requireString(payload, "applicationId");
    String pageId = requireString(payload, "pageId");
    String formId = stringVal(payload.get("formId"), null);
    Integer formVersion =
        payload.get("formVersion") instanceof Number n ? n.intValue() : null;
    String recordId = stringVal(payload.get("recordId"), claimed.sourceRecordId());
    String submissionId = stringVal(payload.get("submissionId"), null);
    String triggerKey = requireString(payload, "triggerKey");
    String callbackKind = stringVal(payload.get("callbackKind"), "RECORD_STEP");
    String actorId = stringVal(payload.get("actorId"), claimed.createdBy());
    Map<String, String> params = new LinkedHashMap<>();
    if (payload.get("parameters") instanceof Map<?, ?> rawMap) {
      rawMap.forEach(
          (k, v) -> {
            if (k != null && v != null) {
              params.put(k.toString(), v.toString());
            }
          });
    }
    var result =
        appFormCallbacks.onScheduleTriggered(
            new FormScheduleCallbackCommand(
                claimed.executionId(),
                claimed.jobId(),
                claimed.tenantId(),
                applicationId,
                pageId,
                formId,
                formVersion,
                recordId,
                submissionId,
                triggerKey,
                callbackKind,
                actorId,
                scheduledAt,
                params));
    if (result == null || !result.succeeded()) {
      String message =
          result != null && result.summary() != null
              ? result.summary()
              : "APP form scheduled callback returned unsuccessful result";
      if (result != null && result.cancelJob()) {
        throw new TerminalJobCancelledException(message);
      }
      throw new IllegalStateException(message);
    }
    return result.summary() != null ? result.summary() : "APP 表单定时回调执行成功";
  }

  private String dispatchPlatformBuiltin(
      final ClaimedExecution claimed, final Map<String, Object> payload) {
    if (claimed.scope() != SchedulerScope.PLATFORM) {
      throw new IllegalStateException("PLATFORM_BUILTIN handler is restricted to PLATFORM scope");
    }
    String taskKey = stringVal(payload.get("taskKey"), "scheduler.heartbeat.ping");
    return switch (taskKey) {
      case "scheduler.heartbeat.ping" -> "平台调度中心心跳自检正常";
      case "scheduler.execution.prune" -> {
        int days =
            payload.get("retentionDays") instanceof Number n
                ? Math.max(1, Math.min(3650, n.intValue()))
                : properties.getDefaultExecutionRetentionDays();
        Instant cutoff = Instant.now().minus(Duration.ofDays(days));
        int deleted =
            inWriteTx(
                () ->
                    em.createQuery(
                            "delete from ScheduledJobExecutionEntity e where e.startedAt < :cutoff")
                        .setParameter("cutoff", cutoff)
                        .executeUpdate());
        yield "已清理 " + days + " 天前的执行日志 " + deleted + " 条";
      }
      default ->
          throw new IllegalArgumentException("Unsupported platform built-in taskKey: " + taskKey);
    };
  }

  private String dispatchInvoiceRedFlushPatrol(final ClaimedExecution claimed) {
    if (invoicePatrolCallbacks == null) {
      throw new IllegalStateException("Invoice red-flush patrol callback service is unavailable");
    }
    if (claimed.tenantId() == null || claimed.tenantId().isBlank()) {
      throw new IllegalStateException("INVOICE_RED_FLUSH_PATROL requires a tenant-scoped job");
    }
    var result =
        invoicePatrolCallbacks.executeRedFlushPatrol(
            new InvoicePatrolExecutionCommand(
                claimed.tenantId(), claimed.jobId(), claimed.executionId(), claimed.payloadJson()));
    if (result == null) {
      return "发票红冲定时巡检执行完成";
    }
    if (result.summary() != null && !result.summary().isBlank()) {
      return result.summary();
    }
    return "发票红冲巡检完成：扫描 "
        + result.scannedCount()
        + " 张，核验通过 "
        + result.verifiedCount()
        + " 张，风险标记 "
        + result.riskFlaggedCount()
        + " 张，新增预警 "
        + result.alertsCreatedCount()
        + " 条，失败 "
        + result.failedCount()
        + " 张";
  }

  private String dispatchContentLifecycle(
      final ClaimedExecution claimed, final Map<String, Object> payload) {
    if (contentLifecycleCallbacks == null) {
      throw new IllegalStateException("Content lifecycle callback service is unavailable");
    }
    String contentType = requireString(payload, "contentType");
    String contentId = stringVal(payload.get("contentId"), claimed.sourceRecordId());
    if (contentId == null || contentId.isBlank()) {
      throw new IllegalArgumentException(
          "Missing required scheduler callback parameter: contentId");
    }
    String action = requireString(payload, "action");
    Map<String, Object> result =
        contentLifecycleCallbacks.executeScheduledLifecycle(
            claimed.tenantId(), contentType, contentId, action);
    if (result == null || result.isEmpty()) {
      return "企业内容生命周期任务执行完成: " + contentType + "/" + action;
    }
    String summary = stringVal(result.get("summary"), null);
    if (summary != null) {
      return summary;
    }
    Object status = result.get("status");
    return "企业内容生命周期任务执行完成 ("
        + contentType
        + "/"
        + action
        + "): "
        + (status == null ? "OK" : status);
  }

  private void persistExecution(
      final String executionId,
      final ScheduledJobDefinitionEntity job,
      final String triggerType,
      final Instant scheduledAt,
      final Instant startedAt,
      final @Nullable Instant finishedAt,
      final int attempt,
      final ExecutionStatus status,
      final @Nullable String summary,
      final @Nullable String errorMessage,
      final String node,
      final @Nullable String triggeredBy) {
    ScheduledJobExecutionEntity row = new ScheduledJobExecutionEntity();
    row.setId(executionId);
    row.setJobId(job.getId());
    row.setScope(job.getScope());
    row.setTenantId(job.getTenantId());
    row.setJobName(job.getName());
    row.setHandlerType(job.getHandlerType());
    row.setTriggerType(triggerType);
    row.setScheduledAt(scheduledAt);
    row.setStartedAt(startedAt);
    row.setFinishedAt(finishedAt);
    row.setDurationMs(
        finishedAt == null ? null : Math.max(0L, Duration.between(startedAt, finishedAt).toMillis()));
    row.setAttempt(attempt);
    row.setStatus(status);
    row.setResultSummary(truncate(summary, 500));
    row.setErrorMessage(truncate(errorMessage, 950));
    row.setExecutorNode(truncate(node, 120));
    row.setTriggeredBy(triggeredBy);
    em.persist(row);
  }

  /** Schedules a db-scheduler task after transaction commit so workers always see committed rows. */
  static void scheduleAfterCommit(
      final SchedulerDispatchBackend backend,
      final String instanceId,
      final SchedulerTaskPayload payload,
      final Instant fireAt) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              backend.schedule(instanceId, payload, fireAt);
            }
          });
    } else {
      backend.schedule(instanceId, payload, fireAt);
    }
  }

  /** Cancels a db-scheduler task after transaction commit so rollbacks never drop live timers. */
  static void cancelAfterCommit(final SchedulerDispatchBackend backend, final String instanceId) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              backend.cancel(instanceId);
            }
          });
    } else {
      backend.cancel(instanceId);
    }
  }

  static ScheduleRuleSpec toRuleSpec(final ScheduledJobDefinitionEntity job) {
    return new ScheduleRuleSpec(
        job.getScheduleMode(),
        job.getFireAt(),
        job.getCronExpression(),
        job.getIntervalSeconds(),
        job.getTimeZone(),
        job.getCalendarCode(),
        job.getHolidayPolicy(),
        job.getStartAt(),
        job.getEndAt());
  }

  private Map<String, Object> readPayload(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return Map.of();
    }
    try {
      return json.readValue(raw, MAP_TYPE);
    } catch (Exception error) {
      throw new IllegalStateException("Corrupted scheduler job payload JSON", error);
    }
  }

  private static List<String> extractRecipients(final Map<String, Object> payload) {
    Object raw = payload.get("recipientUserIds");
    if (raw instanceof List<?> list) {
      return list.stream()
          .filter(item -> item != null && !item.toString().isBlank())
          .map(item -> item.toString().trim())
          .distinct()
          .limit(50)
          .toList();
    }
    Object single = payload.get("recipientUserId");
    if (single != null && !single.toString().isBlank()) {
      return List.of(single.toString().trim());
    }
    return List.of();
  }

  private static String requireString(final Map<String, Object> payload, final String key) {
    String val = stringVal(payload.get(key), null);
    if (val == null || val.isBlank()) {
      throw new IllegalArgumentException("Missing required scheduler callback parameter: " + key);
    }
    return val;
  }

  private static String stringVal(final @Nullable Object raw, final @Nullable String fallback) {
    if (raw == null) {
      return fallback;
    }
    String text = raw.toString().trim();
    return text.isEmpty() ? fallback : text;
  }

  private void notifyCircuitOpen(final CircuitAlertContext alert) {
    if (notifications == null || alert.createdBy() == null || alert.createdBy().isBlank()) {
      return;
    }
    try {
      notifications.deliver(
          new NotificationDeliveryCommand(
              "scheduler",
              "scheduler:circuit-open:" + alert.executionId() + ":" + alert.createdBy().trim(),
              alert.createdBy().trim(),
              "【定时任务已熔断】" + alert.jobName(),
              "定时任务「"
                  + alert.jobName()
                  + "」连续失败 "
                  + alert.consecutiveFailures()
                  + " 次，已自动熔断暂停调度。最近错误："
                  + (alert.errorMessage() == null || alert.errorMessage().isBlank()
                      ? "未知错误"
                      : alert.errorMessage()),
              "/scheduler/jobs",
              NotificationPriority.HIGH,
              null,
              alert.tenantId()));
    } catch (RuntimeException warning) {
      log.warn(
          "Failed to deliver circuit-open alert for jobId={}: {}",
          alert.jobId(),
          warning.getMessage());
    }
  }

  private <T> @Nullable T inReadTx(final Supplier<T> supplier) {
    if (transactionManager == null) {
      return supplier.get();
    }
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setReadOnly(true);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    return template.execute(status -> supplier.get());
  }

  private <T> @Nullable T inWriteTx(final Supplier<T> supplier) {
    if (transactionManager == null) {
      return supplier.get();
    }
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setReadOnly(false);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    return template.execute(status -> supplier.get());
  }

  private static String truncate(final @Nullable String text, final int max) {
    if (text == null) {
      return null;
    }
    return text.length() <= max ? text : text.substring(0, max);
  }

  private record CalendarProbe(@Nullable String tenantId, @Nullable String calendarCode) {}

  private record ClaimedExecution(
      String executionId,
      String jobId,
      SchedulerScope scope,
      @Nullable String tenantId,
      String name,
      @Nullable String description,
      ScheduledJobHandlerType handlerType,
      @Nullable String payloadJson,
      @Nullable String sourceRecordId,
      @Nullable String createdBy,
      long generation,
      int maxRetries,
      Instant startedAt,
      String node) {}

  private record HandlerOutcome(
      ExecutionStatus status,
      @Nullable String summary,
      @Nullable String errorMessage,
      boolean terminalCancelled) {}

  private record CircuitAlertContext(
      String jobId,
      String jobName,
      @Nullable String tenantId,
      @Nullable String createdBy,
      int consecutiveFailures,
      String executionId,
      @Nullable String errorMessage) {}

  private static final class TerminalJobCancelledException extends RuntimeException {
    TerminalJobCancelledException(final String message) {
      super(message);
    }
  }
}
