package org.simplepoint.plugin.infra.api.model;

import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.springframework.core.annotation.Order;

/**
 * Transportable DTO contracts and enumerations for infrastructure time-series metric snapshots and
 * threshold alert governance.
 */
public final class InfraObservabilityModels {

  private InfraObservabilityModels() {}

  /** Supported infrastructure metric keys evaluated by threshold alert rules. */
  public enum AlertMetricKey {
    SERVICE_DOWN_COUNT,
    MQ_READY_MESSAGES,
    MQ_DLQ_MESSAGES,
    OUTBOX_DEAD_COUNT,
    ROUTE_ERROR_RATE
  }

  /** Comparison operators supported by threshold alert rules. */
  public enum AlertOperator {
    GT,
    GTE,
    EQ
  }

  /** Alert severity levels. */
  public enum AlertSeverity {
    WARNING,
    CRITICAL
  }

  /** Lifecycle states of an emitted alert event. */
  public enum AlertEventStatus {
    FIRING,
    RESOLVED,
    ACKNOWLEDGED
  }

  /** Supported outbound alert notification channels. */
  public enum AlertNotifyChannel {
    IN_APP,
    WEBHOOK
  }

  /** Single time-series observation point for cockpit trend charts. */
  public record MetricSnapshotPoint(
      String id,
      Instant capturedAt,
      int servicesTotal,
      int servicesUp,
      int servicesDegraded,
      int servicesDown,
      int routeCount,
      double routeErrorRate,
      int mqQueuesTotal,
      long mqMessagesReady,
      long mqMessagesUnacked,
      long mqDlqMessages,
      long outboxPending,
      long outboxDead) {}

  /** Summary report returned after capturing a snapshot and evaluating all enabled alert rules. */
  public record AlertEvaluationSummary(
      MetricSnapshotPoint snapshot,
      int evaluatedRules,
      int firedCount,
      int resolvedCount,
      int suppressedByCooldownCount,
      int dispatchedNotifications) {}

  /** Public table projection for an infrastructure threshold alert rule. */
  @TableQuery(
      value = {
        @QueryField("code"),
        @QueryField("name"),
        @QueryField("metricKey"),
        @QueryField("operator"),
        @QueryField("thresholdValue"),
        @QueryField("severity"),
        @QueryField("cooldownMinutes"),
        @QueryField("enabled"),
        @QueryField("lastTriggeredAt"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record AlertRuleView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              title = "i18n:infra.alert.rule.code",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String code,
      @Order(2)
          @Schema(
              title = "i18n:infra.alert.rule.name",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(3)
          @Schema(
              title = "i18n:infra.alert.rule.metricKey",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          AlertMetricKey metricKey,
      @Order(4)
          @Schema(
              title = "i18n:infra.alert.rule.operator",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          AlertOperator operator,
      @Order(5)
          @Schema(
              title = "i18n:infra.alert.rule.thresholdValue",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          double thresholdValue,
      @Order(6)
          @Schema(
              title = "i18n:infra.alert.rule.severity",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          AlertSeverity severity,
      @Order(7)
          @Schema(
              title = "i18n:infra.alert.rule.cooldownMinutes",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int cooldownMinutes,
      @Order(8)
          @Schema(
              title = "i18n:infra.alert.rule.notifyChannels",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          List<String> notifyChannels,
      @Order(9)
          @Schema(
              title = "i18n:infra.alert.rule.webhookUrl",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          @Nullable String webhookUrl,
      @Order(10)
          @Schema(
              title = "i18n:infra.alert.rule.enabled",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean enabled,
      @Order(11)
          @Schema(
              title = "i18n:infra.alert.rule.lastTriggeredAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable Instant lastTriggeredAt,
      @Order(12)
          @Schema(
              title = "i18n:infra.common.createdAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant createdAt,
      @Order(13)
          @Schema(
              title = "i18n:infra.common.updatedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant updatedAt) {

    /** Keeps notification channel list immutable. */
    public AlertRuleView {
      notifyChannels = notifyChannels == null ? List.of() : List.copyOf(notifyChannels);
    }
  }

  /** Create or update payload for a threshold alert rule. */
  public record SaveAlertRuleRequest(
      String code,
      String name,
      AlertMetricKey metricKey,
      AlertOperator operator,
      double thresholdValue,
      AlertSeverity severity,
      @Nullable Integer cooldownMinutes,
      @Nullable List<String> notifyChannels,
      @Nullable String webhookUrl,
      @Nullable Boolean enabled) {

    /** Keeps channel list immutable when present. */
    public SaveAlertRuleRequest {
      notifyChannels = notifyChannels == null ? null : List.copyOf(notifyChannels);
    }
  }

  /** Public table projection for an emitted alert event. */
  @TableQuery(
      value = {
        @QueryField("ruleCode"),
        @QueryField("ruleName"),
        @QueryField("metricKey"),
        @QueryField("severity"),
        @QueryField("status"),
        @QueryField("metricValue"),
        @QueryField("thresholdValue"),
        @QueryField("triggeredAt"),
        @QueryField("resolvedAt"),
        @QueryField("acknowledgedBy")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record AlertEventView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String ruleId,
      @Order(2)
          @Schema(
              title = "i18n:infra.alert.event.ruleCode",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String ruleCode,
      @Order(3)
          @Schema(
              title = "i18n:infra.alert.event.ruleName",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String ruleName,
      @Order(4)
          @Schema(
              title = "i18n:infra.alert.event.metricKey",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          AlertMetricKey metricKey,
      @Order(5)
          @Schema(
              title = "i18n:infra.alert.event.metricValue",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          double metricValue,
      @Order(6)
          @Schema(
              title = "i18n:infra.alert.event.thresholdValue",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          double thresholdValue,
      @Order(7)
          @Schema(
              title = "i18n:infra.alert.event.severity",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          AlertSeverity severity,
      @Order(8)
          @Schema(
              title = "i18n:infra.alert.event.status",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          AlertEventStatus status,
      @Order(9)
          @Schema(
              title = "i18n:infra.alert.event.message",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String message,
      @Order(10)
          @Schema(
              title = "i18n:infra.alert.event.triggeredAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant triggeredAt,
      @Order(11)
          @Schema(
              title = "i18n:infra.alert.event.resolvedAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable Instant resolvedAt,
      @Order(12)
          @Schema(
              title = "i18n:infra.alert.event.acknowledgedBy",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String acknowledgedBy,
      @Order(13)
          @Schema(
              title = "i18n:infra.alert.event.acknowledgedAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable Instant acknowledgedAt) {}

  /** Optional note payload when acknowledging an active alert event. */
  public record AcknowledgeAlertRequest(@Nullable String note) {}
}
