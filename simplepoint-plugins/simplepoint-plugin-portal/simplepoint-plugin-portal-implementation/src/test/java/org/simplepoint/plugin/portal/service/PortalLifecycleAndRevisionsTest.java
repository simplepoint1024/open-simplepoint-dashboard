package org.simplepoint.plugin.portal.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.OTHER_TENANT_ID;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.TENANT_ID;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.doc;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.widget;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels;
import org.simplepoint.plugin.portal.api.PortalModels.AudienceScope;
import org.simplepoint.plugin.portal.api.PortalModels.CreatePortalCommand;
import org.simplepoint.plugin.portal.api.PortalModels.PagedResult;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudience;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudienceOrgOptionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalCapabilitiesView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDefinitionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalLayoutConfig;
import org.simplepoint.plugin.portal.api.PortalModels.PortalRevisionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalStatus;
import org.simplepoint.plugin.portal.api.PortalModels.PortalSummaryView;
import org.simplepoint.plugin.portal.api.PortalModels.UpdatePortalCommand;
import org.springframework.security.access.AccessDeniedException;

class PortalLifecycleAndRevisionsTest {

  private PortalTestHarness harness;
  private PortalServiceImpl service;

  @BeforeEach
  void setUp() {
    harness = new PortalTestHarness();
    service = harness.service();
  }

  @AfterEach
  void tearDown() {
    harness.close();
  }

