package org.simplepoint.plugin.infra.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.InfraException;
import org.simplepoint.plugin.infra.api.entity.InfraAlertEventEntity;
import org.simplepoint.plugin.infra.api.entity.InfraAlertRuleEntity;
import org.simplepoint.plugin.infra.api.entity.InfraMetricSnapshotEntity;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerQueueView;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraMonitoringSnapshot;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertEvaluationSummary;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertEventStatus;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertEventView;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertMetricKey;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertNotifyChannel;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertOperator;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertRuleView;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertSeverity;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.MetricSnapshotPoint;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.SaveAlertRuleRequest;
import org.simplepoint.plugin.infra.api.service.InfraObservabilityService;
import org.simplepoint.plugin.infra.repository.InfraAlertEventRepository;
import org.simplepoint.plugin.infra.repository.InfraAlertRuleRepository;
import org.simplepoint.plugin.infra.repository.InfraMetricSnapshotRepository;
import org.simplepoint.plugin.infra.service.InfraActorAccess.ActorScope;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.notification.api.vo.NotificationDeliveryCommand;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Captures bounded time-series infrastructure metric snapshots, evaluates threshold alert rules
 * with cooldown fencing and automatic recovery, and dispatches outbound in-app / webhook alerts
 * strictly outside database transactions.
 */
@Service
public class InfraObservabilityServiceImpl implements InfraObservabilityService {

  private static final Logger LOG = LoggerFactory.getLogger(InfraObservabilityServiceImpl.class);

  private static final int MIN_HISTORY_HOURS = 1;
  private static final int MAX_HISTORY_HOURS = 168;
  private static final int MAX_HISTORY_POINTS = 500;
  private static final Duration RETENTION_WINDOW = Duration.ofDays(7);
  private static final Duration AUTO_CAPTURE_STALE_AFTER = Duration.ofMinutes(5);
  private static final double FLOAT_EPSILON = 1e-9;

  private static final Set<String> RULE_SORT_AND_FILTER_FIELDS =
      Set.of(
          "id",
          "code",
          "name",
          "metricKey",
          "operator",
          "thresholdValue",
          "severity",
          "cooldownMinutes",
          "enabled",
          "lastTriggeredAt",
          "createdAt",
          "updatedAt");

  private static final Set<String> EVENT_SORT_AND_FILTER_FIELDS =
      Set.of(
          "id",
          "ruleId",
          "ruleCode",
          "ruleName",
          "metricKey",
          "metricValue",
          "thresholdValue",
          "severity",
          "status",
          "triggeredAt",
          "resolvedAt",
          "acknowledgedBy",
          "acknowledgedAt");

  private static final Set<String> SYSTEM_QUERY_PARAMS =
      Set.of("page", "size", "sort", "keyword");

  private final InfraMetricSnapshotRepository snapshotRepository;
  private final InfraAlertRuleRepository ruleRepository;
  private final InfraAlertEventRepository eventRepository;
  private final InfraMonitoringSnapshotPortImpl snapshotPort;
  private final InfraMessageBrokerServiceImpl messageBroker;
  private final InfraProviderConfigServiceImpl providerService;
  private final InfraHttpClientSupport httpSupport;
  private final InfraActorAccess actorAccess;
  private final @Nullable NotificationDeliveryService notificationDeliveryService;
  private final @Nullable TransactionTemplate writeTx;
  private final @Nullable TransactionTemplate requiresNewTx;
  private final Clock clock;
  private final boolean scheduledCaptureEnabled;
  private final boolean allowLoopbackWebhook;
  private final String defaultInAppRecipient;
  private final ObjectMapper mapper = new ObjectMapper();
  private final Object seedLock = new Object();
  private final AtomicBoolean captureInProgress = new AtomicBoolean(false);
  private volatile boolean rulesSeeded;

  /** Spring DI constructor for the observability &amp; threshold alerting engine. */
  @Autowired
  public InfraObservabilityServiceImpl(
      final InfraMetricSnapshotRepository snapshotRepository,
      final InfraAlertRuleRepository ruleRepository,
      final InfraAlertEventRepository eventRepository,
      final InfraMonitoringSnapshotPortImpl snapshotPort,
      final InfraMessageBrokerServiceImpl messageBroker,
      final InfraProviderConfigServiceImpl providerService,
      final InfraHttpClientSupport httpSupport,
      final InfraActorAccess actorAccess,
      final ObjectProvider<NotificationDeliveryService> notificationDeliveryProvider,
      final @Nullable Environment environment,
      @Autowired(required = false) @Nullable final PlatformTransactionManager txManager) {
    this(
        snapshotRepository,
        ruleRepository,
        eventRepository,
        snapshotPort,
        messageBroker,
        providerService,
        httpSupport,
        actorAccess,
        notificationDeliveryProvider == null ? null : notificationDeliveryProvider.getIfAvailable(),
        txManager,
        Clock.systemUTC(),
        environment == null
            || Boolean.parseBoolean(
                environment.getProperty("simplepoint.infra.observability.scheduled-enabled", "true")),
        environment != null
            && Boolean.parseBoolean(
                environment.getProperty("simplepoint.infra.alerts.allow-loopback-webhook", "false")),
        environment == null
            ? "system-admin"
            : environment.getProperty("simplepoint.infra.alerts.in-app-recipient", "system-admin"));
  }

