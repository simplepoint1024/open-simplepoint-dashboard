package org.simplepoint.plugin.rbac.core.api.pojo.vo;

import java.util.List;

/** Server-side validation outcome for tenant role IDs referenced by form values or automation. */
public record PermissionAutomationValidation(
    String tenantId,
    List<PermissionAutomationRoleSummary> validRoles,
    List<String> invalidRoleIds,
    List<String> blockedAdminRoleIds,
    boolean valid) {

  /** Copies collections to immutable lists. */
  public PermissionAutomationValidation {
    validRoles = validRoles == null ? List.of() : List.copyOf(validRoles);
    invalidRoleIds = invalidRoleIds == null ? List.of() : List.copyOf(invalidRoleIds);
    blockedAdminRoleIds =
        blockedAdminRoleIds == null ? List.of() : List.copyOf(blockedAdminRoleIds);
  }
}
