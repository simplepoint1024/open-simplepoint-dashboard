package org.simplepoint.plugin.settings.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.plugin.settings.api.service.SystemSettingContract;

/** Declares the system settings domain module and its deployment-independent ownership. */
@ModuleMigrations
@PlatformModule(
    id = "settings",
    packages = {
      "org.simplepoint.plugin.settings.api",
      "org.simplepoint.plugin.settings.service",
      "org.simplepoint.plugin.settings.repository",
      "org.simplepoint.plugin.settings.module"
    },
    provides = {SystemSettingContract.class})
public final class SettingsModule {
  private SettingsModule() {}
}
