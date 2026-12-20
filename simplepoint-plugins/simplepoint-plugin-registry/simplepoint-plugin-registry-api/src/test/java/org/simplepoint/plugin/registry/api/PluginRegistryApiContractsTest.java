package org.simplepoint.plugin.registry.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.BuiltPluginPackage;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionDeclaration;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodeManifestPreviewResponse;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodePackageBuildRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginManifestSpec;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginPreflightItem;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteExposeView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteManifestView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginValidationIssue;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterLowCodeExtensionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterRemotePluginRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UninstallPolicyMode;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

class PluginRegistryApiContractsTest {

  @Test
  void pluginRegistryPortDeclaresRemoteContractAndIdempotentOperations() throws Exception {
    RemoteContract contract = PluginRegistryPort.class.getAnnotation(RemoteContract.class);
    assertNotNull(contract);
    assertEquals("plugin.registry", contract.name());
    assertEquals("1", contract.version());
    assertEquals(PluginRegistryErrorDecoder.class, contract.errorDecoder());

    for (Method method : PluginRegistryPort.class.getDeclaredMethods()) {
      RemoteOperation op = method.getAnnotation(RemoteOperation.class);
      assertNotNull(op, "Missing @RemoteOperation on " + method.getName());
      assertTrue(op.idempotent(), "Expected idempotent=true on " + method.getName());
    }
  }

