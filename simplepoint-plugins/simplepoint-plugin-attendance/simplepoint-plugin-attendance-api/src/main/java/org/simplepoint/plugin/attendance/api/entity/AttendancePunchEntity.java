package org.simplepoint.plugin.attendance.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Immutable server-timestamped attendance punch audit record. */
@Getter
@Setter
@Entity
@Table(name = "simpoint_attendance_punches")
public class AttendancePunchEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "workspace", length = 160, nullable = false)
  private String workspace;

  @Column(name = "user_id", length = 64, nullable = false)
  private String userId;

  @Column(name = "group_id", length = 64)
  private String groupId;

  @Column(name = "work_date", length = 16, nullable = false)
  private String workDate;

  @Column(name = "punch_type", length = 24, nullable = false)
  private String punchType;

  @Column(name = "status", length = 24, nullable = false)
  private String status;

  @Column(name = "punched_at", nullable = false)
  private Instant punchedAt;

  @Column(name = "latitude")
  private Double latitude;

  @Column(name = "longitude")
  private Double longitude;

  @Column(name = "accuracy_meters")
  private Double accuracyMeters;

  @Column(name = "coordinate_system", length = 16)
  private String coordinateSystem;

  @Column(name = "distance_meters")
  private Double distanceMeters;

  @Column(name = "matched_site_name", length = 120)
  private String matchedSiteName;

  @Column(name = "matched_wifi_ssid", length = 120)
  private String matchedWifiSsid;

  @Column(name = "address", length = 300)
  private String address;

  @Column(name = "field_work", nullable = false)
  private boolean fieldWork;

  @Column(name = "field_work_reason", length = 500)
  private String fieldWorkReason;

  @Column(name = "photo_attachment_id", length = 128)
  private String photoAttachmentId;

  @Column(name = "mock_detected", nullable = false)
  private boolean mockDetected;

  @Column(name = "device_id", length = 128)
  private String deviceId;

  @Column(name = "idempotency_key", length = 128, nullable = false)
  private String idempotencyKey;

  @Column(name = "nonce", length = 128)
  private String nonce;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;
}
