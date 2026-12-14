package org.simplepoint.plugin.rbac.tenant.api.vo;

/**
 * Bounded, transportable read models exposed by the identity module for the contacts directory.
 */
public final class ContactsDirectoryModels {

  private ContactsDirectoryModels() {}

  /** Minimal active tenant metadata needed to determine workspace capabilities. */
  public record TenantSummary(
      String tenantId,
      String tenantName,
      String tenantType,
      String logo,
      String ownerId) {}

  /** Enabled organization node projection within a single organization tenant. */
  public record OrganizationNode(
      String id,
      String name,
      String code,
      String parentId,
      String type,
      String description,
      Integer sort,
      String leaderId,
      long directMemberCount) {}

  /** Active tenant member snapshot; never carries credentials or authorization grants. */
  public record MemberSnapshot(
      String userId,
      String explicitName,
      String nickname,
      String avatarUrl,
      String email,
      String phoneNumber,
      String orgId,
      String orgName,
      String userType) {}
}
