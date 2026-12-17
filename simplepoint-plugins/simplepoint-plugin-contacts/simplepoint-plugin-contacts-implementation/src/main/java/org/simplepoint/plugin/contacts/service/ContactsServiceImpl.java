package org.simplepoint.plugin.contacts.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.simplepoint.core.AuthorizationScopeType;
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
import org.simplepoint.plugin.contacts.api.ContactsModels.FieldVisibility;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.simplepoint.plugin.contacts.api.ContactsService;
import org.simplepoint.plugin.contacts.api.entity.ContactMemberProfileEntity;
import org.simplepoint.plugin.contacts.repository.ContactsRepository;
import org.simplepoint.plugin.contacts.service.ContactsServiceSupport.ActorScope;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * Contacts domain service supporting enterprise organization directory, tenant-scoped work cards,
 * strict anti-inference privacy masking, favorites, and personal/shared external contacts.
 */
@Service
public class ContactsServiceImpl implements ContactsService {

  private final ContactsRepository repository;
  private final ContactsDirectory directory;
  private final Clock clock;
  private final ContactsDirectoryProjectionSupport directoryProjectionSupport;
  private final ContactsExportSupport exportSupport;
  private final ContactsExternalAndFavoriteSupport externalAndFavoriteSupport;

  /** Creates the contacts service backed by the system UTC clock. */
  @Autowired
  public ContactsServiceImpl(
      final ContactsRepository repository, final ContactsDirectory directory) {
    this(repository, directory, Clock.systemUTC());
  }

  ContactsServiceImpl(
      final ContactsRepository repository,
      final ContactsDirectory directory,
      final Clock clock) {
    this.repository = repository;
    this.directory = directory;
    this.clock = clock;
    this.directoryProjectionSupport = new ContactsDirectoryProjectionSupport(repository, directory);
    this.exportSupport = new ContactsExportSupport();
    this.externalAndFavoriteSupport =
        new ContactsExternalAndFavoriteSupport(repository, directory, clock);
  }

  @Override
  public ContactsCapabilitiesView capabilities() {
    ActorScope actor = ContactsServiceSupport.currentActor();
    if (actor.scopeType() == AuthorizationScopeType.SYSTEM
        || actor.scopeType() == AuthorizationScopeType.PLATFORM) {
      return new ContactsCapabilitiesView(
          actor.scopeType().name(),
          null,
          null,
          "PLATFORM",
          false,
          false,
          false,
          false,
          false,
          actor.userId(),
          null);
    }
    TenantSummary tenant = ContactsServiceSupport.requireTenant(directory, actor);
    boolean isOrganization = ContactsServiceSupport.isOrganizationTenant(actor, tenant);
    boolean canManage =
        isOrganization && ContactsServiceSupport.hasMemberProfileManageAccess(actor, tenant);
    String currentOrgId = null;
    if (isOrganization) {
      currentOrgId =
          directory
              .findActiveMember(actor.tenantId(), actor.userId())
              .map(MemberSnapshot::orgId)
              .orElse(null);
    }
    return new ContactsCapabilitiesView(
        actor.scopeType().name(),
        actor.tenantId(),
        tenant.tenantName(),
        tenant.tenantType(),
        isOrganization,
        true,
        isOrganization,
        canManage,
        true,
        actor.userId(),
        currentOrgId);
  }

