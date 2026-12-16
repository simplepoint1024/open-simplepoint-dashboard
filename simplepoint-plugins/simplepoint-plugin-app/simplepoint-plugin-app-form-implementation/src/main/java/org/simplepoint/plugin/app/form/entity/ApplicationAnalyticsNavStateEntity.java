package org.simplepoint.plugin.app.form.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Per-tenant root directory presentation and revision state for analytics dashboard menus. */
@Entity
@Table(name = "simpoint_app_analytics_nav_state")
@Getter
@Setter
public class ApplicationAnalyticsNavStateEntity {
  @Id
  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "root_name", length = 100, nullable = false)
  private String rootName;

  @Column(name = "root_name_localization", columnDefinition = "text")
  private String rootNameLocalizationJson;

  @Column(name = "root_icon", length = 64)
  private String rootIcon;

  @Column(name = "tenant_parent_code", length = 128)
  private String tenantParentCode;

  @Column(name = "navigation_revision", nullable = false)
  private long navigationRevision;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;
}
