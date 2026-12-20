package org.simplepoint.plugin.portal.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.TENANT_ID;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.doc;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.widget;

import java.util.Arrays;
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
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudience;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDefinitionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPersonalOverlayView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.SavePersonalOverlayCommand;

class PortalPersonalOverlayTest {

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
  void stripsLockedWidgetMutationsClampsSpansMergesConfigOverridesAndReindexesOrder() {
    harness.setOwnerActor();
    PortalDefinitionView portal =
        harness.createAndPublish(
            "customizable_hub",
            "可定制协同门户",
            80,
            PortalAudience.all(),
            doc(
                widget("w_locked", "platform.welcome", true, Map.of("showSearch", true)),
                widget("w_notes", "personal.notifications", false, Map.of("limit", 5)),
                widget("w_apps", "platform.quick-apps", false, Map.of("includePersonalGroups", true))));

    harness.setTenantActor(
        "emp-1",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.customize", "portal.runtime.reset"),
        "org-hq");

    PortalPersonalOverlayView saved =
        service.savePersonalOverlay(
            portal.id(),
            new SavePersonalOverlayCommand(
                Arrays.asList("w_locked", "w_apps", "w_apps", "  ", "unknown_id"),
                Arrays.asList("w_notes", "w_locked", "w_notes", "ghost_id"),
                Map.of("w_locked", 6, "w_notes", 99, "w_apps", 1, "ghost_id", 12),
                List.of("w_locked", "w_notes"),
                List.of("w_apps", "w_locked"),
                Map.of(
                    "w_locked", Map.of("showSearch", false),
                    "w_notes", Map.of("limit", 12, "compact", true),
                    "w_apps", Map.of())));

    // Locked widget stripped from hidden/spans/mobileHidden/configOverrides; spans clamped to [4, 24].
    assertEquals(List.of("w_apps"), saved.hiddenInstanceIds());
    assertEquals(List.of("w_notes", "w_locked"), saved.widgetOrder());
    assertEquals(Map.of("w_notes", 24, "w_apps", 4), saved.widgetSpans());
    assertEquals(List.of("w_notes"), saved.mobileHiddenInstanceIds());
    assertEquals(List.of("w_apps", "w_locked"), saved.mobileWidgetOrder());
    assertFalse(saved.widgetConfigOverrides().containsKey("w_locked"));
    assertFalse(saved.widgetConfigOverrides().containsKey("w_apps"));
    assertEquals(12, saved.widgetConfigOverrides().get("w_notes").get("limit"));

    // Effective document reflects reordered & resized widgets, merged config, while baseDocument stays unmodified!
    ActivePortalBundleView bundle = service.activePortal(ClientType.WEB, null);
    assertEquals(3, bundle.baseDocument().widgets().size());
    assertEquals(5, bundle.baseDocument().widgets().get(1).config().get("limit"));

    List<PortalWidgetInstance> effectiveWidgets = bundle.effectiveDocument().widgets();
    assertEquals(2, effectiveWidgets.size());
    assertEquals("w_notes", effectiveWidgets.get(0).instanceId());
    assertEquals(0, effectiveWidgets.get(0).layout().order());
    assertEquals(24, effectiveWidgets.get(0).layout().span());
    assertFalse(effectiveWidgets.get(0).mobile().visible());
    assertEquals(12, effectiveWidgets.get(0).config().get("limit"));
    assertEquals(true, effectiveWidgets.get(0).config().get("compact"));

    assertEquals("w_locked", effectiveWidgets.get(1).instanceId());
    assertEquals(1, effectiveWidgets.get(1).layout().order());
    assertEquals(true, effectiveWidgets.get(1).config().get("showSearch"));
  }

