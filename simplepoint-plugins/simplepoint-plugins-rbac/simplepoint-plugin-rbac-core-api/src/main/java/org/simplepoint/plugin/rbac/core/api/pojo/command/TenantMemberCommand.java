package org.simplepoint.plugin.rbac.core.api.pojo.command;

/** Command payload for creating or updating a tenant member. */
public record TenantMemberCommand(
    String email, String orgId, Boolean enabled, Long revision, String userType) {
  /** Creates a tenant member command without an explicit user type. */
  public TenantMemberCommand(String email, String orgId, Boolean enabled, Long revision) {
    this(email, orgId, enabled, revision, null);
  }
}
