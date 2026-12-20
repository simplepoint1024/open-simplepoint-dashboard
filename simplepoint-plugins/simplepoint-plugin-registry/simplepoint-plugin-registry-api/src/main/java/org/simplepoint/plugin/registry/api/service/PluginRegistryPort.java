package org.simplepoint.plugin.registry.api.service;

import java.util.List;
import org.simplepoint.plugin.registry.api.PluginRegistryErrorDecoder;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginExtensionView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteManifestView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginView;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Transport-neutral remote contract allowing host modules (APP form engine, Enterprise Portal,
 * Analytics cockpit, AI/MCP gateway, and mobile discovery) to query tenant-active plugins and
 * extensions without accessing plugin-registry persistence tables directly.
 */
@RemoteContract(
    name = "plugin.registry",
    version = "1",
    errorDecoder = PluginRegistryErrorDecoder.class)
public interface PluginRegistryPort {

  /**
   * Checks whether a plugin is both enabled on the platform and actively installed for the tenant.
   *
   * @param tenantId tenant identifier
   * @param pluginId logical plugin identifier
   * @return {@code true} if active for the tenant
   */
  @RemoteOperation(idempotent = true)
  boolean isPluginActiveForTenant(String tenantId, String pluginId);

  /**
   * Lists all enabled extension points contributed by plugins currently active for the tenant.
   *
   * @param tenantId tenant identifier
   * @param type optional extension category filter ({@code null} returns all types)
   * @return deterministically ordered active extension descriptors
   */
  @RemoteOperation(idempotent = true)
  List<PluginExtensionView> listActiveExtensions(String tenantId, ExtensionType type);

  /**
   * Lists the complete marketplace and activation views visible to the specified tenant.
   *
   * @param tenantId tenant identifier
   * @return list of tenant plugin views
   */
  @RemoteOperation(idempotent = true)
  List<TenantPluginView> listTenantPlugins(String tenantId);

  /**
   * Lists the logical identifiers of all plugins currently active for the specified tenant.
   *
   * @param tenantId tenant identifier
   * @return sorted list of active plugin IDs
   */
  @RemoteOperation(idempotent = true)
  List<String> listActivePluginIds(String tenantId);

  /**
   * Lists validated Module Federation remote manifests contributed by plugins currently active for
   * the specified tenant.
   *
   * @param tenantId tenant identifier
   * @return deterministically ordered active remote manifests with validated entry URLs and exposes
   */
  @RemoteOperation(idempotent = true)
  List<PluginRemoteManifestView> listActiveFrontendRemotes(String tenantId);
}
