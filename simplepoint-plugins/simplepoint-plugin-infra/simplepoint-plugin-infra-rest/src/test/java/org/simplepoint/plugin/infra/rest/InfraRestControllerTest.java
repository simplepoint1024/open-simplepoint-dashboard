package org.simplepoint.plugin.infra.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.platform.composition.ModuleCatalog;
import org.simplepoint.platform.composition.ModuleHttpPlan;
import org.simplepoint.plugin.infra.api.InfraException;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerOverviewView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventLedgerSummaryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraCapabilitiesView;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraMonitoringSnapshot;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertEvaluationSummary;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertEventStatus;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertEventView;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertMetricKey;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertOperator;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertRuleView;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertSeverity;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.MetricSnapshotPoint;
import org.simplepoint.plugin.infra.api.service.InfraConfigCenterService;
import org.simplepoint.plugin.infra.api.service.InfraMessageBrokerService;
import org.simplepoint.plugin.infra.api.service.InfraMonitoringSnapshotService;
import org.simplepoint.plugin.infra.api.service.InfraObservabilityService;
import org.simplepoint.plugin.infra.api.service.InfraProviderConfigService;
import org.simplepoint.plugin.infra.api.service.InfraServiceMonitorService;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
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
    final InfraMessageBrokerService brokerService = mock(InfraMessageBrokerService.class);
    final InfraConfigCenterService configService = mock(InfraConfigCenterService.class);
    InfraObservabilityService observabilityService = mock(InfraObservabilityService.class);

    Instant now = Instant.now();
    MetricSnapshotPoint point =
        new MetricSnapshotPoint("snap-1", now, 2, 2, 0, 0, 41, 1.0, 4, 12L, 0L, 0L, 0L, 0L);
    AlertRuleView rule =
        new AlertRuleView(
            "rule-1",
            "dlq-backlog",
            "死信队列堆积告警",
            AlertMetricKey.MQ_DLQ_MESSAGES,
            AlertOperator.GTE,
            1.0,
            AlertSeverity.CRITICAL,
            15,
            List.of("IN_APP"),
            null,
            true,
            null,
            now,
            now);
    AlertEventView event =
        new AlertEventView(
            "evt-1",
            "rule-1",
            "dlq-backlog",
            "死信队列堆积告警",
            AlertMetricKey.MQ_DLQ_MESSAGES,
            3.0,
            1.0,
            AlertSeverity.CRITICAL,
            AlertEventStatus.ACKNOWLEDGED,
            "[CRITICAL] 死信队列堆积告警",
            now,
            null,
            "Ops Admin",
            now);
    when(observabilityService.history(12)).thenReturn(List.of(point));
    when(observabilityService.captureAndEvaluateNow())
        .thenReturn(new AlertEvaluationSummary(point, 3, 1, 0, 0, 1));
    when(observabilityService.queryRules(any(), any()))
        .thenReturn(new PageImpl<>(List.of(rule), PageRequest.of(0, 50), 1));
    when(observabilityService.createRule(any())).thenReturn(rule);
    when(observabilityService.updateRule(any(), any())).thenReturn(rule);
    when(observabilityService.queryEvents(any(), any()))
        .thenReturn(new PageImpl<>(List.of(event), PageRequest.of(0, 50), 1));
    when(observabilityService.acknowledgeEvent(any(), any())).thenReturn(event);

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

    DetailsProviderService detailsProvider = mock(DetailsProviderService.class);
    JsonSchemaDetailsService formSchemaService = mock(JsonSchemaDetailsService.class);
    JsonSchemaGenerator jsonSchemaGenerator = mock(JsonSchemaGenerator.class);
    when(detailsProvider.getDialect(JsonSchemaDetailsService.class)).thenReturn(formSchemaService);
    when(detailsProvider.getDialect(JsonSchemaGenerator.class)).thenReturn(jsonSchemaGenerator);
    ObjectMapper objectMapper = new ObjectMapper();
    when(jsonSchemaGenerator.generateSchema(any())).thenAnswer(inv -> objectMapper.createObjectNode());
    StaticListableBeanFactory beanFactory = new StaticListableBeanFactory();
    beanFactory.addBean("detailsProvider", detailsProvider);

    MockMvc mvc =
        MockMvcBuilders.standaloneSetup(
                new InfraCapabilitiesAndSnapshotController(providerService, snapshotPort),
                new InfraProviderConfigController(providerService),
                new InfraServiceMonitorController(serviceMonitor, providerService),
                new InfraMessageBrokerController(brokerService, providerService),
                new InfraConfigCenterController(configService, providerService),
                new InfraObservabilityController(
                    observabilityService,
                    providerService,
                    beanFactory.getBeanProvider(DetailsProviderService.class)))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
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

    mvc.perform(get("/infra/cockpit/history").param("hours", "12"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value("snap-1"))
        .andExpect(jsonPath("$[0].routeCount").value(41));

    mvc.perform(post("/infra/alerts/evaluate"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.evaluatedRules").value(3))
        .andExpect(jsonPath("$.firedCount").value(1));

    mvc.perform(get("/infra/alerts/rules"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].code").value("dlq-backlog"));

    mvc.perform(get("/infra/alerts/rules/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons[0].key").value("add"));

    mvc.perform(
            post("/infra/alerts/rules")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"code\":\"dlq-backlog\",\"name\":\"DLQ\",\"metricKey\":\"MQ_DLQ_MESSAGES\","
                        + "\"operator\":\"GTE\",\"thresholdValue\":1,\"severity\":\"CRITICAL\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.code").value("dlq-backlog"));

    mvc.perform(
            put("/infra/alerts/rules/rule-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"code\":\"dlq-backlog\",\"name\":\"DLQ\",\"metricKey\":\"MQ_DLQ_MESSAGES\","
                        + "\"operator\":\"GTE\",\"thresholdValue\":1,\"severity\":\"CRITICAL\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("rule-1"));

    mvc.perform(delete("/infra/alerts/rules/rule-1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.deleted").value(true));

    mvc.perform(get("/infra/alerts/events"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].status").value("ACKNOWLEDGED"));

    mvc.perform(get("/infra/alerts/events/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons[0].key").value("acknowledge"));

    mvc.perform(
            post("/infra/alerts/events/evt-1/acknowledge")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"ack\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"));
  }
}
