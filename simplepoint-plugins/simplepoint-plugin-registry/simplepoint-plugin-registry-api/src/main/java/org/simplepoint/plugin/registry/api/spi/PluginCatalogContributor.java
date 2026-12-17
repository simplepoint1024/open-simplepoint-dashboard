package org.simplepoint.plugin.registry.api.spi;

import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginManifestSpec;

/**
 * SPI allowing Tier 1 native composable {@code @PlatformModule} plugins (such as {@code invoice})
 * to auto-declare their {@code sepp/v1} manifest into the universal plugin catalog during startup
 * or synchronization.
 */
public interface PluginCatalogContributor {

  /**
   * Returns the canonical plugin manifest specification contributed by this native plugin module.
   *
   * @return non-null {@code sepp/v1} manifest specification
   */
  PluginManifestSpec manifest();
}
