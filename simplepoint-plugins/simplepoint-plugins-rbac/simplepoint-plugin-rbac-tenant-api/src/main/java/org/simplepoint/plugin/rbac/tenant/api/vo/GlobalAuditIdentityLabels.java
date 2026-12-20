package org.simplepoint.plugin.rbac.tenant.api.vo;

import java.util.Map;

/**
 * Scalar display labels returned for cross-scope SYSTEM/PLATFORM audit and governance views. Never
 * exposes credentials, contact details, or authorization grants.
 */
public record GlobalAuditIdentityLabels(
    Map<String, String> users,
    Map<String, String> tenants,
    Map<String, String> departments,
    Map<String, String> roles) {

  /** Empty immutable label result. */
  public static final GlobalAuditIdentityLabels EMPTY =
      new GlobalAuditIdentityLabels(Map.of(), Map.of(), Map.of(), Map.of());

  /** Defensive immutable copy of label maps. */
  public GlobalAuditIdentityLabels {
    users = users == null ? Map.of() : Map.copyOf(users);
    tenants = tenants == null ? Map.of() : Map.copyOf(tenants);
    departments = departments == null ? Map.of() : Map.copyOf(departments);
    roles = roles == null ? Map.of() : Map.copyOf(roles);
  }
}
