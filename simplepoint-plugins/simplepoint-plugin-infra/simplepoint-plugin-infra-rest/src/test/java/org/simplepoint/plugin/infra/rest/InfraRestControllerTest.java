package org.simplepoint.plugin.infra.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.simplepoint.platform.composition.ModuleCatalog;
import org.simplepoint.platform.composition.ModuleHttpPlan;
import org.simplepoint.plugin.infra.api.InfraException;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerOverviewView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventLedgerSummaryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraCapabilitiesView;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraMonitoringSnapshot;
import org.simplepoint.plugin.infra.api.service.InfraConfigCenterService;
import org.simplepoint.plugin.infra.api.service.InfraMessageBrokerService;
import org.simplepoint.plugin.infra.api.service.InfraMonitoringSnapshotService;
import org.simplepoint.plugin.infra.api.service.InfraProviderConfigService;
import org.simplepoint.plugin.infra.api.service.InfraServiceMonitorService;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Verifies {@code infra-http} route mounting, controller wiring, and sanitized error envelopes. */
class InfraRestControllerTest {

  @Test
  void declaresDisjointInfraHttpRoutesUnderAuditingNamespace() {
    var catalog = ModuleCatalog.discover(getClass().getClassLoader());
    var plan = catalog.plan(List.of("infra-http"));
    var routes = ModuleHttpPlan.from(plan).routes();
    assertEquals(Set.of("/auditing/infra"), routes.get("infra-http"));
  }

  @Test
  void servesCapabilitiesSnapshotAndSanitizedErrorEnvelopes() throws Exception {
    InfraProviderConfigService providerService = mock(InfraProviderConfigService.class);
    InfraMonitoringSnapshotService snapshotPort = mock(InfraMonitoringSnapshotService.class);
    InfraServiceMonitorService serviceMonitor = mock(InfraServiceMonitorService.class);
    InfraMessageBrokerService brokerService = mock(InfraMessageBrokerService.class);
    InfraConfigCenterService configService = mock(InfraConfigCenterService.class);

    when(providerService.capabilities())
        .thenReturn(
            new InfraCapabilitiesView(
                "SYSTEM", true, true, true, true, true, true, true, true, true, true, true, true, true, true));
    when(snapshotPort.collectSnapshot())
        .thenReturn(
            new InfraMonitoringSnapshot(
                2,
                2,
                3,
                3,
                10,
                25,
                6,
                100L,
                1L,
                new BrokerOverviewView(
                    "rabbitmq-default",
                    "RABBITMQ",
                    HealthStatus.UP,
                    "rabbit@node1",
                    "3.13",
                    1,
                    4,
                    6,
                    2,
                    4,
                    3,
                    0L,
                    0L,
                    1.2,
                    1.2,
                    "OK",
                    Instant.now()),
                new EventLedgerSummaryView(true, 0, 0, 0, 0, 0, 0, 0),
                0L,
                List.of(),
                List.of(),
                Instant.now()));
    when(providerService.createProvider(any()))
        .thenThrow(
            new InfraException(
                409,
                "INFRA_PROVIDER_CODE_EXISTS",
                "infra.error.providerCodeExists",
                "中间件连接编码已存在"));
    when(serviceMonitor.refreshRouteCache(any()))
        .thenThrow(new AccessDeniedException("sensitive internal role dump"));

    MockMvc mvc =
        MockMvcBuilders.standaloneSetup(
                new InfraCapabilitiesAndSnapshotController(providerService, snapshotPort),
                new InfraProviderConfigController(providerService),
                new InfraServiceMonitorController(serviceMonitor, providerService),
                new InfraMessageBrokerController(brokerService, providerService),
                new InfraConfigCenterController(configService, providerService))
            .setControllerAdvice(new InfraExceptionHandler())
            .build();

    mvc.perform(get("/infra/capabilities"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.scopeType").value("SYSTEM"))
        .andExpect(jsonPath("$.canViewCockpit").value(true));

    mvc.perform(get("/infra/snapshot"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalServices").value(2))
        .andExpect(jsonPath("$.rpcRouteCount").value(10));

    mvc.perform(
            post("/infra/providers")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"dup\",\"name\":\"Dup\",\"category\":\"MESSAGE_BROKER\",\"providerType\":\"RABBITMQ\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INFRA_PROVIDER_CODE_EXISTS"))
        .andExpect(jsonPath("$.messageKey").value("infra.error.providerCodeExists"));

    String deniedBody =
        mvc.perform(
                post("/infra/routes/refresh-cache")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"check\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("INFRA_ACCESS_DENIED"))
            .andExpect(jsonPath("$.messageKey").value("infra.error.accessDenied"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertTrue(!deniedBody.contains("sensitive internal role dump"));
  }
}
