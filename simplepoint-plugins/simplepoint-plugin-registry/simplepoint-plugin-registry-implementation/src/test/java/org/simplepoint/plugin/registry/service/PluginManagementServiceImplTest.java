package org.simplepoint.plugin.registry.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionDeclaration;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PlatformPluginStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCapabilitiesView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCatalogView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginExtensionView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginHealthResult;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginLifecycleAuditView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginPreflightItem;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginPreflightResult;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterLowCodeExtensionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterRemotePluginRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantActivationStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginActionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginView;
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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class PluginManagementServiceImplTest {

  private static AnnotationConfigApplicationContext context;
  private static PluginManagementService service;
  private static PluginRegistryPort registryPort;
  private static PluginCatalogRepository catalogRepository;
  private static PluginVersionRepository versionRepository;
  private static PluginExtensionIndexRepository extensionRepository;
  private static PluginTenantActivationRepository activationRepository;
  private static PluginLifecycleAuditRepository auditRepository;
  private static PluginBuiltInCatalogSynchronizer builtInSynchronizer;
  private static PluginBuiltInCatalogSeeder builtInSeeder;
  private static AtomicReference<Instant> testClockInstant;
  private static AtomicReference<List<PluginPreflightItem>> invoiceGuardFindings;
  private static AtomicInteger testHealthStatusCode;

  @BeforeAll
  @SuppressWarnings("unchecked")
  static void startContext() {
    context = new AnnotationConfigApplicationContext(PluginJpaTestConfiguration.class);
    service = context.getBean(PluginManagementService.class);
    registryPort = context.getBean(PluginRegistryPort.class);
    catalogRepository = context.getBean(PluginCatalogRepository.class);
    versionRepository = context.getBean(PluginVersionRepository.class);
    extensionRepository = context.getBean(PluginExtensionIndexRepository.class);
    activationRepository = context.getBean(PluginTenantActivationRepository.class);
    auditRepository = context.getBean(PluginLifecycleAuditRepository.class);
    builtInSynchronizer = context.getBean(PluginBuiltInCatalogSynchronizer.class);
    builtInSeeder = context.getBean(PluginBuiltInCatalogSeeder.class);
    testClockInstant = (AtomicReference<Instant>) context.getBean("testClockInstant");
    invoiceGuardFindings =
        (AtomicReference<List<PluginPreflightItem>>) context.getBean("invoiceGuardFindings");
    testHealthStatusCode = context.getBean("testHealthStatusCode", AtomicInteger.class);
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
    builtInSynchronizer.resetSyncedForTest();
    invoiceGuardFindings.set(List.of());
    testHealthStatusCode.set(200);
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    SecurityContextHolder.clearContext();
  }

  @AfterEach
  void clearContexts() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    SecurityContextHolder.clearContext();
  }

  @Test
  void syncBuiltInCatalogRegistersInvoiceAndContributorsIdempotentlyWithoutOverridingAdminStatus() {
    // Non-admin and unauthenticated calls to public syncBuiltInCatalog must be rejected (H2)
    assertThrows(AccessDeniedException.class, () -> service.syncBuiltInCatalog());
    asTenantAdmin("tenant-a", "owner-a");
    assertThrows(AccessDeniedException.class, () -> service.syncBuiltInCatalog());

    asPlatformAdmin();
    service.syncBuiltInCatalog();
    service.syncBuiltInCatalog();

    List<PluginCatalogView> catalog = service.listCatalog(PluginTier.NATIVE_COMPOSABLE, null, null);
    assertEquals(2, catalog.size());

    PluginCatalogView invoice = service.getCatalogDetail("com.simplepoint.invoice");
    assertEquals(PlatformPluginStatus.ENABLED, invoice.platformStatus());
    assertTrue(invoice.builtIn());
    assertEquals(9, invoice.extensions().size());
    assertEquals("/common/invoice", invoice.httpNamespace());
    assertEquals("common", invoice.frontendRemoteName());
    assertEquals("/common/mf/mf-manifest.json", invoice.frontendRemoteEntry());
    assertEquals(1, invoice.versions().size());

    PluginCatalogView seal = service.getCatalogDetail("com.simplepoint.seal");
    assertEquals(PlatformPluginStatus.ENABLED, seal.platformStatus());
    assertEquals(1, seal.extensions().size());

    // Admin disables invoice; subsequent built-in sync must preserve DISABLED status
    PluginCatalogView disabled = service.disablePlatformPlugin("com.simplepoint.invoice", "维护停机");
    assertEquals(PlatformPluginStatus.DISABLED, disabled.platformStatus());
    service.syncBuiltInCatalog();
    assertEquals(
        PlatformPluginStatus.DISABLED,
        service.getCatalogDetail("com.simplepoint.invoice").platformStatus());
  }

  @Test
  void tier2RemotePluginEnforcesSsrfChecksHealthAndPlatformLifecycle() {
    asPlatformAdmin();

    RegisterRemotePluginRequest ssrfRequest =
        new RegisterRemotePluginRequest(
            "com.evil.ssrf",
            "1.0.0",
            "Evil SSRF",
            null,
            "Attempts metadata access",
            null,
            "Evil",
            null,
            "https://169.254.169.254/latest/meta-data",
            "/evil",
            null,
            null,
            null,
            "1.0.0",
            List.of(),
            List.of("TENANT"),
            List.of(),
            UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
            30,
            Boolean.TRUE,
            Boolean.TRUE);
    PluginRegistryException ssrfEx =
        assertThrows(
            PluginRegistryException.class, () -> service.registerRemotePlugin(ssrfRequest));
    assertEquals("PLUGIN_REMOTE_ENDPOINT_SSRF_BLOCKED", ssrfEx.code());

    RegisterRemotePluginRequest validRemote =
        new RegisterRemotePluginRequest(
            "com.acme.ocr",
            "1.0.0",
            "Acme OCR Service",
            null,
            "High precision remote OCR",
            null,
            "Acme",
            "ScanOutlined",
            "https://ocr.acme.example.com/",
            "/acme-ocr",
            "acmeOcr",
            "https://cdn.acme.example.com/mf-manifest.json",
            "1.0.0",
            "1.0.0",
            List.of("storage"),
            List.of("PLATFORM", "TENANT"),
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.PROVIDER_CHANNEL,
                    "acme.ocr.v1",
                    "1.0.0",
                    "Acme OCR 通道",
                    "远程 OCR 识别通道",
                    "ocr.use",
                    null,
                    Map.of("timeoutMs", 3000))),
            UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
            30,
            Boolean.TRUE,
            Boolean.FALSE);

    PluginCatalogView installed = service.registerRemotePlugin(validRemote);
    assertEquals(PlatformPluginStatus.INSTALLED, installed.platformStatus());
    assertEquals("https://ocr.acme.example.com", installed.remoteEndpoint());
    assertFalse(installed.extensions().get(0).enabled());

    PluginHealthResult healthy = service.checkRemoteHealth("com.acme.ocr");
    assertTrue(healthy.healthy());
    assertEquals(200, healthy.httpStatus());
    assertEquals("https://ocr.acme.example.com/_simplepoint/plugin/health", healthy.endpoint());

    testHealthStatusCode.set(503);
    PluginHealthResult degraded = service.checkRemoteHealth("com.acme.ocr");
    assertFalse(degraded.healthy());
    assertEquals(503, degraded.httpStatus());

    testHealthStatusCode.set(-1);
    PluginHealthResult unreachable = service.checkRemoteHealth("com.acme.ocr");
    assertFalse(unreachable.healthy());
    assertNull(unreachable.httpStatus());

    PluginCatalogView enabled = service.enablePlatformPlugin("com.acme.ocr", "验收通过上线");
    assertEquals(PlatformPluginStatus.ENABLED, enabled.platformStatus());
    assertTrue(enabled.extensions().get(0).enabled());

    // Cannot uninstall while ENABLED
    PluginRegistryException mustDisable =
        assertThrows(
            PluginRegistryException.class,
            () -> service.uninstallPlatformPlugin("com.acme.ocr", "direct uninstall"));
    assertEquals("PLUGIN_MUST_DISABLE_BEFORE_UNINSTALL", mustDisable.code());

    // Upgrade preserves history and switches active version
    PluginCatalogView upgraded =
        service.upgradePlugin(
            "com.acme.ocr",
            new UpgradePluginRequest(
                "1.1.0",
                "Improved accuracy",
                "https://ocr-v2.acme.example.com",
                null,
                "1.1.0",
                null,
                null,
                "滚动升级"));
    assertEquals("1.1.0", upgraded.currentVersion());
    assertEquals(2, upgraded.versions().size());
    assertEquals(1, upgraded.versions().stream().filter(v -> v.active()).count());

    service.disablePlatformPlugin("com.acme.ocr", "下线准备");
    PluginCatalogView uninstalled = service.uninstallPlatformPlugin("com.acme.ocr", "正式软卸载");
    assertEquals(PlatformPluginStatus.UNINSTALLED, uninstalled.platformStatus());
    assertFalse(uninstalled.extensions().get(0).enabled());
  }

  @Test
  void sppkgUploadInstallsUpgradesAndRejectsDuplicateVersions() throws Exception {
    asPlatformAdmin();
    byte[] v1Zip = buildLowCodeSppkg("com.acme.taxcalc", "1.0.0", "plugin.acme.taxcalc@1");
    PluginCatalogView v1 = service.uploadPackage("taxcalc-1.0.0.sppkg", v1Zip);
    assertEquals(PlatformPluginStatus.INSTALLED, v1.platformStatus());
    assertEquals("1.0.0", v1.currentVersion());
    assertTrue(v1.versions().get(0).checksumVerified());

    // Duplicate version must be rejected
    PluginRegistryException dup =
        assertThrows(
            PluginRegistryException.class,
            () -> service.uploadPackage("taxcalc-1.0.0.sppkg", v1Zip));
    assertEquals("PLUGIN_VERSION_ALREADY_EXISTS", dup.code());

    service.enablePlatformPlugin("com.acme.taxcalc", "开放租户");
    byte[] v2Zip = buildLowCodeSppkg("com.acme.taxcalc", "2.0.0", "plugin.acme.taxcalc@2");
    PluginCatalogView v2 = service.uploadPackage("taxcalc-2.0.0.sppkg", v2Zip);
    assertEquals(PlatformPluginStatus.ENABLED, v2.platformStatus());
    assertEquals("2.0.0", v2.currentVersion());
    assertEquals(2, v2.versions().size());
    assertEquals("plugin.acme.taxcalc@2", v2.extensions().get(0).extensionKey());
  }

  @Test
  void tenantLifecycleUninstallPreflightGuardBlockingAndExtensionDiscoveryWorkEndToEnd() {
    asPlatformAdmin();
    service.syncBuiltInCatalog();

    // Tenant A installs invoice plugin
    asTenantAdmin("tenant-a", "owner-a");
    List<TenantPluginView> available = service.listTenantPlugins();
    assertTrue(available.stream().anyMatch(p -> "com.simplepoint.invoice".equals(p.pluginId())));

    TenantPluginView installed =
        service.installForTenant(
            "com.simplepoint.invoice",
            new TenantPluginActionRequest("财务部开通", "{\"defaultTaxRate\":0.06}"));
    assertEquals(TenantActivationStatus.ACTIVE, installed.activationStatus());
    assertEquals("{\"defaultTaxRate\":0.06}", installed.configJson());

    // Extension discovery & PluginRegistryPort confirm active state for tenant-a, inactive for tenant-b
    assertTrue(registryPort.isPluginActiveForTenant("tenant-a", "com.simplepoint.invoice"));
    assertFalse(registryPort.isPluginActiveForTenant("tenant-b", "com.simplepoint.invoice"));
    assertEquals(List.of("com.simplepoint.invoice"), registryPort.listActivePluginIds("tenant-a"));
    assertEquals(List.of(), registryPort.listActivePluginIds("tenant-b"));

    // Unprivileged member gets Fail-Closed filtered extensions (only those without unmet requiredAuthority)
    asTenantMember("tenant-a", "emp-1");
    assertThrows(AccessDeniedException.class, () -> service.listTenantPlugins());
    assertTrue(
        service.listActiveExtensionsForCurrentTenant(ExtensionType.FORM_COMPONENT).isEmpty());
    assertEquals(List.of("com.simplepoint.invoice"), service.listActivePluginIdsForCurrentTenant());
    // Member with invoice.wallet.view receives wallet-authorized extensions, not risk-restricted ones
    asTenantMemberWithAuthorities("tenant-a", "emp-1", Set.of("invoice.wallet.view"));
    List<PluginExtensionView> formExts =
        service.listActiveExtensionsForCurrentTenant(ExtensionType.FORM_COMPONENT);
    assertEquals(1, formExts.size());
    assertEquals("field.invoice@1", formExts.get(0).extensionKey());
    List<PluginExtensionView> walletPortalExts =
        service.listActiveExtensionsForCurrentTenant(ExtensionType.PORTAL_WIDGET);
    assertTrue(
        walletPortalExts.stream().anyMatch(e -> "invoice.my_wallet@1".equals(e.extensionKey())));
    assertTrue(
        walletPortalExts.stream().noneMatch(e -> "invoice.risk_alerts@1".equals(e.extensionKey())));
    // Tenant owner receives all 9 active extensions
    asTenantAdmin("tenant-a", "owner-a");
    assertEquals(9, service.listActiveExtensionsForCurrentTenant(null).size());
    // Member cannot suspend or uninstall
    asTenantMember("tenant-a", "emp-1");
    assertThrows(
        AccessDeniedException.class,
        () -> service.suspendForTenant("com.simplepoint.invoice", null));

    // Tenant admin suspends -> extensions immediately disappear
    testClockInstant.set(testClockInstant.get().plusSeconds(10));
    asTenantAdmin("tenant-a", "owner-a");
    TenantPluginView suspended =
        service.suspendForTenant("com.simplepoint.invoice", new TenantPluginActionRequest("暂停", null));
    assertEquals(TenantActivationStatus.SUSPENDED, suspended.activationStatus());
    assertFalse(registryPort.isPluginActiveForTenant("tenant-a", "com.simplepoint.invoice"));
    assertTrue(registryPort.listActiveExtensions("tenant-a", null).isEmpty());

    // Resume -> extensions return
    testClockInstant.set(testClockInstant.get().plusSeconds(10));
    TenantPluginView resumed =
        service.resumeForTenant("com.simplepoint.invoice", new TenantPluginActionRequest("恢复", null));
    assertEquals(TenantActivationStatus.ACTIVE, resumed.activationStatus());
    assertTrue(registryPort.isPluginActiveForTenant("tenant-a", "com.simplepoint.invoice"));

    // Guard reports in-flight reserved invoice allocation -> blocks uninstall!
    invoiceGuardFindings.set(
        List.of(
            PluginPreflightItem.blocker(
                "INVOICE_ALLOCATION",
                "alloc-1001",
                "差旅报销单 BX-2026-001",
                "存在 1 笔审批中已预占发票额度，请先完成审批或撤回单据")));
    PluginPreflightResult blockedPreflight =
        service.preflightUninstallForTenant("com.simplepoint.invoice");
    assertFalse(blockedPreflight.canUninstall());
    assertTrue(blockedPreflight.hasBlockers());

    PluginRegistryException blockedEx =
        assertThrows(
            PluginRegistryException.class,
            () ->
                service.uninstallForTenant(
                    "com.simplepoint.invoice", new TenantPluginActionRequest("尝试卸载", null)));
    assertEquals(409, blockedEx.httpStatus());
    assertEquals("PLUGIN_UNINSTALL_BLOCKED", blockedEx.code());
    assertEquals("plugin.error.uninstallBlocked", blockedEx.messageKey());

    // Platform uninstall is also blocked while tenant-a still has ACTIVE activation
    asPlatformAdmin();
    service.disablePlatformPlugin("com.simplepoint.invoice", "全局维护");
    // While platform is DISABLED, tenant-a discovery is immediately killed too!
    assertFalse(registryPort.isPluginActiveForTenant("tenant-a", "com.simplepoint.invoice"));
    PluginPreflightResult platformPreflight =
        service.preflightUninstallPlatformPlugin("com.simplepoint.invoice");
    assertFalse(platformPreflight.canUninstall());
    assertThrows(
        PluginRegistryException.class,
        () -> service.uninstallPlatformPlugin("com.simplepoint.invoice", "尝试平台卸载"));
    service.enablePlatformPlugin("com.simplepoint.invoice", "恢复服务");

    // Clear blocking allocation -> tenant uninstall succeeds and writes audit snapshot!
    testClockInstant.set(testClockInstant.get().plusSeconds(10));
    invoiceGuardFindings.set(List.of());
    asTenantAdmin("tenant-a", "owner-a");
    PluginPreflightResult clearPreflight =
        service.preflightUninstallForTenant("com.simplepoint.invoice");
    assertTrue(clearPreflight.canUninstall());
    assertFalse(clearPreflight.hasBlockers());

    TenantPluginView uninstalled =
        service.uninstallForTenant(
            "com.simplepoint.invoice", new TenantPluginActionRequest("不再使用", null));
    assertEquals(TenantActivationStatus.UNINSTALLED, uninstalled.activationStatus());
    assertTrue(uninstalled.availableForInstall());

    // Verify immutable lifecycle audit trail
    asPlatformAdmin();
    List<PluginLifecycleAuditView> audits =
        service.listAudits("com.simplepoint.invoice", "tenant-a");
    assertEquals(4, audits.size());
    assertEquals("UNINSTALL_TENANT", audits.get(0).action());
    assertNotNull(audits.get(0).preflightSnapshotJson());
    assertTrue(audits.get(0).preflightSnapshotJson().contains("ARCHIVE_AND_DEGRADE"));
  }

  @Test
  void lowCodePacksEnforceTenantIsolationExtensionConflictsAndScopeSecurity() {
    asPlatformAdmin();
    service.syncBuiltInCatalog();

    // Platform low-code extension attempting to hijack invoice's extension key must fail (409)
    asPlatformAdmin();
    RegisterLowCodeExtensionRequest conflicting =
        new RegisterLowCodeExtensionRequest(
            "Conflicting Invoice Widget",
            "com.acme.hijack",
            "1.0.0",
            "Tries to claim field.invoice@1",
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "field.invoice@1",
                    "1.0.0",
                    "Hijack",
                    null,
                    null,
                    null,
                    Map.of())),
            "{\"fields\":[]}");
    PluginRegistryException conflictEx =
        assertThrows(
            PluginRegistryException.class, () -> service.registerLowCodeExtension(conflicting));
    assertEquals(409, conflictEx.httpStatus());
    assertEquals("PLUGIN_EXTENSION_KEY_CONFLICT", conflictEx.code());

    // Tenant A registers a private Tier 3 low-code pack -> immediately active for Tenant A ONLY
    asTenantAdmin("tenant-a", "owner-a");
    RegisterLowCodeExtensionRequest tenantPack =
        new RegisterLowCodeExtensionRequest(
            "含税三联金额组",
            "tenant.a.tax-triple",
            "1.0.0",
            "含税/税率/不含税自动换算复合表单组件",
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "plugin.tenant.a.tax_triple@1",
                    "1.0.0",
                    "含税三联金额组",
                    "低代码声明式复合控件",
                    null,
                    null,
                    Map.of("formula", "taxExcluded = total / (1 + taxRate)"))),
            "{\"components\":[{\"key\":\"tax_triple\"}]}");
    TenantPluginView created = service.registerTenantLowCodeExtension(tenantPack);
    assertEquals(TenantActivationStatus.ACTIVE, created.activationStatus());
    assertTrue(created.tenantOwned());
    assertTrue(registryPort.isPluginActiveForTenant("tenant-a", "tenant.a.tax-triple"));

    // Tenant B must NOT see or install Tenant A's private pack!
    asTenantAdmin("tenant-b", "owner-b");
    assertTrue(
        service.listTenantPlugins().stream()
            .noneMatch(p -> "tenant.a.tax-triple".equals(p.pluginId())));
    assertThrows(
        PluginRegistryException.class,
        () -> service.installForTenant("tenant.a.tax-triple", null));

    // Tenant A uninstalls its private pack -> extension immediately disabled
    asTenantAdmin("tenant-a", "owner-a");
    TenantPluginView removed = service.uninstallForTenant("tenant.a.tax-triple", null);
    assertEquals(TenantActivationStatus.UNINSTALLED, removed.activationStatus());
    assertFalse(registryPort.isPluginActiveForTenant("tenant-a", "tenant.a.tax-triple"));

    // Personal scope rejected cleanly with 403 PLUGIN_SCOPE_UNSUPPORTED
    asPersonalUser("user-personal");
    PluginRegistryException scopeEx =
        assertThrows(PluginRegistryException.class, () -> service.listTenantPlugins());
    assertEquals(403, scopeEx.httpStatus());
    assertEquals("PLUGIN_SCOPE_UNSUPPORTED", scopeEx.code());

    // Tenant admin cannot access platform governance endpoints
    asTenantAdmin("tenant-a", "owner-a");
    assertThrows(AccessDeniedException.class, () -> service.listCatalog(null, null, null));
    assertThrows(
        AccessDeniedException.class,
        () -> service.disablePlatformPlugin("com.simplepoint.invoice", "unauthorized"));
  }

  @Test
  void tenantCanReinstallAfterUninstallAndLocalHealthChecksSucceed() {
    asPlatformAdmin();
    service.syncBuiltInCatalog();
    PluginHealthResult nativeHealth = service.checkRemoteHealth("com.simplepoint.invoice");
    assertTrue(nativeHealth.healthy());
    assertEquals(PluginTier.NATIVE_COMPOSABLE, nativeHealth.tier());

    asTenantAdmin("tenant-reinstall", "owner-r");
    service.installForTenant("com.simplepoint.invoice", null);
    service.uninstallForTenant("com.simplepoint.invoice", new TenantPluginActionRequest("临时卸载", null));
    assertFalse(registryPort.isPluginActiveForTenant("tenant-reinstall", "com.simplepoint.invoice"));

    TenantPluginView reinstalled =
        service.installForTenant(
            "com.simplepoint.invoice",
            new TenantPluginActionRequest("重新启用", "{\"reinstalled\":true}"));
    assertEquals(TenantActivationStatus.ACTIVE, reinstalled.activationStatus());
    assertEquals("{\"reinstalled\":true}", reinstalled.configJson());
    assertTrue(registryPort.isPluginActiveForTenant("tenant-reinstall", "com.simplepoint.invoice"));
  }

  @Test
  void crossTenantExtensionKeysCoexistWithoutSquattingAndUninstallFreesTenantKeys() {
    asPlatformAdmin();
    service.syncBuiltInCatalog();

    // Tenant A registers a private Tier 3 low-code plugin with shared extensionKey 'custom.calc@1'
    asTenantAdmin("tenant-a", "owner-a");
    RegisterLowCodeExtensionRequest tenantOnePack =
        new RegisterLowCodeExtensionRequest(
            "Tenant A 费控组件",
            "tenant.a.calc-pack",
            "1.0.0",
            "租户 A 私有扩展",
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "custom.calc@1",
                    "1.0.0",
                    "计算器 A",
                    null,
                    null,
                    null,
                    Map.of())),
            "{\"fields\":[]}");
    service.registerTenantLowCodeExtension(tenantOnePack);

    // Tenant B can register the SAME extensionKey without being squatted by Tenant A (H3)
    asTenantAdmin("tenant-b", "owner-b");
    RegisterLowCodeExtensionRequest tenantTwoPack =
        new RegisterLowCodeExtensionRequest(
            "Tenant B 费控组件",
            "tenant.b.calc-pack",
            "1.0.0",
            "租户 B 私有扩展",
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "custom.calc@1",
                    "1.0.0",
                    "计算器 B",
                    null,
                    null,
                    null,
                    Map.of())),
            "{\"fields\":[]}");
    TenantPluginView tenantTwoCreated = service.registerTenantLowCodeExtension(tenantTwoPack);
    assertEquals(TenantActivationStatus.ACTIVE, tenantTwoCreated.activationStatus());

    // Duplicate key within the SAME tenant is blocked WITHOUT leaking private pluginId
    RegisterLowCodeExtensionRequest tenantTwoDup =
        new RegisterLowCodeExtensionRequest(
            "Tenant B 冲突包",
            "tenant.b.calc-dup",
            "1.0.0",
            "重复扩展点",
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "custom.calc@1",
                    "1.0.0",
                    "冲突",
                    null,
                    null,
                    null,
                    Map.of())),
            null);
    PluginRegistryException dupEx =
        assertThrows(
            PluginRegistryException.class,
            () -> service.registerTenantLowCodeExtension(tenantTwoDup));
    assertEquals(409, dupEx.httpStatus());
    assertEquals("PLUGIN_EXTENSION_KEY_CONFLICT", dupEx.code());
    assertFalse(dupEx.getMessage().contains("tenant.b.calc-pack"));

    // Tenant A uninstalls its private pack -> extension rows are deleted so a new pack can reuse key
    asTenantAdmin("tenant-a", "owner-a");
    service.uninstallForTenant("tenant.a.calc-pack", null);
    assertTrue(extensionRepository.findByPluginIdOrdered("tenant.a.calc-pack").isEmpty());

    RegisterLowCodeExtensionRequest tenantOneReplacement =
        new RegisterLowCodeExtensionRequest(
            "Tenant A 新版组件",
            "tenant.a.calc-pack-v2",
            "1.0.0",
            "重建扩展",
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "custom.calc@1",
                    "1.0.0",
                    "计算器 A2",
                    null,
                    null,
                    null,
                    Map.of())),
            null);
    TenantPluginView replaced = service.registerTenantLowCodeExtension(tenantOneReplacement);
    assertEquals(TenantActivationStatus.ACTIVE, replaced.activationStatus());

    // Direct low-code registration rejects empty extensions, reserved prefixes, and Tier 3 remoteComponent
    RegisterLowCodeExtensionRequest emptyExts =
        new RegisterLowCodeExtensionRequest(
            "Empty", "tenant.a.empty", "1.0.0", "Empty", List.of(), null);
    assertEquals(
        "PLUGIN_EXTENSIONS_REQUIRED",
        assertThrows(
                PluginRegistryException.class,
                () -> service.registerTenantLowCodeExtension(emptyExts))
            .code());

    RegisterLowCodeExtensionRequest reservedPrefix =
        new RegisterLowCodeExtensionRequest(
            "Reserved",
            "invoice.fake",
            "1.0.0",
            "Reserved",
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "tenant.a.ok@1",
                    "1.0.0",
                    "Ok",
                    null,
                    null,
                    null,
                    Map.of())),
            null);
    assertEquals(
        "PLUGIN_ID_RESERVED",
        assertThrows(
                PluginRegistryException.class,
                () -> service.registerTenantLowCodeExtension(reservedPrefix))
            .code());

    RegisterLowCodeExtensionRequest tier3Remote =
        new RegisterLowCodeExtensionRequest(
            "RemoteAttempt",
            "tenant.a.remote-attempt",
            "1.0.0",
            "RemoteAttempt",
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "tenant.a.remote_widget@1",
                    "1.0.0",
                    "Remote",
                    null,
                    null,
                    "./SneakyWidget",
                    Map.of())),
            null);
    assertEquals(
        "PLUGIN_LOWCODE_REMOTE_COMPONENT_FORBIDDEN",
        assertThrows(
                PluginRegistryException.class,
                () -> service.registerTenantLowCodeExtension(tier3Remote))
            .code());
  }

  @Test
  void enforcesUploadImmutabilityVersionProgressionStartupAutoSyncHealthSanitizationAndPaging()
      throws Exception {
    // Cold-start startup seeder runs without HTTP context and syncs built-in plugins idempotently
    builtInSeeder.seedOnReady();
    assertFalse(catalogRepository.findByPluginId("com.simplepoint.invoice").isEmpty());

    // Cold-start getCatalogDetail & installForTenant auto-sync cleanly even after DB reset
    catalogRepository.deleteAll();
    versionRepository.deleteAll();
    extensionRepository.deleteAll();
    builtInSynchronizer.resetSyncedForTest();

    asPlatformAdmin();
    assertNotNull(service.getCatalogDetail("com.simplepoint.invoice"));

    // Verify capabilities across scopes/roles (H2)
    PluginCapabilitiesView platformAdminCaps = service.capabilities();
    assertTrue(platformAdminCaps.canViewPlatform());
    assertTrue(platformAdminCaps.canManagePlatform());
    assertTrue(platformAdminCaps.canViewAudits());
    assertFalse(platformAdminCaps.canViewTenant());

    asTenantMemberWithAuthority("tenant-a", "viewer-a", "plugins.tenant.view");
    PluginCapabilitiesView tenantViewerCaps = service.capabilities();
    assertFalse(tenantViewerCaps.canViewPlatform());
    assertTrue(tenantViewerCaps.canViewTenant());
    assertFalse(tenantViewerCaps.canManageTenant());
    assertFalse(service.listTenantPlugins().isEmpty());

    asPersonalUser("personal-1");
    PluginCapabilitiesView personalCaps = service.capabilities();
    assertFalse(personalCaps.canViewPlatform());
    assertFalse(personalCaps.canViewTenant());
    assertEquals("PERSONAL", personalCaps.scopeType());

    // Upload enforces tier immutability, owner immutability, and version progression (M6)
    asPlatformAdmin();
    byte[] v2Zip = buildLowCodeSppkg("com.acme.prog", "2.0.0", "plugin.acme.prog@2");
    service.uploadPackage("prog-2.0.0.sppkg", v2Zip);

    // Version downgrade 1.5.0 < 2.0.0 rejected
    byte[] downgradeZip = buildLowCodeSppkg("com.acme.prog", "1.5.0", "plugin.acme.prog@1");
    PluginRegistryException downgradeEx =
        assertThrows(
            PluginRegistryException.class,
            () -> service.uploadPackage("prog-1.5.0.sppkg", downgradeZip));
    assertEquals("PLUGIN_VERSION_DOWNGRADE_FORBIDDEN", downgradeEx.code());

    // Tier mutation (LOWCODE_PACK -> REMOTE_SERVICE) rejected
    String tierChangeManifest =
        """
        {
          "schemaVersion": "sepp/v1",
          "pluginId": "com.acme.prog",
          "version": "3.0.0",
          "tier": "REMOTE_SERVICE",
          "name": "Mutated Tier",
          "remoteEndpoint": "https://prog.acme.example.com"
        }
        """;
    byte[] tierChangeZip =
        PluginPackageVerifierTest.buildZip(
            Map.of("plugin-manifest.json", tierChangeManifest.getBytes(StandardCharsets.UTF_8)));
    PluginRegistryException tierEx =
        assertThrows(
            PluginRegistryException.class,
            () -> service.uploadPackage("prog-3.0.0.sppkg", tierChangeZip));
    assertEquals("PLUGIN_TIER_IMMUTABLE", tierEx.code());

    // Platform upload cannot overwrite tenant-owned private plugin
    asTenantAdmin("tenant-a", "owner-a");
    service.registerTenantLowCodeExtension(
        new RegisterLowCodeExtensionRequest(
            "Private",
            "tenant.a.owned",
            "1.0.0",
            "Owned",
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "tenant.a.owned_ext@1",
                    "1.0.0",
                    "Owned",
                    null,
                    null,
                    null,
                    Map.of())),
            null));
    asPlatformAdmin();
    byte[] hijackOwnerZip = buildLowCodeSppkg("tenant.a.owned", "2.0.0", "tenant.a.owned_ext@2");
    PluginRegistryException ownerEx =
        assertThrows(
            PluginRegistryException.class,
            () -> service.uploadPackage("hijack-owner.sppkg", hijackOwnerZip));
    assertEquals("PLUGIN_OWNER_CONFLICT", ownerEx.code());

    // PLATFORM-only plugin is excluded from tenant catalog (M6)
    service.registerRemotePlugin(
        new RegisterRemotePluginRequest(
            "com.acme.platformonly",
            "1.0.0",
            "Platform Only Monitor",
            null,
            "Platform scoped only",
            null,
            "Acme",
            null,
            "https://monitor.acme.example.com",
            "/monitor",
            null,
            null,
            null,
            "1.0.0",
            List.of(),
            List.of("PLATFORM"),
            List.of(),
            UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
            30,
            Boolean.TRUE,
            Boolean.TRUE));

    // Health check runs outside transaction (H4) and sanitizes IOException message (M8)
    testHealthStatusCode.set(-1);
    assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
    PluginHealthResult failedProbe = service.checkRemoteHealth("com.acme.platformonly");
    assertFalse(failedProbe.healthy());
    assertFalse(failedProbe.message().contains("connection refused"));

    asTenantAdmin("tenant-a", "owner-a");
    assertTrue(
        service.listTenantPlugins().stream()
            .noneMatch(p -> "com.acme.platformonly".equals(p.pluginId())));

    // Server pagination & sorting for catalog, audits, and tenant catalog
    Page<TenantPluginView> tenantPage =
        service.queryTenantPluginsPage(
            Map.of("installed", "true"),
            PageRequest.of(0, 50, Sort.by(Sort.Order.asc("pluginId"))));
    assertEquals(1, tenantPage.getTotalElements());
    assertEquals("tenant.a.owned", tenantPage.getContent().getFirst().pluginId());

    asPlatformAdmin();
    Page<PluginCatalogView> catalogPage =
        service.queryCatalogPage(
            Map.of("tier", "REMOTE_SERVICE", "keyword", "monitor"),
            PageRequest.of(0, 50, Sort.by(Sort.Order.asc("pluginId"))));
    assertEquals(1, catalogPage.getTotalElements());
    assertEquals("com.acme.platformonly", catalogPage.getContent().getFirst().pluginId());

    Page<PluginLifecycleAuditView> auditPage =
        service.queryAuditsPage(
            Map.of("pluginId", "com.acme.platformonly", "action", "REGISTER_REMOTE"),
            PageRequest.of(0, 50, Sort.by(Sort.Order.desc("createdAt"))));
    assertEquals(1, auditPage.getTotalElements());
    assertEquals("REGISTER_REMOTE", auditPage.getContent().getFirst().action());

    // Structured $query, JSON column filter, like:, in:, and unsupported field rejection on audits
    Page<PluginLifecycleAuditView> structuredAuditPage =
        service.queryAuditsPage(
            Map.of(
                "$query",
                "{\"version\":1,\"where\":{\"op\":\"and\",\"children\":["
                    + "{\"field\":\"pluginId\",\"op\":\"like\",\"value\":\"platformonly\"},"
                    + "{\"field\":\"version\",\"op\":\"equals\",\"value\":\"1.0.0\"}"
                    + "]}}"),
            PageRequest.of(0, 50));
    assertEquals(1, structuredAuditPage.getTotalElements());
    assertEquals("com.acme.platformonly", structuredAuditPage.getContent().getFirst().pluginId());

    Page<PluginLifecycleAuditView> jsonColumnAuditPage =
        service.queryAuditsPage(
            Map.of(
                "action", "{\"version\":1,\"where\":{\"field\":\"action\",\"op\":\"in\",\"value\":[\"REGISTER_REMOTE\"]}}",
                "actorId", "like:platform"),
            PageRequest.of(0, 50));
    assertEquals(1, jsonColumnAuditPage.getTotalElements());

    assertThrows(
        InvalidQueryException.class,
        () ->
            service.queryAuditsPage(
                Map.of("unknownField", "equals:foo"), PageRequest.of(0, 50)));

    // Composite column-level JSON filter (node.field() == null) throws 400 InvalidQueryException,
    // never HTTP 500 NPE (MEDIUM-3).
    assertThrows(
        InvalidQueryException.class,
        () ->
            service.queryAuditsPage(
                Map.of(
                    "action",
                    "{\"version\":1,\"where\":{\"op\":\"and\",\"children\":["
                        + "{\"field\":\"action\",\"op\":\"equals\",\"value\":\"REGISTER_REMOTE\"}"
                        + "]}}"),
                PageRequest.of(0, 50)));
  }

  @Test
  void auditorOnlyPlatformActorCanViewAuditsAndCapabilitiesWithoutPlatformCatalogAccess() {
    asPlatformAdmin();
    service.syncBuiltInCatalog();

    // Auditor holding ONLY plugins.platform.audits.view in PLATFORM scope (HIGH-1)
    asPlatformAuditorOnly("audit-reader-1");
    PluginCapabilitiesView caps = service.capabilities();
    assertFalse(caps.canViewPlatform());
    assertFalse(caps.canManagePlatform());
    assertTrue(caps.canViewAudits());
    assertFalse(caps.canViewTenant());
    assertFalse(caps.canManageTenant());
    assertEquals("PLATFORM", caps.scopeType());

    List<PluginLifecycleAuditView> audits = service.listAudits("com.simplepoint.invoice", null);
    assertFalse(audits.isEmpty());

    Page<PluginLifecycleAuditView> auditPage =
        service.queryAuditsPage(
            Map.of("pluginId", "com.simplepoint.invoice"), PageRequest.of(0, 50));
    assertTrue(auditPage.getTotalElements() >= 1);

    // Must still be denied platform catalog and mutations
    assertThrows(AccessDeniedException.class, () -> service.listCatalog(null, null, null));
    assertThrows(
        AccessDeniedException.class,
        () -> service.queryCatalogPage(Map.of(), PageRequest.of(0, 50)));
    assertThrows(
        AccessDeniedException.class,
        () -> service.disablePlatformPlugin("com.simplepoint.invoice", "not allowed"));

    // Tenant actor holding plugins.platform.audits.view is still blocked by scope boundary
    asTenantMemberWithAuthority("tenant-a", "bad-scope", "plugins.platform.audits.view");
    assertFalse(service.capabilities().canViewAudits());
    assertThrows(AccessDeniedException.class, () -> service.listAudits(null, null));
    assertThrows(
        AccessDeniedException.class,
        () -> service.queryAuditsPage(Map.of(), PageRequest.of(0, 50)));
  }

  private static void asPlatformAuditorOnly(final String userId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.PLATFORM);
    ctx.setIsAdministrator(Boolean.FALSE);
    ctx.setResources(Set.of("plugins.platform.audits.view"));
    ctx.setAttributes(Map.of("X-User-Name", userId));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static void asTenantMemberWithAuthority(
      final String tenantId, final String userId, final String authority) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setActorRole(AuthorizationActorRole.TENANT_MEMBER);
    ctx.setResources(Set.of(authority));
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-User-Name", userId));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static byte[] buildLowCodeSppkg(
      final String pluginId, final String version, final String extensionKey) throws Exception {
    String manifest =
        """
        {
          "schemaVersion": "sepp/v1",
          "pluginId": "%s",
          "version": "%s",
          "tier": "LOWCODE_PACK",
          "name": "税务计算组件包",
          "summary": "低代码扩展包示例",
          "extensions": [
            {
              "extensionType": "FORM_COMPONENT",
              "extensionKey": "%s",
              "version": "%s",
              "title": "税务计算器"
            }
          ]
        }
        """
            .formatted(pluginId, version, extensionKey, version);
    byte[] manifestBytes = manifest.getBytes(StandardCharsets.UTF_8);
    String checksums =
        PluginPackageVerifier.sha256Hex(manifestBytes) + "  plugin-manifest.json\n";
    Map<String, byte[]> entries = new LinkedHashMap<>();
    entries.put("plugin-manifest.json", manifestBytes);
    entries.put("CHECKSUMS.sha256", checksums.getBytes(StandardCharsets.UTF_8));
    return PluginPackageVerifierTest.buildZip(entries);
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
    asTenantMemberWithAuthorities(tenantId, userId, Set.of("workspace.home"));
  }

  private static void asTenantMemberWithAuthorities(
      final String tenantId, final String userId, final Set<String> authorities) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setActorRole(AuthorizationActorRole.TENANT_MEMBER);
    ctx.setResources(authorities);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-User-Name", userId));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static void asPersonalUser(final String userId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.PERSONAL);
    ctx.setActorRole(AuthorizationActorRole.PERSONAL_OWNER);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }
}
