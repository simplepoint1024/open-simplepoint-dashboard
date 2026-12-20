package org.simplepoint.plugin.portal.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.BASE_TIME;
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
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels;
import org.simplepoint.plugin.portal.api.PortalModels.ActivePortalBundleView;
import org.simplepoint.plugin.portal.api.PortalModels.AudienceScope;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.CreatePortalCommand;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudience;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDefinitionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalSwitchOptionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetVisibility;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;

class PortalAudienceAndRuntimeTest {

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
  void targetsDirectDepartmentStrictlyWhenIncludeSubDepartmentsIsFalse() {
    harness.setOwnerActor();
    harness.createAndPublish(
        "dept_strict",
        "销售本部专属门户",
        90,
        new PortalAudience(AudienceScope.TARGETED, List.of(), List.of("org-sales"), false),
        doc(widget("w1", "platform.welcome", true)));
    harness.createAndPublish(
        "dept_cascade",
        "销售全条线门户",
        60,
        new PortalAudience(AudienceScope.TARGETED, List.of(), List.of("org-sales"), true),
        doc(widget("w1", "platform.welcome", true)));

    // Sub-department member matches cascading portal ONLY, not direct-only portal.
    harness.setTenantActor(
        "east-rep",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.switch"),
        "org-sales-east");
    ActivePortalBundleView eastBundle = service.activePortal(ClientType.WEB, null);
    assertEquals(List.of("dept_cascade"), codes(eastBundle));
    assertEquals("dept_cascade", eastBundle.activePortal().code());

    // Direct department member matches both, ordered by priority DESC.
    harness.setTenantActor(
        "sales-hq",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.switch"),
        "org-sales");
    ActivePortalBundleView hqBundle = service.activePortal(ClientType.WEB, null);
    assertEquals(List.of("dept_strict", "dept_cascade"), codes(hqBundle));

    // Member without active org snapshot matches neither and gets fallback.
    harness.setTenantActor(
        "no-org-user",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.switch"),
        null);
    ActivePortalBundleView noOrgBundle = service.activePortal(ClientType.WEB, null);
    assertTrue(noOrgBundle.fallback());
  }

  @Test
  void handlesAllScopeWithDepartmentFilterAndCyclicOrganizationGraphSafely() {
    when(harness.directory.listEnabledOrganizations(TENANT_ID))
        .thenReturn(
            List.of(
                new OrganizationNode("org-a", "A", "A", "org-b", "DEPT", null, 1, null, 1),
                new OrganizationNode("org-b", "B", "B", "org-a", "DEPT", null, 2, null, 2)));

    harness.setOwnerActor();
    harness.createAndPublish(
        "all_scoped_dept",
        "特定部门全员门户",
        70,
        new PortalAudience(AudienceScope.ALL, List.of(), List.of("org-b"), true),
        doc(widget("w1", "platform.welcome", true)));

    harness.setTenantActor(
        "emp-a",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of(),
        Set.of("portal.runtime.switch"),
        "org-a");
    ActivePortalBundleView matched = service.activePortal(ClientType.WEB, null);
    assertFalse(matched.fallback());
    assertEquals("all_scoped_dept", matched.activePortal().code());

    // Unrelated org-rd is excluded even though audience scope is ALL (dept filter applies).
    harness.setTenantActor(
        "emp-rd",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of(),
        Set.of("portal.runtime.switch"),
        "org-rd");
    assertTrue(service.activePortal(ClientType.WEB, null).fallback());
  }

  @Test
  void matchesRolesCaseInsensitivelyWithRolePrefixFromSecurityContext() {
    harness.setOwnerActor();
    harness.createAndPublish(
        "finance_hub",
        "财务门户",
        85,
        new PortalAudience(
            AudienceScope.TARGETED, List.of("ROLE_Finance_Lead"), List.of(), true),
        doc(widget("w1", "platform.welcome", true)));

    harness.setTenantActor(
        "fin-user",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of(),
        Set.of("portal.runtime.switch"),
        "org-hq");
    harness.setSpringSecurityAuthorities("ROLE_finance_lead");

    ActivePortalBundleView bundle = service.activePortal(ClientType.WEB, null);
    assertFalse(bundle.fallback());
    assertEquals("finance_hub", bundle.activePortal().code());
  }

