package org.simplepoint.plugin.scheduler.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.scheduler.api.error.SchedulerErrorCode;
import org.simplepoint.plugin.scheduler.api.error.SchedulerException;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobCommand;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobExecutionView;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobStatus;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobView;
import org.simplepoint.plugin.scheduler.api.model.SchedulerScope;
import org.simplepoint.plugin.scheduler.entity.ScheduledJobDefinitionEntity;
import org.simplepoint.plugin.scheduler.entity.ScheduledJobExecutionEntity;
import org.springframework.data.domain.Pageable;

/** Pure mapping, payload codec, and request validation helpers for {@link SchedulerJobService}. */
final class SchedulerJobSupport {

  private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

  private SchedulerJobSupport() {}

  static void validateCommand(final SchedulerScope scope, final ScheduledJobCommand command) {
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

  static void applyRule(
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

  static ScheduledJobView toView(
      final ScheduledJobDefinitionEntity entity, final ObjectMapper json) {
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
        readPayload(entity.getPayloadJson(), json),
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

  static ScheduledJobExecutionView toExecutionView(final ScheduledJobExecutionEntity entity) {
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

  static Map<String, Object> readPayload(final @Nullable String raw, final ObjectMapper json) {
    if (raw == null || raw.isBlank()) {
      return Map.of();
    }
    try {
      return json.readValue(raw, MAP_TYPE);
    } catch (Exception ignored) {
      return Map.of();
    }
  }

  static String writePayload(
      final @Nullable Map<String, Object> payload, final ObjectMapper json) {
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

  static String normalizeCode(final @Nullable String raw) {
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

  static String managedCode(final String sourceModule, final String businessKey) {
    String base = (sourceModule + ":" + businessKey).replaceAll("[^A-Za-z0-9_.:-]", "_");
    if (base.length() <= 96) {
      return base;
    }
    return base.substring(0, 62) + "-" + Integer.toHexString(businessKey.hashCode());
  }

  static int boundedInt(
      final @Nullable Integer raw, final int fallback, final int min, final int max) {
    if (raw == null) {
      return fallback;
    }
    return Math.max(min, Math.min(max, raw));
  }

  static void validatePage(final Pageable pageable) {
    if (pageable == null
        || pageable.isUnpaged()
        || pageable.getPageSize() < 1
        || pageable.getPageSize() > TablePagination.MAX_PAGE_SIZE
        || pageable.getOffset() > Integer.MAX_VALUE) {
      throw new SchedulerException(
          SchedulerErrorCode.JOB_INVALID, "分页参数无效，每页最多 " + TablePagination.MAX_PAGE_SIZE + " 条");
    }
  }

  static @Nullable String filterValue(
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

  static String likePattern(final String keyword) {
    String lower = keyword.trim().toLowerCase(Locale.ROOT);
    if (lower.length() > 128) {
      lower = lower.substring(0, 128);
    }
    return "%" + lower.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
  }

  static SchedulerScope parseScope(final String raw) {
    try {
      return SchedulerScope.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException error) {
      throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "无效的作用域过滤条件: " + raw);
    }
  }

  static ScheduledJobStatus parseStatus(final String raw) {
    try {
      return ScheduledJobStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException error) {
      throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "无效的状态过滤条件: " + raw);
    }
  }

  static ScheduledJobHandlerType parseHandlerType(final String raw) {
    try {
      return ScheduledJobHandlerType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException error) {
      throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "无效的执行器过滤条件: " + raw);
    }
  }

  static @Nullable String trimBounded(final @Nullable String value, final int max) {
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
