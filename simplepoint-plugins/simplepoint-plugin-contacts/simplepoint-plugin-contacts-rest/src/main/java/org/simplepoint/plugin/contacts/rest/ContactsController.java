package org.simplepoint.plugin.contacts.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactFavoriteItemView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberDetailView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberVisibilityCommand;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMyProfileView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactOrgNodeView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactProfileUpdateCommand;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactsCapabilitiesView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactsExportResult;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactInput;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactScope;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactView;
import org.simplepoint.plugin.contacts.api.ContactsModels.FavoriteTargetType;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.simplepoint.plugin.contacts.api.ContactsService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated contacts REST endpoints mounted under {@code /common/contacts}. */
@RestController
@RequestMapping("/contacts")
@PreAuthorize("isAuthenticated()")
@Tag(name = "通讯录", description = "企业组织通讯录、个人名片与隐私设置、常用联系人及外部/个人联系人管理")
public class ContactsController {

  private final ContactsService service;
  private final AnnotatedTableSchemaProvider schemas;

  /** Creates the contacts REST controller backed by the owning domain service. */
  public ContactsController(final ContactsService service) {
    this(service, null);
  }

  /** Creates the contacts REST controller with platform table schema support. */
  @Autowired
  public ContactsController(
      final ContactsService service,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.service = service;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Returns server-derived contacts capabilities for the current workspace. */
  @GetMapping("/capabilities")
  @Operation(summary = "获取当前工作空间通讯录能力")
  public Response<ContactsCapabilitiesView> capabilities() {
    return Response.okay(service.capabilities());
  }

  /** Lists organization tree nodes for the current organization tenant. */
  @GetMapping("/tree")
  @Operation(summary = "查询企业组织树节点")
  public Response<PagedResult<ContactOrgNodeView>> tree(
      @RequestParam(name = "parentId", required = false) final String parentId,
      @RequestParam(name = "keyword", required = false) final String keyword,
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size) {
    return Response.okay(service.tree(parentId, keyword, page, size));
  }

  /** Lists active tenant members with optional department filter, search, and favorite filter. */
  @GetMapping("/members")
  @Operation(summary = "查询企业组织成员列表")
  public Response<PagedResult<ContactMemberView>> members(
      @RequestParam(name = "orgId", required = false) final String orgId,
      @RequestParam(name = "includeSubOrgs", defaultValue = "true") final boolean includeSubOrgs,
      @RequestParam(name = "keyword", required = false) final String keyword,
      @RequestParam(name = "favoritesOnly", defaultValue = "false") final boolean favoritesOnly,
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size) {
    return Response.okay(
        service.members(orgId, includeSubOrgs, keyword, favoritesOnly, page, size));
  }

  /** Queries active tenant members using the platform table query contract. */
  @GetMapping("/members/page")
  @Operation(summary = "按平台表格契约分页查询企业组织成员")
  public Response<Page<ContactMemberView>> membersPage(
      @RequestParam(name = "orgId", required = false) final String orgId,
      @RequestParam(name = "includeSubOrgs", defaultValue = "true") final boolean includeSubOrgs,
      @RequestParam final Map<String, String> filters,
      final Pageable pageable) {
    Map<String, String> sanitized = new LinkedHashMap<>(filters);
    sanitized.remove("orgId");
    sanitized.remove("includeSubOrgs");
    return Response.limit(
        service.queryMembersPage(orgId, includeSubOrgs, sanitized, pageable),
        ContactMemberView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for organization members. */
  @GetMapping("/members/page/schema")
  @Operation(summary = "查询企业组织成员表格结构与操作权限")
  public Response<Map<String, Object>> membersPageSchema() {
    ContactsCapabilitiesView capabilities = service.capabilities();
    if (!capabilities.organizationDirectoryEnabled()) {
      throw new ContactsException(
          403,
          "CONTACTS_ORG_DIRECTORY_UNAVAILABLE",
          "contacts.error.orgDirectoryUnavailable",
          "当前个人空间不包含企业组织通讯录");
    }
    return Response.okay(
        ContactsTableSchemaSupport.schema(
            schemas,
            ContactMemberView.class,
            button -> allowMemberButton(button.key(), capabilities)));
  }

  /** Returns the detailed member card with privacy rules applied. */
  @GetMapping("/members/{userId}")
  @Operation(summary = "查询企业成员名片详情")
  public Response<ContactMemberDetailView> memberDetail(
      @PathVariable("userId") final String userId) {
    return Response.okay(service.memberDetail(userId));
  }

  /** Returns the current user's tenant-scoped work profile and privacy settings. */
  @GetMapping("/me/profile")
  @Operation(summary = "获取我的企业名片与隐私设置")
  public Response<ContactMyProfileView> myProfile() {
    return Response.okay(service.myProfile());
  }

  /** Updates the current user's work profile and phone/email visibility policy. */
  @PutMapping("/me/profile")
  @Operation(summary = "更新我的企业名片与隐私设置")
  public Response<ContactMyProfileView> updateMyProfile(
      @RequestBody final ContactProfileUpdateCommand command) {
    return Response.okay(service.updateMyProfile(command));
  }

  /** Updates a member's tenant-scoped work profile metadata (admin or self). */
  @PutMapping("/members/{userId}/profile")
  @Operation(summary = "更新成员企业名片信息")
  public Response<ContactMemberDetailView> updateMemberProfile(
      @PathVariable("userId") final String userId,
      @RequestBody final ContactProfileUpdateCommand command) {
    return Response.okay(service.updateMemberProfile(userId, command));
  }

  /** Updates a member's phone/email privacy visibility policy (self or organization admin). */
  @PutMapping("/members/{userId}/visibility")
  @Operation(summary = "更新成员手机号与邮箱可见性策略")
  public Response<ContactMemberDetailView> updateMemberVisibility(
      @PathVariable("userId") final String userId,
      @RequestBody final ContactMemberVisibilityCommand command) {
    return Response.okay(service.updateMemberVisibility(userId, command));
  }

  /** Exports privacy-projected organization or external contacts as CSV or vCard. */
  @GetMapping("/export")
  @Operation(summary = "导出可见通讯录（CSV / vCard）")
  public ResponseEntity<byte[]> export(
      @RequestParam(name = "format", defaultValue = "csv") final String format,
      @RequestParam(name = "scope", defaultValue = "organization") final String scope,
      @RequestParam(name = "orgId", required = false) final String orgId,
      @RequestParam(name = "keyword", required = false) final String keyword) {
    ContactsExportResult result = service.exportContacts(format, scope, orgId, keyword);
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.parseMediaType(result.contentType()));
    headers.setContentDisposition(
        ContentDisposition.attachment()
            .filename(result.fileName(), StandardCharsets.UTF_8)
            .build());
    return ResponseEntity.ok()
        .headers(headers)
        .body(result.body().getBytes(StandardCharsets.UTF_8));
  }

  /** Lists accessible external or personal contacts. */
  @GetMapping("/external")
  @Operation(summary = "查询外部/个人联系人列表")
  public Response<PagedResult<ExternalContactView>> externalContacts(
      @RequestParam(name = "keyword", required = false) final String keyword,
      @RequestParam(name = "groupName", required = false) final String groupName,
      @RequestParam(name = "scope", required = false) final ExternalContactScope scope,
      @RequestParam(name = "favoritesOnly", defaultValue = "false") final boolean favoritesOnly,
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size) {
    return Response.okay(
        service.externalContacts(keyword, groupName, scope, favoritesOnly, page, size));
  }

  /** Queries accessible external or personal contacts using the platform table query contract. */
  @GetMapping("/external/page")
  @Operation(summary = "按平台表格契约分页查询外部/个人联系人")
  public Response<Page<ExternalContactView>> externalPage(
      @RequestParam final Map<String, String> filters, final Pageable pageable) {
    return Response.limit(service.queryExternalPage(filters, pageable), ExternalContactView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for external contacts. */
  @GetMapping("/external/page/schema")
  @Operation(summary = "查询外部/个人联系人表格结构与操作权限")
  public Response<Map<String, Object>> externalPageSchema() {
    ContactsCapabilitiesView capabilities = service.capabilities();
    if (!capabilities.externalContactsEnabled()) {
      throw new ContactsException(
          403,
          "CONTACTS_SCOPE_UNSUPPORTED",
          "contacts.error.scopeUnsupported",
          "平台管理视图不支持通讯录，请切换到企业或个人工作空间");
    }
    return Response.okay(
        ContactsTableSchemaSupport.schema(
            schemas,
            ExternalContactView.class,
            button -> allowExternalButton(button.key(), capabilities)));
  }

  /** Returns distinct group labels across accessible external contacts. */
  @GetMapping("/external/groups")
  @Operation(summary = "查询外部/个人联系人分组标签")
  public Response<List<String>> externalGroups() {
    return Response.okay(service.externalGroups());
  }

  /** Creates a new external or personal contact. */
  @PostMapping("/external")
  @Operation(summary = "新建外部/个人联系人")
  public Response<ExternalContactView> createExternalContact(
      @RequestBody final ExternalContactInput input) {
    return Response.okay(service.createExternalContact(input));
  }

  /** Updates an external or personal contact. */
  @PutMapping("/external/{id}")
  @Operation(summary = "更新外部/个人联系人")
  public Response<ExternalContactView> updateExternalContact(
      @PathVariable("id") final String id, @RequestBody final ExternalContactInput input) {
    return Response.okay(service.updateExternalContact(id, input));
  }

  /** Soft-deletes an external or personal contact. */
  @DeleteMapping("/external/{id}")
  @Operation(summary = "删除外部/个人联系人")
  public Response<Void> deleteExternalContact(@PathVariable("id") final String id) {
    service.deleteExternalContact(id);
    return Response.okay(null);
  }

  /** Lists the current user's starred contacts across members and external contacts. */
  @GetMapping("/favorites")
  @Operation(summary = "查询我的常用联系人")
  public Response<PagedResult<ContactFavoriteItemView>> favorites(
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size) {
    return Response.okay(service.favorites(page, size));
  }

  /** Queries the current user's starred contacts using the platform table query contract. */
  @GetMapping("/favorites/page")
  @Operation(summary = "按平台表格契约分页查询我的常用联系人")
  public Response<Page<ContactFavoriteItemView>> favoritesPage(
      @RequestParam final Map<String, String> filters, final Pageable pageable) {
    return Response.limit(
        service.queryFavoritesPage(filters, pageable), ContactFavoriteItemView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for favorite contacts. */
  @GetMapping("/favorites/page/schema")
  @Operation(summary = "查询常用联系人表格结构与操作权限")
  public Response<Map<String, Object>> favoritesPageSchema() {
    ContactsCapabilitiesView capabilities = service.capabilities();
    if (!capabilities.externalContactsEnabled()) {
      throw new ContactsException(
          403,
          "CONTACTS_SCOPE_UNSUPPORTED",
          "contacts.error.scopeUnsupported",
          "平台管理视图不支持通讯录，请切换到企业或个人工作空间");
    }
    return Response.okay(
        ContactsTableSchemaSupport.schema(
            schemas,
            ContactFavoriteItemView.class,
            button -> allowFavoriteButton(button.key(), capabilities)));
  }

  /** Adds a member or external contact to the current user's favorites. */
  @PutMapping("/favorites/{targetType}/{targetId}")
  @Operation(summary = "设为常用联系人")
  public Response<Void> addFavorite(
      @PathVariable("targetType") final FavoriteTargetType targetType,
      @PathVariable("targetId") final String targetId) {
    service.addFavorite(targetType, targetId);
    return Response.okay(null);
  }

  /** Removes a contact from the current user's favorites. */
  @DeleteMapping("/favorites/{targetType}/{targetId}")
  @Operation(summary = "取消常用联系人")
  public Response<Void> removeFavorite(
      @PathVariable("targetType") final FavoriteTargetType targetType,
      @PathVariable("targetId") final String targetId) {
    service.removeFavorite(targetType, targetId);
    return Response.okay(null);
  }

  private static boolean allowMemberButton(
      final String key, final ContactsCapabilitiesView capabilities) {
    return switch (key) {
      case "myProfile", "detail", "toggleFavorite" -> true;
      case "editProfile" -> capabilities.canManageMemberProfiles();
      case "export" -> capabilities.allowExportToDeviceContacts();
      default -> false;
    };
  }

  private static boolean allowExternalButton(
      final String key, final ContactsCapabilitiesView capabilities) {
    return switch (key) {
      case "add", "edit", "delete", "toggleFavorite" -> true;
      case "export" -> capabilities.allowExportToDeviceContacts();
      default -> false;
    };
  }

  private static boolean allowFavoriteButton(
      final String key, final ContactsCapabilitiesView capabilities) {
    return switch (key) {
      case "detail" -> capabilities.organizationDirectoryEnabled();
      case "removeFavorite" -> true;
      default -> false;
    };
  }
}
