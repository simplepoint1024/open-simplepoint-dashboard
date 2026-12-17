package org.simplepoint.plugin.mail.rest;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.plugin.mail.api.MailException;
import org.simplepoint.plugin.mail.api.model.MailContentType;
import org.simplepoint.plugin.mail.api.model.MailMessageStatus;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountOption;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountTestResult;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailMessagePageView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailMessageView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewResponse;
import org.simplepoint.plugin.mail.api.model.MailModels.MailStatisticsView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateVariableSpec;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateView;
import org.simplepoint.plugin.mail.api.model.MailPriority;
import org.simplepoint.plugin.mail.api.model.MailScopeType;
import org.simplepoint.plugin.mail.api.model.MailSecurityMode;
import org.simplepoint.plugin.mail.api.model.MailSendSource;
import org.simplepoint.plugin.mail.api.service.MailAccountService;
import org.simplepoint.plugin.mail.api.service.MailMessageService;
import org.simplepoint.plugin.mail.api.service.MailTemplateService;
import org.simplepoint.plugin.mail.rest.configuration.MailHttpModule;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class MailControllersMockMvcTest {

  private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

  private MailAccountService accountService;
  private MailTemplateService templateService;
  private MailMessageService messageService;
  private MockMvc mockMvc;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    accountService = mock(MailAccountService.class);
    templateService = mock(MailTemplateService.class);
    messageService = mock(MailMessageService.class);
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
          return root;
        };
    when(detailsProviderService.getDialect(JsonSchemaGenerator.class)).thenReturn(schemaGenerator);
    ObjectProvider<DetailsProviderService> detailsProvider = mock(ObjectProvider.class);
    when(detailsProvider.getIfAvailable()).thenReturn(detailsProviderService);
    mockMvc =
        MockMvcBuilders.standaloneSetup(
                new MailAccountController(accountService, detailsProvider),
                new MailTemplateController(templateService, detailsProvider),
                new MailMessageController(messageService, detailsProvider))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .setControllerAdvice(new MailExceptionHandler())
            .build();
  }

  @Test
  void mailAccountControllerSupportsFullLifecycleAndOptionsAndTest() throws Exception {
    MailAccountView view = sampleAccountView("acc-1", "primary", true);
    when(accountService.listAccounts()).thenReturn(List.of(view));
    when(accountService.listAccountOptions())
        .thenReturn(
            List.of(
                new MailAccountOption(
                    "acc-1", "primary", "Primary", "noreply@example.com", "SimplePoint", true, true)));
    when(accountService.getAccount("acc-1")).thenReturn(view);
    when(accountService.createAccount(any())).thenReturn(view);
    when(accountService.updateAccount(eq("acc-1"), any())).thenReturn(view);
    doNothing().when(accountService).deleteAccount("acc-1");
    when(accountService.setDefault("acc-1")).thenReturn(view);
    when(accountService.testAccount(eq("acc-1"), any()))
        .thenReturn(new MailAccountTestResult(true, "OK", "msg-1", NOW));

    mockMvc
        .perform(get("/system/mail/accounts"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].code").value("primary"))
        .andExpect(jsonPath("$[0].hasPassword").value(true));

    mockMvc
        .perform(get("/system/mail/accounts/options"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].code").value("primary"))
        .andExpect(jsonPath("$[0].host").doesNotExist());

    mockMvc
        .perform(get("/system/mail/accounts/acc-1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("acc-1"));

    mockMvc
        .perform(
            post("/system/mail/accounts")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"code\":\"primary\",\"name\":\"Primary\",\"host\":\"smtp.example.com\","
                        + "\"fromAddress\":\"noreply@example.com\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.defaultAccount").value(true));

    mockMvc
        .perform(
            put("/system/mail/accounts/acc-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"code\":\"primary\",\"name\":\"Primary Updated\",\"host\":\"smtp.example.com\","
                        + "\"fromAddress\":\"noreply@example.com\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("acc-1"));

    mockMvc
        .perform(post("/system/mail/accounts/acc-1/default"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.defaultAccount").value(true));

    mockMvc
        .perform(
            post("/system/mail/accounts/acc-1/test")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"testRecipient\":\"qa@example.com\",\"sendTestMail\":true}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.messageId").value("msg-1"));

    mockMvc.perform(delete("/system/mail/accounts/acc-1")).andExpect(status().isOk());
    verify(accountService).deleteAccount("acc-1");
  }

  @Test
  void mailTemplateControllerSupportsCrudOptionsAndPreview() throws Exception {
    MailTemplateView tpl = sampleTemplateView("tpl-1", "welcome");
    when(templateService.listTemplates("AUTH", "login")).thenReturn(List.of(tpl));
    when(templateService.listTemplateOptions()).thenReturn(List.of(tpl));
    when(templateService.getTemplate("tpl-1")).thenReturn(tpl);
    when(templateService.createTemplate(any())).thenReturn(tpl);
    when(templateService.updateTemplate(eq("tpl-1"), any())).thenReturn(tpl);
    doNothing().when(templateService).deleteTemplate("tpl-1");
    when(templateService.previewTemplate(any()))
        .thenReturn(
            new MailPreviewResponse(
                "Hello Alice", "<p>Hi Alice</p>", "Hi Alice", MailContentType.MULTIPART,
                "primary", "Primary", "noreply@example.com", "SimplePoint", List.of(), List.of()));

    mockMvc
        .perform(get("/mail/templates").param("category", "AUTH").param("keyword", "login"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].code").value("welcome"));

    mockMvc
        .perform(get("/mail/templates/options"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value("tpl-1"));

    mockMvc
        .perform(get("/mail/templates/tpl-1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.code").value("welcome"));

    mockMvc
        .perform(
            post("/mail/templates")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"code\":\"welcome\",\"name\":\"Welcome\",\"subjectTemplate\":\"Hi\","
                        + "\"htmlBodyTemplate\":\"<p>Hi</p>\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("tpl-1"));

    mockMvc
        .perform(
            put("/mail/templates/tpl-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"code\":\"welcome\",\"name\":\"Welcome2\",\"subjectTemplate\":\"Hi\","
                        + "\"htmlBodyTemplate\":\"<p>Hi</p>\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.code").value("welcome"));

    mockMvc
        .perform(
            post("/mail/templates/preview")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"templateId\":\"tpl-1\",\"variables\":{\"user\":\"Alice\"}}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subject").value("Hello Alice"))
        .andExpect(jsonPath("$.resolvedAccountCode").value("primary"));

    mockMvc.perform(delete("/mail/templates/tpl-1")).andExpect(status().isOk());
    verify(templateService).deleteTemplate("tpl-1");
  }

  @Test
  void mailMessageControllerSupportsListStatsGetSendPreviewAndResend() throws Exception {
    MailMessageView msg = sampleMessageView("msg-1", MailSendSource.MANUAL, MailMessageStatus.SENT);
    when(messageService.listMessages(
            0, 50, MailScopeType.TENANT, MailSendSource.MANUAL, MailMessageStatus.SENT, "primary", "inv"))
        .thenReturn(new MailMessagePageView(List.of(msg), 0, 50, 1L, 1));
    when(messageService.statistics())
        .thenReturn(new MailStatisticsView(10, 8, 2, 0, 6, 4, 2, "primary", true));
    when(messageService.getMessage("msg-1")).thenReturn(msg);
    when(messageService.sendManual(any())).thenReturn(msg);
    when(messageService.preview(any()))
        .thenReturn(
            new MailPreviewResponse(
                "Preview Sub", "<p>Body</p>", null, MailContentType.HTML,
                "primary", "Primary", "noreply@example.com", "SimplePoint", List.of(), List.of()));
    when(messageService.resend("msg-1")).thenReturn(msg);

    mockMvc
        .perform(
            get("/mail/messages")
                .param("page", "0")
                .param("size", "50")
                .param("scopeType", "TENANT")
                .param("sendSource", "MANUAL")
                .param("status", "SENT")
                .param("accountCode", "primary")
                .param("keyword", "inv"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].sendSource").value("MANUAL"));

    mockMvc
        .perform(get("/mail/messages/stats"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalCount").value(10))
        .andExpect(jsonPath("$.mailConfigured").value(true));

    mockMvc
        .perform(get("/mail/messages/msg-1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("msg-1"));

    mockMvc
        .perform(
            post("/mail/messages/send")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"to\":[\"user@example.com\"],\"subject\":\"Hello\",\"htmlBody\":\"<p>Hi</p>\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SENT"));

    mockMvc
        .perform(
            post("/mail/messages/preview")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"subject\":\"Preview Sub\",\"htmlBody\":\"<p>Body</p>\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subject").value("Preview Sub"));

    mockMvc
        .perform(post("/mail/messages/msg-1/resend"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("msg-1"));
  }

  @Test
  void pageAndSchemaEndpointsExposeTableContractsAndFilterButtonsByCapabilities() throws Exception {
    // Verify 1-arg backwards-compatible constructors remain usable
    assertNotNull(new MailAccountController(accountService));
    assertNotNull(new MailTemplateController(templateService));
    assertNotNull(new MailMessageController(messageService));

    MailAccountView account = sampleAccountView("acc-1", "primary", true);
    MailMessageView message =
        sampleMessageView("msg-1", MailSendSource.MANUAL, MailMessageStatus.SENT);
    MailTemplateView template = sampleTemplateView("tpl-1", "welcome");

    when(accountService.queryPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(account), PageRequest.of(0, 50), 1));
    when(messageService.queryPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(message), PageRequest.of(0, 50), 1));
    when(templateService.queryPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(template), PageRequest.of(0, 50), 1));

    mockMvc
        .perform(get("/system/mail/accounts/page").param("page", "0").param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].code").value("primary"))
        .andExpect(jsonPath("$.totalElements").value(1));

    mockMvc
        .perform(get("/mail/messages/page").param("page", "0").param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].subject").value("Hello"))
        .andExpect(jsonPath("$.totalElements").value(1));

    mockMvc
        .perform(get("/mail/templates/page").param("page", "0").param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].code").value("welcome"))
        .andExpect(jsonPath("$.totalElements").value(1));

    // Accounts schema button filtering: full manage+test vs test-only vs view-only
    when(accountService.capabilities()).thenReturn(Map.of("view", true, "manage", true, "test", true));
    mockMvc
        .perform(get("/system/mail/accounts/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema['x-query'].fields.securityMode.sortable").value(true))
        .andExpect(jsonPath("$.buttons", hasSize(5)))
        .andExpect(
            jsonPath(
                "$.buttons[*].key",
                containsInAnyOrder("add", "edit", "setDefault", "test", "delete")));

    when(accountService.capabilities())
        .thenReturn(Map.of("view", true, "manage", false, "test", true));
    mockMvc
        .perform(get("/system/mail/accounts/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(1)))
        .andExpect(jsonPath("$.buttons[0].key").value("test"));

    when(accountService.capabilities())
        .thenReturn(Map.of("view", true, "manage", false, "test", false));
    mockMvc
        .perform(get("/system/mail/accounts/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(0)));

    // Messages schema button filtering: view+send vs view-only
    when(messageService.capabilities()).thenReturn(Map.of("view", true, "send", true));
    mockMvc
        .perform(get("/mail/messages/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema['x-query'].fields.operatorName.sortable").value(true))
        .andExpect(jsonPath("$.buttons", hasSize(3)))
        .andExpect(
            jsonPath("$.buttons[*].key", containsInAnyOrder("compose", "detail", "resend")));

    when(messageService.capabilities()).thenReturn(Map.of("view", true, "send", false));
    mockMvc
        .perform(get("/mail/messages/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(1)))
        .andExpect(jsonPath("$.buttons[0].key").value("detail"));

    // Templates schema button filtering: view+manage vs view-only
    when(templateService.capabilities()).thenReturn(Map.of("view", true, "manage", true));
    mockMvc
        .perform(get("/mail/templates/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema['x-query'].fields.scopeType.sortable").value(true))
        .andExpect(jsonPath("$.buttons", hasSize(4)))
        .andExpect(
            jsonPath("$.buttons[*].key", containsInAnyOrder("add", "edit", "preview", "delete")));

    when(templateService.capabilities()).thenReturn(Map.of("view", true, "manage", false));
    mockMvc
        .perform(get("/mail/templates/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons", hasSize(1)))
        .andExpect(jsonPath("$.buttons[0].key").value("preview"));
  }

  @Test
  void exceptionHandlerMapsDomainInvalidAndConflictErrors() throws Exception {
    when(accountService.setDefault("disabled-id"))
        .thenThrow(
            new MailException(
                400,
                "MAIL_DEFAULT_ACCOUNT_DISABLED",
                "mail.error.defaultAccountDisabled",
                "不能将已禁用的发信账号设为默认账号"));
    mockMvc
        .perform(post("/system/mail/accounts/disabled-id/default"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MAIL_DEFAULT_ACCOUNT_DISABLED"))
        .andExpect(jsonPath("$.messageKey").value("mail.error.defaultAccountDisabled"));

    when(templateService.getTemplate("bad-arg"))
        .thenThrow(new IllegalArgumentException("bad argument"));
    mockMvc
        .perform(get("/mail/templates/bad-arg"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("MAIL_INVALID_REQUEST"))
        .andExpect(jsonPath("$.messageKey").value("mail.error.invalidRequest"));

    when(messageService.resend("stale"))
        .thenThrow(new OptimisticLockingFailureException("stale version"));
    mockMvc
        .perform(post("/mail/messages/stale/resend"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("MAIL_CONFLICT"))
        .andExpect(jsonPath("$.messageKey").value("mail.error.conflict"));

    when(accountService.createAccount(any()))
        .thenThrow(new DataIntegrityViolationException("duplicate key"));
    mockMvc
        .perform(
            post("/system/mail/accounts")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"dup\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("MAIL_CONFLICT"));
  }

  @Test
  void mailHttpModuleMetadataMatchesCompositionStandards() throws Exception {
    PlatformModule mod = MailHttpModule.class.getAnnotation(PlatformModule.class);
    assertNotNull(new MailHttpModule());
    assertNotNull(mod);
    assertEquals("mail-http", mod.id());
    assertEquals(ModuleAuthorizationInitializer.class, mod.initializers()[0]);
    assertEquals("mail", mod.requires()[0].id());

    ModuleHttp http = MailHttpModule.class.getAnnotation(ModuleHttp.class);
    assertNotNull(http);
    assertEquals("/common", http.namespace());
    assertEquals(ControllerHttpRoutes.class, http.routes());

    ModuleMigrations migrations = MailHttpModule.class.getAnnotation(ModuleMigrations.class);
    assertNotNull(migrations);
    assertFalse(migrations.ownsSchema());

    try (InputStream in =
        MailHttpModule.class
            .getClassLoader()
            .getResourceAsStream("META-INF/simplepoint/modules.imports")) {
      assertNotNull(in);
      assertEquals(
          MailHttpModule.class.getName(),
          new String(in.readAllBytes(), StandardCharsets.UTF_8).trim());
    }
  }

  private static MailAccountView sampleAccountView(
      final String id, final String code, final boolean defaultAccount) {
    return new MailAccountView(
        id, code, "Primary", "desc", "SMTP", "smtp.example.com", 587, "user", true,
        "noreply@example.com", "SimplePoint", null, MailSecurityMode.STARTTLS, true,
        10000, 15000, 15000, true, defaultAccount, 0, Map.of(), "SUCCESS", "OK", NOW,
        NOW, NOW, "admin", "admin", 0L);
  }

  private static MailTemplateView sampleTemplateView(final String id, final String code) {
    return new MailTemplateView(
        id, MailScopeType.TENANT, "tenant-a", code, "Welcome", "CUSTOM", "desc",
        "Hi {{user}}", "<p>Hi {{user}}</p>", "Hi {{user}}", MailContentType.MULTIPART,
        "primary", List.of(new MailTemplateVariableSpec("user", "User", true, null, "Alice")),
        false, true, true, true, NOW, NOW, "u1", "u1", 0L);
  }

  private static MailMessageView sampleMessageView(
      final String id, final MailSendSource source, final MailMessageStatus status) {
    return new MailMessageView(
        id, MailScopeType.TENANT, "tenant-a", "acc-1", "primary", "Primary", source,
        "manual.send", null, "noreply@example.com", "SimplePoint", List.of("user@example.com"),
        List.of(), List.of(), null, "Hello", "<p>Hi</p>", "Hi", MailContentType.HTML,
        List.of(), Map.of(), MailPriority.NORMAL, status, 0, "<id@smtp>", null, null, NOW,
        "u1", "User 1", "corr-1", NOW, NOW);
  }
}
