package org.simplepoint.plugin.dna.federation.module;

import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.ModulePersistence;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.dictionary.ModuleDictionaries;
import org.simplepoint.platform.dictionary.registration.DictionaryModuleInitializer;
import org.simplepoint.plugin.dna.federation.api.initialization.DnaDictionaries;
import org.simplepoint.plugin.dna.federation.api.service.DnaAiToolPort;
import org.simplepoint.plugin.rbac.core.api.service.CredentialAuthenticationService;
import org.simplepoint.plugin.rbac.core.api.service.UserDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.TenantDirectory;
import org.simplepoint.security.context.AuthorizationContextService;

/** Declares the dna-federation module and its deployment-independent dependencies. */
@ModulePersistence(sameStoreAs = "dna-core")
@ModuleMigrations
@ModuleDictionaries(DnaDictionaries.class)
@PlatformModule(
    id = "dna-federation",
    packages = {
      "org.simplepoint.plugin.dna.federation.api",
      "org.simplepoint.plugin.dna.federation.entity",
      "org.simplepoint.plugin.dna.federation.module",
      "org.simplepoint.plugin.dna.federation.repository",
      "org.simplepoint.plugin.dna.federation.service",
      "org.simplepoint.dna.model.service"
    },
    requires = {@ModuleDependency(id = "dna-core")},
    initializers = DictionaryModuleInitializer.class,
    provides = {DnaAiToolPort.class},
    consumes = {
      CredentialAuthenticationService.class,
      UserDirectory.class,
      TenantDirectory.class,
      AuditIdentityDirectory.class,
      AuthorizationContextService.class
    })
public final class DnaFederationModule {
  private DnaFederationModule() {}
}
