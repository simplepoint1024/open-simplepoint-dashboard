package org.simplepoint.plugin.portal.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;

/** Stores a user's selected preferred portal inside a given workspace for the Portal Switcher. */
@Entity
@Table(
    name = "simpoint_portal_user_preferences",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_portal_user_pref_workspace_user",
          columnNames = {"workspace", "user_id"})
    })
public class PortalUserPreferenceEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "workspace", length = 160, nullable = false)
  private String workspace;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "user_id", length = 64, nullable = false)
  private String userId;

  @Column(name = "preferred_portal_id", length = 64)
  private String preferredPortalId;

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

  public String getPreferredPortalId() {
    return preferredPortalId;
  }

  public void setPreferredPortalId(final String preferredPortalId) {
    this.preferredPortalId = preferredPortalId;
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
