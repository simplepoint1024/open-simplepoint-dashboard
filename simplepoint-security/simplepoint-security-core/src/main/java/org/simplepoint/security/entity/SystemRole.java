package org.simplepoint.security.entity;

import java.util.Set;

/**
 * Delegated system-operations roles for the independent {@code SYSTEM} workspace.
 *
 * <p>These roles grant scoped operational capabilities inside {@code SYSTEM} without implying the
 * global super-administrator bypass or access to {@code PLATFORM} / tenant workspaces.</p>
 */
public enum SystemRole {
  SYSTEM_ADMIN(
      Set.of(
          "system.accounts.view",
          "system.identity.manage",
          "system.audit.view",
          "monitoring.view",
          "login.logs.view",
          "error.logs.view",
          "resource-grant-logs.view",
          "service.rate.limit.rules.view",
          "endpoint.rate.limit.rules.view",
          "redis.entries.view",
          "resources.view",
          "microapp.view",
          "i18n.view",
          "languages.view",
          "namespaces.view",
          "messages.view",
          "countries.view",
          "regions.view",
          "timezones.view",
          "storage.system.view",
          "identityProviders.view",
          "oauthClients.view",
          "notifications.view",
          "dna.health.view",
          "dna.view",
          "dna.dashboard.view",
          "dna.metadata-management.view",
          "dna.drivers.view",
          "dna.datasources.view",
          "dna.dialects.view",
          "dna.federation.view",
          "dna.data-management.view",
          "dna.federation.jdbc-users.view",
          "dna.federation.query-policies.view",
          "dna.federation.query-audits.view",
          "scheduler.center.view",
          "scheduler.jobs.view",
          "scheduler.jobs.create",
          "scheduler.jobs.edit",
          "scheduler.jobs.control",
          "scheduler.jobs.delete",
          "scheduler.executions.view",
          "ai.workbench.view",
          "ai.workbench.providers.view",
          "ai.workbench.models.view",
          "ai.workbench.catalog.view",
          "ai.workbench.catalog.sync",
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
          "portal.manage.navigation",
          "portal.runtime.view",
          "portal.runtime.switch",
          "portal.runtime.customize",
          "portal.runtime.reset")),
  SRE_OPS(
      Set.of(
          "system.accounts.view",
          "monitoring.view",
          "error.logs.view",
          "service.rate.limit.rules.view",
          "endpoint.rate.limit.rules.view",
          "redis.entries.view",
          "dna.health.view",
          "dna.view",
          "dna.dashboard.view",
          "dna.metadata-management.view",
          "scheduler.center.view",
          "scheduler.jobs.view",
          "scheduler.jobs.control",
          "scheduler.executions.view",
          "storage.system.view",
          "notifications.view",
          "portal.runtime.view",
          "portal.runtime.switch",
          "portal.runtime.customize",
          "portal.runtime.reset")),
  SECURITY_AUDITOR(
      Set.of(
          "system.accounts.view",
          "system.audit.view",
          "monitoring.view",
          "login.logs.view",
          "resource-grant-logs.view",
          "error.logs.view",
          "dna.federation.query-audits.view",
          "portal.runtime.view",
          "portal.runtime.switch",
          "portal.runtime.customize",
          "portal.runtime.reset"));

  private final Set<String> permissions;

  SystemRole(final Set<String> permissions) {
    this.permissions = permissions;
  }

  /** Returns the SYSTEM-scoped capabilities contributed by this role. */
  public Set<String> permissions() {
    return permissions;
  }
}
