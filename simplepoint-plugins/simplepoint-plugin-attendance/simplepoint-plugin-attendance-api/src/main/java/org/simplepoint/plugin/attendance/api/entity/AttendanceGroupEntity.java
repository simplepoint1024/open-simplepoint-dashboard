package org.simplepoint.plugin.attendance.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Tenant-scoped attendance group storing shift times, GPS geofences, and Wi-Fi BSSID hashes. */
@Getter
@Setter
@Entity
@Table(name = "simpoint_attendance_groups")
public class AttendanceGroupEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "workspace", length = 160, nullable = false)
  private String workspace;

  @Column(name = "name", length = 120, nullable = false)
  private String name;

  @Column(name = "time_zone", length = 64, nullable = false)
  private String timeZone;

  @Column(name = "shift_start_time", length = 16, nullable = false)
  private String shiftStartTime;

  @Column(name = "shift_end_time", length = 16, nullable = false)
  private String shiftEndTime;

  @Column(name = "grace_minutes", nullable = false)
  private int graceMinutes;

  @Column(name = "allow_field_work", nullable = false)
  private boolean allowFieldWork;

  @Column(name = "require_field_work_photo", nullable = false)
  private boolean requireFieldWorkPhoto;

  @Column(name = "reject_mock_location", nullable = false)
  private boolean rejectMockLocation;

  @Column(name = "geofences_json", columnDefinition = "text", nullable = false)
  private String geofencesJson;

  @Column(name = "wifi_whitelist_json", columnDefinition = "text", nullable = false)
  private String wifiWhitelistJson;

  @Column(name = "work_calendar_code", length = 64)
  private String workCalendarCode;

  @Column(name = "default_shift_id", length = 64)
  private String defaultShiftId;

  @Column(name = "scheduling_mode", length = 24, nullable = false)
  private String schedulingMode = "FIXED";

  @Column(name = "department_ids_json", columnDefinition = "text", nullable = false)
  private String departmentIdsJson = "[]";

  @Column(name = "member_user_ids_json", columnDefinition = "text", nullable = false)
  private String memberUserIdsJson = "[]";

  @Column(name = "excluded_user_ids_json", columnDefinition = "text", nullable = false)
  private String excludedUserIdsJson = "[]";

  @Column(name = "is_default", nullable = false)
  private boolean defaultGroup;

  @Column(name = "reminder_before_minutes", nullable = false)
  private int reminderBeforeMinutes = 10;

  @Column(name = "reminder_after_minutes", nullable = false)
  private int reminderAfterMinutes = 15;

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
