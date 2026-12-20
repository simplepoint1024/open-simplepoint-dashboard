package org.simplepoint.plugin.portal.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.doc;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.widget;

import com.fasterxml.jackson.databind.json.JsonMapper;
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
import org.simplepoint.plugin.portal.api.PortalModels.AuthorityMatch;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudience;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDefinitionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewCommand;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewResultView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.SavePersonalOverlayCommand;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.entity.PortalDefinitionEntity;

/**
 * Verifies Fail-Closed runtime filtering of unknown/disabled widgets, ANY/ALL authority matching,
 * widgetCatalog authority filtering, personal overlay security validation, and the expanded
 * declarative governance widget catalog.
 */
class PortalDeclarativeAndFailClosedTest {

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
  void registersAll30DeclarativeBuiltinWidgetsWithJsonSchemasAndGovernanceCoverage() {
    BuiltinPortalWidgetContributor contributor = new BuiltinPortalWidgetContributor();
    List<PortalWidgetDefinition> widgets = contributor.widgets();
    assertEquals(30, widgets.size());

    List<String> newGovernanceTypes =
        List.of(
            "scheduler.job-summary",
            "auditing.error-alerts",
            "mail.delivery-overview",
            "ai.quota-usage",
            "dna.health-summary",
            "plugins.status-summary",
            "storage.quota-summary");
    for (String type : newGovernanceTypes) {
      PortalWidgetDefinition def =
          widgets.stream().filter(w -> type.equals(w.widgetType())).findFirst().orElseThrow();
      assertFalse(def.requiredAuthorities().isEmpty(), () -> type + " must declare requiredAuthorities");
      assertEquals("object", def.configSchema().get("type"));
      assertTrue(def.dataEndpoint() != null && def.dataEndpoint().startsWith("/"));
      assertThrows(
          PortalException.class,
          () -> contributor.validateConfigByType(type, Map.of("limit", 99), false));
    }

    PortalWidgetDefinition dnaDef =
        widgets.stream().filter(w -> "dna.health-summary".equals(w.widgetType())).findFirst().orElseThrow();
    assertEquals(WidgetCategory.INFRASTRUCTURE, dnaDef.category());
    assertEquals(List.of("SYSTEM"), dnaDef.supportedScopes());
  }

  @Test
  void stripsUnknownOrDisabledWidgetsFailClosedInRuntimeTabsAndPreview() throws Exception {
    harness.setOwnerActor();
    PortalDefinitionView published =
        harness.createAndPublish(
            "fail_closed_portal",
            "Fail-Closed 门户",
            90,
            PortalAudience.all(),
            doc(widget("w_welcome", "platform.welcome", true)));

    // Simulate a previously published portal whose plugin was later uninstalled (widget missing from catalog).
    PortalDefinitionEntity entity = harness.definitions.get(published.id());
    PortalDocument staleDoc =
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            null,
            List.of(
                widget("w_welcome", "platform.welcome", true),
                widget("w_uninstalled", "removed.plugin.widget", false),
                widget(
                    "w_tabs",
                    "layout.tabs",
                    false,
                    Map.of(
                        "tabs",
                        List.of(
                            Map.of(
                                "tabId", "t_gone",
                                "title", "已卸载插件页签",
                                "widgetType", "removed.plugin.widget",
                                "config", Map.of()),
                            Map.of(
                                "tabId", "t_ok",
                                "title", "通知",
                                "widgetType", "personal.notifications",
                                "config", Map.of("limit", 5)))))));
    String staleJson = JsonMapper.builder().findAndAddModules().build().writeValueAsString(staleDoc);
    entity.setPublishedDocumentJson(staleJson);
    entity.setDraftDocumentJson(staleJson);

    // Even as owner, unknown/uninstalled widget MUST be stripped Fail-Closed!
    ActivePortalBundleView bundle = service.activePortal(ClientType.WEB, published.id());
    assertEquals(
        List.of("w_welcome", "w_tabs"),
        bundle.effectiveDocument().widgets().stream().map(w -> w.instanceId()).toList());
    Object remainingTabs = bundle.effectiveDocument().widgets().get(1).config().get("tabs");
    assertTrue(remainingTabs instanceof List<?> list && list.size() == 1);