  @Test
  void enforcesRbacResourceGrantCombinedWithDepartmentRuleInTargetedMode() {
    harness.setOwnerActor();
    PortalDefinitionView salesRbacPortal =
        harness.createAndPublish(
            "sales_rbac_dept",
            "销售授权门户",
            95,
            new PortalAudience(AudienceScope.TARGETED, List.of(), List.of("org-sales"), true),
            doc(widget("w1", "platform.welcome", true)));

    // Has RBAC resource code, in org-rd (wrong dept) -> denied even with RBAC grant!
    harness.setTenantActor(
        "rd-granted",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Engineer"),
        Set.of("portal.runtime.view", salesRbacPortal.resourceCode()),
        "org-rd");
    PortalException forbidden =
        assertThrows(
            PortalException.class,
            () -> service.viewPortal(ClientType.WEB, salesRbacPortal.id()));
    assertEquals(403, forbidden.httpStatus());
    assertEquals("portal.error.viewForbidden", forbidden.messageKey());

    // Has RBAC resource code AND in sub-dept of org-sales -> allowed!
    harness.setTenantActor(
        "sales-granted",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("SalesRep"),
        Set.of("portal.runtime.view", salesRbacPortal.resourceCode()),
        "org-sales-east");
    ActivePortalBundleView allowed = service.viewPortal(ClientType.WEB, salesRbacPortal.id());
    assertEquals(salesRbacPortal.id(), allowed.activePortal().id());
  }

  @Test
  void elevatesTenantOwnerDetectedFromContactsDirectoryAndRoleAdministrator() {
    harness.setOwnerActor();
    PortalDefinitionView secret =
        harness.createAndPublish(
            "secret_exec",
            "机密高管门户",
            100,
            new PortalAudience(AudienceScope.TARGETED, List.of("CEO_ONLY"), List.of("org-rd"), false),
            doc(widget("w1", "platform.welcome", true)));

    // User "owner-1" with TENANT_MEMBER actorRole still resolves as tenant owner via ContactsDirectory.
    harness.setTenantActor(
        "owner-1",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of(),
        "org-sales");
    ActivePortalBundleView ownerBundle = service.activePortal(ClientType.WEB, null);
    assertFalse(ownerBundle.fallback());
    assertEquals(secret.id(), ownerBundle.activePortal().id());
    assertTrue(ownerBundle.capabilities().managePublish());

    // User carrying ROLE_Administrator via SecurityContextHolder is treated as administrator.
    harness.setTenantActor(
        "super-ops",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of(),
        Set.of(),
        "org-sales");
    harness.setSpringSecurityAuthorities("ROLE_Administrator");
    ActivePortalBundleView adminBundle = service.activePortal(ClientType.WEB, null);
    assertFalse(adminBundle.fallback());
    assertEquals(secret.id(), adminBundle.activePortal().id());
  }