  @Test
  void preservesWebAndMobileOverlayFieldsIndependentlyAcrossPartialSaves() {
    harness.setOwnerActor();
    PortalDefinitionView portal =
        harness.createAndPublish(
            "dual_client_hub",
            "双端门户",
            50,
            PortalAudience.all(),
            doc(
                widget("w_welcome", "platform.welcome", true),
                widget("w_overview", "personal.overview", false),
                widget("w_notes", "personal.notifications", false)));

    harness.setTenantActor(
        "emp-dual",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.customize", "portal.runtime.reset"),
        "org-hq");

    // Step 1: Web saves desktop fields only (mobile fields null).
    service.savePersonalOverlay(
        portal.id(),
        new SavePersonalOverlayCommand(
            List.of("w_notes"),
            List.of("w_overview", "w_welcome"),
            Map.of("w_overview", 18),
            null,
            null,
            Map.of("w_overview", Map.of("showTodos", false))));

    // Step 2: Mobile saves mobile fields only (desktop fields null) -> desktop fields must survive!
    PortalPersonalOverlayView afterMobile =
        service.savePersonalOverlay(
            portal.id(),
            new SavePersonalOverlayCommand(
                null,
                null,
                null,
                List.of("w_overview"),
                List.of("w_notes", "w_welcome"),
                null));

    assertEquals(List.of("w_notes"), afterMobile.hiddenInstanceIds());
    assertEquals(List.of("w_overview", "w_welcome"), afterMobile.widgetOrder());
    assertEquals(Map.of("w_overview", 18), afterMobile.widgetSpans());
    assertEquals(List.of("w_overview"), afterMobile.mobileHiddenInstanceIds());
    assertEquals(List.of("w_notes", "w_welcome"), afterMobile.mobileWidgetOrder());
    assertEquals(false, afterMobile.widgetConfigOverrides().get("w_overview").get("showTodos"));
  }

  @Test
  void requiresGlobalRuntimeCustomizeAndDoesNotHonorLegacyPerPortalCustomizeSuffix() {
    harness.setOwnerActor();
    PortalDefinitionView portal =
        harness.createAndPublish(
            "finance_custom",
            "财务工作台",
            70,
            PortalAudience.all(),
            doc(
                widget("w_welcome", "platform.welcome", true),
                widget("w_notes", "personal.notifications", false)));

    // Published portals are ACCESS_ONLY without .customize action children; legacy <code >.customize
    // alone does not grant customization without global portal.runtime.customize.
    harness.setTenantActor(
        "fin-emp",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.view", portal.resourceCode(), portal.resourceCode() + ".customize"),
        "org-hq");

    ActivePortalBundleView withoutGlobal = service.activePortal(ClientType.WEB, null);
    assertFalse(withoutGlobal.capabilities().runtimeCustomize());
    assertFalse(withoutGlobal.canCustomize());
    assertThrows(
        PortalException.class,
        () ->
            service.savePersonalOverlay(
                portal.id(),
                new SavePersonalOverlayCommand(List.of("w_notes"), null, null, null, null, null)));

    // Granting portal.runtime.customize allows personal overlay customization.
    harness.setTenantActor(
        "fin-emp",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.view", portal.resourceCode(), "portal.runtime.customize"),
        "org-hq");

    ActivePortalBundleView withGlobal = service.activePortal(ClientType.WEB, null);
    assertTrue(withGlobal.capabilities().runtimeCustomize());
    assertTrue(withGlobal.canCustomize());
    PortalPersonalOverlayView saved =
        service.savePersonalOverlay(
            portal.id(),
            new SavePersonalOverlayCommand(List.of("w_notes"), null, null, null, null, null));
    assertEquals(List.of("w_notes"), saved.hiddenInstanceIds());
  }

