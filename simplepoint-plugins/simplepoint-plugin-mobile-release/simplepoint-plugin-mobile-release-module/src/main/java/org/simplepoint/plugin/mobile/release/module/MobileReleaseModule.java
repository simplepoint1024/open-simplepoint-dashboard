package org.simplepoint.plugin.mobile.release.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.plugin.mobile.release.api.service.MobileReleaseContract;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;

/** Declares the mobile app release domain module and its deployment-independent ownership. */
@ModuleMigrations
@PlatformModule(
    id = "mobile-release",
    packages = {
      "org.simplepoint.plugin.mobile.release.api",
      "org.simplepoint.plugin.mobile.release.service",
      "org.simplepoint.plugin.mobile.release.repository",
      "org.simplepoint.plugin.mobile.release.module"
    },
    provides = {MobileReleaseContract.class},
    consumes = {ObjectStorageSourceService.class})
public final class MobileReleaseModule {
  private MobileReleaseModule() {}
}
