package org.simplepoint.plugin.contacts.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.plugin.contacts.api.ContactsSyncPort;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;

/** Declares the contacts module and its deployment-independent ownership. */
@ModuleMigrations
@PlatformModule(
    id = "contacts",
    packages = {
      "org.simplepoint.plugin.contacts.api",
      "org.simplepoint.plugin.contacts.service",
      "org.simplepoint.plugin.contacts.repository",
      "org.simplepoint.plugin.contacts.module"
    },
    provides = ContactsSyncPort.class,
    consumes = ContactsDirectory.class)
public final class ContactsModule {
  private ContactsModule() {}
}
