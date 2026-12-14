package org.simplepoint.plugin.contacts.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberDetailView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberVisibilityCommand;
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
import org.simplepoint.plugin.contacts.api.entity.ContactMemberProfileEntity;
import org.simplepoint.plugin.contacts.api.entity.ExternalContactEntity;
import org.simplepoint.plugin.contacts.repository.ContactsRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class ContactsServiceImplTest {

  private static final Instant FIXED_NOW = Instant.parse("2026-12-14T08:00:00Z");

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
  void capabilitiesDistinguishOrganizationPersonalAndPlatformScopes() {
    setScope("u-1", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));
    when(directory.findActiveMember("t-org", "u-1"))
        .thenReturn(Optional.of(member("u-1", "Alice", "alice@acme.com", "13800001111", "org-rd", "R&D")));

    ContactsCapabilitiesView orgCap = service.capabilities();
    assertTrue(orgCap.organizationDirectoryEnabled());
    assertTrue(orgCap.externalContactsEnabled());
    assertTrue(orgCap.sharedExternalContactsEnabled());
    assertTrue(orgCap.allowExportToDeviceContacts());
    assertFalse(orgCap.canManageMemberProfiles());
    assertEquals("org-rd", orgCap.currentUserOrgId());

    setScope("u-1", AuthorizationScopeType.PERSONAL, "t-personal", "ROLE_User");
    when(directory.findTenant("t-personal"))
        .thenReturn(Optional.of(new TenantSummary("t-personal", "Personal", "PERSONAL", null, "u-1")));

    ContactsCapabilitiesView personalCap = service.capabilities();
    assertFalse(personalCap.organizationDirectoryEnabled());
    assertTrue(personalCap.externalContactsEnabled());
    assertFalse(personalCap.sharedExternalContactsEnabled());
    assertTrue(personalCap.allowExportToDeviceContacts());

    setScope("u-1", AuthorizationScopeType.PLATFORM, null, "ROLE_Administrator");
    ContactsCapabilitiesView platformCap = service.capabilities();
    assertFalse(platformCap.organizationDirectoryEnabled());
    assertFalse(platformCap.externalContactsEnabled());
  }

  @Test
  void memberSearchStrictlyPreventsInferenceOfMaskedAndHiddenFields() {
    setScope("u-viewer", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));
    when(directory.listEnabledOrganizations("t-org"))
        .thenReturn(List.of(new OrganizationNode("org-1", "研发部", "RD", null, "DEPT", null, 1, "u-bob", 2)));
    when(directory.listActiveMembers("t-org"))
        .thenReturn(
            List.of(
                member("u-viewer", "Viewer", "viewer@acme.com", "13911112222", "org-1", "研发部"),
                member("u-bob", "Bob Chen", "bob.secret@acme.com", "13899998888", "org-1", "研发部"),
                member("u-carol", "Carol Lin", "carol@acme.com", "13755556666", "org-1", "研发部")));

    ContactMemberProfileEntity bobProfile = profile("t-org", "u-bob", "技术总监", "E002", FieldVisibility.HIDDEN, FieldVisibility.MASKED);
    ContactMemberProfileEntity carolProfile = profile("t-org", "u-carol", "产品经理", "E003", FieldVisibility.VISIBLE, FieldVisibility.VISIBLE);
    when(repository.findProfilesByTenant("t-org")).thenReturn(List.of(bobProfile, carolProfile));
    when(repository.findFavorites("TENANT:t-org", "u-viewer")).thenReturn(List.of());

    // Hidden phone must NOT be searchable by another user
    PagedResult<ContactMemberView> hiddenPhoneSearch =
        service.members(null, true, "13899998888", false, 0, 50);
    assertEquals(0, hiddenPhoneSearch.totalElements());

    // Masked email must NOT be searchable by another user
    PagedResult<ContactMemberView> maskedEmailSearch =
        service.members(null, true, "bob.secret", false, 0, 50);
    assertEquals(0, maskedEmailSearch.totalElements());

    // Visible phone IS searchable
    PagedResult<ContactMemberView> visiblePhoneSearch =
        service.members(null, true, "13755556666", false, 0, 50);
    assertEquals(1, visiblePhoneSearch.totalElements());
    assertEquals("u-carol", visiblePhoneSearch.content().get(0).userId());

    // Listing all returns Bob with hidden phone=null, masked email=b***@acme.com, and flags false
    PagedResult<ContactMemberView> all = service.members("org-1", true, null, false, 0, 50);
    assertEquals(3, all.totalElements());
    ContactMemberView bobView = all.content().get(0); // department leader sorts first
    assertEquals("u-bob", bobView.userId());
    assertTrue(bobView.departmentLeader());
    assertNull(bobView.phone());
    assertFalse(bobView.phoneVisible());
    assertEquals("b***@acme.com", bobView.email());
    assertFalse(bobView.emailVisible());
  }

  @Test
  void treeComputesSubtreeCountsAndLeaderNames() {
    setScope("u-1", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));
    when(directory.listEnabledOrganizations("t-org"))
        .thenReturn(
            List.of(
                new OrganizationNode("org-root", "总部", "HQ", null, "COMPANY", null, 1, "u-1", 1),
                new OrganizationNode("org-sub", "研发中心", "RD", "org-root", "DEPT", null, 2, null, 3)));
    when(directory.listActiveMembers("t-org"))
        .thenReturn(List.of(member("u-1", "张总", "ceo@acme.com", "13800000001", "org-root", "总部")));
    when(repository.findProfilesByTenant("t-org")).thenReturn(List.of());

    PagedResult<ContactOrgNodeView> roots = service.tree(null, null, 0, 50);
    assertEquals(1, roots.totalElements());
    ContactOrgNodeView root = roots.content().get(0);
    assertEquals("张总", root.leaderName());
    assertEquals(1L, root.directMemberCount());
    assertEquals(4L, root.totalMemberCount());
    assertTrue(root.hasChildren());
  }

  @Test
  void adminEditPreservesMembersOwnPrivacySettings() {
    setScope("u-admin", AuthorizationScopeType.TENANT, "t-org", "ROLE_Administrator");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));
    when(directory.findActiveMember("t-org", "u-bob"))
        .thenReturn(Optional.of(member("u-bob", "Bob", "bob@acme.com", "13899998888", "org-1", "研发部")));
    when(directory.listEnabledOrganizations("t-org")).thenReturn(List.of());

    ContactMemberProfileEntity existing =
        profile("t-org", "u-bob", "工程师", "E100", FieldVisibility.HIDDEN, FieldVisibility.MASKED);
    when(repository.findProfile("t-org", "u-bob")).thenReturn(Optional.of(existing));
    when(repository.saveProfile(any())).thenAnswer(inv -> inv.getArgument(0));
    when(repository.findFavorite("TENANT:t-org", "u-admin", "MEMBER", "u-bob"))
        .thenReturn(Optional.empty());

    ContactMemberDetailView updated =
        service.updateMemberProfile(
            "u-bob",
            new ContactProfileUpdateCommand(
                "高级架构师",
                "E100",
                null,
                null,
                "北京 A 座",
                FieldVisibility.VISIBLE,
                FieldVisibility.VISIBLE));

    assertEquals("高级架构师", updated.jobTitle());
    assertEquals("北京 A 座", updated.workLocation());
    // Bob's HIDDEN/MASKED choices must NOT be overridden by admin edit
    assertEquals(FieldVisibility.HIDDEN, updated.phoneVisibility());
    assertEquals(FieldVisibility.MASKED, updated.emailVisibility());
    assertNull(updated.phone());
    assertEquals("b***@acme.com", updated.email());
  }

  @Test
  void personalWorkspaceRejectsOrgDirectoryAndSharedExternalContacts() {
    setScope("u-1", AuthorizationScopeType.PERSONAL, "t-personal", "ROLE_User");
    when(directory.findTenant("t-personal"))
        .thenReturn(Optional.of(new TenantSummary("t-personal", "Personal", "PERSONAL", null, "u-1")));

    ContactsException orgErr =
        assertThrows(ContactsException.class, () -> service.tree(null, null, 0, 50));
    assertEquals(403, orgErr.httpStatus());
    assertEquals("CONTACTS_ORG_DIRECTORY_UNAVAILABLE", orgErr.code());

    ContactsException sharedErr =
        assertThrows(
            ContactsException.class,
            () ->
                service.createExternalContact(
                    new ExternalContactInput(
                        ExternalContactScope.SHARED,
                        "外部客户",
                        "Partner Co",
                        null,
                        null,
                        "13900000000",
                        null,
                        "客户",
                        null,
                        null)));
    assertEquals(400, sharedErr.httpStatus());
    assertEquals("CONTACTS_SHARED_UNSUPPORTED", sharedErr.code());

    when(repository.saveExternalContact(any())).thenAnswer(inv -> inv.getArgument(0));
    ExternalContactView created =
        service.createExternalContact(
            new ExternalContactInput(
                ExternalContactScope.PERSONAL,
                "王先生",
                "伙伴科技",
                "商务部",
                "经理",
                "13900001234",
                "wang@partner.cn",
                "供应商",
                "上海浦东",
                "重点合作"));
    assertEquals("王先生", created.name());
    assertEquals(ExternalContactScope.PERSONAL, created.scopeType());
    assertTrue(created.editable());
  }

  @Test
  void nonOwnerCannotEditAnotherUsersPersonalExternalContact() {
    setScope("u-other", AuthorizationScopeType.TENANT, "t-org", "ROLE_Administrator");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));
    ExternalContactEntity personal = new ExternalContactEntity();
    personal.setId("ext-1");
    personal.setWorkspace("TENANT:t-org");
    personal.setTenantId("t-org");
    personal.setOwnerUserId("u-owner");
    personal.setScopeType("PERSONAL");
    personal.setName("Private Contact");
    when(repository.findExternalContact("TENANT:t-org", "ext-1")).thenReturn(Optional.of(personal));

    assertThrows(
        AccessDeniedException.class,
        () ->
            service.updateExternalContact(
                "ext-1",
                new ExternalContactInput(
                    ExternalContactScope.PERSONAL,
                    "Tampered",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null)));
  }

  @Test
  void favoritesAddAndRemoveWorkCleanly() {
    setScope("u-1", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));
    when(directory.findActiveMember("t-org", "u-2"))
        .thenReturn(Optional.of(member("u-2", "李四", "lisi@acme.com", "13600000002", "org-1", "研发部")));

    service.addFavorite(FavoriteTargetType.MEMBER, "u-2");
    verify(repository).upsertFavorite(any());

    service.removeFavorite(FavoriteTargetType.MEMBER, "u-2");
    verify(repository).deleteFavorite(eq("TENANT:t-org"), eq("u-1"), eq("MEMBER"), eq("u-2"));
  }

  @Test
  void externalGroupsReturnsSortedDistinctLabels() {
    setScope("u-1", AuthorizationScopeType.PERSONAL, "t-p", "ROLE_User");
    when(directory.findTenant("t-p"))
        .thenReturn(Optional.of(new TenantSummary("t-p", "Personal", "PERSONAL", null, "u-1")));
    ExternalContactEntity e1 = new ExternalContactEntity();
    e1.setGroupName("客户");
    ExternalContactEntity e2 = new ExternalContactEntity();
    e2.setGroupName("供应商");
    ExternalContactEntity e3 = new ExternalContactEntity();
    e3.setGroupName("客户");
    when(repository.findAccessibleExternalContacts(eq("PERSONAL:t-p"), eq("u-1"), anyBoolean()))
        .thenReturn(List.of(e1, e2, e3));

    assertEquals(List.of("供应商", "客户"), service.externalGroups());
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

  private static MemberSnapshot member(
      final String id,
      final String name,
      final String email,
      final String phone,
      final String orgId,
      final String orgName) {
    return new MemberSnapshot(id, name, null, null, email, phone, orgId, orgName, "INTERNAL");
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

  @Test
  void adminCanUpdateMemberVisibilityAndExportRespectsPrivacyAndNeutralizesFormulas() {
    setScope("u-admin", AuthorizationScopeType.TENANT, "t-org", "ROLE_Administrator");
    when(directory.findTenant("t-org"))
        .thenReturn(
            Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-admin")));
    MemberSnapshot exec =
        member("u-ceo", "=CEO", "ceo@acme.com", "+8613800138000", "org-exec", "总经办");
    MemberSnapshot staff =
        member("u-staff", "Bob", "bob@acme.com", "+14155550199", "org-rd", "研发部");
    when(directory.findActiveMember("t-org", "u-ceo")).thenReturn(Optional.of(exec));
    when(directory.listActiveMembers("t-org")).thenReturn(List.of(exec, staff));
    when(directory.listEnabledOrganizations("t-org"))
        .thenReturn(
            List.of(
                new OrganizationNode("org-exec", "总经办", "EXEC", null, "DEPARTMENT", null, 1, "u-ceo", 1L),
                new OrganizationNode("org-rd", "研发部", "RD", null, "DEPARTMENT", null, 2, null, 1L)));
    when(repository.findFavorite(any(), any(), any(), any())).thenReturn(Optional.empty());
    when(repository.findFavorites(any(), any())).thenReturn(List.of());
    when(repository.saveProfile(any())).thenAnswer(i -> i.getArgument(0));

    ContactMemberProfileEntity ceoProfile =
        profile("t-org", "u-ceo", "CEO", "E001", FieldVisibility.VISIBLE, FieldVisibility.VISIBLE);
    when(repository.findProfile("t-org", "u-ceo")).thenReturn(Optional.of(ceoProfile));

    ContactMemberDetailView updated =
        service.updateMemberVisibility(
            "u-ceo",
            new ContactMemberVisibilityCommand(FieldVisibility.HIDDEN, FieldVisibility.MASKED));
    assertEquals(FieldVisibility.HIDDEN, updated.phoneVisibility());
    assertEquals(FieldVisibility.MASKED, updated.emailVisibility());

    // Now simulate an ordinary employee exporting organization contacts
    setScope("u-staff", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(repository.findProfilesByTenant("t-org")).thenReturn(List.of(ceoProfile));

    ContactsExportResult csv = service.exportContacts("csv", "organization", null, null);
    assertTrue(csv.body().startsWith("\uFEFF姓名,工号"));
    assertTrue(csv.body().contains("'=CEO"));
    assertFalse(csv.body().contains("13800138000"));
    assertTrue(csv.body().contains("+14155550199"));

    ContactsExportResult vcard = service.exportContacts("vcard", "organization", null, null);
    assertTrue(vcard.body().contains("BEGIN:VCARD"));
    assertFalse(vcard.body().contains("13800138000"));
    assertTrue(vcard.body().contains("TEL;TYPE=WORK,VOICE:+14155550199"));
  }
}
