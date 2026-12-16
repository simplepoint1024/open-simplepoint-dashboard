package org.simplepoint.plugin.app.form.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Persisted tenant-scoped cross-application analytics dashboard configuration. */
@Entity
@Table(name = "simpoint_app_analytics_dashboards")
@Getter
@Setter
public class ApplicationAnalyticsDashboardEntity {
  @Id
  @Column(length = 36)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(length = 64, nullable = false)
  private String code;

  @Column(length = 120, nullable = false)
  private String name;

  @Column(length = 500)
  private String description;

  @Column(name = "definition_json", columnDefinition = "text", nullable = false)
  private String definitionJson;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  @Column(length = 16, nullable = false)
  private String status = "PUBLISHED";

  @Column(name = "resource_id", length = 64)
  private String resourceId;

  @Column(name = "resource_code", length = 128)
  private String resourceCode;

  @Column(name = "managed_key", length = 128)
  private String managedKey;

  @Column(name = "lifecycle_generation", nullable = false)
  private long lifecycleGeneration;

  @Column(name = "nav_directory_id", length = 64)
  private String navDirectoryId;

  @Column(name = "created_by", length = 64, nullable = false)
  private String createdBy;

  @Column(name = "updated_by", length = 64, nullable = false)
  private String updatedBy;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version
  @Column(nullable = false)
  private long version;
}
