package org.simplepoint.plugin.portal.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.BASE_TIME;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.TENANT_ID;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.doc;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.widget;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels;
import org.simplepoint.plugin.portal.api.PortalModels.AudienceScope;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.CreatePortalCommand;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudience;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDefinitionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalLayoutConfig;
import org.simplepoint.plugin.portal.api.PortalModels.PortalNavDirectoryView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalNavPlacementItem;
import org.simplepoint.plugin.portal.api.PortalModels.PortalNavigationView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalParentDirectoryPage;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewCommand;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewResultView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewWidgetDiagnostic;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetVisibility;
import org.simplepoint.plugin.portal.api.PortalModels.SavePortalNavigationCommand;
import org.simplepoint.plugin.portal.api.PortalModels.UpdatePortalCommand;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetLayoutSpec;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetMobileSpec;
import org.simplepoint.plugin.portal.api.entity.PortalDefinitionEntity;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedNavigationCommand;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedNavigationDirectory;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedNavigationDirectoryPage;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedTenantResourceCommand;
import org.simplepoint.security.entity.ResourceType;

class PortalNavigationAndPreviewTest {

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
  void saveNavigationOrdersDirectoriesTopologicallyClearsDanglingRefsAndSyncsRevisions() {
    harness.setOwnerActor();
    final PortalDefinitionView p1 =
        harness.createAndPublish(
            "portal_sales", "营销门户", 90, PortalAudience.all(), doc(widget("w1", "platform.welcome", true)));
    final PortalDefinitionView p2 =
        harness.createAndPublish(
            "portal_hr", "人力门户", 40, PortalAudience.all(), doc(widget("w1", "platform.welcome", true)));

    // Initial getNavigation returns defaults with revision 0.
    PortalNavigationView initial = service.getNavigation();
    assertEquals("企业门户", initial.rootName());
    assertEquals("LayoutOutlined", initial.rootIcon());
    assertEquals(0L, initial.navigationRevision());
    assertTrue(initial.directories().isEmpty());
    assertEquals(2, initial.placements().size());

    // Submit child BEFORE parent (depth 4: d4 -> d3 -> d2 -> d1) and verify topological sync!
    PortalNavigationView saved =
        service.saveNavigation(
            new SavePortalNavigationCommand(
                "集团门户导航",
                new LocalizedText("集团门户导航", "zh-CN", Map.of("zh-CN", "集团门户导航", "en-US", "Group Portals")),
                "AppstoreOutlined",
                "tenant.workspace.root",
                List.of(
                    new PortalNavDirectoryView("d4", "d3", "team_east", "华东团队", null, "TeamOutlined", 40),
                    new PortalNavDirectoryView("d2", "d1", "dept_sales", "营销中心", null, "ShopOutlined", 20),
                    new PortalNavDirectoryView("d3", "d2", "region_east", "华东大区", null, null, 30),
                    new PortalNavDirectoryView("d1", null, "biz_group", "业务条线", null, "FolderOutlined", 10)),
                List.of(
                    new PortalNavPlacementItem(p1.id(), "d4", 5),
                    new PortalNavPlacementItem(p2.id(), "d1", null))));

    assertEquals(1L, saved.navigationRevision());
    assertEquals("集团门户导航", saved.rootName());
    assertEquals("tenant.workspace.root", saved.tenantParentCode());
    assertEquals(4, saved.directories().size());

    ArgumentCaptor<ManagedNavigationCommand> cmdCaptor =
        ArgumentCaptor.forClass(ManagedNavigationCommand.class);
    verify(harness.managedResources).applyNavigation(cmdCaptor.capture());
    ManagedNavigationCommand navCmd = cmdCaptor.getValue();
    assertEquals(1L, navCmd.revision());
    assertEquals("tenant.workspace.root", navCmd.tenantParentCode());
    // Root directory first, then d1 -> d2 -> d3 -> d4 in strict parent-before-child order!
    List<String> syncedDirKeys =
        navCmd.directories().stream().map(ManagedNavigationCommand.Directory::managedKey).toList();
    assertEquals(
        List.of("portal:root", "portal:dir:d1", "portal:dir:d2", "portal:dir:d3", "portal:dir:d4"),
        syncedDirKeys);
    assertEquals(2, navCmd.pages().size());
    ManagedNavigationCommand.Page p1Page =
        navCmd.pages().stream()
            .filter(pg -> ("portal:" + p1.id()).equals(pg.managedKey()))
            .findFirst()
            .orElseThrow();
    assertEquals("portal:dir:d4", p1Page.parentKey());
    assertEquals(5, p1Page.sort());

    // Re-publishing p1 AFTER navigationRevision > 0 mounts it under portal:dir:d4 with navRevision=1L!
    service.publishDefinition(p1.id(), "目录变更后重新发布");
    ArgumentCaptor<ManagedTenantResourceCommand> prepCaptor =
        ArgumentCaptor.forClass(ManagedTenantResourceCommand.class);
    verify(harness.managedResources, atLeastOnce()).prepare(prepCaptor.capture());
    ManagedTenantResourceCommand latestP1Page =
        prepCaptor.getAllValues().stream()
            .filter(c -> ("portal:" + p1.id()).equals(c.managedKey()) && c.type() == ResourceType.PAGE)
            .reduce((first, second) -> second)
            .orElseThrow();
    assertEquals("portal:dir:d4", latestP1Page.parentManagedKey());
    assertEquals("portal:root", latestP1Page.navigationRootKey());
    assertEquals(1L, latestP1Page.navigationRevision());

    // Removing d4 clears p1's dangling navDirectoryId automatically and preserves d1's managedKey!
    PortalNavigationView shrunk =
        service.saveNavigation(
            new SavePortalNavigationCommand(
                null,
                null,
                null,
                null,
                List.of(
                    new PortalNavDirectoryView("d1", null, "biz_group", "业务条线(改)", null, null, 10),
                    new PortalNavDirectoryView(null, "d1", null, "自动编码目录", null, null, 20)),
                List.of()));
    assertEquals(2L, shrunk.navigationRevision());
    assertNull(service.getDefinition(p1.id()).navDirectoryId());
    assertEquals("d1", service.getDefinition(p2.id()).navDirectoryId());
    assertTrue(shrunk.directories().stream().anyMatch(d -> "dir_2".equals(d.code())));
  }