  InfraObservabilityServiceImpl(
      final InfraMetricSnapshotRepository snapshotRepository,
      final InfraAlertRuleRepository ruleRepository,
      final InfraAlertEventRepository eventRepository,
      final InfraMonitoringSnapshotPortImpl snapshotPort,
      final InfraMessageBrokerServiceImpl messageBroker,
      final InfraProviderConfigServiceImpl providerService,
      final InfraHttpClientSupport httpSupport,
      final InfraActorAccess actorAccess,
      final @Nullable NotificationDeliveryService notificationDeliveryService,
      final @Nullable PlatformTransactionManager txManager,
      final Clock clock,
      final boolean scheduledCaptureEnabled,
      final boolean allowLoopbackWebhook,
      final String defaultInAppRecipient) {
    this.snapshotRepository = snapshotRepository;
    this.ruleRepository = ruleRepository;
    this.eventRepository = eventRepository;
    this.snapshotPort = snapshotPort;
    this.messageBroker = messageBroker;
    this.providerService = providerService;
    this.httpSupport = httpSupport;
    this.actorAccess = actorAccess;
    this.notificationDeliveryService = notificationDeliveryService;
    this.writeTx = txManager == null ? null : new TransactionTemplate(txManager);
    if (txManager == null) {
      this.requiresNewTx = null;
    } else {
      TransactionTemplate tpl = new TransactionTemplate(txManager);
      tpl.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
      tpl.setReadOnly(false);
      this.requiresNewTx = tpl;
    }
    this.clock = clock == null ? Clock.systemUTC() : clock;
    this.scheduledCaptureEnabled = scheduledCaptureEnabled;
    this.allowLoopbackWebhook = allowLoopbackWebhook;
    this.defaultInAppRecipient =
        InfraActorAccess.trimToNull(defaultInAppRecipient) == null
            ? "system-admin"
            : defaultInAppRecipient.trim();
  }

  /** Periodic 5-minute snapshot &amp; alert evaluation job. */
  @Scheduled(
      fixedDelayString = "${simplepoint.infra.observability.capture-interval-ms:300000}",
      initialDelayString = "${simplepoint.infra.observability.initial-delay-ms:60000}")
  public void scheduledCapture() {
    if (!scheduledCaptureEnabled || !captureInProgress.compareAndSet(false, true)) {
      return;
    }
    try {
      captureSnapshotInternal(null, null);
    } catch (RuntimeException ex) {
      LOG.warn("Scheduled infra metric snapshot capture failed: {}", ex.getMessage());
    } finally {
      captureInProgress.set(false);
    }
  }

  /**
   * Opportunistically persists a time-series snapshot when cockpit is refreshed and the latest
   * recorded snapshot is absent or older than 5 minutes.
   */
  void captureIfStale(final InfraMonitoringSnapshot alreadyCollected) {
    Optional<InfraMetricSnapshotEntity> latest = snapshotRepository.findTopByOrderByCapturedAtDesc();
    Instant now = clock.instant();
    if (latest.isPresent()
        && latest.get().getCapturedAt().isAfter(now.minus(AUTO_CAPTURE_STALE_AFTER))) {
      return;
    }
    if (!captureInProgress.compareAndSet(false, true)) {
      return;
    }
    try {
      ActorScope actor = actorAccess.currentActorOrNull();
      captureSnapshotInternal(alreadyCollected, actor == null ? null : actor.userId());
    } catch (RuntimeException ex) {
      LOG.debug("Opportunistic infra snapshot capture skipped: {}", ex.getMessage());
    } finally {
      captureInProgress.set(false);
    }
  }

  @Override
  public List<MetricSnapshotPoint> history(final int hours) {
    actorAccess.requireSystemAuthority("infra.cockpit.view");
    int clampedHours =
        hours <= 0 ? 24 : Math.max(MIN_HISTORY_HOURS, Math.min(MAX_HISTORY_HOURS, hours));
    Instant since = clock.instant().minus(Duration.ofHours(clampedHours));
    List<InfraMetricSnapshotEntity> newestFirst =
        snapshotRepository.findByCapturedAtGreaterThanEqualOrderByCapturedAtDesc(
            since, PageRequest.of(0, MAX_HISTORY_POINTS));
    List<MetricSnapshotPoint> chronological = new ArrayList<>(newestFirst.size());
    for (int i = newestFirst.size() - 1; i >= 0; i--) {
      chronological.add(toPoint(newestFirst.get(i)));
    }
    return chronological;
  }

  @Override
  public AlertEvaluationSummary captureAndEvaluateNow() {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.providers.manage");
    AlertEvaluationSummary summary = captureSnapshotInternal(null, actor.userId());
    inWriteTx(
        () -> {
          providerService.recordAudit(
              "ALERTS",
              "EVALUATE_NOW",
              "snapshot:" + summary.snapshot().id(),
              "触发指标快照采集与告警规则评估（触发="
                  + summary.firedCount()
                  + ", 恢复="
                  + summary.resolvedCount()
                  + "）",
              actor,
              clock.instant());
          return null;
        });
    return summary;
  }

