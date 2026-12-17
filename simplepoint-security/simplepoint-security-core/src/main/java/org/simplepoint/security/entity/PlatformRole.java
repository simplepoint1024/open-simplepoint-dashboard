package org.simplepoint.security.entity;

import java.util.Set;

/** Platform-only capabilities. These roles never imply the super-administrator bypass. */
public enum PlatformRole {
  PLATFORM_ADMIN(
      Set.of(
          "platform.accounts.view",
          "platform.accounts.create",
          "platform.accounts.edit",
          "platform.audit.view",
          "dictionaries.view",
          "dictionaries.create",
          "dictionaries.edit",
          "dictionaries.delete",
          "dictionaries.config.item",
          "mail.management.view",
          "mail.manage",
          "mail.messages.view",
          "mail.messages.send",
          "mail.templates.view",
          "mail.templates.manage",
          "plugins.platform.view",
          "plugins.platform.manage",
          "plugins.platform.audits.view",
          "invoice.providers.view",
          "invoice.providers.manage",
          "work-calendars.view",
          "work-calendars.create",
          "work-calendars.edit",
          "work-calendars.delete",
          "work-calendars.config.days",
          "portal.manage",
          "portal.manage.view",
          "portal.manage.create",
          "portal.manage.edit",
          "portal.manage.publish",
          "portal.manage.archive",
          "portal.manage.delete",
          "portal.manage.duplicate",
          "portal.manage.preview",
          "portal.manage.revisions",
          "portal.runtime.view",
          "portal.runtime.switch",
          "portal.runtime.customize",
          "portal.runtime.reset")),
  ACCOUNT_ADMIN(
      Set.of(
          "platform.accounts.view",
          "platform.accounts.create",
          "platform.accounts.edit",
          "portal.runtime.view",
          "portal.runtime.switch",
          "portal.runtime.customize",
          "portal.runtime.reset")),
  AUDITOR(
      Set.of(
          "platform.audit.view",
          "portal.runtime.view",
          "portal.runtime.switch",
          "portal.runtime.customize",
          "portal.runtime.reset"));

  private final Set<String> permissions;

  PlatformRole(Set<String> permissions) {
    this.permissions = permissions;
  }

  /** Returns the capabilities contributed by this platform role. */
  public Set<String> permissions() {
    return permissions;
  }
}
