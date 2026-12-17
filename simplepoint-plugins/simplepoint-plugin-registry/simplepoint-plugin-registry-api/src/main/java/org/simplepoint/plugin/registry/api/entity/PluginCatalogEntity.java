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
 * Platform-level master catalog record for a SimplePoint plugin across Tier 1 (native composable),
 * Tier 2 (remote extension service), and Tier 3 (declarative low-code pack).
 */
@Entity
@Table(
    name = "simpoint_plg_catalog",
    uniqueConstraints = {
      @UniqueConstraint(name = "uk_plg_catalog_plugin_id", columnNames = {"plugin_id"})
    },
    indexes = {
      @Index(name = "idx_plg_catalog_tier_status", columnList = "tier, platform_status"),
      @Index(
          name = "idx_plg_catalog_scope_tenant",
          columnList = "scope_owner_tenant_id, platform_status")
    })
public class PluginCatalogEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "plugin_id", length = 128, nullable = false)
  private String pluginId;

  @Column(name = "tier", length = 32, nullable = false)
  private String tier;

  @Column(name = "name", length = 160, nullable = false)
  private String name;

  @Column(name = "name_localization_json", columnDefinition = "text")
  private String nameLocalizationJson;

  @Column(name = "summary", length = 1000)
  private String summary;

  @Column(name = "summary_localization_json", columnDefinition = "text")
  private String summaryLocalizationJson;

  @Column(name = "vendor", length = 160)
  private String vendor;

  @Column(name = "icon", length = 255)
  private String icon;

  @Column(name = "current_version", length = 64, nullable = false)
  private String currentVersion;

  @Column(name = "platform_status", length = 32, nullable = false)
  private String platformStatus;

  @Column(name = "scope_owner_tenant_id", length = 64)
  private String scopeOwnerTenantId;

  @Column(name = "built_in", nullable = false)
  private boolean builtIn;

  @Column(name = "module_id", length = 128)
  private String moduleId;

  @Column(name = "http_namespace", length = 128)
  private String httpNamespace;

  @Column(name = "remote_endpoint", length = 512)
  private String remoteEndpoint;

  @Column(name = "frontend_remote_name", length = 128)
  private String frontendRemoteName;

  @Column(name = "frontend_remote_entry", length = 512)
  private String frontendRemoteEntry;

  @Column(name = "frontend_remote_version", length = 64)
  private String frontendRemoteVersion;

  @Column(name = "min_platform_version", length = 64)
  private String minPlatformVersion;

  @Column(name = "required_modules_json", columnDefinition = "text")
  private String requiredModulesJson;

  @Column(name = "scopes_json", columnDefinition = "text")
  private String scopesJson;

  @Column(name = "uninstall_policy_mode", length = 32, nullable = false)
  private String uninstallPolicyMode = "ARCHIVE_AND_DEGRADE";

  @Column(name = "allow_purge_after_days", nullable = false)
  private int allowPurgeAfterDays = 30;

  @Column(name = "active_reference_guard", nullable = false)
  private boolean activeReferenceGuard = true;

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

  public String getPluginId() {
    return pluginId;
  }

  public void setPluginId(final String pluginId) {
    this.pluginId = pluginId;
  }

  public String getTier() {
    return tier;
  }

  public void setTier(final String tier) {
    this.tier = tier;
  }

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }

  public String getNameLocalizationJson() {
    return nameLocalizationJson;
  }

  public void setNameLocalizationJson(final String nameLocalizationJson) {
    this.nameLocalizationJson = nameLocalizationJson;
  }

  public String getSummary() {
    return summary;
  }

  public void setSummary(final String summary) {
    this.summary = summary;
  }

  public String getSummaryLocalizationJson() {
    return summaryLocalizationJson;
  }

  public void setSummaryLocalizationJson(final String summaryLocalizationJson) {
    this.summaryLocalizationJson = summaryLocalizationJson;
  }

  public String getVendor() {
    return vendor;
  }

  public void setVendor(final String vendor) {
    this.vendor = vendor;
  }

  public String getIcon() {
    return icon;
  }

  public void setIcon(final String icon) {
    this.icon = icon;
  }

  public String getCurrentVersion() {
    return currentVersion;
  }

  public void setCurrentVersion(final String currentVersion) {
    this.currentVersion = currentVersion;
  }

  public String getPlatformStatus() {
    return platformStatus;
  }

  public void setPlatformStatus(final String platformStatus) {
    this.platformStatus = platformStatus;
  }

  public String getScopeOwnerTenantId() {
    return scopeOwnerTenantId;
  }

  public void setScopeOwnerTenantId(final String scopeOwnerTenantId) {
    this.scopeOwnerTenantId = scopeOwnerTenantId;
  }

  public boolean isBuiltIn() {
    return builtIn;
  }

  public void setBuiltIn(final boolean builtIn) {
    this.builtIn = builtIn;
  }

  public String getModuleId() {
    return moduleId;
  }

  public void setModuleId(final String moduleId) {
    this.moduleId = moduleId;
  }

  public String getHttpNamespace() {
    return httpNamespace;
  }

  public void setHttpNamespace(final String httpNamespace) {
    this.httpNamespace = httpNamespace;
  }

  public String getRemoteEndpoint() {
    return remoteEndpoint;
  }

  public void setRemoteEndpoint(final String remoteEndpoint) {
    this.remoteEndpoint = remoteEndpoint;
  }

  public String getFrontendRemoteName() {
    return frontendRemoteName;
  }

  public void setFrontendRemoteName(final String frontendRemoteName) {
    this.frontendRemoteName = frontendRemoteName;
  }

  public String getFrontendRemoteEntry() {
    return frontendRemoteEntry;
  }

  public void setFrontendRemoteEntry(final String frontendRemoteEntry) {
    this.frontendRemoteEntry = frontendRemoteEntry;
  }

  public String getFrontendRemoteVersion() {
    return frontendRemoteVersion;
  }

  public void setFrontendRemoteVersion(final String frontendRemoteVersion) {
    this.frontendRemoteVersion = frontendRemoteVersion;
  }

  public String getMinPlatformVersion() {
    return minPlatformVersion;
  }

  public void setMinPlatformVersion(final String minPlatformVersion) {
    this.minPlatformVersion = minPlatformVersion;
  }

  public String getRequiredModulesJson() {
    return requiredModulesJson;
  }

  public void setRequiredModulesJson(final String requiredModulesJson) {
    this.requiredModulesJson = requiredModulesJson;
  }

  public String getScopesJson() {
    return scopesJson;
  }

  public void setScopesJson(final String scopesJson) {
    this.scopesJson = scopesJson;
  }

  public String getUninstallPolicyMode() {
    return uninstallPolicyMode;
  }

  public void setUninstallPolicyMode(final String uninstallPolicyMode) {
    this.uninstallPolicyMode = uninstallPolicyMode;
  }

  public int getAllowPurgeAfterDays() {
    return allowPurgeAfterDays;
  }

  public void setAllowPurgeAfterDays(final int allowPurgeAfterDays) {
    this.allowPurgeAfterDays = allowPurgeAfterDays;
  }

  public boolean isActiveReferenceGuard() {
    return activeReferenceGuard;
  }

  public void setActiveReferenceGuard(final boolean activeReferenceGuard) {
    this.activeReferenceGuard = activeReferenceGuard;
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