  /**
   * Executes full capture -> persist -> evaluate -> outbound notify cycle while keeping all remote
   * middleware HTTP probes and alert dispatches strictly outside database transactions.
   */
  AlertEvaluationSummary captureSnapshotInternal(
      final @Nullable InfraMonitoringSnapshot preCollected,
      final @Nullable String activeOperatorUserId) {
    ensureDefaultRulesSeeded();

    // 1. Remote middleware probes execute strictly OUTSIDE any DB transaction.
    InfraMonitoringSnapshot live =
        preCollected != null ? preCollected : snapshotPort.collectSnapshotInternal();
    long mqDlqMessages = collectDlqMessagesOutsideTx();
    Instant now = clock.instant();
    InfraMetricSnapshotEntity entity = buildSnapshotEntity(live, mqDlqMessages, now);

    // 2. Persist snapshot, prune >7-day retention, and evaluate rules in a short DB transaction.
    EvaluationOutcome outcome =
        inWriteTx(
            () -> {
              snapshotRepository.save(entity);
              snapshotRepository.deleteOlderThan(now.minus(RETENTION_WINDOW));
              List<InfraAlertRuleEntity> enabledRules =
                  ruleRepository.findByEnabledTrueAndDeletedAtIsNullOrderByCodeAsc();
              int fired = 0;
              int resolved = 0;
              int suppressed = 0;
              List<PendingDispatch> dispatches = new ArrayList<>();
              for (InfraAlertRuleEntity rule : enabledRules) {
                double metricVal = extractMetricValue(entity, rule.getMetricKey());
                boolean breached =
                    evaluateCondition(metricVal, rule.getOperator(), rule.getThresholdValue());
                if (breached) {
                  if (isInCooldown(rule, now)) {
                    suppressed++;
                    continue;
                  }
                  InfraAlertEventEntity evt = buildAlertEvent(rule, metricVal, now);
                  eventRepository.save(evt);
                  rule.setLastTriggeredAt(now);
                  rule.setUpdatedAt(now);
                  ruleRepository.save(rule);
                  fired++;
                  dispatches.add(
                      new PendingDispatch(
                          evt, parseChannels(rule.getNotifyChannelsJson()), rule.getWebhookUrl()));
                } else {
                  List<InfraAlertEventEntity> activeEvents =
                      eventRepository.findByRuleIdAndStatusInOrderByTriggeredAtDesc(
                          rule.getId(),
                          List.of(
                              AlertEventStatus.FIRING.name(),
                              AlertEventStatus.ACKNOWLEDGED.name()));
                  for (InfraAlertEventEntity active : activeEvents) {
                    active.setStatus(AlertEventStatus.RESOLVED.name());
                    active.setResolvedAt(now);
                    eventRepository.save(active);
                    resolved++;
                  }
                }
              }
              return new EvaluationOutcome(
                  enabledRules.size(), fired, resolved, suppressed, dispatches);
            });

    // 3. Outbound alert notifications execute strictly OUTSIDE any DB transaction.
    int dispatched =
        dispatchNotificationsOutsideTx(outcome.dispatches(), activeOperatorUserId, now);

    return new AlertEvaluationSummary(
        toPoint(entity),
        outcome.evaluatedRules(),
        outcome.firedCount(),
        outcome.resolvedCount(),
        outcome.suppressedByCooldownCount(),
        dispatched);
  }

  @Override
  public Page<AlertRuleView> queryRules(
      final Map<String, String> filters, final Pageable pageable) {
    actorAccess.requireSystemAuthority("infra.cockpit.view");
    ensureDefaultRulesSeeded();
    Pageable normalized =
        normalizeValidatedPageable(
            pageable,
            RULE_SORT_AND_FILTER_FIELDS,
            Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    Specification<InfraAlertRuleEntity> spec = buildRuleSpecification(filters);
    return ruleRepository.findAll(spec, normalized).map(this::toRuleView);
  }

  @Override
  public AlertRuleView createRule(final SaveAlertRuleRequest request) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.providers.manage");
    ensureDefaultRulesSeeded();
    ValidatedRule validated = validateRuleRequest(request);
    return inWriteTx(
        () -> {
          if (ruleRepository.findByCodeAndDeletedAtIsNull(validated.code()).isPresent()) {
            throw new InfraException(
                409,
                "INFRA_ALERT_RULE_CODE_EXISTS",
                "infra.error.alertRuleCodeExists",
                "告警规则编码已存在");
          }
          // Release unique code held by a previously soft-deleted rule if present.
          ruleRepository
              .findByCode(validated.code())
              .filter(r -> r.getDeletedAt() != null)
              .ifPresent(
                  deleted -> {
                    String retiredCode =
                        truncate(
                            deleted.getCode() + "__del_" + UUID.randomUUID().toString().substring(0, 8),
                            64);
                    deleted.setCode(retiredCode);
                    ruleRepository.saveAndFlush(deleted);
                  });
          Instant now = clock.instant();
          InfraAlertRuleEntity entity = new InfraAlertRuleEntity();
          entity.setId(UUID.randomUUID().toString());
          entity.setCode(validated.code());
          entity.setName(validated.name());
          entity.setMetricKey(validated.metricKey().name());
          entity.setOperator(validated.operator().name());
          entity.setThresholdValue(validated.thresholdValue());
          entity.setSeverity(validated.severity().name());
          entity.setCooldownMinutes(validated.cooldownMinutes());
          entity.setNotifyChannelsJson(serializeChannels(validated.notifyChannels()));
          entity.setWebhookUrl(validated.webhookUrl());
          entity.setEnabled(validated.enabled());
          entity.setCreatedAt(now);
          entity.setUpdatedAt(now);
          ruleRepository.save(entity);
          providerService.recordAudit(
              "ALERTS", "CREATE_RULE", validated.code(), "新增告警规则: " + validated.name(), actor, now);
          return toRuleView(entity);
        });
  }

