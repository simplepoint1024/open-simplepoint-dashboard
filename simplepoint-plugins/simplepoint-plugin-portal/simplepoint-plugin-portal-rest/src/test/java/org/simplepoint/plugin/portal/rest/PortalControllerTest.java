package org.simplepoint.plugin.portal.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels;
import org.simplepoint.plugin.portal.api.PortalModels.ActivePortalBundleView;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalLayoutConfig;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPersonalOverlayView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalSwitchOptionView;
import org.simplepoint.plugin.portal.api.PortalService;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PortalControllerTest {

  private PortalService service;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    service = mock(PortalService.class);
    mockMvc =
        MockMvcBuilders.standaloneSetup(new PortalController(service))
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
}
