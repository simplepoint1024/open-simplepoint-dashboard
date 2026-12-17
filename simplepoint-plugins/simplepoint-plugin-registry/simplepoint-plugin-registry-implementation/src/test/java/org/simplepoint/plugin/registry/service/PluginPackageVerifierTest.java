package org.simplepoint.plugin.registry.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UninstallPolicyMode;
import org.simplepoint.plugin.registry.service.PluginPackageVerifier.VerifiedPluginPackage;

class PluginPackageVerifierTest {

  private PluginPackageVerifier verifier;

  @BeforeEach
  void setUp() {
    verifier = new PluginPackageVerifier(new PluginJsonSupport());
  }

  @Test
  void verifiesValidNestedSeppV1PackageWithChecksumsAndBundle() throws Exception {
    String manifestJson =
        """
        {
          "schemaVersion": "sepp/v1",
          "pluginId": "com.acme.esign",
          "version": "1.2.0",
          "tier": "REMOTE_SERVICE",
          "name": { "zh-CN": "电子签章", "en-US": "E-Signature" },
          "summary": { "zh-CN": "合同自动签署与存证" },
          "vendor": "Acme ISV",
          "platformCompatibility": {
            "minPlatformVersion": "1.0.0",
            "requiredModules": ["identity", "workflow"]
          },
          "scopes": ["PLATFORM", "TENANT"],
          "runtime": {
            "httpNamespace": "/esign",
            "remoteEndpoint": "https://esign.acme.example.com",
            "frontendRemote": {
              "name": "esign",
              "entry": "/esign/mf/mf-manifest.json",
              "mfVersion": "1.2.0"
            }
          },
          "extensions": {
            "formComponents": ["plugin.com.acme.esign.seal@1"],
            "portalWidgets": ["plugin.com.acme.esign.pending_signs@1"],
            "mcpTools": ["esign.contract.status"]
          },
          "uninstallPolicy": {
            "defaultMode": "STRICT_BLOCK",
            "allowPurgeAfterDays": 90,
            "activeReferenceGuard": true
          }
        }
        """;
    String bundleJson = "{\"templates\":[{\"code\":\"contract_sign\"}]}";

    byte[] manifestBytes = manifestJson.getBytes(StandardCharsets.UTF_8);
    byte[] bundleBytes = bundleJson.getBytes(StandardCharsets.UTF_8);
    String checksums =
        "# SHA-256 checksums\n"
            + PluginPackageVerifier.sha256Hex(manifestBytes)
            + "  plugin-manifest.json\n"
            + PluginPackageVerifier.sha256Hex(bundleBytes)
            + "  bundles/templates.json\n";

    Map<String, byte[]> entries = new LinkedHashMap<>();
    entries.put("plugin-manifest.json", manifestBytes);
    entries.put("bundles/templates.json", bundleBytes);
    entries.put("CHECKSUMS.sha256", checksums.getBytes(StandardCharsets.UTF_8));

    byte[] zipBytes = buildZip(entries);
    VerifiedPluginPackage verified = verifier.verify("acme-esign-1.2.0.sppkg", zipBytes);

    assertEquals("acme-esign-1.2.0.sppkg", verified.filename());
    assertTrue(verified.checksumVerified());
    assertEquals(PluginPackageVerifier.sha256Hex(zipBytes), verified.packageSha256());
    assertEquals(zipBytes.length, verified.packageSizeBytes());
    assertEquals(3, verified.entryCount());
    assertEquals("com.acme.esign", verified.manifest().pluginId());
    assertEquals("1.2.0", verified.manifest().version());
    assertEquals(PluginTier.REMOTE_SERVICE, verified.manifest().tier());
    assertEquals("电子签章", verified.manifest().name());
    assertNotNull(verified.manifest().nameLocalization());
    assertEquals("E-Signature", verified.manifest().nameLocalization().translations().get("en-US"));
    assertEquals("https://esign.acme.example.com", verified.manifest().remoteEndpoint());
    assertEquals("esign", verified.manifest().frontendRemoteName());
    assertEquals(UninstallPolicyMode.STRICT_BLOCK, verified.manifest().uninstallPolicyMode());
    assertEquals(90, verified.manifest().allowPurgeAfterDays());
    assertEquals(3, verified.manifest().extensions().size());
    assertEquals(ExtensionType.FORM_COMPONENT, verified.manifest().extensions().get(0).extensionType());
    assertEquals(bundleJson, verified.bundleJson());
  }

