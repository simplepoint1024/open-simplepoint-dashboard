package org.simplepoint.plugin.mail.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.plugin.mail.api.service.MailDispatchContract;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;

/** Declares the enterprise mail domain module and its deployment-independent ownership. */
@ModuleMigrations
@PlatformModule(
    id = "mail",
    packages = {
      "org.simplepoint.plugin.mail.api",
      "org.simplepoint.plugin.mail.service",
      "org.simplepoint.plugin.mail.repository",
      "org.simplepoint.plugin.mail.module"
    },
    provides = {MailDispatchContract.class},
    consumes = {ObjectStorageSourceService.class})
public final class MailModule {

  private MailModule() {}
}
