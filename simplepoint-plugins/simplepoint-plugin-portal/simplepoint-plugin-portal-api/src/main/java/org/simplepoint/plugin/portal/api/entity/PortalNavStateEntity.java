package org.simplepoint.plugin.portal.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.convert.LocalizedTextConverter;

/** Per-tenant durable navigation state and version fence for portal directory synchronization. */
@Entity
@Table(name = "simpoint_portal_nav_state")
public class PortalNavStateEntity {

  @Id
  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "root_name", length = 100, nullable = false)
  private String rootName = "企业门户";

  @Convert(converter = LocalizedTextConverter.class)
  @Column(name = "root_name_localization", columnDefinition = "text")
  private LocalizedText rootNameLocalization;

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

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(final String tenantId) {
    this.tenantId = tenantId;
  }

  public String getRootName() {
    return rootName;
  }

  public void setRootName(final String rootName) {
    this.rootName = rootName;
  }

  public LocalizedText getRootNameLocalization() {
    return rootNameLocalization;
  }

  public void setRootNameLocalization(final LocalizedText rootNameLocalization) {
    this.rootNameLocalization = rootNameLocalization;
  }

  public String getRootIcon() {
    return rootIcon;
  }

  public void setRootIcon(final String rootIcon) {
    this.rootIcon = rootIcon;
  }

  public String getTenantParentCode() {
    return tenantParentCode;
  }

  public void setTenantParentCode(final String tenantParentCode) {
    this.tenantParentCode = tenantParentCode;
  }

  public long getNavigationRevision() {
    return navigationRevision;
  }

  public void setNavigationRevision(final long navigationRevision) {
    this.navigationRevision = navigationRevision;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(final Instant updatedAt) {
    this.updatedAt = updatedAt;
  }

  public String getUpdatedBy() {
    return updatedBy;
  }

  public void setUpdatedBy(final String updatedBy) {
    this.updatedBy = updatedBy;
  }
}