  @Test
  void saveNavigationRejectsCyclesDepthOverflowLimitDuplicatesAndInvalidParents() {
    harness.setOwnerActor();
    final PortalDefinitionView portal =
        harness.createAndPublish(
            "nav_target", "导航测试门户", 50, PortalAudience.all(), doc(widget("w1", "platform.welcome", true)));

    // Null command -> 400 PORTAL_NAV_INVALID.
    PortalException nullErr =
        assertThrows(PortalException.class, () -> service.saveNavigation(null));
    assertEquals(400, nullErr.httpStatus());
    assertEquals("PORTAL_NAV_INVALID", nullErr.code());

    // >50 directories -> 400 PORTAL_NAV_DIR_LIMIT.
    List<PortalNavDirectoryView> tooMany = new ArrayList<>();
    for (int i = 0; i < 51; i++) {
      tooMany.add(new PortalNavDirectoryView("id-" + i, null, "code_" + i, "目录" + i, null, null, i));
    }
    PortalException limitErr =
        assertThrows(
            PortalException.class,
            () ->
                service.saveNavigation(
                    new SavePortalNavigationCommand("门户", null, null, null, tooMany, List.of())));
    assertEquals("PORTAL_NAV_DIR_LIMIT", limitErr.code());

    // Directory ID > 64 chars -> 400 PORTAL_NAV_INVALID.
    PortalException longIdErr =
        assertThrows(
            PortalException.class,
            () ->
                service.saveNavigation(
                    new SavePortalNavigationCommand(
                        "门户",
                        null,
                        null,
                        null,
                        List.of(new PortalNavDirectoryView("a".repeat(65), null, "d1", "长ID", null, null, 1)),
                        List.of())));
    assertEquals("PORTAL_NAV_INVALID", longIdErr.code());

    // Duplicate directory ID -> 400 PORTAL_NAV_INVALID.
    PortalException dupIdErr =
        assertThrows(
            PortalException.class,
            () ->
                service.saveNavigation(
                    new SavePortalNavigationCommand(
                        "门户",
                        null,
                        null,
                        null,
                        List.of(
                            new PortalNavDirectoryView("dup", null, "code_a", "A", null, null, 1),
                            new PortalNavDirectoryView("dup", null, "code_b", "B", null, null, 2)),
                        List.of())));
    assertEquals("PORTAL_NAV_INVALID", dupIdErr.code());

    // Duplicate directory code (case-insensitive) -> 400 PORTAL_NAV_DUPLICATE_CODE.
    PortalException dupCodeErr =
        assertThrows(
            PortalException.class,
            () ->
                service.saveNavigation(
                    new SavePortalNavigationCommand(
                        "门户",
                        null,
                        null,
                        null,
                        List.of(
                            new PortalNavDirectoryView("d1", null, "Sales_Dir", "A", null, null, 1),
                            new PortalNavDirectoryView("d2", null, "sales_dir", "B", null, null, 2)),
                        List.of())));
    assertEquals("PORTAL_NAV_DUPLICATE_CODE", dupCodeErr.code());
    assertEquals("portal.error.navDuplicateCode", dupCodeErr.messageKey());

    // Missing parent -> 400 PORTAL_NAV_INVALID_PARENT.
    PortalException missingParent =
        assertThrows(
            PortalException.class,
            () ->
                service.saveNavigation(
                    new SavePortalNavigationCommand(
                        "门户",
                        null,
                        null,
                        null,
                        List.of(new PortalNavDirectoryView("d1", "ghost", "c1", "A", null, null, 1)),
                        List.of())));
    assertEquals("PORTAL_NAV_INVALID_PARENT", missingParent.code());

    // Self-cycle -> 400 PORTAL_NAV_CYCLE.
    PortalException selfCycle =
        assertThrows(
            PortalException.class,
            () ->
                service.saveNavigation(
                    new SavePortalNavigationCommand(
                        "门户",
                        null,
                        null,
                        null,
                        List.of(new PortalNavDirectoryView("d1", "d1", "c1", "A", null, null, 1)),
                        List.of())));
    assertEquals("PORTAL_NAV_CYCLE", selfCycle.code());
    assertEquals("portal.error.navCycle", selfCycle.messageKey());

    // 3-node cycle (d1 -> d2 -> d3 -> d1) -> 400 PORTAL_NAV_CYCLE.
    PortalException multiCycle =
        assertThrows(
            PortalException.class,
            () ->
                service.saveNavigation(
                    new SavePortalNavigationCommand(
                        "门户",
                        null,
                        null,
                        null,
                        List.of(
                            new PortalNavDirectoryView("d1", "d3", "c1", "A", null, null, 1),
                            new PortalNavDirectoryView("d2", "d1", "c2", "B", null, null, 2),
                            new PortalNavDirectoryView("d3", "d2", "c3", "C", null, null, 3)),
                        List.of())));
    assertEquals("PORTAL_NAV_CYCLE", multiCycle.code());

    // Depth 5 exceeds MAX_NAV_DEPTH (4) -> 400 PORTAL_NAV_MAX_DEPTH.
    PortalException tooDeep =
        assertThrows(
            PortalException.class,
            () ->
                service.saveNavigation(
                    new SavePortalNavigationCommand(
                        "门户",
                        null,
                        null,
                        null,
                        List.of(
                            new PortalNavDirectoryView("d1", null, "c1", "L1", null, null, 1),
                            new PortalNavDirectoryView("d2", "d1", "c2", "L2", null, null, 2),
                            new PortalNavDirectoryView("d3", "d2", "c3", "L3", null, null, 3),
                            new PortalNavDirectoryView("d4", "d3", "c4", "L4", null, null, 4),
                            new PortalNavDirectoryView("d5", "d4", "c5", "L5", null, null, 5)),
                        List.of())));
    assertEquals("PORTAL_NAV_MAX_DEPTH", tooDeep.code());
    assertEquals("portal.error.navMaxDepth", tooDeep.messageKey());

    // Placement referencing unknown directory -> 400 PORTAL_NAV_INVALID_PARENT.
    PortalException badPlacement =
        assertThrows(
            PortalException.class,
            () ->
                service.saveNavigation(
                    new SavePortalNavigationCommand(
                        "门户",
                        null,
                        null,
                        null,
                        List.of(new PortalNavDirectoryView("d1", null, "c1", "L1", null, null, 1)),
                        List.of(new PortalNavPlacementItem(portal.id(), "non-existent-dir", 1)))));
    assertEquals("PORTAL_NAV_INVALID_PARENT", badPlacement.code());
  }

