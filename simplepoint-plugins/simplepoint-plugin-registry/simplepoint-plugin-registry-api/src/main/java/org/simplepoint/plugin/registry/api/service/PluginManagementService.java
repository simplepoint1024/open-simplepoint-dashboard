package org.simplepoint.plugin.registry.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.BuiltPluginPackage;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodeManifestPreviewResponse;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodePackageBuildRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PlatformPluginStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCapabilitiesView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCatalogView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginExtensionView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginHealthResult;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginLifecycleAuditView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginPreflightResult;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteManifestView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterLowCodeExtensionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterRemotePluginRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginActionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UpgradePluginRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Primary domain service governing the two-layer (platform and tenant) lifecycle of SimplePoint
 * Tier 1, Tier 2, and Tier 3 plugins, package verification, extension indexing, uninstall
 * preflight checks, and lifecycle audit trails.
 */
public interface PluginManagementService {

  /**
   * Resolves server-derived plugin governance capabilities for the current authenticated actor.
   *
   * @return server-derived capabilities view
   */
  PluginCapabilitiesView capabilities();

  /**
   * Lists platform plugin catalog entries optionally filtered by tier, status, and keyword.
   *
   * @param tier optional runtime tier filter
   * @param status optional platform status filter
   * @param keyword optional search term matching plugin ID, name, summary, or vendor
   * @return list of catalog views
   */
  List<PluginCatalogView> listCatalog(
      PluginTier tier, PlatformPluginStatus status, String keyword);

  /**
   * Queries platform plugin catalog entries using the platform table pagination, filtering, and
   * sorting contract.
   *
   * @param filters optional query filters (tier, platformStatus, keyword, name, pluginId, AST)
   * @param pageable bounded pagination and sort descriptor
   * @return page of catalog views
   */
  Page<PluginCatalogView> queryCatalogPage(Map<String, String> filters, Pageable pageable);

  /**
   * Retrieves complete platform catalog details, versions, and indexed extensions for one plugin.
   *
   * @param pluginId logical plugin identifier
   * @return detailed catalog view
   */
  PluginCatalogView getCatalogDetail(String pluginId);

  /**
   * Verifies and installs or upgrades a plugin from a standard {@code .sppkg} ZIP archive.
   *
   * @param filename original uploaded archive filename
   * @param sppkgBytes raw archive bytes (guarded against Zip Slip, size, entry count, and SHA-256)
   * @return updated catalog view
   */
  PluginCatalogView uploadPackage(String filename, byte[] sppkgBytes);

  /**
   * Registers a Tier 2 remote extension service after SSRF endpoint validation and extension
   * conflict checks.
   *
   * @param request remote plugin registration payload
   * @return registered catalog view
   */
  PluginCatalogView registerRemotePlugin(RegisterRemotePluginRequest request);

  /**
   * Registers a platform-scoped Tier 3 declarative low-code extension pack.
   *
   * @param request low-code extension registration payload
   * @return registered catalog view
   */
  PluginCatalogView registerLowCodeExtension(RegisterLowCodeExtensionRequest request);

  /**
   * Upgrades an existing plugin to a new semantic version while preserving prior version history.
   *
   * @param pluginId target plugin identifier
   * @param request upgrade payload
   * @return updated catalog view
   */
  PluginCatalogView upgradePlugin(String pluginId, UpgradePluginRequest request);

  /**
   * Enables an installed or disabled plugin at the platform layer so tenants can activate it.
   *
   * @param pluginId logical plugin identifier
   * @param reason optional audit reason
   * @return updated catalog view
   */
  PluginCatalogView enablePlatformPlugin(String pluginId, String reason);

  /**
   * Disables a platform plugin, immediately blocking new activations and extension discovery.
   *
   * @param pluginId logical plugin identifier
   * @param reason optional audit reason
   * @return updated catalog view
   */
  PluginCatalogView disablePlatformPlugin(String pluginId, String reason);

  /**
   * Evaluates impact and blocking references before soft-uninstalling a plugin at platform level.
   *
   * @param pluginId logical plugin identifier
   * @return preflight result
   */
  PluginPreflightResult preflightUninstallPlatformPlugin(String pluginId);

  /**
   * Soft-uninstalling a disabled or installed platform plugin after preflight verification.
   *
   * @param pluginId logical plugin identifier
   * @param reason optional audit reason
   * @return updated catalog view
   */
  PluginCatalogView uninstallPlatformPlugin(String pluginId, String reason);

  /**
   * Probes health of a Tier 2 remote extension service or reports native/low-code runtime status.
   *
   * @param pluginId logical plugin identifier
   * @return health diagnostic result
   */
  PluginHealthResult checkRemoteHealth(String pluginId);

  /**
   * Lists immutable lifecycle audit records optionally filtered by plugin ID and/or tenant ID
   * (bounded to the platform page size ceiling).
   *
   * @param pluginId optional plugin ID filter
   * @param tenantId optional tenant ID filter
   * @return audit records ordered newest first
   */
  List<PluginLifecycleAuditView> listAudits(String pluginId, String tenantId);

  /**
   * Queries immutable lifecycle audit records using database-level pagination, filtering, and
   * sorting.
   *
   * @param filters optional query filters (pluginId, tenantId, action, actorId/operatorId, scopeType)
   * @param pageable bounded pagination and sort descriptor
   * @return page of audit views
   */
  Page<PluginLifecycleAuditView> queryAuditsPage(Map<String, String> filters, Pageable pageable);

