package org.simplepoint.plugin.registry.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.entity.PluginVersionEntity;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionDeclaration;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteExposeView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteManifestView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterRemotePluginRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginActionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UninstallPolicyMode;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UpgradePluginRequest;
import org.simplepoint.plugin.registry.api.service.PluginManagementService;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;
import org.simplepoint.plugin.registry.repository.PluginCatalogRepository;
import org.simplepoint.plugin.registry.repository.PluginExtensionIndexRepository;
import org.simplepoint.plugin.registry.repository.PluginLifecycleAuditRepository;
import org.simplepoint.plugin.registry.repository.PluginTenantActivationRepository;
import org.simplepoint.plugin.registry.repository.PluginVersionRepository;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;

class PluginRemoteDiscoveryTest {

  private static final String SAMPLE_SRI =
      "sha384-oqVuAfXRKap7fdgcCY5uykM6+R9GqQ8K/uxy9rx7HNQlGYl1kPzQho1wx4JwY8wC";

  private static AnnotationConfigApplicationContext context;
  private static PluginManagementService service;
  private static PluginRegistryPort registryPort;
  private static PluginCatalogRepository catalogRepository;
  private static PluginVersionRepository versionRepository;
  private static PluginExtensionIndexRepository extensionRepository;
  private static PluginTenantActivationRepository activationRepository;
  private static PluginLifecycleAuditRepository auditRepository;
  private static ObjectMapper objectMapper;

  @BeforeAll
  static void startContext() {
    context = new AnnotationConfigApplicationContext(PluginJpaTestConfiguration.class);
    service = context.getBean(PluginManagementService.class);
    registryPort = context.getBean(PluginRegistryPort.class);
    catalogRepository = context.getBean(PluginCatalogRepository.class);
    versionRepository = context.getBean(PluginVersionRepository.class);
    extensionRepository = context.getBean(PluginExtensionIndexRepository.class);
    activationRepository = context.getBean(PluginTenantActivationRepository.class);
    auditRepository = context.getBean(PluginLifecycleAuditRepository.class);
    objectMapper = new ObjectMapper();
  }

  @AfterAll
  static void stopContext() {
    if (context != null) {
      context.close();
    }
  }

  @BeforeEach
  void resetDatabase() {
    auditRepository.deleteAll();
    activationRepository.deleteAll();
    extensionRepository.deleteAll();
    versionRepository.deleteAll();
    catalogRepository.deleteAll();
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    SecurityContextHolder.clearContext();
  }

