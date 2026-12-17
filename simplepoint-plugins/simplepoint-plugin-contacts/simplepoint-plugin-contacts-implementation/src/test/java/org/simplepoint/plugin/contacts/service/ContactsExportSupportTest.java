package org.simplepoint.plugin.contacts.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactsExportResult;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactView;
import org.simplepoint.plugin.contacts.api.ContactsModels.FieldVisibility;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.simplepoint.plugin.contacts.api.entity.ContactMemberProfileEntity;
import org.simplepoint.plugin.contacts.api.entity.ExternalContactEntity;
import org.simplepoint.plugin.contacts.repository.ContactsRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class ContactsExportSupportTest {

  private static final Instant FIXED_NOW = Instant.parse("2026-12-14T08:00:00Z");

  private ContactsRepository repository;
  private ContactsDirectory directory;
  private ContactsServiceImpl service;
  private ContactsExportSupport exportSupport;
  private MockedStatic<AuthorizationContextHolder> holderMock;

  @BeforeEach
  void setUp() {
    repository = mock(ContactsRepository.class);
    directory = mock(ContactsDirectory.class);
    service = new ContactsServiceImpl(repository, directory, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
    exportSupport = new ContactsExportSupport();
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
  void safeCsvNeutralizesAllSpreadsheetFormulaPrefixesAndQuotesSpecialChars() {
    assertEquals("", ContactsExportSupport.safeCsv(null));
    assertEquals("", ContactsExportSupport.safeCsv(""));
    assertEquals("Alice", ContactsExportSupport.safeCsv("Alice"));
    assertEquals("'=SUM(A1:A2)", ContactsExportSupport.safeCsv("=SUM(A1:A2)"));
    assertEquals("'+8613800138000", ContactsExportSupport.safeCsv("+8613800138000"));
    assertEquals("'-cmd|' /C calc'", ContactsExportSupport.safeCsv("-cmd|' /C calc'"));
    assertEquals("'@IMPORTXML()", ContactsExportSupport.safeCsv("@IMPORTXML()"));
    assertEquals("'\tTAB", ContactsExportSupport.safeCsv("\tTAB"));
    assertEquals("\"'\rCR\"", ContactsExportSupport.safeCsv("\rCR"));
    assertEquals("\"Acme, Inc.\"", ContactsExportSupport.safeCsv("Acme, Inc."));
    assertEquals("\"Bob \"\"The Boss\"\"\"", ContactsExportSupport.safeCsv("Bob \"The Boss\""));
    assertEquals("\"line1\nline2\"", ContactsExportSupport.safeCsv("line1\nline2"));
    assertEquals("\"'=1+1,\"\"x\"\"\"", ContactsExportSupport.safeCsv("=1+1,\"x\""));
  }

  @Test
  void safeVcardEscapesDelimitersAndStripsControlCharactersToPreventPropertyInjection() {
    assertEquals("", ContactsExportSupport.safeVcard(null));
    assertEquals("", ContactsExportSupport.safeVcard(""));
    assertEquals("Acme\\, Inc.\\; Dept\\\\1", ContactsExportSupport.safeVcard("Acme, Inc.; Dept\\1"));
    assertEquals("Alice  TEL:999", ContactsExportSupport.safeVcard("Alice\r\nTEL:999"));
    assertEquals("Clean Name", ContactsExportSupport.safeVcard("\u0000Clean\u0007Name\n"));
    assertEquals("Clean Name", ContactsExportSupport.safeVcard("\u0000Clean\tName\r\n"));
  }

  @Test
  void exportRejectsUnsupportedFormatAndScopeBeforeTouchingDirectory() {
    ContactsException badFmt =
        assertThrows(
            ContactsException.class,
            () -> service.exportContacts("xlsx", "organization", null, null));
    assertEquals(400, badFmt.httpStatus());
    assertEquals("CONTACTS_INVALID_EXPORT_FORMAT", badFmt.code());

    ContactsException badScope =
        assertThrows(
            ContactsException.class, () -> service.exportContacts("csv", "favorites", null, null));
    assertEquals(400, badScope.httpStatus());
    assertEquals("CONTACTS_INVALID_EXPORT_SCOPE", badScope.code());
  }

  @Test
  void exportEnforcesWorkspaceScopePermissions() {
    setScope("u-1", AuthorizationScopeType.PLATFORM, null, "ROLE_Administrator");
    ContactsException platformOrgErr =
        assertThrows(
            ContactsException.class,
            () -> service.exportContacts("csv", "organization", null, null));
    assertEquals(403, platformOrgErr.httpStatus());
    assertEquals("CONTACTS_SCOPE_UNSUPPORTED", platformOrgErr.code());

    ContactsException platformExtErr =
        assertThrows(
            ContactsException.class, () -> service.exportContacts("vcard", "external", null, null));
    assertEquals(403, platformExtErr.httpStatus());
    assertEquals("CONTACTS_SCOPE_UNSUPPORTED", platformExtErr.code());

    setScope("u-1", AuthorizationScopeType.PERSONAL, "t-p", "ROLE_User");
    when(directory.findTenant("t-p"))
        .thenReturn(Optional.of(new TenantSummary("t-p", "Personal", "PERSONAL", null, "u-1")));

    ContactsException personalOrgErr =
        assertThrows(
            ContactsException.class, () -> service.exportContacts(null, null, null, null));
    assertEquals(403, personalOrgErr.httpStatus());
    assertEquals("CONTACTS_ORG_DIRECTORY_UNAVAILABLE", personalOrgErr.code());
  }

  @Test
  void organizationExportRespectsPrivacyAcrossCsvAndVcardForViewerAndSelf() {
    setScope("u-self", AuthorizationScopeType.TENANT, "t-org", "ROLE_User");
    when(directory.findTenant("t-org"))
        .thenReturn(Optional.of(new TenantSummary("t-org", "Acme", "ORGANIZATION", null, "u-owner")));
    when(directory.listEnabledOrganizations("t-org"))
        .thenReturn(List.of(new OrganizationNode("org-1", "研发,中心", "RD", null, "DEPT", null, 1, null, 2L)));
    MemberSnapshot self =
        new MemberSnapshot(
            "u-self", "Self User", null, null, "self@acme.com", "13800001111", "org-1", "研发,中心", "INTERNAL");
    MemberSnapshot peer =
        new MemberSnapshot(
            "u-peer", "Peer User", null, null, "peer@acme.com", "13900002222", "org-1", "研发,中心", "INTERNAL");
    when(directory.listActiveMembers("t-org")).thenReturn(List.of(self, peer));

    ContactMemberProfileEntity selfProf = new ContactMemberProfileEntity();
    selfProf.setUserId("u-self");
    selfProf.setPhoneVisibility(FieldVisibility.MASKED.name());
    selfProf.setEmailVisibility(FieldVisibility.HIDDEN.name());
    selfProf.setJobTitle("架构师;后端");
    selfProf.setEmployeeNo("E01");
    selfProf.setWorkLocation("北京");

    ContactMemberProfileEntity peerProf = new ContactMemberProfileEntity();
    peerProf.setUserId("u-peer");
    peerProf.setPhoneVisibility(FieldVisibility.MASKED.name());
    peerProf.setEmailVisibility(FieldVisibility.HIDDEN.name());
    peerProf.setJobTitle("");
    peerProf.setEmployeeNo("E02");

    when(repository.findProfilesByTenant("t-org")).thenReturn(List.of(selfProf, peerProf));
    when(repository.findFavorites("TENANT:t-org", "u-self")).thenReturn(List.of());

    // Blank format/scope defaults to csv + organization
    ContactsExportResult csv = service.exportContacts("  ", " ", null, null);
    assertEquals("contacts-organization.csv", csv.fileName());
    assertEquals("text/csv; charset=UTF-8", csv.contentType());
    // Peer's MASKED phone and HIDDEN email must be omitted (not even masked string in phone column)
    assertFalse(csv.body().contains("13900002222"));
    assertFalse(csv.body().contains("139****2222"));
    assertFalse(csv.body().contains("peer@acme.com"));
    // Self's own phone/email ARE visible to self in CSV
    assertTrue(csv.body().contains("13800001111"));
    assertTrue(csv.body().contains("self@acme.com"));
    // Org name with comma is quoted
    assertTrue(csv.body().contains("\"研发,中心\""));

    // vCard requires BOTH visible AND FieldVisibility.VISIBLE, so self's MASKED phone / HIDDEN email are omitted
    ContactsExportResult vcf = service.exportContacts(" VCARD ", " ORGANIZATION ", null, null);
    assertEquals("contacts-organization.vcf", vcf.fileName());
    assertEquals("text/vcard; charset=UTF-8", vcf.contentType());
    assertTrue(vcf.body().contains("ORG:研发\\,中心\r\n"));
    assertTrue(vcf.body().contains("TITLE:架构师\\;后端\r\n"));
    assertFalse(vcf.body().contains("TEL;"));
    assertFalse(vcf.body().contains("EMAIL;"));
  }

  @Test
  void externalExportGeneratesCsvAndVcardWithFormulaSafetyAndOptionalFields() {
    setScope("u-1", AuthorizationScopeType.PERSONAL, "t-p", "ROLE_User");
    when(directory.findTenant("t-p"))
        .thenReturn(Optional.of(new TenantSummary("t-p", "Personal", "PERSONAL", null, "u-1")));

    ExternalContactEntity full = new ExternalContactEntity();
    full.setId("ext-1");
    full.setWorkspace("PERSONAL:t-p");
    full.setOwnerUserId("u-1");
    full.setScopeType("PERSONAL");
    full.setName("=VIP,Client");
    full.setCompany("Partner;Co");
    full.setDepartment("商务");
    full.setJobTitle("总监\nVP");
    full.setPhoneNumber("+8613911112222");
    full.setEmail("vip@partner.cn");
    full.setGroupName("客户");
    full.setAddress("上海,浦东");
    full.setCreatedAt(FIXED_NOW);
    full.setUpdatedAt(FIXED_NOW);

    ExternalContactEntity minimal = new ExternalContactEntity();
    minimal.setId("ext-2");
    minimal.setWorkspace("PERSONAL:t-p");
    minimal.setOwnerUserId("u-1");
    minimal.setScopeType("PERSONAL");
    minimal.setName("Minimal");
    minimal.setCreatedAt(FIXED_NOW);
    minimal.setUpdatedAt(FIXED_NOW);

    when(repository.findAccessibleExternalContacts("PERSONAL:t-p", "u-1", false))
        .thenReturn(List.of(full, minimal));
    when(repository.findFavorites("PERSONAL:t-p", "u-1")).thenReturn(List.of());

    ContactsExportResult csv = service.exportContacts("csv", "external", null, null);
    assertEquals("contacts-external.csv", csv.fileName());
    assertEquals("text/csv; charset=UTF-8", csv.contentType());
    assertTrue(csv.body().startsWith("\uFEFF姓名,公司,部门,职位,电话,邮箱,分组,地址,范围\r\n"));
    assertTrue(csv.body().contains("\"'=VIP,Client\""));
    assertTrue(csv.body().contains("'+8613911112222"));
    assertTrue(csv.body().contains("\"上海,浦东\""));
    assertTrue(csv.body().contains("Minimal,,,,,,,,PERSONAL\r\n"));

    ContactsExportResult vcf = service.exportContacts("vcard", "external", null, null);
    assertEquals("contacts-external.vcf", vcf.fileName());
    assertEquals("text/vcard; charset=UTF-8", vcf.contentType());
    assertTrue(vcf.body().contains("FN:=VIP\\,Client\r\n"));
    assertTrue(vcf.body().contains("ORG:Partner\\;Co\r\n"));
    assertTrue(vcf.body().contains("TITLE:总监 VP\r\n"));
    assertTrue(vcf.body().contains("TEL;TYPE=CELL:+8613911112222\r\n"));
    assertTrue(vcf.body().contains("EMAIL;TYPE=WORK:vip@partner.cn\r\n"));
    // Minimal contact has no ORG/TITLE/TEL/EMAIL
    assertTrue(vcf.body().contains("BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Minimal\r\nEND:VCARD\r\n"));
  }

  @Test
  void exportBoundsMultiPageCollectionAtFourPagesMaximum() {
    AtomicInteger orgPagesFetched = new AtomicInteger(0);
    ContactsExportResult orgResult =
        exportSupport.exportContacts(
            "csv",
            "organization",
            null,
            null,
            (orgId, includeSub, kw, favOnly, page, size) -> {
              orgPagesFetched.incrementAndGet();
              List<ContactMemberView> batch = new ArrayList<>(size);
              for (int i = 0; i < size; i++) {
                batch.add(
                    new ContactMemberView(
                        "u-" + page + "-" + i,
                        "User " + page + "-" + i,
                        null,
                        null,
                        "org-1",
                        "Dept",
                        false,
                        null,
                        null,
                        null,
                        null,
                        FieldVisibility.VISIBLE,
                        false,
                        null,
                        FieldVisibility.VISIBLE,
                        false,
                        false,
                        false,
                        "INTERNAL"));
              }
              return new PagedResult<>(batch, page, size, 3000L, 6, true);
            },
            (kw, grp, sc, favOnly, page, size) -> new PagedResult<>(List.of(), 0, size, 0L, 0, false));

    assertEquals(4, orgPagesFetched.get());
    long orgRowCount = orgResult.body().lines().count() - 1;
    assertEquals(2000L, orgRowCount);

    AtomicInteger extPagesFetched = new AtomicInteger(0);
    ContactsExportResult extResult =
        exportSupport.exportContacts(
            "csv",
            "external",
            null,
            null,
            (orgId, includeSub, kw, favOnly, page, size) ->
                new PagedResult<>(List.of(), 0, size, 0L, 0, false),
            (kw, grp, sc, favOnly, page, size) -> {
              extPagesFetched.incrementAndGet();
              int count = page == 0 ? size : 10;
              List<ExternalContactView> batch = new ArrayList<>(count);
              for (int i = 0; i < count; i++) {
                batch.add(
                    new ExternalContactView(
                        "ext-" + page + "-" + i,
                        null,
                        "u-1",
                        "Ext " + page + "-" + i,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        false,
                        true,
                        FIXED_NOW,
                        FIXED_NOW));
              }
              return new PagedResult<>(batch, page, size, 510L, 2, page == 0);
            });

    assertEquals(2, extPagesFetched.get());
    long extRowCount = extResult.body().lines().count() - 1;
    assertEquals(510L, extRowCount);

    // Organization export breaks early on short batch even if totalElements is larger;
    // External export caps at MAX_EXPORT_PAGES (4 full pages = 2000 rows)
    AtomicInteger shortOrgPages = new AtomicInteger(0);
    ContactsExportResult shortOrg =
        exportSupport.exportContacts(
            "vcard",
            "organization",
            null,
            null,
            (orgId, includeSub, kw, favOnly, page, size) -> {
              shortOrgPages.incrementAndGet();
              return new PagedResult<>(
                  List.of(
                      new ContactMemberView(
                          "u-vis",
                          "Visible User",
                          null,
                          null,
                          null,
                          null,
                          false,
                          "PM",
                          null,
                          null,
                          "13800138000",
                          FieldVisibility.VISIBLE,
                          true,
                          "vis@acme.com",
                          FieldVisibility.VISIBLE,
                          true,
                          false,
                          false,
                          "INTERNAL"),
                      new ContactMemberView(
                          "u-blank",
                          "Blank Fields",
                          null,
                          null,
                          null,
                          "   ",
                          false,
                          null,
                          null,
                          null,
                          "   ",
                          FieldVisibility.VISIBLE,
                          true,
                          "   ",
                          FieldVisibility.VISIBLE,
                          true,
                          false,
                          false,
                          "INTERNAL"),
                      new ContactMemberView(
                          "u-null-contact",
                          "Null Contact",
                          null,
                          null,
                          null,
                          "Ops",
                          false,
                          null,
                          null,
                          null,
                          null,
                          FieldVisibility.VISIBLE,
                          true,
                          null,
                          FieldVisibility.VISIBLE,
                          true,
                          false,
                          false,
                          "INTERNAL")),
                  page,
                  size,
                  999L,
                  2,
                  true);
            },
            (kw, grp, sc, favOnly, page, size) -> new PagedResult<>(List.of(), 0, size, 0L, 0, false));
    assertEquals(1, shortOrgPages.get());
    assertTrue(shortOrg.body().contains("TEL;TYPE=WORK,VOICE:13800138000\r\n"));
    assertTrue(shortOrg.body().contains("EMAIL;TYPE=WORK:vis@acme.com\r\n"));
    assertFalse(shortOrg.body().contains("ORG:   "));

    AtomicInteger cappedExtPages = new AtomicInteger(0);
    ContactsExportResult cappedExt =
        exportSupport.exportContacts(
            "vcard",
            "external",
            null,
            null,
            (orgId, includeSub, kw, favOnly, page, size) ->
                new PagedResult<>(List.of(), 0, size, 0L, 0, false),
            (kw, grp, sc, favOnly, page, size) -> {
              cappedExtPages.incrementAndGet();
              List<ExternalContactView> batch = new ArrayList<>(size);
              for (int i = 0; i < size; i++) {
                batch.add(
                    new ExternalContactView(
                        "ext-cap-" + page + "-" + i,
                        null,
                        "u-1",
                        "Capped " + i,
                        "   ",
                        null,
                        "   ",
                        "   ",
                        "   ",
                        null,
                        null,
                        null,
                        false,
                        true,
                        FIXED_NOW,
                        FIXED_NOW));
              }
              return new PagedResult<>(batch, page, size, 3000L, 6, true);
            });
    assertEquals(4, cappedExtPages.get());
    assertFalse(cappedExt.body().contains("ORG:"));
    assertFalse(cappedExt.body().contains("TITLE:"));
    assertFalse(cappedExt.body().contains("TEL;"));
    assertFalse(cappedExt.body().contains("EMAIL;"));

    // External export also breaks on short batch when totalElements is larger than returned slice
    AtomicInteger shortExtPages = new AtomicInteger(0);
    exportSupport.exportContacts(
        "csv",
        "external",
        null,
        null,
        (orgId, includeSub, kw, favOnly, page, size) ->
            new PagedResult<>(List.of(), 0, size, 0L, 0, false),
        (kw, grp, sc, favOnly, page, size) -> {
          shortExtPages.incrementAndGet();
          return new PagedResult<>(List.of(), page, size, 100L, 1, false);
        });
    assertEquals(1, shortExtPages.get());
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
}