  @Test
  void createDefinitionAppliesDefaultsEnforcesDuplicateCodeAndTenantQuotaLimit() {
    harness.setOwnerActor();

    // Null command -> 400.
    PortalException nullReq =
        assertThrows(PortalException.class, () -> service.createDefinition(null));
    assertEquals(400, nullReq.httpStatus());
    assertEquals("PORTAL_INVALID_REQUEST", nullReq.code());

    // Minimal creation populates defaults: priority=50, icon=AppstoreOutlined, starter doc, flags=true.
    PortalDefinitionView created =
        service.createDefinition(
            new CreatePortalCommand(
                "starter_hub",
                null,
                new LocalizedText(
                    "默认工作台", "zh-CN", Map.of("zh-CN", "默认工作台", "en-US", "Starter Hub")),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                "dir-sales"));
    assertEquals(PortalStatus.DRAFT, created.status());
    assertEquals(50, created.priority());
    assertEquals("AppstoreOutlined", created.icon());
    assertEquals("默认工作台", created.name());
    assertEquals("dir-sales", created.navDirectoryId());
    assertTrue(created.allowUserCustomization());
    assertTrue(created.showInHomeSwitcher());
    assertEquals(1, created.draftDocument().widgets().size());
    assertEquals("platform.welcome", created.draftDocument().widgets().get(0).widgetType());
    assertNull(created.publishedDocument());
    assertNull(created.publishedVersion());

    // Duplicate code check is case-insensitive -> 409 PORTAL_CODE_DUPLICATE.
    PortalException dupErr =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "STARTER_HUB",
                        "重复编码",
                        null,
                        null,
                        null,
                        null,
                        10,
                        PortalAudience.all(),
                        null,
                        true)));
    assertEquals(409, dupErr.httpStatus());
    assertEquals("PORTAL_CODE_DUPLICATE", dupErr.code());
    assertEquals("portal.error.codeDuplicate", dupErr.messageKey());

    // Fill tenant up to MAX_PORTALS_PER_TENANT (50) and verify 51st fails on both create and duplicate.
    for (int i = 1; i < PortalModels.MAX_PORTALS_PER_TENANT; i++) {
      service.createDefinition(
          new CreatePortalCommand(
              "quota_portal_" + i,
              "配额门户 " + i,
              null,
              null,
              null,
              null,
              10,
              PortalAudience.all(),
              null,
              true));
    }
    PortalException quotaCreate =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "quota_overflow",
                        "超限门户",
                        null,
                        null,
                        null,
                        null,
                        10,
                        PortalAudience.all(),
                        null,
                        true)));
    assertEquals(400, quotaCreate.httpStatus());
    assertEquals("PORTAL_TENANT_LIMIT_EXCEEDED", quotaCreate.code());

    PortalException quotaDup =
        assertThrows(PortalException.class, () -> service.duplicateDefinition(created.id()));
    assertEquals(400, quotaDup.httpStatus());
    assertEquals("PORTAL_TENANT_LIMIT_EXCEEDED", quotaDup.code());
  }

  @Test
  void listDefinitionsFiltersByStatusKeywordAndPaginatesWithClampedBounds() {
    harness.setOwnerActor();
    PortalDefinitionView p1 =
        harness.createAndPublish(
            "sales_east",
            "华东营销台",
            90,
            PortalAudience.all(),
            doc(widget("w1", "platform.welcome", true)));
    final PortalDefinitionView p2 =
        service.createDefinition(
            new CreatePortalCommand(
                "hr_portal",
                "人力运营门户",
                null,
                "包含员工销售奖金说明",
                null,
                null,
                60,
                PortalAudience.all(),
                doc(widget("w1", "platform.welcome", true)),
                true));
    PortalDefinitionView p3 =
        harness.createAndPublish(
            "rd_hub",
            "研发效能中心",
            40,
            PortalAudience.all(),
            doc(widget("w1", "platform.welcome", true)));
    service.archiveDefinition(p3.id());

    // Filter by PUBLISHED status.
    PagedResult<PortalSummaryView> publishedOnly =
        service.listDefinitions(PortalStatus.PUBLISHED, null, 0, 50);
    assertEquals(1, publishedOnly.totalElements());
    assertEquals(p1.id(), publishedOnly.content().get(0).id());

    // Filter by keyword matching code, name, or description case-insensitively.
    PagedResult<PortalSummaryView> byCode = service.listDefinitions(null, "SALES_EAST", 0, 50);
    assertEquals(1, byCode.totalElements());
    PagedResult<PortalSummaryView> byDesc = service.listDefinitions(null, "奖金", 0, 50);
    assertEquals(1, byDesc.totalElements());
    assertEquals(p2.id(), byDesc.content().get(0).id());

    // Pagination bounds: page < 0 clamped to 0, size <= 0 defaults to 50, size > 500 clamped to 500.
    PagedResult<PortalSummaryView> page0 = service.listDefinitions(null, null, -3, 2);
    assertEquals(0, page0.page());
    assertEquals(2, page0.size());
    assertEquals(3, page0.totalElements());
    assertEquals(2, page0.totalPages());
    assertTrue(page0.hasNext());

    PagedResult<PortalSummaryView> page1 = service.listDefinitions(null, null, 1, 2);
    assertEquals(1, page1.content().size());
    assertFalse(page1.hasNext());

    PagedResult<PortalSummaryView> outOfRange = service.listDefinitions(null, null, 9, 2);
    assertTrue(outOfRange.content().isEmpty());

    PagedResult<PortalSummaryView> clampedSize = service.listDefinitions(null, null, 0, 9999);
    assertEquals(500, clampedSize.size());
    PagedResult<PortalSummaryView> defaultSize = service.listDefinitions(null, null, 0, 0);
    assertEquals(50, defaultSize.size());
  }

  @Test
  void updateDefinitionSupportsPartialUpdatesVersionConflictAndScheduleClearing() {
    harness.setOwnerActor();
    PortalDefinitionView first =
        service.createDefinition(
            new CreatePortalCommand(
                "portal_one",
                "门户一",
                null,
                "初始描述",
                null,
                "HomeOutlined",
                50,
                PortalAudience.all(),
                doc(widget("w1", "platform.welcome", true)),
                true));
    service.createDefinition(
        new CreatePortalCommand(
            "portal_two",
            "门户二",
            null,
            null,
            null,
            null,
            30,
            PortalAudience.all(),
            doc(widget("w1", "platform.welcome", true)),
            true));

    // Null update command -> 400.
    PortalException nullCmd =
        assertThrows(PortalException.class, () -> service.updateDefinition(first.id(), null));
    assertEquals(400, nullCmd.httpStatus());

    // Optimistic lock mismatch -> 409 PORTAL_VERSION_CONFLICT.
    PortalException versionErr =
        assertThrows(
            PortalException.class,
            () ->
                service.updateDefinition(
                    first.id(),
                    new UpdatePortalCommand(
                        null, null, null, null, null, null, 80, null, null, null, 999L)));
    assertEquals(409, versionErr.httpStatus());
    assertEquals("PORTAL_VERSION_CONFLICT", versionErr.code());
    assertEquals("portal.error.versionConflict", versionErr.messageKey());

    // Renaming code to another existing portal's code -> 409 PORTAL_CODE_DUPLICATE.
    PortalException dupCode =
        assertThrows(
            PortalException.class,
            () ->
                service.updateDefinition(
                    first.id(),
                    new UpdatePortalCommand(
                        "portal_two", null, null, null, null, null, null, null, null, null, null)));
    assertEquals(409, dupCode.httpStatus());
    assertEquals("PORTAL_CODE_DUPLICATE", dupCode.code());

    // Full partial update: rename code, blank icon resets to AppstoreOutlined, set window, toggle flags.
    Instant from = Instant.parse("2026-12-01T00:00:00Z");
    Instant to = Instant.parse("2026-12-31T23:59:59Z");
    PortalDefinitionView updated =
        service.updateDefinition(
            first.id(),
            new UpdatePortalCommand(
                "portal_one_renamed",
                "更新后的门户",
                new LocalizedText(
                    "更新后的门户", "zh-CN", Map.of("zh-CN", "更新后的门户", "en-US", "Updated Portal")),
                "更新描述",
                null,
                "   ",
                95,
                new PortalAudience(AudienceScope.TARGETED, List.of("Sales"), List.of(), true),
                doc(widget("w1", "platform.welcome", true), widget("w2", "personal.overview", false)),
                false,
                from,
                to,
                false,
                first.version(),
                false,
                "dir-new"));
    assertEquals("portal_one_renamed", updated.code());
    assertEquals("更新后的门户", updated.name());
    assertEquals("AppstoreOutlined", updated.icon());
    assertEquals(95, updated.priority());
    assertEquals(AudienceScope.TARGETED, updated.audience().scope());
    assertFalse(updated.allowUserCustomization());
    assertFalse(updated.showInHomeSwitcher());
    assertEquals("dir-new", updated.navDirectoryId());
    assertEquals(from, updated.effectiveFrom());
    assertEquals(to, updated.effectiveTo());

    // Clear effective window via clearEffectiveWindow=true.
    PortalDefinitionView cleared =
        service.updateDefinition(
            first.id(),
            new UpdatePortalCommand(
                null, null, null, null, null, null, null, null, null, null, null, null, true,
                updated.version(), null, null));
    assertNull(cleared.effectiveFrom());
    assertNull(cleared.effectiveTo());
  }

  @Test
  void publishRejectsEmptyAndIncompleteWidgetsWhileDraftAllowsUnboundTargets() {
    harness.setOwnerActor();

    // Empty widget document allowed in DRAFT, rejected on publish with PORTAL_PUBLISH_EMPTY.
    PortalDefinitionView emptyDraft =
        service.createDefinition(
            new CreatePortalCommand(
                "empty_draft",
                "空画布草稿",
                null,
                null,
                null,
                null,
                20,
                PortalAudience.all(),
                new PortalDocument(PortalModels.CONTRACT_VERSION, PortalLayoutConfig.defaults(), List.of()),
                true));
    PortalException emptyPub =
        assertThrows(PortalException.class, () -> service.publishDefinition(emptyDraft.id()));
    assertEquals(400, emptyPub.httpStatus());
    assertEquals("PORTAL_PUBLISH_EMPTY", emptyPub.code());
    assertEquals("portal.error.publishEmpty", emptyPub.messageKey());

    // Draft with analytics.dashboard missing dashboardId saves cleanly, fails on publish!
    PortalDefinitionView incompleteDraft =
        service.createDefinition(
            new CreatePortalCommand(
                "incomplete_analytics",
                "待绑定驾驶舱门户",
                null,
                null,
                null,
                null,
                40,
                PortalAudience.all(),
                doc(widget("w_ana", "analytics.dashboard", false, Map.of())),
                true));
    PortalException missingDash =
        assertThrows(PortalException.class, () -> service.publishDefinition(incompleteDraft.id()));
    assertEquals(400, missingDash.httpStatus());
    assertEquals("PORTAL_ANALYTICS_DASHBOARD_REQUIRED", missingDash.code());
  }

  @Test
  void duplicateArchiveDeleteAndRevisionRollbackEnforceLifecycleAndPermissions() {
    harness.setOwnerActor();
    PortalDefinitionView original =
        service.createDefinition(
            new CreatePortalCommand(
                "exec_portal",
                "高管门户",
                new LocalizedText("高管门户", "zh-CN", Map.of("zh-CN", "高管门户", "en-US", "Exec Hub")),
                "描述",
                null,
                "CrownOutlined",
                90,
                PortalAudience.all(),
                doc(widget("w1", "platform.welcome", true)),
                true));
    PortalDefinitionView pub1 = service.publishDefinition(original.id());
    assertEquals(1, pub1.publishedVersion());

    // Update draft and publish v2 with custom summary.
    service.updateDefinition(
        original.id(),
        new UpdatePortalCommand(
            null,
            null,
            null,
            null,
            null,
            null,
            60,
            new PortalAudience(AudienceScope.TARGETED, List.of("Exec"), List.of(), true),
            doc(
                widget("w1", "platform.welcome", true),
                widget("w2", "personal.notifications", false)),
            false,
            pub1.version()));
    PortalDefinitionView pub2 = service.publishDefinition(original.id(), "新增通知栏");
    assertEquals(2, pub2.publishedVersion());

    List<PortalRevisionView> revisions = service.listRevisions(original.id());
    assertEquals(2, revisions.size());
    assertEquals("新增通知栏", revisions.get(0).summary());
    assertEquals(2, revisions.get(0).widgetCount());
    assertEquals("发布 v1", revisions.get(1).summary());
    assertEquals(1, revisions.get(1).widgetCount());

    // Member with ONLY portal.manage.revisions can rollback to DRAFT (publish=false), NOT publish=true!
    harness.setTenantActor(
        "rev-operator",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Auditor"),
        Set.of("portal.manage.revisions"),
        "org-hq");
    PortalRevisionView v1Rev = revisions.get(1);
    PortalDefinitionView draftRollback = service.rollbackRevision(original.id(), v1Rev.id(), false);
    assertEquals(2, draftRollback.publishedVersion());
    assertEquals(1, draftRollback.draftDocument().widgets().size());
    assertEquals(2, draftRollback.publishedDocument().widgets().size());
    assertEquals(90, draftRollback.priority());
    assertTrue(draftRollback.allowUserCustomization());

    assertThrows(
        AccessDeniedException.class,
        () -> service.rollbackRevision(original.id(), v1Rev.id(), true));

    // Member with portal.manage.publish ONLY (missing revisions) also cannot rollback with publish=true!
    harness.setTenantActor(
        "pub-only",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Publisher"),
        Set.of("portal.manage.publish"),
        "org-hq");
    assertThrows(
        AccessDeniedException.class,
        () -> service.rollbackRevision(original.id(), v1Rev.id(), true));

    // Missing revision -> 404 PORTAL_REVISION_NOT_FOUND.
    harness.setOwnerActor();
    PortalException missingRev =
        assertThrows(
            PortalException.class,
            () -> service.rollbackRevision(original.id(), "non-existent-rev", false));
    assertEquals(404, missingRev.httpStatus());
    assertEquals("PORTAL_REVISION_NOT_FOUND", missingRev.code());

    // Duplicate generates unique _copy and _copy_2 codes with localized suffixes and DRAFT status.
    PortalDefinitionView copy1 = service.duplicateDefinition(original.id());
    assertEquals("exec_portal_copy", copy1.code());
    assertEquals("高管门户 (副本)", copy1.name());
    assertEquals("Exec Hub (Copy)", copy1.nameLocalization().translations().get("en-US"));
    assertEquals(PortalStatus.DRAFT, copy1.status());
    assertNull(copy1.publishedVersion());

    PortalDefinitionView copy2 = service.duplicateDefinition(original.id());
    assertEquals("exec_portal_copy_2", copy2.code());

    // Archiving unpublished copy does NOT call offlineGeneration (lifecycleGeneration == 0).
    service.archiveDefinition(copy1.id());
    verify(harness.managedResources, never()).offlineGeneration(eq(TENANT_ID), any(), eq(0L));

    // Deleting published original calls offlineGeneration and soft-deletes -> getDefinition 404!
    service.deleteDefinition(original.id());
    verify(harness.managedResources)
        .offlineGeneration(eq(TENANT_ID), eq("portal:" + original.id()), eq(2L));
    PortalException afterDelete =
        assertThrows(PortalException.class, () -> service.getDefinition(original.id()));
    assertEquals(404, afterDelete.httpStatus());
  }

  @Test
  void isolatesTenantsScopesAndEnforcesCapabilitiesAndMissingContextFailures() {
    // Missing AuthorizationContext -> AccessDeniedException.
    harness.setNullContext();
    assertThrows(AccessDeniedException.class, () -> service.capabilities());

    // TENANT scope missing X-Tenant-Id -> AccessDeniedException.
    harness.setContextMissingTenantId("user-no-tenant");
    assertThrows(AccessDeniedException.class, () -> service.capabilities());

    // Create portal in TENANT_ID and verify OTHER_TENANT_ID cannot read or modify it.
    harness.setOwnerActor();
    PortalDefinitionView nebulaPortal =
        harness.createAndPublish(
            "nebula_only",
            "星云专属门户",
            80,
            PortalAudience.all(),
            doc(widget("w1", "platform.welcome", true)));

    List<PortalAudienceOrgOptionView> orgs = service.audienceOrganizations();
    assertEquals(4, orgs.size());

    harness.setTenantActor(
        OTHER_TENANT_ID,
        "orion-owner",
        AuthorizationActorRole.TENANT_OWNER,
        List.of("Owner"),
        Set.of("portal.manage"),
        null);
    PortalException crossTenant =
        assertThrows(PortalException.class, () -> service.getDefinition(nebulaPortal.id()));
    assertEquals(404, crossTenant.httpStatus());
    assertTrue(service.listDefinitions(null, null, 0, 50).content().isEmpty());

    // Page-level "portal.manage" grants read-only list view without elevating into write actions.
    harness.setTenantActor(
        "page-viewer",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Manager"),
        Set.of("portal.manage"),
        "org-hq");
    PortalCapabilitiesView pageOnlyCaps = service.capabilities();
    assertTrue(pageOnlyCaps.manageView());
    assertFalse(pageOnlyCaps.manageCreate());
    assertFalse(pageOnlyCaps.manageEdit());
    assertFalse(pageOnlyCaps.managePublish());
    assertFalse(pageOnlyCaps.manageDelete());
    assertFalse(pageOnlyCaps.manageNavigation());

    // Explicit granular permissions unlock only the granted capabilities.
    harness.setTenantActor(
        "granular-viewer",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Viewer"),
        Set.of("portal.manage", "portal.manage.view", "portal.manage.create"),
        "org-hq");
    PortalCapabilitiesView granularCaps = service.capabilities();
    assertTrue(granularCaps.manageView());
    assertTrue(granularCaps.manageCreate());
    assertFalse(granularCaps.manageEdit());
    assertFalse(granularCaps.managePublish());
    assertFalse(granularCaps.manageNavigation());

    // SYSTEM admin: manageNavigation is false, audienceOrganizations returns empty, publish does not touch managedResources.
    harness.setScopedActor(
        "sys-admin",
        AuthorizationScopeType.SYSTEM,
        AuthorizationActorRole.SYSTEM_ADMIN,
        true,
        List.of(),
        Set.of());
    PortalCapabilitiesView sysCaps = service.capabilities();
    assertTrue(sysCaps.managePublish());
    assertFalse(sysCaps.manageNavigation());
    assertTrue(service.audienceOrganizations().isEmpty());
    PortalDefinitionView sysCreated =
        service.createDefinition(
            new CreatePortalCommand(
                "sys_pub",
                "系统发布门户",
                null,
                null,
                null,
                null,
                80,
                PortalAudience.all(),
                doc(widget("w1", "platform.welcome", true)),
                true,
                null,
                null,
                true,
                "ignored-dir"));
    assertNull(sysCreated.navDirectoryId());
    service.publishDefinition(sysCreated.id());
    verify(harness.managedResources, never()).activateGeneration(eq("__system__"), any(), any(Long.class));

    // PERSONAL workspace rejects management APIs with 403 PORTAL_SCOPE_UNSUPPORTED.
    harness.setScopedActor(
        "personal-user",
        AuthorizationScopeType.PERSONAL,
        AuthorizationActorRole.PERSONAL_OWNER,
        false,
        List.of(),
        Set.of("portal.manage"));
    PortalException personalDenied =
        assertThrows(PortalException.class, () -> service.listDefinitions(null, null, 0, 50));
    assertEquals(403, personalDenied.httpStatus());
    assertEquals("PORTAL_SCOPE_UNSUPPORTED", personalDenied.code());
    assertEquals("portal.error.scopeUnsupported", personalDenied.messageKey());
  }
}
