package org.simplepoint.plugin.portal.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.convert.LocalizedTextConverter;

/** Tenant-owned custom portal navigation directory node synced to managed tenant resources. */
@Entity
@Table(
    name = "simpoint_portal_nav_directories",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_portal_nav_dir_tenant_code",
          columnNames = {"tenant_id", "code"})
    },
    indexes = {
      @Index(
          name = "idx_portal_nav_dir_tenant_parent_sort",
          columnList = "tenant_id, parent_id, sort_order")
    })
public class PortalNavDirectoryEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "parent_id", length = 64)
  private String parentId;

  @Column(name = "code", length = 64, nullable = false)
  private String code;

  @Column(name = "name", length = 100, nullable = false)
  private String name;

  @Convert(converter = LocalizedTextConverter.class)
  @Column(name = "name_localization", columnDefinition = "text")
  private LocalizedText nameLocalization;

  @Column(name = "icon", length = 64)
  private String icon;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  @Column(name = "managed_key", length = 128, nullable = false)
  private String managedKey;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(final String tenantId) {
    this.tenantId = tenantId;
  }

  public String getParentId() {
    return parentId;
  }

  public void setParentId(final String parentId) {
    this.parentId = parentId;
  }

  public String getCode() {
    return code;
  }

  public void setCode(final String code) {
    this.code = code;
  }

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }

  public LocalizedText getNameLocalization() {
    return nameLocalization;
  }

  public void setNameLocalization(final LocalizedText nameLocalization) {
    this.nameLocalization = nameLocalization;
  }

  public String getIcon() {
    return icon;
  }

  public void setIcon(final String icon) {
    this.icon = icon;
  }

  public int getSortOrder() {
    return sortOrder;
  }

  public void setSortOrder(final int sortOrder) {
    this.sortOrder = sortOrder;
  }

  public String getManagedKey() {
    return managedKey;
  }

  public void setManagedKey(final String managedKey) {
    this.managedKey = managedKey;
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
}