  @Test
  void ordersEligiblePortalsByPriorityDescThenCodeCaseInsensitiveAscAndRespectsSelectionRules() {
    harness.setOwnerActor();
    final PortalDefinitionView alpha =
        harness.createAndPublish(
            "alpha_portal", "Alpha", 50, PortalAudience.all(), doc(widget("w1", "platform.welcome", true)));
    final PortalDefinitionView beta =
        harness.createAndPublish(
            "Beta_portal", "Beta", 50, PortalAudience.all(), doc(widget("w1", "platform.welcome", true)));
    final PortalDefinitionView gamma =
        harness.createAndPublish(
            "gamma_portal", "Gamma", 90, PortalAudience.all(), doc(widget("w1", "platform.welcome", true)));
    harness.createAndPublish(
        "hidden_from_switcher",
        "Hidden Switcher Portal",
        200,
        PortalAudience.all(),
        doc(widget("w1", "platform.welcome", true)),
        true,
        false,
        null,
        null);

    // Employee with runtimeSwitch sees gamma > alpha > Beta (hidden_from_switcher excluded).
    harness.setTenantActor(
        "emp-switch",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.switch"),
        "org-hq");
    ActivePortalBundleView initial = service.activePortal(ClientType.WEB, null);
    assertEquals(List.of("gamma_portal", "alpha_portal", "Beta_portal"), codes(initial));
    assertEquals(gamma.id(), initial.activePortal().id());

    // Explicit requestedPortalId overrides default priority order.
    ActivePortalBundleView requested = service.activePortal(ClientType.WEB, beta.id());
    assertEquals(beta.id(), requested.activePortal().id());

    // Unknown requestedPortalId falls back to saved preference or top priority.
    service.savePreferredPortal(ClientType.WEB, alpha.id());
    ActivePortalBundleView afterPref = service.activePortal(ClientType.WEB, "non-existent-id");
    assertEquals(alpha.id(), afterPref.activePortal().id());

    // Clearing preference (null) reverts to highest-priority portal (gamma).
    ActivePortalBundleView cleared = service.savePreferredPortal(ClientType.WEB, null);
    assertEquals(gamma.id(), cleared.activePortal().id());

    // Saving FALLBACK_PORTAL_ID preference is accepted; when eligible portals exist, falls back to top eligible.
    ActivePortalBundleView fallbackPref =
        service.savePreferredPortal(ClientType.WEB, PortalModels.FALLBACK_PORTAL_ID);
    assertEquals(gamma.id(), fallbackPref.activePortal().id());

    // When preferred portal is archived later, activePortal falls back cleanly to next highest priority.
    service.savePreferredPortal(ClientType.WEB, alpha.id());
    harness.setOwnerActor();
    service.archiveDefinition(alpha.id());
    harness.setTenantActor(
        "emp-switch",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.switch"),
        "org-hq");
    ActivePortalBundleView afterArchive = service.activePortal(ClientType.WEB, null);
    assertEquals(gamma.id(), afterArchive.activePortal().id());
    assertEquals(List.of("gamma_portal", "Beta_portal"), codes(afterArchive));

    // Employee WITHOUT runtimeSwitch ignores requestedPortalId and sees only single active option.
    harness.setTenantActor(
        "emp-noswitch",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.view"),
        "org-hq");
    ActivePortalBundleView restricted = service.activePortal(ClientType.WEB, beta.id());
    assertEquals(gamma.id(), restricted.activePortal().id());
    assertEquals(1, restricted.availablePortals().size());
  }

  @Test
  void enforcesEffectiveTimeWindowsInclusivelyAtBoundariesForPortalsAndWidgets() {
    Instant from = Instant.parse("2026-12-20T00:00:00Z");
    Instant to = Instant.parse("2026-12-25T23:59:59Z");
    Instant widgetFrom = Instant.parse("2026-12-21T00:00:00Z");
    Instant widgetTo = Instant.parse("2026-12-22T00:00:00Z");

    harness.setOwnerActor();
    PortalDocument scheduledDoc =
        doc(
            widget("w_always", "platform.welcome", true),
            widget(
                "w_promo",
                "personal.notifications",
                false,
                Map.of("limit", 5),
                new PortalWidgetVisibility(List.of(), List.of(), true, widgetFrom, widgetTo),
                null));
    final PortalDefinitionView scheduled =
        harness.createAndPublish(
            "promo_portal",
            "年末大促门户",
            100,
            PortalAudience.all(),
            scheduledDoc,
            true,
            true,
            from,
            to);

    // Before portal effectiveFrom -> fallback in activePortal, 403 in viewPortal.
    harness.setNow(from.minusSeconds(1));
    harness.setTenantActor(
        "emp-1", AuthorizationActorRole.TENANT_MEMBER, List.of("Employee"), Set.of(), "org-hq");
    assertTrue(service.activePortal(ClientType.WEB, null).fallback());
    PortalException beforeErr =
        assertThrows(PortalException.class, () -> service.viewPortal(ClientType.WEB, scheduled.id()));
    assertEquals(403, beforeErr.httpStatus());

    // Exact effectiveFrom boundary -> portal visible, but w_promo not yet active!
    harness.setNow(from);
    ActivePortalBundleView atStart = service.activePortal(ClientType.WEB, null);
    assertFalse(atStart.fallback());
    assertEquals(List.of("w_always"), widgetIds(atStart.effectiveDocument()));

    // Inside widget schedule -> both widgets visible.
    harness.setNow(widgetFrom);
    ActivePortalBundleView insideWidget = service.activePortal(ClientType.WEB, null);
    assertEquals(List.of("w_always", "w_promo"), widgetIds(insideWidget.effectiveDocument()));

    // Even TENANT_OWNER cannot bypass expired widget schedule window!
    harness.setNow(widgetTo.plusSeconds(1));
    harness.setOwnerActor();
    ActivePortalBundleView ownerAfterWidget = service.activePortal(ClientType.WEB, null);
    assertEquals(List.of("w_always"), widgetIds(ownerAfterWidget.effectiveDocument()));

    // Exact effectiveTo boundary -> portal still active.
    harness.setNow(to);
    assertFalse(service.activePortal(ClientType.WEB, null).fallback());

    // One second after effectiveTo -> portal expired and returns fallback.
    harness.setNow(to.plusSeconds(1));
    assertTrue(service.activePortal(ClientType.WEB, null).fallback());
  }

