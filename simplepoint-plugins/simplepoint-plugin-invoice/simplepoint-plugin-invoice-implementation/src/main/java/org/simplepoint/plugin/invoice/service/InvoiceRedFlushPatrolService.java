package org.simplepoint.plugin.invoice.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.entity.InvoiceComplianceRuleEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolScheduleView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceUsageStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpdateInvoicePatrolScheduleRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerificationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerifyStage;
import org.simplepoint.plugin.invoice.api.service.InvoicePatrolCallbackPort;
import org.simplepoint.plugin.invoice.api.service.InvoicePatrolService;
import org.simplepoint.plugin.invoice.repository.InvoiceRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceRiskAlertRepository;
import org.simplepoint.plugin.invoice.service.InvoiceActorAccess.ActorScope;
import org.simplepoint.plugin.scheduler.api.model.ExecutionStatus;
import org.simplepoint.plugin.scheduler.api.model.HolidayPolicy;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobStatus;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobUpsertRequest;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobView;
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Implements both the trusted scheduler callback ({@link InvoicePatrolCallbackPort}) and the
 * tenant administrative patrol schedule service ({@link InvoicePatrolService}) for recurring
 * db-scheduler invoice red-flush/void re-verification patrols.
 */
@Slf4j
@Service
@RemoteProvider
public class InvoiceRedFlushPatrolService
    implements InvoicePatrolCallbackPort, InvoicePatrolService {

  /** Logical source module key registered with {@link SchedulerControlPort}. */
  public static final String SOURCE_MODULE = "invoice";

  /** Stable source record marker used to query the tenant's patrol job via scheduler control. */
  public static final String SOURCE_RECORD_ID = "red-flush-patrol";

  /** Business key prefix for tenant-scoped recurring patrol jobs. */
  public static final String BUSINESS_KEY_PREFIX = "invoice.red_flush_patrol.";

  /** Default daily 02:00 cron schedule. */
  public static final String DEFAULT_CRON = "0 0 2 * * *";

  /** Default IANA timezone. */
  public static final String DEFAULT_ZONE_ID = "Asia/Shanghai";

  /** Default lookback window in days. */
  public static final int DEFAULT_LOOKBACK_DAYS = 180;

  /** Default batch size per patrol run. */
  public static final int DEFAULT_BATCH_SIZE = 100;

  /** Hard ceiling for candidate invoices processed per patrol execution. */
  public static final int MAX_BATCH_SIZE = 500;

  private static final List<String> PATROL_USAGE_STATUSES =
      List.of(
          InvoiceUsageStatus.UNUSED.name(),
          InvoiceUsageStatus.PARTIALLY_USED.name(),
          InvoiceUsageStatus.FULLY_USED.name());

  private static final List<String> PATROL_VERIFY_STATUSES =
      List.of(
          InvoiceVerifyStatus.VERIFIED.name(),
          InvoiceVerifyStatus.SANDBOX_VERIFIED.name(),
          InvoiceVerifyStatus.UNVERIFIED.name());

  private final InvoiceRepository invoiceRepository;
  private final InvoiceRiskAlertRepository riskAlertRepository;
  private final InvoiceTenantDefaults tenantDefaults;
  private final InvoiceVerificationOperations verificationOperations;
  private final InvoiceActorAccess actorAccess;
  private final InvoiceJsonSupport jsonSupport;
  private final @Nullable ObjectProvider<SchedulerControlPort> schedulerControlProvider;
  private final @Nullable SchedulerControlPort directSchedulerControl;
  private final @Nullable PlatformTransactionManager transactionManager;
  private final Clock clock;

  /** Creates the patrol service using Spring dependency injection and the system UTC clock. */
  @Autowired
  public InvoiceRedFlushPatrolService(
      final InvoiceRepository invoiceRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceVerificationOperations verificationOperations,
      final InvoiceActorAccess actorAccess,
      final InvoiceJsonSupport jsonSupport,
      final ObjectProvider<SchedulerControlPort> schedulerControlProvider,
      final ObjectProvider<PlatformTransactionManager> transactionManagerProvider) {
    this.invoiceRepository = invoiceRepository;
    this.riskAlertRepository = riskAlertRepository;
    this.tenantDefaults = tenantDefaults;
    this.verificationOperations = verificationOperations;
    this.actorAccess = actorAccess;
    this.jsonSupport = jsonSupport;
    this.schedulerControlProvider = schedulerControlProvider;
    this.directSchedulerControl = null;
    this.transactionManager =
        transactionManagerProvider == null ? null : transactionManagerProvider.getIfAvailable();
    this.clock = Clock.systemUTC();
  }

  /** Creates the patrol service directly (primarily for unit and integration tests). */
  public InvoiceRedFlushPatrolService(
      final InvoiceRepository invoiceRepository,
      final InvoiceRiskAlertRepository riskAlertRepository,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceVerificationOperations verificationOperations,
      final InvoiceActorAccess actorAccess,
      final InvoiceJsonSupport jsonSupport,
      final @Nullable SchedulerControlPort schedulerControl,
      final @Nullable PlatformTransactionManager transactionManager,
      final Clock clock) {
    this.invoiceRepository = invoiceRepository;
    this.riskAlertRepository = riskAlertRepository;
    this.tenantDefaults = tenantDefaults;
    this.verificationOperations = verificationOperations;
    this.actorAccess = actorAccess;
    this.jsonSupport = jsonSupport;
    this.schedulerControlProvider = null;
    this.directSchedulerControl = schedulerControl;
    this.transactionManager = transactionManager;
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  @Override
  public InvoicePatrolExecutionResult executeRedFlushPatrol(
      final InvoicePatrolExecutionCommand command) {
    if (command == null || trimToNull(command.tenantId()) == null) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST, "发票红冲定时巡检缺少有效的 tenantId");
    }
    String tenantId = command.tenantId().trim();
    String actorId =
        trimToNull(command.executionId()) != null
            ? "patrol:" + trimBounded(command.executionId().trim(), 64)
            : "patrol:system";
    Map<String, Object> overrides = jsonSupport.parseObjectMap(command.payloadJson());

    PatrolBatchPlan plan = runInReadOnlyTransaction(() -> prepareBatchPlan(tenantId, overrides));

    int scanned = plan.candidateIds().size();
    int verified = 0;
    int riskFlagged = 0;
    int alertsCreated = 0;
    int failed = 0;

    for (String invoiceId : plan.candidateIds()) {
      try {
        InvoiceCheckOutcome outcome = verifySingleCandidate(tenantId, invoiceId, actorId);
        if (outcome == null) {
          continue;
        }
        alertsCreated += outcome.alertsCreated();
        switch (outcome.category()) {
          case VERIFIED -> verified++;
          case RISK_FLAGGED -> riskFlagged++;
          case FAILED -> failed++;
          case SKIPPED -> {
            // Deleted or concurrently removed before verification.
          }
          default -> failed++;
        }
      } catch (RuntimeException ex) {
        failed++;
        log.warn(
            "Scheduled red-flush patrol failed for tenant={} invoiceId={}: {}",
            tenantId,
            invoiceId,
            ex.getMessage());
      }
    }

    String summary =
        "红冲巡检完成：扫描 "
            + scanned
            + " 张，核验正常 "
            + verified
            + " 张，风险标记 "
            + riskFlagged
            + " 张，新增预警 "
            + alertsCreated
            + " 条，失败 "
            + failed
            + " 张";
    return new InvoicePatrolExecutionResult(
        scanned, verified, riskFlagged, alertsCreated, failed, summary);
  }

  @Override
  public InvoicePatrolScheduleView getPatrolSchedule() {
    ActorScope actor = actorAccess.requirePatrolScheduleAccess();
    InvoiceComplianceRuleEntity rule =
        runInReadOnlyTransaction(
            () -> tenantDefaults.readComplianceRuleOrDefault(actor.tenantId()));
    Optional<ScheduledJobView> jobOpt = findTenantPatrolJob(actor.tenantId());
    return toScheduleView(rule, jobOpt.orElse(null));
  }

  @Override
  public InvoicePatrolScheduleView updatePatrolSchedule(
      final UpdateInvoicePatrolScheduleRequest request) {
    ActorScope actor = actorAccess.requirePatrolScheduleAccess();
    if (request == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "巡检调度配置不能为空");
    }
    SchedulerControlPort control = resolveSchedulerControl();
    if (control == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_PATROL_UNAVAILABLE);
    }

    InvoiceComplianceRuleEntity rule =
        runInReadOnlyTransaction(
            () -> tenantDefaults.readComplianceRuleOrDefault(actor.tenantId()));
    Optional<ScheduledJobView> existingJob = findTenantPatrolJob(actor.tenantId());
    InvoicePatrolScheduleView current = toScheduleView(rule, existingJob.orElse(null));

    final boolean enabled = request.enabled() == null ? current.enabled() : request.enabled();
    final String cronExpression =
        normalizeAndValidateCron(
            trimToNull(request.cronExpression()) != null
                ? request.cronExpression()
                : current.cronExpression());
    final String zoneId =
        validateZoneId(
            trimToNull(request.zoneId()) != null ? request.zoneId() : current.zoneId());
    int lookbackDays =
        validateRange(
            request.lookbackDays() != null ? request.lookbackDays() : current.lookbackDays(),
            1,
            3650,
            "回溯天数须在 1 到 3650 天之间");
    BigDecimal minAmount =
        request.minAmount() != null ? request.minAmount() : current.minAmount();
    if (minAmount == null || minAmount.signum() < 0) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, "巡检最低金额门槛不能小于 0");
    }
    minAmount = InvoiceAllocationCalculator.scaleMoney(minAmount);
    int recheckIntervalDays =
        validateRange(
            request.recheckIntervalDays() != null
                ? request.recheckIntervalDays()
                : current.recheckIntervalDays(),
            0,
            365,
            "复验间隔天数须在 0 到 365 天之间");
    int batchSize =
        validateRange(
            request.batchSize() != null ? request.batchSize() : current.batchSize(),
            1,
            MAX_BATCH_SIZE,
            "单批巡检上限须在 1 到 " + MAX_BATCH_SIZE + " 张之间");

    String businessKey = businessKey(actor.tenantId());
    if (!enabled) {
      // Atomically cancel without calling upsertManagedJob, preventing accidental activation.
      control.cancelManagedJob(actor.tenantId(), SOURCE_MODULE, businessKey, actor.userId());
      ScheduledJobView prior = existingJob.orElse(null);
      return new InvoicePatrolScheduleView(
          false,
          cronExpression,
          zoneId,
          lookbackDays,
          minAmount,
          recheckIntervalDays,
          batchSize,
          prior == null ? null : prior.id(),
          ScheduledJobStatus.CANCELLED.name(),
          null,
          prior == null ? null : prior.lastFireAt(),
          summarizeLastExecution(prior));
    }

    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("lookbackDays", lookbackDays);
    payload.put("minAmount", minAmount.toPlainString());
    payload.put("recheckIntervalDays", recheckIntervalDays);
    payload.put("batchSize", batchSize);

    ScheduleRuleSpec scheduleSpec =
        new ScheduleRuleSpec(
            ScheduleMode.CRON,
            null,
            cronExpression,
            null,
            zoneId,
            null,
            HolidayPolicy.RUN,
            null,
            null);

    ScheduledJobView upserted =
        control.upsertManagedJob(
            new ScheduledJobUpsertRequest(
                actor.tenantId(),
                SOURCE_MODULE,
                businessKey,
                SOURCE_RECORD_ID,
                "发票红冲/作废定时巡检",
                "按租户合规策略定期复验高额及在途发票，自动拦截红冲或作废风险",
                ScheduledJobHandlerType.INVOICE_RED_FLUSH_PATROL,
                payload,
                scheduleSpec,
                2,
                60,
                actor.userId()));

    return toScheduleView(rule, upserted);
  }

  @Override
  public InvoicePatrolExecutionResult runPatrolNow() {
    ActorScope actor = actorAccess.requireRisksManager();
    Optional<ScheduledJobView> jobOpt = findTenantPatrolJob(actor.tenantId());
    String payloadJson =
        jobOpt
            .map(ScheduledJobView::payload)
            .filter(p -> p != null && !p.isEmpty())
            .map(jsonSupport::toJson)
            .orElse(null);
    return executeRedFlushPatrol(
        new InvoicePatrolExecutionCommand(
            actor.tenantId(),
            jobOpt.map(ScheduledJobView::id).orElse(null),
            "manual:" + UUID.randomUUID(),
            payloadJson));
  }

  private PatrolBatchPlan prepareBatchPlan(
      final String tenantId, final Map<String, Object> overrides) {
    InvoiceComplianceRuleEntity rule = tenantDefaults.readComplianceRuleOrDefault(tenantId);
    int lookbackDays =
        clampInt(parseInteger(overrides.get("lookbackDays")), DEFAULT_LOOKBACK_DAYS, 1, 3650);
    int batchSize =
        clampInt(
            parseInteger(overrides.get("batchSize")), DEFAULT_BATCH_SIZE, 1, MAX_BATCH_SIZE);
    BigDecimal defaultMin =
        InvoiceAllocationCalculator.scaleMoney(rule.getPrePaymentReverifyMinAmount());
    BigDecimal parsedMin = parseBigDecimal(overrides.get("minAmount"));
    BigDecimal minAmount =
        parsedMin != null && parsedMin.signum() >= 0
            ? InvoiceAllocationCalculator.scaleMoney(parsedMin)
            : defaultMin;
    int recheckIntervalDays =
        clampInt(
            parseInteger(overrides.get("recheckIntervalDays")),
            Math.max(0, rule.getPrePaymentReverifyIntervalDays()),
            0,
            365);

    Instant now = clock.instant();
    LocalDate minIssueDate = LocalDate.ofInstant(now, ZoneOffset.UTC).minusDays(lookbackDays);
    Instant cutoff = now.minus(Duration.ofDays(recheckIntervalDays));

    List<InvoiceEntity> candidates =
        invoiceRepository.findPatrolCandidates(
            tenantId,
            PATROL_USAGE_STATUSES,
            PATROL_VERIFY_STATUSES,
            minAmount,
            minIssueDate,
            cutoff,
            PageRequest.of(0, batchSize));
    List<String> ids = candidates.stream().map(InvoiceEntity::getId).toList();
    return new PatrolBatchPlan(ids);
  }

  private InvoiceCheckOutcome verifySingleCandidate(
      final String tenantId, final String invoiceId, final String actorId) {
    long openBefore =
        runInReadOnlyTransaction(
            () ->
                riskAlertRepository.countByTenantIdAndInvoiceIdAndStatus(
                    tenantId, invoiceId, RiskAlertStatus.OPEN.name()));

    // Runs read -> external verification HTTP -> short write tx without holding any outer tx/lock.
    Optional<VerificationView> viewOpt =
        verificationOperations.verifyById(
            tenantId, invoiceId, actorId, VerifyStage.SCHEDULED_RECHECK, null);
    if (viewOpt.isEmpty()) {
      return new InvoiceCheckOutcome(OutcomeCategory.SKIPPED, 0);
    }

    long openAfter =
        runInReadOnlyTransaction(
            () ->
                riskAlertRepository.countByTenantIdAndInvoiceIdAndStatus(
                    tenantId, invoiceId, RiskAlertStatus.OPEN.name()));
    int alertsDelta = (int) Math.max(0L, openAfter - openBefore);

    InvoiceVerifyStatus status = viewOpt.get().verifyStatus();
    if (status == InvoiceVerifyStatus.VERIFIED || status == InvoiceVerifyStatus.SANDBOX_VERIFIED) {
      return new InvoiceCheckOutcome(OutcomeCategory.VERIFIED, alertsDelta);
    }
    if (status == InvoiceVerifyStatus.RED_FLUSHED
        || status == InvoiceVerifyStatus.VOIDED
        || status == InvoiceVerifyStatus.PARTIAL_RED_FLUSHED
        || status == InvoiceVerifyStatus.ABNORMAL) {
      return new InvoiceCheckOutcome(OutcomeCategory.RISK_FLAGGED, alertsDelta);
    }
    return new InvoiceCheckOutcome(OutcomeCategory.FAILED, alertsDelta);
  }

  private Optional<ScheduledJobView> findTenantPatrolJob(final String tenantId) {
    SchedulerControlPort control = resolveSchedulerControl();
    if (control == null) {
      return Optional.empty();
    }
    String expectedKey = businessKey(tenantId);
    try {
      List<ScheduledJobView> jobs =
          control.listManagedJobs(tenantId, SOURCE_MODULE, SOURCE_RECORD_ID);
      if (jobs == null || jobs.isEmpty()) {
        return Optional.empty();
      }
      return jobs.stream()
          .filter(j -> expectedKey.equals(j.businessKey()))
          .findFirst()
          .or(() -> Optional.of(jobs.getFirst()));
    } catch (RuntimeException ex) {
      log.warn(
          "Unable to read invoice patrol schedule from scheduler for tenant {}: {}",
          tenantId,
          ex.getMessage());
      return Optional.empty();
    }
  }

  private InvoicePatrolScheduleView toScheduleView(
      final InvoiceComplianceRuleEntity rule, final @Nullable ScheduledJobView job) {
    BigDecimal defaultMin =
        InvoiceAllocationCalculator.scaleMoney(rule.getPrePaymentReverifyMinAmount());
    int defaultInterval = Math.max(0, rule.getPrePaymentReverifyIntervalDays());
    if (job == null) {
      String status = resolveSchedulerControl() == null ? "UNAVAILABLE" : "DISABLED";
      return new InvoicePatrolScheduleView(
          false,
          DEFAULT_CRON,
          DEFAULT_ZONE_ID,
          DEFAULT_LOOKBACK_DAYS,
          defaultMin,
          defaultInterval,
          DEFAULT_BATCH_SIZE,
          null,
          status,
          null,
          null,
          null);
    }
    Map<String, Object> payload = job.payload() == null ? Map.of() : job.payload();
    int lookbackDays =
        clampInt(parseInteger(payload.get("lookbackDays")), DEFAULT_LOOKBACK_DAYS, 1, 3650);
    BigDecimal parsedMin = parseBigDecimal(payload.get("minAmount"));
    BigDecimal minAmount =
        parsedMin != null && parsedMin.signum() >= 0
            ? InvoiceAllocationCalculator.scaleMoney(parsedMin)
            : defaultMin;
    int recheckIntervalDays =
        clampInt(parseInteger(payload.get("recheckIntervalDays")), defaultInterval, 0, 365);
    int batchSize =
        clampInt(parseInteger(payload.get("batchSize")), DEFAULT_BATCH_SIZE, 1, MAX_BATCH_SIZE);
    String cron =
        job.schedule() != null && trimToNull(job.schedule().cronExpression()) != null
            ? job.schedule().cronExpression()
            : DEFAULT_CRON;
    String zoneId =
        job.schedule() != null && trimToNull(job.schedule().timeZone()) != null
            ? job.schedule().timeZone()
            : DEFAULT_ZONE_ID;
    boolean enabled = job.status() == ScheduledJobStatus.ACTIVE;
    return new InvoicePatrolScheduleView(
        enabled,
        cron,
        zoneId,
        lookbackDays,
        minAmount,
        recheckIntervalDays,
        batchSize,
        job.id(),
        job.status() == null ? "DISABLED" : job.status().name(),
        job.nextFireAt(),
        job.lastFireAt(),
        summarizeLastExecution(job));
  }

  private <T> T runInReadOnlyTransaction(final java.util.function.Supplier<T> supplier) {
    if (transactionManager == null) {
      return supplier.get();
    }
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setReadOnly(true);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    return template.execute(status -> supplier.get());
  }

  private @Nullable SchedulerControlPort resolveSchedulerControl() {
    if (directSchedulerControl != null) {
      return directSchedulerControl;
    }
    return schedulerControlProvider == null ? null : schedulerControlProvider.getIfAvailable();
  }

  private static String businessKey(final String tenantId) {
    return BUSINESS_KEY_PREFIX + tenantId.trim();
  }

  private static @Nullable String summarizeLastExecution(final @Nullable ScheduledJobView job) {
    if (job == null) {
      return null;
    }
    if (trimToNull(job.lastError()) != null) {
      return job.lastError().trim();
    }
    ExecutionStatus status = job.lastStatus();
    if (status == null) {
      return null;
    }
    return switch (status) {
      case SUCCEEDED -> "上次定时巡检执行成功";
      case FAILED -> "上次定时巡检执行失败";
      case RETRYING -> "上次定时巡检失败，正在重试";
      case SKIPPED -> "上次定时巡检按策略跳过";
      case RUNNING -> "定时巡检正在执行中";
    };
  }

  private static String normalizeAndValidateCron(final @Nullable String raw) {
    String trimmed = trimToNull(raw);
    if (trimmed == null) {
      return DEFAULT_CRON;
    }
    String collapsed = trimmed.replaceAll("\\s+", " ");
    String[] parts = collapsed.split(" ");
    String normalized;
    if (parts.length == 5) {
      normalized = "0 " + collapsed;
    } else if (parts.length == 6) {
      normalized = collapsed;
    } else {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST,
          "Cron 表达式必须为 5 段（分 时 日 月 周）或 6 段（秒 分 时 日 月 周）");
    }
    try {
      CronExpression.parse(normalized);
      return normalized;
    } catch (IllegalArgumentException ex) {
      log.debug("Invalid invoice patrol cron expression: {}", ex.getMessage());
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST, "Cron 表达式语法无效，请检查各字段格式", ex);
    }
  }

  private static String validateZoneId(final @Nullable String raw) {
    String trimmed = trimToNull(raw);
    String candidate = trimmed == null ? DEFAULT_ZONE_ID : trimmed;
    try {
      return ZoneId.of(candidate).getId();
    } catch (RuntimeException ex) {
      log.debug("Invalid invoice patrol timezone id: {}", ex.getMessage());
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_INVALID_REQUEST,
          "无效的时区标识，请使用标准 IANA 时区（如 Asia/Shanghai）",
          ex);
    }
  }

  private static int validateRange(
      final int value, final int min, final int max, final String errorMessage) {
    if (value < min || value > max) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_INVALID_REQUEST, errorMessage);
    }
    return value;
  }

  private static int clampInt(
      final @Nullable Integer raw, final int fallback, final int min, final int max) {
    if (raw == null) {
      return fallback;
    }
    return Math.max(min, Math.min(max, raw));
  }

  private static @Nullable Integer parseInteger(final @Nullable Object raw) {
    if (raw == null) {
      return null;
    }
    if (raw instanceof Number n) {
      return n.intValue();
    }
    try {
      return Integer.parseInt(raw.toString().trim());
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static @Nullable BigDecimal parseBigDecimal(final @Nullable Object raw) {
    if (raw == null) {
      return null;
    }
    if (raw instanceof BigDecimal bd) {
      return bd;
    }
    if (raw instanceof Number n) {
      return BigDecimal.valueOf(n.doubleValue());
    }
    try {
      String text = raw.toString().trim();
      return text.isEmpty() ? null : new BigDecimal(text);
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static @Nullable String trimToNull(final @Nullable String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static String trimBounded(final String value, final int max) {
    return value.length() <= max ? value : value.substring(0, max);
  }

  private enum OutcomeCategory {
    VERIFIED,
    RISK_FLAGGED,
    FAILED,
    SKIPPED
  }

  private record PatrolBatchPlan(List<String> candidateIds) {}

  private record InvoiceCheckOutcome(OutcomeCategory category, int alertsCreated) {}
}
