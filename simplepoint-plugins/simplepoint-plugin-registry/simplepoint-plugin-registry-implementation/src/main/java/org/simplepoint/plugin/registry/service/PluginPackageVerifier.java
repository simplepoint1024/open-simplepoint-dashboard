package org.simplepoint.plugin.registry.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionDeclaration;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginManifestSpec;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UninstallPolicyMode;
import org.springframework.stereotype.Component;

/**
 * Verifies uploaded {@code .sppkg} ZIP archives against archive bounds, Zip Slip path traversal,
 * decompression bombs, {@code plugin-manifest.json} schema validity, and {@code CHECKSUMS.sha256}
 * integrity digests.
 */
@Component
public class PluginPackageVerifier {

  /** Required manifest entry path inside a {@code .sppkg} archive. */
  public static final String MANIFEST_ENTRY = "plugin-manifest.json";

  /** Optional/recommended SHA-256 checksum manifest inside a {@code .sppkg} archive. */
  public static final String CHECKSUMS_ENTRY = "CHECKSUMS.sha256";

  private static final String BUNDLE_TEMPLATES_ENTRY = "bundles/templates.json";
  private static final String BUNDLE_ALT_ENTRY = "bundle.json";
  private static final Pattern HEX_SHA256 = Pattern.compile("^[0-9a-fA-F]{64}$");
  private static final int READ_BUFFER_SIZE = 8192;
  private static final int MAX_FILENAME_LENGTH = 255;

  private final PluginJsonSupport jsonSupport;

  /**
   * Creates a package verifier backed by {@link PluginJsonSupport}.
   *
   * @param jsonSupport JSON parsing and serialization helper
   */
  public PluginPackageVerifier(final PluginJsonSupport jsonSupport) {
    this.jsonSupport = jsonSupport;
  }

  /**
   * Verifies a raw {@code .sppkg} ZIP archive without an explicit upload filename.
   *
   * @param sppkgBytes raw archive bytes
   * @return verified package descriptor
   * @throws PluginRegistryException if any security, schema, or digest check fails
   */
  public VerifiedPluginPackage verify(final byte[] sppkgBytes) {
    return verify(null, sppkgBytes);
  }