  @Test
  void rejectsOverlayWhenPortalDisablesCustomizationAndIgnoresExistingOverlayAtRuntime() {
    harness.setOwnerActor();
    PortalDefinitionView lockedPortal =
        harness.createAndPublish(
            "strict_portal",
            "统一样式门户",
            90,
            PortalAudience.all(),
            doc(
                widget("w_welcome", "platform.welcome", true),
                widget("w_notes", "personal.notifications", false)),
            false,
            true,
            null,
            null);

    harness.setTenantActor(
        "emp-1",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.customize", "portal.runtime.reset"),
        "org-hq");

    PortalException disabled =
        assertThrows(
            PortalException.class,
            () ->
                service.savePersonalOverlay(
                    lockedPortal.id(),
                    new SavePersonalOverlayCommand(List.of("w_notes"), null, null, null, null, null)));
    assertEquals(403, disabled.httpStatus());
    assertEquals("PORTAL_CUSTOMIZATION_DISABLED", disabled.code());
    assertEquals("portal.error.customizationDisabled", disabled.messageKey());

    ActivePortalBundleView active = service.activePortal(ClientType.WEB, null);
    assertFalse(active.canCustomize());
    assertEquals(2, active.effectiveDocument().widgets().size());
  }

  @Test
  void supportsFallbackPortalCustomizationInTenantAndPersonalScopesAndEnforcesResetPermission() {
    // Tenant user WITHOUT runtimeCustomize cannot customize fallback portal.
    harness.setTenantActor(
        "emp-readonly",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.view"),
        "org-hq");
    PortalException deniedFallback =
        assertThrows(
            PortalException.class,
            () ->
                service.savePersonalOverlay(
                    PortalModels.FALLBACK_PORTAL_ID,
                    new SavePersonalOverlayCommand(
                        List.of("w_agenda"), null, null, null, null, null)));
    assertEquals(403, deniedFallback.httpStatus());
    assertEquals("portal.error.customizeForbidden", deniedFallback.messageKey());

    // Tenant user WITH runtimeCustomize + runtimeReset can customize & reset fallback portal.
    harness.setTenantActor(
        "emp-custom",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.customize", "portal.runtime.reset"),
        "org-hq");
    PortalPersonalOverlayView fallbackOverlay =
        service.savePersonalOverlay(
            PortalModels.FALLBACK_PORTAL_ID,
            new SavePersonalOverlayCommand(
                List.of("w_welcome", "w_agenda"), null, null, null, null, null));
    // w_welcome is locked in fallback doc so only w_agenda is hidden!
    assertEquals(List.of("w_agenda"), fallbackOverlay.hiddenInstanceIds());

    ActivePortalBundleView fallbackActive = service.activePortal(ClientType.WEB, null);
    assertTrue(fallbackActive.fallback());
    assertTrue(
        fallbackActive.effectiveDocument().widgets().stream()
            .noneMatch(w -> "w_agenda".equals(w.instanceId())));

    service.resetPersonalOverlay(PortalModels.FALLBACK_PORTAL_ID);
    verify(harness.repository)
        .deleteOverlay("TENANT:" + TENANT_ID, "emp-custom", PortalModels.FALLBACK_PORTAL_ID);

    // PERSONAL scope allows fallback customization but rejects any non-fallback portal ID.
    harness.setScopedActor(
        "personal-u1",
        AuthorizationScopeType.PERSONAL,
        AuthorizationActorRole.PERSONAL_OWNER,
        false,
        List.of(),
        Set.of());
    PortalPersonalOverlayView personalFallback =
        service.savePersonalOverlay(
            PortalModels.FALLBACK_PORTAL_ID,
            new SavePersonalOverlayCommand(List.of("w_notifications"), null, null, null, null, null));
    assertEquals(List.of("w_notifications"), personalFallback.hiddenInstanceIds());

    PortalException personalNonFallback =
        assertThrows(
            PortalException.class,
            () ->
                service.savePersonalOverlay(
                    "some-tenant-portal-id",
                    new SavePersonalOverlayCommand(List.of("w1"), null, null, null, null, null)));
    assertEquals(403, personalNonFallback.httpStatus());
    assertEquals("PORTAL_CUSTOMIZE_FORBIDDEN", personalNonFallback.code());
  }

