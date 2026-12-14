package org.simplepoint.plugin.attendance.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Per-user, per-day shift or rest-day roster entry supporting multi-shift daily scheduling. */
@Getter
@Setter
@Entity
@Table(name = "simpoint_attendance_rosters")
public class AttendanceRosterEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "workspace", length = 160, nullable = false)
  private String workspace;

  @Column(name = "group_id", length = 64)
  private String groupId;

  @Column(name = "user_id", length = 64, nullable = false)
  private String userId;

  @Column(name = "work_date", length = 16, nullable = false)
  private String workDate;

  @Column(name = "shift_id", length = 64)
  private String shiftId;

  @Column(name = "is_rest_day", nullable = false)
  private boolean restDay;

  @Column(name = "remark", length = 300)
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
