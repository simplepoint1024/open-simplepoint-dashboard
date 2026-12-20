package org.simplepoint.plugin.infra.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Persistent middleware provider connection configuration supporting pluggable message brokers,
 * service registries, and configuration centers.
 */
@Entity
@Table(
    name = "simpoint_infra_provider_configs",
    uniqueConstraints = {
      @UniqueConstraint(name = "uk_infra_provider_code", columnNames = {"code"})
    },
    indexes = {
      @Index(name = "idx_infra_provider_cat_type", columnList = "category, provider_type")
    })
public class InfraProviderConfigEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "code", length = 64, nullable = false)
  private String code;

  @Column(name = "name", length = 128, nullable = false)
  private String name;

  @Column(name = "category", length = 32, nullable = false)
  private String category;

  @Column(name = "provider_type", length = 32, nullable = false)
  private String providerType;

  @Column(name = "endpoint", length = 512)
  private String endpoint;

  @Column(name = "username", length = 128)
  private String username;

  @Column(name = "secret_encrypted", columnDefinition = "text")
  private String secretEncrypted;

  @Column(name = "namespace_or_vhost", length = 256)
  private String namespaceOrVhost;

  @Column(name = "options_json", columnDefinition = "text")
  private String optionsJson;

  @Column(name = "enabled", nullable = false)
  private boolean enabled = true;

  @Column(name = "default_provider", nullable = false)
  private boolean defaultProvider;

  @Column(name = "health_status", length = 32, nullable = false)
  private String healthStatus = "UNKNOWN";

  @Column(name = "last_checked_at")
  private Instant lastCheckedAt;

  @Column(name = "last_error", length = 512)
  private String lastError;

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

  public String getCategory() {
    return category;
  }

  public void setCategory(final String category) {
    this.category = category;
  }

  public String getProviderType() {
    return providerType;
  }

  public void setProviderType(final String providerType) {
    this.providerType = providerType;
  }

  public String getEndpoint() {
    return endpoint;
  }

  public void setEndpoint(final String endpoint) {
    this.endpoint = endpoint;
  }

  public String getUsername() {
    return username;
  }

  public void setUsername(final String username) {
    this.username = username;
  }

  public String getSecretEncrypted() {
    return secretEncrypted;
  }

  public void setSecretEncrypted(final String secretEncrypted) {
    this.secretEncrypted = secretEncrypted;
  }

  public String getNamespaceOrVhost() {
    return namespaceOrVhost;
  }

  public void setNamespaceOrVhost(final String namespaceOrVhost) {
    this.namespaceOrVhost = namespaceOrVhost;
  }

  public String getOptionsJson() {
    return optionsJson;
  }

  public void setOptionsJson(final String optionsJson) {
    this.optionsJson = optionsJson;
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

  public String getHealthStatus() {
    return healthStatus;
  }

  public void setHealthStatus(final String healthStatus) {
    this.healthStatus = healthStatus;
  }

  public Instant getLastCheckedAt() {
    return lastCheckedAt;
  }

  public void setLastCheckedAt(final Instant lastCheckedAt) {
    this.lastCheckedAt = lastCheckedAt;
  }

  public String getLastError() {
    return lastError;
  }

  public void setLastError(final String lastError) {
    this.lastError = lastError;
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