  @Test
  void failClosedFiltersWidgetsByClientAuthorityScopeVisibilityAndNestedTabChildren() {
    harness.setOwnerActor();
    PortalDocument richDoc =
        doc(
            widget("w_welcome", "platform.welcome", true),
            widget("w_ops", "ops.admin-health", false, Map.of("showErrors", true)),
            widget("w_erp", "custom.erp-kpi", false, Map.of()),
            widget(
                "w_sales_dept",
                "personal.overview",
                false,
                Map.of(),
                new PortalWidgetVisibility(List.of(), List.of("org-sales"), false, null, null),
                null),
            widget(
                "w_tabs_partial",
                "layout.tabs",
                false,
                Map.of(
                    "tabs",
                    List.of(
                        Map.of(
                            "tabId", "t_ana",
                            "title", "驾驶舱",
                            "widgetType", "analytics.dashboard",
                            "config", Map.of("dashboardId", "d1")),
                        Map.of(
                            "tabId", "t_ops",
                            "title", "运维",
                            "widgetType", "ops.admin-health",
                            "config", Map.of()),
                        Map.of(
                            "tabId", "t_notes",
                            "title", "通知",
                            "widgetType", "personal.notifications",
                            "config", Map.of("limit", 5))))),
            widget(
                "w_tabs_all_blocked",
                "layout.tabs",
                false,
                Map.of(
                    "tabs",
                    List.of(
                        Map.of(
                            "tabId", "t_erp",
                            "title", "ERP",
                            "widgetType", "custom.erp-kpi",
                            "config", Map.of())))));
    harness.createAndPublish("portal_rich", "复合权限门户", 100, PortalAudience.all(), richDoc);

    // Ordinary employee in org-sales-east on MOBILE without portal.manage / erp.kpi.view / app.analytics.view:
    // - w_ops stripped (WEB-only + requires portal.manage)
    // - w_erp stripped (requires erp.kpi.view)
    // - w_sales_dept stripped (includeSubDepartments=false excludes org-sales-east)
    // - w_tabs_partial keeps ONLY t_notes (t_ana and t_ops stripped!)
    // - w_tabs_all_blocked dropped completely because 0 tabs remain!
    harness.setTenantActor(
        "emp-mobile",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.view"),
        "org-sales-east");
    ActivePortalBundleView mobileBundle = service.activePortal(ClientType.MOBILE, null);
    assertEquals(List.of("w_welcome", "w_tabs_partial"), widgetIds(mobileBundle.effectiveDocument()));
    Object filteredTabs =
        mobileBundle.effectiveDocument().widgets().get(1).config().get("tabs");
    assertTrue(filteredTabs instanceof List<?> list && list.size() == 1);
    assertTrue(
        mobileBundle.widgetCatalog().stream()
            .noneMatch(d -> "ops.admin-health".equals(d.widgetType())
                || "custom.erp-kpi".equals(d.widgetType())));

    // Employee in direct org-sales on WEB WITH erp.kpi.view & app.analytics.view sees w_erp,
    // w_sales_dept, w_tabs_all_blocked, and 2 tabs in w_tabs_partial (still no w_ops!).
    harness.setTenantActor(
        "sales-analyst",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Analyst"),
        Set.of("erp.kpi.view", "app.analytics.view"),
        "org-sales");
    ActivePortalBundleView webBundle = service.activePortal(ClientType.WEB, null);
    assertEquals(
        List.of("w_welcome", "w_erp", "w_sales_dept", "w_tabs_partial", "w_tabs_all_blocked"),
        widgetIds(webBundle.effectiveDocument()));
    Object webTabs = webBundle.effectiveDocument().widgets().get(3).config().get("tabs");
    assertTrue(webTabs instanceof List<?> list && list.size() == 2);

    // Owner bypasses widget audience restriction (w_sales_dept visible even though owner is in org-hq).
    harness.setOwnerActor();
    ActivePortalBundleView ownerWeb = service.activePortal(ClientType.WEB, null);
    assertEquals(6, ownerWeb.effectiveDocument().widgets().size());
  }

