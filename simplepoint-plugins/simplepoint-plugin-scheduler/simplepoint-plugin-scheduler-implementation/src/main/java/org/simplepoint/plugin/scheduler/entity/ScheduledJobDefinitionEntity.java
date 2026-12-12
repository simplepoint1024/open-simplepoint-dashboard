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
import org.simplepoint.plugin.scheduler.api.model.HolidayPolicy;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobStatus;
import org.simplepoint.plugin.scheduler.api.model.SchedulerScope;

/** Persistent metadata, schedule rule, governance limits, and state for one scheduled job. */
@Getter
@Setter
@Entity
@Table(name = "sp_scheduler_job_definitions")
public class ScheduledJobDefinitionEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Enumerated(EnumType.STRING)
  @Column(name = "scope", length = 16, nullable = false)
  private SchedulerScope scope;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "code", length = 96, nullable = false)
  private String code;

  @Column(name = "name", length = 160, nullable = false)
  private String name;

  @Column(name = "description", length = 512)
  private String description;

  @Column(name = "source_module", length = 64, nullable = false)
  private String sourceModule;

  @Column(name = "business_key", length = 160)
  private String businessKey;

  @Column(name = "source_record_id", length = 64)
  private String sourceRecordId;

  @Enumerated(EnumType.STRING)
  @Column(name = "handler_type", length = 40, nullable = false)
  private ScheduledJobHandlerType handlerType;

  @Column(name = "payload_json", columnDefinition = "TEXT")
  private String payloadJson;

  @Enumerated(EnumType.STRING)
  @Column(name = "schedule_mode", length = 16, nullable = false)
  private ScheduleMode scheduleMode;

  @Column(name = "cron_expression", length = 128)
  private String cronExpression;

  @Column(name = "interval_seconds")
  private Integer intervalSeconds;

  @Column(name = "fire_at")
  private Instant fireAt;

  @Column(name = "time_zone", length = 64, nullable = false)
  private String timeZone;

  @Column(name = "calendar_code", length = 64)
  private String calendarCode;

  @Enumerated(EnumType.STRING)
  @Column(name = "holiday_policy", length = 24, nullable = false)
  private HolidayPolicy holidayPolicy;

  @Column(name = "start_at")
  private Instant startAt;

  @Column(name = "end_at")
  private Instant endAt;

  @Column(name = "max_retries", nullable = false)
  private int maxRetries;

  @Column(name = "retry_backoff_seconds", nullable = false)
  private int retryBackoffSeconds;

  @Column(name = "circuit_breaker_threshold", nullable = false)
  private int circuitBreakerThreshold;

  @Column(name = "consecutive_failures", nullable = false)
  private int consecutiveFailures;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", length = 24, nullable = false)
  private ScheduledJobStatus status;

  @Column(name = "next_fire_at")
  private Instant nextFireAt;

  @Column(name = "last_fire_at")
  private Instant lastFireAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "last_status", length = 24)
  private ExecutionStatus lastStatus;

  @Column(name = "last_error", length = 1000)
  private String lastError;

  @Column(name = "generation", nullable = false)
  private long generation;

  @Column(name = "created_by", length = 64)
  private String createdBy;

  @Column(name = "updated_by", length = 64)
  private String updatedBy;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;
}
