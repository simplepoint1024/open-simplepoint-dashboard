package org.simplepoint.plugin.portal.rest;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels;
import org.simplepoint.plugin.portal.api.PortalModels.ActivePortalBundleView;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudience;
import org.simplepoint.plugin.portal.api.PortalModels.PortalCapabilitiesView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalLayoutConfig;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPersonalOverlayView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalStatus;
import org.simplepoint.plugin.portal.api.PortalModels.PortalSummaryView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalSwitchOptionView;
import org.simplepoint.plugin.portal.api.PortalService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PortalControllerTest {

  private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

  private PortalService service;
  private MockMvc mockMvc;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    service = mock(PortalService.class);
    DetailsProviderService detailsProviderService = mock(DetailsProviderService.class);
    when(detailsProviderService.getDialect(JsonSchemaDetailsService.class))
        .thenReturn(mock(JsonSchemaDetailsService.class));
    ObjectMapper mapper = new ObjectMapper();
    JsonSchemaGenerator schemaGenerator =
        modelClass -> {
          ObjectNode root = mapper.createObjectNode();
          root.put("type", "object");
          ObjectNode properties = root.putObject("properties");
          properties.putObject("id").put("type", "string").put("x-order", 0);
          properties.putObject("name").put("type", "string").put("x-order", 1);
          properties.putObject("code").put("type", "string").put("x-order", 2);
          properties.putObject("status").put("type", "string").put("x-order", 3);
          return root;
        };
    when(detailsProviderService.getDialect(JsonSchemaGenerator.class)).thenReturn(schemaGenerator);
    ObjectProvider<DetailsProviderService> detailsProvider = mock(ObjectProvider.class);
    when(detailsProvider.getIfAvailable()).thenReturn(detailsProviderService);

    mockMvc =
        MockMvcBuilders.standaloneSetup(new PortalController(service, detailsProvider))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .setControllerAdvice(new PortalExceptionHandler())
            .build();
  }

  @Test
  void activePortalReturnsStandardResponseEnvelope() throws Exception {
    PortalSwitchOptionView opt =
        new PortalSwitchOptionView("p1", "portal_exec", "高管门户", null, null, null, "DashboardOutlined", 100, false, true);
    PortalDocument doc = new PortalDocument(PortalModels.CONTRACT_VERSION, PortalLayoutConfig.defaults(), List.of());
    when(service.activePortal(ClientType.WEB, null))
        .thenReturn(
            new ActivePortalBundleView(
                opt, List.of(opt), doc, doc, PortalPersonalOverlayView.empty("p1"), true, true, false, List.of()));

    mockMvc
        .perform(get("/portal/runtime/active"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activePortal.code").value("portal_exec"))
        .andExpect(jsonPath("$.availablePortals[0].priority").value(100))
        .andExpect(jsonPath("$.canManage").value(true));
  }

  @Test
  void domainExceptionMapsToNamespacedMessageKeyEnvelope() throws Exception {
    when(service.savePreferredPortal(eq(ClientType.MOBILE), eq("forbidden-id")))
        .thenThrow(
            new PortalException(
                403, "PORTAL_SWITCH_FORBIDDEN", "portal.error.switchForbidden", "无权切换门户"));

    mockMvc
        .perform(
            put("/portal/runtime/preference?client=MOBILE")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"preferredPortalId\":\"forbidden-id\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("PORTAL_SWITCH_FORBIDDEN"))
        .andExpect(jsonPath("$.messageKey").value("portal.error.switchForbidden"));
  }

  @Test
  void definitionsPageReturnsStandardPageAndMapsInvalidQueryToBadRequest() throws Exception {
    assertNotNull(new PortalController(service));

    PortalSummaryView summary =
        new PortalSummaryView(
            "p1",
            "TENANT",
            "portal_exec",
            "高管门户",
            null,
            "经营分析门户",
            null,
            "DashboardOutlined",
            100,
            PortalStatus.PUBLISHED,
            PortalAudience.all(),
            2,
            NOW,
            true,
            true,
            "res-1",
            "portal.page.exec",
            null,
            null,
            null,
            4,
            1L,
            NOW,
            NOW);
    when(service.queryDefinitionsPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(summary), PageRequest.of(0, 50), 1));

    mockMvc
        .perform(
            get("/portal/definitions/page")
                .param("status", "equals:PUBLISHED")
                .param("page", "0")
                .param("size", "50")
                .param("sort", "priority,desc"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].code").value("portal_exec"))
        .andExpect(jsonPath("$.content[0].status").value("PUBLISHED"))
        .andExpect(jsonPath("$.totalElements").value(1));

    when(service.queryDefinitionsPage(any(), any()))
        .thenThrow(new InvalidQueryException("此字段或操作未开放查询"));
    mockMvc
        .perform(get("/portal/definitions/page").param("unknown", "equals:foo"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PORTAL_INVALID_REQUEST"))
        .andExpect(jsonPath("$.messageKey").value("portal.error.invalidRequest"));
  }

  @Test
  void definitionsPageSchemaFiltersButtonsFailClosedAndEnforcesManageView() throws Exception {
    // 1. Full TENANT management capabilities -> all 8 buttons + x-query metadata
    when(service.capabilities())
        .thenReturn(
            new PortalCapabilitiesView(
                "TENANT", true, true, true, true, true, true, true, true, true, true, true, true,
                true, true));
    mockMvc
        .perform(get("/portal/definitions/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema['x-query'].fields.status.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.priority.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.code.sortable").value(true))
        .andExpect(jsonPath("$.buttons", hasSize(8)))
        .andExpect(
            jsonPath(
                "$.buttons[*].key",
                containsInAnyOrder(
                    "add",
                    "navigation",
                    "edit",
                    "publish",
                    "archive",
                    "revisions",
                    "duplicate",
                    "delete")));

    // 2. SYSTEM/PLATFORM scope (manageNavigation = false) -> excludes navigation
    when(service.capabilities())
        .thenReturn(
            new PortalCapabilitiesView(
                "SYSTEM", true, true, true, true, true, true, true, true, true, true, true, true,
                true, false));
    mockMvc
        .perform(get("/portal/definitions/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(7)))
        .andExpect(
            jsonPath(
                "$.buttons[*].key",
                containsInAnyOrder(
                    "add", "edit", "publish", "archive", "revisions", "duplicate", "delete")));

    // 3. Granular permissions (edit + revisions only)
    when(service.capabilities())
        .thenReturn(
            new PortalCapabilitiesView(
                "TENANT", true, false, false, false, true, false, true, false, false, false, false,
                false, true, false));
    mockMvc
        .perform(get("/portal/definitions/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(2)))
        .andExpect(jsonPath("$.buttons[*].key", containsInAnyOrder("edit", "revisions")));

    // 4. View-only -> zero action buttons (fail-closed)
    when(service.capabilities())
        .thenReturn(
            new PortalCapabilitiesView(
                "TENANT", true, false, false, false, true, false, false, false, false, false, false,
                false, false, false));
    mockMvc
        .perform(get("/portal/definitions/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(0)));

    // 5. No manageView in TENANT -> 403 PORTAL_MANAGE_FORBIDDEN
    when(service.capabilities())
        .thenReturn(PortalCapabilitiesView.runtimeOnly("TENANT", true, true, true));
    mockMvc
        .perform(get("/portal/definitions/page/schema"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("PORTAL_MANAGE_FORBIDDEN"))
        .andExpect(jsonPath("$.messageKey").value("portal.error.viewForbidden"));

    // 6. PERSONAL scope -> 403 PORTAL_SCOPE_UNSUPPORTED
    when(service.capabilities())
        .thenReturn(PortalCapabilitiesView.runtimeOnly("PERSONAL", true, true, true));
    mockMvc
        .perform(get("/portal/definitions/page/schema"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("PORTAL_SCOPE_UNSUPPORTED"))
        .andExpect(jsonPath("$.messageKey").value("portal.error.scopeUnsupported"));
  }
}
