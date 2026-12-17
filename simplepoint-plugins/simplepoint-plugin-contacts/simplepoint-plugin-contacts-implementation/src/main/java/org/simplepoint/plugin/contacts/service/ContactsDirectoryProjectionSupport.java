package org.simplepoint.plugin.contacts.service;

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
import java.util.Set;
import org.simplepoint.core.query.CollectionQuery;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberDetailView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMyProfileView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactOrgNodeView;
import org.simplepoint.plugin.contacts.api.ContactsModels.FavoriteTargetType;
import org.simplepoint.plugin.contacts.api.ContactsModels.FieldVisibility;
import org.simplepoint.plugin.contacts.api.ContactsModels.OrgPathItem;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.simplepoint.plugin.contacts.api.entity.ContactMemberProfileEntity;
import org.simplepoint.plugin.contacts.repository.ContactsRepository;
import org.simplepoint.plugin.contacts.service.ContactFieldPrivacy.ProjectedField;
import org.simplepoint.plugin.contacts.service.ContactsServiceSupport.ActorScope;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/**
 * Projects organization trees, searchable member directories, detail cards, and self work profiles
 * with strict server-side visibility masking and anti-inference filtering.
 */
final class ContactsDirectoryProjectionSupport {

  private final ContactsRepository repository;
  private final ContactsDirectory directory;

  ContactsDirectoryProjectionSupport(
      final ContactsRepository repository, final ContactsDirectory directory) {
    this.repository = repository;
    this.directory = directory;
  }

