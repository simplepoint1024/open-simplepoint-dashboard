package org.simplepoint.plugin.infra.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.dictionary.ModuleDictionaries;
import org.simplepoint.platform.dictionary.registration.DictionaryModuleInitializer;
import org.simplepoint.plugin.infra.api.initialization.InfraDictionaries;
import org.simplepoint.plugin.infra.api.service.InfraMonitoringSnapshotPort;

/**
 * Declares the extensible system infrastructure operations &amp; middleware governance module
 * ({@code infra}) covering MQ monitoring, service/route inspection, and config center management.
 */
@ModuleMigrations
@ModuleDictionaries(InfraDictionaries.class)
@PlatformModule(
    id = "infra",
    packages = {
      "org.simplepoint.plugin.infra.api",
      "org.simplepoint.plugin.infra.service",
      "org.simplepoint.plugin.infra.repository",
      "org.simplepoint.plugin.infra.module"
    },
    initializers = DictionaryModuleInitializer.class,
    provides = {InfraMonitoringSnapshotPort.class})
public final class InfraModule {

  private InfraModule() {}
}