  @Test
  void rejectsInvalidOverlayRequestsIneligiblePortalsAndUnauthorizedReset() {
    harness.setOwnerActor();
    final PortalDefinitionView execOnly =
        harness.createAndPublish(
            "exec_private",
            "高管私密门户",
            100,
            new PortalAudience(
                PortalModels.AudienceScope.TARGETED, List.of("CEO"), List.of(), true),
            doc(widget("w1", "platform.welcome", true)));

    harness.setTenantActor(
        "emp-1",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.customize"),
        "org-hq");

    // Null command -> 400 PORTAL_OVERLAY_REQUIRED.
    PortalException nullCmd =
        assertThrows(
            PortalException.class,
            () -> service.savePersonalOverlay(PortalModels.FALLBACK_PORTAL_ID, null));
    assertEquals(400, nullCmd.httpStatus());
    assertEquals("PORTAL_OVERLAY_REQUIRED", nullCmd.code());
    assertEquals("portal.error.overlayRequired", nullCmd.messageKey());

    // Blank or overly long portalId -> 400 PORTAL_INVALID_ID.
    PortalException badId =
        assertThrows(
            PortalException.class,
            () ->
                service.savePersonalOverlay(
                    "x".repeat(65),
                    new SavePersonalOverlayCommand(List.of(), null, null, null, null, null)));
    assertEquals(400, badId.httpStatus());
    assertEquals("PORTAL_INVALID_ID", badId.code());

    // Ineligible portal -> 403 PORTAL_CUSTOMIZE_FORBIDDEN.
    PortalException ineligible =
        assertThrows(
            PortalException.class,
            () ->
                service.savePersonalOverlay(
                    execOnly.id(),
                    new SavePersonalOverlayCommand(List.of(), null, null, null, null, null)));
    assertEquals(403, ineligible.httpStatus());
    assertEquals("PORTAL_CUSTOMIZE_FORBIDDEN", ineligible.code());

    // Reset without portal.runtime.reset -> 403 PORTAL_RESET_FORBIDDEN.
    PortalException resetDenied =
        assertThrows(
            PortalException.class,
            () -> service.resetPersonalOverlay(PortalModels.FALLBACK_PORTAL_ID));
    assertEquals(403, resetDenied.httpStatus());
    assertEquals("PORTAL_RESET_FORBIDDEN", resetDenied.code());
    assertEquals("portal.error.resetForbidden", resetDenied.messageKey());
  }

  @Test
  void applyPersonalOverlayEnforcesLockedImmutabilityAsDefenseInDepth() {
    PortalDocument base =
        doc(
            widget("w_locked", "platform.welcome", true, Map.of("showSearch", true)),
            widget("w_open", "personal.overview", false, Map.of("showTodos", true)));

    // Null overlay returns exact base document instance.
    assertSame(base, PortalServiceImpl.applyPersonalOverlay(base, null));

    // Even if tampered overlay tries to hide/resize/override w_locked, applyPersonalOverlay refuses!
    PortalPersonalOverlayView tampered =
        new PortalPersonalOverlayView(
            "p1",
            List.of("w_locked"),
            List.of("w_open", "w_locked"),
            Map.of("w_locked", 4, "w_open", 20),
            List.of("w_locked"),
            List.of("w_open", "w_locked"),
            Map.of(
                "w_locked", Map.of("showSearch", false),
                "w_open", Map.of("showTodos", false)),
            1L,
            null);

    PortalDocument merged = PortalServiceImpl.applyPersonalOverlay(base, tampered);
    assertEquals(2, merged.widgets().size());
    assertEquals("w_open", merged.widgets().get(0).instanceId());
    assertEquals(20, merged.widgets().get(0).layout().span());
    assertEquals(false, merged.widgets().get(0).config().get("showTodos"));

    PortalWidgetInstance lockedAfter = merged.widgets().get(1);
    assertEquals("w_locked", lockedAfter.instanceId());
    assertEquals(12, lockedAfter.layout().span());
    assertTrue(lockedAfter.mobile().visible());
    assertEquals(true, lockedAfter.config().get("showSearch"));
  }
}
