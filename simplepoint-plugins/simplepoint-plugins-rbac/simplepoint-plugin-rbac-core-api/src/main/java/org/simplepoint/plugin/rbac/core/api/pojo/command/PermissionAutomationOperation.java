package org.simplepoint.plugin.rbac.core.api.pojo.command;

/** Supported tenant-scoped RBAC automation operations invoked by trusted platform modules. */
public enum PermissionAutomationOperation {
  /** Grants the requested tenant roles, optionally adding the user to the tenant first. */
  GRANT_ROLES,
  /** Revokes the requested tenant roles from an existing tenant member. */
  REVOKE_ROLES,
  /** Diff-replaces roles: revokes old roles not in grant set and grants new roles not yet held. */
  REPLACE_ROLES,
  /** Revokes all non-admin tenant roles while preserving tenant membership. */
  REVOKE_ALL_NON_ADMIN_ROLES,
  /** Revokes all roles in the tenant and detaches tenant/org membership; keeps global account. */
  OFFBOARD_TENANT_MEMBER,
  /** Updates a member's organization in the current tenant (optionally ensuring membership). */
  SYNC_MEMBER_ORG
}