  PagedResult<ContactOrgNodeView> tree(
      final ActorScope actor,
      final String parentId,
      final String keyword,
      final int page,
      final int size) {
    List<OrganizationNode> allOrgs = directory.listEnabledOrganizations(actor.tenantId());
    if (allOrgs.isEmpty()) {
      return ContactsServiceSupport.emptyPage(page, size);
    }

    Map<String, List<OrganizationNode>> childrenByParent = new HashMap<>();
    Map<String, OrganizationNode> orgById = new LinkedHashMap<>();
    for (OrganizationNode node : allOrgs) {
      orgById.put(node.id(), node);
      String parentKey = ContactsServiceSupport.trimToNull(node.parentId());
      childrenByParent.computeIfAbsent(parentKey, ignored -> new ArrayList<>()).add(node);
    }

    final Map<String, MemberSnapshot> memberById =
        ContactsServiceSupport.indexMembers(directory.listActiveMembers(actor.tenantId()));
    final Map<String, ContactMemberProfileEntity> profileByUser =
        ContactsServiceSupport.indexProfiles(repository.findProfilesByTenant(actor.tenantId()));
    final Map<String, Long> totalCounts = computeSubtreeMemberCounts(allOrgs, childrenByParent);

    String normalizedKeyword = ContactsServiceSupport.trimToNull(keyword);
    String normalizedParent = ContactsServiceSupport.trimToNull(parentId);
    List<OrganizationNode> matched;
    if (normalizedKeyword != null) {
      String lower = normalizedKeyword.toLowerCase(Locale.ROOT);
      matched =
          allOrgs.stream()
              .filter(
                  org ->
                      ContactsServiceSupport.containsIgnoreCase(org.name(), lower)
                          || ContactsServiceSupport.containsIgnoreCase(org.code(), lower)
                          || ContactsServiceSupport.containsIgnoreCase(org.description(), lower))
              .toList();
    } else if (normalizedParent != null) {
      if (!orgById.containsKey(normalizedParent)) {
        return ContactsServiceSupport.emptyPage(page, size);
      }
      matched = childrenByParent.getOrDefault(normalizedParent, List.of());
    } else {
      matched =
          allOrgs.stream()
              .filter(
                  org -> {
                    String parent = ContactsServiceSupport.trimToNull(org.parentId());
                    return parent == null || !orgById.containsKey(parent);
                  })
              .toList();
    }

    List<ContactOrgNodeView> views =
        matched.stream()
            .map(
                org -> {
                  String leaderName =
                      resolveLeaderDisplayName(
                          org.leaderId(), memberById, profileByUser, actor.userId());
                  boolean hasChildren =
                      !childrenByParent.getOrDefault(org.id(), List.of()).isEmpty();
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
    return ContactsServiceSupport.paginate(views, page, size);
  }

  PagedResult<ContactMemberView> members(
      final ActorScope actor,
      final String orgId,
      final boolean includeSubOrgs,
      final String keyword,
      final boolean favoritesOnly,
      final int page,
      final int size) {
    String normalizedOrgId = ContactsServiceSupport.trimToNull(orgId);
    List<ContactMemberView> filtered =
        collectProjectedMembers(actor, normalizedOrgId, includeSubOrgs, keyword, favoritesOnly);
    filtered.sort(defaultMemberComparator(normalizedOrgId));
    return ContactsServiceSupport.paginate(filtered, page, size);
  }

  Page<ContactMemberView> queryMembersPage(
      final ActorScope actor,
      final String orgId,
      final boolean includeSubOrgs,
      final Map<String, String> filters,
      final Pageable pageable) {
    String normalizedOrgId = ContactsServiceSupport.trimToNull(orgId);
    Pageable effective =
        pageable == null ? PageRequest.of(0, TablePagination.DEFAULT_PAGE_SIZE) : pageable;
    Map<String, String> sanitizedFilters = sanitizeMemberFilters(filters);
    CollectionQuery.Prepared<ContactMemberView> prepared =
        CollectionQuery.prepare(
            ContactMemberView.class,
            sanitizedFilters,
            effective,
            defaultMemberComparator(normalizedOrgId));

    List<ContactMemberView> displayRows =
        collectProjectedMembers(actor, normalizedOrgId, includeSubOrgs, null, false);
    Map<String, ContactMemberView> displayByUserId = new LinkedHashMap<>();
    List<ContactMemberView> querySafeRows = new ArrayList<>(displayRows.size());
    for (ContactMemberView row : displayRows) {
      displayByUserId.put(row.userId(), row);
      querySafeRows.add(toQuerySafeMemberView(row));
    }

    Page<ContactMemberView> matched = prepared.page(querySafeRows);
    List<ContactMemberView> content =
        matched.getContent().stream().map(row -> displayByUserId.get(row.userId())).toList();
    return new PageImpl<>(content, matched.getPageable(), matched.getTotalElements());
  }

  private List<ContactMemberView> collectProjectedMembers(
      final ActorScope actor,
      final String normalizedOrgId,
      final boolean includeSubOrgs,
      final String keyword,
      final boolean favoritesOnly) {
    List<OrganizationNode> allOrgs = directory.listEnabledOrganizations(actor.tenantId());
    final List<MemberSnapshot> allMembers = directory.listActiveMembers(actor.tenantId());
    final Map<String, ContactMemberProfileEntity> profiles =
        ContactsServiceSupport.indexProfiles(repository.findProfilesByTenant(actor.tenantId()));
    final Set<String> favoriteMemberIds =
        ContactsServiceSupport.favoriteIdsOfType(
            repository.findFavorites(actor.workspace(), actor.userId()),
            FavoriteTargetType.MEMBER);

    final Set<String> allowedOrgIds =
        normalizedOrgId == null
            ? null
            : resolveAllowedOrgIds(allOrgs, normalizedOrgId, includeSubOrgs);
    final Map<String, OrganizationNode> orgById = ContactsServiceSupport.indexOrgs(allOrgs);
    final String lowerKeyword = ContactsServiceSupport.toLowerOrNull(keyword);

    List<ContactMemberView> filtered = new ArrayList<>();
    for (MemberSnapshot snapshot : allMembers) {
      if (allowedOrgIds != null) {
        String memberOrgId = ContactsServiceSupport.trimToNull(snapshot.orgId());
        if (memberOrgId == null || !allowedOrgIds.contains(memberOrgId)) {
          continue;
        }
      }
      if (favoritesOnly && !favoriteMemberIds.contains(snapshot.userId())) {
        continue;
      }
      ContactMemberProfileEntity profile = profiles.get(snapshot.userId());
      boolean self = actor.userId().equals(snapshot.userId());
      ProjectedMemberContact projected = projectMemberContact(snapshot, profile, self);

      if (lowerKeyword != null
          && !matchesMemberKeyword(snapshot, profile, projected, self, lowerKeyword)) {
        continue;
      }

      OrganizationNode memberOrg =
          snapshot.orgId() == null ? null : orgById.get(snapshot.orgId());
      boolean isLeader =
          memberOrg != null
              && memberOrg.leaderId() != null
              && memberOrg.leaderId().equals(snapshot.userId());

      filtered.add(
          new ContactMemberView(
              snapshot.userId(),
              projected.displayName(),
              snapshot.nickname(),
              snapshot.avatarUrl(),
              snapshot.orgId(),
              snapshot.orgName(),
              isLeader,
              profile == null ? null : profile.getJobTitle(),
              profile == null ? null : profile.getEmployeeNo(),
              profile == null ? null : profile.getWorkLocation(),
              projected.phone().value(),
              projected.phone().visibility(),
              projected.phone().visible(),
              projected.email().value(),
              projected.email().visibility(),
              projected.email().visible(),
              self,
              favoriteMemberIds.contains(snapshot.userId()),
              snapshot.userType()));
    }
    return filtered;
  }

  private static Comparator<ContactMemberView> defaultMemberComparator(
      final String normalizedOrgId) {
    return Comparator.comparing(
            (ContactMemberView memberView) ->
                normalizedOrgId != null
                        && normalizedOrgId.equals(memberView.orgId())
                        && memberView.departmentLeader()
                    ? 0
                    : 1)
        .thenComparing(
            memberView ->
                memberView.name() == null ? "" : memberView.name().toLowerCase(Locale.ROOT))
        .thenComparing(
            ContactMemberView::userId, Comparator.nullsLast(Comparator.naturalOrder()));
  }

  private static Map<String, String> sanitizeMemberFilters(final Map<String, String> filters) {
    if (filters == null || filters.isEmpty()) {
      return Map.of();
    }
    Map<String, String> sanitized = new LinkedHashMap<>(filters);
    sanitized.remove("orgId");
    sanitized.remove("includeSubOrgs");
    return sanitized;
  }

  private static ContactMemberView toQuerySafeMemberView(final ContactMemberView row) {
    if (row.phoneVisible() && row.emailVisible()) {
      return row;
    }
    return new ContactMemberView(
        row.userId(),
        row.name(),
        row.nickname(),
        row.avatarUrl(),
        row.orgId(),
        row.orgName(),
        row.departmentLeader(),
        row.jobTitle(),
        row.employeeNo(),
        row.workLocation(),
        row.phoneVisible() ? row.phone() : null,
        row.phoneVisibility(),
        row.phoneVisible(),
        row.emailVisible() ? row.email() : null,
        row.emailVisibility(),
        row.emailVisible(),
        row.self(),
        row.favorite(),
        row.userType());
  }

  ContactMemberDetailView memberDetail(
      final ActorScope actor, final TenantSummary tenant, final String userId) {
    String targetUserId =
        ContactsServiceSupport.requireId(
            userId, "CONTACTS_INVALID_USER", "contacts.error.invalidUser");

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
    Map<String, OrganizationNode> orgById = ContactsServiceSupport.indexOrgs(allOrgs);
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
    boolean canEditProfile =
        self || ContactsServiceSupport.hasMemberProfileManageAccess(actor, tenant);

    return buildMemberDetailView(actor, snapshot, profile, orgById, favorite, canEditProfile);
  }

  ContactMyProfileView myProfile(final ActorScope actor) {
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

  ContactMemberDetailView buildMemberDetailView(
      final ActorScope actor,
      final MemberSnapshot snapshot,
      final ContactMemberProfileEntity profile,
      final Map<String, OrganizationNode> orgById,
      final boolean favorite,
      final boolean canEditProfile) {
    boolean self = actor.userId().equals(snapshot.userId());
    ProjectedMemberContact projected = projectMemberContact(snapshot, profile, self);

    List<OrgPathItem> orgPath = resolveOrgPath(snapshot.orgId(), orgById);
    OrganizationNode memberOrg =
        snapshot.orgId() == null ? null : orgById.get(snapshot.orgId());
    String leaderId = memberOrg == null ? null : ContactsServiceSupport.trimToNull(memberOrg.leaderId());
    boolean isLeader = leaderId != null && leaderId.equals(snapshot.userId());
    String leaderName = null;
    if (leaderId != null) {
      if (leaderId.equals(snapshot.userId())) {
        leaderName = projected.displayName();
      } else {
        MemberSnapshot leaderSnapshot =
            directory.findActiveMember(actor.tenantId(), leaderId).orElse(null);
        if (leaderSnapshot != null) {
          ContactMemberProfileEntity leaderProfile =
              repository.findProfile(actor.tenantId(), leaderId).orElse(null);
          leaderName =
              projectMemberContact(leaderSnapshot, leaderProfile, actor.userId().equals(leaderId))
                  .displayName();
        }
      }
    }

    return new ContactMemberDetailView(
        snapshot.userId(),
        projected.displayName(),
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
        projected.phone().value(),
        projected.phone().visibility(),
        projected.phone().visible(),
        projected.email().value(),
        projected.email().visibility(),
        projected.email().visible(),
        self,
        favorite,
        canEditProfile,
        snapshot.userType());
  }

  static ContactMyProfileView toMyProfileView(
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
            snapshot.explicitName(),
            snapshot.nickname(),
            snapshot.email(),
            FieldVisibility.VISIBLE,
            true);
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

  static ProjectedMemberContact projectMemberContact(
      final MemberSnapshot snapshot,
      final ContactMemberProfileEntity profile,
      final boolean self) {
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
    return new ProjectedMemberContact(
        displayName, rawPhone, phoneVis, phone, rawEmail, emailVis, email);
  }

  private static boolean matchesMemberKeyword(
      final MemberSnapshot snapshot,
      final ContactMemberProfileEntity profile,
      final ProjectedMemberContact projected,
      final boolean self,
      final String lowerKeyword) {
    if (ContactsServiceSupport.containsIgnoreCase(projected.displayName(), lowerKeyword)
        || ContactsServiceSupport.containsIgnoreCase(snapshot.nickname(), lowerKeyword)
        || ContactsServiceSupport.containsIgnoreCase(snapshot.orgName(), lowerKeyword)) {
      return true;
    }
    if (profile != null
        && (ContactsServiceSupport.containsIgnoreCase(profile.getJobTitle(), lowerKeyword)
            || ContactsServiceSupport.containsIgnoreCase(profile.getEmployeeNo(), lowerKeyword)
            || ContactsServiceSupport.containsIgnoreCase(
                profile.getWorkLocation(), lowerKeyword))) {
      return true;
    }
    // Strict anti-inference enforcement: hidden/masked phone or email cannot match searches.
    return ContactFieldPrivacy.matchesSearchableContactField(
            projected.rawPhone(), projected.phoneVisibility(), self, lowerKeyword)
        || ContactFieldPrivacy.matchesSearchableContactField(
            projected.rawEmail(), projected.emailVisibility(), self, lowerKeyword);
  }

  private static String resolveLeaderDisplayName(
      final String leaderId,
      final Map<String, MemberSnapshot> memberById,
      final Map<String, ContactMemberProfileEntity> profiles,
      final String viewerUserId) {
    String normalized = ContactsServiceSupport.trimToNull(leaderId);
    if (normalized == null) {
      return null;
    }
    MemberSnapshot leader = memberById.get(normalized);
    if (leader == null) {
      return null;
    }
    ContactMemberProfileEntity profile = profiles.get(normalized);
    return projectMemberContact(leader, profile, normalized.equals(viewerUserId)).displayName();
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
      final List<OrganizationNode> allOrgs,
      final String rootOrgId,
      final boolean includeSubOrgs) {
    if (!includeSubOrgs) {
      return Set.of(rootOrgId);
    }
    Map<String, List<String>> children = new HashMap<>();
    for (OrganizationNode node : allOrgs) {
      String parent = ContactsServiceSupport.trimToNull(node.parentId());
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
    String current = ContactsServiceSupport.trimToNull(orgId);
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
      current = ContactsServiceSupport.trimToNull(node.parentId());
    }
    return List.copyOf(path);
  }

  record ProjectedMemberContact(
      String displayName,
      String rawPhone,
      FieldVisibility phoneVisibility,
      ProjectedField phone,
      String rawEmail,
      FieldVisibility emailVisibility,
      ProjectedField email) {}
}
