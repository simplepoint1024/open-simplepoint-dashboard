package org.simplepoint.plugin.content.service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.scheduler.api.model.HolidayPolicy;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobUpsertRequest;
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Shared non-transactional scheduler registration, workflow key formatting, and scope helpers for
 * Enterprise Content Center lifecycle automation.
 */
final class ContentSchedulerSupport {

  static final String SOURCE_MODULE = "content";
  static final String DEFAULT_TIME_ZONE = "Asia/Shanghai";
  static final String ACTION_PUBLISH = "PUBLISH";
  static final String ACTION_EXPIRE = "EXPIRE";
  static final String ACTION_REMIND_UNREAD = "REMIND_UNREAD";

  private static final Logger log = LoggerFactory.getLogger(ContentSchedulerSupport.class);

  private ContentSchedulerSupport() {}

  static String businessKey(
      final String contentType, final String contentId, final String action) {
    return "content:" + contentType + ":" + contentId + ":" + action;
  }

  static String workflowBusinessKey(final String contentType, final String contentId) {
    return "content:" + contentType + ":" + contentId;
  }

  static boolean isPendingApproval(final @Nullable String status) {
    return "IN_APPROVAL".equals(status) || "PENDING_REVIEW".equals(status);
  }

  static boolean isSubmittableStatus(final @Nullable String status) {
    return "DRAFT".equals(status) || "REJECTED".equals(status);
  }

  static boolean tenantMatches(
      final String scopeType,
      final @Nullable String entityTenantId,
      final @Nullable String requestedTenantId) {
    String cleanRequested =
        requestedTenantId == null || requestedTenantId.isBlank()
            ? null
            : requestedTenantId.trim();
    if ("PLATFORM".equalsIgnoreCase(scopeType)) {
      return cleanRequested == null;
    }
    return cleanRequested != null && Objects.equals(entityTenantId, cleanRequested);
  }

  static Map<String, Object> buildRemindResult(
      final int remindedCount, final int totalAudience, final int alreadyAcknowledgedCount) {
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("remindedCount", remindedCount);
    result.put("totalAudience", totalAudience);
    result.put("alreadyAcknowledgedCount", alreadyAcknowledgedCount);
    return result;
  }

  /**
   * Registers or updates a one-shot {@link ScheduledJobHandlerType#CONTENT_LIFECYCLE} job via
   * {@link SchedulerControlPort}. Callers MUST invoke this strictly outside database transactions.
   */
  static void upsertOneShotJob(
      final @Nullable ObjectProvider<SchedulerControlPort> provider,
      final @Nullable String tenantId,
      final String contentType,
      final String contentId,
      final String action,
      final String title,
      final Instant fireAt,
      final @Nullable String actorId) {
    SchedulerControlPort control = provider == null ? null : provider.getIfAvailable();
    if (control == null || fireAt == null) {
      return;
    }
    String normalizedAction = action.trim().toUpperCase(Locale.ROOT);
    String actionLabel =
        switch (normalizedAction) {
          case ACTION_PUBLISH -> "定时发布";
          case ACTION_EXPIRE -> "到期自动下线";
          case ACTION_REMIND_UNREAD -> "未签收自动催办";
          default -> normalizedAction;
        };
    String safeTitle = title == null ? contentId : title.trim();
    String jobName = truncate("[" + actionLabel + "] " + safeTitle, 160);
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("contentType", contentType);
    payload.put("contentId", contentId);
    payload.put("action", normalizedAction);
    ScheduleRuleSpec schedule =
        new ScheduleRuleSpec(
            ScheduleMode.ONCE,
            fireAt,
            null,
            null,
            DEFAULT_TIME_ZONE,
            null,
            HolidayPolicy.RUN,
            null,
            null);
    try {
      control.upsertManagedJob(
          new ScheduledJobUpsertRequest(
              tenantId,
              SOURCE_MODULE,
              businessKey(contentType, contentId, normalizedAction),
              contentId,
              jobName,
              "企业内容中心自动编排的生命周期定时任务 (" + contentType + "/" + normalizedAction + ")",
              ScheduledJobHandlerType.CONTENT_LIFECYCLE,
              payload,
              schedule,
              2,
              60,
              actorId));
    } catch (RuntimeException ex) {
      log.warn(
          "Failed to upsert scheduler job {} for content {}:{}: {}",
          normalizedAction,
          contentType,
          contentId,
          ex.getMessage());
    }
  }

  /** Cancels a single managed content lifecycle job strictly outside database transactions. */
  static void cancelJob(
      final @Nullable ObjectProvider<SchedulerControlPort> provider,
      final @Nullable String tenantId,
      final String contentType,
      final String contentId,
      final String action,
      final @Nullable String actorId) {
    SchedulerControlPort control = provider == null ? null : provider.getIfAvailable();
    if (control == null) {
      return;
    }
    try {
      control.cancelManagedJob(
          tenantId, SOURCE_MODULE, businessKey(contentType, contentId, action), actorId);
    } catch (RuntimeException ex) {
      log.warn(
          "Failed to cancel scheduler job {} for content {}:{}: {}",
          action,
          contentType,
          contentId,
          ex.getMessage());
    }
  }

  /** Cancels all managed lifecycle jobs attached to a content record outside database transactions. */
  static void cancelRecordJobs(
      final @Nullable ObjectProvider<SchedulerControlPort> provider,
      final @Nullable String tenantId,
      final String contentId,
      final @Nullable String actorId) {
    SchedulerControlPort control = provider == null ? null : provider.getIfAvailable();
    if (control == null) {
      return;
    }
    try {
      control.cancelManagedJobsByRecord(tenantId, SOURCE_MODULE, contentId, actorId);
    } catch (RuntimeException ex) {
      log.warn(
          "Failed to cancel scheduler jobs for content record {}: {}",
          contentId,
          ex.getMessage());
    }
  }

  private static String truncate(final String text, final int max) {
    return text.length() <= max ? text : text.substring(0, max);
  }
}
