package org.simplepoint.plugin.personal.module;

import org.simplepoint.events.api.ModuleEvents;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.dictionary.ModuleDictionaries;
import org.simplepoint.platform.dictionary.registration.DictionaryModuleInitializer;
import org.simplepoint.plugin.personal.api.initialization.PersonalDictionaries;

/** Declares the personal module and its deployment-independent dependencies. */
@ModuleMigrations
@ModuleEvents(PersonalEventDeclarations.class)
@ModuleDictionaries(PersonalDictionaries.class)
@PlatformModule(
    id = "personal",
    packages = {
      "org.simplepoint.plugin.personal.api",
      "org.simplepoint.plugin.personal.service",
      "org.simplepoint.plugin.personal.repository",
      "org.simplepoint.plugin.personal.module"
    },
    initializers = DictionaryModuleInitializer.class)
public final class PersonalModule {
  private PersonalModule() {}
}
