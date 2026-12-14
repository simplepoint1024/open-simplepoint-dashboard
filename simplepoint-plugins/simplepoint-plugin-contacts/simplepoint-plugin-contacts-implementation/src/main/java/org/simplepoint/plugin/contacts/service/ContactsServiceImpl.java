package org.simplepoint.plugin.contacts.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import org.simplepoint.core.AuthorizationContextHolder;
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
import org.simplepoint.plugin.contacts.api.ContactsModels.OrgPathItem;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.simplepoint.plugin.contacts.api.ContactsService;
import org.simplepoint.plugin.contacts.api.entity.ContactFavoriteEntity;
import org.simplepoint.plugin.contacts.api.entity.ContactMemberProfileEntity;
import org.simplepoint.plugin.contacts.api.entity.ExternalContactEntity;
import org.simplepoint.plugin.contacts.repository.ContactsRepository;
import org.simplepoint.plugin.contacts.service.ContactFieldPrivacy.ProjectedField;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * Contacts domain service supporting enterprise organization directory, tenant-scoped work cards,
 * strict anti-inference privacy masking, favorites, and personal/shared external contacts.
 */
@Service
public class ContactsServiceImpl implements ContactsService {

  private static final int DEFAULT_PAGE_SIZE = 50;
  private static final int MAX_PAGE_SIZE = 500;
  private static final Pattern SIMPLE_EMAIL =
      Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

