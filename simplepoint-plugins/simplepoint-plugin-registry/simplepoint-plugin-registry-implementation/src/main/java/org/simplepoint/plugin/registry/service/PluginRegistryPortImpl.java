package org.simplepoint.plugin.registry.service;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginExtensionView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteManifestView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginView;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Sole provider implementation of {@link PluginRegistryPort} inside the {@code plugin-registry}
 * module.
 */
@Service
public class PluginRegistryPortImpl implements PluginRegistryPort {

  private final PluginTenantQuerySupport tenantQuerySupport;
  private final @Nullable PluginBuiltInCatalogSynchronizer builtInSynchronizer;

  /**
   * Creates the remote plugin registry contract provider without startup auto-sync (test helper).
   *
   * @param tenantQuerySupport shared tenant plugin &amp; extension query component
   */
  public PluginRegistryPortImpl(final PluginTenantQuerySupport tenantQuerySupport) {
    this(tenantQuerySupport, null);
  }

  /**
   * Creates the remote plugin registry contract provider with cold-start built-in sync safety.
   *
   * @param tenantQuerySupport shared tenant plugin &amp; extension query component
   * @param builtInSynchronizer optional built-in catalog synchronizer
   */
  @Autowired
  public PluginRegistryPortImpl(
      final PluginTenantQuerySupport tenantQuerySupport,
      @Autowired(required = false) @Nullable
          final PluginBuiltInCatalogSynchronizer builtInSynchronizer) {
    this.tenantQuerySupport = tenantQuerySupport;
    this.builtInSynchronizer = builtInSynchronizer;
  }

  private void ensureBuiltInSynced() {
    if (builtInSynchronizer != null) {
      builtInSynchronizer.ensureSynced();
    }
  }

  @Override
  public boolean isPluginActiveForTenant(final String tenantId, final String pluginId) {
    ensureBuiltInSynced();
    return tenantQuerySupport.isPluginActiveForTenant(tenantId, pluginId);
  }

  @Override
  public List<PluginExtensionView> listActiveExtensions(
      final String tenantId, final ExtensionType type) {
    ensureBuiltInSynced();
    return tenantQuerySupport.listActiveExtensionsForTenant(tenantId, type);
  }

  @Override
  public List<TenantPluginView> listTenantPlugins(final String tenantId) {
    ensureBuiltInSynced();
    return tenantQuerySupport.listTenantPluginsForTenant(tenantId);
  }

  @Override
  public List<String> listActivePluginIds(final String tenantId) {
    ensureBuiltInSynced();
    return tenantQuerySupport.listActivePluginIdsForTenant(tenantId);
  }

  @Override
  public List<PluginRemoteManifestView> listActiveFrontendRemotes(final String tenantId) {
    ensureBuiltInSynced();
    return tenantQuerySupport.listActiveFrontendRemotesForTenant(tenantId);
  }
}
