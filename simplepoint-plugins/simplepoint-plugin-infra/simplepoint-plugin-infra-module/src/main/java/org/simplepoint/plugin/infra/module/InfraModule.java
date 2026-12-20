package org.simplepoint.plugin.infra.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.dictionary.ModuleDictionaries;
import org.simplepoint.platform.dictionary.registration.DictionaryModuleInitializer;
import org.simplepoint.plugin.infra.api.initialization.InfraDictionaries;
import org.simplepoint.plugin.infra.api.service.InfraMonitoringSnapshotPort;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;

/**
 * Declares the extensible system infrastructure operations &amp; middleware governance module
 * ({@code infra}) covering MQ monitoring, service/route inspection, config center management,
 * time-series observability snapshots, and threshold alerting.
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
    provides = {InfraMonitoringSnapshotPort.class},
    consumes = {NotificationDeliveryService.class})
public final class InfraModule {

  private InfraModule() {}
}
