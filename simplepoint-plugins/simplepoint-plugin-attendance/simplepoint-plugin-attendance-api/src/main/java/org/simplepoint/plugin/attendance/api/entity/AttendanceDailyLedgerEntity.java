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

/** Server-computed daily attendance settlement record combining roster, calendar, punches, and adjustments. */
@Getter
@Setter
@Entity
@Table(name = "simpoint_attendance_daily_ledger")
public class AttendanceDailyLedgerEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "workspace", length = 160, nullable = false)
  private String workspace;

  @Column(name = "user_id", length = 64, nullable = false)
  private String userId;

  @Column(name = "group_id", length = 64)
  private String groupId;

  @Column(name = "shift_id", length = 64)
  private String shiftId;

  @Column(name = "shift_name", length = 120)
  private String shiftName;

  @Column(name = "work_date", length = 16, nullable = false)
  private String workDate;

  @Column(name = "day_type", length = 24, nullable = false)
  private String dayType;

  @Column(name = "status", length = 32, nullable = false)
  private String status;

  @Column(name = "check_in_at")
  private Instant checkInAt;

  @Column(name = "check_out_at")
  private Instant checkOutAt;

  @Column(name = "late_minutes", nullable = false)
  private int lateMinutes;

  @Column(name = "early_leave_minutes", nullable = false)
  private int earlyLeaveMinutes;

  @Column(name = "work_minutes", nullable = false)
  private int workMinutes;

  @Column(name = "overtime_minutes", nullable = false)
  private int overtimeMinutes;

  @Column(name = "leave_days", precision = 6, scale = 2, nullable = false)
  private BigDecimal leaveDays = BigDecimal.ZERO;

  @Column(name = "trip_days", precision = 6, scale = 2, nullable = false)
  private BigDecimal tripDays = BigDecimal.ZERO;

  @Column(name = "field_work_count", nullable = false)
  private int fieldWorkCount;

  @Column(name = "missing_punch_count", nullable = false)
  private int missingPunchCount;

  @Column(name = "abnormal", nullable = false)
  private boolean abnormal;

  @Column(name = "summary_note", length = 500)
  private String summaryNote;

  @Column(name = "recalculated_at", nullable = false)
  private Instant recalculatedAt;

  @Version
  @Column(name = "version")
  private Long version;
}
