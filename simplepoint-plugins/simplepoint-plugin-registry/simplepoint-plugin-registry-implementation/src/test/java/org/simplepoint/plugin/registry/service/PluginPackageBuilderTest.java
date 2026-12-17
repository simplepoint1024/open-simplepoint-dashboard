package org.simplepoint.plugin.registry.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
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
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.BuiltPluginPackage;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionDeclaration;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodeManifestPreviewResponse;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodePackageBuildRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PlatformPluginStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCatalogView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginValidationIssue;
import org.simplepoint.plugin.registry.api.service.PluginManagementService;
import org.simplepoint.plugin.registry.repository.PluginCatalogRepository;
import org.simplepoint.plugin.registry.repository.PluginExtensionIndexRepository;
import org.simplepoint.plugin.registry.repository.PluginLifecycleAuditRepository;
import org.simplepoint.plugin.registry.repository.PluginTenantActivationRepository;
import org.simplepoint.plugin.registry.repository.PluginVersionRepository;
import org.simplepoint.plugin.registry.service.PluginPackageVerifier.VerifiedPluginPackage;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.security.core.context.SecurityContextHolder;

class PluginPackageBuilderTest {

  private static AnnotationConfigApplicationContext context;
  private static PluginPackageBuilder packageBuilder;
  private static PluginPackageVerifier packageVerifier;
  private static PluginManagementService managementService;
  private static PluginCatalogRepository catalogRepository;
  private static PluginVersionRepository versionRepository;
  private static PluginExtensionIndexRepository extensionRepository;
  private static PluginTenantActivationRepository activationRepository;
  private static PluginLifecycleAuditRepository auditRepository;

  @BeforeAll
  static void startContext() {
    context = new AnnotationConfigApplicationContext(PluginJpaTestConfiguration.class);
    packageBuilder = context.getBean(PluginPackageBuilder.class);
    packageVerifier = context.getBean(PluginPackageVerifier.class);
    managementService = context.getBean(PluginManagementService.class);
    catalogRepository = context.getBean(PluginCatalogRepository.class);
    versionRepository = context.getBean(PluginVersionRepository.class);
    extensionRepository = context.getBean(PluginExtensionIndexRepository.class);
    activationRepository = context.getBean(PluginTenantActivationRepository.class);
    auditRepository = context.getBean(PluginLifecycleAuditRepository.class);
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
  void buildsDeterministicSppkgVerifiesChecksumsAndRoundTripsThroughUploadPackage()
      throws Exception {
    LowCodePackageBuildRequest request =
        new LowCodePackageBuildRequest(
            "com.acme.expense.pack",
            "1.2.0",
            "差旅费用低代码扩展包",
            Map.of("zh-CN", "差旅费用低代码扩展包", "en-US", "Travel Expense Low-Code Pack"),
            "包含含税三联表单控件、差旅门户卡片及费用分析指标",
            Map.of("zh-CN", "含税三联与费用指标包", "en-US", "Tax triple field and travel metrics pack"),
            "Acme Studio",
            "CalculatorOutlined",
            "1.0.0",
            "ARCHIVE_AND_DEGRADE",
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "plugin.acme.tax_triple@1",
                    "1.2.0",
                    "含税三联金额组",
                    "含税金额、税率与不含税金额自动联动",
                    null,
                    null,
                    Map.of(
                        "storageMode", "JSON",
                        "fallbackDisplaySpec", "含税 ¥{{grossAmount}} (税率 {{taxRate}}%)",
                        "subFields",
                            List.of(
                                Map.of("code", "grossAmount", "label", "含税金额"),
                                Map.of("code", "taxRate", "label", "税率")))),
                new ExtensionDeclaration(
                    ExtensionType.PORTAL_WIDGET,
                    "plugin.acme.travel_summary@1",
                    "1.2.0",
                    "本月差旅费用概览",
                    "展示个人本月待报销差旅支出汇总",
                    null,
                    null,
                    Map.of("defaultSpan", 8, "summaryEndpoint", "/travel/summary")),
                new ExtensionDeclaration(
                    ExtensionType.ANALYTICS_DATASOURCE,
                    "plugin.acme.travel_metrics@1",
                    "1.2.0",
                    "差旅费用分析指标",
                    "按部门统计差旅预算执行率",
                    null,
                    null,
                    Map.of("metrics", List.of("totalAmount", "budgetRatio"))),
                new ExtensionDeclaration(
                    ExtensionType.PROVIDER_CHANNEL,
                    "plugin.acme.sms_notify",
                    "1.2.0",
                    "短信通知通道",
                    "声明式 HTTP 短信通道模板",
                    null,
                    null,
                    Map.of("category", "SMS", "template", Map.of("method", "POST")))),
            Map.of(
                "templates",
                List.of(Map.of("code", "travel_reimbursement", "name", "差旅报销单模板"))));