  @Test
  void searchParentDirectoriesClampsPagingHandlesNullClientAndEnforcesTenantScope() {
    harness.setOwnerActor();
    when(harness.managedResources.navigationDirectories(
            TENANT_ID, "portal:root", "finance", 0, 100))
        .thenReturn(
            new ManagedNavigationDirectoryPage(
                List.of(
                    new ManagedNavigationDirectory(
                        "dir-1",
                        "tenant.finance",
                        "财务域",
                        new LocalizedText("财务域", "zh-CN", Map.of("zh-CN", "财务域")))),
                1L));
    PortalParentDirectoryPage clamped = service.searchParentDirectories("  finance  ", -5, 500);
    assertEquals(1L, clamped.totalElements());
    assertEquals("tenant.finance", clamped.content().get(0).code());

    // Default limit when <= 0 is 50.
    when(harness.managedResources.navigationDirectories(TENANT_ID, "portal:root", null, 10, 50))
        .thenReturn(new ManagedNavigationDirectoryPage(List.of(), 0L));
    PortalParentDirectoryPage defaulted = service.searchParentDirectories("   ", 10, 0);
    assertEquals(0L, defaulted.totalElements());

    // When managedResources client is null (unmanagedService), returns empty page cleanly.
    PortalParentDirectoryPage unmanaged =
        harness.unmanagedService().searchParentDirectories("any", 0, 20);
    assertEquals(0L, unmanaged.totalElements());

    // SYSTEM and PLATFORM scopes reject navigation endpoints with 403 PORTAL_TENANT_REQUIRED.
    harness.setScopedActor(
        "sys-admin",
        AuthorizationScopeType.SYSTEM,
        AuthorizationActorRole.SYSTEM_ADMIN,
        true,
        List.of(),
        Set.of());
    PortalException sysNavErr =
        assertThrows(PortalException.class, () -> service.getNavigation());
    assertEquals(403, sysNavErr.httpStatus());
    assertEquals("PORTAL_TENANT_REQUIRED", sysNavErr.code());
    assertEquals("portal.error.tenantRequired", sysNavErr.messageKey());
    assertThrows(PortalException.class, () -> service.searchParentDirectories(null, 0, 20));
  }

