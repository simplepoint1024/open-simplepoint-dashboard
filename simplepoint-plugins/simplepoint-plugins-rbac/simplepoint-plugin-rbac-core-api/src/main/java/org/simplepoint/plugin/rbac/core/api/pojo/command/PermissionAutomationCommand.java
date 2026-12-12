package org.simplepoint.plugin.rbac.core.api.pojo.command;

import java.util.LinkedHashSet;
import java.util.List;

/** Idempotent tenant-scoped permission automation request for trusted internal services. */
public record PermissionAutomationCommand(
    String operationId,
    String tenantId,
    PermissionAutomationOperation operation,
    String targetUserId,
    List<String> grantRoleIds,
    List<String> revokeRoleIds,
    boolean ensureTenantMembership,
    String organizationId,
    boolean allowProtectedAdminRoles,
    String actorId,
    PermissionAutomationSource source) {

  private static final int MAX_ROLE_BATCH = 50;

  /** Validates structural bounds; tenant, user and role policy checks run in the domain service. */
  public PermissionAutomationCommand {
    operationId = requireBounded(operationId, "operationId", 128);
    tenantId = requireBounded(tenantId, "tenantId", 64);
    if (operation == null) {
      throw new IllegalArgumentException("operation is required");
    }
    targetUserId = requireBounded(targetUserId, "targetUserId", 64);
    grantRoleIds = normalizeRoleIds(grantRoleIds, "grantRoleIds");
    revokeRoleIds = normalizeRoleIds(revokeRoleIds, "revokeRoleIds");
    organizationId = optionalBounded(organizationId, "organizationId", 64);
    actorId = optionalBounded(actorId, "actorId", 64);
  }

  private static String requireBounded(String value, String field, int maxLength) {
    String normalized = optionalBounded(value, field, maxLength);
    if (normalized == null) {
      throw new IllegalArgumentException(field + " is required");
    }
    return normalized;
  }

  private static String optionalBounded(String value, String field, int maxLength) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    if (trimmed.isEmpty()) {
      return null;
    }
    if (trimmed.length() > maxLength) {
      throw new IllegalArgumentException(field + " exceeds maximum length " + maxLength);
    }
    return trimmed;
  }

  private static List<String> normalizeRoleIds(List<String> raw, String field) {
    if (raw == null || raw.isEmpty()) {
      return List.of();
    }
    LinkedHashSet<String> unique = new LinkedHashSet<>();
    for (String item : raw) {
      if (item == null || item.isBlank()) {
        throw new IllegalArgumentException(field + " contains a blank role ID");
      }
      String trimmed = item.trim();
      if (trimmed.length() > 64) {
        throw new IllegalArgumentException(field + " contains an oversized role ID");
      }
      unique.add(trimmed);
    }
    if (unique.size() > MAX_ROLE_BATCH) {
      throw new IllegalArgumentException(field + " exceeds max batch size of " + MAX_ROLE_BATCH);
    }
    return List.copyOf(unique);
  }
}