    LowCodeManifestPreviewResponse preview =
        packageBuilder.previewLowCodePackage(null, true, request);
    assertTrue(preview.valid());
    assertTrue(preview.issues().isEmpty(), "Expected no issues, got: " + preview.issues());
    assertNotNull(preview.canonicalManifestJson());
    assertNotNull(preview.templatesBundleJson());
    assertTrue(preview.fileChecksums().containsKey("plugin-manifest.json"));
    assertTrue(preview.fileChecksums().containsKey("bundles/templates.json"));

    BuiltPluginPackage builtFirst = packageBuilder.buildLowCodePackageArchive(null, true, request);
    BuiltPluginPackage builtSecond = packageBuilder.buildLowCodePackageArchive(null, true, request);
    assertEquals("com.acme.expense.pack-1.2.0.sppkg", builtFirst.filename());
    assertEquals(builtFirst.sha256(), builtSecond.sha256());
    assertArrayEquals(builtFirst.content(), builtSecond.content());

    // Inspect ZIP entries and CHECKSUMS.sha256 strictly
    Map<String, String> extracted = extractZipEntries(builtFirst.content());
    assertEquals(
        List.of("plugin-manifest.json", "bundles/templates.json", "CHECKSUMS.sha256"),
        List.copyOf(extracted.keySet()));
    String checksumsFile = extracted.get("CHECKSUMS.sha256");
    assertTrue(
        checksumsFile.contains(
            preview.fileChecksums().get("plugin-manifest.json") + "  plugin-manifest.json\n"));
    assertTrue(
        checksumsFile.contains(
            preview.fileChecksums().get("bundles/templates.json") + "  bundles/templates.json\n"));

    // Verify directly via PluginPackageVerifier.verify(bytes)
    VerifiedPluginPackage verified = packageVerifier.verify(builtFirst.content());
    assertTrue(verified.checksumVerified());
    assertEquals("com.acme.expense.pack", verified.manifest().pluginId());
    assertEquals("1.2.0", verified.manifest().version());
    assertEquals(PluginTier.LOWCODE_PACK, verified.manifest().tier());
    assertEquals(4, verified.manifest().extensions().size());
    assertNotNull(verified.bundleJson());

