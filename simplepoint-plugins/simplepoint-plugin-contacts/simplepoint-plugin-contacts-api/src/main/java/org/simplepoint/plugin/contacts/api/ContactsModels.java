package org.simplepoint.plugin.contacts.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.enums.ButtonType;
import org.simplepoint.core.enums.ButtonVariantTypes;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.springframework.core.annotation.Order;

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
  @Schema(title = "i18n:contacts.tabs.organization", description = "i18n:contacts.title")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "myProfile",
        title = "i18n:contacts.action.myProfile",
        authority = "contacts.directory.view",
        icon = "IdcardOutlined",
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID),
    @ButtonDeclaration(
        key = "export",
        title = "i18n:contacts.action.exportCsv",
        authority = "contacts.directory.view",
        icon = "DownloadOutlined",
        sort = 1,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "detail",
        title = "i18n:contacts.action.detail",
        authority = "contacts.directory.view",
        icon = "EyeOutlined",
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "toggleFavorite",
        title = "i18n:contacts.action.favorite",
        authority = "contacts.directory.view",
        icon = "StarOutlined",
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "editProfile",
        title = "i18n:contacts.action.editProfile",
        authority = "contacts.manage",
        icon = Icons.EDIT,
        sort = 4,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT)
  })
  @TableQuery(
      value = {
        @QueryField("name"),
        @QueryField("nickname"),
        @QueryField("orgName"),
        @QueryField("departmentLeader"),
        @QueryField("jobTitle"),
        @QueryField("employeeNo"),
        @QueryField("phone"),
        @QueryField("email"),
        @QueryField("workLocation"),
        @QueryField("favorite")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record ContactMemberView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String userId,
      @Order(1)
          @Schema(
              title = "i18n:contacts.field.name",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(10)
          @Schema(
              title = "i18n:common.alias",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String nickname,
      @Order(11)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String avatarUrl,
      @Order(12)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String orgId,
      @Order(2)
          @Schema(
              title = "i18n:contacts.field.department",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String orgName,
      @Order(9)
          @Schema(
              title = "i18n:contacts.org.leader",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean departmentLeader,
      @Order(3)
          @Schema(
              title = "i18n:contacts.field.jobTitle",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String jobTitle,
      @Order(4)
          @Schema(
              title = "i18n:contacts.field.employeeNo",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String employeeNo,
      @Order(7)
          @Schema(
              title = "i18n:contacts.field.workLocation",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String workLocation,
      @Order(5)
          @Schema(
              title = "i18n:contacts.field.phone",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String phone,
      @Order(13)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          FieldVisibility phoneVisibility,
      @Order(14)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean phoneVisible,
      @Order(6)
          @Schema(
              title = "i18n:contacts.field.email",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String email,
      @Order(15)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          FieldVisibility emailVisibility,
      @Order(16)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean emailVisible,
      @Order(17)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean self,
      @Order(8)
          @Schema(
              title = "i18n:contacts.status.favorite",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean favorite,
      @Order(18)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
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
  @Schema(title = "i18n:contacts.tabs.external", description = "i18n:contacts.title")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "add",
        title = "i18n:contacts.action.newExternal",
        authority = "contacts.external.view",
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID),
    @ButtonDeclaration(
        key = "export",
        title = "i18n:contacts.action.exportCsv",
        authority = "contacts.external.view",
        icon = "DownloadOutlined",
        sort = 1,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "toggleFavorite",
        title = "i18n:contacts.action.favorite",
        authority = "contacts.external.view",
        icon = "StarOutlined",
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "edit",
        title = "i18n:contacts.action.editExternal",
        authority = "contacts.external.view",
        icon = Icons.EDIT,
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "delete",
        title = "i18n:contacts.action.deleteExternal",
        authority = "contacts.external.view",
        icon = Icons.MINUS_CIRCLE,
        sort = 4,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        danger = true,
        color = "danger",
        type = ButtonType.DEFAULT)
  })
  @TableQuery(
      value = {
        @QueryField("name"),
        @QueryField("scopeType"),
        @QueryField("company"),
        @QueryField("department"),
        @QueryField("jobTitle"),
        @QueryField("phone"),
        @QueryField("email"),
        @QueryField("groupName"),
        @QueryField("address"),
        @QueryField("remark"),
        @QueryField("favorite"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record ExternalContactView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(8)
          @Schema(
              title = "i18n:contacts.field.scopeType",
              allowableValues = {"PERSONAL", "SHARED"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          ExternalContactScope scopeType,
      @Order(14)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String ownerUserId,
      @Order(1)
          @Schema(
              title = "i18n:contacts.field.name",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(2)
          @Schema(
              title = "i18n:contacts.field.company",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String company,
      @Order(3)
          @Schema(
              title = "i18n:contacts.field.department",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String department,
      @Order(4)
          @Schema(
              title = "i18n:contacts.field.jobTitle",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String jobTitle,
      @Order(5)
          @Schema(
              title = "i18n:contacts.field.phone",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String phone,
      @Order(6)
          @Schema(
              title = "i18n:contacts.field.email",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String email,
      @Order(7)
          @Schema(
              title = "i18n:contacts.field.groupName",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String groupName,
      @Order(11)
          @Schema(
              title = "i18n:contacts.field.address",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
          String address,
      @Order(10)
          @Schema(
              title = "i18n:contacts.field.remark",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String remark,
      @Order(9)
          @Schema(
              title = "i18n:contacts.status.favorite",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean favorite,
      @Order(15)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean editable,
      @Order(13)
          @Schema(
              title = "i18n:tenant.resources.createdAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant createdAt,
      @Order(12)
          @Schema(
              title = "i18n:tenant.resources.updatedAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = {
                        @ExtensionProperty(name = "x-list-visible", value = "true"),
                        @ExtensionProperty(
                            name = "x-list-default-visible",
                            value = "false",
                            parseValue = true)
                      }))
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
  @Schema(title = "i18n:contacts.tabs.favorites", description = "i18n:contacts.title")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "detail",
        title = "i18n:contacts.action.detail",
        authority = "contacts.favorites.view",
        icon = "EyeOutlined",
        sort = 0,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "removeFavorite",
        title = "i18n:contacts.action.unfavorite",
        authority = "contacts.favorites.view",
        icon = "StarFilled",
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        danger = true,
        color = "danger",
        type = ButtonType.DEFAULT)
  })
  @TableQuery(
      value = {
        @QueryField("targetType"),
        @QueryField("name"),
        @QueryField("subtitle"),
        @QueryField("phone"),
        @QueryField("email"),
        @QueryField("favoritedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record ContactFavoriteItemView(
      @Order(1)
          @Schema(
              title = "i18n:common.type",
              allowableValues = {"MEMBER", "EXTERNAL"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          FavoriteTargetType targetType,
      @Order(6)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String targetId,
      @Order(0)
          @Schema(
              title = "i18n:contacts.field.name",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(2)
          @Schema(
              title = "i18n:contacts.field.company",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String subtitle,
      @Order(7)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String avatarUrl,
      @Order(3)
          @Schema(
              title = "i18n:contacts.field.phone",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String phone,
      @Order(8)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean phoneVisible,
      @Order(4)
          @Schema(
              title = "i18n:contacts.field.email",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String email,
      @Order(9)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean emailVisible,
      @Order(5)
          @Schema(
              title = "i18n:tenant.resources.createdAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant favoritedAt) {

    /** Stable composite row identity for platform table selection and row actions. */
    @JsonProperty(value = "id", access = JsonProperty.Access.READ_ONLY)
    public String id() {
      return targetType == null || targetId == null ? null : targetType.name() + ":" + targetId;
    }
  }

  /** Generic bounded page response aligned with standard platform table paging. */
  public record PagedResult<T>(
      List<T> content,
      int page,
      int size,
      long totalElements,
      int totalPages,
      boolean hasNext) {}
}
