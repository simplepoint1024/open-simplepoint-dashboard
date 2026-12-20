package org.simplepoint.plugin.content.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Unified per-user read, acknowledgement, and like ledger for announcements, policies, and news. */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_content_receipts",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_content_receipt_item_user",
            columnNames = {"content_type", "content_id", "user_id"}),
    indexes = {
      @Index(name = "idx_content_receipt_lookup", columnList = "content_type, content_id, acknowledged"),
      @Index(name = "idx_content_receipt_user", columnList = "user_id, content_type")
    })
public class ContentReceiptEntity {

  @Id
  @Column(length = 64, nullable = false)
  private String id;

  @Column(name = "content_type", length = 24, nullable = false)
  private String contentType;

  @Column(name = "content_id", length = 64, nullable = false)
  private String contentId;

  @Column(name = "scope_type", length = 24, nullable = false)
  private String scopeType;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "user_id", length = 128, nullable = false)
  private String userId;

  @Column(name = "user_name", length = 160)
  private String userName;

  @Column(name = "department_name", length = 160)
  private String departmentName;

  @Column(name = "read_at", nullable = false)
  private Instant readAt;

  @Column(name = "acknowledged", nullable = false)
  private boolean acknowledged;

  @Column(name = "acknowledged_at")
  private Instant acknowledgedAt;

  @Column(name = "ack_remark", length = 300)
  private String ackRemark;

  @Column(name = "liked", nullable = false)
  private boolean liked;

  @Column(name = "liked_at")
  private Instant likedAt;
}
