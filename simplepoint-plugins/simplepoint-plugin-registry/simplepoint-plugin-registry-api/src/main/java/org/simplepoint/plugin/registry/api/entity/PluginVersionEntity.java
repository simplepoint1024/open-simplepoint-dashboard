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
 * Immutable release version record for a plugin storing its canonical manifest JSON, optional
 * declarative bundle, and verified {@code .sppkg} archive digest metadata.
 */
@Entity
@Table(
    name = "simpoint_plg_versions",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_plg_versions_plugin_version",
          columnNames = {"plugin_id", "plugin_version"})
    },
    indexes = {
      @Index(name = "idx_plg_versions_plugin_active", columnList = "plugin_id, active")
    })
public class PluginVersionEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "plugin_id", length = 128, nullable = false)
  private String pluginId;

  @Column(name = "plugin_version", length = 64, nullable = false)
  private String pluginVersion;

  @Column(name = "schema_version", length = 32, nullable = false)
  private String schemaVersion = "sepp/v1";

  @Column(name = "manifest_json", columnDefinition = "text", nullable = false)
  private String manifestJson;

  @Column(name = "bundle_json", columnDefinition = "text")
  private String bundleJson;

  @Column(name = "package_filename", length = 255)
  private String packageFilename;

  @Column(name = "package_storage_object_id", length = 128)
  private String packageStorageObjectId;

  @Column(name = "package_sha256", length = 128)
  private String packageSha256;

  @Column(name = "package_size_bytes")
  private Long packageSizeBytes;

  @Column(name = "checksum_verified", nullable = false)
  private boolean checksumVerified;

  @Column(name = "active", nullable = false)
  private boolean active;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "created_by", length = 128)
  private String createdBy;

  @Version
  @Column(name = "version")
  private Long version;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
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

  public String getSchemaVersion() {
    return schemaVersion;
  }

  public void setSchemaVersion(final String schemaVersion) {
    this.schemaVersion = schemaVersion;
  }

  public String getManifestJson() {
    return manifestJson;
  }

  public void setManifestJson(final String manifestJson) {
    this.manifestJson = manifestJson;
  }

  public String getBundleJson() {
    return bundleJson;
  }

  public void setBundleJson(final String bundleJson) {
    this.bundleJson = bundleJson;
  }

  public String getPackageFilename() {
    return packageFilename;
  }

  public void setPackageFilename(final String packageFilename) {
    this.packageFilename = packageFilename;
  }

  public String getPackageStorageObjectId() {
    return packageStorageObjectId;
  }

  public void setPackageStorageObjectId(final String packageStorageObjectId) {
    this.packageStorageObjectId = packageStorageObjectId;
  }

  public String getPackageSha256() {
    return packageSha256;
  }

  public void setPackageSha256(final String packageSha256) {
    this.packageSha256 = packageSha256;
  }

  public Long getPackageSizeBytes() {
    return packageSizeBytes;
  }

  public void setPackageSizeBytes(final Long packageSizeBytes) {
    this.packageSizeBytes = packageSizeBytes;
  }

  public boolean isChecksumVerified() {
    return checksumVerified;
  }

  public void setChecksumVerified(final boolean checksumVerified) {
    this.checksumVerified = checksumVerified;
  }

  public boolean isActive() {
    return active;
  }

  public void setActive(final boolean active) {
    this.active = active;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(final Instant createdAt) {
    this.createdAt = createdAt;
  }

  public String getCreatedBy() {
    return createdBy;
  }

  public void setCreatedBy(final String createdBy) {
    this.createdBy = createdBy;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }
}
