package org.simplepoint.plugin.portal.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.convert.LocalizedTextConverter;

/**
 * Tenant-owned enterprise portal definition storing draft and published declarative documents,
 * audience rules, display priority, and localized metadata.
 */
@Entity
@Table(
    name = "simpoint_portal_definitions",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_portal_definition_tenant_code",
          columnNames = {"tenant_id", "code"})
    },
    indexes = {
      @Index(
          name = "idx_portal_definition_tenant_status_priority",
          columnList = "tenant_id, status, priority, deleted_at"),
      @Index(
          name = "idx_portal_definition_scope_tenant_status",
          columnList = "scope_type, tenant_id, status, priority, deleted_at")
    })
public class PortalDefinitionEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "code", length = 64, nullable = false)
  private String code;

  @Column(name = "name", length = 120, nullable = false)
  private String name;

  @Convert(converter = LocalizedTextConverter.class)
  @Column(name = "name_localization", columnDefinition = "text")
  private LocalizedText nameLocalization;

  @Column(name = "description", length = 500)
  private String description;

  @Convert(converter = LocalizedTextConverter.class)
  @Column(name = "description_localization", columnDefinition = "text")
  private LocalizedText descriptionLocalization;

  @Column(name = "icon", length = 64)
  private String icon;

  @Column(name = "priority", nullable = false)
  private int priority;

  @Column(name = "status", length = 16, nullable = false)
  private String status;

  @Column(name = "audience_json", columnDefinition = "text", nullable = false)
  private String audienceJson;

  @Column(name = "draft_document_json", columnDefinition = "text", nullable = false)
  private String draftDocumentJson;

  @Column(name = "published_document_json", columnDefinition = "text")
  private String publishedDocumentJson;

  @Column(name = "published_version")
  private Integer publishedVersion;

  @Column(name = "published_at")
  private Instant publishedAt;

  @Column(name = "published_by", length = 128)
  private String publishedBy;

  @Column(name = "allow_user_customization", nullable = false)
  private boolean allowUserCustomization = true;

  @Column(name = "effective_from")
  private Instant effectiveFrom;

  @Column(name = "effective_to")
  private Instant effectiveTo;

  @Column(name = "scope_type", length = 16, nullable = false)
  private String scopeType = "TENANT";

  @Column(name = "show_in_home_switcher", nullable = false)
  private boolean showInHomeSwitcher = true;

  @Column(name = "resource_id", length = 64)
  private String resourceId;

  @Column(name = "resource_code", length = 128)
  private String resourceCode;

  @Column(name = "managed_key", length = 128)
  private String managedKey;

  @Column(name = "lifecycle_generation", nullable = false)
  private long lifecycleGeneration;

  @Column(name = "nav_directory_id", length = 64)
  private String navDirectoryId;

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

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(final String tenantId) {
    this.tenantId = tenantId;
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

  public String getDescription() {
    return description;
  }

  public void setDescription(final String description) {
    this.description = description;
  }

  public LocalizedText getDescriptionLocalization() {
    return descriptionLocalization;
  }

  public void setDescriptionLocalization(final LocalizedText descriptionLocalization) {
    this.descriptionLocalization = descriptionLocalization;
  }

  public String getIcon() {
    return icon;
  }

  public void setIcon(final String icon) {
    this.icon = icon;
  }

  public int getPriority() {
    return priority;
  }

  public void setPriority(final int priority) {
    this.priority = priority;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(final String status) {
    this.status = status;
  }

  public String getAudienceJson() {
    return audienceJson;
  }

  public void setAudienceJson(final String audienceJson) {
    this.audienceJson = audienceJson;
  }

  public String getDraftDocumentJson() {
    return draftDocumentJson;
  }

  public void setDraftDocumentJson(final String draftDocumentJson) {
    this.draftDocumentJson = draftDocumentJson;
  }

  public String getPublishedDocumentJson() {
    return publishedDocumentJson;
  }

  public void setPublishedDocumentJson(final String publishedDocumentJson) {
    this.publishedDocumentJson = publishedDocumentJson;
  }

  public Integer getPublishedVersion() {
    return publishedVersion;
  }

  public void setPublishedVersion(final Integer publishedVersion) {
    this.publishedVersion = publishedVersion;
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

  public boolean isAllowUserCustomization() {
    return allowUserCustomization;
  }

  public void setAllowUserCustomization(final boolean allowUserCustomization) {
    this.allowUserCustomization = allowUserCustomization;
  }

  public Instant getEffectiveFrom() {
    return effectiveFrom;
  }

  public void setEffectiveFrom(final Instant effectiveFrom) {
    this.effectiveFrom = effectiveFrom;
  }

  public Instant getEffectiveTo() {
    return effectiveTo;
  }

  public void setEffectiveTo(final Instant effectiveTo) {
    this.effectiveTo = effectiveTo;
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

  public String getScopeType() {
    return scopeType;
  }

  public void setScopeType(final String scopeType) {
    this.scopeType = scopeType;
  }

  public boolean isShowInHomeSwitcher() {
    return showInHomeSwitcher;
  }

  public void setShowInHomeSwitcher(final boolean showInHomeSwitcher) {
    this.showInHomeSwitcher = showInHomeSwitcher;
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

  public String getNavDirectoryId() {
    return navDirectoryId;
  }

  public void setNavDirectoryId(final String navDirectoryId) {
    this.navDirectoryId = navDirectoryId;
  }
}
