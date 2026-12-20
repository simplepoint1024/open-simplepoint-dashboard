package org.simplepoint.plugin.contacts.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;

/** Tenant-scoped external enterprise directory sync connector configuration. */
@Entity
@Table(
    name = "simpoint_contacts_directory_connectors",
    indexes = {
      @Index(
          name = "idx_contacts_dir_connector_tenant_code",
          columnList = "tenant_id, code, deleted_at"),
      @Index(
          name = "idx_contacts_dir_connector_tenant_created",
          columnList = "tenant_id, deleted_at, created_at")
    })
@TableQuery(
    value = {
      @QueryField("code"),
      @QueryField("name"),
      @QueryField("connectorType"),
      @QueryField("endpointUrl"),
      @QueryField("corpOrTenantId"),
      @QueryField("syncMode"),
      @QueryField("enabled"),
      @QueryField("lastSyncAt"),
      @QueryField("lastSyncStatus"),
      @QueryField("createdAt"),
      @QueryField("updatedAt")
    },
    maxPageSize = TablePagination.MAX_PAGE_SIZE)
public class DirectoryConnectorEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "code", length = 64, nullable = false)
  private String code;

  @Column(name = "name", length = 120, nullable = false)
  private String name;

  @Column(name = "connector_type", length = 24, nullable = false)
  private String connectorType;

  @Column(name = "endpoint_url", length = 512)
  private String endpointUrl;

  @Column(name = "corp_or_tenant_id", length = 160)
  private String corpOrTenantId;

  @Column(name = "app_key_or_bind_dn", length = 255)
  private String appKeyOrBindDn;

  @Column(name = "encrypted_secret", columnDefinition = "text")
  private String encryptedSecret;

  @Column(name = "base_dn", length = 255)
  private String baseDn;

  @Column(name = "user_filter", length = 512)
  private String userFilter;

  @Column(name = "dept_filter", length = 512)
  private String deptFilter;

  @Column(name = "field_mapping_json", columnDefinition = "text")
  private String fieldMappingJson;

  @Column(name = "sync_mode", length = 32, nullable = false)
  private String syncMode;

  @Column(name = "enabled", nullable = false)
  private boolean enabled;

  @Column(name = "last_sync_at")
  private Instant lastSyncAt;

  @Column(name = "last_sync_status", length = 24)
  private String lastSyncStatus;

  @Column(name = "last_sync_summary", length = 1000)
  private String lastSyncSummary;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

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

  public String getConnectorType() {
    return connectorType;
  }

  public void setConnectorType(final String connectorType) {
    this.connectorType = connectorType;
  }

  public String getEndpointUrl() {
    return endpointUrl;
  }

  public void setEndpointUrl(final String endpointUrl) {
    this.endpointUrl = endpointUrl;
  }

  public String getCorpOrTenantId() {
    return corpOrTenantId;
  }

  public void setCorpOrTenantId(final String corpOrTenantId) {
    this.corpOrTenantId = corpOrTenantId;
  }

  public String getAppKeyOrBindDn() {
    return appKeyOrBindDn;
  }

  public void setAppKeyOrBindDn(final String appKeyOrBindDn) {
    this.appKeyOrBindDn = appKeyOrBindDn;
  }

  public String getEncryptedSecret() {
    return encryptedSecret;
  }

  public void setEncryptedSecret(final String encryptedSecret) {
    this.encryptedSecret = encryptedSecret;
  }

  public String getBaseDn() {
    return baseDn;
  }

  public void setBaseDn(final String baseDn) {
    this.baseDn = baseDn;
  }

  public String getUserFilter() {
    return userFilter;
  }

  public void setUserFilter(final String userFilter) {
    this.userFilter = userFilter;
  }

  public String getDeptFilter() {
    return deptFilter;
  }

  public void setDeptFilter(final String deptFilter) {
    this.deptFilter = deptFilter;
  }

  public String getFieldMappingJson() {
    return fieldMappingJson;
  }

  public void setFieldMappingJson(final String fieldMappingJson) {
    this.fieldMappingJson = fieldMappingJson;
  }

  public String getSyncMode() {
    return syncMode;
  }

  public void setSyncMode(final String syncMode) {
    this.syncMode = syncMode;
  }

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(final boolean enabled) {
    this.enabled = enabled;
  }

  public Instant getLastSyncAt() {
    return lastSyncAt;
  }

  public void setLastSyncAt(final Instant lastSyncAt) {
    this.lastSyncAt = lastSyncAt;
  }

  public String getLastSyncStatus() {
    return lastSyncStatus;
  }

  public void setLastSyncStatus(final String lastSyncStatus) {
    this.lastSyncStatus = lastSyncStatus;
  }

  public String getLastSyncSummary() {
    return lastSyncSummary;
  }

  public void setLastSyncSummary(final String lastSyncSummary) {
    this.lastSyncSummary = lastSyncSummary;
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
}
