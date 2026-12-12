package org.simplepoint.plugin.rbac.core.api.pojo.vo;

import java.time.Instant;
import java.util.List;

/** Durable execution receipt returned by {@code IdentityPermissionAutomationPort.execute}. */
public record PermissionAutomationResult(
    String operationId,
    String status,
    String tenantId,
    String targetUserId,
    boolean membershipCreated,
    boolean membershipRemoved,
    boolean organizationUpdated,
    String organizationId,
    List<String> beforeRoleIds,
    List<String> grantedRoleIds,
    List<String> revokedRoleIds,
    List<String> effectiveRoleIds,
    boolean authorizationVersionRefreshed,
    Instant completedAt) {

  /** Copies list fields so receipts are immutable. */
  public PermissionAutomationResult {
    beforeRoleIds = beforeRoleIds == null ? List.of() : List.copyOf(beforeRoleIds);
    grantedRoleIds = grantedRoleIds == null ? List.of() : List.copyOf(grantedRoleIds);
    revokedRoleIds = revokedRoleIds == null ? List.of() : List.copyOf(revokedRoleIds);
    effectiveRoleIds = effectiveRoleIds == null ? List.of() : List.copyOf(effectiveRoleIds);
  }
}
