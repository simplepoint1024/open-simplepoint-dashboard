package org.simplepoint.plugin.registry.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.dictionary.ModuleDictionaries;
import org.simplepoint.platform.dictionary.registration.DictionaryModuleInitializer;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.ManagedTenantResourceService;
import org.simplepoint.plugin.registry.api.initialization.PluginRegistryDictionaries;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;

/**
 * Declares the universal plugin control-plane domain module ({@code plugin-registry}) and its
 * deployment-independent package, schema, and remote contract ownership.
 */
@ModuleMigrations
@ModuleDictionaries(PluginRegistryDictionaries.class)
@PlatformModule(
    id = "plugin-registry",
    packages = {
      "org.simplepoint.plugin.registry.api",
      "org.simplepoint.plugin.registry.service",
      "org.simplepoint.plugin.registry.repository",
      "org.simplepoint.plugin.registry.module"
    },
    initializers = DictionaryModuleInitializer.class,
    provides = {PluginRegistryPort.class},
    consumes = {AuditIdentityDirectory.class, ManagedTenantResourceService.class})
public final class PluginRegistryModule {

  private PluginRegistryModule() {}
}
