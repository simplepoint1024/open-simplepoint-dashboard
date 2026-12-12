package org.simplepoint.plugin.scheduler.api.model;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Map;

/** Public projection of a scheduled job definition returned by REST and RPC APIs. */
public record ScheduledJobView(
    @Schema(title = "任务ID") String id,
    @Schema(title = "作用域") SchedulerScope scope,
    @Schema(title = "租户ID") String tenantId,
    @Schema(title = "任务编码") String code,
    @Schema(title = "任务名称") String name,
    @Schema(title = "任务描述") String description,
    @Schema(title = "来源模块") String sourceModule,
    @Schema(title = "业务键") String businessKey,
    @Schema(title = "来源记录ID") String sourceRecordId,
    @Schema(title = "执行器类型") ScheduledJobHandlerType handlerType,
    @Schema(title = "执行参数") Map<String, Object> payload,
    @Schema(title = "调度规则") ScheduleRuleSpec schedule,
    @Schema(title = "最大重试次数") int maxRetries,
    @Schema(title = "重试退避秒数") int retryBackoffSeconds,
    @Schema(title = "熔断阈值") int circuitBreakerThreshold,
    @Schema(title = "连续失败次数") int consecutiveFailures,
    @Schema(title = "状态") ScheduledJobStatus status,
    @Schema(title = "下次执行时间") Instant nextFireAt,
    @Schema(title = "上次执行时间") Instant lastFireAt,
    @Schema(title = "上次执行结果") ExecutionStatus lastStatus,
    @Schema(title = "最近错误") String lastError,
    @Schema(title = "创建人") String createdBy,
    @Schema(title = "创建时间") Instant createdAt,
    @Schema(title = "更新时间") Instant updatedAt) {

  /** Copies payload map so views are immutable. */
  public ScheduledJobView {
    payload = payload == null ? Map.of() : Map.copyOf(payload);
  }
}