  /**
   * Verifies a raw {@code .sppkg} ZIP archive and returns the parsed manifest and digests.
   *
   * @param filename original archive filename
   * @param sppkgBytes raw archive bytes
   * @return verified package descriptor
   * @throws PluginRegistryException if any security, schema, or digest check fails
   */
  public VerifiedPluginPackage verify(final String filename, final byte[] sppkgBytes) {
    if (sppkgBytes == null || sppkgBytes.length == 0) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_PACKAGE_EMPTY",
          "plugin.error.packageEmpty",
          "插件包文件内容为空");
    }
    if (sppkgBytes.length > PluginRegistryModels.MAX_PACKAGE_BYTES) {
      throw new PluginRegistryException(
          413,
          "PLUGIN_PACKAGE_TOO_LARGE",
          "plugin.error.packageTooLarge",
          "插件包大小超过 32 MiB 上限");
    }

    final String packageSha256 = sha256Hex(sppkgBytes);
    Map<String, String> entryDigests = new LinkedHashMap<>();
    String manifestRaw = null;
    String checksumsRaw = null;
    String bundleRaw = null;
    int entryCount = 0;
    long totalUncompressedBytes = 0L;

    try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(sppkgBytes))) {
      ZipEntry entry;
      while ((entry = zis.getNextEntry()) != null) {
        entryCount++;
        if (entryCount > PluginRegistryModels.MAX_PACKAGE_ENTRIES) {
          throw new PluginRegistryException(
              400,
              "PLUGIN_PACKAGE_TOO_MANY_ENTRIES",
              "plugin.error.packageTooManyEntries",
              "插件包条目数量超过 2000 个安全上限");
        }
        String normalizedPath = validateAndNormalizeEntryName(entry.getName());
        if (entry.isDirectory()) {
          zis.closeEntry();
          continue;
        }
        byte[] content = readEntryBounded(zis, normalizedPath, totalUncompressedBytes);
        totalUncompressedBytes += content.length;
        entryDigests.put(normalizedPath, sha256Hex(content));

        if (MANIFEST_ENTRY.equals(normalizedPath)) {
          manifestRaw = new String(content, StandardCharsets.UTF_8);
        } else if (CHECKSUMS_ENTRY.equals(normalizedPath)) {
          checksumsRaw = new String(content, StandardCharsets.UTF_8);
        } else if (BUNDLE_TEMPLATES_ENTRY.equals(normalizedPath)
            || (BUNDLE_ALT_ENTRY.equals(normalizedPath) && bundleRaw == null)) {
          bundleRaw = new String(content, StandardCharsets.UTF_8);
        }
        zis.closeEntry();
      }
    } catch (PluginRegistryException ex) {
      throw ex;
    } catch (IOException ex) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_PACKAGE_CORRUPT_ARCHIVE",
          "plugin.error.packageCorruptArchive",
          "插件包不是有效的 ZIP 归档文件",
          ex);
    }

    if (entryCount == 0) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_PACKAGE_CORRUPT_ARCHIVE",
          "plugin.error.packageCorruptArchive",
          "插件包不是有效的 ZIP 归档文件或不包含任何条目");
    }
    if (manifestRaw == null || manifestRaw.isBlank()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_MANIFEST_MISSING",
          "plugin.error.manifestMissing",
          "插件包缺少必填的 plugin-manifest.json 清单文件");
    }

    boolean checksumVerified = false;
    if (checksumsRaw != null) {
      verifyChecksums(checksumsRaw, entryDigests);
      checksumVerified = true;
    }

    PluginManifestSpec manifest = parseManifestJson(manifestRaw);
    String validatedBundle =
        jsonSupport.validateOptionalJson(bundleRaw, "插件包内的声明式模板文件");
    String canonicalManifestJson = jsonSupport.toCanonicalManifestJson(manifest);
    String safeFilename = sanitizeFilename(filename, manifest.pluginId());
    return new VerifiedPluginPackage(
        safeFilename,
        manifest,
        canonicalManifestJson,
        validatedBundle,
        packageSha256,
        sppkgBytes.length,
        checksumVerified,
        entryCount);
  }

  static String sanitizeFilename(final String rawFilename, final String fallbackPluginId) {
    String fallback =
        (fallbackPluginId == null || fallbackPluginId.isBlank() ? "plugin" : fallbackPluginId.trim())
            + ".sppkg";
    if (rawFilename == null || rawFilename.isBlank()) {
      return truncateFilename(fallback);
    }
    String stripped = rawFilename.trim();
    int lastSlash = Math.max(stripped.lastIndexOf('/'), stripped.lastIndexOf('\\'));
    if (lastSlash >= 0) {
      stripped = stripped.substring(lastSlash + 1);
    }
    StringBuilder clean = new StringBuilder(stripped.length());
    for (int i = 0; i < stripped.length(); i++) {
      char ch = stripped.charAt(i);
      if (ch >= 0x20 && ch != 0x7F) {
        clean.append(ch);
      }
    }
    String candidate = clean.toString().trim();
    if (candidate.isEmpty() || ".".equals(candidate) || "..".equals(candidate)) {
      return truncateFilename(fallback);
    }
    return truncateFilename(candidate);
  }

  private static String truncateFilename(final String filename) {
    if (filename.length() <= MAX_FILENAME_LENGTH) {
      return filename;
    }
    String suffix = filename.endsWith(".sppkg") ? ".sppkg" : "";
    int keep = MAX_FILENAME_LENGTH - suffix.length();
    return filename.substring(0, Math.max(1, keep)) + suffix;
  }

  private byte[] readEntryBounded(
      final ZipInputStream zis, final String entryName, final long alreadyReadTotal)
      throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buffer = new byte[READ_BUFFER_SIZE];
    long entryBytes = 0L;
    int read;
    while ((read = zis.read(buffer)) != -1) {
      entryBytes += read;
      if (entryBytes > PluginRegistryModels.MAX_PACKAGE_BYTES) {
        throw new PluginRegistryException(
            400,
            "PLUGIN_PACKAGE_ENTRY_TOO_LARGE",
            "plugin.error.packageEntryTooLarge",
            "插件包内单个文件解压体积超过安全上限");
      }
      if (alreadyReadTotal + entryBytes > PluginRegistryModels.MAX_UNCOMPRESSED_BYTES) {
        throw new PluginRegistryException(
            400,
            "PLUGIN_PACKAGE_DECOMPRESSION_LIMIT",
            "plugin.error.packageDecompressionLimit",
            "插件包总解压体积超过 128 MiB 防炸弹安全上限");
      }
      out.write(buffer, 0, read);
    }
    return out.toByteArray();
  }

  static String validateAndNormalizeEntryName(final String rawName) {
    if (rawName == null || rawName.isBlank()) {
      throw zipSlipRejected("<empty>");
    }
    for (int i = 0; i < rawName.length(); i++) {
      char ch = rawName.charAt(i);
      if (ch == '\0' || ch < 0x20) {
        throw zipSlipRejected(rawName);
      }
    }
    if (rawName.startsWith("/")
        || rawName.startsWith("\\")
        || rawName.contains("\\")
        || (rawName.length() >= 2 && rawName.charAt(1) == ':')) {
      throw zipSlipRejected(rawName);
    }
    String normalized = rawName;
    while (normalized.startsWith("./")) {
      normalized = normalized.substring(2);
    }
    String[] segments = normalized.split("/");
    for (String segment : segments) {
      if ("..".equals(segment)) {
        throw zipSlipRejected(rawName);
      }
    }
    return normalized;
  }

  private void verifyChecksums(
      final String checksumsContent, final Map<String, String> actualDigests) {
    String[] lines = checksumsContent.split("\\r?\\n");
    Set<String> coveredPaths = new LinkedHashSet<>();
    for (String rawLine : lines) {
      String line = rawLine.trim();
      if (line.isEmpty() || line.startsWith("#")) {
        continue;
      }
      String[] parts = line.split("\\s+", 2);
      if (parts.length != 2) {
        throw new PluginRegistryException(
            400,
            "PLUGIN_CHECKSUM_FORMAT_INVALID",
            "plugin.error.checksumFormatInvalid",
            "CHECKSUMS.sha256 格式非法");
      }
      String expectedHash = parts[0].trim().toLowerCase(Locale.ROOT);
      String rawTarget = parts[1].trim();
      if (rawTarget.startsWith("*")) {
        rawTarget = rawTarget.substring(1);
      }
      String targetPath = validateAndNormalizeEntryName(rawTarget);
      if (!HEX_SHA256.matcher(expectedHash).matches()) {
        throw new PluginRegistryException(
            400,
            "PLUGIN_CHECKSUM_FORMAT_INVALID",
            "plugin.error.checksumFormatInvalid",
            "CHECKSUMS.sha256 包含无效的 SHA-256 摘要");
      }
      String actualHash = actualDigests.get(targetPath);
      if (actualHash == null) {
        throw new PluginRegistryException(
            400,
            "PLUGIN_CHECKSUM_FILE_MISSING",
            "plugin.error.checksumFileMissing",
            "CHECKSUMS.sha256 声明的文件在插件包中缺失");
      }
      if (!expectedHash.equals(actualHash)) {
        throw new PluginRegistryException(
            400,
            "PLUGIN_CHECKSUM_MISMATCH",
            "plugin.error.checksumMismatch",
            "插件包文件 SHA-256 校验失败");
      }
      coveredPaths.add(targetPath);
    }
    if (coveredPaths.isEmpty()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_CHECKSUM_EMPTY",
          "plugin.error.checksumEmpty",
          "CHECKSUMS.sha256 未包含任何有效文件校验项");
    }
    if (!coveredPaths.contains(MANIFEST_ENTRY)) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_CHECKSUM_INCOMPLETE",
          "plugin.error.checksumIncomplete",
          "CHECKSUMS.sha256 必须包含 plugin-manifest.json 的校验摘要");
    }
    for (String archiveEntry : actualDigests.keySet()) {
      if (CHECKSUMS_ENTRY.equals(archiveEntry)) {
        continue;
      }
      if (!coveredPaths.contains(archiveEntry)) {
        throw new PluginRegistryException(
            400,
            "PLUGIN_CHECKSUM_INCOMPLETE",
            "plugin.error.checksumIncomplete",
            "CHECKSUMS.sha256 未覆盖插件包内全部文件，已拒绝不完整的校验清单");
      }
    }
  }

  /**
   * Parses {@code plugin-manifest.json} supporting both canonical flat {@link PluginManifestSpec}
   * JSON and the nested {@code sepp/v1} structure documented in the architecture specification.
   */
  PluginManifestSpec parseManifestJson(final String manifestRaw) {
    JsonNode root =
        jsonSupport.parseTree(
            manifestRaw, "PLUGIN_MANIFEST_INVALID", "plugin.error.manifestInvalid");
    if (root == null || !root.isObject()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_MANIFEST_INVALID",
          "plugin.error.manifestInvalid",
          "plugin-manifest.json 必须是 JSON 对象");
    }

    String schemaVersion = textOrNull(root.get("schemaVersion"));
    if (schemaVersion == null) {
      schemaVersion = PluginRegistryModels.SCHEMA_VERSION;
    } else if (!PluginRegistryModels.SCHEMA_VERSION.equals(schemaVersion)) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_MANIFEST_SCHEMA_UNSUPPORTED",
          "plugin.error.manifestSchemaUnsupported",
          "不支持的插件清单协议版本");
    }

    String pluginId = requireText(root, "pluginId", "插件标识 pluginId 不能为空");
    String version = requireText(root, "version", "插件版本 version 不能为空");
    PluginTier tier = parseTier(textOrNull(root.get("tier")));

    LocalizedText nameLocalization =
        parseLocalizedField(root.get("name"), root.get("nameLocalization"));
    String name = resolvePrimaryText(root.get("name"), nameLocalization);
    if (name == null || name.isBlank()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_MANIFEST_INVALID",
          "plugin.error.manifestInvalid",
          "插件清单缺少名称 name");
    }

    LocalizedText summaryLocalization =
        parseLocalizedField(root.get("summary"), root.get("summaryLocalization"));
    String summary = resolvePrimaryText(root.get("summary"), summaryLocalization);

    String vendor = textOrNull(root.get("vendor"));
    String icon = textOrNull(root.get("icon"));

    JsonNode compat = root.get("platformCompatibility");
    String minPlatformVersion =
        firstNonNull(
            textOrNull(root.get("minPlatformVersion")),
            compat == null ? null : textOrNull(compat.get("minPlatformVersion")));
    List<String> requiredModules =
        readStringList(
            root.has("requiredModules")
                ? root.get("requiredModules")
                : (compat == null ? null : compat.get("requiredModules")));
    List<String> scopes = readStringList(root.get("scopes"));

    JsonNode runtime = root.get("runtime");
    JsonNode frontendRemote = runtime == null ? null : runtime.get("frontendRemote");
    String moduleId =
        firstNonNull(
            textOrNull(root.get("moduleId")),
            runtime == null ? null : textOrNull(runtime.get("moduleId")));
    String httpNamespace =
        firstNonNull(
            textOrNull(root.get("httpNamespace")),
            runtime == null ? null : textOrNull(runtime.get("httpNamespace")));
    String remoteEndpoint =
        firstNonNull(
            textOrNull(root.get("remoteEndpoint")),
            runtime == null ? null : textOrNull(runtime.get("remoteEndpoint")));
    String frontendRemoteName =
        firstNonNull(
            textOrNull(root.get("frontendRemoteName")),
            frontendRemote == null ? null : textOrNull(frontendRemote.get("name")));
    String frontendRemoteEntry =
        firstNonNull(
            textOrNull(root.get("frontendRemoteEntry")),
            frontendRemote == null ? null : textOrNull(frontendRemote.get("entry")));
    String frontendRemoteVersion =
        firstNonNull(
            textOrNull(root.get("frontendRemoteVersion")),
            frontendRemote == null
                ? null
                : firstNonNull(
                    textOrNull(frontendRemote.get("version")),
                    textOrNull(frontendRemote.get("mfVersion"))));
    String frontendMfVersion =
        firstNonNull(
            textOrNull(root.get("frontendMfVersion")),
            frontendRemote == null ? null : textOrNull(frontendRemote.get("mfVersion")));
    String frontendRemoteIntegrity =
        firstNonNull(
            textOrNull(root.get("frontendRemoteIntegrity")),
            frontendRemote == null ? null : textOrNull(frontendRemote.get("integrity")));

    List<ExtensionDeclaration> extensions = parseExtensions(root.get("extensions"), version);

    JsonNode uninstallPolicy = root.get("uninstallPolicy");
    UninstallPolicyMode policyMode =
        parseUninstallPolicyMode(
            firstNonNull(
                textOrNull(root.get("uninstallPolicyMode")),
                uninstallPolicy == null ? null : textOrNull(uninstallPolicy.get("defaultMode"))));
    Integer purgeDays =
        firstNonNullInt(
            intOrNull(root.get("allowPurgeAfterDays")),
            uninstallPolicy == null ? null : intOrNull(uninstallPolicy.get("allowPurgeAfterDays")));
    Boolean activeRefGuard =
        firstNonNullBool(
            boolOrNull(root.get("activeReferenceGuard")),
            uninstallPolicy == null
                ? null
                : boolOrNull(uninstallPolicy.get("activeReferenceGuard")));

    return new PluginManifestSpec(
        schemaVersion,
        pluginId,
        version,
        tier,
        name,
        nameLocalization,
        summary,
        summaryLocalization,
        vendor,
        icon,
        minPlatformVersion,
        requiredModules,
        scopes,
        moduleId,
        httpNamespace,
        remoteEndpoint,
        frontendRemoteName,
        frontendRemoteEntry,
        frontendRemoteVersion,
        extensions,
        policyMode,
        purgeDays,
        activeRefGuard,
        frontendMfVersion,
        frontendRemoteIntegrity);
  }

  private static final List<String> ISOMORPHIC_EXTENSION_DESCRIPTOR_FIELDS =
      List.of(
          "supportedScopes",
          "scopes",
          "supportedClients",
          "requiredAuthorities",
          "authorityMatch",
          "configSchema",
          "defaultConfig",
          "dataEndpoint",
          "defaultRefreshIntervalSeconds",
          "category",
          "icon",
          "defaultSpan",
          "defaultMinHeight",
          "order",
          "configurable",
          "allowMultiple");

  private List<ExtensionDeclaration> parseExtensions(
      final JsonNode extensionsNode, final String fallbackVersion) {
    if (extensionsNode == null || extensionsNode.isNull()) {
      return List.of();
    }
    List<ExtensionDeclaration> result = new ArrayList<>();
    if (extensionsNode.isArray()) {
      for (JsonNode item : extensionsNode) {
        ExtensionDeclaration decl = parseSingleExtensionObject(item, null, fallbackVersion);
        if (decl == null || decl.extensionType() == null || decl.extensionKey() == null) {
          throw new PluginRegistryException(
              400,
              "PLUGIN_MANIFEST_INVALID_EXTENSION",
              "plugin.error.manifestInvalidExtension",
              "插件清单中的扩展点声明缺少 extensionType 或 extensionKey");
        }
        result.add(decl);
      }
      return result;
    }
    if (extensionsNode.isObject()) {
      addShorthandExtensions(result, extensionsNode.get("formComponents"), ExtensionType.FORM_COMPONENT, fallbackVersion);
      addShorthandExtensions(result, extensionsNode.get("formLifecycleHooks"), ExtensionType.FORM_LIFECYCLE_HOOK, fallbackVersion);
      addShorthandExtensions(result, extensionsNode.get("portalWidgets"), ExtensionType.PORTAL_WIDGET, fallbackVersion);
      addShorthandExtensions(result, extensionsNode.get("analyticsDataSources"), ExtensionType.ANALYTICS_DATASOURCE, fallbackVersion);
      addShorthandExtensions(result, extensionsNode.get("analyticsWidgets"), ExtensionType.ANALYTICS_WIDGET, fallbackVersion);
      addShorthandExtensions(result, extensionsNode.get("providerChannels"), ExtensionType.PROVIDER_CHANNEL, fallbackVersion);
      addShorthandExtensions(result, extensionsNode.get("eventSchedules"), ExtensionType.EVENT_SCHEDULE, fallbackVersion);
      addShorthandExtensions(result, extensionsNode.get("mcpTools"), ExtensionType.MCP_TOOL, fallbackVersion);
    }
    return result;
  }

  private ExtensionDeclaration parseSingleExtensionObject(
      final JsonNode entry,
      final ExtensionType fallbackType,
      final String fallbackVersion) {
    ExtensionDeclaration parsed =
        jsonSupport.mapper().convertValue(entry, ExtensionDeclaration.class);
    if (parsed == null) {
      return null;
    }
    Map<String, Object> mergedDescriptor = new LinkedHashMap<>(parsed.descriptor());
    if (entry != null && entry.isObject()) {
      for (String field : ISOMORPHIC_EXTENSION_DESCRIPTOR_FIELDS) {
        JsonNode node = entry.get(field);
        if (node != null && !node.isNull() && !mergedDescriptor.containsKey(field)) {
          mergedDescriptor.put(field, jsonSupport.mapper().convertValue(node, Object.class));
        }
      }
    }
    return new ExtensionDeclaration(
        parsed.extensionType() == null ? fallbackType : parsed.extensionType(),
        parsed.extensionKey(),
        parsed.version() == null ? fallbackVersion : parsed.version(),
        parsed.title(),
        parsed.description(),
        parsed.requiredAuthority(),
        parsed.remoteComponent(),
        mergedDescriptor);
  }

  private void addShorthandExtensions(
      final List<ExtensionDeclaration> target,
      final JsonNode arrayNode,
      final ExtensionType type,
      final String fallbackVersion) {
    if (arrayNode == null || !arrayNode.isArray()) {
      return;
    }
    for (JsonNode entry : arrayNode) {
      if (entry.isTextual()) {
        String key = entry.asText().trim();
        if (!key.isEmpty()) {
          target.add(
              new ExtensionDeclaration(
                  type, key, fallbackVersion, key, null, null, null, Map.of()));
        }
      } else if (entry.isObject()) {
        ExtensionDeclaration parsed = parseSingleExtensionObject(entry, type, fallbackVersion);
        if (parsed != null && parsed.extensionKey() != null) {
          target.add(parsed);
        }
      }
    }
  }

  private LocalizedText parseLocalizedField(
      final JsonNode primaryNode, final JsonNode explicitLocNode) {
    if (explicitLocNode != null && explicitLocNode.isObject()) {
      if (explicitLocNode.has("translations") || explicitLocNode.has("defaultValue")) {
        return jsonSupport.mapper().convertValue(explicitLocNode, LocalizedText.class);
      }
      return fromLocaleMap(explicitLocNode);
    }
    if (primaryNode != null && primaryNode.isObject()) {
      return fromLocaleMap(primaryNode);
    }
    return null;
  }

  private static LocalizedText fromLocaleMap(final JsonNode mapNode) {
    Map<String, String> translations = new LinkedHashMap<>();
    mapNode
        .properties()
        .forEach(
            entry -> {
              if (entry.getValue() != null && entry.getValue().isTextual()) {
                translations.put(entry.getKey(), entry.getValue().asText());
              }
            });
    if (translations.isEmpty()) {
      return null;
    }
    String defaultLocale =
        translations.containsKey("zh-CN")
            ? "zh-CN"
            : translations.keySet().iterator().next();
    return new LocalizedText(translations.get(defaultLocale), defaultLocale, translations);
  }

  private static String resolvePrimaryText(
      final JsonNode primaryNode, final LocalizedText localized) {
    if (primaryNode != null && primaryNode.isTextual()) {
      String text = primaryNode.asText().trim();
      if (!text.isEmpty()) {
        return text;
      }
    }
    if (localized != null && localized.defaultValue() != null) {
      return localized.defaultValue().trim();
    }
    return null;
  }

  private static PluginTier parseTier(final String raw) {
    if (raw == null || raw.isBlank()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_MANIFEST_INVALID",
          "plugin.error.manifestInvalid",
          "插件清单缺少运行层级 tier");
    }
    try {
      return PluginTier.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_MANIFEST_INVALID",
          "plugin.error.manifestInvalid",
          "不支持的插件运行层级",
          ex);
    }
  }

  private static UninstallPolicyMode parseUninstallPolicyMode(final String raw) {
    if (raw == null || raw.isBlank()) {
      return UninstallPolicyMode.ARCHIVE_AND_DEGRADE;
    }
    try {
      return UninstallPolicyMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_MANIFEST_INVALID",
          "plugin.error.manifestInvalid",
          "不支持的卸载策略模式",
          ex);
    }
  }

  private static List<String> readStringList(final JsonNode node) {
    if (node == null || !node.isArray()) {
      return List.of();
    }
    List<String> list = new ArrayList<>();
    for (JsonNode item : node) {
      if (item != null && item.isTextual() && !item.asText().isBlank()) {
        list.add(item.asText().trim());
      }
    }
    return list;
  }

  private static String requireText(
      final JsonNode root, final String field, final String message) {
    String value = textOrNull(root.get(field));
    if (value == null) {
      throw new PluginRegistryException(
          400, "PLUGIN_MANIFEST_INVALID", "plugin.error.manifestInvalid", message);
    }
    return value;
  }

  private static String textOrNull(final JsonNode node) {
    if (node == null || !node.isTextual()) {
      return null;
    }
    String trimmed = node.asText().trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static Integer intOrNull(final JsonNode node) {
    return node != null && node.isNumber() ? node.asInt() : null;
  }

  private static Boolean boolOrNull(final JsonNode node) {
    return node != null && node.isBoolean() ? node.asBoolean() : null;
  }

  private static String firstNonNull(final String first, final String second) {
    return first != null ? first : second;
  }

  private static Integer firstNonNullInt(final Integer first, final Integer second) {
    return first != null ? first : second;
  }

  private static Boolean firstNonNullBool(final Boolean first, final Boolean second) {
    return first != null ? first : second;
  }

  private static PluginRegistryException zipSlipRejected(final String entryName) {
    return new PluginRegistryException(
        400,
        "PLUGIN_PACKAGE_ZIP_SLIP_BLOCKED",
        "plugin.error.packageZipSlipBlocked",
        "检测到非法插件包路径（疑似路径穿越攻击），已拒绝上传");
  }

  static String sha256Hex(final byte[] bytes) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(bytes));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
    }
  }

  /**
   * Verified representation of an uploaded {@code .sppkg} archive ready for catalog persistence.
   *
   * @param filename sanitized archive filename
   * @param manifest parsed manifest specification
   * @param manifestJson canonical serialized manifest JSON
   * @param bundleJson optional declarative Tier 3 bundle JSON
   * @param packageSha256 whole-archive SHA-256 hex digest
   * @param packageSizeBytes archive byte length
   * @param checksumVerified whether {@code CHECKSUMS.sha256} was present and verified
   * @param entryCount total number of ZIP entries processed
   */
  public record VerifiedPluginPackage(
      String filename,
      PluginManifestSpec manifest,
      String manifestJson,
      String bundleJson,
      String packageSha256,
      long packageSizeBytes,
      boolean checksumVerified,
      int entryCount) {}
}