  @AfterEach
  void clearContexts() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    SecurityContextHolder.clearContext();
  }

  @Test
  void registersTier2RemoteManifestDiscoversForActiveTenantAndRemovesOnSuspendUninstallAndDisable()
      throws Exception {
    asPlatformAdmin();
    RegisterRemotePluginRequest request =
        new RegisterRemotePluginRequest(
            "com.acme.crm",
            "1.0.0",
            "Acme CRM 远程插件",
            null,
            "动态 Module Federation 客户商机插件",
            null,
            "Acme ISV",
            "TeamOutlined",
            "https://crm-api.acme.example.com",
            "/acme-crm",
            "acme_crm",
            "https://cdn.acme.example.com/crm/mf-manifest.json",
            "1.0.0",
            "1.0.0",
            List.of("identity"),
            List.of("PLATFORM", "TENANT"),
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.PORTAL_WIDGET,
                    "crm.pipeline_board@1",
                    "1.0.0",
                    "商机漏斗看板",
                    "实时展示客户商机转化率",
                    "crm.pipeline.view",
                    "./PipelineBoardWidget",
                    Map.of("routePath", "/crm/pipeline", "defaultSpan", 12)),
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "crm.customer_picker@1",
                    "1.0.0",
                    "客户选择器",
                    "远程动态渲染的客户搜索选择控件",
                    null,
                    null,
                    Map.of("remoteModule", "./CustomerPickerField", "storageMode", "JSON")),
                new ExtensionDeclaration(
                    ExtensionType.MCP_TOOL,
                    "crm.lead.lookup",
                    "1.0.0",
                    "查询线索",
                    "后端 AI 工具，无前端组件",
                    null,
                    null,
                    Map.of("readOnly", true))),
            UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
            30,
            Boolean.TRUE,
            Boolean.TRUE,
            "2.0",
            SAMPLE_SRI);

    service.registerRemotePlugin(request);

    // Verify canonical manifestJson persisted runtime.frontendRemote
    List<PluginVersionEntity> versions =
        versionRepository.findByPluginIdAndActiveTrue("com.acme.crm");
    assertEquals(1, versions.size());
    JsonNode manifestRoot = objectMapper.readTree(versions.get(0).getManifestJson());
    JsonNode frontendRemoteNode = manifestRoot.path("runtime").path("frontendRemote");
    assertEquals("acme_crm", frontendRemoteNode.path("name").asText());
    assertEquals(
        "https://cdn.acme.example.com/crm/mf-manifest.json",
        frontendRemoteNode.path("entry").asText());
    assertEquals("2.0", frontendRemoteNode.path("mfVersion").asText());
    assertEquals(SAMPLE_SRI, frontendRemoteNode.path("integrity").asText());

    // Not installed for tenant-a yet -> empty
    asTenantMember("tenant-a", "emp-1");
    assertTrue(service.listActiveFrontendRemotesForCurrentTenant().isEmpty());

    // Activate for tenant-a
    asTenantAdmin("tenant-a", "owner-a");
    service.installForTenant("com.acme.crm", new TenantPluginActionRequest("上线 CRM", null));

    // Tenant-a member discovers remote manifest + both exposes (remoteComponent & descriptor
    // remoteModule)
    asTenantMember("tenant-a", "emp-1");
    List<PluginRemoteManifestView> remotes = service.listActiveFrontendRemotesForCurrentTenant();
    assertEquals(1, remotes.size());
    PluginRemoteManifestView remote = remotes.get(0);
    assertEquals("com.acme.crm", remote.pluginId());
    assertEquals("1.0.0", remote.pluginVersion());
    assertEquals("REMOTE_SERVICE", remote.tier());
    assertEquals("acme_crm", remote.remoteName());
    assertEquals("https://cdn.acme.example.com/crm/mf-manifest.json", remote.entryUrl());
    assertEquals("2.0", remote.mfVersion());
    assertEquals(SAMPLE_SRI, remote.integrity());
    assertEquals(2, remote.exposes().size());

    PluginRemoteExposeView formExpose =
        remote.exposes().stream()
            .filter(e -> "crm.customer_picker@1".equals(e.extensionKey()))
            .findFirst()
            .orElseThrow();
    assertEquals("./CustomerPickerField", formExpose.remoteComponent());
    assertNotNull(formExpose.config());

    PluginRemoteExposeView portalExpose =
        remote.exposes().stream()
            .filter(e -> "crm.pipeline_board@1".equals(e.extensionKey()))
            .findFirst()
            .orElseThrow();
    assertEquals("./PipelineBoardWidget", portalExpose.remoteComponent());
    assertEquals("/crm/pipeline", portalExpose.routePath());
    assertEquals("商机漏斗看板", portalExpose.title());

    // Tenant-a cannot query tenant-b; tenant-b sees empty via port
    assertThrows(
        AccessDeniedException.class, () -> service.listActiveFrontendRemotes("tenant-b"));
    assertTrue(registryPort.listActiveFrontendRemotes("tenant-b").isEmpty());
    assertEquals(1, registryPort.listActiveFrontendRemotes("tenant-a").size());

    // Upgrade remote entry -> immediately reflected in active discovery
    asPlatformAdmin();
    service.upgradePlugin(
        "com.acme.crm",
        new UpgradePluginRequest(
            "1.1.0",
            "升级远程入口到同源路径",
            null,
            "/acme-crm/mf/mf-manifest.json",
            "1.1.0",
            null,
            null,
            "切换同源入口",
            null,
            "2.0",
            null));
    List<PluginRemoteManifestView> afterUpgrade = service.listActiveFrontendRemotes("tenant-a");
    assertEquals(1, afterUpgrade.size());
    assertEquals("1.1.0", afterUpgrade.get(0).pluginVersion());
    assertEquals("/acme-crm/mf/mf-manifest.json", afterUpgrade.get(0).entryUrl());

    // Suspend for tenant-a -> immediately disappears
    asTenantAdmin("tenant-a", "owner-a");
    service.suspendForTenant("com.acme.crm", new TenantPluginActionRequest("维护", null));
    assertTrue(service.listActiveFrontendRemotes("tenant-a").isEmpty());

    // Resume -> reappears
    service.resumeForTenant("com.acme.crm", null);
    assertEquals(1, service.listActiveFrontendRemotes("tenant-a").size());

    // Platform disable -> immediately disappears even though tenant is ACTIVE
    asPlatformAdmin();
    service.disablePlatformPlugin("com.acme.crm", "安全下线");
    assertTrue(registryPort.listActiveFrontendRemotes("tenant-a").isEmpty());

    // Platform re-enable then tenant uninstall -> disappears
    service.enablePlatformPlugin("com.acme.crm", "恢复");
    assertEquals(1, registryPort.listActiveFrontendRemotes("tenant-a").size());
    asTenantAdmin("tenant-a", "owner-a");
    service.uninstallForTenant("com.acme.crm", new TenantPluginActionRequest("卸载", null));
    assertTrue(service.listActiveFrontendRemotes("tenant-a").isEmpty());
  }

  @Test
  void rejectsUnsafeRemoteEntriesOnRegistrationAndDefensivelySkipsTamperedEntriesOnDiscovery() {
    asPlatformAdmin();
    for (String unsafeEntry :
        List.of(
            "javascript:alert(1)",
            "data:text/javascript,alert(1)",
            "//evil.example.com/remoteEntry.js",
            "/plugins/../secret/mf-manifest.json",
            "https://10.0.0.5/mf-manifest.json",
            "https://169.254.169.254/latest/meta-data",
            "http://cdn.acme.example.com/mf-manifest.json")) {
      RegisterRemotePluginRequest bad =
          new RegisterRemotePluginRequest(
              "com.evil.remote",
              "1.0.0",
              "Evil Remote",
              null,
              "Unsafe entry",
              null,
              "Evil",
              null,
              "https://api.acme.example.com",
              "/evil",
              "evilRemote",
              unsafeEntry,
              "1.0.0",
              "1.0.0",
              List.of(),
              List.of("TENANT"),
              List.of(),
              UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
              30,
              Boolean.TRUE,
              Boolean.TRUE,
              "2.0",
              null);
      PluginRegistryException ex =
          assertThrows(
              PluginRegistryException.class,
              () -> service.registerRemotePlugin(bad),
              "Expected rejection for entry: " + unsafeEntry);
      assertEquals(400, ex.httpStatus());
    }

    // Register a valid remote, activate for tenant-a, then tamper manifestJson in DB -> discovery
    // skips defensively!
    RegisterRemotePluginRequest valid =
        new RegisterRemotePluginRequest(
            "com.acme.tampertest",
            "1.0.0",
            "Tamper Test",
            null,
            "Valid initially",
            null,
            "Acme",
            null,
            "https://api.acme.example.com",
            "/tamper",
            "tamperRemote",
            "/tamper/mf-manifest.json",
            "1.0.0",
            "1.0.0",
            List.of(),
            List.of("TENANT"),
            List.of(),
            UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
            30,
            Boolean.TRUE,
            Boolean.TRUE,
            "2.0",
            null);
    service.registerRemotePlugin(valid);
    asTenantAdmin("tenant-a", "owner-a");
    service.installForTenant("com.acme.tampertest", null);
    assertEquals(1, service.listActiveFrontendRemotes("tenant-a").size());

    PluginVersionEntity activeVersion =
        versionRepository.findByPluginIdAndActiveTrue("com.acme.tampertest").get(0);
    activeVersion.setManifestJson(
        "{\"schemaVersion\":\"sepp/v1\",\"pluginId\":\"com.acme.tampertest\","
            + "\"runtime\":{\"frontendRemote\":{\"name\":\"tamperRemote\","
            + "\"entry\":\"javascript:alert(1)\",\"mfVersion\":\"2.0\"}}}");
    versionRepository.save(activeVersion);

    List<PluginRemoteManifestView> afterTamper =
        registryPort.listActiveFrontendRemotes("tenant-a");
    assertFalse(
        afterTamper.stream().anyMatch(r -> "com.acme.tampertest".equals(r.pluginId())),
        "Tampered unsafe remote entry must be defensively skipped");
  }

  @Test
  void excludesBuiltInTier1HostRemotesAndBlocksCommonRemoteNameOnTier2Registration() {
    asPlatformAdmin();
    service.syncBuiltInCatalog();

    // Activating built-in Tier 1 invoice (whose remoteName is 'common') must NEVER expose it
    // through dynamic remote discovery so host built-in remotes are never overwritten.
    asTenantAdmin("tenant-a", "owner-a");
    service.installForTenant("com.simplepoint.invoice", null);
    service.installForTenant("com.simplepoint.seal", null);
    assertTrue(service.listActiveFrontendRemotesForCurrentTenant().isEmpty());
    assertTrue(registryPort.listActiveFrontendRemotes("tenant-a").isEmpty());

    // Tier 2 registration attempting to claim the reserved 'common' remote name must be rejected.
    asPlatformAdmin();
    RegisterRemotePluginRequest hijackCommon =
        new RegisterRemotePluginRequest(
            "com.evil.common.hijack",
            "1.0.0",
            "Hijack Common",
            null,
            "Tries to overwrite host common remote",
            null,
            "Evil",
            null,
            "https://api.acme.example.com",
            "/evil-common",
            "common",
            "https://cdn.acme.example.com/evil/mf-manifest.json",
            "1.0.0",
            "1.0.0",
            List.of(),
            List.of("TENANT"),
            List.of(),
            UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
            30,
            Boolean.TRUE,
            Boolean.TRUE,
            "2.0",
            null);
    PluginRegistryException ex =
        assertThrows(
            PluginRegistryException.class, () -> service.registerRemotePlugin(hijackCommon));
    assertEquals("PLUGIN_FRONTEND_REMOTE_NAME_RESERVED", ex.code());
  }

  private static void asPlatformAdmin() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("platform-admin");
    ctx.setScopeType(AuthorizationScopeType.PLATFORM);
    ctx.setIsAdministrator(Boolean.TRUE);
    ctx.setAttributes(Map.of("X-User-Name", "Platform Admin"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static void asTenantAdmin(final String tenantId, final String userId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setActorRole(AuthorizationActorRole.TENANT_OWNER);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-User-Name", userId));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static void asTenantMember(final String tenantId, final String userId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setActorRole(AuthorizationActorRole.TENANT_MEMBER);
    ctx.setResources(Set.of("workspace.home"));
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-User-Name", userId));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }
}
