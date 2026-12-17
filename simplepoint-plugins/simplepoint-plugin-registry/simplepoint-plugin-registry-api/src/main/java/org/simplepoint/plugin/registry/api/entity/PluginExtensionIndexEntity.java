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
 * Flattened extension point index record backing high-speed extension discovery and cross-plugin
 * extension key conflict detection.
 */
@Entity
@Table(
    name = "simpoint_plg_extension_index",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_plg_ext_scope_type_key",
          columnNames = {"scope_owner_key", "extension_type", "extension_key"})
    },
    indexes = {
      @Index(name = "idx_plg_ext_plugin_enabled", columnList = "plugin_id, enabled"),
      @Index(name = "idx_plg_ext_type_enabled", columnList = "extension_type, enabled"),
      @Index(
          name = "idx_plg_ext_scope_type_key",
          columnList = "scope_owner_key, extension_type, extension_key")
    })
public class PluginExtensionIndexEntity {

  /** Scope owner key used for platform-wide extensions shared across tenants. */
  public static final String PLATFORM_SCOPE_OWNER_KEY = "__PLATFORM__";

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "scope_owner_key", length = 64, nullable = false)
  private String scopeOwnerKey = PLATFORM_SCOPE_OWNER_KEY;

  @Column(name = "plugin_id", length = 128, nullable = false)
  private String pluginId;

  @Column(name = "plugin_version", length = 64, nullable = false)
  private String pluginVersion;

  @Column(name = "extension_type", length = 48, nullable = false)
  private String extensionType;

  @Column(name = "extension_key", length = 192, nullable = false)
  private String extensionKey;

  @Column(name = "extension_version", length = 64)
  private String extensionVersion;

  @Column(name = "title", length = 200)
  private String title;

  @Column(name = "description", length = 1000)
  private String description;

  @Column(name = "required_authority", length = 192)
  private String requiredAuthority;

  @Column(name = "remote_component", length = 255)
  private String remoteComponent;

  @Column(name = "descriptor_json", columnDefinition = "text")
  private String descriptorJson;

  @Column(name = "enabled", nullable = false)
  private boolean enabled = true;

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

  public String getScopeOwnerKey() {
    return scopeOwnerKey;
  }

  public void setScopeOwnerKey(final String scopeOwnerKey) {
    this.scopeOwnerKey = scopeOwnerKey;
  }

  public String getPluginId() {
    return pluginId;
  }

  public void setPluginId(final String pluginId) {
    this.pluginId = pluginId;
  }

  public String getPluginVersion() {
    return pluginVersion;
  }

  public void setPluginVersion(final String pluginVersion) {
    this.pluginVersion = pluginVersion;
  }

  public String getExtensionType() {
    return extensionType;
  }

  public void setExtensionType(final String extensionType) {
    this.extensionType = extensionType;
  }

  public String getExtensionKey() {
    return extensionKey;
  }

  public void setExtensionKey(final String extensionKey) {
    this.extensionKey = extensionKey;
  }

  public String getExtensionVersion() {
    return extensionVersion;
  }

  public void setExtensionVersion(final String extensionVersion) {
    this.extensionVersion = extensionVersion;
  }

  public String getTitle() {
    return title;
  }

  public void setTitle(final String title) {
    this.title = title;
  }

  public String getDescription() {
    return description;
  }

  public void setDescription(final String description) {
    this.description = description;
  }

  public String getRequiredAuthority() {
    return requiredAuthority;
  }

  public void setRequiredAuthority(final String requiredAuthority) {
    this.requiredAuthority = requiredAuthority;
  }

  public String getRemoteComponent() {
    return remoteComponent;
  }

  public void setRemoteComponent(final String remoteComponent) {
    this.remoteComponent = remoteComponent;
  }

  public String getDescriptorJson() {
    return descriptorJson;
  }

  public void setDescriptorJson(final String descriptorJson) {
    this.descriptorJson = descriptorJson;
  }

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(final boolean enabled) {
    this.enabled = enabled;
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
