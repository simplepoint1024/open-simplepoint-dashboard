package org.simplepoint.plugin.portal.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.doc;
import static org.simplepoint.plugin.portal.service.PortalTestHarness.widget;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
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
import org.simplepoint.plugin.portal.api.PortalModels.CreatePortalCommand;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudience;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDefinitionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalLayoutConfig;
import org.simplepoint.plugin.portal.api.PortalModels.PortalTemplateView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetVisibility;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetLayoutSpec;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetMobileSpec;

class PortalValidationAndWidgetSecurityTest {

  private PortalTestHarness harness;
  private PortalServiceImpl service;

  @BeforeEach
  void setUp() {
    harness = new PortalTestHarness();
    service = harness.service();
    harness.setOwnerActor();
  }

  @AfterEach
  void tearDown() {
    harness.close();
  }

  @Test
  void validatesPortalCodeUnicodeCodePointNamePriorityEffectiveWindowAndLocalizedText() {
    // Invalid codes.
    for (String badCode : Arrays.asList("", "a", "_starts_underscore", "has space", "a".repeat(65))) {
      PortalException err =
          assertThrows(
              PortalException.class,
              () ->
                  service.createDefinition(
                      new CreatePortalCommand(
                          badCode, "Valid", null, null, null, null, 50, PortalAudience.all(), null, true)));
      assertEquals("PORTAL_INVALID_CODE", err.code());
      assertEquals("portal.error.invalidCode", err.messageKey());
    }

    // Blank name without localization fails; 120 emoji code points (240 UTF-16 chars) passes; 121 fails!
    PortalException blankName =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "valid_c1", "   ", null, null, null, null, 50, PortalAudience.all(), null, true)));
    assertEquals("PORTAL_INVALID_NAME", blankName.code());

    String rocketEmoji = Character.toString(0x1F680);
    String exactly120Emoji = rocketEmoji.repeat(120);
    PortalDefinitionView emojiOk =
        service.createDefinition(
            new CreatePortalCommand(
                "emoji_ok", exactly120Emoji, null, null, null, null, 50, PortalAudience.all(), null, true));
    assertEquals(120, emojiOk.name().codePointCount(0, emojiOk.name().length()));

    PortalException tooLongName =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "emoji_over",
                        rocketEmoji.repeat(121),
                        null,
                        null,
                        null,
                        null,
                        50,
                        PortalAudience.all(),
                        null,
                        true)));
    assertEquals("PORTAL_INVALID_NAME", tooLongName.code());

    // Priority bounds.
    PortalException negPriority =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "neg_prio", "Neg", null, null, null, null, -1, PortalAudience.all(), null, true)));
    assertEquals("PORTAL_INVALID_PRIORITY", negPriority.code());

    PortalException highPriority =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "high_prio", "High", null, null, null, null, 10001, PortalAudience.all(), null, true)));
    assertEquals("PORTAL_INVALID_PRIORITY", highPriority.code());

    // Effective window: start == end and start > end rejected.
    Instant t = Instant.parse("2026-12-20T00:00:00Z");
    PortalException equalWindow =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "win_eq", "Equal", null, null, null, null, 50, PortalAudience.all(), null, true, t, t)));
    assertEquals("PORTAL_INVALID_EFFECTIVE_WINDOW", equalWindow.code());

    PortalException reversedWindow =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "win_rev",
                        "Rev",
                        null,
                        null,
                        null,
                        null,
                        50,
                        PortalAudience.all(),
                        null,
                        true,
                        t.plusSeconds(10),
                        t)));
    assertEquals("PORTAL_INVALID_EFFECTIVE_WINDOW", reversedWindow.code());

    // Invalid locale tag.
    PortalException badLocale =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "bad_loc",
                        "名称",
                        new LocalizedText("名称", "zh-CN", Map.of("bad!locale", "Name")),
                        null,
                        null,
                        null,
                        50,
                        PortalAudience.all(),
                        null,
                        true)));
    assertEquals("PORTAL_LOCALIZED_INVALID_LOCALE", badLocale.code());

    // Too many localized languages (>32).
    Map<String, String> tooManyLocales = new LinkedHashMap<>();
    for (int i = 0; i < 33; i++) {
      tooManyLocales.put("en-R" + String.format("%02d", i), "Name " + i);
    }
    PortalException locLimit =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "loc_limit",
                        "名称",
                        new LocalizedText("名称", "zh-CN", tooManyLocales),
                        null,
                        null,
                        null,
                        50,
                        PortalAudience.all(),
                        null,
                        true)));
    assertEquals("PORTAL_LOCALIZED_LIMIT", locLimit.code());

    // Oversized translation value (>120 code points).
    PortalException locTooLong =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "loc_long",
                        "名称",
                        new LocalizedText("名称", "zh-CN", Map.of("en-US", "A".repeat(121))),
                        null,
                        null,
                        null,
                        50,
                        PortalAudience.all(),
                        null,
                        true)));
    assertEquals("PORTAL_LOCALIZED_INVALID", locTooLong.code());
  }

  @Test
  void validatesDocumentStructureWidgetLimitsSingletonsRefreshIntervalsAndTabChildScopes() {
    // >32 widgets -> PORTAL_WIDGET_LIMIT_EXCEEDED.
    List<PortalWidgetInstance> thirtyThree = new ArrayList<>();
    for (int i = 0; i < 33; i++) {
      thirtyThree.add(widget("w_" + i, "personal.notifications", false));
    }
    PortalException overLimit =
        assertThrows(
            PortalException.class,
            () ->
                createDraft(
                    "over_32",
                    new PortalDocument(PortalModels.CONTRACT_VERSION, PortalLayoutConfig.defaults(), thirtyThree)));
    assertEquals("PORTAL_WIDGET_LIMIT_EXCEEDED", overLimit.code());

    // Duplicate instanceId -> PORTAL_DUPLICATE_WIDGET_ID.
    PortalException dupId =
        assertThrows(
            PortalException.class,
            () ->
                createDraft(
                    "dup_wid",
                    doc(
                        widget("same_id", "personal.notifications", false),
                        widget("same_id", "personal.overview", false))));
    assertEquals("PORTAL_DUPLICATE_WIDGET_ID", dupId.code());

    // Invalid instanceId characters -> PORTAL_DUPLICATE_WIDGET_ID.
    PortalException badInstanceId =
        assertThrows(
            PortalException.class,
            () -> createDraft("bad_wid", doc(widget("bad id!", "personal.notifications", false))));
    assertEquals("PORTAL_DUPLICATE_WIDGET_ID", badInstanceId.code());

    // Blank widgetType -> PORTAL_WIDGET_TYPE_REQUIRED.
    PortalException blankType =
        assertThrows(
            PortalException.class,
            () -> createDraft("blank_type", doc(widget("w1", "   ", false))));
    assertEquals("PORTAL_WIDGET_TYPE_REQUIRED", blankType.code());

    // Unknown widgetType -> PORTAL_UNKNOWN_WIDGET_TYPE.
    PortalException unknownType =
        assertThrows(
            PortalException.class,
            () -> createDraft("unknown_type", doc(widget("w1", "nonexistent.widget", false))));
    assertEquals("PORTAL_UNKNOWN_WIDGET_TYPE", unknownType.code());

    // Duplicate singleton widget (platform.welcome has allowMultiple=false) -> PORTAL_SINGLETON_WIDGET_DUPLICATE.
    PortalException dupSingleton =
        assertThrows(
            PortalException.class,
            () ->
                createDraft(
                    "dup_welcome",
                    doc(
                        widget("w1", "platform.welcome", true),
                        widget("w2", "platform.welcome", false))));
    assertEquals("PORTAL_SINGLETON_WIDGET_DUPLICATE", dupSingleton.code());

    // Refresh interval bounds: <15 or >3600 rejected; <=0 normalized to null.
    PortalException tooFast =
        assertThrows(
            PortalException.class,
            () ->
                createDraft(
                    "refresh_fast",
                    doc(widget("w1", "personal.notifications", false, Map.of(), null, 10))));
    assertEquals("PORTAL_INVALID_REFRESH_INTERVAL", tooFast.code());

    PortalException tooSlow =
        assertThrows(
            PortalException.class,
            () ->
                createDraft(
                    "refresh_slow",
                    doc(widget("w1", "personal.notifications", false, Map.of(), null, 3601))));
    assertEquals("PORTAL_INVALID_REFRESH_INTERVAL", tooSlow.code());

    // Auto-generated instanceId, default title from definition, and refreshInterval <= 0 normalized to null.
    PortalWidgetInstance blankIdWidget =
        new PortalWidgetInstance(
            "   ",
            "personal.notifications",
            null,
            null,
            null,
            null,
            null,
            new WidgetLayoutSpec(12, 200, 0),
            WidgetMobileSpec.defaults(0),
            false,
            Map.of(),
            null,
            0);
    PortalDefinitionView autoNormalized = createDraft("auto_norm", doc(blankIdWidget));
    PortalWidgetInstance normalizedWidget = autoNormalized.draftDocument().widgets().get(0);
    assertTrue(normalizedWidget.instanceId().startsWith("w_1_"));
    assertNotNull(normalizedWidget.title());
    assertNull(normalizedWidget.refreshIntervalSeconds());

    // Invalid widget visibility schedule window -> PORTAL_INVALID_EFFECTIVE_WINDOW.
    Instant t = Instant.parse("2026-12-20T00:00:00Z");
    PortalException badVisWindow =
        assertThrows(
            PortalException.class,
            () ->
                createDraft(
                    "bad_vis_win",
                    doc(
                        widget(
                            "w1",
                            "personal.notifications",
                            false,
                            Map.of(),
                            new PortalWidgetVisibility(List.of(), List.of(), true, t, t),
                            null))));
    assertEquals("PORTAL_INVALID_EFFECTIVE_WINDOW", badVisWindow.code());

    // Tenant-only child widget nested inside layout.tabs in SYSTEM scope -> PORTAL_WIDGET_SCOPE_UNSUPPORTED.
    harness.setScopedActor(
        "sys-admin",
        AuthorizationScopeType.SYSTEM,
        AuthorizationActorRole.SYSTEM_ADMIN,
        true,
        List.of(),
        Set.of());
    PortalException illegalTabChild =
        assertThrows(
            PortalException.class,
            () ->
                createDraft(
                    "sys_illegal_tab",
                    doc(
                        widget(
                            "w_tabs",
                            "layout.tabs",
                            false,
                            Map.of(
                                "tabs",
                                List.of(
                                    Map.of(
                                        "tabId", "t1",
                                        "title", "表单",
                                        "widgetType", "app.form-list",
                                        "config", Map.of())))))));
    assertEquals("PORTAL_WIDGET_SCOPE_UNSUPPORTED", illegalTabChild.code());
  }

  @Test
  void enforcesSecurityValidationForMarkdownQuickLinksBannersAndTrustedEmbeds() {
    // Markdown: iframe, event handler, data:text/html, and length > 8000 code points.
    assertDraftError(
        "md_iframe",
        widget("w1", "content.markdown", false, Map.of("content", "<iframe src='x'></iframe>")),
        "PORTAL_MARKDOWN_UNSAFE");
    assertDraftError(
        "md_onload",
        widget("w1", "content.markdown", false, Map.of("content", "<img src=x onload=alert(1)>")),
        "PORTAL_MARKDOWN_UNSAFE");
    assertDraftError(
        "md_data_html",
        widget("w1", "content.markdown", false, Map.of("content", "[click](data:text/html,<script>)")),
        "PORTAL_MARKDOWN_UNSAFE");
    assertDraftError(
        "md_too_long",
        widget("w1", "content.markdown", false, Map.of("content", "x".repeat(8001))),
        "PORTAL_MARKDOWN_TOO_LONG");

    // Quick links: >16 items, unsafe relative URL without leading '/'.
    List<Map<String, Object>> seventeenLinks =
        Collections.nCopies(17, Map.of("title", "Link", "url", "/ok"));
    assertDraftError(
        "ql_limit",
        widget("w1", "platform.quick-links", false, Map.of("items", seventeenLinks)),
        "PORTAL_QUICK_LINKS_LIMIT");
    assertDraftError(
        "ql_bad_rel",
        widget(
            "w1",
            "platform.quick-links",
            false,
            Map.of("items", List.of(Map.of("title", "Bad", "url", "ftp://files.example.com")))),
        "PORTAL_QUICK_LINKS_UNSAFE_URL");

    // Banner carousel: >10 slides, unsafe imageUrl, unsafe linkUrl.
    List<Map<String, Object>> elevenSlides =
        Collections.nCopies(11, Map.of("slideId", "s", "title", "Slide"));
    assertDraftError(
        "banner_limit",
        widget("w1", "content.banner-carousel", false, Map.of("slides", elevenSlides)),
        "PORTAL_BANNER_LIMIT");
    assertDraftError(
        "banner_img",
        widget(
            "w1",
            "content.banner-carousel",
            false,
            Map.of("slides", List.of(Map.of("imageUrl", "javascript:evil()")))),
        "PORTAL_BANNER_UNSAFE_IMAGE");
    assertDraftError(
        "banner_link",
        widget(
            "w1",
            "content.banner-carousel",
            false,
            Map.of("slides", List.of(Map.of("linkUrl", "vbscript:evil()")))),
        "PORTAL_QUICK_LINKS_UNSAFE_URL");

    // Trusted embed: non-HTTPS, missing allowlist, invalid host syntax, height out of bounds, valid subdomain pass!
    assertDraftError(
        "embed_http",
        widget(
            "w1",
            "extension.trusted-embed",
            false,
            Map.of("url", "http://bi.nebula.internal/report", "allowedHosts", List.of("bi.nebula.internal"))),
        "PORTAL_EMBED_HTTPS_REQUIRED");
    assertDraftError(
        "embed_no_hosts",
        widget(
            "w1",
            "extension.trusted-embed",
            false,
            Map.of("url", "https://bi.nebula.internal/report", "allowedHosts", List.of())),
        "PORTAL_EMBED_ALLOWLIST_REQUIRED");
    assertDraftError(
        "embed_bad_host",
        widget(
            "w1",
            "extension.trusted-embed",
            false,
            Map.of("url", "https://bi.nebula.internal/report", "allowedHosts", List.of("*.nebula.internal"))),
        "PORTAL_EMBED_INVALID_HOST");
    assertDraftError(
        "embed_bad_height",
        widget(
            "w1",
            "extension.trusted-embed",
            false,
            Map.of(
                "url", "https://app.bi.nebula.internal/report",
                "allowedHosts", List.of("bi.nebula.internal"),
                "height", 100)),
        "PORTAL_EMBED_INVALID_HEIGHT");

    // Valid subdomain matching allowlist publishes cleanly!
    PortalDefinitionView embedOk =
        harness.createAndPublish(
            "embed_valid",
            "受控BI大屏",
            50,
            PortalAudience.all(),
            doc(
                widget(
                    "w_bi",
                    "extension.trusted-embed",
                    false,
                    Map.of(
                        "url", "https://app.bi.nebula.internal/report",
                        "allowedHosts", List.of("bi.nebula.internal"),
                        "height", 480))));
    assertEquals(1, embedOk.publishedVersion());

    // Unsafe markdown nested inside layout.tabs is rejected even during DRAFT save!
    assertDraftError(
        "tab_xss",
        widget(
            "w_tabs",
            "layout.tabs",
            false,
            Map.of(
                "tabs",
                List.of(
                    Map.of(
                        "tabId", "t1",
                        "title", "公告",
                        "widgetType", "content.markdown",
                        "config", Map.of("content", "<script>steal()</script>"))))),
        "PORTAL_MARKDOWN_UNSAFE");
  }

  @Test
  void enforcesPublishTimeConfigValidationAcrossAllBuiltinWidgetTypes() {
    // analytics.dashboard invalid dateRange.
    assertPublishError(
        "ana_range",
        widget(
            "w1",
            "analytics.dashboard",
            false,
            Map.of("dashboardId", "d1", "defaultDateRange", "FOREVER")),
        "PORTAL_ANALYTICS_INVALID_DATE_RANGE");

    // analytics.widget-slice missing dashboardId and >12 widgetIds.
    assertPublishError(
        "slice_nodash",
        widget("w1", "analytics.widget-slice", false, Map.of()),
        "PORTAL_ANALYTICS_DASHBOARD_REQUIRED");
    assertPublishError(
        "slice_limit",
        widget(
            "w1",
            "analytics.widget-slice",
            false,
            Map.of("dashboardId", "d1", "widgetIds", Collections.nCopies(13, "card-1"))),
        "PORTAL_ANALYTICS_SLICE_LIMIT");

    // app.form-list: missing target, limit out of bounds, invalid sortDirection, >5 presetFilters, invalid operator.
    assertPublishError(
        "fl_target",
        widget("w1", "app.form-list", false, Map.of("applicationId", "app1")),
        "PORTAL_FORM_LIST_TARGET_REQUIRED");
    assertPublishError(
        "fl_limit",
        widget(
            "w1",
            "app.form-list",
            false,
            Map.of("applicationId", "app1", "pageId", "pg1", "limit", 25)),
        "PORTAL_FORM_LIST_INVALID_LIMIT");
    assertPublishError(
        "fl_sort",
        widget(
            "w1",
            "app.form-list",
            false,
            Map.of("applicationId", "app1", "pageId", "pg1", "sortDirection", "RANDOM")),
        "PORTAL_FORM_LIST_INVALID_SORT");
    assertPublishError(
        "fl_filter_limit",
        widget(
            "w1",
            "app.form-list",
            false,
            Map.of(
                "applicationId", "app1",
                "pageId", "pg1",
                "presetFilters",
                Collections.nCopies(6, Map.of("fieldId", "f1", "operator", "EQ", "value", "1")))),
        "PORTAL_FILTER_LIMIT");
    assertPublishError(
        "fl_filter_field",
        widget(
            "w1",
            "app.form-list",
            false,
            Map.of(
                "applicationId", "app1",
                "pageId", "pg1",
                "presetFilters", List.of(Map.of("operator", "EQ", "value", "1")))),
        "PORTAL_FILTER_FIELD_REQUIRED");
    assertPublishError(
        "fl_filter_op",
        widget(
            "w1",
            "app.form-list",
            false,
            Map.of(
                "applicationId", "app1",
                "pageId", "pg1",
                "presetFilters", List.of(Map.of("field", "f1", "operator", "REGEX_DOS")))),
        "PORTAL_FILTER_INVALID_OPERATOR");

    // app.form-quick-create: >16 items and missing target.
    assertPublishError(
        "qc_limit",
        widget(
            "w1",
            "app.form-quick-create",
            false,
            Map.of("items", Collections.nCopies(17, Map.of("applicationId", "a1", "pageId", "p1")))),
        "PORTAL_QUICK_CREATE_LIMIT");
    assertPublishError(
        "qc_target",
        widget(
            "w1",
            "app.form-quick-create",
            false,
            Map.of("items", List.of(Map.of("applicationId", "a1")))),
        "PORTAL_QUICK_CREATE_TARGET_REQUIRED");

    // app.metric-card: missing target, invalid aggregation, SUM missing valueFieldId, COUNT ok!
    assertPublishError(
        "mc_target",
        widget("w1", "app.metric-card", false, Map.of()),
        "PORTAL_METRIC_TARGET_REQUIRED");
    assertPublishError(
        "mc_agg",
        widget(
            "w1",
            "app.metric-card",
            false,
            Map.of("applicationId", "a1", "pageId", "p1", "aggregation", "MEDIAN")),
        "PORTAL_METRIC_INVALID_AGGREGATION");
    assertPublishError(
        "mc_field",
        widget(
            "w1",
            "app.metric-card",
            false,
            Map.of("applicationId", "a1", "pageId", "p1", "aggregation", "SUM")),
        "PORTAL_METRIC_FIELD_REQUIRED");
    PortalDefinitionView countOk =
        harness.createAndPublish(
            "mc_count_ok",
            "计数指标卡",
            50,
            PortalAudience.all(),
            doc(
                widget(
                    "w1",
                    "app.metric-card",
                    false,
                    Map.of("applicationId", "a1", "pageId", "p1", "aggregation", "COUNT"))));
    assertEquals(1, countOk.publishedVersion());

    // workflow.approval-center, personal.schedule-agenda, contacts.team-directory, storage.featured-docs, ai.assistant-entry, layout.tabs.
    assertPublishError(
        "wf_tab",
        widget("w1", "workflow.approval-center", false, Map.of("defaultTab", "unknown")),
        "PORTAL_APPROVAL_INVALID_TAB");
    assertPublishError(
        "wf_limit",
        widget("w1", "workflow.approval-center", false, Map.of("limit", 99)),
        "PORTAL_APPROVAL_INVALID_LIMIT");
    assertPublishError(
        "agenda_days",
        widget("w1", "personal.schedule-agenda", false, Map.of("daysAhead", 31)),
        "PORTAL_AGENDA_INVALID_DAYS");
    assertPublishError(
        "dir_mode",
        widget("w1", "contacts.team-directory", false, Map.of("mode", "SECRET")),
        "PORTAL_DIRECTORY_INVALID_MODE");
    assertPublishError(
        "dir_limit",
        widget("w1", "contacts.team-directory", false, Map.of("limit", 50)),
        "PORTAL_DIRECTORY_INVALID_LIMIT");
    assertPublishError(
        "docs_source",
        widget("w1", "storage.featured-docs", false, Map.of("items", List.of(Map.of("title", "NoSrc")))),
        "PORTAL_DOCS_SOURCE_REQUIRED");
    assertPublishError(
        "docs_unsafe",
        widget(
            "w1",
            "storage.featured-docs",
            false,
            Map.of("items", List.of(Map.of("url", "javascript:alert(1)")))),
        "PORTAL_QUICK_LINKS_UNSAFE_URL");
    assertPublishError(
        "ai_limit",
        widget(
            "w1",
            "ai.assistant-entry",
            false,
            Map.of("quickPrompts", Collections.nCopies(9, "Prompt"))),
        "PORTAL_AI_PROMPTS_LIMIT");
    assertPublishError(
        "ai_len",
        widget(
            "w1",
            "ai.assistant-entry",
            false,
            Map.of("quickPrompts", List.of("Q".repeat(201)))),
        "PORTAL_AI_PROMPT_TOO_LONG");
    assertPublishError(
        "tabs_empty",
        widget("w1", "layout.tabs", false, Map.of("tabs", List.of())),
        "PORTAL_TABS_EMPTY");
    assertDraftError(
        "tabs_limit",
        widget(
            "w1",
            "layout.tabs",
            false,
            Map.of(
                "tabs",
                Collections.nCopies(
                    9,
                    Map.of(
                        "tabId", "t",
                        "title", "T",
                        "widgetType", "personal.notifications",
                        "config", Map.of())))),
        "PORTAL_TABS_LIMIT");
  }

  @Test
  void everyBuiltinTemplatePassesFullPublishValidationInItsDeclaredScope() {
    // TENANT templates (5 templates)
    harness.setOwnerActor();
    List<PortalTemplateView> tenantTemplates = service.templates();
    assertEquals(5, tenantTemplates.size());
    for (PortalTemplateView tpl : tenantTemplates) {
      PortalDefinitionView pub =
          harness.createAndPublish(
              tpl.suggestedCode(), tpl.name(), tpl.suggestedPriority(), PortalAudience.all(), tpl.document());
      assertEquals(1, pub.publishedVersion());
    }

    // SYSTEM templates (1 template)
    harness.setScopedActor(
        "sys-admin",
        AuthorizationScopeType.SYSTEM,
        AuthorizationActorRole.SYSTEM_ADMIN,
        true,
        List.of(),
        Set.of());
    List<PortalTemplateView> sysTemplates = service.templates();
    assertEquals(1, sysTemplates.size());
    for (PortalTemplateView tpl : sysTemplates) {
      PortalDefinitionView pub =
          harness.createAndPublish(
              tpl.suggestedCode(), tpl.name(), tpl.suggestedPriority(), PortalAudience.all(), tpl.document());
      assertEquals(1, pub.publishedVersion());
    }

    // PLATFORM templates (1 template)
    harness.setScopedActor(
        "plat-admin",
        AuthorizationScopeType.PLATFORM,
        AuthorizationActorRole.PLATFORM_ADMIN,
        true,
        List.of(),
        Set.of());
    List<PortalTemplateView> platTemplates = service.templates();
    assertEquals(1, platTemplates.size());
    for (PortalTemplateView tpl : platTemplates) {
      PortalDefinitionView pub =
          harness.createAndPublish(
              tpl.suggestedCode(), tpl.name(), tpl.suggestedPriority(), PortalAudience.all(), tpl.document());
      assertEquals(1, pub.publishedVersion());
    }
  }

  private PortalDefinitionView createDraft(final String code, final PortalDocument document) {
    return service.createDefinition(
        new CreatePortalCommand(
            code, "Test " + code, null, null, null, null, 50, PortalAudience.all(), document, true));
  }

  private void assertDraftError(
      final String code, final PortalWidgetInstance widget, final String expectedErrorCode) {
    PortalException err =
        assertThrows(PortalException.class, () -> createDraft(code, doc(widget)));
    assertEquals(400, err.httpStatus());
    assertEquals(expectedErrorCode, err.code());
  }

  private void assertPublishError(
      final String code, final PortalWidgetInstance widget, final String expectedErrorCode) {
    PortalDefinitionView draft = createDraft(code, doc(widget));
    PortalException err =
        assertThrows(PortalException.class, () -> service.publishDefinition(draft.id()));
    assertEquals(400, err.httpStatus());
    assertEquals(expectedErrorCode, err.code());
  }
}