  @Test
  void previewDefinitionReportsEligibilityReasonsAndEveryWidgetDiagnosticCode() {
    harness.setOwnerActor();
    Instant pastEnd = BASE_TIME.minusSeconds(3600);
    Instant futureStart = BASE_TIME.plusSeconds(3600);

    PortalWidgetInstance mobileHiddenWidget =
        new PortalWidgetInstance(
            "w_mob_hidden",
            "personal.notifications",
            "1",
            "桌面端通知",
            null,
            null,
            null,
            new WidgetLayoutSpec(12, 220, 0),
            new WidgetMobileSpec(false, 0, MobileDisplayMode.COMPACT),
            false,
            Map.of("limit", 5),
            null,
            null);

    PortalDocument previewDoc =
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_ok", "platform.welcome", true),
                widget("w_web_only", "ops.admin-health", false, Map.of()),
                mobileHiddenWidget,
                widget(
                    "w_expired",
                    "personal.overview",
                    false,
                    Map.of(),
                    new PortalWidgetVisibility(List.of(), List.of(), true, null, pastEnd),
                    null),
                widget(
                    "w_role_only",
                    "workflow.approval-center",
                    false,
                    Map.of(),
                    new PortalWidgetVisibility(List.of("CFO"), List.of(), true, null, null),
                    null),
                widget(
                    "w_dept_only",
                    "attendance.quick-punch",
                    false,
                    Map.of(),
                    new PortalWidgetVisibility(List.of(), List.of("org-sales"), true, null, null),
                    null)));

    PortalDefinitionView created =
        service.createDefinition(
            new CreatePortalCommand(
                "preview_diag",
                "视角诊断门户",
                null,
                null,
                null,
                null,
                80,
                new PortalAudience(AudienceScope.TARGETED, List.of("Sales_director"), List.of(), true),
                previewDoc,
                true,
                futureStart,
                futureStart.plusSeconds(7200)));

    // 1. Outside schedule takes precedence over audience mismatch; null command defaults to WEB + draft.
    PortalPreviewResultView nullCmdRes = service.previewDefinition(created.id(), null);
    assertFalse(nullCmdRes.portalEligible());
    assertEquals("portal.preview.portalOutsideSchedule", nullCmdRes.ineligibleReason());
    assertEquals(6, nullCmdRes.diagnostics().size());
    assertEquals("WIDGET_SCHEDULE_INACTIVE", diagById(nullCmdRes, "w_expired").reasonCode());
    assertEquals("WIDGET_ROLE_MISMATCH", diagById(nullCmdRes, "w_role_only").reasonCode());
    assertEquals("WIDGET_AUDIENCE_MISMATCH", diagById(nullCmdRes, "w_dept_only").reasonCode());

    // 2. Clear effective window so schedule is active, test audience mismatch + MOBILE diagnostics.
    service.updateDefinition(
        created.id(),
        new UpdatePortalCommand(
            null, null, null, null, null, null, null, null, null, null, null, null, true,
            created.version(), null, null));
    PortalPreviewResultView mobileMismatch =
        service.previewDefinition(
            created.id(),
            new PortalPreviewCommand(List.of("Employee"), "org-rd", ClientType.MOBILE, true));
    assertFalse(mobileMismatch.portalEligible());
    assertEquals("portal.preview.portalAudienceMismatch", mobileMismatch.ineligibleReason());
    assertEquals("VISIBLE", diagById(mobileMismatch, "w_ok").reasonCode());
    assertEquals("CLIENT_UNSUPPORTED", diagById(mobileMismatch, "w_web_only").reasonCode());
    assertEquals("MOBILE_HIDDEN", diagById(mobileMismatch, "w_mob_hidden").reasonCode());
    assertEquals("WIDGET_SCHEDULE_INACTIVE", diagById(mobileMismatch, "w_expired").reasonCode());
    assertEquals("WIDGET_ROLE_MISMATCH", diagById(mobileMismatch, "w_role_only").reasonCode());
    assertEquals("WIDGET_AUDIENCE_MISMATCH", diagById(mobileMismatch, "w_dept_only").reasonCode());
    assertEquals(1, mobileMismatch.resolvedDocument().widgets().size());

    // 3. Matching role + sub-department org-sales-east makes portal eligible and shows w_dept_only + w_role_only!
    PortalPreviewResultView matchedWeb =
        service.previewDefinition(
            created.id(),
            new PortalPreviewCommand(
                List.of("ROLE_sales_director", "CFO"), "org-sales-east", ClientType.WEB, true));
    assertTrue(matchedWeb.portalEligible());
    assertNull(matchedWeb.ineligibleReason());
    assertEquals("VISIBLE", diagById(matchedWeb, "w_role_only").reasonCode());
    assertEquals("VISIBLE", diagById(matchedWeb, "w_dept_only").reasonCode());
    assertEquals(5, matchedWeb.resolvedDocument().widgets().size());

    // 4. Publish and edit draft -> verify useDraft=false previews published snapshot, not newer draft!
    PortalDefinitionView published = service.publishDefinition(created.id());
    service.updateDefinition(
        created.id(),
        new UpdatePortalCommand(
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            doc(widget("w_ok", "platform.welcome", true)),
            null,
            published.version()));
    PortalPreviewResultView publishedPreview =
        service.previewDefinition(
            created.id(),
            new PortalPreviewCommand(List.of("Sales_director"), "org-sales", ClientType.WEB, false));
    assertEquals(6, publishedPreview.diagnostics().size());
    PortalPreviewResultView draftPreview =
        service.previewDefinition(
            created.id(),
            new PortalPreviewCommand(List.of("Sales_director"), "org-sales", ClientType.WEB, true));
    assertEquals(1, draftPreview.diagnostics().size());

    // 5. Stored legacy widget outside current scope reports SCOPE_UNSUPPORTED in preview.
    harness.setScopedActor(
        "sys-admin",
        AuthorizationScopeType.SYSTEM,
        AuthorizationActorRole.SYSTEM_ADMIN,
        true,
        List.of(),
        Set.of());
    PortalDefinitionView sysPortal =
        service.createDefinition(
            new CreatePortalCommand(
                "sys_scope_diag",
                "系统预览诊断",
                null,
                null,
                null,
                null,
                50,
                PortalAudience.all(),
                doc(widget("w_ok", "platform.welcome", true)),
                true));
    PortalDefinitionEntity rawEntity = harness.definitions.get(sysPortal.id());
    rawEntity.setDraftDocumentJson(
        "{\"contractVersion\":\"portal.v1\",\"layout\":{\"columns\":24,\"rowHeight\":72,\"gap\":16},"
            + "\"widgets\":[{\"instanceId\":\"w_tenant_only\",\"widgetType\":\"attendance.quick-punch\","
            + "\"widgetVersion\":\"1\",\"title\":\"打卡\",\"layout\":{\"span\":12,\"order\":0},"
            + "\"mobile\":{\"visible\":true,\"order\":0,\"mode\":\"FULL\"},\"locked\":false,\"config\":{}}]}");
    PortalPreviewResultView scopeDiag =
        service.previewDefinition(
            sysPortal.id(), new PortalPreviewCommand(List.of(), null, ClientType.WEB, true));
    assertEquals("SCOPE_UNSUPPORTED", diagById(scopeDiag, "w_tenant_only").reasonCode());
    assertTrue(scopeDiag.resolvedDocument().widgets().isEmpty());
  }

  private static PortalPreviewWidgetDiagnostic diagById(
      final PortalPreviewResultView result, final String instanceId) {
    return result.diagnostics().stream()
        .filter(d -> instanceId.equals(d.instanceId()))
        .findFirst()
        .orElseThrow();
  }
}