  @Override
  public AlertRuleView updateRule(final String id, final SaveAlertRuleRequest request) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.providers.manage");
    ValidatedRule validated = validateRuleRequest(request);
    return inWriteTx(
        () -> {
          InfraAlertRuleEntity entity =
              ruleRepository
                  .findByIdAndDeletedAtIsNull(id)
                  .orElseThrow(
                      () ->
                          new InfraException(
                              404,
                              "INFRA_ALERT_RULE_NOT_FOUND",
                              "infra.error.alertRuleNotFound",
                              "告警规则不存在"));
          if (!entity.getCode().equals(validated.code())
              && ruleRepository.findByCodeAndDeletedAtIsNull(validated.code()).isPresent()) {
            throw new InfraException(
                409,
                "INFRA_ALERT_RULE_CODE_EXISTS",
                "infra.error.alertRuleCodeExists",
                "告警规则编码已存在");
          }
          Instant now = clock.instant();
          entity.setCode(validated.code());
          entity.setName(validated.name());
          entity.setMetricKey(validated.metricKey().name());
          entity.setOperator(validated.operator().name());
          entity.setThresholdValue(validated.thresholdValue());
          entity.setSeverity(validated.severity().name());
          entity.setCooldownMinutes(validated.cooldownMinutes());
          entity.setNotifyChannelsJson(serializeChannels(validated.notifyChannels()));
          entity.setWebhookUrl(validated.webhookUrl());
          entity.setEnabled(validated.enabled());
          entity.setUpdatedAt(now);
          ruleRepository.save(entity);
          providerService.recordAudit(
              "ALERTS", "UPDATE_RULE", entity.getCode(), "更新告警规则: " + entity.getName(), actor, now);
          return toRuleView(entity);
        });
  }

  @Override
  public void deleteRule(final String id) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.providers.manage");
    inWriteTx(
        () -> {
          InfraAlertRuleEntity entity =
              ruleRepository
                  .findByIdAndDeletedAtIsNull(id)
                  .orElseThrow(
                      () ->
                          new InfraException(
                              404,
                              "INFRA_ALERT_RULE_NOT_FOUND",
                              "infra.error.alertRuleNotFound",
                              "告警规则不存在"));
          Instant now = clock.instant();
          entity.setEnabled(false);
          entity.setDeletedAt(now);
          entity.setUpdatedAt(now);
          ruleRepository.save(entity);
          providerService.recordAudit(
              "ALERTS", "DELETE_RULE", entity.getCode(), "删除告警规则: " + entity.getName(), actor, now);
          return null;
        });
  }

  @Override
  public Page<AlertEventView> queryEvents(
      final Map<String, String> filters, final Pageable pageable) {
    actorAccess.requireSystemAuthority("infra.cockpit.view");
    Pageable normalized =
        normalizeValidatedPageable(
            pageable,
            EVENT_SORT_AND_FILTER_FIELDS,
            Sort.by(Sort.Order.desc("triggeredAt"), Sort.Order.desc("id")));
    Specification<InfraAlertEventEntity> spec = buildEventSpecification(filters);
    return eventRepository.findAll(spec, normalized).map(this::toEventView);
  }

  @Override
  public AlertEventView acknowledgeEvent(final String id, final @Nullable String note) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.providers.manage");
    return inWriteTx(
        () -> {
          InfraAlertEventEntity event =
              eventRepository
                  .findById(id)
                  .orElseThrow(
                      () ->
                          new InfraException(
                              404,
                              "INFRA_ALERT_EVENT_NOT_FOUND",
                              "infra.error.alertEventNotFound",
                              "告警事件不存在"));
          if (AlertEventStatus.RESOLVED.name().equalsIgnoreCase(event.getStatus())) {
            throw new InfraException(
                409,
                "INFRA_ALERT_EVENT_ALREADY_RESOLVED",
                "infra.error.alertEventAlreadyResolved",
                "该告警事件已自动恢复，无需重复确认");
          }
          Instant now = clock.instant();
          event.setStatus(AlertEventStatus.ACKNOWLEDGED.name());
          event.setAcknowledgedBy(actor.operatorName());
          event.setAcknowledgedAt(now);
          String trimmedNote = InfraActorAccess.trimToNull(note);
          if (trimmedNote != null) {
            event.setMessage(truncate(event.getMessage() + "（确认备注: " + trimmedNote + "）", 512));
          }
          eventRepository.save(event);
          providerService.recordAudit(
              "ALERTS",
              "ACKNOWLEDGE_EVENT",
              event.getRuleCode() + ":" + event.getId(),
              trimmedNote == null ? "确认告警事件" : trimmedNote,
              actor,
              now);
          return toEventView(event);
        });
  }

  void ensureDefaultRulesSeeded() {
    if (rulesSeeded) {
      return;
    }
    synchronized (seedLock) {
      if (rulesSeeded) {
        return;
      }
      try {
        if (requiresNewTx != null) {
          requiresNewTx.executeWithoutResult(status -> seedDefaultRulesInternal());
        } else {
          seedDefaultRulesInternal();
        }
      } catch (DataIntegrityViolationException ignored) {
        // Another instance seeded concurrently
      }
      rulesSeeded = true;
    }
  }

  private void seedDefaultRulesInternal() {
    if (ruleRepository.existsByDeletedAtIsNull()) {
      return;
    }
    Instant now = clock.instant();
    saveDefaultRuleIfAbsent(
        "dlq-backlog",
        "死信队列堆积告警",
        AlertMetricKey.MQ_DLQ_MESSAGES,
        AlertOperator.GTE,
        1.0,
        AlertSeverity.CRITICAL,
        15,
        now);
    saveDefaultRuleIfAbsent(
        "service-down",
        "服务实例宕机告警",
        AlertMetricKey.SERVICE_DOWN_COUNT,
        AlertOperator.GTE,
        1.0,
        AlertSeverity.CRITICAL,
        10,
        now);
    saveDefaultRuleIfAbsent(
        "mq-ready-surge",
        "消息队列就绪积压激增",
        AlertMetricKey.MQ_READY_MESSAGES,
        AlertOperator.GTE,
        5000.0,
        AlertSeverity.WARNING,
        15,
        now);
  }

  private void saveDefaultRuleIfAbsent(
      final String code,
      final String name,
      final AlertMetricKey metricKey,
      final AlertOperator operator,
      final double threshold,
      final AlertSeverity severity,
      final int cooldownMinutes,
      final Instant now) {
    if (ruleRepository.findByCode(code).isPresent()) {
      return;
    }
    InfraAlertRuleEntity entity = new InfraAlertRuleEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setCode(code);
    entity.setName(name);
    entity.setMetricKey(metricKey.name());
    entity.setOperator(operator.name());
    entity.setThresholdValue(threshold);
    entity.setSeverity(severity.name());
    entity.setCooldownMinutes(cooldownMinutes);
    entity.setNotifyChannelsJson(serializeChannels(List.of(AlertNotifyChannel.IN_APP.name())));
    entity.setWebhookUrl(null);
    entity.setEnabled(true);
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    ruleRepository.save(entity);
  }

  private long collectDlqMessagesOutsideTx() {
    try {
      List<BrokerQueueView> queues = messageBroker.listQueuesInternal(null, null);
      long dlqTotal = 0L;
      for (BrokerQueueView q : queues) {
        if (isDlqQueue(q)) {
          dlqTotal += Math.max(0L, q.messagesReady());
        }
      }
      return dlqTotal;
    } catch (RuntimeException ignored) {
      return 0L;
    }
  }

  private static boolean isDlqQueue(final BrokerQueueView queue) {
    if (queue == null) {
      return false;
    }
    if ("dlq".equalsIgnoreCase(queue.queueType())) {
      return true;
    }
    String name = queue.name() == null ? "" : queue.name().toLowerCase(Locale.ROOT);
    return name.startsWith("%dlq%")
        || name.contains(".dlq")
        || name.contains("-dlq")
        || name.contains("_dlq")
        || name.contains("dead-letter")
        || name.contains("dead_letter");
  }

  private InfraMetricSnapshotEntity buildSnapshotEntity(
      final InfraMonitoringSnapshot live, final long mqDlqMessages, final Instant capturedAt) {
    final int servicesDegraded =
        (int)
            live.services().stream()
                .filter(s -> s.healthStatus() == HealthStatus.DEGRADED)
                .count();
    final int servicesDown =
        (int)
            live.services().stream()
                .filter(s -> s.healthStatus() == HealthStatus.DOWN)
                .count();
    final int totalRoutes =
        live.rpcRouteCount() + live.httpRouteCount() + live.gatewayRouteCount();
    final double errorRate =
        live.rpcTotalCalls() > 0L
            ? Math.round((live.rpcFailedCalls() * 10000.0) / live.rpcTotalCalls()) / 100.0
            : 0.0;
    Map<String, Object> summaryPayload = new LinkedHashMap<>();
    summaryPayload.put("brokerProvider", live.brokerOverview().providerCode());
    summaryPayload.put("brokerType", live.brokerOverview().providerType());
    summaryPayload.put("brokerStatus", live.brokerOverview().status().name());
    summaryPayload.put("rpcRouteCount", live.rpcRouteCount());
    summaryPayload.put("httpRouteCount", live.httpRouteCount());
    summaryPayload.put("gatewayRouteCount", live.gatewayRouteCount());
    summaryPayload.put("rpcTotalCalls", live.rpcTotalCalls());
    summaryPayload.put("rpcFailedCalls", live.rpcFailedCalls());
    summaryPayload.put("quarantineCount", live.eventLedger().quarantineCount());

    InfraMetricSnapshotEntity entity = new InfraMetricSnapshotEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setCapturedAt(capturedAt);
    entity.setServicesTotal(live.totalServices());
    entity.setServicesUp(live.healthyServices());
    entity.setServicesDegraded(servicesDegraded);
    entity.setServicesDown(servicesDown);
    entity.setRouteCount(totalRoutes);
    entity.setRouteErrorRate(errorRate);
    entity.setMqQueuesTotal(live.brokerOverview().queueCount());
    entity.setMqMessagesReady(live.brokerOverview().messagesReady());
    entity.setMqMessagesUnacked(live.brokerOverview().messagesUnacknowledged());
    entity.setMqDlqMessages(mqDlqMessages);
    entity.setOutboxPending(live.eventLedger().outboxPending());
    entity.setOutboxDead(live.eventLedger().outboxDead());
    try {
      entity.setPayloadJson(mapper.writeValueAsString(summaryPayload));
    } catch (IOException | RuntimeException ignored) {
      entity.setPayloadJson("{}");
    }
    return entity;
  }

  private int dispatchNotificationsOutsideTx(
      final List<PendingDispatch> dispatches,
      final @Nullable String activeOperatorUserId,
      final Instant now) {
    if (dispatches.isEmpty()) {
      return 0;
    }
    int count = 0;
    String recipient =
        InfraActorAccess.trimToNull(activeOperatorUserId) != null
            ? activeOperatorUserId.trim()
            : defaultInAppRecipient;
    for (PendingDispatch dispatch : dispatches) {
      InfraAlertEventEntity evt = dispatch.event();
      for (String channel : dispatch.channels()) {
        if (AlertNotifyChannel.IN_APP.name().equalsIgnoreCase(channel)
            && notificationDeliveryService != null) {
          try {
            NotificationPriority priority =
                AlertSeverity.CRITICAL.name().equalsIgnoreCase(evt.getSeverity())
                    ? NotificationPriority.URGENT
                    : NotificationPriority.HIGH;
            notificationDeliveryService.deliver(
                new NotificationDeliveryCommand(
                    "infra-alerts",
                    "infra-alert:" + evt.getId(),
                    recipient,
                    "[" + evt.getSeverity() + "] " + evt.getRuleName(),
                    evt.getMessage(),
                    "/auditing/infra/cockpit",
                    priority,
                    now.plus(RETENTION_WINDOW)));
            count++;
          } catch (RuntimeException ex) {
            LOG.warn("Failed to dispatch in-app infra alert {}: {}", evt.getId(), ex.getMessage());
          }
        } else if (AlertNotifyChannel.WEBHOOK.name().equalsIgnoreCase(channel)
            && InfraActorAccess.trimToNull(dispatch.webhookUrl()) != null) {
          try {
            String safeUrl =
                httpSupport.validateWebhookUrl(
                    dispatch.webhookUrl(), allowLoopbackWebhook, true);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("eventId", evt.getId());
            body.put("ruleId", evt.getRuleId());
            body.put("ruleCode", evt.getRuleCode());
            body.put("ruleName", evt.getRuleName());
            body.put("metricKey", evt.getMetricKey());
            body.put("metricValue", evt.getMetricValue());
            body.put("thresholdValue", evt.getThresholdValue());
            body.put("severity", evt.getSeverity());
            body.put("status", evt.getStatus());
            body.put("message", evt.getMessage());
            body.put("triggeredAt", evt.getTriggeredAt().toString());
            var res =
                httpSupport.send(
                    "POST",
                    safeUrl,
                    null,
                    null,
                    Map.of("Content-Type", "application/json"),
                    mapper.writeValueAsString(body));
            if (res.is2xx()) {
              count++;
            } else {
              LOG.warn(
                  "Infra alert webhook {} returned status={} error={}",
                  evt.getRuleCode(),
                  res.statusCode(),
                  res.transportError());
            }
          } catch (IOException | RuntimeException ex) {
            LOG.warn(
                "Failed to dispatch webhook for infra alert {}: {}",
                evt.getRuleCode(),
                ex.getMessage());
          }
        }
      }
    }
    return count;
  }

  private ValidatedRule validateRuleRequest(final SaveAlertRuleRequest request) {
    if (request == null) {
      throw new InfraException(
          400, "INFRA_ALERT_RULE_INVALID", "infra.error.alertRuleInvalid", "告警规则请求体不能为空");
    }
    String code = InfraActorAccess.trimToNull(request.code());
    String name = InfraActorAccess.trimToNull(request.name());
    if (code == null
        || code.length() > 64
        || !code.matches("^[a-zA-Z0-9._-]+$")
        || name == null
        || name.length() > 128) {
      throw new InfraException(
          400,
          "INFRA_ALERT_RULE_INVALID",
          "infra.error.alertRuleInvalid",
          "规则编码（仅支持字母/数字/._-）与规则名称为必填项");
    }
    if (request.metricKey() == null
        || request.operator() == null
        || request.severity() == null) {
      throw new InfraException(
          400,
          "INFRA_ALERT_RULE_INVALID",
          "infra.error.alertRuleInvalid",
          "监控指标、比较运算符与告警级别均为必填项");
    }
    if (!Double.isFinite(request.thresholdValue()) || request.thresholdValue() < 0.0) {
      throw new InfraException(
          400,
          "INFRA_ALERT_THRESHOLD_INVALID",
          "infra.error.alertThresholdInvalid",
          "告警阈值必须为非负有效数值");
    }
    int cooldown = request.cooldownMinutes() == null ? 15 : request.cooldownMinutes();
    if (cooldown < 0 || cooldown > 1440) {
      throw new InfraException(
          400,
          "INFRA_ALERT_COOLDOWN_INVALID",
          "infra.error.alertCooldownInvalid",
          "冷却时间必须在 0 至 1440 分钟之间");
    }
    Set<String> normalizedChannels = new LinkedHashSet<>();
    if (request.notifyChannels() == null || request.notifyChannels().isEmpty()) {
      normalizedChannels.add(AlertNotifyChannel.IN_APP.name());
    } else {
      for (String ch : request.notifyChannels()) {
        String trimmed = InfraActorAccess.trimToNull(ch);
        if (trimmed == null) {
          continue;
        }
        try {
          normalizedChannels.add(
              AlertNotifyChannel.valueOf(trimmed.toUpperCase(Locale.ROOT)).name());
        } catch (IllegalArgumentException ex) {
          throw new InfraException(
              400,
              "INFRA_ALERT_CHANNEL_INVALID",
              "infra.error.alertChannelInvalid",
              "不支持的告警通知通道");
        }
      }
      if (normalizedChannels.isEmpty()) {
        normalizedChannels.add(AlertNotifyChannel.IN_APP.name());
      }
    }
    String rawWebhook = InfraActorAccess.trimToNull(request.webhookUrl());
    String validatedWebhook = null;
    if (rawWebhook != null) {
      validatedWebhook = httpSupport.validateWebhookUrl(rawWebhook, allowLoopbackWebhook, false);
    } else if (normalizedChannels.contains(AlertNotifyChannel.WEBHOOK.name())) {
      throw new InfraException(
          400,
          "INFRA_WEBHOOK_URL_REQUIRED",
          "infra.error.webhookUrlRequired",
          "启用 WEBHOOK 通道时必须填写合法的 Webhook 地址");
    }
    boolean enabled = request.enabled() == null || Boolean.TRUE.equals(request.enabled());
    return new ValidatedRule(
        code,
        name,
        request.metricKey(),
        request.operator(),
        request.thresholdValue(),
        request.severity(),
        cooldown,
        List.copyOf(normalizedChannels),
        validatedWebhook,
        enabled);
  }

  private static double extractMetricValue(
      final InfraMetricSnapshotEntity snapshot, final String metricKey) {
    AlertMetricKey key;
    try {
      key = AlertMetricKey.valueOf(metricKey);
    } catch (IllegalArgumentException ex) {
      return 0.0;
    }
    return switch (key) {
      case SERVICE_DOWN_COUNT -> snapshot.getServicesDown();
      case MQ_READY_MESSAGES -> snapshot.getMqMessagesReady();
      case MQ_DLQ_MESSAGES -> snapshot.getMqDlqMessages();
      case OUTBOX_DEAD_COUNT -> snapshot.getOutboxDead();
      case ROUTE_ERROR_RATE -> snapshot.getRouteErrorRate();
    };
  }

  private static boolean evaluateCondition(
      final double metricValue, final String operator, final double thresholdValue) {
    AlertOperator op;
    try {
      op = AlertOperator.valueOf(operator);
    } catch (IllegalArgumentException ex) {
      return false;
    }
    return switch (op) {
      case GT -> metricValue > thresholdValue;
      case GTE -> metricValue >= thresholdValue;
      case EQ -> Math.abs(metricValue - thresholdValue) < FLOAT_EPSILON;
    };
  }

  private static boolean isInCooldown(final InfraAlertRuleEntity rule, final Instant now) {
    if (rule.getLastTriggeredAt() == null || rule.getCooldownMinutes() <= 0) {
      return false;
    }
    return now.isBefore(
        rule.getLastTriggeredAt().plus(Duration.ofMinutes(rule.getCooldownMinutes())));
  }

  private static InfraAlertEventEntity buildAlertEvent(
      final InfraAlertRuleEntity rule, final double metricVal, final Instant now) {
    String opSymbol =
        switch (AlertOperator.valueOf(rule.getOperator())) {
          case GT -> ">";
          case GTE -> ">=";
          case EQ -> "==";
        };
    String message =
        truncate(
            "["
                + rule.getSeverity()
                + "] "
                + rule.getName()
                + ": 指标 "
                + rule.getMetricKey()
                + " 当前值 "
                + formatMetric(metricVal)
                + " 触发阈值 "
                + opSymbol
                + " "
                + formatMetric(rule.getThresholdValue()),
            512);
    InfraAlertEventEntity evt = new InfraAlertEventEntity();
    evt.setId(UUID.randomUUID().toString());
    evt.setRuleId(rule.getId());
    evt.setRuleCode(rule.getCode());
    evt.setRuleName(rule.getName());
    evt.setMetricKey(rule.getMetricKey());
    evt.setMetricValue(metricVal);
    evt.setThresholdValue(rule.getThresholdValue());
    evt.setSeverity(rule.getSeverity());
    evt.setStatus(AlertEventStatus.FIRING.name());
    evt.setMessage(message);
    evt.setTriggeredAt(now);
    return evt;
  }

  private static Pageable normalizeValidatedPageable(
      final @Nullable Pageable pageable,
      final Set<String> allowedSortFields,
      final Sort defaultSort) {
    Pageable normalized = InfraTableQuerySupport.normalizePageable(pageable);
    Sort sort = normalized.getSort();
    if (sort.isUnsorted()) {
      return PageRequest.of(normalized.getPageNumber(), normalized.getPageSize(), defaultSort);
    }
    for (Sort.Order order : sort) {
      if (!allowedSortFields.contains(order.getProperty())) {
        throw new InfraException(
            400, "INFRA_INVALID_QUERY", "infra.error.invalidQuery", "不支持的排序字段");
      }
    }
    return PageRequest.of(
        normalized.getPageNumber(),
        normalized.getPageSize(),
        sort.and(Sort.by(Sort.Order.desc("id"))));
  }

  private static Specification<InfraAlertRuleEntity> buildRuleSpecification(
      final @Nullable Map<String, String> filters) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      predicates.add(cb.isNull(root.get("deletedAt")));
      if (filters != null && !filters.isEmpty()) {
        String keyword = InfraActorAccess.trimToNull(filters.get("keyword"));
        if (keyword != null) {
          String pattern = "%" + keyword.toLowerCase(Locale.ROOT) + "%";
          predicates.add(
              cb.or(
                  cb.like(cb.lower(root.get("code")), pattern),
                  cb.like(cb.lower(root.get("name")), pattern),
                  cb.like(cb.lower(root.get("metricKey")), pattern)));
        }
        addColumnPredicates(predicates, root, cb, filters, RULE_SORT_AND_FILTER_FIELDS);
      }
      return cb.and(predicates.toArray(new Predicate[0]));
    };
  }

  private static Specification<InfraAlertEventEntity> buildEventSpecification(
      final @Nullable Map<String, String> filters) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      if (filters != null && !filters.isEmpty()) {
        String keyword = InfraActorAccess.trimToNull(filters.get("keyword"));
        if (keyword != null) {
          String pattern = "%" + keyword.toLowerCase(Locale.ROOT) + "%";
          predicates.add(
              cb.or(
                  cb.like(cb.lower(root.get("ruleCode")), pattern),
                  cb.like(cb.lower(root.get("ruleName")), pattern),
                  cb.like(cb.lower(root.get("message")), pattern)));
        }
        addColumnPredicates(predicates, root, cb, filters, EVENT_SORT_AND_FILTER_FIELDS);
      }
      return cb.and(predicates.toArray(new Predicate[0]));
    };
  }

  private static <T> void addColumnPredicates(
      final List<Predicate> predicates,
      final Root<T> root,
      final CriteriaBuilder cb,
      final Map<String, String> filters,
      final Set<String> allowedFields) {
    for (Map.Entry<String, String> entry : filters.entrySet()) {
      String key = entry.getKey();
      String raw = entry.getValue();
      if (key == null
          || key.startsWith("$")
          || SYSTEM_QUERY_PARAMS.contains(key)
          || !allowedFields.contains(key)
          || raw == null
          || raw.isBlank()) {
        continue;
      }
      String expr = raw.trim();
      Class<?> javaType = root.get(key).getJavaType();
      if (javaType == Boolean.class || javaType == boolean.class) {
        String val = expr.startsWith("equals:") ? expr.substring("equals:".length()) : expr;
        predicates.add(cb.equal(root.get(key), Boolean.parseBoolean(val)));
      } else if (Number.class.isAssignableFrom(javaType)
          || javaType == double.class
          || javaType == int.class
          || javaType == long.class) {
        String val = expr.startsWith("equals:") ? expr.substring("equals:".length()) : expr;
        try {
          if (javaType == int.class || javaType == Integer.class) {
            predicates.add(cb.equal(root.get(key), Integer.parseInt(val)));
          } else if (javaType == long.class || javaType == Long.class) {
            predicates.add(cb.equal(root.get(key), Long.parseLong(val)));
          } else {
            predicates.add(cb.equal(root.get(key), Double.parseDouble(val)));
          }
        } catch (NumberFormatException ex) {
          throw new InfraException(
              400, "INFRA_INVALID_QUERY", "infra.error.invalidQuery", "数值过滤条件格式无效");
        }
      } else if (javaType == String.class) {
        Expression<String> col = root.get(key);
        if (expr.startsWith("equals:")) {
          String target = expr.substring("equals:".length()).toLowerCase(Locale.ROOT);
          predicates.add(cb.equal(cb.lower(col), target));
        } else if (expr.startsWith("in:")) {
          List<String> values =
              List.of(expr.substring("in:".length()).split(",")).stream()
                  .map(String::trim)
                  .filter(s -> !s.isEmpty())
                  .map(s -> s.toLowerCase(Locale.ROOT))
                  .toList();
          if (!values.isEmpty()) {
            predicates.add(cb.lower(col).in(values));
          }
        } else {
          String target =
              expr.startsWith("like:") ? expr.substring("like:".length()) : expr;
          predicates.add(cb.like(cb.lower(col), "%" + target.toLowerCase(Locale.ROOT) + "%"));
        }
      }
    }
  }

  private MetricSnapshotPoint toPoint(final InfraMetricSnapshotEntity entity) {
    return new MetricSnapshotPoint(
        entity.getId(),
        entity.getCapturedAt(),
        entity.getServicesTotal(),
        entity.getServicesUp(),
        entity.getServicesDegraded(),
        entity.getServicesDown(),
        entity.getRouteCount(),
        entity.getRouteErrorRate(),
        entity.getMqQueuesTotal(),
        entity.getMqMessagesReady(),
        entity.getMqMessagesUnacked(),
        entity.getMqDlqMessages(),
        entity.getOutboxPending(),
        entity.getOutboxDead());
  }

  private AlertRuleView toRuleView(final InfraAlertRuleEntity entity) {
    return new AlertRuleView(
        entity.getId(),
        entity.getCode(),
        entity.getName(),
        AlertMetricKey.valueOf(entity.getMetricKey()),
        AlertOperator.valueOf(entity.getOperator()),
        entity.getThresholdValue(),
        AlertSeverity.valueOf(entity.getSeverity()),
        entity.getCooldownMinutes(),
        parseChannels(entity.getNotifyChannelsJson()),
        entity.getWebhookUrl(),
        entity.isEnabled(),
        entity.getLastTriggeredAt(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  private AlertEventView toEventView(final InfraAlertEventEntity entity) {
    return new AlertEventView(
        entity.getId(),
        entity.getRuleId(),
        entity.getRuleCode(),
        entity.getRuleName(),
        AlertMetricKey.valueOf(entity.getMetricKey()),
        entity.getMetricValue(),
        entity.getThresholdValue(),
        AlertSeverity.valueOf(entity.getSeverity()),
        AlertEventStatus.valueOf(entity.getStatus()),
        entity.getMessage(),
        entity.getTriggeredAt(),
        entity.getResolvedAt(),
        entity.getAcknowledgedBy(),
        entity.getAcknowledgedAt());
  }

  private List<String> parseChannels(final @Nullable String json) {
    if (json == null || json.isBlank()) {
      return List.of(AlertNotifyChannel.IN_APP.name());
    }
    try {
      List<String> list = mapper.readValue(json, new TypeReference<>() {});
      return list == null || list.isEmpty()
          ? List.of(AlertNotifyChannel.IN_APP.name())
          : Collections.unmodifiableList(list);
    } catch (IOException | RuntimeException ignored) {
      return List.of(AlertNotifyChannel.IN_APP.name());
    }
  }

  private String serializeChannels(final List<String> channels) {
    try {
      return mapper.writeValueAsString(channels);
    } catch (IOException | RuntimeException ex) {
      return "[\"IN_APP\"]";
    }
  }

  private static String formatMetric(final double value) {
    if (Math.floor(value) == value && Math.abs(value) < 1e15) {
      return Long.toString((long) value);
    }
    return String.format(Locale.ROOT, "%.2f", value);
  }

  private static String truncate(final String text, final int maxLen) {
    if (text == null || text.length() <= maxLen) {
      return text == null ? "" : text;
    }
    return text.substring(0, maxLen);
  }

  private <T> T inWriteTx(final java.util.function.Supplier<T> action) {
    if (writeTx == null) {
      return action.get();
    }
    return writeTx.execute(status -> action.get());
  }

  private record ValidatedRule(
      String code,
      String name,
      AlertMetricKey metricKey,
      AlertOperator operator,
      double thresholdValue,
      AlertSeverity severity,
      int cooldownMinutes,
      List<String> notifyChannels,
      @Nullable String webhookUrl,
      boolean enabled) {}

  private record PendingDispatch(
      InfraAlertEventEntity event, List<String> channels, @Nullable String webhookUrl) {}

  private record EvaluationOutcome(
      int evaluatedRules,
      int firedCount,
      int resolvedCount,
      int suppressedByCooldownCount,
      List<PendingDispatch> dispatches) {}
}
