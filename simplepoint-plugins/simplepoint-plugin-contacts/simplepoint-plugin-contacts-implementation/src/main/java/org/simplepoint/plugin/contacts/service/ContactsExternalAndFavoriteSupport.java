package org.simplepoint.plugin.contacts.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.simplepoint.core.query.CollectionQuery;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactFavoriteItemView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactInput;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactScope;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactView;
import org.simplepoint.plugin.contacts.api.ContactsModels.FavoriteTargetType;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.simplepoint.plugin.contacts.api.entity.ContactFavoriteEntity;
import org.simplepoint.plugin.contacts.api.entity.ContactMemberProfileEntity;
import org.simplepoint.plugin.contacts.api.entity.ExternalContactEntity;
import org.simplepoint.plugin.contacts.repository.ContactsRepository;
import org.simplepoint.plugin.contacts.service.ContactsDirectoryProjectionSupport.ProjectedMemberContact;
import org.simplepoint.plugin.contacts.service.ContactsServiceSupport.ActorScope;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;

/**
 * Manages personal/shared external contacts (filtering, group labels, validation, ownership rules)
 * and user contact favorites across members and external targets.
 */
final class ContactsExternalAndFavoriteSupport {

  private final ContactsRepository repository;
  private final ContactsDirectory directory;
  private final Clock clock;

  ContactsExternalAndFavoriteSupport(
      final ContactsRepository repository,
      final ContactsDirectory directory,
      final Clock clock) {
    this.repository = repository;
    this.directory = directory;
    this.clock = clock;
  }

  PagedResult<ExternalContactView> externalContacts(
      final ActorScope actor,
      final TenantSummary tenant,
      final String keyword,
      final String groupName,
      final ExternalContactScope scope,
      final boolean favoritesOnly,
      final int page,
      final int size) {
    List<ExternalContactView> filtered =
        collectExternalContacts(actor, tenant, keyword, groupName, scope, favoritesOnly);
    return ContactsServiceSupport.paginate(filtered, page, size);
  }

  Page<ExternalContactView> queryExternalPage(
      final ActorScope actor,
      final TenantSummary tenant,
      final Map<String, String> filters,
      final Pageable pageable) {
    Pageable effective =
        pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
    CollectionQuery.Prepared<ExternalContactView> prepared =
        CollectionQuery.prepare(
            ExternalContactView.class,
            filters == null ? Map.of() : filters,
            effective,
            Comparator.comparing(
                    ExternalContactView::createdAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(
                    ExternalContactView::id, Comparator.nullsLast(Comparator.reverseOrder())));
    List<ExternalContactView> rows =
        collectExternalContacts(actor, tenant, null, null, null, false);
    return prepared.page(rows);
  }

  private List<ExternalContactView> collectExternalContacts(
      final ActorScope actor,
      final TenantSummary tenant,
      final String keyword,
      final String groupName,
      final ExternalContactScope scope,
      final boolean favoritesOnly) {
    boolean isOrganization = ContactsServiceSupport.isOrganizationTenant(actor, tenant);
    final boolean canManageShared =
        isOrganization && ContactsServiceSupport.hasMemberProfileManageAccess(actor, tenant);

    List<ExternalContactEntity> rows =
        repository.findAccessibleExternalContacts(
            actor.workspace(), actor.userId(), isOrganization);
    Set<String> favoriteIds =
        ContactsServiceSupport.favoriteIdsOfType(
            repository.findFavorites(actor.workspace(), actor.userId()),
            FavoriteTargetType.EXTERNAL);

    String lowerKeyword = ContactsServiceSupport.toLowerOrNull(keyword);
    String normalizedGroup = ContactsServiceSupport.trimToNull(groupName);
    List<ExternalContactView> filtered = new ArrayList<>();
    for (ExternalContactEntity entity : rows) {
      ExternalContactScope entityScope =
          ContactsServiceSupport.parseExternalScope(entity.getScopeType());
      if (scope != null && entityScope != scope) {
        continue;
      }
      if (normalizedGroup != null
          && !normalizedGroup.equalsIgnoreCase(Objects.toString(entity.getGroupName(), ""))) {
        continue;
      }
      if (favoritesOnly && !favoriteIds.contains(entity.getId())) {
        continue;
      }
      if (lowerKeyword != null && !matchesExternalKeyword(entity, lowerKeyword)) {
        continue;
      }
      filtered.add(
          toExternalView(
              entity,
              favoriteIds.contains(entity.getId()),
              canEditExternal(entity, actor.userId(), canManageShared)));
    }
    return filtered;
  }

  List<String> externalGroups(final ActorScope actor, final TenantSummary tenant) {
    boolean isOrganization = ContactsServiceSupport.isOrganizationTenant(actor, tenant);
    Set<String> groups = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    for (ExternalContactEntity entity :
        repository.findAccessibleExternalContacts(
            actor.workspace(), actor.userId(), isOrganization)) {
      String group = ContactsServiceSupport.trimToNull(entity.getGroupName());
      if (group != null) {
        groups.add(group);
      }
    }
    return List.copyOf(groups);
  }

  ExternalContactView createExternalContact(
      final ActorScope actor, final TenantSummary tenant, final ExternalContactInput input) {
    boolean isOrganization = ContactsServiceSupport.isOrganizationTenant(actor, tenant);
    validateExternalInput(input);

    ExternalContactScope scope =
        input.scopeType() == null ? ExternalContactScope.PERSONAL : input.scopeType();
    if (scope == ExternalContactScope.SHARED && !isOrganization) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_SHARED_UNSUPPORTED",
          "contacts.error.sharedUnsupported",
          "个人空间不支持创建企业共享联系人");
    }

