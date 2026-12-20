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
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.enums.ButtonType;
import org.simplepoint.core.enums.ButtonVariantTypes;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.scheduler.api.constants.SchedulerDictionaryCodes;
import org.springframework.core.annotation.Order;

/** Public projection of a scheduled job definition returned by REST and RPC APIs. */
@Schema(title = "i18n:scheduler.title", description = "i18n:scheduler.subtitle")
@ButtonDeclarations({
  @ButtonDeclaration(
      key = "create",
      title = "i18n:scheduler.action.create",
      authority = "scheduler.jobs.create",
      icon = "PlusOutlined",
      sort = 0,
      argumentMinSize = 0,
      argumentMaxSize = 0,
      type = ButtonType.PRIMARY,
      variant = ButtonVariantTypes.SOLID),
  @ButtonDeclaration(
      key = "executions",
      title = "i18n:scheduler.action.executions",
      authority = "scheduler.executions.view",
      icon = "HistoryOutlined",
      sort = 1,
      argumentMinSize = 1,
      argumentMaxSize = 1),
  @ButtonDeclaration(
      key = "trigger",
      title = "i18n:scheduler.action.trigger",
      authority = "scheduler.jobs.control",
      icon = "ThunderboltOutlined",
      sort = 2,
      argumentMinSize = 1,
      argumentMaxSize = 1),
  @ButtonDeclaration(
      key = "pause",
      title = "i18n:scheduler.action.pause",
      authority = "scheduler.jobs.control",
      icon = "PauseCircleOutlined",
      sort = 3,
      argumentMinSize = 1,
      argumentMaxSize = 1),
  @ButtonDeclaration(
      key = "resume",
      title = "i18n:scheduler.action.resume",
      authority = "scheduler.jobs.control",
      icon = "PlayCircleOutlined",
      sort = 4,
      argumentMinSize = 1,
      argumentMaxSize = 1),
  @ButtonDeclaration(
      key = "edit",
      title = "i18n:scheduler.action.edit",
      authority = "scheduler.jobs.edit",
      icon = Icons.EDIT,
      sort = 5,
      argumentMinSize = 1,
      argumentMaxSize = 1),
  @ButtonDeclaration(
      key = "delete",
      title = "i18n:scheduler.action.delete",
      authority = "scheduler.jobs.delete",
      icon = "DeleteOutlined",
      sort = 6,
      argumentMinSize = 1,
      argumentMaxSize = 1,
      danger = true,
      color = "danger")
})
@TableQuery(
    value = {
      @QueryField("code"),
      @QueryField("name"),
      @QueryField("description"),
      @QueryField("scope"),
      @QueryField("sourceModule"),
      @QueryField("businessKey"),
      @QueryField("handlerType"),
      @QueryField("maxRetries"),
      @QueryField("retryBackoffSeconds"),
      @QueryField("circuitBreakerThreshold"),
      @QueryField("consecutiveFailures"),
      @QueryField("status"),
      @QueryField("nextFireAt"),
      @QueryField("lastFireAt"),
      @QueryField("lastStatus"),
      @QueryField("lastError"),
      @QueryField("createdBy"),
      @QueryField("createdAt"),
      @QueryField("updatedAt")
    },
    maxPageSize = TablePagination.MAX_PAGE_SIZE)