  @Test
  void rejectsZipSlipTraversalPaths() throws Exception {
    String manifestJson =
        "{\"schemaVersion\":\"sepp/v1\",\"pluginId\":\"com.evil.zip\",\"version\":\"1.0.0\","
            + "\"tier\":\"LOWCODE_PACK\",\"name\":\"Evil\"}";
    for (String badPath :
        new String[] {
          "../escape.txt",
          "assets/../../etc/passwd",
          "/etc/shadow",
          "C:\\Windows\\win.ini",
          "assets\\bad.txt"
        }) {
      Map<String, byte[]> entries = new LinkedHashMap<>();
      entries.put("plugin-manifest.json", manifestJson.getBytes(StandardCharsets.UTF_8));
      entries.put(badPath, "payload".getBytes(StandardCharsets.UTF_8));
      byte[] zip = buildZip(entries);

      PluginRegistryException ex =
          assertThrows(PluginRegistryException.class, () -> verifier.verify("evil.sppkg", zip));
      assertEquals(400, ex.httpStatus());
      assertEquals("PLUGIN_PACKAGE_ZIP_SLIP_BLOCKED", ex.code());
      assertEquals("plugin.error.packageZipSlipBlocked", ex.messageKey());
    }
  }

  @Test
  void rejectsSha256ChecksumMismatchAndMissingReferencedFiles() throws Exception {
    byte[] manifestBytes =
        ("{\"schemaVersion\":\"sepp/v1\",\"pluginId\":\"com.acme.tampered\",\"version\":\"1.0.0\","
                + "\"tier\":\"LOWCODE_PACK\",\"name\":\"Tampered\"}")
            .getBytes(StandardCharsets.UTF_8);

    Map<String, byte[]> tampered = new LinkedHashMap<>();
    tampered.put("plugin-manifest.json", manifestBytes);
    tampered.put(
        "CHECKSUMS.sha256",
        ("0000000000000000000000000000000000000000000000000000000000000000  plugin-manifest.json\n")
            .getBytes(StandardCharsets.UTF_8));
    byte[] tamperedZip = buildZip(tampered);

    PluginRegistryException mismatch =
        assertThrows(
            PluginRegistryException.class, () -> verifier.verify("tampered.sppkg", tamperedZip));
    assertEquals("PLUGIN_CHECKSUM_MISMATCH", mismatch.code());
    assertEquals("plugin.error.checksumMismatch", mismatch.messageKey());

    Map<String, byte[]> missingRef = new LinkedHashMap<>();
    missingRef.put("plugin-manifest.json", manifestBytes);
    missingRef.put(
        "CHECKSUMS.sha256",
        (PluginPackageVerifier.sha256Hex(manifestBytes) + "  missing-file.json\n")
            .getBytes(StandardCharsets.UTF_8));
    byte[] missingRefZip = buildZip(missingRef);

    PluginRegistryException missing =
        assertThrows(
            PluginRegistryException.class, () -> verifier.verify("missing.sppkg", missingRefZip));
    assertEquals("PLUGIN_CHECKSUM_FILE_MISSING", missing.code());
  }

  @Test
  void rejectsMissingManifestInvalidSchemaAndArchiveLimits() throws Exception {
    Map<String, byte[]> noManifest = Map.of("README.md", "hello".getBytes(StandardCharsets.UTF_8));
    PluginRegistryException missingManifest =
        assertThrows(
            PluginRegistryException.class,
            () -> verifier.verify("nomanifest.sppkg", buildZip(noManifest)));
    assertEquals("PLUGIN_MANIFEST_MISSING", missingManifest.code());
    assertEquals("plugin.error.manifestMissing", missingManifest.messageKey());

    Map<String, byte[]> wrongSchema =
        Map.of(
            "plugin-manifest.json",
            ("{\"schemaVersion\":\"sepp/v99\",\"pluginId\":\"com.a.b\",\"version\":\"1.0.0\","
                    + "\"tier\":\"LOWCODE_PACK\",\"name\":\"Bad\"}")
                .getBytes(StandardCharsets.UTF_8));
    PluginRegistryException badSchema =
        assertThrows(
            PluginRegistryException.class,
            () -> verifier.verify("badschema.sppkg", buildZip(wrongSchema)));
    assertEquals("PLUGIN_MANIFEST_SCHEMA_UNSUPPORTED", badSchema.code());

    PluginRegistryException empty =
        assertThrows(
            PluginRegistryException.class, () -> verifier.verify("empty.sppkg", new byte[0]));
    assertEquals("PLUGIN_PACKAGE_EMPTY", empty.code());

    Map<String, byte[]> tooMany = new LinkedHashMap<>();
    tooMany.put(
        "plugin-manifest.json",
        ("{\"schemaVersion\":\"sepp/v1\",\"pluginId\":\"com.a.many\",\"version\":\"1.0.0\","
                + "\"tier\":\"LOWCODE_PACK\",\"name\":\"Many\"}")
            .getBytes(StandardCharsets.UTF_8));
    for (int i = 0; i < 2001; i++) {
      tooMany.put("files/f-" + i + ".txt", "x".getBytes(StandardCharsets.UTF_8));
    }
    byte[] manyZip = buildZip(tooMany);
    PluginRegistryException entriesExceeded =
        assertThrows(
            PluginRegistryException.class, () -> verifier.verify("many.sppkg", manyZip));
    assertEquals("PLUGIN_PACKAGE_TOO_MANY_ENTRIES", entriesExceeded.code());

    // Valid package without CHECKSUMS.sha256 still parses with checksumVerified=false
    Map<String, byte[]> noChecksum =
        Map.of(
            "plugin-manifest.json",
            ("{\"schemaVersion\":\"sepp/v1\",\"pluginId\":\"com.a.simple\",\"version\":\"1.0.0\","
                    + "\"tier\":\"LOWCODE_PACK\",\"name\":\"Simple\"}")
                .getBytes(StandardCharsets.UTF_8));
    VerifiedPluginPackage parsed = verifier.verify("simple.sppkg", buildZip(noChecksum));
    assertFalse(parsed.checksumVerified());
    assertEquals("com.a.simple", parsed.manifest().pluginId());
  }

