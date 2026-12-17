package org.simplepoint.plugin.registry.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;

/**
 * Declares the universal plugin control-plane domain module ({@code plugin-registry}) and its
 * deployment-independent package, schema, and remote contract ownership.
 */
@ModuleMigrations
@PlatformModule(
    id = "plugin-registry",
    packages = {
      "org.simplepoint.plugin.registry.api",
      "org.simplepoint.plugin.registry.service",
      "org.simplepoint.plugin.registry.repository",
      "org.simplepoint.plugin.registry.module"
    },
    provides = {PluginRegistryPort.class})
public final class PluginRegistryModule {

  private PluginRegistryModule() {}
}
