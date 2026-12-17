package org.simplepoint.plugin.notification.rest.controller;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.notification.api.model.MobilePlatform;
import org.simplepoint.plugin.notification.api.model.MobilePushChannel;
import org.simplepoint.plugin.notification.api.model.MobilePushOutboxStatus;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.service.MobilePushOpsService;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.AdminMobileDeviceView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushOutboxView;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobilePushPage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Tests standard table page/schema endpoints and legacy compatibility for mobile push ops. */
class NotificationMobileOpsControllerTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void outboxPageAndSchemaServeQueryContractAndAuthorizedButtons() throws Exception {
    MobilePushOpsService opsService = mock(MobilePushOpsService.class);
    MobilePushOutboxView view =
        new MobilePushOutboxView(
            "outbox-1",
            "user-1",
            "tenant-1",
            "workflow",
            NotificationPriority.HIGH,
            "待办提醒",
            "/my/todos",
            MobilePushOutboxStatus.DEAD,
            5,
            Instant.parse("2026-12-16T08:00:00Z"),
            null,
            "HTTP 503",
            Instant.parse("2026-12-16T07:00:00Z"));
    when(opsService.queryOutboxPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(view), PageRequest.of(0, 50), 1));

    MockMvc mvc = standaloneMvc(new NotificationMobileOpsController(opsService, detailsProvider()));

    mvc.perform(
            get("/system/notifications/mobile/outbox/page")
                .param("status", "equals:DEAD")
                .param("page", "0")
                .param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("outbox-1"))
        .andExpect(jsonPath("$.content[0].status").value("DEAD"))
        .andExpect(jsonPath("$.content[0].priority").value("HIGH"))
        .andExpect(jsonPath("$.totalElements").value(1));

    mvc.perform(
            get("/system/notifications/mobile/outbox/page/schema")
                .requestAttr(
                    RequestContextHolder.AUTHORIZATION_CONTEXT_KEY,
                    context(Set.of("notifications.view", "notifications.publish"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema['x-query'].fields.status.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.priority.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.createdAt.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.dedupeKey").doesNotExist())
        .andExpect(jsonPath("$.buttons", hasSize(1)))
        .andExpect(jsonPath("$.buttons[0].key").value("retry"))
        .andExpect(jsonPath("$.buttons[0].authority").value("notifications.publish"));

    mvc.perform(
            get("/system/notifications/mobile/outbox/page/schema")
                .requestAttr(
                    RequestContextHolder.AUTHORIZATION_CONTEXT_KEY,
                    context(Set.of("notifications.view"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(0)));
  }

  @Test
  void devicesPageAndSchemaHidePushTokenAndFilterDeactivateButtonByAuthority() throws Exception {
    MobilePushOpsService opsService = mock(MobilePushOpsService.class);
    AdminMobileDeviceView device =
        new AdminMobileDeviceView(
            "dev-1",
            "user-1",
            "iphone-16",
            MobilePlatform.IOS,
            MobilePushChannel.APNS,
            "apns...9876",
            "1.2.0",
            "iOS 18",
            "zh-CN",
            true,
            Instant.parse("2026-12-16T08:00:00Z"),
            Instant.parse("2026-12-15T08:00:00Z"));
    when(opsService.queryDevicesPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(device), PageRequest.of(0, 50), 1));

    MockMvc mvc = standaloneMvc(new NotificationMobileOpsController(opsService, detailsProvider()));

    mvc.perform(
            get("/system/notifications/mobile/devices/page")
                .param("platform", "equals:IOS")
                .param("page", "0")
                .param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("dev-1"))
        .andExpect(jsonPath("$.content[0].tokenPreview").value("apns...9876"))
        .andExpect(jsonPath("$.content[0].active").value(true))
        .andExpect(jsonPath("$.totalElements").value(1));

    mvc.perform(
            get("/system/notifications/mobile/devices/page/schema")
                .requestAttr(
                    RequestContextHolder.AUTHORIZATION_CONTEXT_KEY,
                    context(Set.of("notifications.view", "notifications.publish"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema['x-query'].fields.platform.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.pushChannel.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.lastSeenAt.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.createdAt.sortable").value(true))
        .andExpect(jsonPath("$.schema['x-query'].fields.pushToken").doesNotExist())
        .andExpect(jsonPath("$.schema['x-query'].fields.tokenPreview").doesNotExist())
        .andExpect(jsonPath("$.buttons", hasSize(1)))
        .andExpect(jsonPath("$.buttons[0].key").value("deactivate"))
        .andExpect(jsonPath("$.buttons[0].danger").value(true))
        .andExpect(jsonPath("$.buttons[0].authority").value("notifications.publish"));

    mvc.perform(
            get("/system/notifications/mobile/devices/page/schema")
                .requestAttr(
                    RequestContextHolder.AUTHORIZATION_CONTEXT_KEY,
                    context(Set.of("notifications.view"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(0)));
  }

  @Test
  void invalidQueryReturnsSafeBadRequestAndLegacyConstructorRemainsCompatible() throws Exception {
    MobilePushOpsService opsService = mock(MobilePushOpsService.class);
    when(opsService.queryDevicesPage(any(), any()))
        .thenThrow(new InvalidQueryException("此字段或操作未开放查询"));
    when(opsService.listOutbox(null, null, null, 0, 50))
        .thenReturn(new MobilePushPage<>(List.of(), 0, 0, 50));
    when(opsService.retryOutboxItem("outbox-1"))
        .thenReturn(
            new MobilePushOutboxView(
                "outbox-1",
                "user-1",
                null,
                "system",
                NotificationPriority.NORMAL,
                "标题",
                null,
                MobilePushOutboxStatus.PENDING,
                0,
                Instant.now(),
                null,
                null,
                Instant.now()));

    MockMvc mvc = standaloneMvc(new NotificationMobileOpsController(opsService));

    mvc.perform(get("/system/notifications/mobile/devices/page").param("pushToken", "like:abc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_QUERY"));

    mvc.perform(get("/system/notifications/mobile/outbox"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));

    mvc.perform(post("/system/notifications/mobile/outbox/outbox-1/retry"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING"));
    verify(opsService).retryOutboxItem("outbox-1");
  }

  private MockMvc standaloneMvc(final NotificationMobileOpsController controller) {
    return MockMvcBuilders.standaloneSetup(controller)
        .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
        .build();
  }

  @SuppressWarnings("unchecked")
  private ObjectProvider<DetailsProviderService> detailsProvider() {
    DetailsProviderService details = mock(DetailsProviderService.class);
    when(details.getDialect(JsonSchemaDetailsService.class))
        .thenReturn(mock(JsonSchemaDetailsService.class));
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
    return provider;
  }

  private static AuthorizationContext context(final Set<String> resources) {
    AuthorizationContext context = new AuthorizationContext();
    context.setScopeType(AuthorizationScopeType.PLATFORM);
    context.setIsAdministrator(false);
    context.setResources(resources);
    return context;
  }
}
