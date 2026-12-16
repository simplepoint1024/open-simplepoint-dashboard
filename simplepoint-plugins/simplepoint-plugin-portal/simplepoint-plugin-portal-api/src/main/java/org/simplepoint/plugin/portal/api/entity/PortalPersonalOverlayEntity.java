package org.simplepoint.plugin.portal.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Per-user, per-portal personal customization overlay scoped to one workspace. Applied at
 * runtime exclusively to non-locked widgets.
 */
@Entity
@Table(
    name = "simpoint_portal_personal_overlays",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_portal_overlay_workspace_user_portal",
          columnNames = {"workspace", "user_id", "portal_id"})
    },
    indexes = {
      @Index(
          name = "idx_portal_overlay_workspace_user",
          columnList = "workspace, user_id")
    })
public class PortalPersonalOverlayEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "workspace", length = 160, nullable = false)
  private String workspace;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "user_id", length = 64, nullable = false)
  private String userId;

  @Column(name = "portal_id", length = 64, nullable = false)
  private String portalId;

  @Column(name = "overlay_json", columnDefinition = "text", nullable = false)
  private String overlayJson;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version
  @Column(name = "version")
  private Long version;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getWorkspace() {
    return workspace;
  }

  public void setWorkspace(final String workspace) {
    this.workspace = workspace;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(final String tenantId) {
    this.tenantId = tenantId;
  }

  public String getUserId() {
    return userId;
  }

  public void setUserId(final String userId) {
    this.userId = userId;
  }

  public String getPortalId() {
    return portalId;
  }

  public void setPortalId(final String portalId) {
    this.portalId = portalId;
  }

  public String getOverlayJson() {
    return overlayJson;
  }

  public void setOverlayJson(final String overlayJson) {
    this.overlayJson = overlayJson;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(final Instant createdAt) {
    this.createdAt = createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(final Instant updatedAt) {
    this.updatedAt = updatedAt;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }
}
