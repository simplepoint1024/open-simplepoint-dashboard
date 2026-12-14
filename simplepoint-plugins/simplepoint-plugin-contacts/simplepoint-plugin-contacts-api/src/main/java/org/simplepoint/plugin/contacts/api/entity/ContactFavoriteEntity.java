package org.simplepoint.plugin.contacts.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/** Per-user starred contact bookmark scoped to one workspace. */
@Entity
@Table(
    name = "simpoint_contacts_favorites",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_contacts_favorite_owner_target",
            columnNames = {"workspace", "owner_user_id", "target_type", "target_id"}),
    indexes =
        @Index(
            name = "idx_contacts_favorites_owner",
            columnList = "workspace, owner_user_id, created_at"))
public class ContactFavoriteEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "workspace", length = 160, nullable = false)
  private String workspace;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "owner_user_id", length = 64, nullable = false)
  private String ownerUserId;

  @Column(name = "target_type", length = 16, nullable = false)
  private String targetType;

  @Column(name = "target_id", length = 64, nullable = false)
  private String targetId;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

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

  public String getOwnerUserId() {
    return ownerUserId;
  }

  public void setOwnerUserId(final String ownerUserId) {
    this.ownerUserId = ownerUserId;
  }

  public String getTargetType() {
    return targetType;
  }

  public void setTargetType(final String targetType) {
    this.targetType = targetType;
  }

  public String getTargetId() {
    return targetId;
  }

  public void setTargetId(final String targetId) {
    this.targetId = targetId;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(final Instant createdAt) {
    this.createdAt = createdAt;
  }
}