    // Preview must also report WIDGET_UNAVAILABLE for uninstalled widgets!
    PortalPreviewResultView preview =
        service.previewDefinition(
            published.id(), new PortalPreviewCommand(List.of(), null, ClientType.WEB, false));
    assertTrue(
        preview.diagnostics().stream()
            .anyMatch(
                d ->
                    "w_uninstalled".equals(d.instanceId())
                        && !d.visible()
                        && "WIDGET_UNAVAILABLE".equals(d.reasonCode())));
  }

  @Test
  void filtersWidgetCatalogByActorAuthoritiesAndSupportsAnyAuthorityMatch() {
    harness.setTenantActor(
        "emp-basic",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.view", "contacts.favorites.view"),
        "org-hq");

    List<PortalWidgetDefinition> catalog = service.widgetCatalog();
    // contacts.team-directory has AuthorityMatch.ANY over {contacts.directory.view, contacts.favorites.view}
    assertTrue(
        catalog.stream()
            .anyMatch(
                w ->
                    "contacts.team-directory".equals(w.widgetType())
                        && w.authorityMatch() == AuthorityMatch.ANY));
    // Widgets whose authorities are missing MUST NOT appear in catalog!
    assertFalse(catalog.stream().anyMatch(w -> "workflow.approval-center".equals(w.widgetType())));
    assertFalse(catalog.stream().anyMatch(w -> "scheduler.job-summary".equals(w.widgetType())));
    assertFalse(catalog.stream().anyMatch(w -> "app.form-list".equals(w.widgetType())));
    assertFalse(catalog.stream().anyMatch(w -> "auditing.error-alerts".equals(w.widgetType())));

    // System scope auditor with error.logs.view sees auditing.error-alerts but not dna.health-summary
    harness.setScopedActor(
        "sys-auditor",
        AuthorizationScopeType.SYSTEM,
        AuthorizationActorRole.SYSTEM_ADMIN,
        false,
        List.of("AUDITOR"),
        Set.of("error.logs.view"));
    List<PortalWidgetDefinition> sysCatalog = service.widgetCatalog();
    assertTrue(sysCatalog.stream().anyMatch(w -> "auditing.error-alerts".equals(w.widgetType())));
    assertFalse(sysCatalog.stream().anyMatch(w -> "dna.health-summary".equals(w.widgetType())));
  }

  @Test
  void rejectsMaliciousWidgetConfigOverridesInPersonalOverlay() {
    harness.setOwnerActor();
    PortalDefinitionView portal =
        harness.createAndPublish(
            "overlay_security_hub",
            "安全微调测试门户",
            80,
            PortalAudience.all(),
            doc(
                widget("w_md", "content.markdown", false, Map.of("content", "Hello")),
                widget("w_links", "platform.quick-links", false, Map.of("items", List.of()))));

    harness.setTenantActor(
        "emp-1",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.customize"),
        "org-hq");

    // XSS script injection through personal overlay config override MUST be blocked!
    PortalException xssErr =
        assertThrows(
            PortalException.class,
            () ->
                service.savePersonalOverlay(
                    portal.id(),
                    new SavePersonalOverlayCommand(
                        null,
                        null,
                        null,
                        null,
                        null,
                        Map.of("w_md", Map.of("content", "<script>alert(1)</script>")))));
    assertEquals("PORTAL_MARKDOWN_UNSAFE", xssErr.code());

    // javascript: URL injection through personal overlay MUST be blocked!
    PortalException jsUrlErr =
        assertThrows(
            PortalException.class,
            () ->
                service.savePersonalOverlay(
                    portal.id(),
                    new SavePersonalOverlayCommand(
                        null,
                        null,
                        null,
                        null,
                        null,
                        Map.of(
                            "w_links",
                            Map.of(
                                "items",
                                List.of(Map.of("title", "Evil", "url", "javascript:alert(1)")))))));
    assertEquals("PORTAL_QUICK_LINKS_UNSAFE_URL", jsUrlErr.code());
  }
}
