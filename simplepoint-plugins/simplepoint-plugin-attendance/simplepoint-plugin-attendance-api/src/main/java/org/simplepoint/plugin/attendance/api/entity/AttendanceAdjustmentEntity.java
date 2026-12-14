package org.simplepoint.plugin.attendance.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/**
 * Approved leave, makeup punch, overtime, business-trip, or field-work overlay that reconciles
 * raw punches into authoritative daily attendance outcomes.
 */
@Getter
@Setter
@Entity
@Table(name = "simpoint_attendance_adjustments")
public class AttendanceAdjustmentEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "workspace", length = 160, nullable = false)
  private String workspace;

  @Column(name = "user_id", length = 64, nullable = false)
  private String userId;

  @Column(name = "work_date", length = 16, nullable = false)
  private String workDate;

  @Column(name = "adjustment_type", length = 32, nullable = false)
  private String adjustmentType;

  @Column(name = "leave_type", length = 64)
  private String leaveType;

  @Column(name = "duration_hours", precision = 8, scale = 2)
  private BigDecimal durationHours;

  @Column(name = "duration_days", precision = 8, scale = 2)
  private BigDecimal durationDays;

  @Column(name = "effective_time", length = 16)
  private String effectiveTime;

  @Column(name = "source_type", length = 48, nullable = false)
  private String sourceType;

  @Column(name = "source_id", length = 128)
  private String sourceId;

  @Column(name = "operation_id", length = 160, nullable = false)
  private String operationId;

  @Column(name = "status", length = 24, nullable = false)
  private String status;

  @Column(name = "remark", length = 500)
  private String remark;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "created_by", length = 128)
  private String createdBy;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Version
  @Column(name = "version")
  private Long version;
}