public record ScheduledJobView(
    @Order(0)
        @Schema(
            title = "任务ID",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String id,
    @Order(3)
        @DictionaryField(SchedulerDictionaryCodes.SCOPE)
        @Schema(
            title = "i18n:scheduler.field.scope",
            allowableValues = {"PLATFORM", "TENANT"},
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        SchedulerScope scope,
    @Order(19)
        @Schema(
            title = "租户ID",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String tenantId,
    @Order(1)
        @Schema(
            title = "i18n:scheduler.field.code",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        String code,
    @Order(2)
        @Schema(
            title = "i18n:scheduler.field.name",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        String name,
    @Order(11)
        @Schema(
            title = "i18n:scheduler.field.description",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String description,
    @Order(10)
        @DictionaryField(SchedulerDictionaryCodes.SOURCE_MODULE)
        @Schema(
            title = "i18n:scheduler.field.sourceModule",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String sourceModule,
    @Order(17)
        @Schema(
            title = "业务键",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String businessKey,
    @Order(18)
        @Schema(
            title = "来源记录ID",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String sourceRecordId,
    @Order(4)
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
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        ScheduledJobHandlerType handlerType,
    @Order(20)
        @Schema(
            title = "执行参数",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        Map<String, Object> payload,
    @Order(5)
        @Schema(
            title = "i18n:scheduler.field.scheduleRule",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        ScheduleRuleSpec schedule,
    @Order(12)
        @Schema(
            title = "i18n:scheduler.field.maxRetries",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        int maxRetries,
    @Order(13)
        @Schema(
            title = "i18n:scheduler.field.retryBackoffSeconds",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        int retryBackoffSeconds,
    @Order(14)
        @Schema(
            title = "i18n:scheduler.field.circuitBreakerThreshold",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        int circuitBreakerThreshold,
    @Order(15)
        @Schema(
            title = "连续失败次数",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        int consecutiveFailures,
    @Order(6)
        @DictionaryField(SchedulerDictionaryCodes.JOB_STATUS)
        @Schema(
            title = "i18n:scheduler.field.status",
            allowableValues = {"ACTIVE", "PAUSED", "COMPLETED", "CANCELLED", "CIRCUIT_OPEN"},
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        ScheduledJobStatus status,
    @Order(7)
        @Schema(
            title = "i18n:scheduler.field.nextFireAt",
            format = "date-time",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        Instant nextFireAt,
    @Order(8)
        @Schema(
            title = "i18n:scheduler.field.lastFireAt",
            format = "date-time",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        Instant lastFireAt,
    @Order(9)
        @DictionaryField(SchedulerDictionaryCodes.EXECUTION_STATUS)
        @Schema(
            title = "i18n:scheduler.field.lastStatus",
            allowableValues = {"RUNNING", "SUCCEEDED", "FAILED", "SKIPPED", "RETRYING"},
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
        ExecutionStatus lastStatus,
    @Order(16)
        @Schema(
            title = "i18n:scheduler.exec.error",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String lastError,
    @Order(21)
        @ReferenceLabelField
        @Schema(
            title = "创建人",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        String createdBy,
    @Order(22)
        @Schema(
            title = "创建时间",
            format = "date-time",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        Instant createdAt,
    @Order(23)
        @Schema(
            title = "更新时间",
            format = "date-time",
            accessMode = Schema.AccessMode.READ_ONLY,
            extensions =
                @Extension(
                    name = "x-ui",
                    properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
        Instant updatedAt,
    @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY)
        @JsonProperty("$displayLabels")
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        Map<String, ReferenceLabel> displayLabels) {

  /** Copies payload map so views are immutable. */
  public ScheduledJobView {
    payload = payload == null ? Map.of() : Map.copyOf(payload);
    displayLabels =
        displayLabels == null || displayLabels.isEmpty() ? null : Map.copyOf(displayLabels);
  }

  /** Backward-compatible constructor omitting {@code displayLabels}. */
  public ScheduledJobView(
      final String id,
      final SchedulerScope scope,
      final String tenantId,
      final String code,
      final String name,
      final String description,
      final String sourceModule,
      final String businessKey,
      final String sourceRecordId,
      final ScheduledJobHandlerType handlerType,
      final Map<String, Object> payload,
      final ScheduleRuleSpec schedule,
      final int maxRetries,
      final int retryBackoffSeconds,
      final int circuitBreakerThreshold,
      final int consecutiveFailures,
      final ScheduledJobStatus status,
      final Instant nextFireAt,
      final Instant lastFireAt,
      final ExecutionStatus lastStatus,
      final String lastError,
      final String createdBy,
      final Instant createdAt,
      final Instant updatedAt) {
    this(
        id,
        scope,
        tenantId,
        code,
        name,
        description,
        sourceModule,
        businessKey,
        sourceRecordId,
        handlerType,
        payload,
        schedule,
        maxRetries,
        retryBackoffSeconds,
        circuitBreakerThreshold,
        consecutiveFailures,
        status,
        nextFireAt,
        lastFireAt,
        lastStatus,
        lastError,
        createdBy,
        createdAt,
        updatedAt,
        null);
  }
}