  @Test
  void isolatesSystemPlatformAndPersonalWorkspacesAndProvidesScopeSpecificFallbacks() {
    // PERSONAL workspace always gets fallback with full runtime capabilities and no manage caps.
    harness.setScopedActor(
        "personal-1",
        AuthorizationScopeType.PERSONAL,
        AuthorizationActorRole.PERSONAL_OWNER,
        false,
        List.of(),
        Set.of());
    ActivePortalBundleView personalBundle = service.activePortal(null, null);
    assertTrue(personalBundle.fallback());
    assertEquals("PERSONAL", personalBundle.activePortal().scopeType());
    assertEquals("HomeOutlined", personalBundle.activePortal().icon());
    assertTrue(personalBundle.capabilities().runtimeSwitch());
    assertTrue(personalBundle.capabilities().runtimeCustomize());
    assertTrue(personalBundle.capabilities().runtimeReset());
    assertFalse(personalBundle.capabilities().manageView());

    // SYSTEM fallback has ControlOutlined icon and system ops widgets.
    harness.setScopedActor(
        "sys-user",
        AuthorizationScopeType.SYSTEM,
        AuthorizationActorRole.SYSTEM_ADMIN,
        false,
        List.of("SRE"),
        Set.of(
            "portal.manage",
            "portal.manage.create",
            "portal.manage.publish",
            "portal.runtime.switch"));
    ActivePortalBundleView sysFallback = service.activePortal(ClientType.WEB, null);
    assertTrue(sysFallback.fallback());
    assertEquals("SYSTEM", sysFallback.activePortal().scopeType());
    assertEquals("ControlOutlined", sysFallback.activePortal().icon());
    assertTrue(
        sysFallback.effectiveDocument().widgets().stream()
            .anyMatch(w -> "ops.admin-health".equals(w.widgetType())));

    // Create a TARGETED SYSTEM portal for SRE role only.
    PortalDefinitionView srePortal =
        harness.createAndPublish(
            "sys_sre",
            "SRE 指挥台",
            100,
            new PortalAudience(AudienceScope.TARGETED, List.of("SRE"), List.of(), true),
            doc(widget("w1", "platform.welcome", true)));
    assertEquals(srePortal.id(), service.activePortal(ClientType.WEB, null).activePortal().id());

    // Non-admin SYSTEM user without SRE role does NOT match srePortal -> gets SYSTEM fallback.
    harness.setScopedActor(
        "sys-auditor",
        AuthorizationScopeType.SYSTEM,
        AuthorizationActorRole.SYSTEM_ADMIN,
        false,
        List.of("AUDITOR"),
        Set.of());
    assertTrue(service.activePortal(ClientType.WEB, null).fallback());

    // PLATFORM fallback has GlobalOutlined icon and excludes ops.admin-health.
    harness.setScopedActor(
        "plat-op",
        AuthorizationScopeType.PLATFORM,
        AuthorizationActorRole.PLATFORM_ADMIN,
        false,
        List.of("Operator"),
        Set.of());
    ActivePortalBundleView platFallback = service.activePortal(ClientType.WEB, null);
    assertTrue(platFallback.fallback());
    assertEquals("PLATFORM", platFallback.activePortal().scopeType());
    assertEquals("GlobalOutlined", platFallback.activePortal().icon());
    assertTrue(
        platFallback.effectiveDocument().widgets().stream()
            .noneMatch(w -> "ops.admin-health".equals(w.widgetType())));
  }

