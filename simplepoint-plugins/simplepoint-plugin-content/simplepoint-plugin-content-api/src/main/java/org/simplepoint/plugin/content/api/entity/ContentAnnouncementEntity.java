package org.simplepoint.plugin.content.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Enterprise announcement entity supporting audience targeting, pinning, expiry, and mandatory read-receipt acknowledgement. */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_content_announcements",
    indexes = {
      @Index(name = "idx_content_ann_scope_status", columnList = "scope_type, tenant_id, status, deleted_at"),
      @Index(name = "idx_content_ann_pin_publish", columnList = "pinned, publish_at, created_at")
    })
public class ContentAnnouncementEntity {

  @Id
  @Column(length = 64, nullable = false)
  private String id;

  @Column(name = "scope_type", length = 24, nullable = false)
  private String scopeType = "TENANT";

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "code", length = 64, nullable = false)
  private String code;

  @Column(name = "title", length = 240, nullable = false)
  private String title;

  @Column(name = "title_localization_json", columnDefinition = "text")
  private String titleLocalizationJson;

  @Column(name = "summary", length = 500)
  private String summary;

  @Column(name = "content_markdown", columnDefinition = "text", nullable = false)
  private String contentMarkdown;

  @Column(name = "category", length = 32, nullable = false)
  private String category = "GENERAL";

  @Column(name = "priority", length = 24, nullable = false)
  private String priority = "NORMAL";

  @Column(name = "status", length = 24, nullable = false)
  private String status = "DRAFT";

  @Column(name = "pinned", nullable = false)
  private boolean pinned;

  @Column(name = "popup_on_login", nullable = false)
  private boolean popupOnLogin;

  @Column(name = "require_ack", nullable = false)
  private boolean requireAck;

  @Column(name = "audience_type", length = 24, nullable = false)
  private String audienceType = "ALL";

  @Column(name = "audience_ids_json", columnDefinition = "text")
  private String audienceIdsJson;

  @Column(name = "attachments_json", columnDefinition = "text")
  private String attachmentsJson;

  @Column(name = "workflow_definition_key", length = 128)
  private String workflowDefinitionKey;

  @Column(name = "workflow_instance_id", length = 64)
  private String workflowInstanceId;

  @Column(name = "publish_at")
  private Instant publishAt;

  @Column(name = "expire_at")
  private Instant expireAt;

  @Column(name = "published_by", length = 128)
  private String publishedBy;

  @Column(name = "published_by_name", length = 160)
  private String publishedByName;

  @Column(name = "view_count", nullable = false)
  private long viewCount;

  @Column(name = "read_count", nullable = false)
  private long readCount;

  @Column(name = "ack_count", nullable = false)
  private long ackCount;

  @Column(name = "target_user_count", nullable = false)
  private long targetUserCount;

  @Column(name = "created_by", length = 128)
  private String createdBy;

  @Column(name = "created_by_name", length = 160)
  private String createdByName;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  @Version
  private Long version;
}