    final Instant now = clock.instant();
    ExternalContactEntity entity = new ExternalContactEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setWorkspace(actor.workspace());
    entity.setTenantId(actor.tenantId());
    entity.setOwnerUserId(actor.userId());
    entity.setScopeType(scope.name());
    applyExternalFields(entity, input);
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setCreatedBy(actor.userId());
    entity.setUpdatedBy(actor.userId());
    ExternalContactEntity saved = repository.saveExternalContact(entity);
    return toExternalView(saved, false, true);
  }

  ExternalContactView updateExternalContact(
      final ActorScope actor,
      final TenantSummary tenant,
      final String id,
      final ExternalContactInput input) {
    boolean isOrganization = ContactsServiceSupport.isOrganizationTenant(actor, tenant);
    boolean canManageShared =
        isOrganization && ContactsServiceSupport.hasMemberProfileManageAccess(actor, tenant);
    String contactId =
        ContactsServiceSupport.requireId(id, "CONTACTS_INVALID_ID", "contacts.error.invalidId");
    validateExternalInput(input);

    ExternalContactEntity entity =
        repository
            .findExternalContact(actor.workspace(), contactId)
            .orElseThrow(
                () ->
                    new ContactsException(
                        404,
                        "CONTACTS_EXTERNAL_NOT_FOUND",
                        "contacts.error.externalNotFound",
                        "未找到该外部联系人"));
    if (!canEditExternal(entity, actor.userId(), canManageShared)) {
      throw new AccessDeniedException("无权编辑该外部联系人");
    }

    ExternalContactScope nextScope =
        input.scopeType() == null
            ? ContactsServiceSupport.parseExternalScope(entity.getScopeType())
            : input.scopeType();
    if (nextScope == ExternalContactScope.SHARED && !isOrganization) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_SHARED_UNSUPPORTED",
          "contacts.error.sharedUnsupported",
          "个人空间不支持企业共享联系人");
    }

    entity.setScopeType(nextScope.name());
    applyExternalFields(entity, input);
    entity.setUpdatedAt(clock.instant());
    entity.setUpdatedBy(actor.userId());
    ExternalContactEntity saved = repository.saveExternalContact(entity);
    boolean favorite =
        repository
            .findFavorite(
                actor.workspace(),
                actor.userId(),
                FavoriteTargetType.EXTERNAL.name(),
                saved.getId())
            .isPresent();
    return toExternalView(saved, favorite, true);
  }

  void deleteExternalContact(
      final ActorScope actor, final TenantSummary tenant, final String id) {
    boolean isOrganization = ContactsServiceSupport.isOrganizationTenant(actor, tenant);
    boolean canManageShared =
        isOrganization && ContactsServiceSupport.hasMemberProfileManageAccess(actor, tenant);
    String contactId =
        ContactsServiceSupport.requireId(id, "CONTACTS_INVALID_ID", "contacts.error.invalidId");

    ExternalContactEntity entity =
        repository
            .findExternalContact(actor.workspace(), contactId)
            .orElseThrow(
                () ->
                    new ContactsException(
                        404,
                        "CONTACTS_EXTERNAL_NOT_FOUND",
                        "contacts.error.externalNotFound",
                        "未找到该外部联系人"));
    if (!canEditExternal(entity, actor.userId(), canManageShared)) {
      throw new AccessDeniedException("无权删除该外部联系人");
    }
    repository.softDeleteExternalContact(
        actor.workspace(), contactId, actor.userId(), clock.instant());
  }

  PagedResult<ContactFavoriteItemView> favorites(
      final ActorScope actor, final TenantSummary tenant, final int page, final int size) {
    List<ContactFavoriteItemView> items = collectFavoriteItems(actor, tenant);
    if (items.isEmpty()) {
      return ContactsServiceSupport.emptyPage(page, size);
    }
    return ContactsServiceSupport.paginate(items, page, size);
  }

  Page<ContactFavoriteItemView> queryFavoritesPage(
      final ActorScope actor,
      final TenantSummary tenant,
      final Map<String, String> filters,
      final Pageable pageable) {
    Pageable effective =
        pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
    CollectionQuery.Prepared<ContactFavoriteItemView> prepared =
        CollectionQuery.prepare(
            ContactFavoriteItemView.class,
            filters == null ? Map.of() : filters,
            effective,
            Comparator.comparing(
                    ContactFavoriteItemView::favoritedAt,
                    Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(
                    item -> item.targetType() == null ? "" : item.targetType().name())
                .thenComparing(
                    ContactFavoriteItemView::targetId,
                    Comparator.nullsLast(Comparator.naturalOrder())));

    List<ContactFavoriteItemView> displayRows = collectFavoriteItems(actor, tenant);
    Map<String, ContactFavoriteItemView> displayById = new LinkedHashMap<>();
    List<ContactFavoriteItemView> querySafeRows = new ArrayList<>(displayRows.size());
    for (ContactFavoriteItemView row : displayRows) {
      displayById.put(row.id(), row);
      querySafeRows.add(toQuerySafeFavoriteItemView(row));
    }

    Page<ContactFavoriteItemView> matched = prepared.page(querySafeRows);
    List<ContactFavoriteItemView> content =
        matched.getContent().stream().map(row -> displayById.get(row.id())).toList();
    return new PageImpl<>(content, matched.getPageable(), matched.getTotalElements());
  }

  private List<ContactFavoriteItemView> collectFavoriteItems(
      final ActorScope actor, final TenantSummary tenant) {
    boolean isOrganization = ContactsServiceSupport.isOrganizationTenant(actor, tenant);

    List<ContactFavoriteEntity> favs = repository.findFavorites(actor.workspace(), actor.userId());
    if (favs.isEmpty()) {
      return List.of();
    }

    Map<String, MemberSnapshot> memberById =
        isOrganization
            ? ContactsServiceSupport.indexMembers(directory.listActiveMembers(actor.tenantId()))
            : Map.of();
    Map<String, ContactMemberProfileEntity> profiles =
        isOrganization
            ? ContactsServiceSupport.indexProfiles(
                repository.findProfilesByTenant(actor.tenantId()))
            : Map.of();
    Map<String, ExternalContactEntity> externals = new HashMap<>();
    for (ExternalContactEntity ext :
        repository.findAccessibleExternalContacts(
            actor.workspace(), actor.userId(), isOrganization)) {
      externals.put(ext.getId(), ext);
    }

    List<ContactFavoriteItemView> items = new ArrayList<>();
    for (ContactFavoriteEntity fav : favs) {
      FavoriteTargetType targetType;
      try {
        targetType = FavoriteTargetType.valueOf(fav.getTargetType());
      } catch (IllegalArgumentException ex) {
        continue;
      }
      if (targetType == FavoriteTargetType.MEMBER) {
        if (!isOrganization) {
          continue;
        }
        MemberSnapshot member = memberById.get(fav.getTargetId());
        if (member == null) {
          continue;
        }
        items.add(
            toMemberFavoriteItem(
                actor, member, profiles.get(member.userId()), fav.getCreatedAt()));
      } else {
        ExternalContactEntity ext = externals.get(fav.getTargetId());
        if (ext == null) {
          continue;
        }
        items.add(toExternalFavoriteItem(ext, fav.getCreatedAt()));
      }
    }
    return items;
  }

  private static ContactFavoriteItemView toQuerySafeFavoriteItemView(
      final ContactFavoriteItemView row) {
    if (row.phoneVisible() && row.emailVisible()) {
      return row;
    }
    return new ContactFavoriteItemView(
        row.targetType(),
        row.targetId(),
        row.name(),
        row.subtitle(),
        row.avatarUrl(),
        row.phoneVisible() ? row.phone() : null,
        row.phoneVisible(),
        row.emailVisible() ? row.email() : null,
        row.emailVisible(),
        row.favoritedAt());
  }

  void addFavorite(
      final ActorScope actor,
      final TenantSummary tenant,
      final FavoriteTargetType targetType,
      final String targetId) {
    boolean isOrganization = ContactsServiceSupport.isOrganizationTenant(actor, tenant);
    String normalizedId =
        ContactsServiceSupport.requireId(
            targetId, "CONTACTS_INVALID_FAVORITE", "contacts.error.invalidFavorite");

    if (targetType == FavoriteTargetType.MEMBER) {
      if (!isOrganization) {
        throw new ContactsException(
            403,
            "CONTACTS_ORG_DIRECTORY_UNAVAILABLE",
            "contacts.error.orgDirectoryUnavailable",
            "当前工作空间不支持收藏组织成员");
      }
      directory
          .findActiveMember(actor.tenantId(), normalizedId)
          .orElseThrow(
              () ->
                  new ContactsException(
                      404,
                      "CONTACTS_MEMBER_NOT_FOUND",
                      "contacts.error.memberNotFound",
                      "未找到该组织成员"));
    } else {
      ExternalContactEntity ext =
          repository
              .findExternalContact(actor.workspace(), normalizedId)
              .orElseThrow(
                  () ->
                      new ContactsException(
                          404,
                          "CONTACTS_EXTERNAL_NOT_FOUND",
                          "contacts.error.externalNotFound",
                          "未找到该外部联系人"));
      ExternalContactScope scope = ContactsServiceSupport.parseExternalScope(ext.getScopeType());
      if (scope == ExternalContactScope.PERSONAL
          && !actor.userId().equals(ext.getOwnerUserId())) {
        throw new AccessDeniedException("无权访问该外部联系人");
      }
    }

    ContactFavoriteEntity entity = new ContactFavoriteEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setWorkspace(actor.workspace());
    entity.setTenantId(actor.tenantId());
    entity.setOwnerUserId(actor.userId());
    entity.setTargetType(targetType.name());
    entity.setTargetId(normalizedId);
    entity.setCreatedAt(clock.instant());
    repository.upsertFavorite(entity);
  }

  void removeFavorite(
      final ActorScope actor, final FavoriteTargetType targetType, final String targetId) {
    String normalizedId =
        ContactsServiceSupport.requireId(
            targetId, "CONTACTS_INVALID_FAVORITE", "contacts.error.invalidFavorite");
    repository.deleteFavorite(actor.workspace(), actor.userId(), targetType.name(), normalizedId);
  }

  private static ContactFavoriteItemView toMemberFavoriteItem(
      final ActorScope actor,
      final MemberSnapshot member,
      final ContactMemberProfileEntity profile,
      final Instant favoritedAt) {
    boolean self = actor.userId().equals(member.userId());
    ProjectedMemberContact projected =
        ContactsDirectoryProjectionSupport.projectMemberContact(member, profile, self);
    String subtitle =
        ContactsServiceSupport.joinNonBlank(
            " · ", member.orgName(), profile == null ? null : profile.getJobTitle());
    return new ContactFavoriteItemView(
        FavoriteTargetType.MEMBER,
        member.userId(),
        projected.displayName(),
        subtitle,
        member.avatarUrl(),
        projected.phone().value(),
        projected.phone().visible(),
        projected.email().value(),
        projected.email().visible(),
        favoritedAt);
  }

  private static ContactFavoriteItemView toExternalFavoriteItem(
      final ExternalContactEntity ext, final Instant favoritedAt) {
    String subtitle =
        ContactsServiceSupport.joinNonBlank(" · ", ext.getCompany(), ext.getJobTitle());
    return new ContactFavoriteItemView(
        FavoriteTargetType.EXTERNAL,
        ext.getId(),
        ext.getName(),
        subtitle,
        null,
        ext.getPhoneNumber(),
        ContactsServiceSupport.trimToNull(ext.getPhoneNumber()) != null,
        ext.getEmail(),
        ContactsServiceSupport.trimToNull(ext.getEmail()) != null,
        favoritedAt);
  }

  private static void validateExternalInput(final ExternalContactInput input) {
    if (input == null || ContactsServiceSupport.trimToNull(input.name()) == null) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_NAME_REQUIRED", "contacts.error.nameRequired", "联系人姓名不能为空");
    }
    ContactsServiceSupport.validateLength(
        input.name(), 120, "CONTACTS_INVALID_NAME", "contacts.error.invalidName", "联系人姓名长度不能超过 120 个字符");
    ContactsServiceSupport.validateLength(
        input.company(),
        160,
        "CONTACTS_INVALID_COMPANY",
        "contacts.error.invalidCompany",
        "公司名称长度不能超过 160 个字符");
    ContactsServiceSupport.validateLength(
        input.department(),
        120,
        "CONTACTS_INVALID_DEPARTMENT",
        "contacts.error.invalidDepartment",
        "部门名称长度不能超过 120 个字符");
    ContactsServiceSupport.validateLength(
        input.jobTitle(),
        120,
        "CONTACTS_INVALID_JOB_TITLE",
        "contacts.error.invalidJobTitle",
        "职位长度不能超过 120 个字符");
    ContactsServiceSupport.validateLength(
        input.phone(), 40, "CONTACTS_INVALID_PHONE", "contacts.error.invalidPhone", "手机号长度不能超过 40 个字符");
    ContactsServiceSupport.validateLength(
        input.email(), 128, "CONTACTS_INVALID_EMAIL", "contacts.error.invalidEmail", "邮箱长度不能超过 128 个字符");
    ContactsServiceSupport.validateLength(
        input.groupName(),
        80,
        "CONTACTS_INVALID_GROUP",
        "contacts.error.invalidGroup",
        "分组标签长度不能超过 80 个字符");
    ContactsServiceSupport.validateLength(
        input.address(),
        300,
        "CONTACTS_INVALID_ADDRESS",
        "contacts.error.invalidAddress",
        "联系地址长度不能超过 300 个字符");
    ContactsServiceSupport.validateLength(
        input.remark(), 500, "CONTACTS_INVALID_REMARK", "contacts.error.invalidRemark", "备注长度不能超过 500 个字符");
    String email = ContactsServiceSupport.trimToNull(input.email());
    if (email != null && !ContactsServiceSupport.SIMPLE_EMAIL.matcher(email).matches()) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_INVALID_EMAIL", "contacts.error.invalidEmail", "邮箱格式不正确");
    }
  }

  private static void applyExternalFields(
      final ExternalContactEntity entity, final ExternalContactInput input) {
    entity.setName(ContactsServiceSupport.trimMax(input.name(), 120));
    entity.setCompany(ContactsServiceSupport.trimMax(input.company(), 160));
    entity.setDepartment(ContactsServiceSupport.trimMax(input.department(), 120));
    entity.setJobTitle(ContactsServiceSupport.trimMax(input.jobTitle(), 120));
    entity.setPhoneNumber(ContactsServiceSupport.trimMax(input.phone(), 40));
    entity.setEmail(ContactsServiceSupport.trimMax(input.email(), 128));
    entity.setGroupName(ContactsServiceSupport.trimMax(input.groupName(), 80));
    entity.setAddress(ContactsServiceSupport.trimMax(input.address(), 300));
    entity.setRemark(ContactsServiceSupport.trimMax(input.remark(), 500));
  }

  private static ExternalContactView toExternalView(
      final ExternalContactEntity entity, final boolean favorite, final boolean editable) {
    return new ExternalContactView(
        entity.getId(),
        ContactsServiceSupport.parseExternalScope(entity.getScopeType()),
        entity.getOwnerUserId(),
        entity.getName(),
        entity.getCompany(),
        entity.getDepartment(),
        entity.getJobTitle(),
        entity.getPhoneNumber(),
        entity.getEmail(),
        entity.getGroupName(),
        entity.getAddress(),
        entity.getRemark(),
        favorite,
        editable,
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  private static boolean canEditExternal(
      final ExternalContactEntity entity, final String actorUserId, final boolean canManageShared) {
    if (actorUserId.equals(entity.getOwnerUserId())) {
      return true;
    }
    return ContactsServiceSupport.parseExternalScope(entity.getScopeType())
            == ExternalContactScope.SHARED
        && canManageShared;
  }

  private static boolean matchesExternalKeyword(
      final ExternalContactEntity entity, final String lowerKeyword) {
    return ContactsServiceSupport.containsIgnoreCase(entity.getName(), lowerKeyword)
        || ContactsServiceSupport.containsIgnoreCase(entity.getCompany(), lowerKeyword)
        || ContactsServiceSupport.containsIgnoreCase(entity.getDepartment(), lowerKeyword)
        || ContactsServiceSupport.containsIgnoreCase(entity.getJobTitle(), lowerKeyword)
        || ContactsServiceSupport.containsIgnoreCase(entity.getPhoneNumber(), lowerKeyword)
        || ContactsServiceSupport.containsIgnoreCase(entity.getEmail(), lowerKeyword)
        || ContactsServiceSupport.containsIgnoreCase(entity.getGroupName(), lowerKeyword)
        || ContactsServiceSupport.containsIgnoreCase(entity.getAddress(), lowerKeyword)
        || ContactsServiceSupport.containsIgnoreCase(entity.getRemark(), lowerKeyword);
  }
}