  @Test
  void viewPortalValidatesIdPublishedStatusScopeAndRuntimeSwitchBehavior() {
    harness.setOwnerActor();
    PortalDefinitionView draftOnly =
        service.createDefinition(
            new CreatePortalCommand(
                "draft_only",
                "未发布草稿",
                null,
                null,
                null,
                null,
                50,
                PortalAudience.all(),
                doc(widget("w1", "platform.welcome", true)),
                true));
    final PortalDefinitionView pubVisible =
        harness.createAndPublish(
            "pub_visible",
            "首页可见门户",
            60,
            PortalAudience.all(),
            doc(widget("w1", "platform.welcome", true)));
    final PortalDefinitionView pubStandalone =
        harness.createAndPublish(
            "pub_standalone",
            "仅独立菜单门户",
            90,
            PortalAudience.all(),
            doc(widget("w1", "platform.welcome", true)),
            true,
            false,
            null,
            null);

    // Invalid blank ID -> 400.
    PortalException invalidId =
        assertThrows(PortalException.class, () -> service.viewPortal(ClientType.WEB, "   "));
    assertEquals(400, invalidId.httpStatus());
    assertEquals("PORTAL_INVALID_ID", invalidId.code());

    // Unpublished draft -> 404.
    PortalException draftErr =
        assertThrows(PortalException.class, () -> service.viewPortal(ClientType.WEB, draftOnly.id()));
    assertEquals(404, draftErr.httpStatus());
    assertEquals("portal.error.notFound", draftErr.messageKey());

    // Standalone view with runtimeSwitch lists only showInHomeSwitcher=true portals in availablePortals.
    harness.setTenantActor(
        "emp-1",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.switch"),
        "org-hq");
    ActivePortalBundleView withSwitch = service.viewPortal(ClientType.WEB, pubStandalone.id());
    assertEquals(pubStandalone.id(), withSwitch.activePortal().id());
    assertEquals(List.of(pubVisible.code()), codes(withSwitch));

    // Standalone view without runtimeSwitch lists only the viewed portal itself.
    harness.setTenantActor(
        "emp-2",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.view"),
        "org-hq");
    ActivePortalBundleView withoutSwitch = service.viewPortal(ClientType.WEB, pubStandalone.id());
    assertEquals(List.of(pubStandalone.code()), codes(withoutSwitch));

    // Cross-scope access (PLATFORM actor requesting TENANT portal ID) -> 404.
    harness.setScopedActor(
        "plat-admin",
        AuthorizationScopeType.PLATFORM,
        AuthorizationActorRole.PLATFORM_ADMIN,
        true,
        List.of(),
        Set.of("portal.manage"));
    PortalException crossScope =
        assertThrows(PortalException.class, () -> service.viewPortal(ClientType.WEB, pubVisible.id()));
    assertEquals(404, crossScope.httpStatus());
  }

  private static List<String> codes(final ActivePortalBundleView bundle) {
    return bundle.availablePortals().stream().map(PortalSwitchOptionView::code).toList();
  }

  private static List<String> widgetIds(final PortalDocument document) {
    return document.widgets().stream().map(w -> w.instanceId()).toList();
  }
}
