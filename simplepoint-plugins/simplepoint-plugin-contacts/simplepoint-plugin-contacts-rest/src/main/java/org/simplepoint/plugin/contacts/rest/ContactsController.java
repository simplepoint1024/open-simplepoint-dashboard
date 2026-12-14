package org.simplepoint.plugin.contacts.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.simplepoint.core.http.Response;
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

  /** Creates the contacts REST controller backed by the owning domain service. */
  public ContactsController(final ContactsService service) {
    this.service = service;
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
}
