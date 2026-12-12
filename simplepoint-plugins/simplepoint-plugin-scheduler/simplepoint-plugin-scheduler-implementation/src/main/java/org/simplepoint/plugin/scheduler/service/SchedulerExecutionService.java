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
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.app.form.api.model.FormScheduleCallbackCommand;
import org.simplepoint.plugin.app.form.api.service.AppFormScheduleCallbackPort;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.notification.api.vo.NotificationDeliveryCommand;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.simplepoint.plugin.scheduler.api.model.ExecutionStatus;
import org.simplepoint.plugin.scheduler.api.model.HolidayPolicy;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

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
  private final ObjectMapper json;

  /** Creates the scheduler task execution coordinator. */
  @Autowired
  public SchedulerExecutionService(
      final EntityManager em,
      final SchedulerCalendarService calendars,
      final SchedulerProperties properties,
      final ObjectProvider<SchedulerDispatchBackend> backendProvider,
      @Autowired(required = false) @Nullable final NotificationDeliveryService notifications,
      @Autowired(required = false) @Nullable final AppFormScheduleCallbackPort appFormCallbacks) {
    this.em = em;
    this.calendars = calendars;
    this.properties = properties;
    this.backendProvider = backendProvider;
    this.notifications = notifications;
    this.appFormCallbacks = appFormCallbacks;
    this.json = new ObjectMapper();
  }

  /** Entry point called by db-scheduler worker threads when a scheduled or manual task fires. */
  @Transactional(rollbackFor = Exception.class)
  public void executeTask(final SchedulerTaskPayload payload, final Instant scheduledAt) {
    if (payload == null || payload.jobId() == null) {
      return;
    }
    ScheduledJobDefinitionEntity job =
        em.find(ScheduledJobDefinitionEntity.class, payload.jobId(), LockModeType.PESSIMISTIC_WRITE);
    if (job == null || job.getDeletedAt() != null) {
      return;
    }
    boolean manual = "MANUAL".equalsIgnoreCase(payload.triggerType());
    if (!manual) {
      if (job.getStatus() != ScheduledJobStatus.ACTIVE) {
        return;
      }
      if (payload.generation() != job.getGeneration()) {
        // Stale generation from an older update or pause/resume cycle.
        return;
      }
    }

    Instant startedAt = Instant.now();
    String executionId = UUID.randomUUID().toString();
    SchedulerDispatchBackend backend = backendProvider.getIfAvailable();
    String node = backend == null ? "local" : backend.nodeName();

    ScheduleRuleSpec rule = toRuleSpec(job);
    WorkCalendarSnapshot calendar = calendars.resolve(job.getTenantId(), job.getCalendarCode());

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
        return;
      }
    }

    ExecutionStatus status;
    String summary = null;
    String errorMessage = null;
    boolean terminalCancelled = false;
    try {
      summary = dispatchHandler(job, executionId, scheduledAt);
      status = ExecutionStatus.SUCCEEDED;
    } catch (TerminalJobCancelledException cancelled) {
      status = ExecutionStatus.FAILED;
      terminalCancelled = true;
      errorMessage = truncate(cancelled.getMessage(), 950);
      log.info(
          "Scheduled job permanently cancelled by callback: jobId={}, name={}, reason={}",
          job.getId(),
          job.getName(),
          errorMessage);
    } catch (RuntimeException failure) {
      status = ExecutionStatus.FAILED;
      errorMessage = truncate(failure.getMessage(), 950);
      if (errorMessage == null || errorMessage.isBlank()) {
        errorMessage = failure.getClass().getSimpleName();
      }
      log.warn(
          "Scheduled job execution failed: jobId={}, name={}, attempt={}, error={}",
          job.getId(),
          job.getName(),
          payload.attempt(),
          errorMessage);
    }

    Instant finishedAt = Instant.now();
    boolean willRetry =
        !manual
            && !terminalCancelled
            && status == ExecutionStatus.FAILED
            && payload.attempt() <= job.getMaxRetries();
    ExecutionStatus recordedStatus = willRetry ? ExecutionStatus.RETRYING : status;

    persistExecution(
        executionId,
        job,
        manual ? "MANUAL" : "SCHEDULED",
        scheduledAt,
        startedAt,
        finishedAt,
        payload.attempt(),
        recordedStatus,
        summary,
        errorMessage,
        node,
        payload.triggeredBy());

    job.setLastFireAt(startedAt);
    job.setLastStatus(recordedStatus);
    job.setLastError(status == ExecutionStatus.SUCCEEDED ? null : errorMessage);
    job.setUpdatedAt(finishedAt);

    if (terminalCancelled) {
      job.setStatus(ScheduledJobStatus.CANCELLED);
      job.setNextFireAt(null);
      job.setGeneration(job.getGeneration() + 1L);
      if (backend != null) {
        cancelAfterCommit(backend, job.getId());
      }
    } else if (status == ExecutionStatus.SUCCEEDED) {
      job.setConsecutiveFailures(0);
      if (!manual) {
        advanceAfterRun(job, rule, calendar, finishedAt, backend);
      }
    } else if (!manual) {
      int failures = job.getConsecutiveFailures() + 1;
      job.setConsecutiveFailures(failures);
      if (failures >= job.getCircuitBreakerThreshold()) {
        job.setStatus(ScheduledJobStatus.CIRCUIT_OPEN);
        job.setNextFireAt(null);
        notifyCircuitOpen(job, executionId, errorMessage);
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
        advanceAfterRun(job, rule, calendar, finishedAt, backend);
      }
    }
    em.merge(job);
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
      final ScheduledJobDefinitionEntity job,
      final String executionId,
      final Instant scheduledAt) {
    Map<String, Object> payload = readPayload(job.getPayloadJson());
    return switch (job.getHandlerType()) {
      case NOTIFICATION_DISPATCH -> dispatchNotification(job, executionId, payload);
      case APP_FORM_CALLBACK -> dispatchAppFormCallback(job, executionId, scheduledAt, payload);
      case PLATFORM_BUILTIN -> dispatchPlatformBuiltin(job, payload);
    };
  }

  private String dispatchNotification(
      final ScheduledJobDefinitionEntity job,
      final String executionId,
      final Map<String, Object> payload) {
    if (notifications == null) {
      throw new IllegalStateException("Notification delivery service is unavailable");
    }
    String title = stringVal(payload.get("title"), job.getName());
    String content =
        stringVal(payload.get("content"), job.getDescription() != null ? job.getDescription() : job.getName());
    String priorityRaw = stringVal(payload.get("priority"), "NORMAL").toUpperCase();
    NotificationPriority priority = NotificationPriority.valueOf(priorityRaw);
    String linkUrl = stringVal(payload.get("linkUrl"), "/scheduler/jobs");
    List<String> recipients = extractRecipients(payload);
    if (recipients.isEmpty() && job.getCreatedBy() != null && !job.getCreatedBy().isBlank()) {
      recipients = List.of(job.getCreatedBy());
    }
    if (recipients.isEmpty()) {
      throw new IllegalArgumentException("Notification job requires at least one recipient userId");
    }
    for (String recipient : recipients) {
      notifications.deliver(
          new NotificationDeliveryCommand(
              "scheduler",
              "scheduler:" + executionId + ":" + recipient,
              recipient,
              title,
              content,
              linkUrl,
              priority,
              null,
              job.getTenantId()));
    }
    return "已向 " + recipients.size() + " 位用户发送定时站内通知";
  }

  private String dispatchAppFormCallback(
      final ScheduledJobDefinitionEntity job,
      final String executionId,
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
    String recordId = stringVal(payload.get("recordId"), job.getSourceRecordId());
    String submissionId = stringVal(payload.get("submissionId"), null);
    String triggerKey = requireString(payload, "triggerKey");
    String callbackKind = stringVal(payload.get("callbackKind"), "RECORD_STEP");
    String actorId = stringVal(payload.get("actorId"), job.getCreatedBy());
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
                executionId,
                job.getId(),
                job.getTenantId(),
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
      final ScheduledJobDefinitionEntity job, final Map<String, Object> payload) {
    if (job.getScope() != SchedulerScope.PLATFORM) {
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
            em.createQuery("delete from ScheduledJobExecutionEntity e where e.startedAt < :cutoff")
                .setParameter("cutoff", cutoff)
                .executeUpdate();
        yield "已清理 " + days + " 天前的执行日志 " + deleted + " 条";
      }
      default ->
          throw new IllegalArgumentException("Unsupported platform built-in taskKey: " + taskKey);
    };
  }

  private void persistExecution(
      final String executionId,
      final ScheduledJobDefinitionEntity job,
      final String triggerType,
      final Instant scheduledAt,
      final Instant startedAt,
      final Instant finishedAt,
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
    row.setDurationMs(Math.max(0L, Duration.between(startedAt, finishedAt).toMillis()));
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

  private void notifyCircuitOpen(
      final ScheduledJobDefinitionEntity job,
      final String executionId,
      final @Nullable String errorMessage) {
    if (notifications == null || job.getCreatedBy() == null || job.getCreatedBy().isBlank()) {
      return;
    }
    try {
      notifications.deliver(
          new NotificationDeliveryCommand(
              "scheduler",
              "scheduler:circuit-open:" + executionId + ":" + job.getCreatedBy().trim(),
              job.getCreatedBy().trim(),
              "【定时任务已熔断】" + job.getName(),
              "定时任务「"
                  + job.getName()
                  + "」连续失败 "
                  + job.getConsecutiveFailures()
                  + " 次，已自动熔断暂停调度。最近错误："
                  + (errorMessage == null || errorMessage.isBlank() ? "未知错误" : errorMessage),
              "/scheduler/jobs",
              NotificationPriority.HIGH,
              null,
              job.getTenantId()));
    } catch (RuntimeException warning) {
      log.warn(
          "Failed to deliver circuit-open alert for jobId={}: {}",
          job.getId(),
          warning.getMessage());
    }
  }

  private static String truncate(final @Nullable String text, final int max) {
    if (text == null) {
      return null;
    }
    return text.length() <= max ? text : text.substring(0, max);
  }

  private static final class TerminalJobCancelledException extends RuntimeException {
    TerminalJobCancelledException(final String message) {
      super(message);
    }
  }
}
