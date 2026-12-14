package org.simplepoint.plugin.attendance.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Reusable shift template (fixed, flexible, or overnight) owned by the attendance module. */
@Getter
@Setter
@Entity
@Table(name = "simpoint_attendance_shifts")
public class AttendanceShiftEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "workspace", length = 160, nullable = false)
  private String workspace;

  @Column(name = "code", length = 48, nullable = false)
  private String code;

  @Column(name = "name", length = 120, nullable = false)
  private String name;

  @Column(name = "shift_type", length = 24, nullable = false)
  private String shiftType;

  @Column(name = "start_time", length = 16, nullable = false)
  private String startTime;

  @Column(name = "end_time", length = 16, nullable = false)
  private String endTime;

  @Column(name = "cross_day", nullable = false)
  private boolean crossDay;

  @Column(name = "break_start_time", length = 16)
  private String breakStartTime;

  @Column(name = "break_end_time", length = 16)
  private String breakEndTime;

  @Column(name = "break_minutes", nullable = false)
  private int breakMinutes;

  @Column(name = "standard_work_minutes", nullable = false)
  private int standardWorkMinutes;

  @Column(name = "grace_minutes", nullable = false)
  private int graceMinutes;

  @Column(name = "early_grace_minutes", nullable = false)
  private int earlyGraceMinutes;

  @Column(name = "flex_minutes", nullable = false)
  private int flexMinutes;

  @Column(name = "color", length = 24)
  private String color;

  @Column(name = "enabled", nullable = false)
  private boolean enabled = true;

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