  /**
   * Lists all marketplace and tenant-owned plugins visible in the current tenant workspace.
   *
   * @return tenant plugin views
   */
  List<TenantPluginView> listTenantPlugins();

  /**
   * Queries marketplace and tenant-owned plugins visible in the current tenant workspace using the
   * platform table pagination, filtering, and sorting contract.
   *
   * @param filters optional query filters (tier, tenantStatus, installed, keyword, name, pluginId)
   * @param pageable bounded pagination and sort descriptor
   * @return page of tenant plugin views
   */
  Page<TenantPluginView> queryTenantPluginsPage(Map<String, String> filters, Pageable pageable);

  /**
   * Installs and activates a platform-enabled plugin inside the current tenant workspace.
   *
   * @param pluginId logical plugin identifier
   * @param request optional reason and initial configuration JSON
   * @return updated tenant plugin view
   */
  TenantPluginView installForTenant(String pluginId, TenantPluginActionRequest request);

  /**
   * Temporarily suspends an active plugin for the current tenant without losing history.
   *
   * @param pluginId logical plugin identifier
   * @param request optional audit reason
   * @return updated tenant plugin view
   */
  TenantPluginView suspendForTenant(String pluginId, TenantPluginActionRequest request);

  /**
   * Resumes a suspended plugin for the current tenant if still enabled on the platform.
   *
   * @param pluginId logical plugin identifier
   * @param request optional reason and updated configuration JSON
   * @return updated tenant plugin view
   */
  TenantPluginView resumeForTenant(String pluginId, TenantPluginActionRequest request);

  /**
   * Runs all registered {@link org.simplepoint.plugin.registry.api.spi.PluginUninstallGuard}
   * inspectors for the current tenant prior to uninstall.
   *
   * @param pluginId logical plugin identifier
   * @return preflight assessment result
   */
  PluginPreflightResult preflightUninstallForTenant(String pluginId);

  /**
   * Soft-uninstalls a plugin for the current tenant after verifying no blocking references exist.
   *
   * @param pluginId logical plugin identifier
   * @param request optional audit reason
   * @return updated tenant plugin view
   */
  TenantPluginView uninstallForTenant(String pluginId, TenantPluginActionRequest request);

  /**
   * Allows a tenant administrator to register and immediately activate a private Tier 3
   * declarative low-code extension pack scoped strictly to the current tenant.
   *
   * @param request low-code extension registration payload
   * @return activated tenant plugin view
   */
  TenantPluginView registerTenantLowCodeExtension(RegisterLowCodeExtensionRequest request);

  /**
   * Lists enabled extension points contributed by plugins currently active for the caller's
   * tenant workspace.
   *
   * @param type optional extension category filter
   * @return active extension views
   */
  List<PluginExtensionView> listActiveExtensionsForCurrentTenant(ExtensionType type);

  /**
   * Lists logical plugin identifiers currently active in the caller's tenant workspace.
   *
   * @return sorted active plugin IDs
   */
  List<String> listActivePluginIdsForCurrentTenant();

  /**
   * Lists validated Module Federation remote manifests contributed by plugins currently active for
   * the specified tenant workspace.
   *
   * @param tenantId target tenant identifier
   * @return deterministically ordered active remote manifests with safe entry URLs and exposes
   */
  List<PluginRemoteManifestView> listActiveFrontendRemotes(String tenantId);

  /**
   * Lists validated Module Federation remote manifests contributed by plugins currently active in
   * the caller's tenant workspace.
   *
   * @return deterministically ordered active remote manifests with safe entry URLs and exposes
   */
  List<PluginRemoteManifestView> listActiveFrontendRemotesForCurrentTenant();

  /**
   * Previews and validates a platform-scoped Tier 3 low-code {@code .sppkg} manifest and bundle
   * without persisting any catalog changes.
   *
   * @param request authoring build request
   * @return preview response with canonical JSON, SHA-256 digests, and validation issues
   */
  LowCodeManifestPreviewResponse previewPlatformLowCodePackage(LowCodePackageBuildRequest request);

  /**
   * Builds and self-verifies a deterministic platform-scoped Tier 3 low-code {@code .sppkg} ZIP
   * archive ready for download or upload.
   *
   * @param request authoring build request
   * @return verified built plugin package
   */
  BuiltPluginPackage buildPlatformLowCodePackage(LowCodePackageBuildRequest request);

  /**
   * Previews and validates a tenant-scoped Tier 3 low-code {@code .sppkg} manifest and bundle
   * without persisting any catalog changes.
   *
   * @param request authoring build request
   * @return preview response with canonical JSON, SHA-256 digests, and validation issues
   */
  LowCodeManifestPreviewResponse previewTenantLowCodePackage(LowCodePackageBuildRequest request);

  /**
   * Builds and self-verifies a deterministic tenant-scoped Tier 3 low-code {@code .sppkg} ZIP
   * archive ready for download or upload.
   *
   * @param request authoring build request
   * @return verified built plugin package
   */
  BuiltPluginPackage buildTenantLowCodePackage(LowCodePackageBuildRequest request);

  /**
   * Idempotently synchronizes built-in Tier 1 manifests discovered from {@link
   * org.simplepoint.plugin.registry.api.spi.PluginCatalogContributor} beans and platform defaults
   * without overwriting administrator-controlled status transitions.
   */
  void syncBuiltInCatalog();
}
