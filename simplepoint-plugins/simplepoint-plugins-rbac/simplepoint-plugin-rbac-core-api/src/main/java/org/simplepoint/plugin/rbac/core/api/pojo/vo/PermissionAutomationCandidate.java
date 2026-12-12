package org.simplepoint.plugin.rbac.core.api.pojo.vo;

import java.util.List;

/** Read-only snapshot of a target account's tenant membership and current roles for dry-run. */
public record PermissionAutomationCandidate(
    String tenantId,
    String userId,
    boolean accountExists,
    boolean accountEnabled,
    String displayName,
    String email,
    boolean tenantOwner,
    boolean superAdmin,
    boolean tenantMember,
    String organizationId,
    List<PermissionAutomationRoleSummary> currentRoles) {

  /** Copies role summaries to an immutable list. */
  public PermissionAutomationCandidate {
    currentRoles = currentRoles == null ? List.of() : List.copyOf(currentRoles);
  }
}
