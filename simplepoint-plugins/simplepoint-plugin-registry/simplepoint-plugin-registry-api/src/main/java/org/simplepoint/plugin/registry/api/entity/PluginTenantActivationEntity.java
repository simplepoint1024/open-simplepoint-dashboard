package org.simplepoint.plugin.registry.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Tenant-scoped plugin activation ledger tracking installation, suspension, soft-uninstallation,
 * bound version, and tenant configuration snapshots independently per workspace.
 */
@Entity
@Table(
    name = "simpoint_plg_tenant_activations",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_plg_tenant_act_tenant_plugin",
          columnNames = {"tenant_id", "plugin_id"})
    },
    indexes = {
      @Index(name = "idx_plg_tenant_act_tenant_status", columnList = "tenant_id, status"),
      @Index(name = "idx_plg_tenant_act_plugin_status", columnList = "plugin_id, status")
    })
public class PluginTenantActivationEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "plugin_id", length = 128, nullable = false)
  private String pluginId;

  @Column(name = "status", length = 32, nullable = false)
  private String status;

  @Column(name = "installed_version", length = 64, nullable = false)
  private String installedVersion;

  @Column(name = "config_json", columnDefinition = "text")
  private String configJson;

  @Column(name = "activated_at")
  private Instant activatedAt;

  @Column(name = "suspended_at")
  private Instant suspendedAt;

  @Column(name = "uninstalled_at")
  private Instant uninstalledAt;

  @Column(name = "resource_id", length = 64)
  private String resourceId;

  @Column(name = "resource_code", length = 120)
  private String resourceCode;

  @Column(name = "managed_key", length = 160)
  private String managedKey;

  @Column(name = "lifecycle_generation", nullable = false)
  private long lifecycleGeneration;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "created_by", length = 128)
  private String createdBy;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Version
  @Column(name = "version")
  private Long version;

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

  public String getPluginId() {
    return pluginId;
  }

  public void setPluginId(final String pluginId) {
    this.pluginId = pluginId;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(final String status) {
    this.status = status;
  }

  public String getInstalledVersion() {
    return installedVersion;
  }

  public void setInstalledVersion(final String installedVersion) {
    this.installedVersion = installedVersion;
  }

  public String getConfigJson() {
    return configJson;
  }

  public void setConfigJson(final String configJson) {
    this.configJson = configJson;
  }

  public Instant getActivatedAt() {
    return activatedAt;
  }

  public void setActivatedAt(final Instant activatedAt) {
    this.activatedAt = activatedAt;
  }

  public Instant getSuspendedAt() {
    return suspendedAt;
  }

  public void setSuspendedAt(final Instant suspendedAt) {
    this.suspendedAt = suspendedAt;
  }

  public Instant getUninstalledAt() {
    return uninstalledAt;
  }

  public void setUninstalledAt(final Instant uninstalledAt) {
    this.uninstalledAt = uninstalledAt;
  }

  public String getResourceId() {
    return resourceId;
  }

  public void setResourceId(final String resourceId) {
    this.resourceId = resourceId;
  }

  public String getResourceCode() {
    return resourceCode;
  }

  public void setResourceCode(final String resourceCode) {
    this.resourceCode = resourceCode;
  }

  public String getManagedKey() {
    return managedKey;
  }

  public void setManagedKey(final String managedKey) {
    this.managedKey = managedKey;
  }

  public long getLifecycleGeneration() {
    return lifecycleGeneration;
  }

  public void setLifecycleGeneration(final long lifecycleGeneration) {
    this.lifecycleGeneration = lifecycleGeneration;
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

  public String getCreatedBy() {
    return createdBy;
  }

  public void setCreatedBy(final String createdBy) {
    this.createdBy = createdBy;
  }

  public String getUpdatedBy() {
    return updatedBy;
  }

  public void setUpdatedBy(final String updatedBy) {
    this.updatedBy = updatedBy;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }
}
