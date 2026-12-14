package org.simplepoint.plugin.attendance.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Monthly attendance closing lock preventing post-close punches or adjustments prior to payroll. */
@Getter
@Setter
@Entity
@Table(name = "simpoint_attendance_period_locks")
public class AttendancePeriodLockEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "workspace", length = 160, nullable = false)
  private String workspace;

  @Column(name = "year_month", length = 16, nullable = false)
  private String yearMonth;

  @Column(name = "status", length = 24, nullable = false)
  private String status;

  @Column(name = "locked_by", length = 128)
  private String lockedBy;

  @Column(name = "locked_at")
  private Instant lockedAt;

  @Column(name = "unlock_reason", length = 500)
  private String unlockReason;

  @Column(name = "source_submission_id", length = 128)
  private String sourceSubmissionId;

  @Column(name = "snapshot_json", columnDefinition = "text")
  private String snapshotJson;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version
  @Column(name = "version")
  private Long version;
}
