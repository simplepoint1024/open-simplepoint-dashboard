package org.simplepoint.plugin.invoice.api.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Dual-scope (PLATFORM or TENANT) OCR and authenticity verification channel configuration storing
 * AES-256-GCM encrypted secrets, default routing flags, and connectivity test outcomes.
 */
@Entity
@Table(
    name = "simpoint_inv_providers",
    indexes = {
      @Index(
          name = "idx_inv_providers_scope_cat_code",
          columnList = "scope_type, tenant_id, category, code, deleted_at"),
      @Index(
          name = "idx_inv_providers_default",
          columnList = "scope_type, tenant_id, category, enabled, default_provider, deleted_at")
    })
public class InvoiceProviderConfigEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "scope_type", length = 16, nullable = false)
  private String scopeType = "TENANT";

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "category", length = 24, nullable = false)
  private String category;

  @Column(name = "code", length = 64, nullable = false)
  private String code;

  @Column(name = "name", length = 120, nullable = false)
  private String name;

  @Column(name = "provider_type", length = 64, nullable = false)
  private String providerType;

  @Column(name = "endpoint_url", length = 500)
  private String endpointUrl;

  @Column(name = "app_id", length = 128)
  private String appId;

  @Column(name = "app_key", length = 256)
  private String appKey;

  @JsonIgnore
  @Column(name = "encrypted_secret", length = 1024)
  private String encryptedSecret;

  @Column(name = "extra_config_json", columnDefinition = "text")
  private String extraConfigJson;

  @Column(name = "timeout_ms", nullable = false)
  private int timeoutMs = 8000;

  @Column(name = "enabled", nullable = false)
  private boolean enabled = true;

  @Column(name = "default_provider", nullable = false)
  private boolean defaultProvider;

  @Column(name = "last_test_status", length = 16)
  private String lastTestStatus;

  @Column(name = "last_test_message", length = 500)
  private String lastTestMessage;

  @Column(name = "last_tested_at")
  private Instant lastTestedAt;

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

  public String getScopeType() {
    return scopeType;
  }

  public void setScopeType(final String scopeType) {
    this.scopeType = scopeType;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(final String tenantId) {
    this.tenantId = tenantId;
  }

  public String getCategory() {
    return category;
  }

  public void setCategory(final String category) {
    this.category = category;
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

  public String getProviderType() {
    return providerType;
  }

  public void setProviderType(final String providerType) {
    this.providerType = providerType;
  }

  public String getEndpointUrl() {
    return endpointUrl;
  }

  public void setEndpointUrl(final String endpointUrl) {
    this.endpointUrl = endpointUrl;
  }

  public String getAppId() {
    return appId;
  }

  public void setAppId(final String appId) {
    this.appId = appId;
  }

  public String getAppKey() {
    return appKey;
  }

  public void setAppKey(final String appKey) {
    this.appKey = appKey;
  }

  public String getEncryptedSecret() {
    return encryptedSecret;
  }

  public void setEncryptedSecret(final String encryptedSecret) {
    this.encryptedSecret = encryptedSecret;
  }

  public String getExtraConfigJson() {
    return extraConfigJson;
  }

  public void setExtraConfigJson(final String extraConfigJson) {
    this.extraConfigJson = extraConfigJson;
  }

  public int getTimeoutMs() {
    return timeoutMs;
  }

  public void setTimeoutMs(final int timeoutMs) {
    this.timeoutMs = timeoutMs;
  }

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(final boolean enabled) {
    this.enabled = enabled;
  }

  public boolean isDefaultProvider() {
    return defaultProvider;
  }

  public void setDefaultProvider(final boolean defaultProvider) {
    this.defaultProvider = defaultProvider;
  }

  public String getLastTestStatus() {
    return lastTestStatus;
  }

  public void setLastTestStatus(final String lastTestStatus) {
    this.lastTestStatus = lastTestStatus;
  }

  public String getLastTestMessage() {
    return lastTestMessage;
  }

  public void setLastTestMessage(final String lastTestMessage) {
    this.lastTestMessage = lastTestMessage;
  }

  public Instant getLastTestedAt() {
    return lastTestedAt;
  }

  public void setLastTestedAt(final Instant lastTestedAt) {
    this.lastTestedAt = lastTestedAt;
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
