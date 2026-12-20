package org.simplepoint.plugin.ai.core.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.dictionary.ModuleDictionaries;
import org.simplepoint.platform.dictionary.registration.DictionaryModuleInitializer;
import org.simplepoint.plugin.ai.core.api.initialization.AiDictionaries;
import org.simplepoint.plugin.ai.core.api.service.AiVisionPort;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;

/** Declares the ai-core module and its deployment-independent dependencies. */
@ModuleMigrations
@ModuleDictionaries(AiDictionaries.class)
@PlatformModule(
    id = "ai-core",
    packages = {
      "org.simplepoint.plugin.ai.core.api",
      "org.simplepoint.plugin.ai.core.module",
      "org.simplepoint.plugin.ai.core.repository",
      "org.simplepoint.plugin.ai.core.service"
    },
    initializers = DictionaryModuleInitializer.class,
    provides = {AiVisionPort.class},
    consumes = {AuditIdentityDirectory.class})
public final class AiCoreModule {
  private AiCoreModule() {}
}