  @Override
  public PagedResult<ContactOrgNodeView> tree(
      final String parentId, final String keyword, final int page, final int size) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    return directoryProjectionSupport.tree(actor, parentId, keyword, page, size);
  }

  @Override
  public PagedResult<ContactMemberView> members(
      final String orgId,
      final boolean includeSubOrgs,
      final String keyword,
      final boolean favoritesOnly,
      final int page,
      final int size) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    return directoryProjectionSupport.members(
        actor, orgId, includeSubOrgs, keyword, favoritesOnly, page, size);
  }

  @Override
  public Page<ContactMemberView> queryMembersPage(
      final String orgId,
      final boolean includeSubOrgs,
      final Map<String, String> filters,
      final Pageable pageable) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    return directoryProjectionSupport.queryMembersPage(
        actor, orgId, includeSubOrgs, filters, pageable);
  }

  @Override
  public ContactMemberDetailView memberDetail(final String userId) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant = ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    return directoryProjectionSupport.memberDetail(actor, tenant, userId);
  }

  @Override
  public ContactMyProfileView myProfile() {
    ActorScope actor = ContactsServiceSupport.currentActor();
    ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    return directoryProjectionSupport.myProfile(actor);
  }

  @Override
  public ContactMyProfileView updateMyProfile(final ContactProfileUpdateCommand command) {
    if (command == null) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_INVALID_PROFILE", "contacts.error.invalidProfile", "名片设置参数无效");
    }
    ActorScope actor = ContactsServiceSupport.currentActor();
    ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    final MemberSnapshot snapshot =
        directory
            .findActiveMember(actor.tenantId(), actor.userId())
            .orElseThrow(
                () ->
                    new ContactsException(
                        404,
                        "CONTACTS_MEMBER_NOT_FOUND",
                        "contacts.error.memberNotFound",
                        "未找到当前成员信息"));

    validateProfileInput(command);
    Instant now = clock.instant();
    ContactMemberProfileEntity entity =
        repository
            .findProfile(actor.tenantId(), actor.userId())
            .orElseGet(
                () -> newProfileEntity(actor.tenantId(), actor.userId(), actor.userId(), now));
    applyWorkFields(entity, command);
    if (command.phoneVisibility() != null) {
      entity.setPhoneVisibility(command.phoneVisibility().name());
    }
    if (command.emailVisibility() != null) {
      entity.setEmailVisibility(command.emailVisibility().name());
    }
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    ContactMemberProfileEntity saved = repository.saveProfile(entity);
    return ContactsDirectoryProjectionSupport.toMyProfileView(snapshot, saved);
  }

  @Override
  public ContactMemberDetailView updateMemberProfile(
      final String userId, final ContactProfileUpdateCommand command) {
    if (command == null) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_INVALID_PROFILE", "contacts.error.invalidProfile", "成员名片参数无效");
    }
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant = ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    String targetUserId =
        ContactsServiceSupport.requireId(
            userId, "CONTACTS_INVALID_USER", "contacts.error.invalidUser");
    boolean self = actor.userId().equals(targetUserId);
    if (!self && !ContactsServiceSupport.hasMemberProfileManageAccess(actor, tenant)) {
      throw new AccessDeniedException("无权编辑其他成员的企业名片");
    }

    final MemberSnapshot snapshot =
        directory
            .findActiveMember(actor.tenantId(), targetUserId)
            .orElseThrow(
                () ->
                    new ContactsException(
                        404,
                        "CONTACTS_MEMBER_NOT_FOUND",
                        "contacts.error.memberNotFound",
                        "未找到该组织成员"));

    validateProfileInput(command);
    Instant now = clock.instant();
    ContactMemberProfileEntity entity =
        repository
            .findProfile(actor.tenantId(), targetUserId)
            .orElseGet(
                () -> newProfileEntity(actor.tenantId(), targetUserId, actor.userId(), now));
    applyWorkFields(entity, command);
    // Only the member themselves may modify their personal phone/email visibility settings.
    if (self) {
      if (command.phoneVisibility() != null) {
        entity.setPhoneVisibility(command.phoneVisibility().name());
      }
      if (command.emailVisibility() != null) {
        entity.setEmailVisibility(command.emailVisibility().name());
      }
    }
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    ContactMemberProfileEntity saved = repository.saveProfile(entity);

    Map<String, OrganizationNode> orgById =
        ContactsServiceSupport.indexOrgs(directory.listEnabledOrganizations(actor.tenantId()));
    boolean favorite =
        repository
            .findFavorite(
                actor.workspace(),
                actor.userId(),
                FavoriteTargetType.MEMBER.name(),
                targetUserId)
            .isPresent();
    return directoryProjectionSupport.buildMemberDetailView(
        actor, snapshot, saved, orgById, favorite, true);
  }

  @Override
  public ContactMemberDetailView updateMemberVisibility(
      final String userId, final ContactMemberVisibilityCommand command) {
    if (command == null
        || (command.phoneVisibility() == null && command.emailVisibility() == null)) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_INVALID_VISIBILITY",
          "contacts.error.invalidVisibility",
          "请至少指定手机号或邮箱的可见性策略");
    }
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant = ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    String targetUserId =
        ContactsServiceSupport.requireId(
            userId, "CONTACTS_INVALID_USER", "contacts.error.invalidUser");
    boolean self = actor.userId().equals(targetUserId);
    if (!self && !ContactsServiceSupport.hasMemberProfileManageAccess(actor, tenant)) {
      throw new AccessDeniedException("无权修改其他成员的隐私可见性策略");
    }
    final MemberSnapshot snapshot =
        directory
            .findActiveMember(actor.tenantId(), targetUserId)
            .orElseThrow(
                () ->
                    new ContactsException(
                        404,
                        "CONTACTS_MEMBER_NOT_FOUND",
                        "contacts.error.memberNotFound",
                        "未找到该组织成员"));
    Instant now = clock.instant();
    ContactMemberProfileEntity entity =
        repository
            .findProfile(actor.tenantId(), targetUserId)
            .orElseGet(
                () -> newProfileEntity(actor.tenantId(), targetUserId, actor.userId(), now));
    if (command.phoneVisibility() != null) {
      entity.setPhoneVisibility(command.phoneVisibility().name());
    }
    if (command.emailVisibility() != null) {
      entity.setEmailVisibility(command.emailVisibility().name());
    }
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(actor.userId());
    ContactMemberProfileEntity saved = repository.saveProfile(entity);

    Map<String, OrganizationNode> orgById =
        ContactsServiceSupport.indexOrgs(directory.listEnabledOrganizations(actor.tenantId()));
    boolean favorite =
        repository
            .findFavorite(
                actor.workspace(),
                actor.userId(),
                FavoriteTargetType.MEMBER.name(),
                targetUserId)
            .isPresent();
    return directoryProjectionSupport.buildMemberDetailView(
        actor, snapshot, saved, orgById, favorite, true);
  }

  @Override
  public ContactsExportResult exportContacts(
      final String format, final String scope, final String orgId, final String keyword) {
    return exportSupport.exportContacts(
        format, scope, orgId, keyword, this::members, this::externalContacts);
  }

  @Override
  public PagedResult<ExternalContactView> externalContacts(
      final String keyword,
      final String groupName,
      final ExternalContactScope scope,
      final boolean favoritesOnly,
      final int page,
      final int size) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant =
        ContactsServiceSupport.requireExternalContactsWorkspace(directory, actor);
    return externalAndFavoriteSupport.externalContacts(
        actor, tenant, keyword, groupName, scope, favoritesOnly, page, size);
  }

  @Override
  public Page<ExternalContactView> queryExternalPage(
      final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant =
        ContactsServiceSupport.requireExternalContactsWorkspace(directory, actor);
    return externalAndFavoriteSupport.queryExternalPage(actor, tenant, filters, pageable);
  }

  @Override
  public List<String> externalGroups() {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant =
        ContactsServiceSupport.requireExternalContactsWorkspace(directory, actor);
    return externalAndFavoriteSupport.externalGroups(actor, tenant);
  }

  @Override
  public ExternalContactView createExternalContact(final ExternalContactInput input) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant =
        ContactsServiceSupport.requireExternalContactsWorkspace(directory, actor);
    return externalAndFavoriteSupport.createExternalContact(actor, tenant, input);
  }

  @Override
  public ExternalContactView updateExternalContact(
      final String id, final ExternalContactInput input) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant =
        ContactsServiceSupport.requireExternalContactsWorkspace(directory, actor);
    return externalAndFavoriteSupport.updateExternalContact(actor, tenant, id, input);
  }

  @Override
  public void deleteExternalContact(final String id) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant =
        ContactsServiceSupport.requireExternalContactsWorkspace(directory, actor);
    externalAndFavoriteSupport.deleteExternalContact(actor, tenant, id);
  }

  @Override
  public PagedResult<ContactFavoriteItemView> favorites(final int page, final int size) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant =
        ContactsServiceSupport.requireExternalContactsWorkspace(directory, actor);
    return externalAndFavoriteSupport.favorites(actor, tenant, page, size);
  }

  @Override
  public Page<ContactFavoriteItemView> queryFavoritesPage(
      final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant =
        ContactsServiceSupport.requireExternalContactsWorkspace(directory, actor);
    return externalAndFavoriteSupport.queryFavoritesPage(actor, tenant, filters, pageable);
  }

  @Override
  public void addFavorite(final FavoriteTargetType targetType, final String targetId) {
    if (targetType == null) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_INVALID_FAVORITE", "contacts.error.invalidFavorite", "收藏目标类型无效");
    }
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant =
        ContactsServiceSupport.requireExternalContactsWorkspace(directory, actor);
    externalAndFavoriteSupport.addFavorite(actor, tenant, targetType, targetId);
  }

  @Override
  public void removeFavorite(final FavoriteTargetType targetType, final String targetId) {
    if (targetType == null) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_INVALID_FAVORITE", "contacts.error.invalidFavorite", "收藏目标类型无效");
    }
    ActorScope actor = ContactsServiceSupport.currentActor();
    ContactsServiceSupport.requireExternalContactsWorkspace(directory, actor);
    externalAndFavoriteSupport.removeFavorite(actor, targetType, targetId);
  }

  private static ContactMemberProfileEntity newProfileEntity(
      final String tenantId, final String userId, final String actorUserId, final Instant now) {
    ContactMemberProfileEntity entity = new ContactMemberProfileEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setTenantId(tenantId);
    entity.setUserId(userId);
    entity.setPhoneVisibility(FieldVisibility.VISIBLE.name());
    entity.setEmailVisibility(FieldVisibility.VISIBLE.name());
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setCreatedBy(actorUserId);
    entity.setUpdatedBy(actorUserId);
    return entity;
  }

  private static void applyWorkFields(
      final ContactMemberProfileEntity entity, final ContactProfileUpdateCommand command) {
    entity.setJobTitle(ContactsServiceSupport.trimMax(command.jobTitle(), 120));
    entity.setEmployeeNo(ContactsServiceSupport.trimMax(command.employeeNo(), 64));
    entity.setWorkPhone(ContactsServiceSupport.trimMax(command.workPhone(), 40));
    entity.setWorkEmail(ContactsServiceSupport.trimMax(command.workEmail(), 128));
    entity.setWorkLocation(ContactsServiceSupport.trimMax(command.workLocation(), 160));
  }

  private static void validateProfileInput(final ContactProfileUpdateCommand command) {
    ContactsServiceSupport.validateLength(
        command.jobTitle(),
        120,
        "CONTACTS_INVALID_JOB_TITLE",
        "contacts.error.invalidJobTitle",
        "职位长度不能超过 120 个字符");
    ContactsServiceSupport.validateLength(
        command.employeeNo(),
        64,
        "CONTACTS_INVALID_EMPLOYEE_NO",
        "contacts.error.invalidEmployeeNo",
        "工号长度不能超过 64 个字符");
    ContactsServiceSupport.validateLength(
        command.workPhone(),
        40,
        "CONTACTS_INVALID_PHONE",
        "contacts.error.invalidPhone",
        "办公电话长度不能超过 40 个字符");
    ContactsServiceSupport.validateLength(
        command.workEmail(),
        128,
        "CONTACTS_INVALID_EMAIL",
        "contacts.error.invalidEmail",
        "工作邮箱长度不能超过 128 个字符");
    ContactsServiceSupport.validateLength(
        command.workLocation(),
        160,
        "CONTACTS_INVALID_LOCATION",
        "contacts.error.invalidLocation",
        "办公地点长度不能超过 160 个字符");
    String workEmail = ContactsServiceSupport.trimToNull(command.workEmail());
    if (workEmail != null && !ContactsServiceSupport.SIMPLE_EMAIL.matcher(workEmail).matches()) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_INVALID_EMAIL", "contacts.error.invalidEmail", "工作邮箱格式不正确");
    }
  }
}
