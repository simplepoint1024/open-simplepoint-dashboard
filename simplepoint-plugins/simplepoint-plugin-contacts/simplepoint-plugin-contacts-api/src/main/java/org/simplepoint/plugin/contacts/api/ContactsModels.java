package org.simplepoint.plugin.contacts.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/** Public transport models for the enterprise directory and external/personal contacts module. */
public final class ContactsModels {

  private ContactsModels() {}

  /** Visibility policy configured per member per tenant for phone and email fields. */
  public enum FieldVisibility {
    VISIBLE,
    MASKED,
    HIDDEN
  }

  /** Ownership scope for external contacts: personal-only or tenant-shared. */
  public enum ExternalContactScope {
    PERSONAL,
    SHARED
  }

  /** Supported favorite target categories. */
  public enum FavoriteTargetType {
    MEMBER,
    EXTERNAL
  }

  /** Server-derived contacts capabilities for the current authenticated workspace. */
  public record ContactsCapabilitiesView(
      @Schema(description = "当前授权范围类型（PLATFORM / TENANT / PERSONAL）") String scopeType,
      @Schema(description = "当前工作空间租户 ID") String tenantId,
      @Schema(description = "当前工作空间名称") String tenantName,
      @Schema(description = "租户类型（ORGANIZATION / PERSONAL）") String tenantType,
      @Schema(description = "是否启用企业组织通讯录") boolean organizationDirectoryEnabled,
      @Schema(description = "是否启用外部/个人联系人") boolean externalContactsEnabled,
      @Schema(description = "是否支持企业共享外部联系人") boolean sharedExternalContactsEnabled,
      @Schema(description = "当前用户是否可编辑成员租户名片") boolean canManageMemberProfiles,
      @Schema(description = "是否允许导出可见联系人到手机本地通讯录") boolean allowExportToDeviceContacts,
      @Schema(description = "当前登录用户 ID") String currentUserId,
      @Schema(description = "当前登录用户所属主部门 ID") String currentUserOrgId) {}

  /** Organization tree node enriched with leader name and direct/subtree member counts. */
  public record ContactOrgNodeView(
      String id,
      String name,
      String code,
      String parentId,
      String type,
      String description,
      Integer sort,
      String leaderId,
      String leaderName,
      long directMemberCount,
      long totalMemberCount,
      boolean hasChildren) {}

  /** Organization ancestry breadcrumb element from root to leaf. */
  public record OrgPathItem(String id, String name) {}

  /** Enterprise directory member list item with server-enforced field visibility. */
  public record ContactMemberView(
      String userId,
      String name,
      String nickname,
      String avatarUrl,
      String orgId,
      String orgName,
      boolean departmentLeader,
      String jobTitle,
      String employeeNo,
      String workLocation,
      String phone,
      FieldVisibility phoneVisibility,
      boolean phoneVisible,
      String email,
      FieldVisibility emailVisibility,
      boolean emailVisible,
      boolean self,
      boolean favorite,
      String userType) {}

  /** Detailed enterprise member card with organization path and department leader info. */
  public record ContactMemberDetailView(
      String userId,
      String name,
      String nickname,
      String avatarUrl,
      String orgId,
      String orgName,
      List<OrgPathItem> orgPath,
      boolean departmentLeader,
      String departmentLeaderId,
      String departmentLeaderName,
      String jobTitle,
      String employeeNo,
      String workLocation,
      String phone,
      FieldVisibility phoneVisibility,
      boolean phoneVisible,
      String email,
      FieldVisibility emailVisibility,
      boolean emailVisible,
      boolean self,
      boolean favorite,
      boolean canEditProfile,
      String userType) {}

  /** Current user's own tenant-scoped work card and privacy preferences. */
  public record ContactMyProfileView(
      String userId,
      String name,
      String nickname,
      String avatarUrl,
      String orgId,
      String orgName,
      String accountPhone,
      String accountEmail,
      String jobTitle,
      String employeeNo,
      String workPhone,
      String workEmail,
      String workLocation,
      FieldVisibility phoneVisibility,
      FieldVisibility emailVisibility) {}

  /** Command for updating a member's tenant-scoped work profile and/or privacy settings. */
  public record ContactProfileUpdateCommand(
      String jobTitle,
      String employeeNo,
      String workPhone,
      String workEmail,
      String workLocation,
      FieldVisibility phoneVisibility,
      FieldVisibility emailVisibility) {}

  /** Command for updating a member's phone/email privacy visibility policy (self or admin). */
  public record ContactMemberVisibilityCommand(
      FieldVisibility phoneVisibility, FieldVisibility emailVisibility) {}

  /** Exported contacts payload (CSV or vCard) with strict server-side privacy projection. */
  public record ContactsExportResult(String fileName, String contentType, String body) {}

  /** External or personal contact representation. */
  public record ExternalContactView(
      String id,
      ExternalContactScope scopeType,
      String ownerUserId,
      String name,
      String company,
      String department,
      String jobTitle,
      String phone,
      String email,
      String groupName,
      String address,
      String remark,
      boolean favorite,
      boolean editable,
      Instant createdAt,
      Instant updatedAt) {}

  /** Input payload for creating or updating an external/personal contact. */
  public record ExternalContactInput(
      ExternalContactScope scopeType,
      String name,
      String company,
      String department,
      String jobTitle,
      String phone,
      String email,
      String groupName,
      String address,
      String remark) {}

  /** Unified favorite contact card across internal members and external contacts. */
  public record ContactFavoriteItemView(
      FavoriteTargetType targetType,
      String targetId,
      String name,
      String subtitle,
      String avatarUrl,
      String phone,
      boolean phoneVisible,
      String email,
      boolean emailVisible,
      Instant favoritedAt) {}

  /** Generic bounded page response aligned with standard platform table paging. */
  public record PagedResult<T>(
      List<T> content,
      int page,
      int size,
      long totalElements,
      int totalPages,
      boolean hasNext) {}
}