    // Round-trip upload via PluginManagementService.uploadPackage(...)
    asPlatformAdmin();
    PluginCatalogView uploaded =
        managementService.uploadPackage(builtFirst.filename(), builtFirst.content());
    assertEquals("com.acme.expense.pack", uploaded.pluginId());
    assertEquals("1.2.0", uploaded.currentVersion());
    assertEquals(PluginTier.LOWCODE_PACK, uploaded.tier());
    assertEquals(PlatformPluginStatus.INSTALLED, uploaded.platformStatus());
    assertEquals(4, uploaded.extensions().size());
    assertEquals(1, uploaded.versions().size());
    assertTrue(uploaded.versions().get(0).checksumVerified());
    assertEquals(builtFirst.sha256(), uploaded.versions().get(0).packageSha256());
    assertNotNull(uploaded.versions().get(0).bundleJson());
    assertTrue(uploaded.versions().get(0).bundleJson().contains("travel_reimbursement"));
  }

  @Test
  void detectsCrossPluginExtensionCollisionsIntraDuplicatesAndValidationWarnings() {
    asPlatformAdmin();
    managementService.syncBuiltInCatalog();

    // Collides with built-in com.simplepoint.invoice's field.invoice@1 + intra duplicate + missing
    // warnings
    LowCodePackageBuildRequest conflicting =
        new LowCodePackageBuildRequest(
            "tenant.a.hijack",
            "1.0",
            "冲突扩展包",
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "field.invoice@1",
                    "1.0",
                    "尝试覆盖发票控件",
                    null,
                    null,
                    null,
                    Map.of()),
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "plugin.tenant.a.dup@1",
                    "1.0",
                    "重复组件1",
                    null,
                    null,
                    null,
                    Map.of()),
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "plugin.tenant.a.dup@1",
                    "1.0",
                    "重复组件2",
                    null,
                    null,
                    null,
                    Map.of())),
            null);

    asTenantAdmin("tenant-a", "owner-a");
    LowCodeManifestPreviewResponse preview =
        managementService.previewTenantLowCodePackage(conflicting);
    assertFalse(preview.valid());

    long collisionErrors =
        preview.issues().stream()
            .filter(PluginValidationIssue::isError)
            .filter(i -> "PLUGIN_EXTENSION_KEY_CONFLICT".equals(i.code()))
            .count();
    assertEquals(2, collisionErrors, "Expected cross-plugin + intra-manifest collision errors");

    assertTrue(
        preview.issues().stream()
            .anyMatch(
                i ->
                    PluginValidationIssue.SEVERITY_WARNING.equals(i.severity())
                        && "PLUGIN_LOCALIZATION_EN_MISSING".equals(i.code())));
    assertTrue(
        preview.issues().stream()
            .anyMatch(
                i ->
                    PluginValidationIssue.SEVERITY_WARNING.equals(i.severity())
                        && "PLUGIN_FALLBACK_DISPLAY_SPEC_MISSING".equals(i.code())));

    PluginRegistryException buildEx =
        assertThrows(
            PluginRegistryException.class,
            () -> managementService.buildTenantLowCodePackage(conflicting));
    assertEquals(409, buildEx.httpStatus());
    assertEquals("PLUGIN_EXTENSION_KEY_CONFLICT", buildEx.code());
  }

  @Test
  void rejectsInvalidPluginIdsReservedTenantPrefixesAndMalformedExtensionPayloads() {
    LowCodePackageBuildRequest reservedTenantPrefix =
        new LowCodePackageBuildRequest(
            "com.simplepoint.spoof",
            "1.0.0",
            "Spoofed Official Pack",
            Map.of("en-US", "Spoofed"),
            "desc",
            null,
            null,
            null,
            null,
            "INVALID_MODE",
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.PORTAL_WIDGET,
                    "spoof.widget@1",
                    "1.0.0",
                    null,
                    null,
                    null,
                    null,
                    Map.of("defaultSpan", 99)),
                new ExtensionDeclaration(
                    ExtensionType.PROVIDER_CHANNEL,
                    "spoof.channel@1",
                    "1.0.0",
                    "Broken Channel",
                    null,
                    null,
                    null,
                    Map.of()),
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "spoof.field@1",
                    "1.0.0",
                    "Broken Form",
                    null,
                    null,
                    null,
                    Map.of("subFields", List.of()))),
            null);

    LowCodeManifestPreviewResponse preview =
        packageBuilder.previewLowCodePackage("tenant-a", false, reservedTenantPrefix);
    assertFalse(preview.valid());
    List<String> errorCodes =
        preview.issues().stream()
            .filter(PluginValidationIssue::isError)
            .map(PluginValidationIssue::code)
            .toList();
    assertTrue(errorCodes.contains("PLUGIN_ID_RESERVED"));
    assertTrue(errorCodes.contains("PLUGIN_UNINSTALL_POLICY_INVALID"));
    assertTrue(errorCodes.contains("PLUGIN_PORTAL_WIDGET_TITLE_REQUIRED"));
    assertTrue(errorCodes.contains("PLUGIN_PORTAL_WIDGET_SIZE_INVALID"));
    assertTrue(errorCodes.contains("PLUGIN_PROVIDER_CATEGORY_REQUIRED"));
    assertTrue(errorCodes.contains("PLUGIN_FORM_COMPONENT_FIELDS_INVALID"));

    // Empty extensions rejected
    LowCodePackageBuildRequest emptyExtensions =
        new LowCodePackageBuildRequest(
            "tenant.a.empty",
            "1.0.0",
            "Empty Pack",
            Map.of("en-US", "Empty Pack"),
            "No extensions",
            null,
            null,
            null,
            null,
            null,
            List.of(),
            null);
    PluginRegistryException emptyEx =
        assertThrows(
            PluginRegistryException.class,
            () -> packageBuilder.buildLowCodePackageArchive("tenant-a", false, emptyExtensions));
    assertEquals(400, emptyEx.httpStatus());
    assertEquals("PLUGIN_EXTENSIONS_REQUIRED", emptyEx.code());

    // Path traversal in pluginId rejected
    LowCodePackageBuildRequest traversalId =
        new LowCodePackageBuildRequest(
            "../evil",
            "1.0.0",
            "Traversal",
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.MCP_TOOL,
                    "evil.tool",
                    "1.0.0",
                    "Tool",
                    "desc",
                    null,
                    null,
                    Map.of())),
            null);
    PluginRegistryException idEx =
        assertThrows(
            PluginRegistryException.class,
            () -> packageBuilder.buildLowCodePackageArchive(null, true, traversalId));
    assertEquals(400, idEx.httpStatus());
    assertEquals("PLUGIN_ID_INVALID", idEx.code());
  }

  private static Map<String, String> extractZipEntries(final byte[] zipBytes) throws Exception {
    Map<String, String> entries = new LinkedHashMap<>();
    try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
      ZipEntry entry;
      while ((entry = zis.getNextEntry()) != null) {
        entries.put(entry.getName(), new String(zis.readAllBytes(), StandardCharsets.UTF_8));
        zis.closeEntry();
      }
    }
    return entries;
  }

  @Test
  void rejectsReservedTenantPrefixesAndTier3RemoteComponents() {
    asTenantAdmin("tenant-a", "owner-a");
    for (String reservedId :
        List.of("com.simplepoint.evil", "invoice.evil", "platform.evil", "system.evil")) {
      LowCodePackageBuildRequest badId =
          new LowCodePackageBuildRequest(
              reservedId,
              "1.0.0",
              "Reserved ID",
              null,
              "desc",
              null,
              null,
              null,
              null,
              null,
              List.of(
                  new ExtensionDeclaration(
                      ExtensionType.FORM_COMPONENT,
                      "tenant.a.safe_comp@1",
                      "1.0.0",
                      "Safe",
                      null,
                      null,
                      null,
                      Map.of())),
              null);
      LowCodeManifestPreviewResponse preview = managementService.previewTenantLowCodePackage(badId);
      assertFalse(preview.valid(), reservedId);
      assertTrue(
          preview.issues().stream()
              .anyMatch(i -> i.isError() && "PLUGIN_ID_RESERVED".equals(i.code())),
          reservedId);
    }

    LowCodePackageBuildRequest badExtAndRemote =
        new LowCodePackageBuildRequest(
            "tenant.a.custom-pack",
            "1.0.0",
            "Custom Pack",
            null,
            "desc",
            null,
            null,
            null,
            null,
            null,
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "invoice.spoofed_widget@1",
                    "1.0.0",
                    "Spoof",
                    null,
                    null,
                    null,
                    Map.of()),
                new ExtensionDeclaration(
                    ExtensionType.FORM_COMPONENT,
                    "tenant.a.remote_attempt@1",
                    "1.0.0",
                    "Remote",
                    null,
                    null,
                    "./EvilRemoteWidget",
                    Map.of())),
            null);
    LowCodeManifestPreviewResponse preview =
        managementService.previewTenantLowCodePackage(badExtAndRemote);
    assertFalse(preview.valid());
    assertTrue(
        preview.issues().stream()
            .anyMatch(i -> i.isError() && "PLUGIN_EXTENSION_KEY_RESERVED".equals(i.code())));
    assertTrue(
        preview.issues().stream()
            .anyMatch(
                i -> i.isError() && "PLUGIN_LOWCODE_REMOTE_COMPONENT_FORBIDDEN".equals(i.code())));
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
}
