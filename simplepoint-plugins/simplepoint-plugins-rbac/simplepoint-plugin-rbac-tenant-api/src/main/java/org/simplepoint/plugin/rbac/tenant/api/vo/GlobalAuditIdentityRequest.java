package org.simplepoint.plugin.rbac.tenant.api.vo;

import java.util.Set;

/**
 * Bounded cross-scope identity label request for SYSTEM/PLATFORM audit and governance projections.
 * Callers must omit hidden and masked references.
 */
public record GlobalAuditIdentityRequest(
    Set<String> userIds,
    Set<String> tenantIds,
    Set<String> departmentIds,
    Set<String> roleIds) {

  /** Creates a request resolving users and tenants only. */
  public GlobalAuditIdentityRequest(final Set<String> userIds, final Set<String> tenantIds) {
    this(userIds, tenantIds, Set.of(), Set.of());
  }

  /** Validates bounded batch limits and rejects blank or masked identifiers. */
  public GlobalAuditIdentityRequest {
    userIds = copy(userIds, 64);
    tenantIds = copy(tenantIds, 64);
    departmentIds = copy(departmentIds, 64);
    roleIds = copy(roleIds, 64);
    if (userIds.size() + tenantIds.size() + departmentIds.size() + roleIds.size() > 200) {
      throw new IllegalArgumentException(
          "Global audit identity batches are limited to 200 references");
    }
  }

  private static Set<String> copy(final Set<String> values, final int length) {
    if (values == null) {
      return Set.of();
    }
    if (values.size() > 100 || values.stream().anyMatch(value -> !valid(value, length))) {
      throw new IllegalArgumentException("Invalid global audit identity batch");
    }
    return Set.copyOf(values);
  }

  private static boolean valid(final String value, final int length) {
    return value != null
        && !value.isBlank()
        && value.codePointCount(0, value.length()) <= length
        && value.equals(value.strip())
        && !"***".equals(value);
  }
}
