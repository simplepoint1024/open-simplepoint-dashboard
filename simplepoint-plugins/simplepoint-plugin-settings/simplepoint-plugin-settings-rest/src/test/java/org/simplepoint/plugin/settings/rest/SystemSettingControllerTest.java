package org.simplepoint.plugin.settings.rest;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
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
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.plugin.settings.api.SystemSettingException;
import org.simplepoint.plugin.settings.api.constants.SystemSettingKeys;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingCreateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingView;
import org.simplepoint.plugin.settings.api.service.SystemSettingService;
import org.simplepoint.plugin.settings.rest.configuration.SettingsHttpModule;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SystemSettingControllerTest {

  private SystemSettingService service;
  private MockMvc mockMvc;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    service = mock(SystemSettingService.class);
    DetailsProviderService detailsProviderService = mock(DetailsProviderService.class);
    when(detailsProviderService.getDialect(JsonSchemaDetailsService.class))
        .thenReturn(mock(JsonSchemaDetailsService.class));
    ObjectMapper mapper = new ObjectMapper();
    JsonSchemaGenerator schemaGenerator =
        modelClass -> {
          ObjectNode root = mapper.createObjectNode();
          root.put("type", "object");
          ObjectNode properties = root.putObject("properties");
          properties.putObject("settingKey").put("type", "string").put("x-order", 0);
          properties.putObject("name").put("type", "string").put("x-order", 1);
          return root;
        };
    when(detailsProviderService.getDialect(JsonSchemaGenerator.class)).thenReturn(schemaGenerator);
    ObjectProvider<DetailsProviderService> detailsProvider = mock(ObjectProvider.class);
    when(detailsProvider.getIfAvailable()).thenReturn(detailsProviderService);
    mockMvc =
        MockMvcBuilders.standaloneSetup(new SystemSettingController(service, detailsProvider))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .setControllerAdvice(new SystemSettingExceptionHandler())
            .build();
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    SecurityContextHolder.clearContext();
  }

  @Test
  void authPolicyAndPublicSettingsEndpointsReturnExpectedBodies() throws Exception {
    when(service.getAuthSecurityPolicy()).thenReturn(new AuthSecurityPolicyView(true, false, true));
    mockMvc
        .perform(get("/system/settings/auth-policy"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.requireEmailVerificationOnRegister").value(true))
        .andExpect(jsonPath("$.requirePhoneVerificationOnRegister").value(false))
        .andExpect(jsonPath("$.enforceTwoFactor").value(true));

    when(service.getPublicSettings())
        .thenReturn(Map.of(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, "true"));
    mockMvc
        .perform(get("/system/settings/public"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$['auth.security.enforce_2fa']").value("true"));
  }

  @Test
  void listGetCreateUpdateBatchResetAndDeleteEndpointsDelegateCleanly() throws Exception {
    SystemSettingView twoFactorView = sampleView(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, "true", false, true);
    SystemSettingView secretView =
        sampleView("notification.sms.secret", SystemSettingModels.SENSITIVE_MASK, true, false);

    when(service.list("SECURITY", "2fa")).thenReturn(List.of(twoFactorView));
    mockMvc
        .perform(get("/system/settings").param("category", "SECURITY").param("keyword", "2fa"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].settingKey").value(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA))
        .andExpect(jsonPath("$[0].builtIn").value(true));

    when(service.getByKey(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA)).thenReturn(twoFactorView);
    mockMvc
        .perform(get("/system/settings/" + SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.settingKey").value(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA))
        .andExpect(jsonPath("$.value").value("true"));

    when(service.create(any())).thenReturn(secretView);
    mockMvc
        .perform(
            post("/system/settings")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "settingKey": "notification.sms.secret",
                      "category": "NOTIFICATION",
                      "name": "短信密钥",
                      "valueType": "SECRET",
                      "value": "raw-secret",
                      "sensitive": true,
                      "publicReadable": false,
                      "sortOrder": 50
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.value").value(SystemSettingModels.SENSITIVE_MASK))
        .andExpect(jsonPath("$.sensitive").value(true));

    when(service.update(eq(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA), any()))
        .thenReturn(twoFactorView);
    mockMvc
        .perform(
            put("/system/settings/" + SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":\"true\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.value").value("true"));

    when(service.batchUpdate(any())).thenReturn(List.of(twoFactorView));
    mockMvc
        .perform(
            post("/system/settings/batch")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "items": [
                        {"settingKey": "auth.security.enforce_2fa", "value": "true"}
                      ]
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].settingKey").value(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA));

    SystemSettingView resetView = sampleView(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, "false", false, true);
    when(service.resetToDefault(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA)).thenReturn(resetView);
    mockMvc
        .perform(post("/system/settings/" + SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA + "/reset"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.value").value("false"));

    doNothing().when(service).delete("notification.sms.secret");
    mockMvc.perform(delete("/system/settings/notification.sms.secret")).andExpect(status().isOk());
    verify(service).delete("notification.sms.secret");
  }

  @Test
  void pageAndPageSchemaEndpointsReturnPagedDataSchemaAndPermissionFilteredButtons()
      throws Exception {
    SystemSettingView twoFactorView =
        sampleView(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, "true", false, true);
    when(service.queryPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(twoFactorView), PageRequest.of(0, 50), 1));

    mockMvc
        .perform(
            get("/system/settings/page")
                .param("category", "equals:SECURITY")
                .param("page", "0")
                .param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].settingKey").value(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA))
        .andExpect(jsonPath("$.totalElements").value(1));

    when(service.queryPage(any(), any()))
        .thenThrow(new InvalidQueryException("此字段或操作未开放查询"));
    mockMvc
        .perform(get("/system/settings/page").param("badField", "equals:x"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("SETTINGS_INVALID_REQUEST"))
        .andExpect(jsonPath("$.messageKey").value("settings.error.invalidRequest"));

    // SYSTEM manager receives full schema, x-query contract, and all 4 management buttons
    AuthorizationContext managerCtx = new AuthorizationContext();
    managerCtx.setUserId("sys-mgr");
    managerCtx.setScopeType(AuthorizationScopeType.SYSTEM);
    managerCtx.setIsAdministrator(false);
    managerCtx.setResources(Set.of("system.settings.manage"));

    mockMvc
        .perform(
            get("/system/settings/page/schema")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, managerCtx))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema['x-query'].version").value(1))
        .andExpect(jsonPath("$.schema['x-query'].fields.settingKey.sortable").value(true))
        .andExpect(jsonPath("$.buttons.length()").value(4));

    // SYSTEM viewer without manage authority receives schema but 0 mutation buttons
    AuthorizationContext viewerCtx = new AuthorizationContext();
    viewerCtx.setUserId("sys-viewer");
    viewerCtx.setScopeType(AuthorizationScopeType.SYSTEM);
    viewerCtx.setIsAdministrator(false);
    viewerCtx.setResources(Set.of("system.settings.view"));

    mockMvc
        .perform(
            get("/system/settings/page/schema")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, viewerCtx))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons.length()").value(0));

    // Non-SYSTEM scope rejected with 403
    AuthorizationContext platformCtx = new AuthorizationContext();
    platformCtx.setUserId("plat-admin");
    platformCtx.setScopeType(AuthorizationScopeType.PLATFORM);
    platformCtx.setIsAdministrator(true);

    mockMvc
        .perform(
            get("/system/settings/page/schema")
                .requestAttr(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, platformCtx))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("SETTINGS_SYSTEM_SCOPE_REQUIRED"));
  }

  @Test
  void exceptionHandlerMapsDomainValidationForbiddenAndConflictErrors() throws Exception {
    doThrow(
            SystemSettingException.conflict(
                "SETTINGS_BUILTIN_PROTECTED",
                "settings.error.builtInProtected",
                "内置系统参数不允许删除"))
        .when(service)
        .delete(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA);
    mockMvc
        .perform(delete("/system/settings/" + SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SETTINGS_BUILTIN_PROTECTED"))
        .andExpect(jsonPath("$.messageKey").value("settings.error.builtInProtected"));

    when(service.list(null, null))
        .thenThrow(
            SystemSettingException.forbidden(
                "SETTINGS_SYSTEM_SCOPE_REQUIRED",
                "settings.error.systemScopeRequired",
                "仅系统工作台允许访问系统参数设置"));
    mockMvc
        .perform(get("/system/settings"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("SETTINGS_SYSTEM_SCOPE_REQUIRED"))
        .andExpect(jsonPath("$.messageKey").value("settings.error.systemScopeRequired"));

    when(service.getByKey("bad"))
        .thenThrow(new IllegalArgumentException("bad argument"));
    mockMvc
        .perform(get("/system/settings/bad"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("SETTINGS_INVALID_REQUEST"))
        .andExpect(jsonPath("$.messageKey").value("settings.error.invalidRequest"));

    when(service.getByKey("denied")).thenThrow(new AccessDeniedException("no access"));
    mockMvc
        .perform(get("/system/settings/denied"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("SETTINGS_FORBIDDEN"))
        .andExpect(jsonPath("$.messageKey").value("settings.error.forbidden"));

    when(service.resetToDefault("stale"))
        .thenThrow(new OptimisticLockingFailureException("version mismatch"));
    mockMvc
        .perform(post("/system/settings/stale/reset"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SETTINGS_CONFLICT"))
        .andExpect(jsonPath("$.messageKey").value("settings.error.conflict"));

    when(service.create(any())).thenThrow(new DataIntegrityViolationException("unique"));
    mockMvc
        .perform(
            post("/system/settings")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"settingKey\":\"dup.key\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SETTINGS_CONFLICT"));
  }

  @Test
  void methodSecurityAllowsAuthenticatedAuthPolicyWhileGuardingManagementEndpoints() {
    try (AnnotationConfigApplicationContext ctx =
        new AnnotationConfigApplicationContext(SecuredControllerConfig.class)) {
      final SystemSettingController secured = ctx.getBean(SystemSettingController.class);
      SystemSettingService mockSvc = ctx.getBean(SystemSettingService.class);
      when(mockSvc.getAuthSecurityPolicy())
          .thenReturn(new AuthSecurityPolicyView(false, false, true));
      when(mockSvc.getPublicSettings()).thenReturn(Map.of());
      when(mockSvc.list(null, null)).thenReturn(List.of());
      when(mockSvc.queryPage(any(), any())).thenReturn(new PageImpl<>(List.of()));

      // Ordinary authenticated user can read auth-policy & public, but cannot view/manage settings
      TestingAuthenticationToken regularUser =
          new TestingAuthenticationToken("user-1", "n/a", "ROLE_USER");
      regularUser.setAuthenticated(true);
      SecurityContextHolder.getContext().setAuthentication(regularUser);

      assertNotNull(secured.authPolicy().getBody());
      assertNotNull(secured.publicSettings().getBody());
      assertThrows(AccessDeniedException.class, () -> secured.list(null, null));
      assertThrows(
          AccessDeniedException.class, () -> secured.page(Map.of(), Pageable.unpaged()));
      assertThrows(AccessDeniedException.class, secured::pageSchema);
      assertThrows(
          AccessDeniedException.class,
          () ->
              secured.create(
                  new SystemSettingCreateRequest(
                      "a.b", "GENERAL", "A", null, "STRING", "v", "v", null, false, false, 1)));

      // User with system.settings.view can read list/detail, but cannot create/delete
      TestingAuthenticationToken viewer =
          new TestingAuthenticationToken("viewer-1", "n/a", "system.settings.view");
      viewer.setAuthenticated(true);
      SecurityContextHolder.getContext().setAuthentication(viewer);

      assertNotNull(secured.list(null, null).getBody());
      assertNotNull(secured.page(Map.of(), Pageable.unpaged()).getBody());
      assertThrows(AccessDeniedException.class, () -> secured.delete("a.b"));

      // User with system.settings.manage can manage
      TestingAuthenticationToken manager =
          new TestingAuthenticationToken("mgr-1", "n/a", "system.settings.manage");
      manager.setAuthenticated(true);
      SecurityContextHolder.getContext().setAuthentication(manager);

      assertNotNull(secured.list(null, null).getBody());
      secured.delete("a.b");
      verify(mockSvc).delete("a.b");
    }
  }

  @Test
  void httpModuleMetadataMatchesComposableHttpAdapterContract() throws IOException {
    PlatformModule pm = SettingsHttpModule.class.getAnnotation(PlatformModule.class);
    assertNotNull(pm);
    assertEquals("settings-http", pm.id());
    assertArrayEquals(new String[] {"org.simplepoint.plugin.settings.rest"}, pm.packages());
    assertEquals(1, pm.requires().length);
    assertEquals("settings", pm.requires()[0].id());
    assertArrayEquals(new Class<?>[] {ModuleAuthorizationInitializer.class}, pm.initializers());

    ModuleHttp http = SettingsHttpModule.class.getAnnotation(ModuleHttp.class);
    assertNotNull(http);
    assertEquals("/common", http.namespace());
    assertEquals(ControllerHttpRoutes.class, http.routes());

    ModuleMigrations migrations = SettingsHttpModule.class.getAnnotation(ModuleMigrations.class);
    assertNotNull(migrations);
    assertFalse(migrations.ownsSchema());

    try (InputStream in =
        getClass()
            .getClassLoader()
            .getResourceAsStream("META-INF/simplepoint/modules.imports")) {
      assertNotNull(in);
      String content = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
      assertEquals(SettingsHttpModule.class.getName(), content);
    }
  }

  private static SystemSettingView sampleView(
      final String key,
      final String value,
      final boolean sensitive,
      final boolean builtIn) {
    return new SystemSettingView(
        "id-" + key,
        key,
        "SECURITY",
        "测试参数",
        "描述",
        sensitive ? "SECRET" : "BOOLEAN",
        value,
        value != null && !value.isEmpty(),
        "false",
        null,
        sensitive,
        builtIn,
        !sensitive,
        30,
        Instant.parse("2026-12-16T08:00:00Z"),
        "sys-admin-1",
        "System Admin",
        1L);
  }

  @Configuration
  @EnableMethodSecurity
  static class SecuredControllerConfig {
    @Bean
    SystemSettingService systemSettingService() {
      return mock(SystemSettingService.class);
    }

    @Bean
    SystemSettingController systemSettingController(final SystemSettingService service) {
      return new SystemSettingController(service);
    }
  }
}
