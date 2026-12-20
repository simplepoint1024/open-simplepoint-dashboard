package org.simplepoint.plugin.mail.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.dictionary.ModuleDictionaries;
import org.simplepoint.platform.dictionary.registration.DictionaryModuleInitializer;
import org.simplepoint.plugin.mail.api.initialization.MailDictionaries;
import org.simplepoint.plugin.mail.api.service.MailDispatchContract;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;

/** Declares the enterprise mail domain module and its deployment-independent ownership. */
@ModuleMigrations
@ModuleDictionaries(MailDictionaries.class)
@PlatformModule(
    id = "mail",
    packages = {
      "org.simplepoint.plugin.mail.api",
      "org.simplepoint.plugin.mail.service",
      "org.simplepoint.plugin.mail.repository",
      "org.simplepoint.plugin.mail.module"
    },
    initializers = DictionaryModuleInitializer.class,
    provides = {MailDispatchContract.class},
    consumes = {ObjectStorageSourceService.class})
public final class MailModule {

  private MailModule() {}
}
