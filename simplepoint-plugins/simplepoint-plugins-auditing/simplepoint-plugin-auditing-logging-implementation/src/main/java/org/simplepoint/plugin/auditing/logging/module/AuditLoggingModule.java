package org.simplepoint.plugin.auditing.logging.module;

import org.simplepoint.events.api.ModuleEvents;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.dictionary.ModuleDictionaries;
import org.simplepoint.platform.dictionary.registration.DictionaryModuleInitializer;
import org.simplepoint.plugin.auditing.logging.api.initialization.AuditingDictionaries;
import org.simplepoint.plugin.auditing.logging.api.service.ErrorLogRemoteService;
import org.simplepoint.plugin.auditing.logging.api.service.ResourceGrantLogRemoteService;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;

/** Declares the audit-logging module and its deployment-independent dependencies. */
@ModuleEvents(AuditEventDeclarations.class)
@ModuleMigrations
@ModuleDictionaries(AuditingDictionaries.class)
@PlatformModule(
    id = "audit-logging",
    packages = {
      "org.simplepoint.plugin.auditing.logging.api",
      "org.simplepoint.plugin.auditing.logging.module",
      "org.simplepoint.plugin.auditing.logging.repository",
      "org.simplepoint.plugin.auditing.logging.service"
    },
    initializers = DictionaryModuleInitializer.class,
    provides = {ErrorLogRemoteService.class, ResourceGrantLogRemoteService.class},
    consumes = {AuditIdentityDirectory.class})
public final class AuditLoggingModule {
  private AuditLoggingModule() {}
}
