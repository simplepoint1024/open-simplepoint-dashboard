package org.simplepoint.plugin.rbac.tenant.api.vo;

/**
 * Resolved tenant organization leadership chain for an active member, ordered from the member's
 * direct department upward while excluding the member themselves.
 */
public record OrganizationLeadershipVo(
    String departmentId, String directLeaderId, String parentLeaderId, String topLeaderId) {

  /** Empty leadership view when a user has no active department or configured leader. */
  public static OrganizationLeadershipVo empty() {
    return new OrganizationLeadershipVo(null, null, null, null);
  }
}
