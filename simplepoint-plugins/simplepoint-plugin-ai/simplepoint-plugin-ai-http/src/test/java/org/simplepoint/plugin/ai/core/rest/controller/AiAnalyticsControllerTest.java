package org.simplepoint.plugin.ai.core.rest.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.ai.core.api.service.AiAnalyticsService;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.AiAnalyticsCapabilitiesView;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.CostAttributionGroupBy;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.CostAttributionReport;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.CostAttributionRow;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.ModelCircuitHealthView;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.ModelCircuitState;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Controller contract tests for {@link AiAnalyticsController}. */
class AiAnalyticsControllerTest {

  private AiAnalyticsService analyticsService;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    analyticsService = mock(AiAnalyticsService.class);
    mockMvc = MockMvcBuilders.standaloneSetup(new AiAnalyticsController(analyticsService)).build();
  }

  @Test
  void servesCapabilitiesCostAttributionCsvExportAndCircuitHealthEndpoints() throws Exception {
    when(analyticsService.capabilities())
        .thenReturn(new AiAnalyticsCapabilitiesView("TENANT", "tenant-a", true, true, true));

    CostAttributionReport report =
        new CostAttributionReport(
            "TENANT",
            "tenant-a",
            30,
            CostAttributionGroupBy.MODEL,
            Instant.parse("2026-11-20T00:00:00Z"),
            Instant.parse("2026-12-20T00:00:00Z"),
            10,
            9,
            1,
            1,
            90.0,
            245.5,
            2000,
            1000,
            3000,
            new BigDecimal("0.450000"),
            "USD",
            List.of(
                new CostAttributionRow(
                    "m-1",
                    "gpt-4o",
                    10,
                    9,
                    1,
                    1,
                    90.0,
                    245.5,
                    2000,
                    1000,
                    3000,
                    new BigDecimal("0.450000"),
                    "USD")));
    when(analyticsService.costAttribution(30, CostAttributionGroupBy.MODEL)).thenReturn(report);
    when(analyticsService.exportCostAttributionCsv(30, CostAttributionGroupBy.MODEL))
        .thenReturn("\uFEFFGroupKey,GroupLabel\n\"m-1\",\"gpt-4o\"\n");

    ModelCircuitHealthView health =
        new ModelCircuitHealthView(
            "m-1",
            "gpt-4o",
            "GPT-4o",
            "p-1",
            "OpenAI",
            "MULTIMODAL",
            true,
            true,
            ModelCircuitState.CLOSED,
            "HEALTHY",
            0,
            0,
            10,
            0,
            150L,
            null,
            null,
            null,
            List.of("m-2"),
            3,
            60,
            15000);
    when(analyticsService.listCircuitHealth()).thenReturn(List.of(health));
    when(analyticsService.updateModelResilience(eq("m-1"), any())).thenReturn(health);
    when(analyticsService.resetCircuit("m-1")).thenReturn(health);

    mockMvc
        .perform(get("/workbench/analytics/capabilities"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canView").value(true))
        .andExpect(jsonPath("$.canManageResilience").value(true));

    mockMvc
        .perform(
            get("/workbench/analytics/cost-attribution")
                .param("days", "30")
                .param("groupBy", "MODEL"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalCalls").value(10))
        .andExpect(jsonPath("$.groups[0].groupLabel").value("gpt-4o"));

    mockMvc
        .perform(
            get("/workbench/analytics/cost-attribution/export")
                .param("days", "30")
                .param("groupBy", "MODEL"))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition", containsString("ai-cost-attribution-model-30d.csv")))
        .andExpect(content().string(containsString("gpt-4o")));

    mockMvc
        .perform(get("/workbench/analytics/circuit-health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].state").value("CLOSED"));

    mockMvc
        .perform(
            put("/workbench/analytics/circuit-health/m-1/resilience")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fallbackModelIds\":[\"m-2\"],\"circuitErrorThreshold\":3}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fallbackModelIds[0]").value("m-2"));

    mockMvc
        .perform(post("/workbench/analytics/circuit-health/m-1/reset"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.healthStatus").value("HEALTHY"));
  }

  @Test
  void invalidGroupByReturnsSanitizedErrorWithoutRawExceptionDetails() throws Exception {
    mockMvc
        .perform(get("/workbench/analytics/cost-attribution").param("groupBy", "INVALID_DIM"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("AI_ANALYTICS_REQUEST_INVALID"))
        .andExpect(jsonPath("$.messageKey").value("ai.analytics.error.invalidRequest"))
        .andExpect(content().string(not(containsString("INVALID_DIM"))));
  }
}