  private final ContactsRepository repository;
  private final ContactsDirectory directory;
  private final Clock clock;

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
  }

  @Override
  public ContactsCapabilitiesView capabilities() {
    ActorScope actor = currentActor();
    if (actor.scopeType() == AuthorizationScopeType.PLATFORM) {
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
    TenantSummary tenant = requireTenant(actor);
    boolean isOrganization = isOrganizationTenant(actor, tenant);
    boolean canManage = isOrganization && hasMemberProfileManageAccess(actor, tenant);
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
    ActorScope actor = currentActor();
    requireOrganizationDirectory(actor);
    List<OrganizationNode> allOrgs = directory.listEnabledOrganizations(actor.tenantId());
    if (allOrgs.isEmpty()) {
      return emptyPage(page, size);
    }

    Map<String, List<OrganizationNode>> childrenByParent = new HashMap<>();
    Map<String, OrganizationNode> orgById = new LinkedHashMap<>();
    for (OrganizationNode node : allOrgs) {
      orgById.put(node.id(), node);
      String parentKey = trimToNull(node.parentId());
      childrenByParent.computeIfAbsent(parentKey, ignored -> new ArrayList<>()).add(node);
    }

    Map<String, MemberSnapshot> memberById = indexMembers(directory.listActiveMembers(actor.tenantId()));
    Map<String, ContactMemberProfileEntity> profileByUser =
        indexProfiles(repository.findProfilesByTenant(actor.tenantId()));

    Map<String, Long> totalCounts = computeSubtreeMemberCounts(allOrgs, childrenByParent);

    String normalizedKeyword = trimToNull(keyword);
    String normalizedParent = trimToNull(parentId);
    List<OrganizationNode> matched;
    if (normalizedKeyword != null) {
      String lower = normalizedKeyword.toLowerCase(Locale.ROOT);
      matched =
          allOrgs.stream()
              .filter(
                  org ->
                      containsIgnoreCase(org.name(), lower)
                          || containsIgnoreCase(org.code(), lower)
                          || containsIgnoreCase(org.description(), lower))
              .toList();
    } else if (normalizedParent != null) {
      if (!orgById.containsKey(normalizedParent)) {
        return emptyPage(page, size);
      }
      matched = childrenByParent.getOrDefault(normalizedParent, List.of());
    } else {
      matched =
          allOrgs.stream()
              .filter(
                  org -> {
                    String parent = trimToNull(org.parentId());
                    return parent == null || !orgById.containsKey(parent);
                  })
              .toList();
    }

    List<ContactOrgNodeView> views =
        matched.stream()
            .map(
                org -> {
                  String leaderName =
                      resolveLeaderDisplayName(org.leaderId(), memberById, profileByUser, actor.userId());
                  boolean hasChildren = !childrenByParent.getOrDefault(org.id(), List.of()).isEmpty();
                  return new ContactOrgNodeView(
                      org.id(),
                      org.name(),
                      org.code(),
                      org.parentId(),
                      org.type(),
                      org.description(),
                      org.sort(),
                      org.leaderId(),
                      leaderName,
                      org.directMemberCount(),
                      totalCounts.getOrDefault(org.id(), org.directMemberCount()),
                      hasChildren);
                })
            .toList();
    return paginate(views, page, size);
  }

  @Override
  public PagedResult<ContactMemberView> members(
      final String orgId,
      final boolean includeSubOrgs,
      final String keyword,
      final boolean favoritesOnly,
      final int page,
      final int size) {
    ActorScope actor = currentActor();
    requireOrganizationDirectory(actor);

    List<OrganizationNode> allOrgs = directory.listEnabledOrganizations(actor.tenantId());
    List<MemberSnapshot> allMembers = directory.listActiveMembers(actor.tenantId());
    Map<String, ContactMemberProfileEntity> profiles =
        indexProfiles(repository.findProfilesByTenant(actor.tenantId()));
    Set<String> favoriteMemberIds =
        favoriteIdsOfType(
            repository.findFavorites(actor.workspace(), actor.userId()), FavoriteTargetType.MEMBER);

    String normalizedOrgId = trimToNull(orgId);
    Set<String> allowedOrgIds =
        normalizedOrgId == null
            ? null
            : resolveAllowedOrgIds(allOrgs, normalizedOrgId, includeSubOrgs);
    Map<String, OrganizationNode> orgById = indexOrgs(allOrgs);
    String lowerKeyword = toLowerOrNull(keyword);

    List<ContactMemberView> filtered = new ArrayList<>();
    for (MemberSnapshot snapshot : allMembers) {
      if (allowedOrgIds != null) {
        String memberOrgId = trimToNull(snapshot.orgId());
        if (memberOrgId == null || !allowedOrgIds.contains(memberOrgId)) {
          continue;
        }
      }
      if (favoritesOnly && !favoriteMemberIds.contains(snapshot.userId())) {
        continue;
      }
      ContactMemberProfileEntity profile = profiles.get(snapshot.userId());
      boolean self = actor.userId().equals(snapshot.userId());
      FieldVisibility phoneVis =
          profile == null
              ? FieldVisibility.VISIBLE
              : ContactFieldPrivacy.parseVisibility(profile.getPhoneVisibility());
      FieldVisibility emailVis =
          profile == null
              ? FieldVisibility.VISIBLE
              : ContactFieldPrivacy.parseVisibility(profile.getEmailVisibility());
      String rawPhone =
          ContactFieldPrivacy.effectiveValue(
              profile == null ? null : profile.getWorkPhone(), snapshot.phoneNumber());
      String rawEmail =
          ContactFieldPrivacy.effectiveValue(
              profile == null ? null : profile.getWorkEmail(), snapshot.email());
      String displayName =
          ContactFieldPrivacy.safeDisplayName(
              snapshot.explicitName(), snapshot.nickname(), rawEmail, emailVis, self);

      if (lowerKeyword != null
          && !matchesMemberKeyword(
              snapshot, displayName, profile, rawPhone, phoneVis, rawEmail, emailVis, self, lowerKeyword)) {
        continue;
      }

      ProjectedField phone = ContactFieldPrivacy.projectPhone(rawPhone, phoneVis, self);
      ProjectedField email = ContactFieldPrivacy.projectEmail(rawEmail, emailVis, self);
      OrganizationNode memberOrg = snapshot.orgId() == null ? null : orgById.get(snapshot.orgId());
      boolean isLeader =
          memberOrg != null
              && memberOrg.leaderId() != null
              && memberOrg.leaderId().equals(snapshot.userId());

      filtered.add(
          new ContactMemberView(
              snapshot.userId(),
              displayName,
              snapshot.nickname(),
              snapshot.avatarUrl(),
              snapshot.orgId(),
              snapshot.orgName(),
              isLeader,
              profile == null ? null : profile.getJobTitle(),
              profile == null ? null : profile.getEmployeeNo(),
              profile == null ? null : profile.getWorkLocation(),
              phone.value(),
              phone.visibility(),
              phone.visible(),
              email.value(),
              email.visibility(),
              email.visible(),
              self,
              favoriteMemberIds.contains(snapshot.userId()),
              snapshot.userType()));
    }

    filtered.sort(
        Comparator.comparing(
                (ContactMemberView m) ->
                    normalizedOrgId != null && normalizedOrgId.equals(m.orgId()) && m.departmentLeader()
                        ? 0
                        : 1)
            .thenComparing(m -> m.name() == null ? "" : m.name().toLowerCase(Locale.ROOT))
            .thenComparing(ContactMemberView::userId));
    return paginate(filtered, page, size);
  }

  @Override
  public ContactMemberDetailView memberDetail(final String userId) {
    ActorScope actor = currentActor();
    TenantSummary tenant = requireOrganizationDirectory(actor);
    String targetUserId = requireId(userId, "CONTACTS_INVALID_USER", "contacts.error.invalidUser");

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

    List<OrganizationNode> allOrgs = directory.listEnabledOrganizations(actor.tenantId());
    Map<String, OrganizationNode> orgById = indexOrgs(allOrgs);
    ContactMemberProfileEntity profile =
        repository.findProfile(actor.tenantId(), targetUserId).orElse(null);
    boolean favorite =
        repository
            .findFavorite(
                actor.workspace(),
                actor.userId(),
                FavoriteTargetType.MEMBER.name(),
                targetUserId)
            .isPresent();
    boolean self = actor.userId().equals(targetUserId);
    boolean canEditProfile = self || hasMemberProfileManageAccess(actor, tenant);

    return buildMemberDetailView(
        actor, snapshot, profile, orgById, favorite, canEditProfile);
  }

  @Override
  public ContactMyProfileView myProfile() {
    ActorScope actor = currentActor();
    TenantSummary tenant = requireTenant(actor);
    if (!isOrganizationTenant(actor, tenant)) {
      throw new ContactsException(
          403,
          "CONTACTS_ORG_DIRECTORY_UNAVAILABLE",
          "contacts.error.orgDirectoryUnavailable",
          "当前个人空间不支持企业名片设置");
    }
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
    ContactMemberProfileEntity profile =
        repository.findProfile(actor.tenantId(), actor.userId()).orElse(null);
    return toMyProfileView(snapshot, profile);
  }

  @Override
  public ContactMyProfileView updateMyProfile(final ContactProfileUpdateCommand command) {
    if (command == null) {
      throw badRequest(
          "CONTACTS_INVALID_PROFILE", "contacts.error.invalidProfile", "名片设置参数无效");
    }
    ActorScope actor = currentActor();
    TenantSummary tenant = requireTenant(actor);
    if (!isOrganizationTenant(actor, tenant)) {
      throw new ContactsException(
          403,
          "CONTACTS_ORG_DIRECTORY_UNAVAILABLE",
          "contacts.error.orgDirectoryUnavailable",
          "当前个人空间不支持企业名片设置");
    }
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
            .orElseGet(() -> newProfileEntity(actor.tenantId(), actor.userId(), actor.userId(), now));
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
    return toMyProfileView(snapshot, saved);
  }

  @Override
  public ContactMemberDetailView updateMemberProfile(
      final String userId, final ContactProfileUpdateCommand command) {
    if (command == null) {
      throw badRequest(
          "CONTACTS_INVALID_PROFILE", "contacts.error.invalidProfile", "成员名片参数无效");
    }
    ActorScope actor = currentActor();
    TenantSummary tenant = requireOrganizationDirectory(actor);
    String targetUserId = requireId(userId, "CONTACTS_INVALID_USER", "contacts.error.invalidUser");
    boolean self = actor.userId().equals(targetUserId);
    if (!self && !hasMemberProfileManageAccess(actor, tenant)) {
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
            .orElseGet(() -> newProfileEntity(actor.tenantId(), targetUserId, actor.userId(), now));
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

    Map<String, OrganizationNode> orgById = indexOrgs(directory.listEnabledOrganizations(actor.tenantId()));
    boolean favorite =
        repository
            .findFavorite(
                actor.workspace(),
                actor.userId(),
                FavoriteTargetType.MEMBER.name(),
                targetUserId)
            .isPresent();
    return buildMemberDetailView(actor, snapshot, saved, orgById, favorite, true);
  }

  @Override
  public ContactMemberDetailView updateMemberVisibility(
      final String userId, final ContactMemberVisibilityCommand command) {
    if (command == null
        || (command.phoneVisibility() == null && command.emailVisibility() == null)) {
      throw badRequest(
          "CONTACTS_INVALID_VISIBILITY",
          "contacts.error.invalidVisibility",
          "请至少指定手机号或邮箱的可见性策略");
    }
    ActorScope actor = currentActor();
    TenantSummary tenant = requireOrganizationDirectory(actor);
    String targetUserId = requireId(userId, "CONTACTS_INVALID_USER", "contacts.error.invalidUser");
    boolean self = actor.userId().equals(targetUserId);
    if (!self && !hasMemberProfileManageAccess(actor, tenant)) {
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
            .orElseGet(() -> newProfileEntity(actor.tenantId(), targetUserId, actor.userId(), now));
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
        indexOrgs(directory.listEnabledOrganizations(actor.tenantId()));
    boolean favorite =
        repository
            .findFavorite(
                actor.workspace(),
                actor.userId(),
                FavoriteTargetType.MEMBER.name(),
                targetUserId)
            .isPresent();
    return buildMemberDetailView(actor, snapshot, saved, orgById, favorite, true);
  }

  @Override
  public ContactsExportResult exportContacts(
      final String format, final String scope, final String orgId, final String keyword) {
    String fmt = format == null || format.isBlank() ? "csv" : format.trim().toLowerCase(Locale.ROOT);
    if (!Set.of("csv", "vcard").contains(fmt)) {
      throw badRequest(
          "CONTACTS_INVALID_EXPORT_FORMAT",
          "contacts.error.invalidExportFormat",
          "仅支持 csv 或 vcard 导出格式");
    }
    String sc =
        scope == null || scope.isBlank() ? "organization" : scope.trim().toLowerCase(Locale.ROOT);
    if (!Set.of("organization", "external").contains(sc)) {
      throw badRequest(
          "CONTACTS_INVALID_EXPORT_SCOPE",
          "contacts.error.invalidExportScope",
          "仅支持 organization 或 external 导出范围");
    }

    if ("organization".equals(sc)) {
      List<ContactMemberView> all = new ArrayList<>();
      for (int p = 0; p < 4; p++) {
        PagedResult<ContactMemberView> batch = members(orgId, true, keyword, false, p, 500);
        all.addAll(batch.content());
        if (all.size() >= batch.totalElements() || batch.content().size() < 500) {
          break;
        }
      }
      if ("csv".equals(fmt)) {
        StringBuilder csv = new StringBuilder("\uFEFF");
        csv.append("姓名,工号,部门,岗位,手机号,邮箱,办公地点\r\n");
        for (ContactMemberView m : all) {
          csv.append(safeCsv(m.name())).append(',');
          csv.append(safeCsv(m.employeeNo())).append(',');
          csv.append(safeCsv(m.orgName())).append(',');
          csv.append(safeCsv(m.jobTitle())).append(',');
          csv.append(safeCsv(m.phoneVisible() ? m.phone() : "")).append(',');
          csv.append(safeCsv(m.emailVisible() ? m.email() : "")).append(',');
          csv.append(safeCsv(m.workLocation())).append("\r\n");
        }
        return new ContactsExportResult(
            "contacts-organization.csv", "text/csv; charset=UTF-8", csv.toString());
      }
      StringBuilder vcf = new StringBuilder();
      for (ContactMemberView m : all) {
        vcf.append("BEGIN:VCARD\r\nVERSION:3.0\r\n");
        vcf.append("FN:").append(safeVcard(m.name())).append("\r\n");
        if (m.orgName() != null && !m.orgName().isBlank()) {
          vcf.append("ORG:").append(safeVcard(m.orgName())).append("\r\n");
        }
        if (m.jobTitle() != null && !m.jobTitle().isBlank()) {
          vcf.append("TITLE:").append(safeVcard(m.jobTitle())).append("\r\n");
        }
        if (m.phoneVisible()
            && m.phoneVisibility() == FieldVisibility.VISIBLE
            && m.phone() != null
            && !m.phone().isBlank()) {
          vcf.append("TEL;TYPE=WORK,VOICE:").append(safeVcard(m.phone())).append("\r\n");
        }
        if (m.emailVisible()
            && m.emailVisibility() == FieldVisibility.VISIBLE
            && m.email() != null
            && !m.email().isBlank()) {
          vcf.append("EMAIL;TYPE=WORK:").append(safeVcard(m.email())).append("\r\n");
        }
        vcf.append("END:VCARD\r\n");
      }
      return new ContactsExportResult(
          "contacts-organization.vcf", "text/vcard; charset=UTF-8", vcf.toString());
    }

    List<ExternalContactView> externals = new ArrayList<>();
    for (int p = 0; p < 4; p++) {
      PagedResult<ExternalContactView> batch = externalContacts(keyword, null, null, false, p, 500);
      externals.addAll(batch.content());
      if (externals.size() >= batch.totalElements() || batch.content().size() < 500) {
        break;
      }
    }
    if ("csv".equals(fmt)) {
      StringBuilder csv = new StringBuilder("\uFEFF");
      csv.append("姓名,公司,部门,职位,电话,邮箱,分组,地址,范围\r\n");
      for (ExternalContactView c : externals) {
        csv.append(safeCsv(c.name())).append(',');
        csv.append(safeCsv(c.company())).append(',');
        csv.append(safeCsv(c.department())).append(',');
        csv.append(safeCsv(c.jobTitle())).append(',');
        csv.append(safeCsv(c.phone())).append(',');
        csv.append(safeCsv(c.email())).append(',');
        csv.append(safeCsv(c.groupName())).append(',');
        csv.append(safeCsv(c.address())).append(',');
        csv.append(safeCsv(c.scopeType() == null ? "" : c.scopeType().name())).append("\r\n");
      }
      return new ContactsExportResult(
          "contacts-external.csv", "text/csv; charset=UTF-8", csv.toString());
    }
    StringBuilder vcf = new StringBuilder();
    for (ExternalContactView c : externals) {
      vcf.append("BEGIN:VCARD\r\nVERSION:3.0\r\n");
      vcf.append("FN:").append(safeVcard(c.name())).append("\r\n");
      if (c.company() != null && !c.company().isBlank()) {
        vcf.append("ORG:").append(safeVcard(c.company())).append("\r\n");
      }
      if (c.jobTitle() != null && !c.jobTitle().isBlank()) {
        vcf.append("TITLE:").append(safeVcard(c.jobTitle())).append("\r\n");
      }
      if (c.phone() != null && !c.phone().isBlank()) {
        vcf.append("TEL;TYPE=CELL:").append(safeVcard(c.phone())).append("\r\n");
      }
      if (c.email() != null && !c.email().isBlank()) {
        vcf.append("EMAIL;TYPE=WORK:").append(safeVcard(c.email())).append("\r\n");
      }
      vcf.append("END:VCARD\r\n");
    }
    return new ContactsExportResult(
        "contacts-external.vcf", "text/vcard; charset=UTF-8", vcf.toString());
  }

  private static String safeCsv(final String raw) {
    if (raw == null || raw.isEmpty()) {
      return "";
    }
    String safe = raw;
    char first = safe.charAt(0);
    if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t'
        || first == '\r') {
      safe = "'" + safe;
    }
    if (safe.indexOf(',') >= 0 || safe.indexOf('"') >= 0 || safe.indexOf('\n') >= 0
        || safe.indexOf('\r') >= 0) {
      return '"' + safe.replace("\"", "\"\"") + '"';
    }
    return safe;
  }

  private static String safeVcard(final String raw) {
    if (raw == null || raw.isEmpty()) {
      return "";
    }
    StringBuilder out = new StringBuilder(raw.length());
    for (int i = 0; i < raw.length(); i++) {
      char ch = raw.charAt(i);
      if (ch == '\r' || ch == '\n' || Character.isISOControl(ch)) {
        out.append(' ');
      } else if (ch == '\\' || ch == ';' || ch == ',') {
        out.append('\\').append(ch);
      } else {
        out.append(ch);
      }
    }
    return out.toString().trim();
  }

  @Override
  public PagedResult<ExternalContactView> externalContacts(
      final String keyword,
      final String groupName,
      final ExternalContactScope scope,
      final boolean favoritesOnly,
      final int page,
      final int size) {
    ActorScope actor = currentActor();
    TenantSummary tenant = requireExternalContactsWorkspace(actor);
    boolean isOrganization = isOrganizationTenant(actor, tenant);
    boolean canManageShared = isOrganization && hasMemberProfileManageAccess(actor, tenant);

    List<ExternalContactEntity> rows =
        repository.findAccessibleExternalContacts(actor.workspace(), actor.userId(), isOrganization);
    Set<String> favoriteIds =
        favoriteIdsOfType(
            repository.findFavorites(actor.workspace(), actor.userId()),
            FavoriteTargetType.EXTERNAL);

    String lowerKeyword = toLowerOrNull(keyword);
    String normalizedGroup = trimToNull(groupName);
    List<ExternalContactView> filtered = new ArrayList<>();
    for (ExternalContactEntity entity : rows) {
      ExternalContactScope entityScope = parseExternalScope(entity.getScopeType());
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
    return paginate(filtered, page, size);
  }

  @Override
  public List<String> externalGroups() {
    ActorScope actor = currentActor();
    TenantSummary tenant = requireExternalContactsWorkspace(actor);
    boolean isOrganization = isOrganizationTenant(actor, tenant);
    Set<String> groups = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    for (ExternalContactEntity entity :
        repository.findAccessibleExternalContacts(actor.workspace(), actor.userId(), isOrganization)) {
      String group = trimToNull(entity.getGroupName());
      if (group != null) {
        groups.add(group);
      }
    }
    return List.copyOf(groups);
  }

  @Override
  public ExternalContactView createExternalContact(final ExternalContactInput input) {
    ActorScope actor = currentActor();
    TenantSummary tenant = requireExternalContactsWorkspace(actor);
    boolean isOrganization = isOrganizationTenant(actor, tenant);
    validateExternalInput(input);

    ExternalContactScope scope =
        input.scopeType() == null ? ExternalContactScope.PERSONAL : input.scopeType();
    if (scope == ExternalContactScope.SHARED && !isOrganization) {
      throw badRequest(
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

  @Override
  public ExternalContactView updateExternalContact(
      final String id, final ExternalContactInput input) {
    ActorScope actor = currentActor();
    TenantSummary tenant = requireExternalContactsWorkspace(actor);
    boolean isOrganization = isOrganizationTenant(actor, tenant);
    boolean canManageShared = isOrganization && hasMemberProfileManageAccess(actor, tenant);
    String contactId = requireId(id, "CONTACTS_INVALID_ID", "contacts.error.invalidId");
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
        input.scopeType() == null ? parseExternalScope(entity.getScopeType()) : input.scopeType();
    if (nextScope == ExternalContactScope.SHARED && !isOrganization) {
      throw badRequest(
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

  @Override
  public void deleteExternalContact(final String id) {
    ActorScope actor = currentActor();
    TenantSummary tenant = requireExternalContactsWorkspace(actor);
    boolean isOrganization = isOrganizationTenant(actor, tenant);
    boolean canManageShared = isOrganization && hasMemberProfileManageAccess(actor, tenant);
    String contactId = requireId(id, "CONTACTS_INVALID_ID", "contacts.error.invalidId");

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
    repository.softDeleteExternalContact(actor.workspace(), contactId, actor.userId(), clock.instant());
  }

  @Override
  public PagedResult<ContactFavoriteItemView> favorites(final int page, final int size) {
    ActorScope actor = currentActor();
    TenantSummary tenant = requireExternalContactsWorkspace(actor);
    boolean isOrganization = isOrganizationTenant(actor, tenant);

    List<ContactFavoriteEntity> favs = repository.findFavorites(actor.workspace(), actor.userId());
    if (favs.isEmpty()) {
      return emptyPage(page, size);
    }

    Map<String, MemberSnapshot> memberById =
        isOrganization
            ? indexMembers(directory.listActiveMembers(actor.tenantId()))
            : Map.of();
    Map<String, ContactMemberProfileEntity> profiles =
        isOrganization
            ? indexProfiles(repository.findProfilesByTenant(actor.tenantId()))
            : Map.of();
    Map<String, ExternalContactEntity> externals = new HashMap<>();
    for (ExternalContactEntity ext :
        repository.findAccessibleExternalContacts(actor.workspace(), actor.userId(), isOrganization)) {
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
        ContactMemberProfileEntity profile = profiles.get(member.userId());
        boolean self = actor.userId().equals(member.userId());
        FieldVisibility phoneVis =
            profile == null
                ? FieldVisibility.VISIBLE
                : ContactFieldPrivacy.parseVisibility(profile.getPhoneVisibility());
        FieldVisibility emailVis =
            profile == null
                ? FieldVisibility.VISIBLE
                : ContactFieldPrivacy.parseVisibility(profile.getEmailVisibility());
        String rawPhone =
            ContactFieldPrivacy.effectiveValue(
                profile == null ? null : profile.getWorkPhone(), member.phoneNumber());
        String rawEmail =
            ContactFieldPrivacy.effectiveValue(
                profile == null ? null : profile.getWorkEmail(), member.email());
        ProjectedField phone = ContactFieldPrivacy.projectPhone(rawPhone, phoneVis, self);
        ProjectedField email = ContactFieldPrivacy.projectEmail(rawEmail, emailVis, self);
        String name =
            ContactFieldPrivacy.safeDisplayName(
                member.explicitName(), member.nickname(), rawEmail, emailVis, self);
        String subtitle = joinNonBlank(" · ", member.orgName(), profile == null ? null : profile.getJobTitle());
        items.add(
            new ContactFavoriteItemView(
                FavoriteTargetType.MEMBER,
                member.userId(),
                name,
                subtitle,
                member.avatarUrl(),
                phone.value(),
                phone.visible(),
                email.value(),
                email.visible(),
                fav.getCreatedAt()));
      } else {
        ExternalContactEntity ext = externals.get(fav.getTargetId());
        if (ext == null) {
          continue;
        }
        String subtitle = joinNonBlank(" · ", ext.getCompany(), ext.getJobTitle());
        items.add(
            new ContactFavoriteItemView(
                FavoriteTargetType.EXTERNAL,
                ext.getId(),
                ext.getName(),
                subtitle,
                null,
                ext.getPhoneNumber(),
                trimToNull(ext.getPhoneNumber()) != null,
                ext.getEmail(),
                trimToNull(ext.getEmail()) != null,
                fav.getCreatedAt()));
      }
    }
    return paginate(items, page, size);
  }

  @Override
  public void addFavorite(final FavoriteTargetType targetType, final String targetId) {
    if (targetType == null) {
      throw badRequest(
          "CONTACTS_INVALID_FAVORITE", "contacts.error.invalidFavorite", "收藏目标类型无效");
    }
    ActorScope actor = currentActor();
    TenantSummary tenant = requireExternalContactsWorkspace(actor);
    boolean isOrganization = isOrganizationTenant(actor, tenant);
    String normalizedId =
        requireId(targetId, "CONTACTS_INVALID_FAVORITE", "contacts.error.invalidFavorite");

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
      ExternalContactScope scope = parseExternalScope(ext.getScopeType());
      if (scope == ExternalContactScope.PERSONAL && !actor.userId().equals(ext.getOwnerUserId())) {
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

  @Override
  public void removeFavorite(final FavoriteTargetType targetType, final String targetId) {
    if (targetType == null) {
      throw badRequest(
          "CONTACTS_INVALID_FAVORITE", "contacts.error.invalidFavorite", "收藏目标类型无效");
    }
    ActorScope actor = currentActor();
    requireExternalContactsWorkspace(actor);
    String normalizedId =
        requireId(targetId, "CONTACTS_INVALID_FAVORITE", "contacts.error.invalidFavorite");
    repository.deleteFavorite(actor.workspace(), actor.userId(), targetType.name(), normalizedId);
  }

  private ContactMemberDetailView buildMemberDetailView(
      final ActorScope actor,
      final MemberSnapshot snapshot,
      final ContactMemberProfileEntity profile,
      final Map<String, OrganizationNode> orgById,
      final boolean favorite,
      final boolean canEditProfile) {
    boolean self = actor.userId().equals(snapshot.userId());
    FieldVisibility phoneVis =
        profile == null
            ? FieldVisibility.VISIBLE
            : ContactFieldPrivacy.parseVisibility(profile.getPhoneVisibility());
    FieldVisibility emailVis =
        profile == null
            ? FieldVisibility.VISIBLE
            : ContactFieldPrivacy.parseVisibility(profile.getEmailVisibility());
    String rawPhone =
        ContactFieldPrivacy.effectiveValue(
            profile == null ? null : profile.getWorkPhone(), snapshot.phoneNumber());
    String rawEmail =
        ContactFieldPrivacy.effectiveValue(
            profile == null ? null : profile.getWorkEmail(), snapshot.email());
    ProjectedField phone = ContactFieldPrivacy.projectPhone(rawPhone, phoneVis, self);
    ProjectedField email = ContactFieldPrivacy.projectEmail(rawEmail, emailVis, self);
    String displayName =
        ContactFieldPrivacy.safeDisplayName(
            snapshot.explicitName(), snapshot.nickname(), rawEmail, emailVis, self);

    List<OrgPathItem> orgPath = resolveOrgPath(snapshot.orgId(), orgById);
    OrganizationNode memberOrg = snapshot.orgId() == null ? null : orgById.get(snapshot.orgId());
    String leaderId = memberOrg == null ? null : trimToNull(memberOrg.leaderId());
    boolean isLeader = leaderId != null && leaderId.equals(snapshot.userId());
    String leaderName = null;
    if (leaderId != null) {
      if (leaderId.equals(snapshot.userId())) {
        leaderName = displayName;
      } else {
        MemberSnapshot leaderSnapshot =
            directory.findActiveMember(actor.tenantId(), leaderId).orElse(null);
        if (leaderSnapshot != null) {
          ContactMemberProfileEntity leaderProfile =
              repository.findProfile(actor.tenantId(), leaderId).orElse(null);
          FieldVisibility leaderEmailVis =
              leaderProfile == null
                  ? FieldVisibility.VISIBLE
                  : ContactFieldPrivacy.parseVisibility(leaderProfile.getEmailVisibility());
          String leaderRawEmail =
              ContactFieldPrivacy.effectiveValue(
                  leaderProfile == null ? null : leaderProfile.getWorkEmail(),
                  leaderSnapshot.email());
          leaderName =
              ContactFieldPrivacy.safeDisplayName(
                  leaderSnapshot.explicitName(),
                  leaderSnapshot.nickname(),
                  leaderRawEmail,
                  leaderEmailVis,
                  actor.userId().equals(leaderId));
        }
      }
    }

    return new ContactMemberDetailView(
        snapshot.userId(),
        displayName,
        snapshot.nickname(),
        snapshot.avatarUrl(),
        snapshot.orgId(),
        snapshot.orgName(),
        orgPath,
        isLeader,
        leaderId,
        leaderName,
        profile == null ? null : profile.getJobTitle(),
        profile == null ? null : profile.getEmployeeNo(),
        profile == null ? null : profile.getWorkLocation(),
        phone.value(),
        phone.visibility(),
        phone.visible(),
        email.value(),
        email.visibility(),
        email.visible(),
        self,
        favorite,
        canEditProfile,
        snapshot.userType());
  }

  private static ContactMyProfileView toMyProfileView(
      final MemberSnapshot snapshot, final ContactMemberProfileEntity profile) {
    FieldVisibility phoneVis =
        profile == null
            ? FieldVisibility.VISIBLE
            : ContactFieldPrivacy.parseVisibility(profile.getPhoneVisibility());
    FieldVisibility emailVis =
        profile == null
            ? FieldVisibility.VISIBLE
            : ContactFieldPrivacy.parseVisibility(profile.getEmailVisibility());
    String name =
        ContactFieldPrivacy.safeDisplayName(
            snapshot.explicitName(), snapshot.nickname(), snapshot.email(), FieldVisibility.VISIBLE, true);
    return new ContactMyProfileView(
        snapshot.userId(),
        name,
        snapshot.nickname(),
        snapshot.avatarUrl(),
        snapshot.orgId(),
        snapshot.orgName(),
        snapshot.phoneNumber(),
        snapshot.email(),
        profile == null ? null : profile.getJobTitle(),
        profile == null ? null : profile.getEmployeeNo(),
        profile == null ? null : profile.getWorkPhone(),
        profile == null ? null : profile.getWorkEmail(),
        profile == null ? null : profile.getWorkLocation(),
        phoneVis,
        emailVis);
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
    entity.setJobTitle(trimMax(command.jobTitle(), 120));
    entity.setEmployeeNo(trimMax(command.employeeNo(), 64));
    entity.setWorkPhone(trimMax(command.workPhone(), 40));
    entity.setWorkEmail(trimMax(command.workEmail(), 128));
    entity.setWorkLocation(trimMax(command.workLocation(), 160));
  }

  private static void validateProfileInput(final ContactProfileUpdateCommand command) {
    validateLength(command.jobTitle(), 120, "CONTACTS_INVALID_JOB_TITLE", "contacts.error.invalidJobTitle", "职位长度不能超过 120 个字符");
    validateLength(command.employeeNo(), 64, "CONTACTS_INVALID_EMPLOYEE_NO", "contacts.error.invalidEmployeeNo", "工号长度不能超过 64 个字符");
    validateLength(command.workPhone(), 40, "CONTACTS_INVALID_PHONE", "contacts.error.invalidPhone", "办公电话长度不能超过 40 个字符");
    validateLength(command.workEmail(), 128, "CONTACTS_INVALID_EMAIL", "contacts.error.invalidEmail", "工作邮箱长度不能超过 128 个字符");
    validateLength(command.workLocation(), 160, "CONTACTS_INVALID_LOCATION", "contacts.error.invalidLocation", "办公地点长度不能超过 160 个字符");
    String workEmail = trimToNull(command.workEmail());
    if (workEmail != null && !SIMPLE_EMAIL.matcher(workEmail).matches()) {
      throw badRequest(
          "CONTACTS_INVALID_EMAIL", "contacts.error.invalidEmail", "工作邮箱格式不正确");
    }
  }

  private static void validateExternalInput(final ExternalContactInput input) {
    if (input == null || trimToNull(input.name()) == null) {
      throw badRequest(
          "CONTACTS_NAME_REQUIRED", "contacts.error.nameRequired", "联系人姓名不能为空");
    }
    validateLength(input.name(), 120, "CONTACTS_INVALID_NAME", "contacts.error.invalidName", "联系人姓名长度不能超过 120 个字符");
    validateLength(input.company(), 160, "CONTACTS_INVALID_COMPANY", "contacts.error.invalidCompany", "公司名称长度不能超过 160 个字符");
    validateLength(input.department(), 120, "CONTACTS_INVALID_DEPARTMENT", "contacts.error.invalidDepartment", "部门名称长度不能超过 120 个字符");
    validateLength(input.jobTitle(), 120, "CONTACTS_INVALID_JOB_TITLE", "contacts.error.invalidJobTitle", "职位长度不能超过 120 个字符");
    validateLength(input.phone(), 40, "CONTACTS_INVALID_PHONE", "contacts.error.invalidPhone", "手机号长度不能超过 40 个字符");
    validateLength(input.email(), 128, "CONTACTS_INVALID_EMAIL", "contacts.error.invalidEmail", "邮箱长度不能超过 128 个字符");
    validateLength(input.groupName(), 80, "CONTACTS_INVALID_GROUP", "contacts.error.invalidGroup", "分组标签长度不能超过 80 个字符");
    validateLength(input.address(), 300, "CONTACTS_INVALID_ADDRESS", "contacts.error.invalidAddress", "联系地址长度不能超过 300 个字符");
    validateLength(input.remark(), 500, "CONTACTS_INVALID_REMARK", "contacts.error.invalidRemark", "备注长度不能超过 500 个字符");
    String email = trimToNull(input.email());
    if (email != null && !SIMPLE_EMAIL.matcher(email).matches()) {
      throw badRequest(
          "CONTACTS_INVALID_EMAIL", "contacts.error.invalidEmail", "邮箱格式不正确");
    }
  }

  private static void applyExternalFields(
      final ExternalContactEntity entity, final ExternalContactInput input) {
    entity.setName(trimMax(input.name(), 120));
    entity.setCompany(trimMax(input.company(), 160));
    entity.setDepartment(trimMax(input.department(), 120));
    entity.setJobTitle(trimMax(input.jobTitle(), 120));
    entity.setPhoneNumber(trimMax(input.phone(), 40));
    entity.setEmail(trimMax(input.email(), 128));
    entity.setGroupName(trimMax(input.groupName(), 80));
    entity.setAddress(trimMax(input.address(), 300));
    entity.setRemark(trimMax(input.remark(), 500));
  }

  private static ExternalContactView toExternalView(
      final ExternalContactEntity entity, final boolean favorite, final boolean editable) {
    return new ExternalContactView(
        entity.getId(),
        parseExternalScope(entity.getScopeType()),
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
    return parseExternalScope(entity.getScopeType()) == ExternalContactScope.SHARED && canManageShared;
  }

  private static boolean matchesMemberKeyword(
      final MemberSnapshot snapshot,
      final String displayName,
      final ContactMemberProfileEntity profile,
      final String rawPhone,
      final FieldVisibility phoneVis,
      final String rawEmail,
      final FieldVisibility emailVis,
      final boolean self,
      final String lowerKeyword) {
    if (containsIgnoreCase(displayName, lowerKeyword)
        || containsIgnoreCase(snapshot.nickname(), lowerKeyword)
        || containsIgnoreCase(snapshot.orgName(), lowerKeyword)) {
      return true;
    }
    if (profile != null
        && (containsIgnoreCase(profile.getJobTitle(), lowerKeyword)
            || containsIgnoreCase(profile.getEmployeeNo(), lowerKeyword)
            || containsIgnoreCase(profile.getWorkLocation(), lowerKeyword))) {
      return true;
    }
    // Strict anti-inference enforcement: hidden/masked phone or email cannot match searches.
    return ContactFieldPrivacy.matchesSearchableContactField(rawPhone, phoneVis, self, lowerKeyword)
        || ContactFieldPrivacy.matchesSearchableContactField(rawEmail, emailVis, self, lowerKeyword);
  }

  private static boolean matchesExternalKeyword(
      final ExternalContactEntity entity, final String lowerKeyword) {
    return containsIgnoreCase(entity.getName(), lowerKeyword)
        || containsIgnoreCase(entity.getCompany(), lowerKeyword)
        || containsIgnoreCase(entity.getDepartment(), lowerKeyword)
        || containsIgnoreCase(entity.getJobTitle(), lowerKeyword)
        || containsIgnoreCase(entity.getPhoneNumber(), lowerKeyword)
        || containsIgnoreCase(entity.getEmail(), lowerKeyword)
        || containsIgnoreCase(entity.getGroupName(), lowerKeyword)
        || containsIgnoreCase(entity.getAddress(), lowerKeyword)
        || containsIgnoreCase(entity.getRemark(), lowerKeyword);
  }

  private static String resolveLeaderDisplayName(
      final String leaderId,
      final Map<String, MemberSnapshot> memberById,
      final Map<String, ContactMemberProfileEntity> profiles,
      final String viewerUserId) {
    String normalized = trimToNull(leaderId);
    if (normalized == null) {
      return null;
    }
    MemberSnapshot leader = memberById.get(normalized);
    if (leader == null) {
      return null;
    }
    ContactMemberProfileEntity profile = profiles.get(normalized);
    FieldVisibility emailVis =
        profile == null
            ? FieldVisibility.VISIBLE
            : ContactFieldPrivacy.parseVisibility(profile.getEmailVisibility());
    String rawEmail =
        ContactFieldPrivacy.effectiveValue(
            profile == null ? null : profile.getWorkEmail(), leader.email());
    return ContactFieldPrivacy.safeDisplayName(
        leader.explicitName(),
        leader.nickname(),
        rawEmail,
        emailVis,
        normalized.equals(viewerUserId));
  }

  private static Map<String, Long> computeSubtreeMemberCounts(
      final List<OrganizationNode> allOrgs,
      final Map<String, List<OrganizationNode>> childrenByParent) {
    Map<String, Long> memo = new HashMap<>();
    for (OrganizationNode node : allOrgs) {
      computeSubtreeCount(node, childrenByParent, memo, new HashSet<>());
    }
    return memo;
  }

  private static long computeSubtreeCount(
      final OrganizationNode node,
      final Map<String, List<OrganizationNode>> childrenByParent,
      final Map<String, Long> memo,
      final Set<String> visiting) {
    Long cached = memo.get(node.id());
    if (cached != null) {
      return cached;
    }
    if (!visiting.add(node.id())) {
      return node.directMemberCount();
    }
    long total = node.directMemberCount();
    for (OrganizationNode child : childrenByParent.getOrDefault(node.id(), List.of())) {
      total += computeSubtreeCount(child, childrenByParent, memo, visiting);
    }
    visiting.remove(node.id());
    memo.put(node.id(), total);
    return total;
  }

  private static Set<String> resolveAllowedOrgIds(
      final List<OrganizationNode> allOrgs, final String rootOrgId, final boolean includeSubOrgs) {
    if (!includeSubOrgs) {
      return Set.of(rootOrgId);
    }
    Map<String, List<String>> children = new HashMap<>();
    for (OrganizationNode node : allOrgs) {
      String parent = trimToNull(node.parentId());
      if (parent != null) {
        children.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(node.id());
      }
    }
    Set<String> result = new LinkedHashSet<>();
    Deque<String> queue = new ArrayDeque<>();
    queue.add(rootOrgId);
    while (!queue.isEmpty()) {
      String current = queue.poll();
      if (!result.add(current)) {
        continue;
      }
      for (String childId : children.getOrDefault(current, List.of())) {
        if (!result.contains(childId)) {
          queue.add(childId);
        }
      }
    }
    return result;
  }

  private static List<OrgPathItem> resolveOrgPath(
      final String orgId, final Map<String, OrganizationNode> orgById) {
    String current = trimToNull(orgId);
    if (current == null || !orgById.containsKey(current)) {
      return List.of();
    }
    Deque<OrgPathItem> path = new ArrayDeque<>();
    Set<String> seen = new HashSet<>();
    while (current != null && seen.add(current)) {
      OrganizationNode node = orgById.get(current);
      if (node == null) {
        break;
      }
      path.addFirst(new OrgPathItem(node.id(), node.name()));
      current = trimToNull(node.parentId());
    }
    return List.copyOf(path);
  }

  private TenantSummary requireOrganizationDirectory(final ActorScope actor) {
    TenantSummary tenant = requireExternalContactsWorkspace(actor);
    if (!isOrganizationTenant(actor, tenant)) {
      throw new ContactsException(
          403,
          "CONTACTS_ORG_DIRECTORY_UNAVAILABLE",
          "contacts.error.orgDirectoryUnavailable",
          "当前个人空间不包含企业组织通讯录");
    }
    return tenant;
  }

  private TenantSummary requireExternalContactsWorkspace(final ActorScope actor) {
    if (actor.scopeType() == AuthorizationScopeType.PLATFORM) {
      throw new ContactsException(
          403,
          "CONTACTS_SCOPE_UNSUPPORTED",
          "contacts.error.scopeUnsupported",
          "平台管理视图不支持通讯录，请切换到企业或个人工作空间");
    }
    return requireTenant(actor);
  }

  private TenantSummary requireTenant(final ActorScope actor) {
    return directory
        .findTenant(actor.tenantId())
        .orElseThrow(
            () ->
                new ContactsException(
                    404,
                    "CONTACTS_TENANT_NOT_FOUND",
                    "contacts.error.tenantNotFound",
                    "未找到当前工作空间"));
  }

  private static boolean isOrganizationTenant(final ActorScope actor, final TenantSummary tenant) {
    return actor.scopeType() == AuthorizationScopeType.TENANT
        && tenant != null
        && "ORGANIZATION".equalsIgnoreCase(tenant.tenantType());
  }

  private static boolean hasMemberProfileManageAccess(
      final ActorScope actor, final TenantSummary tenant) {
    if (tenant != null && actor.userId().equals(tenant.ownerId())) {
      return true;
    }
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || authentication.getAuthorities() == null) {
      return false;
    }
    for (GrantedAuthority authority : authentication.getAuthorities()) {
      String value = authority.getAuthority();
      if ("ROLE_Administrator".equals(value)
          || "contacts.manage".equals(value)
          || "users.edit".equals(value)) {
        return true;
      }
    }
    return false;
  }

  private ActorScope currentActor() {
    var context = AuthorizationContextHolder.getContext();
    if (context == null || context.getUserId() == null || context.getScopeType() == null) {
      throw new AccessDeniedException("缺少当前用户或工作空间上下文");
    }
    String tenantId =
        context.getScopeType() == AuthorizationScopeType.PLATFORM
            ? null
            : trimToNull(context.getAttribute("X-Tenant-Id"));
    if (context.getScopeType() != AuthorizationScopeType.PLATFORM && tenantId == null) {
      throw new AccessDeniedException("缺少工作空间租户标识");
    }
    String workspace =
        context.getScopeType() == AuthorizationScopeType.PLATFORM
            ? "PLATFORM:__platform__"
            : context.getScopeType().name() + ":" + tenantId;
    return new ActorScope(context.getUserId(), context.getScopeType(), tenantId, workspace);
  }

  private static Map<String, OrganizationNode> indexOrgs(final List<OrganizationNode> orgs) {
    Map<String, OrganizationNode> map = new LinkedHashMap<>();
    for (OrganizationNode node : orgs) {
      map.put(node.id(), node);
    }
    return map;
  }

  private static Map<String, MemberSnapshot> indexMembers(final List<MemberSnapshot> members) {
    Map<String, MemberSnapshot> map = new LinkedHashMap<>();
    for (MemberSnapshot member : members) {
      map.put(member.userId(), member);
    }
    return map;
  }

  private static Map<String, ContactMemberProfileEntity> indexProfiles(
      final List<ContactMemberProfileEntity> profiles) {
    Map<String, ContactMemberProfileEntity> map = new HashMap<>();
    for (ContactMemberProfileEntity profile : profiles) {
      map.put(profile.getUserId(), profile);
    }
    return map;
  }

  private static Set<String> favoriteIdsOfType(
      final List<ContactFavoriteEntity> favorites, final FavoriteTargetType type) {
    Set<String> ids = new HashSet<>();
    for (ContactFavoriteEntity fav : favorites) {
      if (type.name().equals(fav.getTargetType())) {
        ids.add(fav.getTargetId());
      }
    }
    return ids;
  }

  private static <T> PagedResult<T> emptyPage(final int rawPage, final int rawSize) {
    int page = Math.max(0, rawPage);
    int size = clampPageSize(rawSize);
    return new PagedResult<>(List.of(), page, size, 0L, 0, false);
  }

  private static <T> PagedResult<T> paginate(
      final List<T> items, final int rawPage, final int rawSize) {
    int page = Math.max(0, rawPage);
    int size = clampPageSize(rawSize);
    long total = items.size();
    int totalPages = total == 0 ? 0 : (int) ((total + size - 1) / size);
    int from = Math.min(items.size(), page * size);
    int to = Math.min(items.size(), from + size);
    List<T> slice = from < to ? List.copyOf(items.subList(from, to)) : List.of();
    return new PagedResult<>(slice, page, size, total, totalPages, page + 1 < totalPages);
  }

  private static int clampPageSize(final int rawSize) {
    if (rawSize <= 0) {
      return DEFAULT_PAGE_SIZE;
    }
    return Math.min(rawSize, MAX_PAGE_SIZE);
  }

  private static ExternalContactScope parseExternalScope(final String raw) {
    if (raw == null || raw.isBlank()) {
      return ExternalContactScope.PERSONAL;
    }
    try {
      return ExternalContactScope.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return ExternalContactScope.PERSONAL;
    }
  }

  private static String requireId(final String raw, final String code, final String messageKey) {
    String trimmed = trimToNull(raw);
    if (trimmed == null || trimmed.codePointCount(0, trimmed.length()) > 64) {
      throw badRequest(code, messageKey, "无效的标识参数");
    }
    return trimmed;
  }

  private static void validateLength(
      final String value,
      final int maxCodePoints,
      final String code,
      final String messageKey,
      final String message) {
    String trimmed = trimToNull(value);
    if (trimmed != null && trimmed.codePointCount(0, trimmed.length()) > maxCodePoints) {
      throw badRequest(code, messageKey, message);
    }
  }

  private static ContactsException badRequest(
      final String code, final String messageKey, final String message) {
    return new ContactsException(400, code, messageKey, message);
  }

  private static boolean containsIgnoreCase(final String candidate, final String lowerKeyword) {
    return candidate != null && candidate.toLowerCase(Locale.ROOT).contains(lowerKeyword);
  }

  private static String toLowerOrNull(final String raw) {
    String trimmed = trimToNull(raw);
    return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
  }

  private static String trimToNull(final String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static String trimMax(final String raw, final int maxCodePoints) {
    String trimmed = trimToNull(raw);
    if (trimmed == null) {
      return null;
    }
    if (trimmed.codePointCount(0, trimmed.length()) <= maxCodePoints) {
      return trimmed;
    }
    int endOffset = trimmed.offsetByCodePoints(0, maxCodePoints);
    return trimmed.substring(0, endOffset);
  }

  private static String joinNonBlank(final String separator, final String first, final String second) {
    String a = trimToNull(first);
    String b = trimToNull(second);
    if (a != null && b != null) {
      return a + separator + b;
    }
    return a != null ? a : b;
  }

  private record ActorScope(
      String userId, AuthorizationScopeType scopeType, String tenantId, String workspace) {}
}
