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

/** Enterprise news article entity supporting channels, covers, portal banner carousel promotion, likes, and comments. */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_content_news",
    indexes = {
      @Index(name = "idx_content_news_scope_status", columnList = "scope_type, tenant_id, status, deleted_at"),
      @Index(name = "idx_content_news_carousel", columnList = "carousel_featured, carousel_order, publish_at")
    })
public class ContentNewsEntity {

  @Id
  @Column(length = 64, nullable = false)
  private String id;

  @Column(name = "scope_type", length = 24, nullable = false)
  private String scopeType = "TENANT";

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "title", length = 240, nullable = false)
  private String title;

  @Column(name = "title_localization_json", columnDefinition = "text")
  private String titleLocalizationJson;

  @Column(name = "channel", length = 32, nullable = false)
  private String channel = "COMPANY";

  @Column(name = "tags_json", columnDefinition = "text")
  private String tagsJson;

  @Column(name = "summary", length = 500)
  private String summary;

  @Column(name = "content_markdown", columnDefinition = "text", nullable = false)
  private String contentMarkdown;

  @Column(name = "cover_image_url", length = 512)
  private String coverImageUrl;

  @Column(name = "attachments_json", columnDefinition = "text")
  private String attachmentsJson;

  @Column(name = "status", length = 24, nullable = false)
  private String status = "DRAFT";

  @Column(name = "headline", nullable = false)
  private boolean headline;

  @Column(name = "carousel_featured", nullable = false)
  private boolean carouselFeatured;

  @Column(name = "carousel_order", nullable = false)
  private int carouselOrder = 100;

  @Column(name = "allow_comments", nullable = false)
  private boolean allowComments = true;

  @Column(name = "author_name", length = 160)
  private String authorName;

  @Column(name = "source_department_name", length = 160)
  private String sourceDepartmentName;

  @Column(name = "publish_at")
  private Instant publishAt;

  @Column(name = "published_by", length = 128)
  private String publishedBy;

  @Column(name = "published_by_name", length = 160)
  private String publishedByName;

  @Column(name = "view_count", nullable = false)
  private long viewCount;

  @Column(name = "like_count", nullable = false)
  private long likeCount;

  @Column(name = "comment_count", nullable = false)
  private long commentCount;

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
