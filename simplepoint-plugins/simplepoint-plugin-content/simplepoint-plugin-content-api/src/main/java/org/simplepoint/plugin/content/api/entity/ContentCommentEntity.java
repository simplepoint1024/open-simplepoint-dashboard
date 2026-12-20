package org.simplepoint.plugin.content.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Moderated comment attached to an enterprise news article. */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_content_comments",
    indexes = {
      @Index(name = "idx_content_comments_news", columnList = "news_id, status, deleted_at, created_at")
    })
public class ContentCommentEntity {

  @Id
  @Column(length = 64, nullable = false)
  private String id;

  @Column(name = "news_id", length = 64, nullable = false)
  private String newsId;

  @Column(name = "scope_type", length = 24, nullable = false)
  private String scopeType;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "user_id", length = 128, nullable = false)
  private String userId;

  @Column(name = "user_name", length = 160)
  private String userName;

  @Column(name = "body", length = 1000, nullable = false)
  private String body;

  @Column(name = "status", length = 24, nullable = false)
  private String status = "APPROVED";

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;
}
