package org.simplepoint.plugin.registry.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.InputStream;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.BuiltPluginPackage;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodeManifestPreviewResponse;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PlatformPluginStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCapabilitiesView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCatalogView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginExtensionView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginHealthResult;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginLifecycleAuditView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginPreflightItem;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginPreflightResult;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteExposeView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteManifestView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginValidationIssue;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantActivationStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UninstallPolicyMode;
import org.simplepoint.plugin.registry.api.service.PluginManagementService;
import org.simplepoint.plugin.registry.rest.configuration.PluginRegistryHttpModule;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PluginRestControllerTest {

  private static final Instant NOW = Instant.parse("2026-12-17T08:30:00Z");
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private PluginManagementService managementService;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    managementService = mock(PluginManagementService.class);
    ObjectProvider<DetailsProviderService> detailsProvider = detailsProvider();
    mockMvc =
        MockMvcBuilders.standaloneSetup(
                new PluginPlatformController(managementService, detailsProvider),
                new PluginTenantController(managementService, detailsProvider),
                new PluginExtensionDiscoveryController(managementService),
                new PluginCapabilitiesController(managementService))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .setControllerAdvice(new PluginExceptionHandler())
            .build();
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<DetailsProviderService> detailsProvider() {
    DetailsProviderService details = mock(DetailsProviderService.class);
    when(details.getDialect(JsonSchemaDetailsService.class))
        .thenReturn(mock(JsonSchemaDetailsService.class));
    JsonSchemaGenerator generator =
        modelClass -> {
          ObjectNode root = MAPPER.createObjectNode();
          root.put("type", "object");
          ObjectNode props = root.putObject("properties");
          if (modelClass.isRecord()) {
            for (RecordComponent component : modelClass.getRecordComponents()) {
              props.putObject(component.getName()).put("type", "string");
            }
          }
          return root;
        };
    when(details.getDialect(JsonSchemaGenerator.class)).thenReturn(generator);
    ObjectProvider<DetailsProviderService> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(details);
    return provider;
  }

  @Test
  void platformControllerHandlesCatalogUploadRemoteLowCodeLifecycleHealthAndAudits()
      throws Exception {
    PluginCatalogView catalogView = sampleCatalogView("com.simplepoint.invoice");
    when(managementService.listCatalog(
            PluginTier.NATIVE_COMPOSABLE, PlatformPluginStatus.ENABLED, "invoice"))
        .thenReturn(List.of(catalogView));
    when(managementService.getCatalogDetail("com.simplepoint.invoice")).thenReturn(catalogView);
    when(managementService.uploadPackage(eq("invoice-1.0.0.sppkg"), any())).thenReturn(catalogView);
    when(managementService.registerRemotePlugin(any())).thenReturn(catalogView);
    when(managementService.registerLowCodeExtension(any())).thenReturn(catalogView);
    when(managementService.upgradePlugin(eq("com.simplepoint.invoice"), any()))
        .thenReturn(catalogView);
    when(managementService.enablePlatformPlugin("com.simplepoint.invoice", "go-live"))
        .thenReturn(catalogView);
    when(managementService.disablePlatformPlugin("com.simplepoint.invoice", "maintenance"))
        .thenReturn(catalogView);
    when(managementService.preflightUninstallPlatformPlugin("com.simplepoint.invoice"))
        .thenReturn(new PluginPreflightResult(true, false, List.of()));
    when(managementService.uninstallPlatformPlugin("com.simplepoint.invoice", "retire"))
        .thenReturn(catalogView);
    when(managementService.checkRemoteHealth("com.simplepoint.invoice"))
        .thenReturn(
            new PluginHealthResult(
                "com.simplepoint.invoice",
                PluginTier.NATIVE_COMPOSABLE,
                PlatformPluginStatus.ENABLED,
                true,
                "/invoice",
                200,
                12L,
                "OK",
                NOW));
    when(managementService.listAudits("com.simplepoint.invoice", null))
        .thenReturn(
            List.of(
                new PluginLifecycleAuditView(
                    "aud-1",
                    "com.simplepoint.invoice",
                    "PLATFORM",
                    null,
                    "ENABLE",
                    "1.0.0",
                    "INSTALLED",
                    "ENABLED",
                    "go-live",
                    null,
                    "admin",
                    "Admin",
                    NOW)));

    mockMvc
        .perform(
            get("/plugins/platform/catalog")
                .param("tier", "NATIVE_COMPOSABLE")
                .param("status", "ENABLED")
                .param("keyword", "invoice"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].pluginId").value("com.simplepoint.invoice"));

    mockMvc
        .perform(get("/plugins/platform/catalog/com.simplepoint.invoice"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.currentVersion").value("1.0.0"));

    MockMultipartFile file =
        new MockMultipartFile(
            "file", "invoice-1.0.0.sppkg", "application/zip", "zip-bytes".getBytes(StandardCharsets.UTF_8));
    mockMvc
        .perform(multipart("/plugins/platform/packages/upload").file(file))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pluginId").value("com.simplepoint.invoice"));

    mockMvc
        .perform(
            post("/plugins/platform/remote")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"pluginId\":\"com.acme.ocr\",\"version\":\"1.0.0\",\"name\":\"OCR\","
                        + "\"remoteEndpoint\":\"https://ocr.acme.example.com\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            post("/plugins/platform/lowcode")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"pluginId\":\"com.acme.lc\",\"version\":\"1.0.0\",\"name\":\"LC\","
                        + "\"bundleJson\":\"{}\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            post("/plugins/platform/com.simplepoint.invoice/upgrade")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":\"1.1.0\",\"reason\":\"upgrade\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            post("/plugins/platform/com.simplepoint.invoice/enable")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"go-live\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            post("/plugins/platform/com.simplepoint.invoice/disable")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"maintenance\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(get("/plugins/platform/com.simplepoint.invoice/uninstall-preflight"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canUninstall").value(true));

    mockMvc
        .perform(
            post("/plugins/platform/com.simplepoint.invoice/uninstall")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"retire\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(get("/plugins/platform/com.simplepoint.invoice/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.healthy").value(true));

    mockMvc
        .perform(get("/plugins/platform/audits").param("pluginId", "com.simplepoint.invoice"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].action").value("ENABLE"));

    verify(managementService).enablePlatformPlugin("com.simplepoint.invoice", "go-live");
    verify(managementService).uninstallPlatformPlugin("com.simplepoint.invoice", "retire");
  }

  @Test
  void tenantAndExtensionControllersDelegateCleanly() throws Exception {
    TenantPluginView tenantView = sampleTenantView("com.simplepoint.invoice");
    when(managementService.listTenantPlugins()).thenReturn(List.of(tenantView));
    when(managementService.installForTenant(eq("com.simplepoint.invoice"), any()))
        .thenReturn(tenantView);
    when(managementService.suspendForTenant(eq("com.simplepoint.invoice"), any()))
        .thenReturn(tenantView);
    when(managementService.resumeForTenant(eq("com.simplepoint.invoice"), any()))
        .thenReturn(tenantView);
    when(managementService.preflightUninstallForTenant("com.simplepoint.invoice"))
        .thenReturn(
            new PluginPreflightResult(
                false,
                true,
                List.of(
                    PluginPreflightItem.blocker(
                        "INVOICE_ALLOCATION", "a-1", "BX-01", "审批中占用"))));
    when(managementService.uninstallForTenant(eq("com.simplepoint.invoice"), any()))
        .thenReturn(tenantView);
    when(managementService.registerTenantLowCodeExtension(any())).thenReturn(tenantView);
    when(managementService.listActiveExtensionsForCurrentTenant(ExtensionType.FORM_COMPONENT))
        .thenReturn(
            List.of(
                new PluginExtensionView(
                    "ext-1",
                    "com.simplepoint.invoice",
                    "发票管理",
                    "1.0.0",
                    PluginTier.NATIVE_COMPOSABLE,
                    ExtensionType.FORM_COMPONENT,
                    "field.invoice@1",
                    "1.0.0",
                    "发票控件",
                    null,
                    "invoice.wallet.view",
                    "mf://invoice/InvoiceFieldWidget",
                    Map.of("storageMode", "JSON"),
                    true)));
    when(managementService.listActivePluginIdsForCurrentTenant())
        .thenReturn(List.of("com.simplepoint.invoice"));

    mockMvc
        .perform(get("/plugins/tenant/catalog"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].pluginId").value("com.simplepoint.invoice"));

    mockMvc
        .perform(
            post("/plugins/tenant/com.simplepoint.invoice/install")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"enable\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activationStatus").value("ACTIVE"));

    mockMvc
        .perform(post("/plugins/tenant/com.simplepoint.invoice/suspend"))
        .andExpect(status().isOk());

    mockMvc
        .perform(post("/plugins/tenant/com.simplepoint.invoice/resume"))
        .andExpect(status().isOk());

    mockMvc
        .perform(get("/plugins/tenant/com.simplepoint.invoice/uninstall-preflight"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canUninstall").value(false))
        .andExpect(jsonPath("$.hasBlockers").value(true))
        .andExpect(jsonPath("$.items[0].severity").value("BLOCK"));

    mockMvc
        .perform(post("/plugins/tenant/com.simplepoint.invoice/uninstall"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            post("/plugins/tenant/lowcode")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"My Pack\",\"pluginId\":\"tenant.p1\",\"version\":\"1.0.0\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(get("/plugins/extensions/active").param("type", "FORM_COMPONENT"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].extensionKey").value("field.invoice@1"));

    mockMvc
        .perform(get("/plugins/extensions/active-ids"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0]").value("com.simplepoint.invoice"));
  }

  @Test
  void remotesDiscoveryAndLowCodePackagerEndpointsReturnExpectedResponsesAndHeaders()
      throws Exception {
    when(managementService.listActiveFrontendRemotesForCurrentTenant())
        .thenReturn(
            List.of(
                new PluginRemoteManifestView(
                    "com.acme.crm",
                    "1.0.0",
                    "REMOTE_SERVICE",
                    "acme_crm",
                    "https://cdn.acme.example.com/crm/mf-manifest.json",
                    "2.0",
                    "sha384-oqVuAfXRKap7fdgcCY5uykM6+R9GqQ8K/uxy9rx7HNQlGYl1kPzQho1wx4JwY8wC",
                    List.of(
                        new PluginRemoteExposeView(
                            "PORTAL_WIDGET",
                            "crm.pipeline_board@1",
                            "./PipelineBoardWidget",
                            "/crm/pipeline",
                            "商机看板",
                            Map.of("defaultSpan", 12))))));

    LowCodeManifestPreviewResponse previewResponse =
        new LowCodeManifestPreviewResponse(
            true,
            "{\"schemaVersion\":\"sepp/v1\",\"pluginId\":\"tenant.demo.pack\"}",
            "{\"templates\":[]}",
            Map.of(
                "plugin-manifest.json",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
            List.of(
                PluginValidationIssue.warning(
                    "PLUGIN_DESCRIPTION_MISSING", "description", "建议填写简介")));
    byte[] zipPayload = "PK-demo-archive".getBytes(StandardCharsets.UTF_8);
    String sha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    BuiltPluginPackage tenantBuilt =
        new BuiltPluginPackage("tenant.demo.pack-1.0.0.sppkg", sha256, zipPayload, "{}");
    BuiltPluginPackage platformBuilt =
        new BuiltPluginPackage("com.acme.pack-2.0.0.sppkg", sha256, zipPayload, "{}");

    when(managementService.previewTenantLowCodePackage(any())).thenReturn(previewResponse);
    when(managementService.buildTenantLowCodePackage(any())).thenReturn(tenantBuilt);
    when(managementService.previewPlatformLowCodePackage(any())).thenReturn(previewResponse);
    when(managementService.buildPlatformLowCodePackage(any())).thenReturn(platformBuilt);

    mockMvc
        .perform(get("/plugins/extensions/remotes"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].pluginId").value("com.acme.crm"))
        .andExpect(jsonPath("$[0].remoteName").value("acme_crm"))
        .andExpect(jsonPath("$[0].mfVersion").value("2.0"))
        .andExpect(jsonPath("$[0].exposes[0].remoteComponent").value("./PipelineBoardWidget"))
        .andExpect(jsonPath("$[0].exposes[0].routePath").value("/crm/pipeline"));

    String buildJson =
        "{\"pluginId\":\"tenant.demo.pack\",\"version\":\"1.0.0\",\"name\":\"Demo\","
            + "\"extensions\":[{\"extensionType\":\"FORM_COMPONENT\","
            + "\"extensionKey\":\"tenant.demo.field@1\",\"title\":\"Demo Field\"}]}";

    mockMvc
        .perform(
            post("/plugins/tenant/lowcode/preview-manifest")
                .contentType(MediaType.APPLICATION_JSON)
                .content(buildJson))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.valid").value(true))
        .andExpect(jsonPath("$.issues[0].severity").value("WARNING"));

    mockMvc
        .perform(
            post("/plugins/tenant/lowcode/package")
                .contentType(MediaType.APPLICATION_JSON)
                .content(buildJson))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/zip"))
        .andExpect(
            header()
                .string(
                    HttpHeaders.CONTENT_DISPOSITION,
                    "attachment; filename=\"tenant.demo.pack-1.0.0.sppkg\""))
        .andExpect(header().string("X-Plugin-Package-Sha256", sha256))
        .andExpect(content().bytes(zipPayload));

    mockMvc
        .perform(
            post("/plugins/platform/lowcode/preview-manifest")
                .contentType(MediaType.APPLICATION_JSON)
                .content(buildJson))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.valid").value(true));

    mockMvc
        .perform(
            post("/plugins/platform/lowcode/package")
                .contentType(MediaType.APPLICATION_JSON)
                .content(buildJson))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/zip"))
        .andExpect(
            header()
                .string(
                    HttpHeaders.CONTENT_DISPOSITION,
                    "attachment; filename=\"com.acme.pack-2.0.0.sppkg\""))
        .andExpect(header().string("X-Plugin-Package-Sha256", sha256))
        .andExpect(content().bytes(zipPayload));

    when(managementService.buildTenantLowCodePackage(any()))
        .thenThrow(
            new PluginRegistryException(
                409,
                "PLUGIN_EXTENSION_KEY_CONFLICT",
                "plugin.error.extensionKeyConflict",
                "扩展点标识冲突"));
    mockMvc
        .perform(
            post("/plugins/tenant/lowcode/package")
                .contentType(MediaType.APPLICATION_JSON)
                .content(buildJson))
        .andExpect(status().isConflict())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("PLUGIN_EXTENSION_KEY_CONFLICT"))
        .andExpect(jsonPath("$.messageKey").value("plugin.error.extensionKeyConflict"));
  }

  @Test
  void exceptionHandlerReturnsNamespacedErrorEnvelopes() throws Exception {
    when(managementService.uninstallForTenant(eq("com.simplepoint.invoice"), any()))
        .thenThrow(
            new PluginRegistryException(
                409,
                "PLUGIN_UNINSTALL_BLOCKED",
                "plugin.error.uninstallBlocked",
                "存在 1 项阻塞引用，无法卸载插件"));
    mockMvc
        .perform(post("/plugins/tenant/com.simplepoint.invoice/uninstall"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PLUGIN_UNINSTALL_BLOCKED"))
        .andExpect(jsonPath("$.messageKey").value("plugin.error.uninstallBlocked"));

    when(managementService.getCatalogDetail("bad"))
        .thenThrow(new IllegalArgumentException("bad plugin id"));
    mockMvc
        .perform(get("/plugins/platform/catalog/bad"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PLUGIN_INVALID_REQUEST"))
        .andExpect(jsonPath("$.messageKey").value("plugin.error.invalidRequest"))
        .andExpect(jsonPath("$.message").value("请求参数非法，请检查输入后重试"));

    when(managementService.queryCatalogPage(any(), any()))
        .thenThrow(new InvalidQueryException("bad sort field"));
    mockMvc
        .perform(get("/plugins/platform/catalog/page").param("sort", "nonexistent,asc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PLUGIN_INVALID_QUERY"))
        .andExpect(jsonPath("$.messageKey").value("plugin.error.invalidQuery"));

    when(managementService.enablePlatformPlugin("stale", null))
        .thenThrow(new OptimisticLockingFailureException("stale"));
    mockMvc
        .perform(post("/plugins/platform/stale/enable"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PLUGIN_CONFLICT"))
        .andExpect(jsonPath("$.messageKey").value("plugin.error.conflict"));

    when(managementService.registerRemotePlugin(any()))
        .thenThrow(new DataIntegrityViolationException("duplicate"));
    mockMvc
        .perform(
            post("/plugins/platform/remote")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"pluginId\":\"dup\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PLUGIN_CONFLICT"));
  }

  @Test
  void capabilitiesPageAndSchemaEndpointsServeTableSchemasAndCapabilityFilteredButtons()
      throws Exception {
    PluginCapabilitiesView platformAdmin =
        new PluginCapabilitiesView(true, true, true, false, false, "PLATFORM");
    PluginCapabilitiesView tenantViewer =
        new PluginCapabilitiesView(false, false, false, true, false, "TENANT");
    PluginCapabilitiesView tenantAdmin =
        new PluginCapabilitiesView(false, false, false, true, true, "TENANT");

    when(managementService.capabilities()).thenReturn(platformAdmin);
    mockMvc
        .perform(get("/plugins/capabilities"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canViewPlatform").value(true))
        .andExpect(jsonPath("$.canManagePlatform").value(true))
        .andExpect(jsonPath("$.canViewAudits").value(true))
        .andExpect(jsonPath("$.scopeType").value("PLATFORM"));

    mockMvc
        .perform(get("/plugins/platform/catalog/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema.properties.pluginId").exists())
        .andExpect(jsonPath("$.buttons.length()").value(4));

    mockMvc
        .perform(get("/plugins/platform/catalog/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema.properties.platformStatus").exists());

    mockMvc
        .perform(get("/plugins/platform/audits/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema.properties.action").exists())
        .andExpect(jsonPath("$.buttons.length()").value(0));

    // Auditor-only capability can read audits schema while being denied platform catalog schema
    PluginCapabilitiesView auditorOnly =
        new PluginCapabilitiesView(false, false, true, false, false, "PLATFORM");
    when(managementService.capabilities()).thenReturn(auditorOnly);
    mockMvc
        .perform(get("/plugins/platform/audits/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema.properties.action").exists());
    mockMvc
        .perform(get("/plugins/platform/catalog/schema"))
        .andExpect(status().isForbidden());
    when(managementService.capabilities()).thenReturn(platformAdmin);

    PluginCatalogView catalogView = sampleCatalogView("com.simplepoint.invoice");
    when(managementService.queryCatalogPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(catalogView), PageRequest.of(0, 50), 1));
    mockMvc
        .perform(get("/plugins/platform/catalog/page").param("page", "0").param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].pluginId").value("com.simplepoint.invoice"))
        .andExpect(jsonPath("$.totalElements").value(1));

    PluginLifecycleAuditView auditView =
        new PluginLifecycleAuditView(
            "aud-1",
            "com.simplepoint.invoice",
            "PLATFORM",
            null,
            "ENABLE",
            "1.0.0",
            "INSTALLED",
            "ENABLED",
            "go-live",
            null,
            "admin-1",
            "Admin",
            NOW);
    when(managementService.queryAuditsPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(auditView), PageRequest.of(0, 50), 1));
    mockMvc
        .perform(get("/plugins/platform/audits/page").param("pluginId", "com.simplepoint.invoice"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].action").value("ENABLE"));

    // Tenant viewer sees schema with 0 management buttons; tenant admin sees 1 management button
    when(managementService.capabilities()).thenReturn(tenantViewer);
    mockMvc
        .perform(get("/plugins/tenant/catalog/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema.properties.activationStatus").exists())
        .andExpect(jsonPath("$.buttons.length()").value(0));

    when(managementService.capabilities()).thenReturn(tenantAdmin);
    mockMvc
        .perform(get("/plugins/tenant/catalog/page/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons.length()").value(1));

    TenantPluginView tenantView =
        new TenantPluginView(
            "com.simplepoint.invoice",
            PluginTier.NATIVE_COMPOSABLE,
            "发票管理",
            null,
            "电子发票全生命周期",
            null,
            "SimplePoint Official",
            null,
            "1.0.0",
            "1.0.0",
            PlatformPluginStatus.ENABLED,
            TenantActivationStatus.ACTIVE,
            false,
            false,
            "invoice",
            "/common/invoice",
            "common",
            "/common/mf/mf-manifest.json",
            "1.0.0",
            UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
            true,
            null,
            List.of(),
            NOW,
            null,
            null,
            "owner-a");
    when(managementService.queryTenantPluginsPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(tenantView), PageRequest.of(0, 50), 1));
    mockMvc
        .perform(get("/plugins/tenant/catalog/page").param("installed", "true"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].pluginId").value("com.simplepoint.invoice"));
  }

  @Test
  void httpModuleMetadataMatchesCompositionStandards() throws Exception {
    assertNotNull(new PluginRegistryHttpModule());
    PlatformModule mod = PluginRegistryHttpModule.class.getAnnotation(PlatformModule.class);
    assertNotNull(mod);
    assertEquals("plugin-registry-http", mod.id());
    assertEquals(ModuleAuthorizationInitializer.class, mod.initializers()[0]);
    assertEquals("plugin-registry", mod.requires()[0].id());

    ModuleHttp http = PluginRegistryHttpModule.class.getAnnotation(ModuleHttp.class);
    assertNotNull(http);
    assertEquals("/common", http.namespace());
    assertEquals(ControllerHttpRoutes.class, http.routes());

    ModuleMigrations migrations =
        PluginRegistryHttpModule.class.getAnnotation(ModuleMigrations.class);
    assertNotNull(migrations);
    assertFalse(migrations.ownsSchema());

    try (InputStream in =
        PluginRegistryHttpModule.class
            .getClassLoader()
            .getResourceAsStream("META-INF/simplepoint/modules.imports")) {
      assertNotNull(in);
      assertEquals(
          PluginRegistryHttpModule.class.getName(),
          new String(in.readAllBytes(), StandardCharsets.UTF_8).trim());
    }
  }

  private static PluginCatalogView sampleCatalogView(final String pluginId) {
    return new PluginCatalogView(
        "cat-1",
        pluginId,
        PluginTier.NATIVE_COMPOSABLE,
        "发票管理",
        null,
        "发票识别、查重、验真与财务闭环",
        null,
        "SimplePoint Official",
        "FileProtectOutlined",
        "1.0.0",
        PlatformPluginStatus.ENABLED,
        null,
        true,
        "invoice",
        "/invoice",
        null,
        "invoice",
        "/invoice/mf/mf-manifest.json",
        "1.0.0",
        List.of("identity"),
        List.of("PLATFORM", "TENANT"),
        UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
        30,
        true,
        1L,
        List.of(),
        List.of(),
        NOW,
        NOW,
        "system",
        "system");
  }

  private static TenantPluginView sampleTenantView(final String pluginId) {
    return new TenantPluginView(
        pluginId,
        PluginTier.NATIVE_COMPOSABLE,
        "发票管理",
        null,
        "发票识别、查重、验真与财务闭环",
        null,
        "SimplePoint Official",
        "FileProtectOutlined",
        "1.0.0",
        "1.0.0",
        PlatformPluginStatus.ENABLED,
        TenantActivationStatus.ACTIVE,
        false,
        false,
        "invoice",
        "/invoice",
        "invoice",
        "/invoice/mf/mf-manifest.json",
        "1.0.0",
        UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
        true,
        null,
        List.of(),
        NOW,
        null,
        null,
        "owner-a");
  }
}
