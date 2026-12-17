package org.simplepoint.plugin.contacts.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactFavoriteItemView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactInput;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactScope;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactView;
import org.simplepoint.plugin.contacts.api.ContactsModels.FavoriteTargetType;
import org.simplepoint.plugin.contacts.api.ContactsModels.FieldVisibility;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.simplepoint.plugin.contacts.api.entity.ContactFavoriteEntity;
import org.simplepoint.plugin.contacts.api.entity.ContactMemberProfileEntity;
import org.simplepoint.plugin.contacts.api.entity.ExternalContactEntity;
import org.simplepoint.plugin.contacts.repository.ContactsRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class ContactsExternalAndFavoriteTest {

  private static final Instant FIXED_NOW = Instant.parse("2026-12-15T12:00:00Z");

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
  void platformAndSystemScopesAreRejectedAcrossExternalAndFavoriteOperations() {
    setScope("u-admin", AuthorizationScopeType.PLATFORM, null, "ROLE_Administrator");

    assertScopeUnsupported(() -> service.externalContacts(null, null, null, false, 0, 50));
    assertScopeUnsupported(() -> service.externalGroups());
    assertScopeUnsupported(
        () ->
            service.createExternalContact(
                new ExternalContactInput(
                    ExternalContactScope.PERSONAL, "Alice", null, null, null, null, null, null, null, null)));
    assertScopeUnsupported(
        () ->
            service.updateExternalContact(
                "ext-1",
                new ExternalContactInput(
                    ExternalContactScope.PERSONAL, "Alice", null, null, null, null, null, null, null, null)));
    assertScopeUnsupported(() -> service.deleteExternalContact("ext-1"));
    assertScopeUnsupported(() -> service.favorites(0, 50));
    assertScopeUnsupported(() -> service.addFavorite(FavoriteTargetType.EXTERNAL, "ext-1"));
    assertScopeUnsupported(() -> service.removeFavorite(FavoriteTargetType.EXTERNAL, "ext-1"));

    setScope("u-sys", AuthorizationScopeType.SYSTEM, null, "ROLE_Administrator");
    assertScopeUnsupported(() -> service.externalContacts(null, null, null, false, 0, 50));
    assertScopeUnsupported(() -> service.favorites(0, 50));
  }

  @Test
  void externalContactsFilterByScopeGroupFavoritesKeywordAndEnforceEditableMatrix() {
    setScope("u-admin", AuthorizationScopeType.TENANT, "t-org", "contacts.manage");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));

    ExternalContactEntity ownPersonal =
        external(
            "ext-1",
            "TENANT:t-org",
            "u-admin",
            "PERSONAL",
            "张客户",
            "星辰科技",
            "采购部",
            "经理",
            "13811112222",
            "zhang@star.cn",
            "VIP",
            "上海徐汇",
            "重点大客户");
    ExternalContactEntity otherShared =
        external(
            "ext-2",
            "TENANT:t-org",
            "u-bob",
            "SHARED",
            "李伙伴",
            "华云公司",
            "合作部",
            "总监",
            "13933334444",
            "li@huayun.cn",
            "供应商",
            "北京朝阳",
            "年度框架");
    ExternalContactEntity malformedScope =
        external(
            "ext-3",
            "TENANT:t-org",
            "u-bob",
            "CORRUPTED_SCOPE",
            "王路人",
            null,
            null,
            null,
            null,
            null,
            "  ",
            null,
            null);

    when(repository.findAccessibleExternalContacts("TENANT:t-org", "u-admin", true))
        .thenReturn(List.of(ownPersonal, otherShared, malformedScope));

    ContactFavoriteEntity fav = new ContactFavoriteEntity();
    fav.setTargetType("EXTERNAL");
    fav.setTargetId("ext-2");
    when(repository.findFavorites("TENANT:t-org", "u-admin")).thenReturn(List.of(fav));

    // All accessible contacts: admin can edit own PERSONAL and other's SHARED, NOT other's malformed(=PERSONAL)
    PagedResult<ExternalContactView> all =
        service.externalContacts(null, null, null, false, 0, 50);
    assertEquals(3L, all.totalElements());
    assertTrue(all.content().get(0).editable());
    assertFalse(all.content().get(0).favorite());
    assertTrue(all.content().get(1).editable());
    assertTrue(all.content().get(1).favorite());
    assertEquals(ExternalContactScope.PERSONAL, all.content().get(2).scopeType());
    assertFalse(all.content().get(2).editable());

    // Ordinary user CANNOT edit another user's SHARED contact
    setScope("u-member", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(repository.findAccessibleExternalContacts("TENANT:t-org", "u-member", true))
        .thenReturn(List.of(otherShared));
    when(repository.findFavorites("TENANT:t-org", "u-member")).thenReturn(List.of());
    PagedResult<ExternalContactView> memberView =
        service.externalContacts(null, null, ExternalContactScope.SHARED, false, 0, 50);
    assertEquals(1L, memberView.totalElements());
    assertFalse(memberView.content().get(0).editable());

    // Switch back to u-admin and test scope, groupName (case-insensitive), favoritesOnly, and keywords
    setScope("u-admin", AuthorizationScopeType.TENANT, "t-org", "contacts.manage");
    assertEquals(
        1L,
        service.externalContacts(null, " vip ", ExternalContactScope.PERSONAL, false, 0, 50).totalElements());
    assertEquals(1L, service.externalContacts(null, null, null, true, 0, 50).totalElements());
    assertEquals(1L, service.externalContacts("星辰科技", null, null, false, 0, 50).totalElements());
    assertEquals(1L, service.externalContacts("采购部", null, null, false, 0, 50).totalElements());
    assertEquals(1L, service.externalContacts("总监", null, null, false, 0, 50).totalElements());
    assertEquals(1L, service.externalContacts("13933334444", null, null, false, 0, 50).totalElements());
    assertEquals(1L, service.externalContacts("li@huayun.cn", null, null, false, 0, 50).totalElements());
    assertEquals(1L, service.externalContacts("北京朝阳", null, null, false, 0, 50).totalElements());
    assertEquals(1L, service.externalContacts("年度框架", null, null, false, 0, 50).totalElements());
    assertEquals(0L, service.externalContacts("不存在关键词", null, null, false, 0, 50).totalElements());

    // External groups deduplicate case-insensitively and omit blank group names
    ExternalContactEntity duplicateCaseGroup =
        external("ext-4", "TENANT:t-org", "u-admin", "PERSONAL", "赵六", null, null, null, null, null, " vip ", null, null);
    when(repository.findAccessibleExternalContacts("TENANT:t-org", "u-admin", true))
        .thenReturn(List.of(ownPersonal, otherShared, malformedScope, duplicateCaseGroup));
    assertEquals(List.of("VIP", "供应商"), service.externalGroups());
  }

  @Test
  void createUpdateAndDeleteExternalContactsValidateInputPermissionsAndWorkspaceIsolation() {
    setScope("u-1", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));

    // Input validation: null / blank name / bad email / field length limits
    assertEquals(
        "CONTACTS_NAME_REQUIRED",
        assertThrows(ContactsException.class, () -> service.createExternalContact(null)).code());
    assertEquals(
        "CONTACTS_NAME_REQUIRED",
        assertThrows(
                ContactsException.class,
                () ->
                    service.createExternalContact(
                        new ExternalContactInput(null, "   ", null, null, null, null, null, null, null, null)))
            .code());
    assertEquals(
        "CONTACTS_INVALID_EMAIL",
        assertThrows(
                ContactsException.class,
                () ->
                    service.createExternalContact(
                        new ExternalContactInput(
                            null, "Valid", null, null, null, null, "not-an-email", null, null, null)))
            .code());
    assertEquals(
        "CONTACTS_INVALID_NAME",
        assertThrows(
                ContactsException.class,
                () ->
                    service.createExternalContact(
                        new ExternalContactInput(
                            null, "N".repeat(121), null, null, null, null, null, null, null, null)))
            .code());
    assertEquals(
        "CONTACTS_INVALID_COMPANY",
        assertThrows(
                ContactsException.class,
                () ->
                    service.createExternalContact(
                        new ExternalContactInput(
                            null, "Ok", "C".repeat(161), null, null, null, null, null, null, null)))
            .code());
    assertEquals(
        "CONTACTS_INVALID_DEPARTMENT",
        assertThrows(
                ContactsException.class,
                () ->
                    service.createExternalContact(
                        new ExternalContactInput(
                            null, "Ok", null, "D".repeat(121), null, null, null, null, null, null)))
            .code());
    assertEquals(
        "CONTACTS_INVALID_JOB_TITLE",
        assertThrows(
                ContactsException.class,
                () ->
                    service.createExternalContact(
                        new ExternalContactInput(
                            null, "Ok", null, null, "J".repeat(121), null, null, null, null, null)))
            .code());
    assertEquals(
        "CONTACTS_INVALID_PHONE",
        assertThrows(
                ContactsException.class,
                () ->
                    service.createExternalContact(
                        new ExternalContactInput(
                            null, "Ok", null, null, null, "1".repeat(41), null, null, null, null)))
            .code());
    assertEquals(
        "CONTACTS_INVALID_GROUP",
        assertThrows(
                ContactsException.class,
                () ->
                    service.createExternalContact(
                        new ExternalContactInput(
                            null, "Ok", null, null, null, null, null, "G".repeat(81), null, null)))
            .code());
    assertEquals(
        "CONTACTS_INVALID_ADDRESS",
        assertThrows(
                ContactsException.class,
                () ->
                    service.createExternalContact(
                        new ExternalContactInput(
                            null, "Ok", null, null, null, null, null, null, "A".repeat(301), null)))
            .code());
    assertEquals(
        "CONTACTS_INVALID_REMARK",
        assertThrows(
                ContactsException.class,
                () ->
                    service.createExternalContact(
                        new ExternalContactInput(
                            null, "Ok", null, null, null, null, null, null, null, "R".repeat(501))))
            .code());

    // Create with null scope defaults to PERSONAL and stamps workspace/tenant/owner/audit fields
    when(repository.saveExternalContact(any())).thenAnswer(inv -> inv.getArgument(0));
    ExternalContactView created =
        service.createExternalContact(
            new ExternalContactInput(
                null,
                " 陈顾问 ",
                " 咨询所 ",
                " 法务 ",
                " 顾问 ",
                " 13900001111 ",
                " chen@law.cn ",
                " 法务 ",
                " 广州 ",
                " 常年 "));
    assertEquals(ExternalContactScope.PERSONAL, created.scopeType());
    assertEquals("陈顾问", created.name());
    assertEquals("u-1", created.ownerUserId());
    assertEquals(FIXED_NOW, created.createdAt());

    ArgumentCaptor<ExternalContactEntity> savedCaptor =
        ArgumentCaptor.forClass(ExternalContactEntity.class);
    verify(repository).saveExternalContact(savedCaptor.capture());
    assertNotNull(savedCaptor.getValue().getId());
    assertEquals("TENANT:t-org", savedCaptor.getValue().getWorkspace());
    assertEquals("t-org", savedCaptor.getValue().getTenantId());

    // Create SHARED in organization workspace succeeds
    ExternalContactView sharedCreated =
        service.createExternalContact(
            new ExternalContactInput(
                ExternalContactScope.SHARED, "共享客户", null, null, null, null, null, null, null, null));
    assertEquals(ExternalContactScope.SHARED, sharedCreated.scopeType());

    // Update: invalid id -> 400; missing in current workspace -> 404 (workspace isolation)
    assertEquals(
        "CONTACTS_INVALID_ID",
        assertThrows(
                ContactsException.class,
                () ->
                    service.updateExternalContact(
                        " ",
                        new ExternalContactInput(null, "Ok", null, null, null, null, null, null, null, null)))
            .code());
    when(repository.findExternalContact("TENANT:t-org", "ext-other-tenant"))
        .thenReturn(Optional.empty());
    assertEquals(
        404,
        assertThrows(
                ContactsException.class,
                () ->
                    service.updateExternalContact(
                        "ext-other-tenant",
                        new ExternalContactInput(null, "Ok", null, null, null, null, null, null, null, null)))
            .httpStatus());

    // Org admin CAN update and delete another user's SHARED contact, preserving favorite status
    ExternalContactEntity bobShared =
        external("ext-s1", "TENANT:t-org", "u-bob", "SHARED", "Old Name", null, null, null, null, null, null, null, null);
    when(repository.findExternalContact("TENANT:t-org", "ext-s1")).thenReturn(Optional.of(bobShared));
    when(repository.findFavorite("TENANT:t-org", "u-admin", "EXTERNAL", "ext-s1"))
        .thenReturn(Optional.of(new ContactFavoriteEntity()));

    setScope("u-admin", AuthorizationScopeType.TENANT, "t-org", "ROLE_Administrator");
    ExternalContactView updatedShared =
        service.updateExternalContact(
            "ext-s1",
            new ExternalContactInput(null, "New Name", "New Co", null, null, null, null, null, null, null));
    assertEquals("New Name", updatedShared.name());
    assertEquals(ExternalContactScope.SHARED, updatedShared.scopeType()); // null scopeType preserves existing
    assertTrue(updatedShared.favorite());

    service.deleteExternalContact("ext-s1");
    verify(repository).softDeleteExternalContact("TENANT:t-org", "ext-s1", "u-admin", FIXED_NOW);

    // Ordinary non-owner CANNOT delete another user's SHARED contact
    setScope("u-member", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    assertThrows(AccessDeniedException.class, () -> service.deleteExternalContact("ext-s1"));
    verify(repository, never()).softDeleteExternalContact(eq("TENANT:t-org"), eq("ext-s1"), eq("u-member"), any());

    // Personal workspace rejects switching an existing personal contact to SHARED on update
    setScope("u-1", AuthorizationScopeType.PERSONAL, "t-p", "ROLE_User");
    when(directory.findTenant("t-p"))
        .thenReturn(Optional.of(new TenantSummary("t-p", "Personal", "PERSONAL", null, "u-1")));
    ExternalContactEntity personalContact =
        external("ext-p1", "PERSONAL:t-p", "u-1", "PERSONAL", "Mine", null, null, null, null, null, null, null, null);
    when(repository.findExternalContact("PERSONAL:t-p", "ext-p1"))
        .thenReturn(Optional.of(personalContact));
    ContactsException promoteErr =
        assertThrows(
            ContactsException.class,
            () ->
                service.updateExternalContact(
                    "ext-p1",
                    new ExternalContactInput(
                        ExternalContactScope.SHARED, "Mine", null, null, null, null, null, null, null, null)));
    assertEquals(400, promoteErr.httpStatus());
    assertEquals("CONTACTS_SHARED_UNSUPPORTED", promoteErr.code());
  }

  @Test
  void favoritesHandleValidationOwnershipDeduplicationAndStaleTargetCleanup() {
    // Null targetType rejected before actor context lookup
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(null);
    assertEquals(
        "CONTACTS_INVALID_FAVORITE",
        assertThrows(ContactsException.class, () -> service.addFavorite(null, "u-1")).code());
    assertEquals(
        "CONTACTS_INVALID_FAVORITE",
        assertThrows(ContactsException.class, () -> service.removeFavorite(null, "u-1")).code());

    // Personal workspace rejects MEMBER favorites, allows own EXTERNAL favorites, skips stale MEMBER rows
    setScope("u-1", AuthorizationScopeType.PERSONAL, "t-p", "ROLE_User");
    when(directory.findTenant("t-p"))
        .thenReturn(Optional.of(new TenantSummary("t-p", "Personal", "PERSONAL", null, "u-1")));
    assertEquals(
        "CONTACTS_INVALID_FAVORITE",
        assertThrows(ContactsException.class, () -> service.addFavorite(FavoriteTargetType.EXTERNAL, "  ")).code());
    assertEquals(
        "CONTACTS_INVALID_FAVORITE",
        assertThrows(ContactsException.class, () -> service.removeFavorite(FavoriteTargetType.EXTERNAL, "  ")).code());
    assertEquals(
        "CONTACTS_ORG_DIRECTORY_UNAVAILABLE",
        assertThrows(ContactsException.class, () -> service.addFavorite(FavoriteTargetType.MEMBER, "u-2")).code());

    // Empty favorites short-circuits without querying directory
    when(repository.findFavorites("PERSONAL:t-p", "u-1")).thenReturn(List.of());
    PagedResult<ContactFavoriteItemView> emptyFavs = service.favorites(0, 50);
    assertEquals(0L, emptyFavs.totalElements());
    verify(directory, never()).listActiveMembers(any());

    // Organization workspace favorite checks
    setScope("u-1", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));

    // Missing member or external target -> 404
    when(directory.findActiveMember("t-org", "u-gone")).thenReturn(Optional.empty());
    assertEquals(
        404,
        assertThrows(ContactsException.class, () -> service.addFavorite(FavoriteTargetType.MEMBER, "u-gone"))
            .httpStatus());
    when(repository.findExternalContact("TENANT:t-org", "ext-gone")).thenReturn(Optional.empty());
    assertEquals(
        404,
        assertThrows(ContactsException.class, () -> service.addFavorite(FavoriteTargetType.EXTERNAL, "ext-gone"))
            .httpStatus());

    // Another user's PERSONAL external contact cannot be favorited -> AccessDeniedException
    ExternalContactEntity otherPersonal =
        external("ext-priv", "TENANT:t-org", "u-bob", "PERSONAL", "Secret", null, null, null, null, null, null, null, null);
    when(repository.findExternalContact("TENANT:t-org", "ext-priv"))
        .thenReturn(Optional.of(otherPersonal));
    assertThrows(
        AccessDeniedException.class,
        () -> service.addFavorite(FavoriteTargetType.EXTERNAL, "ext-priv"));

    // Another user's SHARED external contact CAN be favorited idempotently (dedup via upsertFavorite)
    ExternalContactEntity sharedExt =
        external("ext-pub", "TENANT:t-org", "u-bob", "SHARED", "Partner", "PartnerCo", null, "VP", "13900001111", null, null, null, null);
    when(repository.findExternalContact("TENANT:t-org", "ext-pub"))
        .thenReturn(Optional.of(sharedExt));
    service.addFavorite(FavoriteTargetType.EXTERNAL, " ext-pub ");
    service.addFavorite(FavoriteTargetType.EXTERNAL, "ext-pub");
    ArgumentCaptor<ContactFavoriteEntity> favCaptor =
        ArgumentCaptor.forClass(ContactFavoriteEntity.class);
    verify(repository, times(2)).upsertFavorite(favCaptor.capture());
    assertEquals("ext-pub", favCaptor.getValue().getTargetId());
    assertEquals("TENANT:t-org", favCaptor.getValue().getWorkspace());
    assertEquals("EXTERNAL", favCaptor.getValue().getTargetType());
    assertEquals(FIXED_NOW, favCaptor.getValue().getCreatedAt());

    // Mixed favorites list: active member (with privacy), valid external, stale member, stale external, invalid type
    ContactFavoriteEntity favValidMember = favorite("MEMBER", "u-2", FIXED_NOW);
    ContactFavoriteEntity favStaleMember = favorite("MEMBER", "u-offboarded", FIXED_NOW.minusSeconds(10));
    ContactFavoriteEntity favValidExt = favorite("EXTERNAL", "ext-pub", FIXED_NOW.minusSeconds(20));
    ContactFavoriteEntity favStaleExt = favorite("EXTERNAL", "ext-deleted", FIXED_NOW.minusSeconds(30));
    ContactFavoriteEntity favCorruptedType = favorite("LEGACY_GROUP", "grp-1", FIXED_NOW.minusSeconds(40));
    when(repository.findFavorites("TENANT:t-org", "u-1"))
        .thenReturn(
            List.of(
                favValidMember,
                favStaleMember,
                favValidExt,
                favStaleExt,
                favCorruptedType));

    final MemberSnapshot bob =
        new MemberSnapshot("u-2", "Bob", null, "https://img/bob.png", "bob@acme.com", "13899990000", "org-1", "研发部", "INTERNAL");
    ContactMemberProfileEntity bobProfile = new ContactMemberProfileEntity();
    bobProfile.setUserId("u-2");
    bobProfile.setJobTitle("架构师");
    bobProfile.setPhoneVisibility(FieldVisibility.HIDDEN.name());
    bobProfile.setEmailVisibility(FieldVisibility.MASKED.name());

    when(directory.listActiveMembers("t-org")).thenReturn(List.of(bob));
    when(repository.findProfilesByTenant("t-org")).thenReturn(List.of(bobProfile));
    when(repository.findAccessibleExternalContacts("TENANT:t-org", "u-1", true))
        .thenReturn(List.of(sharedExt));

    PagedResult<ContactFavoriteItemView> favPage = service.favorites(0, 50);
    assertEquals(2L, favPage.totalElements());

    ContactFavoriteItemView memberCard = favPage.content().get(0);
    assertEquals(FavoriteTargetType.MEMBER, memberCard.targetType());
    assertEquals("u-2", memberCard.targetId());
    assertEquals("Bob", memberCard.name());
    assertEquals("研发部 · 架构师", memberCard.subtitle());
    assertNull(memberCard.phone());
    assertFalse(memberCard.phoneVisible());
    assertEquals("b***@acme.com", memberCard.email());
    assertFalse(memberCard.emailVisible());

    ContactFavoriteItemView extCard = favPage.content().get(1);
    assertEquals(FavoriteTargetType.EXTERNAL, extCard.targetType());
    assertEquals("ext-pub", extCard.targetId());
    assertEquals("PartnerCo · VP", extCard.subtitle());
    assertEquals("13900001111", extCard.phone());
    assertTrue(extCard.phoneVisible());
    assertNull(extCard.email());
    assertFalse(extCard.emailVisible());

    // In PERSONAL workspace, leftover MEMBER favorite rows are skipped gracefully
    setScope("u-1", AuthorizationScopeType.PERSONAL, "t-p", "ROLE_User");
    when(repository.findFavorites("PERSONAL:t-p", "u-1"))
        .thenReturn(List.of(favValidMember, favValidExt));
    when(repository.findAccessibleExternalContacts("PERSONAL:t-p", "u-1", false))
        .thenReturn(List.of(sharedExt));
    PagedResult<ContactFavoriteItemView> personalFavs = service.favorites(0, 50);
    assertEquals(1L, personalFavs.totalElements());
    assertEquals(FavoriteTargetType.EXTERNAL, personalFavs.content().get(0).targetType());
  }

  @Test
  void queryExternalPageAndQueryFavoritesPageSupportTableFiltersSortingPagingAndPrivacy() {
    setScope("u-1", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));

    ExternalContactEntity olderPersonal =
        external(
            "ext-1",
            "TENANT:t-org",
            "u-1",
            "PERSONAL",
            "张客户",
            "星辰科技",
            "采购部",
            "经理",
            "13811112222",
            "zhang@star.cn",
            "VIP",
            "上海",
            "核心客户");
    olderPersonal.setCreatedAt(FIXED_NOW.minusSeconds(60));
    olderPersonal.setUpdatedAt(FIXED_NOW.minusSeconds(60));

    ExternalContactEntity newerShared =
        external(
            "ext-2",
            "TENANT:t-org",
            "u-2",
            "SHARED",
            "李伙伴",
            "华云公司",
            "合作部",
            "总监",
            "13933334444",
            "li@huayun.cn",
            "供应商",
            "北京",
            "框架协议");
    newerShared.setCreatedAt(FIXED_NOW);
    newerShared.setUpdatedAt(FIXED_NOW);

    when(repository.findAccessibleExternalContacts("TENANT:t-org", "u-1", true))
        .thenReturn(List.of(olderPersonal, newerShared));

    ContactFavoriteEntity favMember = favorite("MEMBER", "u-2", FIXED_NOW);
    ContactFavoriteEntity favExt = favorite("EXTERNAL", "ext-2", FIXED_NOW.minusSeconds(30));
    when(repository.findFavorites("TENANT:t-org", "u-1")).thenReturn(List.of(favMember, favExt));

    // Default external page orders by createdAt DESC
    Page<ExternalContactView> externalDefault =
        service.queryExternalPage(Map.of(), PageRequest.of(0, 50));
    assertEquals(2L, externalDefault.getTotalElements());
    assertEquals("ext-2", externalDefault.getContent().get(0).id());
    assertEquals("ext-1", externalDefault.getContent().get(1).id());

    // Filter by scopeType enum & favorite boolean & sort
    Page<ExternalContactView> sharedOnly =
        service.queryExternalPage(
            Map.of("scopeType", "equals:SHARED", "favorite", "equals:true"),
            PageRequest.of(0, 50));
    assertEquals(1L, sharedOnly.getTotalElements());
    assertEquals("ext-2", sharedOnly.getContent().get(0).id());

    Page<ExternalContactView> pagedAsc =
        service.queryExternalPage(
            Map.of(), PageRequest.of(0, 1, Sort.by(Sort.Direction.ASC, "groupName")));
    assertEquals(2L, pagedAsc.getTotalElements());
    assertEquals(1, pagedAsc.getContent().size());
    assertEquals("ext-1", pagedAsc.getContent().get(0).id());

    assertThrows(
        InvalidQueryException.class,
        () -> service.queryExternalPage(Map.of("ownerUserId", "equals:u-1"), PageRequest.of(0, 50)));

    // Favorites page with masked/hidden member contact privacy protection
    final MemberSnapshot bob =
        new MemberSnapshot(
            "u-2", "Bob", null, null, "bob.secret@acme.com", "13899990000", "org-1", "研发部", "INTERNAL");
    ContactMemberProfileEntity bobProfile = new ContactMemberProfileEntity();
    bobProfile.setUserId("u-2");
    bobProfile.setJobTitle("架构师");
    bobProfile.setPhoneVisibility(FieldVisibility.HIDDEN.name());
    bobProfile.setEmailVisibility(FieldVisibility.MASKED.name());
    when(directory.listActiveMembers("t-org")).thenReturn(List.of(bob));
    when(repository.findProfilesByTenant("t-org")).thenReturn(List.of(bobProfile));

    Page<ContactFavoriteItemView> favAll =
        service.queryFavoritesPage(Map.of(), PageRequest.of(0, 50));
    assertEquals(2L, favAll.getTotalElements());
    assertEquals("MEMBER:u-2", favAll.getContent().get(0).id());
    assertEquals("b***@acme.com", favAll.getContent().get(0).email());
    assertEquals("EXTERNAL:ext-2", favAll.getContent().get(1).id());

    Page<ContactFavoriteItemView> favExternalOnly =
        service.queryFavoritesPage(
            Map.of("targetType", "equals:EXTERNAL"), PageRequest.of(0, 50));
    assertEquals(1L, favExternalOnly.getTotalElements());
    assertEquals("EXTERNAL:ext-2", favExternalOnly.getContent().get(0).id());

    // Masked member email cannot be inferred via column filter in favorites page
    assertEquals(
        0L,
        service
            .queryFavoritesPage(Map.of("email", "like:bob.secret"), PageRequest.of(0, 50))
            .getTotalElements());
    assertEquals(
        0L,
        service
            .queryFavoritesPage(Map.of("email", "like:b***"), PageRequest.of(0, 50))
            .getTotalElements());
    assertEquals(
        1L,
        service
            .queryFavoritesPage(Map.of("email", "like:huayun.cn"), PageRequest.of(0, 50))
            .getTotalElements());

    // Null pageable/filters default cleanly; tied favoritedAt exercises targetType comparator;
    // mixed partial visibility (phone-only visible, email-only visible, member without profile, external without phone)
    ContactFavoriteEntity favMemberTie = favorite("MEMBER", "u-3", FIXED_NOW);
    ContactFavoriteEntity favExtTie = favorite("EXTERNAL", "ext-1", FIXED_NOW);
    ContactFavoriteEntity favExtNoPhone = favorite("EXTERNAL", "ext-nophone", FIXED_NOW.minusSeconds(10));
    when(repository.findFavorites("TENANT:t-org", "u-1"))
        .thenReturn(List.of(favMember, favMemberTie, favExtTie, favExtNoPhone));

    final MemberSnapshot carol =
        new MemberSnapshot(
            "u-3", "Carol", null, null, "carol@acme.com", "13700001111", "org-1", "研发部", "INTERNAL");
    ContactMemberProfileEntity bobPhoneOnly = new ContactMemberProfileEntity();
    bobPhoneOnly.setUserId("u-2");
    bobPhoneOnly.setJobTitle("架构师");
    bobPhoneOnly.setPhoneVisibility(FieldVisibility.VISIBLE.name());
    bobPhoneOnly.setEmailVisibility(FieldVisibility.HIDDEN.name());
    when(directory.listActiveMembers("t-org")).thenReturn(List.of(bob, carol));
    when(repository.findProfilesByTenant("t-org")).thenReturn(List.of(bobPhoneOnly));

    ExternalContactEntity noPhoneExt =
        external("ext-nophone", "TENANT:t-org", "u-1", "PERSONAL", "无电话客户", "测试公司", null, null, "  ", null, "VIP组", null, null);
    when(repository.findAccessibleExternalContacts("TENANT:t-org", "u-1", true))
        .thenReturn(List.of(olderPersonal, newerShared, noPhoneExt));

    Page<ExternalContactView> nullExternalPage = service.queryExternalPage(null, null);
    assertEquals(3L, nullExternalPage.getTotalElements());
    assertEquals(50, nullExternalPage.getSize());

    // Keyword matching on name and groupName
    assertEquals(1L, service.externalContacts("张客户", null, null, false, 0, 50).totalElements());
    assertEquals(1L, service.externalContacts("VIP组", null, null, false, 0, 50).totalElements());

    Page<ContactFavoriteItemView> nullFavPage = service.queryFavoritesPage(null, null);
    assertEquals(4L, nullFavPage.getTotalElements());
    assertEquals(50, nullFavPage.getSize());
    assertEquals(
        1L,
        service
            .queryFavoritesPage(Map.of("phone", "like:1389999"), null)
            .getTotalElements());

    // Own PERSONAL external contact can be favorited and deleted in PERSONAL workspace
    setScope("u-1", AuthorizationScopeType.PERSONAL, "t-p", "ROLE_User");
    when(directory.findTenant("t-p"))
        .thenReturn(Optional.of(new TenantSummary("t-p", "Personal", "PERSONAL", null, "u-1")));
    ExternalContactEntity ownPersonalExt =
        external("ext-own", "PERSONAL:t-p", "u-1", "PERSONAL", "我的联系人", null, null, null, null, null, null, null, null);
    when(repository.findExternalContact("PERSONAL:t-p", "ext-own"))
        .thenReturn(Optional.of(ownPersonalExt));
    service.addFavorite(FavoriteTargetType.EXTERNAL, "ext-own");
    service.deleteExternalContact("ext-own");
    verify(repository).softDeleteExternalContact("PERSONAL:t-p", "ext-own", "u-1", FIXED_NOW);
  }

  private void assertScopeUnsupported(final Runnable action) {
    ContactsException err = assertThrows(ContactsException.class, action::run);
    assertEquals(403, err.httpStatus());
    assertEquals("CONTACTS_SCOPE_UNSUPPORTED", err.code());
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

  private static ExternalContactEntity external(
      final String id,
      final String workspace,
      final String ownerUserId,
      final String scopeType,
      final String name,
      final String company,
      final String department,
      final String jobTitle,
      final String phone,
      final String email,
      final String groupName,
      final String address,
      final String remark) {
    ExternalContactEntity entity = new ExternalContactEntity();
    entity.setId(id);
    entity.setWorkspace(workspace);
    entity.setOwnerUserId(ownerUserId);
    entity.setScopeType(scopeType);
    entity.setName(name);
    entity.setCompany(company);
    entity.setDepartment(department);
    entity.setJobTitle(jobTitle);
    entity.setPhoneNumber(phone);
    entity.setEmail(email);
    entity.setGroupName(groupName);
    entity.setAddress(address);
    entity.setRemark(remark);
    entity.setCreatedAt(FIXED_NOW);
    entity.setUpdatedAt(FIXED_NOW);
    return entity;
  }

  private static ContactFavoriteEntity favorite(
      final String targetType, final String targetId, final Instant createdAt) {
    ContactFavoriteEntity entity = new ContactFavoriteEntity();
    entity.setId("fav-" + targetId);
    entity.setTargetType(targetType);
    entity.setTargetId(targetId);
    entity.setCreatedAt(createdAt);
    return entity;
  }
}
