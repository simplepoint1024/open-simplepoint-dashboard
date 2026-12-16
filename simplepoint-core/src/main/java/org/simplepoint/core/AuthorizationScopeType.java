package org.simplepoint.core;

/**
 * Standard runtime scope for the current authorization context.
 *
 * <p>This separates system infrastructure operations, platform control-plane administration,
 * organization tenant workspaces, and personal workspaces within the unified RBAC model.</p>
 */
public enum AuthorizationScopeType {
  SYSTEM,
  PLATFORM,
  TENANT,
  PERSONAL
}
