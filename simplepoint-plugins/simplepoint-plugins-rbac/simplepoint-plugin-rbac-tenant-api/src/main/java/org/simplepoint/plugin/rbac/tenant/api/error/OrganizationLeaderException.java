package org.simplepoint.plugin.rbac.tenant.api.error;

/** A bounded failure without exposing whether an account belongs to another tenant. */
public final class OrganizationLeaderException extends RuntimeException {
  /** Creates an exception indicating that the chosen organization leader is invalid. */
  public OrganizationLeaderException() {
    super("Organization leader must be an active current-tenant member");
  }
}