  @Test
  void manifestAndPreflightModelsNormalizeDefaultsAndDefensivelyCopyCollections() {
    Map<String, Object> rawDescriptor = new HashMap<>();
    rawDescriptor.put("storageMode", "JSON");
    rawDescriptor.put("nullableField", null);
    ExtensionDeclaration decl =
        new ExtensionDeclaration(
            ExtensionType.FORM_COMPONENT,
            "field.custom@1",
            "1.0.0",
            "Custom",
            "desc",
            null,
            null,
            rawDescriptor);
    assertThrows(
        UnsupportedOperationException.class, () -> decl.descriptor().put("mutated", true));

    PluginManifestSpec manifest =
        new PluginManifestSpec(
            null,
            "com.example.demo",
            "1.0.0",
            PluginTier.LOWCODE_PACK,
            "Demo",
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            List.of(decl),
            null,
            null,
            null);
    assertEquals(PluginRegistryModels.SCHEMA_VERSION, manifest.schemaVersion());
    assertEquals(List.of("TENANT"), manifest.scopes());
    assertEquals(UninstallPolicyMode.ARCHIVE_AND_DEGRADE, manifest.uninstallPolicyMode());
    assertEquals(30, manifest.allowPurgeAfterDays());
    assertEquals(Boolean.TRUE, manifest.activeReferenceGuard());

    PluginPreflightItem blocker =
        PluginPreflightItem.blocker("INVOICE", "inv-1", "INV-001", "存在审批中预占");
    assertTrue(blocker.isBlocker());
    assertEquals("BLOCK", blocker.severity());

    PluginPreflightItem info = PluginPreflightItem.info("POLICY", "p1", "P1", "归档保留");
    assertFalse(info.isBlocker());
    assertEquals("INFO", info.severity());

    RegisterLowCodeExtensionRequest req =
        new RegisterLowCodeExtensionRequest(
            "Tax Group", "com.example.tax", "1.0.0", "Tax helper", List.of(decl), "{\"v\":1}");
    assertEquals("com.example.tax", req.pluginId());
    assertEquals(Boolean.FALSE, req.autoEnable());

    PluginRegistryException ex =
        new PluginRegistryException(
            409, "PLUGIN_CONFLICT", "plugin.error.conflict", "conflict", new RuntimeException("x"));
    assertEquals(409, ex.httpStatus());
    assertEquals("PLUGIN_CONFLICT", ex.code());
    assertEquals("plugin.error.conflict", ex.messageKey());

    PluginRegistryErrorDecoder decoder = new PluginRegistryErrorDecoder();
    PluginRegistryException decoded = decoder.decode(ex.remoteErrorCode(), ex.getMessage());
    assertNotNull(decoded);
    assertEquals(409, decoded.httpStatus());
    assertEquals("PLUGIN_CONFLICT", decoded.code());
    assertEquals("plugin.error.conflict", decoded.messageKey());
    assertEquals("conflict", decoded.getMessage());
    PluginRegistryException fallbackEncoded =
        new PluginRegistryException(400, null, null, "bad");
    PluginRegistryException fallbackDecoded =
        decoder.decode(fallbackEncoded.remoteErrorCode(), "bad");
    assertNotNull(fallbackDecoded);
    assertEquals("PLUGIN_ERROR", fallbackDecoded.code());
    assertEquals("plugin.error.unknown", fallbackDecoded.messageKey());
    assertNull(decoder.decode(null, "m"));
    assertNull(decoder.decode("OTHER:409:A:B", "m"));
    assertNull(decoder.decode("PLUGIN_REGISTRY:409:ONLY_TWO", "m"));
    assertNull(decoder.decode("PLUGIN_REGISTRY:abc:CODE:key", "m"));
    assertNull(decoder.decode("PLUGIN_REGISTRY:200:CODE:key", "m"));
    assertNull(decoder.decode("PLUGIN_REGISTRY:700:CODE:key", "m"));
    assertNull(decoder.decode("PLUGIN_REGISTRY:409: :key", "m"));
    assertNull(decoder.decode("PLUGIN_REGISTRY:409:CODE: ", "m"));

    RegisterRemotePluginRequest legacyRemote =
        new RegisterRemotePluginRequest(
            "com.example.remote",
            "1.0.0",
            "Remote",
            null,
            "summary",
            null,
            "Vendor",
            null,
            "https://remote.example.com",
            "/remote",
            "remoteApp",
            "https://cdn.example.com/mf-manifest.json",
            "1.0.0",
            "1.0.0",
            List.of(),
            List.of("TENANT"),
            List.of(decl),
            UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
            30,
            Boolean.TRUE,
            Boolean.TRUE);
    assertEquals(PluginRegistryModels.DEFAULT_MF_VERSION, legacyRemote.frontendMfVersion());

    PluginRemoteExposeView expose =
        new PluginRemoteExposeView(
            "PORTAL_WIDGET",
            "remote.widget@1",
            "./Widget",
            "/remote/widget",
            "Widget",
            Map.of("defaultSpan", 8));
    PluginRemoteManifestView remoteView =
        new PluginRemoteManifestView(
            "com.example.remote",
            "1.0.0",
            "REMOTE_SERVICE",
            "remoteApp",
            "https://cdn.example.com/mf-manifest.json",
            null,
            "sha384-abcdef0123456789ABCDEF",
            List.of(expose));
    assertEquals("2.0", remoteView.mfVersion());
    assertEquals(1, remoteView.exposes().size());

    PluginValidationIssue err =
        PluginValidationIssue.error("PLUGIN_EXTENSION_KEY_CONFLICT", "extensions[0]", "conflict");
    PluginValidationIssue warn =
        PluginValidationIssue.warning("PLUGIN_DESCRIPTION_MISSING", "description", "missing");
    assertTrue(err.isError());
    assertFalse(warn.isError());

    LowCodePackageBuildRequest buildReq =
        new LowCodePackageBuildRequest(
            "tenant.demo.pack",
            "1.0.0",
            "Demo Pack",
            Map.of("zh-CN", "演示包", "en-US", "Demo Pack"),
            "Demo description",
            null,
            "Demo Studio",
            "AppstoreOutlined",
            "1.0.0",
            "ARCHIVE_AND_DEGRADE",
            List.of(decl),
            Map.of("templates", List.of()));
    assertEquals("tenant.demo.pack", buildReq.pluginId());
    LowCodeManifestPreviewResponse preview =
        new LowCodeManifestPreviewResponse(
            true, "{}", null, Map.of("plugin-manifest.json", "abc"), List.of(warn));
    assertTrue(preview.valid());
    BuiltPluginPackage built =
        new BuiltPluginPackage("demo-1.0.0.sppkg", "abc", new byte[] {1, 2, 3}, "{}");
    assertEquals(3, built.content().length);
  }
}
