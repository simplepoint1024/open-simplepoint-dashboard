package org.simplepoint.plugin.scheduler.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Map;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.api.schema.ReferenceLabel;
import org.simplepoint.api.schema.ReferenceLabelField;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.scheduler.api.constants.SchedulerDictionaryCodes;
import org.springframework.core.annotation.Order;

/** Durable execution log entry returned for a scheduled job's run history. */
@Schema(title = "i18n:scheduler.exec.title")
@TableQuery(
    value = {
      @QueryField("status"),
      @QueryField(
          value = "triggerType",
          operators = {"equals", "not:equals", "in", "not:in", "is:null", "is:not:null"}),
      @QueryField("startedAt"),
      @QueryField("scheduledAt"),
      @QueryField("finishedAt"),
      @QueryField("durationMs"),
      @QueryField("attempt"),
      @QueryField("resultSummary"),
      @QueryField("errorMessage"),
      @QueryField("executorNode"),
      @QueryField("triggeredBy"),
      @QueryField("scope"),
      @QueryField("jobName"),
      @QueryField("handlerType")
    },
    maxPageSize = TablePagination.MAX_PAGE_SIZE)
public record ScheduledJobExecutionView(
    @Order(0)
        @Schema(
            title = "执行ID",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String id,
    @Order(15)
        @Schema(
            title = "任务ID",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String jobId,
    @Order(14)
        @DictionaryField(SchedulerDictionaryCodes.SCOPE)
        @Schema(
            title = "i18n:scheduler.field.scope",
            allowableValues = {"PLATFORM", "TENANT"},
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        SchedulerScope scope,
    @Order(16)
        @Schema(
            title = "租户ID",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String tenantId,
    @Order(12)
        @Schema(
            title = "i18n:scheduler.field.name",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String jobName,
    @Order(13)
        @DictionaryField(SchedulerDictionaryCodes.HANDLER_TYPE)
        @Schema(
            title = "i18n:scheduler.field.handlerType",
            allowableValues = {
              "APP_FORM_CALLBACK",
              "NOTIFICATION_DISPATCH",
              "PLATFORM_BUILTIN",
              "INVOICE_RED_FLUSH_PATROL",
              "CONTENT_LIFECYCLE"
            },
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        ScheduledJobHandlerType handlerType,
    @Order(2)
        @DictionaryField(SchedulerDictionaryCodes.TRIGGER_TYPE)
        @Schema(
            title = "i18n:scheduler.exec.triggerType",
            allowableValues = {"SCHEDULED", "MANUAL"},
            requiredMode = Schema.RequiredMode.REQUIRED,
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        String triggerType,
    @Order(8)
        @Schema(
            title = "i18n:scheduler.exec.scheduledAt",
            format = "date-time",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        Instant scheduledAt,
    @Order(3)
        @Schema(
            title = "i18n:scheduler.exec.startedAt",
            format = "date-time",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        Instant startedAt,
    @Order(9)
        @Schema(
            title = "结束时间",
            format = "date-time",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        Instant finishedAt,
    @Order(4)
        @Schema(
            title = "i18n:scheduler.exec.durationMs",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        Long durationMs,
    @Order(5)
        @Schema(
            title = "i18n:scheduler.exec.attempt",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        int attempt,
    @Order(1)
        @DictionaryField(SchedulerDictionaryCodes.EXECUTION_STATUS)
        @Schema(
            title = "i18n:scheduler.field.status",
            allowableValues = {"RUNNING", "SUCCEEDED", "FAILED", "SKIPPED", "RETRYING"},
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        ExecutionStatus status,
    @Order(6)
        @Schema(
            title = "i18n:scheduler.exec.summary",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        String resultSummary,
    @Order(10)
        @Schema(
            title = "i18n:scheduler.exec.error",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String errorMessage,
    @Order(7)
        @Schema(
            title = "i18n:scheduler.exec.node",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        String executorNode,
    @Order(11)
        @ReferenceLabelField
        @Schema(
            title = "触发人",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String triggeredBy,
    @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY)
        @JsonProperty("$displayLabels")
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        Map<String, ReferenceLabel> displayLabels) {

  /** Defensively copies display labels. */
  public ScheduledJobExecutionView {
    displayLabels =
        displayLabels == null || displayLabels.isEmpty() ? null : Map.copyOf(displayLabels);
  }

  /** Backward-compatible constructor omitting {@code displayLabels}. */
  public ScheduledJobExecutionView(
      final String id,
      final String jobId,
      final SchedulerScope scope,
      final String tenantId,
      final String jobName,
      final ScheduledJobHandlerType handlerType,
      final String triggerType,
      final Instant scheduledAt,
      final Instant startedAt,
      final Instant finishedAt,
      final Long durationMs,
      final int attempt,
      final ExecutionStatus status,
      final String resultSummary,
      final String errorMessage,
      final String executorNode,
      final String triggeredBy) {
    this(
        id,
        jobId,
        scope,
        tenantId,
        jobName,
        handlerType,
        triggerType,
        scheduledAt,
        startedAt,
        finishedAt,
        durationMs,
        attempt,
        status,
        resultSummary,
        errorMessage,
        executorNode,
        triggeredBy,
        null);
  }
}
