package org.simplepoint.plugin.scheduler.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;
import org.simplepoint.plugin.scheduler.api.model.ExecutionStatus;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.SchedulerScope;

/** Durable audit record for each scheduled or manual execution attempt. */
@Getter
@Setter
@Entity
@Table(name = "sp_scheduler_job_executions")
public class ScheduledJobExecutionEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "job_id", length = 64, nullable = false)
  private String jobId;

  @Enumerated(EnumType.STRING)
  @Column(name = "scope", length = 16, nullable = false)
  private SchedulerScope scope;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "job_name", length = 160, nullable = false)
  private String jobName;

  @Enumerated(EnumType.STRING)
  @Column(name = "handler_type", length = 40, nullable = false)
  private ScheduledJobHandlerType handlerType;

  @Column(name = "trigger_type", length = 16, nullable = false)
  private String triggerType;

  @Column(name = "scheduled_at", nullable = false)
  private Instant scheduledAt;

  @Column(name = "started_at", nullable = false)
  private Instant startedAt;

  @Column(name = "finished_at")
  private Instant finishedAt;

  @Column(name = "duration_ms")
  private Long durationMs;

  @Column(name = "attempt", nullable = false)
  private int attempt;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", length = 24, nullable = false)
  private ExecutionStatus status;

  @Column(name = "result_summary", length = 512)
  private String resultSummary;

  @Column(name = "error_message", length = 1000)
  private String errorMessage;

  @Column(name = "executor_node", length = 128)
  private String executorNode;

  @Column(name = "triggered_by", length = 64)
  private String triggeredBy;
}
