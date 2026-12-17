package org.simplepoint.plugin.registry.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Idempotently synchronizes built-in Tier 1 plugin catalog contributors once the application is
 * ready, guarding cleanly against missing databases or concurrent multi-node startup.
 */
@Component
public class PluginBuiltInCatalogSeeder {

  private static final Logger LOG = LoggerFactory.getLogger(PluginBuiltInCatalogSeeder.class);

  private final PluginRegistryProperties properties;
  private final PluginBuiltInCatalogSynchronizer synchronizer;

  /**
   * Creates the startup built-in plugin catalog seeder.
   *
   * @param properties registry configuration properties
   * @param synchronizer concurrency-safe built-in catalog synchronizer
   */
  public PluginBuiltInCatalogSeeder(
      final PluginRegistryProperties properties,
      final PluginBuiltInCatalogSynchronizer synchronizer) {
    this.properties = properties;
    this.synchronizer = synchronizer;
  }

  /** Synchronizes built-in Tier 1 plugin manifests when the Spring Boot application is ready. */
  @EventListener(ApplicationReadyEvent.class)
  public void seedOnReady() {
    if (!properties.isAutoSyncBuiltInOnStartup()) {
      return;
    }
    try {
      synchronizer.syncNow();
      LOG.info("Built-in Tier 1 plugin catalog synchronized on startup");
    } catch (RuntimeException warning) {
      LOG.warn(
          "Skipped or deferred built-in plugin catalog startup sync: {}", warning.getMessage());
    }
  }
}
