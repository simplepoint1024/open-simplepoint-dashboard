package org.simplepoint.plugin.notification.rest.controller;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.simplepoint.plugin.notification.api.WebhookException;
import org.simplepoint.plugin.notification.api.model.WebhookDeliveryStatus;
import org.simplepoint.plugin.notification.api.model.WebhookScopeType;
import org.simplepoint.plugin.notification.api.service.WebhookSubscriptionService;
import org.simplepoint.plugin.notification.api.vo.WebhookModels;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookCapabilitiesView;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookDeliveryView;
import org.simplepoint.plugin.notification.api.vo.WebhookModels.WebhookSubscriptionView;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** MockMvc tests for {@link NotificationWebhookController}. */
class NotificationWebhookControllerTest {

  private WebhookSubscriptionService service;
  private MockMvc mvc;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    service = mock(WebhookSubscriptionService.class);
    DetailsProviderService details = mock(DetailsProviderService.class);
    when(details.getDialect(JsonSchemaDetailsService.class))
        .thenReturn(mock(JsonSchemaDetailsService.class));
    ObjectMapper mapper = new ObjectMapper();
    JsonSchemaGenerator generator =
        modelClass -> {
          ObjectNode root = mapper.createObjectNode();
          root.put("type", "object");
          root.putObject("properties");
          return root;
        };
    when(details.getDialect(JsonSchemaGenerator.class)).thenReturn(generator);
    ObjectProvider<DetailsProviderService> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(details);

    mvc =
        MockMvcBuilders.standaloneSetup(new NotificationWebhookController(service, provider))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .build();
  }

  @Test
  void servesSchemaCrudTestPingDeliveriesReplayAndSafeErrors() throws Exception {
    Instant now = Instant.parse("2026-12-20T06:30:00Z");
    when(service.capabilities())
        .thenReturn(
            new WebhookCapabilitiesView(
                "TENANT", "t-1", true, true, WebhookModels.DEFAULT_SUPPORTED_EVENT_TYPES));

    mvc.perform(get("/notification/webhooks/capabilities"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canManage").value(true))
        .andExpect(jsonPath("$.supportedEventTypes", hasSize(5)));

    mvc.perform(get("/notification/webhooks/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema['x-query'].fields.code.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.encryptedSigningSecret").doesNotExist())
        .andExpect(
            jsonPath(
                "$.buttons[*].key",
                containsInAnyOrder("add", "edit", "testPing", "viewDeliveries", "delete")));

    mvc.perform(get("/notification/webhooks/deliveries/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(1)))
        .andExpect(jsonPath("$.buttons[0].key").value("replay"));

    WebhookSubscriptionView sub =
        new WebhookSubscriptionView(
            "wh-1",
            WebhookScopeType.TENANT,
            "t-1",
            "erp-hook",
            "ERP 通知",
            "https://hooks.example.com/events",
            true,
            "whs****9999",
            List.of("WORKFLOW_COMPLETED"),
            Map.of(),
            5000,
            3,
            true,
            "SUCCEEDED",
            now,
            now,
            now);
    WebhookDeliveryView delivery =
        new WebhookDeliveryView(
            "del-1",
            "wh-1",
            "t-1",
            "WEBHOOK_TEST_PING",
            "ping-1",
            "https://hooks.example.com/events",
            "{}",
            "sha256=abc",
            200,
            "ok",
            1,
            WebhookDeliveryStatus.SUCCEEDED,
            null,
            18L,
            now,
            now);

    when(service.createSubscription(any())).thenReturn(sub);
    when(service.querySubscriptionsPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(sub), PageRequest.of(0, 50), 1));
    when(service.testPing("wh-1")).thenReturn(delivery);
    when(service.queryDeliveriesPage(eq("wh-1"), any(), any()))
        .thenReturn(new PageImpl<>(List.of(delivery), PageRequest.of(0, 50), 1));
    when(service.replayDelivery("del-1")).thenReturn(delivery);

    mvc.perform(
            post("/notification/webhooks")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"code\":\"erp-hook\",\"name\":\"ERP 通知\",\"targetUrl\":\"https://hooks.example.com/events\",\"eventTypes\":[\"WORKFLOW_COMPLETED\"]}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("wh-1"))
        .andExpect(jsonPath("$.signingSecretPreview").value("whs****9999"));

    mvc.perform(get("/notification/webhooks/page").param("page", "0").param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].code").value("erp-hook"));

    mvc.perform(post("/notification/webhooks/wh-1/test-ping"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SUCCEEDED"));

    mvc.perform(
            get("/notification/webhooks/wh-1/deliveries/page").param("page", "0").param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("del-1"));

    mvc.perform(post("/notification/webhooks/deliveries/del-1/replay"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SUCCEEDED"));

    mvc.perform(delete("/notification/webhooks/wh-1")).andExpect(status().isOk());
    verify(service).deleteSubscription("wh-1");

    when(service.createSubscription(any()))
        .thenThrow(
            new WebhookException(
                400, "WEBHOOK_UNSAFE_URL", "notifications.webhooks.error.unsafeUrl", "禁止内网地址"));
    mvc.perform(
            post("/notification/webhooks")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"bad\",\"name\":\"Bad\",\"targetUrl\":\"http://169.254.169.254\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("WEBHOOK_UNSAFE_URL"))
        .andExpect(jsonPath("$.messageKey").value("notifications.webhooks.error.unsafeUrl"));

    when(service.querySubscriptionsPage(any(), any()))
        .thenThrow(new InvalidQueryException("非法筛选字段"));
    mvc.perform(get("/notification/webhooks/page").param("encryptedSigningSecret", "like:x"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("WEBHOOK_INVALID_QUERY"));
  }
}
