package org.simplepoint.plugin.app.form.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Custom directory grouping for published tenant analytics dashboards. */
@Entity
@Table(name = "simpoint_app_analytics_nav_directories")
@Getter
@Setter
public class ApplicationAnalyticsNavDirectoryEntity {
  @Id
  @Column(length = 64)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "parent_id", length = 64)
  private String parentId;

  @Column(length = 64, nullable = false)
  private String code;

  @Column(length = 100, nullable = false)
  private String name;

  @Column(name = "name_localization", columnDefinition = "text")
  private String nameLocalizationJson;

  @Column(length = 64)
  private String icon;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  @Column(name = "managed_key", length = 128, nullable = false)
  private String managedKey;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;
}
