package org.simplepoint.plugin.mobile.release.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Persisted mobile application release record storing platform, version metadata, update policy,
 * external or object-storage download reference, and audit fields.
 */
@Entity
@Table(
    name = "simpoint_mobile_app_releases",
    indexes = {
      @Index(
          name = "idx_mobile_release_platform_status_build",
          columnList = "platform, status, build_number, deleted_at"),
      @Index(
          name = "idx_mobile_release_platform_build_deleted",
          columnList = "platform, build_number, deleted_at")
    })
public class MobileAppReleaseEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "platform", length = 16, nullable = false)
  private String platform;

  @Column(name = "version_name", length = 64, nullable = false)
  private String versionName;

  @Column(name = "build_number", nullable = false)
  private Long buildNumber;

  @Column(name = "status", length = 16, nullable = false)
  private String status;

  @Column(name = "force_update", nullable = false)
  private boolean forceUpdate;

  @Column(name = "min_supported_build_number")
  private Long minSupportedBuildNumber;

  @Column(name = "release_notes", columnDefinition = "text")
  private String releaseNotes;

  @Column(name = "download_url", length = 1024)
  private String downloadUrl;

  @Column(name = "storage_object_id", length = 64)
  private String storageObjectId;

  @Column(name = "storage_tenant_id", length = 64)
  private String storageTenantId;

  @Column(name = "file_name", length = 255)
  private String fileName;

  @Column(name = "file_size")
  private Long fileSize;

  @Column(name = "sha256", length = 64)
  private String sha256;

  @Column(name = "published_at")
  private Instant publishedAt;

  @Column(name = "published_by", length = 128)
  private String publishedBy;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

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

  public String getPlatform() {
    return platform;
  }

  public void setPlatform(final String platform) {
    this.platform = platform;
  }

  public String getVersionName() {
    return versionName;
  }

  public void setVersionName(final String versionName) {
    this.versionName = versionName;
  }

  public Long getBuildNumber() {
    return buildNumber;
  }

  public void setBuildNumber(final Long buildNumber) {
    this.buildNumber = buildNumber;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(final String status) {
    this.status = status;
  }

  public boolean isForceUpdate() {
    return forceUpdate;
  }

  public void setForceUpdate(final boolean forceUpdate) {
    this.forceUpdate = forceUpdate;
  }

  public Long getMinSupportedBuildNumber() {
    return minSupportedBuildNumber;
  }

  public void setMinSupportedBuildNumber(final Long minSupportedBuildNumber) {
    this.minSupportedBuildNumber = minSupportedBuildNumber;
  }

  public String getReleaseNotes() {
    return releaseNotes;
  }

  public void setReleaseNotes(final String releaseNotes) {
    this.releaseNotes = releaseNotes;
  }

  public String getDownloadUrl() {
    return downloadUrl;
  }

  public void setDownloadUrl(final String downloadUrl) {
    this.downloadUrl = downloadUrl;
  }

  public String getStorageObjectId() {
    return storageObjectId;
  }

  public void setStorageObjectId(final String storageObjectId) {
    this.storageObjectId = storageObjectId;
  }

  public String getStorageTenantId() {
    return storageTenantId;
  }

  public void setStorageTenantId(final String storageTenantId) {
    this.storageTenantId = storageTenantId;
  }

  public String getFileName() {
    return fileName;
  }

  public void setFileName(final String fileName) {
    this.fileName = fileName;
  }

  public Long getFileSize() {
    return fileSize;
  }

  public void setFileSize(final Long fileSize) {
    this.fileSize = fileSize;
  }

  public String getSha256() {
    return sha256;
  }

  public void setSha256(final String sha256) {
    this.sha256 = sha256;
  }

  public Instant getPublishedAt() {
    return publishedAt;
  }

  public void setPublishedAt(final Instant publishedAt) {
    this.publishedAt = publishedAt;
  }

  public String getPublishedBy() {
    return publishedBy;
  }

  public void setPublishedBy(final String publishedBy) {
    this.publishedBy = publishedBy;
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

  public Instant getDeletedAt() {
    return deletedAt;
  }

  public void setDeletedAt(final Instant deletedAt) {
    this.deletedAt = deletedAt;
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