  @Test
  void rejectsIncompleteChecksumsAndBoundsUploadedFilename() throws Exception {
    byte[] manifestBytes =
        ("{\"schemaVersion\":\"sepp/v1\",\"pluginId\":\"com.acme.partial\",\"version\":\"1.0.0\","
                + "\"tier\":\"LOWCODE_PACK\",\"name\":\"Partial\"}")
            .getBytes(StandardCharsets.UTF_8);
    byte[] extraBytes = "{\"templates\":[]}".getBytes(StandardCharsets.UTF_8);

    // CHECKSUMS.sha256 only covers bundles/templates.json and omits plugin-manifest.json -> reject
    Map<String, byte[]> omitsManifest = new LinkedHashMap<>();
    omitsManifest.put("plugin-manifest.json", manifestBytes);
    omitsManifest.put("bundles/templates.json", extraBytes);
    omitsManifest.put(
        "CHECKSUMS.sha256",
        (PluginPackageVerifier.sha256Hex(extraBytes) + "  bundles/templates.json\n")
            .getBytes(StandardCharsets.UTF_8));
    PluginRegistryException missingManifestHash =
        assertThrows(
            PluginRegistryException.class,
            () -> verifier.verify("omits-manifest.sppkg", buildZip(omitsManifest)));
    assertEquals("PLUGIN_CHECKSUM_INCOMPLETE", missingManifestHash.code());

    // CHECKSUMS.sha256 covers plugin-manifest.json but omits bundles/templates.json -> reject
    Map<String, byte[]> omitsExtra = new LinkedHashMap<>();
    omitsExtra.put("plugin-manifest.json", manifestBytes);
    omitsExtra.put("bundles/templates.json", extraBytes);
    omitsExtra.put(
        "CHECKSUMS.sha256",
        (PluginPackageVerifier.sha256Hex(manifestBytes) + "  plugin-manifest.json\n")
            .getBytes(StandardCharsets.UTF_8));
    PluginRegistryException missingExtraHash =
        assertThrows(
            PluginRegistryException.class,
            () -> verifier.verify("omits-extra.sppkg", buildZip(omitsExtra)));
    assertEquals("PLUGIN_CHECKSUM_INCOMPLETE", missingExtraHash.code());

    // Overlong filename with path prefix is sanitized and bounded <= 255 characters
    String longFilename = "/tmp/uploads/" + "a".repeat(300) + ".sppkg";
    VerifiedPluginPackage bounded =
        verifier.verify(longFilename, buildZip(Map.of("plugin-manifest.json", manifestBytes)));
    assertTrue(bounded.filename().length() <= 255);
    assertFalse(bounded.filename().contains("/"));
    assertTrue(bounded.filename().endsWith(".sppkg"));
  }

  static byte[] buildZip(final Map<String, byte[]> entries) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zos = new ZipOutputStream(out)) {
      for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
        ZipEntry zipEntry = new ZipEntry(entry.getKey());
        zos.putNextEntry(zipEntry);
        zos.write(entry.getValue());
        zos.closeEntry();
      }
    }
    return out.toByteArray();
  }
}
