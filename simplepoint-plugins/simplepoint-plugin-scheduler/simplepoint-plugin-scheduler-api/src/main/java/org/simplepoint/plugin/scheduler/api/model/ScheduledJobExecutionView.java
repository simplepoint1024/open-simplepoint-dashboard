package org.simplepoint.plugin.scheduler.api.model;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** Durable execution log entry returned for a scheduled job's run history. */
public record ScheduledJobExecutionView(
    @Schema(title = "执行ID") String id,
    @Schema(title = "任务ID") String jobId,
    @Schema(title = "作用域") SchedulerScope scope,
    @Schema(title = "租户ID") String tenantId,
    @Schema(title = "任务名称") String jobName,
    @Schema(title = "执行器类型") ScheduledJobHandlerType handlerType,
    @Schema(title = "触发方式") String triggerType,
    @Schema(title = "计划执行时间") Instant scheduledAt,
    @Schema(title = "开始时间") Instant startedAt,
    @Schema(title = "结束时间") Instant finishedAt,
    @Schema(title = "耗时(ms)") Long durationMs,
    @Schema(title = "重试次数") int attempt,
    @Schema(title = "状态") ExecutionStatus status,
    @Schema(title = "执行摘要") String resultSummary,
    @Schema(title = "错误信息") String errorMessage,
    @Schema(title = "执行节点") String executorNode,
    @Schema(title = "触发人") String triggeredBy) {}
