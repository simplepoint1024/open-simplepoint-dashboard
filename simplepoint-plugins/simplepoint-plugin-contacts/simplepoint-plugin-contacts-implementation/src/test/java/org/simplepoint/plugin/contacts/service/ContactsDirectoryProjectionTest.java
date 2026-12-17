package org.simplepoint.plugin.contacts.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberDetailView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberVisibilityCommand;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMyProfileView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactOrgNodeView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactProfileUpdateCommand;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactsCapabilitiesView;
import org.simplepoint.plugin.contacts.api.ContactsModels.FieldVisibility;
import org.simplepoint.plugin.contacts.api.ContactsModels.OrgPathItem;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.simplepoint.plugin.contacts.api.entity.ContactFavoriteEntity;
import org.simplepoint.plugin.contacts.api.entity.ContactMemberProfileEntity;
import org.simplepoint.plugin.contacts.repository.ContactsRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class ContactsDirectoryProjectionTest {

  private static final Instant FIXED_NOW = Instant.parse("2026-12-15T10:30:00Z");

  private ContactsRepository repository;
  private ContactsDirectory directory;
  private ContactsServiceImpl service;
  private MockedStatic<AuthorizationContextHolder> holderMock;

  @BeforeEach
  void setUp() {
    repository = mock(ContactsRepository.class);
    directory = mock(ContactsDirectory.class);
    service = new ContactsServiceImpl(repository, directory, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
    holderMock = mockStatic(AuthorizationContextHolder.class);
  }

  @AfterEach
  void tearDown() {
    if (holderMock != null) {
      holderMock.close();
    }
    SecurityContextHolder.clearContext();
  }

  @Test
  void capabilitiesEvaluateEveryScopeRoleAndFailClosedMissingContext() {
    // Missing context fails closed
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(null);
    assertThrows(AccessDeniedException.class, () -> service.capabilities());

    // Missing tenant id for TENANT scope fails closed
    setScope("u-1", AuthorizationScopeType.TENANT, "   ", "ROLE_User");
    assertThrows(AccessDeniedException.class, () -> service.capabilities());

    // SYSTEM scope returns disabled global platform capabilities
    setScope("u-sys", AuthorizationScopeType.SYSTEM, null, "ROLE_Administrator");
    ContactsCapabilitiesView sysCap = service.capabilities();
    assertEquals("SYSTEM", sysCap.scopeType());
    assertEquals("PLATFORM", sysCap.tenantType());
    assertNull(sysCap.tenantId());
    assertFalse(sysCap.organizationDirectoryEnabled());
    assertFalse(sysCap.externalContactsEnabled());
    assertFalse(sysCap.canManageMemberProfiles());

    // Unknown tenant returns 404
    setScope("u-1", AuthorizationScopeType.TENANT, "t-missing", "ROLE_User");
    when(directory.findTenant("t-missing")).thenReturn(Optional.empty());
    ContactsException notFound = assertThrows(ContactsException.class, () -> service.capabilities());
    assertEquals(404, notFound.httpStatus());
    assertEquals("CONTACTS_TENANT_NOT_FOUND", notFound.code());

    // Tenant owner gets manage access even with ordinary role and null active member orgId
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));
    when(directory.findActiveMember("t-org", "u-owner")).thenReturn(Optional.empty());
    setScope("u-owner", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    ContactsCapabilitiesView ownerCap = service.capabilities();
    assertTrue(ownerCap.canManageMemberProfiles());
    assertNull(ownerCap.currentUserOrgId());

    // contacts.manage and users.edit grant manage access
    when(directory.findActiveMember("t-org", "u-mgr"))
        .thenReturn(Optional.of(member("u-mgr", "Mgr", null, "mgr@acme.com", "13800000001", "org-1", "研发部")));
    setScope("u-mgr", AuthorizationScopeType.TENANT, "t-org", "contacts.manage");
    assertTrue(service.capabilities().canManageMemberProfiles());

    setScope("u-mgr", AuthorizationScopeType.TENANT, "t-org", "users.edit");
    assertTrue(service.capabilities().canManageMemberProfiles());

    // Null SecurityContext authentication fails closed on manage access
    setScopeWithoutAuth("u-plain", AuthorizationScopeType.TENANT, "t-org");
    when(directory.findActiveMember("t-org", "u-plain")).thenReturn(Optional.empty());
    assertFalse(service.capabilities().canManageMemberProfiles());

    // TENANT scope with PERSONAL tenantType disables organization directory
    when(directory.findTenant("t-tp"))
        .thenReturn(Optional.of(new TenantSummary("t-tp", "Solo", "PERSONAL", null, "u-solo")));
    setScope("u-solo", AuthorizationScopeType.TENANT, "t-tp", "ROLE_Administrator");
    ContactsCapabilitiesView soloCap = service.capabilities();
    assertFalse(soloCap.organizationDirectoryEnabled());
    assertTrue(soloCap.externalContactsEnabled());
    assertFalse(soloCap.sharedExternalContactsEnabled());
    assertFalse(soloCap.canManageMemberProfiles());
  }

  @Test
  void treeHandlesMultiLevelSubtreeCountsCyclesOrphansSearchAndPaging() {
    setScope("u-viewer", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));

    // Empty org list returns empty page with clamped page/size
    when(directory.listEnabledOrganizations("t-org")).thenReturn(List.of());
    PagedResult<ContactOrgNodeView> empty = service.tree(null, null, -2, 0);
    assertEquals(0, empty.page());
    assertEquals(50, empty.size());
    assertEquals(0L, empty.totalElements());
    assertFalse(empty.hasNext());

    // Hierarchy with root, 2 children, grandchild, orphan parent, and a 2-node cycle
    List<OrganizationNode> orgs =
        List.of(
            new OrganizationNode("org-hq", "集团总部", "HQ", null, "COMPANY", "总部机关", 1, "u-hidden-leader", 2L),
            new OrganizationNode("org-rd", "研发中心", "RD", "org-hq", "DEPT", "技术研发", 2, "u-missing-leader", 3L),
            new OrganizationNode("org-be", "后端组", "RD-BE", "org-rd", "TEAM", "Java服务", 3, "u-viewer", 5L),
            new OrganizationNode("org-fe", "前端组", "RD-FE", "org-rd", "TEAM", "React界面", 4, null, 4L),
            new OrganizationNode("org-orphan", "独立事业部", "IND", "org-disabled-parent", "DEPT", "孤立节点", 5, null, 1L),
            new OrganizationNode("org-cyc-a", "循环A", "CYC-A", "org-cyc-b", "DEPT", null, 6, null, 2L),
            new OrganizationNode("org-cyc-b", "循环B", "CYC-B", "org-cyc-a", "DEPT", null, 7, null, 3L));
    when(directory.listEnabledOrganizations("t-org")).thenReturn(orgs);
    when(directory.listActiveMembers("t-org"))
        .thenReturn(
            List.of(
                member("u-hidden-leader", null, null, "secret@acme.com", "13800001111", "org-hq", "集团总部"),
                member("u-viewer", null, null, "viewer@acme.com", "13800002222", "org-be", "后端组")));

    ContactMemberProfileEntity hiddenLeaderProfile =
        profile("t-org", "u-hidden-leader", null, null, FieldVisibility.HIDDEN, FieldVisibility.HIDDEN);
    ContactMemberProfileEntity viewerProfile =
        profile("t-org", "u-viewer", null, null, FieldVisibility.HIDDEN, FieldVisibility.HIDDEN);
    when(repository.findProfilesByTenant("t-org"))
        .thenReturn(List.of(hiddenLeaderProfile, viewerProfile));

    // Root query returns HQ and orphan node (cycle nodes have existing parents so they are not roots)
    PagedResult<ContactOrgNodeView> rootPage0 = service.tree(null, null, 0, 1);
    assertEquals(2L, rootPage0.totalElements());
    assertEquals(2, rootPage0.totalPages());
    assertTrue(rootPage0.hasNext());
    ContactOrgNodeView hq = rootPage0.content().get(0);
    assertEquals("org-hq", hq.id());
    assertEquals(2L, hq.directMemberCount());
    assertEquals(14L, hq.totalMemberCount()); // 2 + 3 + 5 + 4
    assertTrue(hq.hasChildren());
    // Hidden-email leader with no explicit name/nickname must NOT leak email
    assertEquals("成员", hq.leaderName());

    PagedResult<ContactOrgNodeView> rootPage1 = service.tree(null, null, 1, 1);
    assertEquals(1, rootPage1.content().size());
    assertEquals("org-orphan", rootPage1.content().get(0).id());
    assertFalse(rootPage1.hasNext());

    // Parent browsing returns direct children only; self-leader sees own hidden email as fallback name
    PagedResult<ContactOrgNodeView> rdChildren = service.tree("org-rd", null, 0, 50);
    assertEquals(2L, rdChildren.totalElements());
    assertEquals("viewer@acme.com", rdChildren.content().get(0).leaderName());
    assertFalse(rdChildren.content().get(0).hasChildren());

    // Unknown parentId returns empty page
    PagedResult<ContactOrgNodeView> unknownParent = service.tree("org-unknown", null, 0, 50);
    assertEquals(0L, unknownParent.totalElements());

    // Keyword matches code, name, or description case-insensitively regardless of parentId
    PagedResult<ContactOrgNodeView> byCode = service.tree("org-unknown", "rd-fe", 0, 50);
    assertEquals(1L, byCode.totalElements());
    assertEquals("org-fe", byCode.content().get(0).id());

    PagedResult<ContactOrgNodeView> byDesc = service.tree(null, "java服务", 0, 50);
    assertEquals(1L, byDesc.totalElements());
    assertEquals("org-be", byDesc.content().get(0).id());
  }

  @Test
  void membersSupportSubOrgFilterFavoritesWorkOverridesSortingPagingAndSelfSearch() {
    setScope("u-self", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));
    when(directory.listEnabledOrganizations("t-org"))
        .thenReturn(
            List.of(
                new OrganizationNode("org-rd", "研发中心", "RD", null, "DEPT", null, 1, "u-zoe", 2L),
                new OrganizationNode("org-be", "后端组", "BE", "org-rd", "TEAM", null, 2, "u-self", 1L),
                new OrganizationNode("org-sales", "销售部", "SALES", null, "DEPT", null, 3, null, 1L)));

    MemberSnapshot zoe = member("u-zoe", "Zoe", "zz", "zoe@acme.com", "13800001111", "org-rd", "研发中心");
    MemberSnapshot self = member("u-self", "Aaron", "a-nick", "self@acme.com", "13800002222", "org-be", "后端组");
    MemberSnapshot sales = member("u-sales", "Bella", null, "bella@acme.com", "13800003333", "org-sales", "销售部");
    MemberSnapshot unassigned = member("u-none", "Charlie", null, "c@acme.com", "13800004444", null, null);
    when(directory.listActiveMembers("t-org")).thenReturn(List.of(sales, self, zoe, unassigned));

    ContactMemberProfileEntity selfProf =
        profile("t-org", "u-self", "首席架构师", "EMP-007", FieldVisibility.HIDDEN, FieldVisibility.MASKED);
    selfProf.setWorkPhone("010-66668888");
    selfProf.setWorkEmail("work.self@acme.com");
    selfProf.setWorkLocation("深圳南山");
    when(repository.findProfilesByTenant("t-org")).thenReturn(List.of(selfProf));

    ContactFavoriteEntity memberFav = new ContactFavoriteEntity();
    memberFav.setTargetType("MEMBER");
    memberFav.setTargetId("u-self");
    ContactFavoriteEntity externalFav = new ContactFavoriteEntity();
    externalFav.setTargetType("EXTERNAL");
    externalFav.setTargetId("u-zoe"); // Same id as a member, but targetType is EXTERNAL
    when(repository.findFavorites("TENANT:t-org", "u-self")).thenReturn(List.of(memberFav, externalFav));

    // includeSubOrgs=true includes org-rd + org-be, excluding sales and unassigned; org-rd leader Zoe sorts first
    PagedResult<ContactMemberView> withSubs = service.members("org-rd", true, null, false, 0, 50);
    assertEquals(2L, withSubs.totalElements());
    assertEquals("u-zoe", withSubs.content().get(0).userId());
    assertTrue(withSubs.content().get(0).departmentLeader());
    assertFalse(withSubs.content().get(0).favorite());
    assertEquals("u-self", withSubs.content().get(1).userId());
    assertTrue(withSubs.content().get(1).self());
    assertTrue(withSubs.content().get(1).favorite());
    // Work phone/email overrides account fallback and self bypasses HIDDEN/MASKED
    assertEquals("010-66668888", withSubs.content().get(1).phone());
    assertTrue(withSubs.content().get(1).phoneVisible());
    assertEquals("work.self@acme.com", withSubs.content().get(1).email());
    assertTrue(withSubs.content().get(1).emailVisible());

    // includeSubOrgs=false returns ONLY direct members of org-rd
    PagedResult<ContactMemberView> directOnly = service.members("org-rd", false, null, false, 0, 50);
    assertEquals(1L, directOnly.totalElements());
    assertEquals("u-zoe", directOnly.content().get(0).userId());

    // favoritesOnly filters strictly by MEMBER favorites (ignoring EXTERNAL favorite for u-zoe)
    PagedResult<ContactMemberView> favOnly = service.members(null, true, null, true, 0, 50);
    assertEquals(1L, favOnly.totalElements());
    assertEquals("u-self", favOnly.content().get(0).userId());

    // Self CAN search their own hidden work phone and masked work email, plus profile metadata
    assertEquals(1L, service.members(null, true, "66668888", false, 0, 50).totalElements());
    assertEquals(1L, service.members(null, true, "work.self", false, 0, 50).totalElements());
    assertEquals(1L, service.members(null, true, "emp-007", false, 0, 50).totalElements());
    assertEquals(1L, service.members(null, true, "深圳南山", false, 0, 50).totalElements());
    assertEquals(1L, service.members(null, true, "a-nick", false, 0, 50).totalElements());

    // Oversized page size clamps to 500 and paging slices deterministically
    PagedResult<ContactMemberView> page1 = service.members(null, true, null, false, 1, 2);
    assertEquals(4L, page1.totalElements());
    assertEquals(2, page1.totalPages());
    assertEquals(2, page1.content().size());
    assertFalse(page1.hasNext());
    assertEquals(500, service.members(null, true, null, false, 0, 9999).size());
  }

  @Test
  void memberDetailBuildsAncestryPathLeaderPrivacyAndEditPermission() {
    setScope("u-viewer", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));

    // Invalid userId throws 400
    ContactsException blankId =
        assertThrows(ContactsException.class, () -> service.memberDetail("   "));
    assertEquals(400, blankId.httpStatus());
    assertEquals("CONTACTS_INVALID_USER", blankId.code());

    ContactsException longId =
        assertThrows(ContactsException.class, () -> service.memberDetail("u".repeat(65)));
    assertEquals(400, longId.httpStatus());

    // Missing member throws 404
    when(directory.findActiveMember("t-org", "u-absent")).thenReturn(Optional.empty());
    ContactsException notFound =
        assertThrows(ContactsException.class, () -> service.memberDetail("u-absent"));
    assertEquals(404, notFound.httpStatus());
    assertEquals("CONTACTS_MEMBER_NOT_FOUND", notFound.code());

    // Deep ancestry path + distinct leader with MASKED email and no explicit name
    when(directory.listEnabledOrganizations("t-org"))
        .thenReturn(
            List.of(
                new OrganizationNode("org-hq", "总部", "HQ", null, "COMPANY", null, 1, null, 1L),
                new OrganizationNode("org-rd", "研发中心", "RD", "org-hq", "DEPT", null, 2, null, 1L),
                new OrganizationNode("org-be", "后端组", "BE", "org-rd", "TEAM", null, 3, "u-lead", 2L)));
    MemberSnapshot target =
        member("u-dev", "Dev Li", "dli", "dev@acme.com", "13811112222", "org-be", "后端组");
    MemberSnapshot leader =
        member("u-lead", null, null, "lead@acme.com", "13833334444", "org-be", "后端组");
    when(directory.findActiveMember("t-org", "u-dev")).thenReturn(Optional.of(target));
    when(directory.findActiveMember("t-org", "u-lead")).thenReturn(Optional.of(leader));
    when(repository.findProfile("t-org", "u-dev")).thenReturn(Optional.empty());
    when(repository.findProfile("t-org", "u-lead"))
        .thenReturn(Optional.of(profile("t-org", "u-lead", null, null, FieldVisibility.HIDDEN, FieldVisibility.MASKED)));
    when(repository.findFavorite("TENANT:t-org", "u-viewer", "MEMBER", "u-dev"))
        .thenReturn(Optional.of(new ContactFavoriteEntity()));

    ContactMemberDetailView detail = service.memberDetail("u-dev");
    assertEquals(
        List.of(
            new OrgPathItem("org-hq", "总部"),
            new OrgPathItem("org-rd", "研发中心"),
            new OrgPathItem("org-be", "后端组")),
        detail.orgPath());
    assertFalse(detail.departmentLeader());
    assertEquals("u-lead", detail.departmentLeaderId());
    assertEquals("l***@acme.com", detail.departmentLeaderName());
    assertTrue(detail.favorite());
    assertFalse(detail.canEditProfile());
    assertFalse(detail.self());

    // Viewing the leader themselves reuses displayName without a second lookup
    when(repository.findFavorite("TENANT:t-org", "u-viewer", "MEMBER", "u-lead"))
        .thenReturn(Optional.empty());
    ContactMemberDetailView leaderDetail = service.memberDetail("u-lead");
    assertTrue(leaderDetail.departmentLeader());
    assertEquals("l***@acme.com", leaderDetail.departmentLeaderName());

    // Manager sees canEditProfile = true
    setScope("u-mgr", AuthorizationScopeType.TENANT, "t-org", "contacts.manage");
    when(repository.findFavorite("TENANT:t-org", "u-mgr", "MEMBER", "u-dev"))
        .thenReturn(Optional.empty());
    assertTrue(service.memberDetail("u-dev").canEditProfile());
  }

  @Test
  void myProfileAndUpdateMyProfileEnforceScopeValidationAndCodePointLimits() {
    // Personal workspace rejects myProfile and updateMyProfile
    setScope("u-1", AuthorizationScopeType.PERSONAL, "t-p", "ROLE_User");
    when(directory.findTenant("t-p"))
        .thenReturn(Optional.of(new TenantSummary("t-p", "Personal", "PERSONAL", null, "u-1")));

    ContactsException getErr = assertThrows(ContactsException.class, () -> service.myProfile());
    assertEquals(403, getErr.httpStatus());
    assertEquals("CONTACTS_ORG_DIRECTORY_UNAVAILABLE", getErr.code());

    ContactsException nullCmd =
        assertThrows(ContactsException.class, () -> service.updateMyProfile(null));
    assertEquals(400, nullCmd.httpStatus());
    assertEquals("CONTACTS_INVALID_PROFILE", nullCmd.code());

    ContactsException putErr =
        assertThrows(
            ContactsException.class,
            () ->
                service.updateMyProfile(
                    new ContactProfileUpdateCommand("Eng", null, null, null, null, null, null)));
    assertEquals(403, putErr.httpStatus());

    // Organization workspace
    setScope("u-1", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));

    // Missing active member returns 404
    when(directory.findActiveMember("t-org", "u-1")).thenReturn(Optional.empty());
    assertEquals(404, assertThrows(ContactsException.class, () -> service.myProfile()).httpStatus());
    assertEquals(
        404,
        assertThrows(
                ContactsException.class,
                () ->
                    service.updateMyProfile(
                        new ContactProfileUpdateCommand(null, null, null, null, null, null, null)))
            .httpStatus());

    MemberSnapshot me = member("u-1", "Alice", "ali", "alice@acme.com", "13800001111", "org-1", "研发部");
    when(directory.findActiveMember("t-org", "u-1")).thenReturn(Optional.of(me));
    when(repository.findProfile("t-org", "u-1")).thenReturn(Optional.empty());

    // Initial myProfile defaults to VISIBLE
    ContactMyProfileView initial = service.myProfile();
    assertEquals("Alice", initial.name());
    assertEquals("13800001111", initial.accountPhone());
    assertEquals("alice@acme.com", initial.accountEmail());
    assertEquals(FieldVisibility.VISIBLE, initial.phoneVisibility());
    assertEquals(FieldVisibility.VISIBLE, initial.emailVisibility());

    // Invalid email format rejected
    ContactsException badEmail =
        assertThrows(
            ContactsException.class,
            () ->
                service.updateMyProfile(
                    new ContactProfileUpdateCommand(
                        "工程师", "E1", "010-1234", "invalid-email", "北京", null, null)));
    assertEquals(400, badEmail.httpStatus());
    assertEquals("CONTACTS_INVALID_EMAIL", badEmail.code());

    // Field length limits enforced by Unicode code points
    assertEquals(
        "CONTACTS_INVALID_JOB_TITLE",
        assertThrows(
                ContactsException.class,
                () ->
                    service.updateMyProfile(
                        new ContactProfileUpdateCommand(
                            "A".repeat(121), null, null, null, null, null, null)))
            .code());
    assertEquals(
        "CONTACTS_INVALID_EMPLOYEE_NO",
        assertThrows(
                ContactsException.class,
                () ->
                    service.updateMyProfile(
                        new ContactProfileUpdateCommand(
                            null, "E".repeat(65), null, null, null, null, null)))
            .code());
    assertEquals(
        "CONTACTS_INVALID_PHONE",
        assertThrows(
                ContactsException.class,
                () ->
                    service.updateMyProfile(
                        new ContactProfileUpdateCommand(
                            null, null, "1".repeat(41), null, null, null, null)))
            .code());
    assertEquals(
        "CONTACTS_INVALID_LOCATION",
        assertThrows(
                ContactsException.class,
                () ->
                    service.updateMyProfile(
                        new ContactProfileUpdateCommand(
                            null, null, null, null, "L".repeat(161), null, null)))
            .code());

    // 40 emoji characters (80 UTF-16 chars, 40 Unicode code points) MUST pass phone limit of 40
    when(repository.saveProfile(any())).thenAnswer(inv -> inv.getArgument(0));
    String fortyCodePoints = "😀".repeat(40);
    ContactMyProfileView updated =
        service.updateMyProfile(
            new ContactProfileUpdateCommand(
                " 资深研发 ",
                " E008 ",
                fortyCodePoints,
                " alice.work@acme.com ",
                " 上海张江 ",
                FieldVisibility.HIDDEN,
                FieldVisibility.MASKED));

    assertEquals("资深研发", updated.jobTitle());
    assertEquals("E008", updated.employeeNo());
    assertEquals(fortyCodePoints, updated.workPhone());
    assertEquals("alice.work@acme.com", updated.workEmail());
    assertEquals("上海张江", updated.workLocation());
    assertEquals(FieldVisibility.HIDDEN, updated.phoneVisibility());
    assertEquals(FieldVisibility.MASKED, updated.emailVisibility());

    ArgumentCaptor<ContactMemberProfileEntity> savedCaptor =
        ArgumentCaptor.forClass(ContactMemberProfileEntity.class);
    verify(repository).saveProfile(savedCaptor.capture());
    assertNotNull(savedCaptor.getValue().getId());
    assertEquals(FIXED_NOW, savedCaptor.getValue().getCreatedAt());
    assertEquals(FIXED_NOW, savedCaptor.getValue().getUpdatedAt());
    assertEquals("u-1", savedCaptor.getValue().getCreatedBy());
  }

  @Test
  void updateMemberProfileAndVisibilityEnforceSelfVsAdminAuthorizationBoundaries() {
    setScope("u-user", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));

    // Null commands rejected with 400
    assertEquals(
        "CONTACTS_INVALID_PROFILE",
        assertThrows(ContactsException.class, () -> service.updateMemberProfile("u-bob", null))
            .code());
    assertEquals(
        "CONTACTS_INVALID_VISIBILITY",
        assertThrows(ContactsException.class, () -> service.updateMemberVisibility("u-bob", null))
            .code());
    assertEquals(
        "CONTACTS_INVALID_VISIBILITY",
        assertThrows(
                ContactsException.class,
                () ->
                    service.updateMemberVisibility(
                        "u-bob", new ContactMemberVisibilityCommand(null, null)))
            .code());

    // Ordinary non-self user rejected with AccessDeniedException
    assertThrows(
        AccessDeniedException.class,
        () ->
            service.updateMemberProfile(
                "u-bob",
                new ContactProfileUpdateCommand("经理", null, null, null, null, null, null)));
    assertThrows(
        AccessDeniedException.class,
        () ->
            service.updateMemberVisibility(
                "u-bob", new ContactMemberVisibilityCommand(FieldVisibility.HIDDEN, null)));
    verify(repository, never()).saveProfile(any());

    // Self updating via updateMemberProfile CAN change own visibility
    MemberSnapshot selfSnap =
        member("u-user", "User", null, "user@acme.com", "13800001111", "org-1", "研发部");
    when(directory.findActiveMember("t-org", "u-user")).thenReturn(Optional.of(selfSnap));
    when(directory.listEnabledOrganizations("t-org")).thenReturn(List.of());
    when(repository.findProfile("t-org", "u-user")).thenReturn(Optional.empty());
    when(repository.saveProfile(any())).thenAnswer(inv -> inv.getArgument(0));
    when(repository.findFavorite("TENANT:t-org", "u-user", "MEMBER", "u-user"))
        .thenReturn(Optional.empty());

    ContactMemberDetailView selfUpdated =
        service.updateMemberProfile(
            "u-user",
            new ContactProfileUpdateCommand(
                "前端工程师",
                "E11",
                null,
                null,
                "杭州",
                FieldVisibility.MASKED,
                FieldVisibility.HIDDEN));
    assertEquals(FieldVisibility.MASKED, selfUpdated.phoneVisibility());
    assertEquals(FieldVisibility.HIDDEN, selfUpdated.emailVisibility());

    // Partial visibility update by owner preserves unspecified email visibility
    ContactMemberProfileEntity existing =
        profile("t-org", "u-user", "前端工程师", "E11", FieldVisibility.MASKED, FieldVisibility.HIDDEN);
    when(repository.findProfile("t-org", "u-user")).thenReturn(Optional.of(existing));
    setScope("u-owner", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(repository.findFavorite("TENANT:t-org", "u-owner", "MEMBER", "u-user"))
        .thenReturn(Optional.empty());

    ContactMemberDetailView visUpdated =
        service.updateMemberVisibility(
            "u-user", new ContactMemberVisibilityCommand(FieldVisibility.VISIBLE, null));
    assertEquals(FieldVisibility.VISIBLE, visUpdated.phoneVisibility());
    assertEquals(FieldVisibility.HIDDEN, visUpdated.emailVisibility());
    assertEquals("13800001111", visUpdated.phone());
    assertNull(visUpdated.email());
  }

  @Test
  void queryMembersPageSupportsCollectionFilteringSortingPagingAndPreventsPrivacyInference() {
    setScope("u-viewer", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));
    when(directory.listEnabledOrganizations("t-org"))
        .thenReturn(
            List.of(
                new OrganizationNode("org-rd", "研发部", "RD", null, "DEPT", null, 1, "u-bob", 2L),
                new OrganizationNode("org-fe", "前端组", "FE", "org-rd", "TEAM", null, 2, null, 1L)));
    when(directory.listActiveMembers("t-org"))
        .thenReturn(
            List.of(
                member("u-viewer", "Alice Viewer", null, "viewer@acme.com", "13911112222", "org-fe", "前端组"),
                member("u-bob", "Bob Chen", null, "bob.secret@acme.com", "13899998888", "org-rd", "研发部"),
                member("u-carol", "Carol Lin", null, "carol@acme.com", "13755556666", "org-rd", "研发部")));

    ContactMemberProfileEntity bobProfile =
        profile("t-org", "u-bob", "技术总监", "E002", FieldVisibility.HIDDEN, FieldVisibility.MASKED);
    ContactMemberProfileEntity carolProfile =
        profile("t-org", "u-carol", "产品经理", "E003", FieldVisibility.VISIBLE, FieldVisibility.VISIBLE);
    ContactMemberProfileEntity viewerProfile =
        profile("t-org", "u-viewer", "前端工程师", "E001", FieldVisibility.HIDDEN, FieldVisibility.MASKED);
    when(repository.findProfilesByTenant("t-org"))
        .thenReturn(List.of(bobProfile, carolProfile, viewerProfile));

    ContactFavoriteEntity favCarol = new ContactFavoriteEntity();
    favCarol.setTargetType("MEMBER");
    favCarol.setTargetId("u-carol");
    when(repository.findFavorites("TENANT:t-org", "u-viewer")).thenReturn(List.of(favCarol));

    // Default ordering puts selected org leader (Bob) first and strips orgId/includeSubOrgs from filters
    Page<ContactMemberView> defaultPage =
        service.queryMembersPage(
            "org-rd",
            true,
            Map.of("orgId", "org-rd", "includeSubOrgs", "true"),
            PageRequest.of(0, 50));
    assertEquals(3L, defaultPage.getTotalElements());
    assertEquals("u-bob", defaultPage.getContent().get(0).userId());
    assertNull(defaultPage.getContent().get(0).phone());
    assertEquals("b***@acme.com", defaultPage.getContent().get(0).email());

    // Strict anti-inference: hidden phone & masked email (both raw and masked fragments) cannot match
    assertEquals(
        0L,
        service
            .queryMembersPage(null, true, Map.of("phone", "like:13899998888"), PageRequest.of(0, 50))
            .getTotalElements());
    assertEquals(
        0L,
        service
            .queryMembersPage(null, true, Map.of("email", "like:bob.secret"), PageRequest.of(0, 50))
            .getTotalElements());
    assertEquals(
        0L,
        service
            .queryMembersPage(null, true, Map.of("email", "like:b***"), PageRequest.of(0, 50))
            .getTotalElements());

    // Visible fields and self-owned hidden/masked fields ARE queryable
    Page<ContactMemberView> visiblePhone =
        service.queryMembersPage(null, true, Map.of("phone", "like:1375555"), PageRequest.of(0, 50));
    assertEquals(1L, visiblePhone.getTotalElements());
    assertEquals("u-carol", visiblePhone.getContent().get(0).userId());

    Page<ContactMemberView> selfPhone =
        service.queryMembersPage(null, true, Map.of("phone", "like:1391111"), PageRequest.of(0, 50));
    assertEquals(1L, selfPhone.getTotalElements());
    assertEquals("u-viewer", selfPhone.getContent().get(0).userId());

    // Boolean favorite filter & explicit sorting + pagination
    Page<ContactMemberView> favoriteOnly =
        service.queryMembersPage(null, true, Map.of("favorite", "equals:true"), PageRequest.of(0, 50));
    assertEquals(1L, favoriteOnly.getTotalElements());
    assertEquals("u-carol", favoriteOnly.getContent().get(0).userId());

    Page<ContactMemberView> sortedDesc =
        service.queryMembersPage(
            null, true, Map.of(), PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "name")));
    assertEquals(3L, sortedDesc.getTotalElements());
    assertEquals(2, sortedDesc.getContent().size());
    assertEquals("Carol Lin", sortedDesc.getContent().get(0).name());
    assertEquals("Bob Chen", sortedDesc.getContent().get(1).name());

    // Undeclared filter field throws InvalidQueryException before loading data
    assertThrows(
        InvalidQueryException.class,
        () ->
            service.queryMembersPage(
                null, true, Map.of("avatarUrl", "like:http"), PageRequest.of(0, 50)));

    // Null pageable & null filters default cleanly; mixed partial privacy rows preserve only visible field
    ContactMemberProfileEntity phoneOnlyProfile =
        profile("t-org", "u-bob", "技术总监", "E002", FieldVisibility.VISIBLE, FieldVisibility.HIDDEN);
    ContactMemberProfileEntity emailOnlyProfile =
        profile("t-org", "u-carol", "产品经理", "E003", FieldVisibility.HIDDEN, FieldVisibility.VISIBLE);
    when(repository.findProfilesByTenant("t-org"))
        .thenReturn(List.of(phoneOnlyProfile, emailOnlyProfile, viewerProfile));

    Page<ContactMemberView> nullParamsPage = service.queryMembersPage(null, true, null, null);
    assertEquals(3L, nullParamsPage.getTotalElements());
    assertEquals(50, nullParamsPage.getSize());
    assertEquals(
        1L,
        service
            .queryMembersPage(null, true, Map.of("phone", "like:1389999"), null)
            .getTotalElements());
    assertEquals(
        1L,
        service
            .queryMembersPage(null, true, Map.of("email", "like:carol@acme"), null)
            .getTotalElements());
  }

  @Test
  void supportHelpersPartialUpdatesAndDirectoryEdgeCasesCoverAllBranches() {
    // ContactsServiceSupport.currentActor rejects missing userId or scopeType
    AuthorizationContext noUserCtx = mock(AuthorizationContext.class);
    when(noUserCtx.getUserId()).thenReturn(null);
    when(noUserCtx.getScopeType()).thenReturn(AuthorizationScopeType.TENANT);
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(noUserCtx);
    assertThrows(AccessDeniedException.class, ContactsServiceSupport::currentActor);

    AuthorizationContext noScopeCtx = mock(AuthorizationContext.class);
    when(noScopeCtx.getUserId()).thenReturn("u-1");
    when(noScopeCtx.getScopeType()).thenReturn(null);
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(noScopeCtx);
    assertThrows(AccessDeniedException.class, ContactsServiceSupport::currentActor);

    // isOrganizationTenant handles null tenant
    ContactsServiceSupport.ActorScope tenantActor =
        new ContactsServiceSupport.ActorScope("u-1", AuthorizationScopeType.TENANT, "t-org", "TENANT:t-org");
    assertFalse(ContactsServiceSupport.isOrganizationTenant(tenantActor, null));

    // hasMemberProfileManageAccess covers ctx null, tenant null, ctx.isTenantManager, ctx.hasResource,
    // null authentication authorities, and users.member.edit authority
    final TenantSummary orgTenant =
        new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner");

    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(null);
    org.springframework.security.core.Authentication nullAuthz =
        mock(org.springframework.security.core.Authentication.class);
    when(nullAuthz.getAuthorities()).thenReturn(null);
    SecurityContextHolder.getContext().setAuthentication(nullAuthz);
    assertFalse(ContactsServiceSupport.hasMemberProfileManageAccess(tenantActor, null));

    AuthorizationContext resContactsCtx = mock(AuthorizationContext.class);
    when(resContactsCtx.hasResource("contacts.manage")).thenReturn(true);
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(resContactsCtx);
    assertTrue(ContactsServiceSupport.hasMemberProfileManageAccess(tenantActor, null));

    AuthorizationContext resMemberEditCtx = mock(AuthorizationContext.class);
    when(resMemberEditCtx.hasResource("contacts.manage")).thenReturn(false);
    when(resMemberEditCtx.hasResource("users.member.edit")).thenReturn(true);
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(resMemberEditCtx);
    assertTrue(ContactsServiceSupport.hasMemberProfileManageAccess(tenantActor, orgTenant));

    AuthorizationContext tenantMgrCtx = mock(AuthorizationContext.class);
    when(tenantMgrCtx.getScopeType()).thenReturn(AuthorizationScopeType.TENANT);
    when(tenantMgrCtx.getIsAdministrator()).thenReturn(Boolean.TRUE);
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(tenantMgrCtx);
    assertTrue(ContactsServiceSupport.hasMemberProfileManageAccess(tenantActor, orgTenant));

    setScope("u-1", AuthorizationScopeType.TENANT, "t-org", "users.member.edit");
    assertTrue(ContactsServiceSupport.hasMemberProfileManageAccess(tenantActor, orgTenant));

    // parseExternalScope, trimMax, joinNonBlank edge cases
    assertEquals(
        org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactScope.PERSONAL,
        ContactsServiceSupport.parseExternalScope(null));
    assertEquals(
        org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactScope.PERSONAL,
        ContactsServiceSupport.parseExternalScope("   "));
    assertEquals("abcd", ContactsServiceSupport.trimMax("  abcdef  ", 4));
    assertEquals("ab", ContactsServiceSupport.trimMax("ab", 4));
    assertNull(ContactsServiceSupport.trimMax("   ", 4));
    assertEquals("A", ContactsServiceSupport.joinNonBlank(" · ", "A", "   "));
    assertEquals("B", ContactsServiceSupport.joinNonBlank(" · ", null, "B"));
    assertNull(ContactsServiceSupport.joinNonBlank(" · ", "  ", null));

    // Tree search by org name, member search by displayName / orgName / jobTitle,
    // memberDetail for self, unassigned org, missing leader, and cyclic org path
    setScope("u-self", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org")).thenReturn(Optional.of(orgTenant));
    when(directory.listEnabledOrganizations("t-org"))
        .thenReturn(
            List.of(
                new OrganizationNode("org-a", "产品中心", "PROD", "org-b", "DEPT", null, 1, "u-ghost", 1L),
                new OrganizationNode("org-b", "循环上级", "CYC", "org-a", "DEPT", null, 2, null, 1L),
                new OrganizationNode("org-c", "孤立部门", "ISO", "org-missing", "DEPT", null, 3, null, 1L)));

    MemberSnapshot self =
        member("u-self", "张小明", null, "zxm@acme.com", "13800001111", "org-a", "产品中心");
    MemberSnapshot noOrg =
        member("u-noorg", "王无部门", null, "noorg@acme.com", "13800002222", null, null);
    when(directory.listActiveMembers("t-org")).thenReturn(List.of(self, noOrg));
    ContactMemberProfileEntity selfProf =
        profile("t-org", "u-self", "产品架构师", "E099", FieldVisibility.VISIBLE, FieldVisibility.VISIBLE);
    when(repository.findProfilesByTenant("t-org")).thenReturn(List.of(selfProf));
    when(repository.findFavorites("TENANT:t-org", "u-self")).thenReturn(List.of());

    // Tree keyword match on org name
    assertEquals(1L, service.tree(null, "产品中心", 0, 50).totalElements());
    // Member keyword match on displayName, orgName, jobTitle
    assertEquals(1L, service.members(null, true, "张小明", false, 0, 50).totalElements());
    assertEquals(1L, service.members(null, true, "产品中心", false, 0, 50).totalElements());
    assertEquals(1L, service.members(null, true, "产品架构师", false, 0, 50).totalElements());

    // memberDetail: self (canEditProfile = true), cyclic org ancestry, missing leader snapshot
    when(directory.findActiveMember("t-org", "u-self")).thenReturn(Optional.of(self));
    when(directory.findActiveMember("t-org", "u-ghost")).thenReturn(Optional.empty());
    when(repository.findProfile("t-org", "u-self")).thenReturn(Optional.of(selfProf));
    when(repository.findFavorite("TENANT:t-org", "u-self", "MEMBER", "u-self"))
        .thenReturn(Optional.empty());
    ContactMemberDetailView selfDetail = service.memberDetail("u-self");
    assertTrue(selfDetail.self());
    assertTrue(selfDetail.canEditProfile());
    assertNull(selfDetail.departmentLeaderName());
    assertEquals(2, selfDetail.orgPath().size());

    // memberDetail: member with null orgId -> empty orgPath
    when(directory.findActiveMember("t-org", "u-noorg")).thenReturn(Optional.of(noOrg));
    when(repository.findProfile("t-org", "u-noorg")).thenReturn(Optional.empty());
    when(repository.findFavorite("TENANT:t-org", "u-self", "MEMBER", "u-noorg"))
        .thenReturn(Optional.empty());
    ContactMemberDetailView noOrgDetail = service.memberDetail("u-noorg");
    assertTrue(noOrgDetail.orgPath().isEmpty());

    // memberDetail: org with dangling missing parent id breaks safely in resolveOrgPath
    MemberSnapshot isoMember =
        member("u-iso", "孤立成员", null, "iso@acme.com", "13800003333", "org-c", "孤立部门");
    when(directory.findActiveMember("t-org", "u-iso")).thenReturn(Optional.of(isoMember));
    when(repository.findProfile("t-org", "u-iso")).thenReturn(Optional.empty());
    when(repository.findFavorite("TENANT:t-org", "u-self", "MEMBER", "u-iso"))
        .thenReturn(Optional.empty());
    assertEquals(1, service.memberDetail("u-iso").orgPath().size());

    // Partial updates with null phoneVisibility / emailVisibility preserve existing values
    when(repository.saveProfile(any())).thenAnswer(inv -> inv.getArgument(0));
    ContactMyProfileView myUpdated =
        service.updateMyProfile(
            new ContactProfileUpdateCommand("高级PM", "E100", null, null, "北京", null, null));
    assertEquals(FieldVisibility.VISIBLE, myUpdated.phoneVisibility());
    assertEquals(FieldVisibility.VISIBLE, myUpdated.emailVisibility());

    ContactMemberDetailView selfProfileUpdated =
        service.updateMemberProfile(
            "u-self",
            new ContactProfileUpdateCommand("总监", "E101", null, null, "北京", null, null));
    assertEquals(FieldVisibility.VISIBLE, selfProfileUpdated.phoneVisibility());
    assertEquals(FieldVisibility.VISIBLE, selfProfileUpdated.emailVisibility());

    // Self updating visibility with only emailVisibility (phoneVisibility == null)
    ContactMemberDetailView selfEmailVisUpdated =
        service.updateMemberVisibility(
            "u-self", new ContactMemberVisibilityCommand(null, FieldVisibility.MASKED));
    assertEquals(FieldVisibility.VISIBLE, selfEmailVisUpdated.phoneVisibility());
    assertEquals(FieldVisibility.MASKED, selfEmailVisUpdated.emailVisibility());
  }

  private void setScope(
      final String userId,
      final AuthorizationScopeType scopeType,
      final String tenantId,
      final String... authorities) {
    AuthorizationContext ctx = mock(AuthorizationContext.class);
    when(ctx.getUserId()).thenReturn(userId);
    when(ctx.getScopeType()).thenReturn(scopeType);
    when(ctx.getAttribute("X-Tenant-Id")).thenReturn(tenantId);
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken(userId, "n/a", authorities));
  }

  private void setScopeWithoutAuth(
      final String userId, final AuthorizationScopeType scopeType, final String tenantId) {
    AuthorizationContext ctx = mock(AuthorizationContext.class);
    when(ctx.getUserId()).thenReturn(userId);
    when(ctx.getScopeType()).thenReturn(scopeType);
    when(ctx.getAttribute("X-Tenant-Id")).thenReturn(tenantId);
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
    SecurityContextHolder.clearContext();
  }

  private static MemberSnapshot member(
      final String id,
      final String name,
      final String nickname,
      final String email,
      final String phone,
      final String orgId,
      final String orgName) {
    return new MemberSnapshot(id, name, nickname, null, email, phone, orgId, orgName, "INTERNAL");
  }

  private static ContactMemberProfileEntity profile(
      final String tenantId,
      final String userId,
      final String jobTitle,
      final String employeeNo,
      final FieldVisibility phoneVisibility,
      final FieldVisibility emailVisibility) {
    ContactMemberProfileEntity entity = new ContactMemberProfileEntity();
    entity.setId("prof-" + userId);
    entity.setTenantId(tenantId);
    entity.setUserId(userId);
    entity.setJobTitle(jobTitle);
    entity.setEmployeeNo(employeeNo);
    entity.setPhoneVisibility(phoneVisibility.name());
    entity.setEmailVisibility(emailVisibility.name());
    entity.setCreatedAt(FIXED_NOW);
    entity.setUpdatedAt(FIXED_NOW);
    return entity;
  }
}
