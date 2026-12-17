package org.simplepoint.plugin.portal.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.ManagedTenantResourceService;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;

/** Declares the enterprise portal domain module and its deployment-independent ownership. */
@ModuleMigrations
@PlatformModule(
    id = "portal",
    packages = {
      "org.simplepoint.plugin.portal.api",
      "org.simplepoint.plugin.portal.service",
      "org.simplepoint.plugin.portal.repository",
      "org.simplepoint.plugin.portal.module"
    },
    consumes = {
      ContactsDirectory.class,
      ManagedTenantResourceService.class,
      PluginRegistryPort.class
    })
public final class PortalModule {
  private PortalModule() {}
}
