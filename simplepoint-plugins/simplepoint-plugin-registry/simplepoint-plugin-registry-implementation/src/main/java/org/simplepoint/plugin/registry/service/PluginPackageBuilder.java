package org.simplepoint.plugin.registry.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.entity.PluginCatalogEntity;
import org.simplepoint.plugin.registry.api.entity.PluginExtensionIndexEntity;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.BuiltPluginPackage;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionDeclaration;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodeManifestPreviewResponse;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodePackageBuildRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginValidationIssue;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterLowCodeExtensionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UninstallPolicyMode;
import org.simplepoint.plugin.registry.repository.PluginCatalogRepository;
import org.simplepoint.plugin.registry.repository.PluginExtensionIndexRepository;
import org.simplepoint.plugin.registry.repository.PluginVersionRepository;
import org.simplepoint.plugin.registry.service.PluginPackageVerifier.VerifiedPluginPackage;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Online Tier 3 low-code {@code .sppkg} packager and real-time manifest validator. Produces
 * deterministic {@code sepp/v1} manifests, optional {@code bundles/templates.json}, strict {@code
 * CHECKSUMS.sha256} digests, and self-verifies every generated archive through {@link
 * PluginPackageVerifier}.
 */
@Component
public class PluginPackageBuilder {

  /** Archive path for optional declarative template bundles. */
  public static final String BUNDLE_TEMPLATES_ENTRY = "bundles/templates.json";

  private static final String TENANT_NAMESPACE_PREFIX = "tenant.";
  private static final int MAX_NAME_LENGTH = 160;
  private static final int MAX_DESCRIPTION_LENGTH = 1000;
  private static final int MAX_EXTENSION_KEY_LENGTH = 192;
  private static final int MAX_PORTAL_SPAN = 24;
  private static final long MAX_LOWCODE_BUNDLE_BYTES = 2L * 1024L * 1024L;
  private static final FileTime DETERMINISTIC_ENTRY_TIME = FileTime.fromMillis(0L);

  private static final Pattern PLUGIN_ID_PATTERN =
      Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9._-]{1,126}$");

  private static final Pattern VERSION_PATTERN =
      Pattern.compile("^[0-9A-Za-z][0-9A-Za-z._+-]{0,62}$");

  private static final Pattern SEMVER_PATTERN =
      Pattern.compile("^\\d+\\.\\d+\\.\\d+([-.][0-9A-Za-z.-]+)?$");

  private static final Pattern EXTENSION_KEY_PATTERN =
      Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9._:@/-]{1,191}$");

  private final PluginExtensionIndexRepository extensionRepository;
  private final PluginCatalogRepository catalogRepository;
  private final PluginVersionRepository versionRepository;
  private final PluginPackageVerifier packageVerifier;
  private final PluginJsonSupport jsonSupport;

  /**
   * Creates the online Tier 3 low-code package builder.
   *
   * @param extensionRepository extension index repository for collision detection
   * @param catalogRepository catalog repository for ownership and namespace collision checks
   * @param versionRepository version repository for duplicate release advisories
   * @param packageVerifier archive verifier used to self-verify every built {@code .sppkg}
   * @param jsonSupport deterministic JSON serialization helper
   */
  public PluginPackageBuilder(
      final PluginExtensionIndexRepository extensionRepository,
      final PluginCatalogRepository catalogRepository,
      final PluginVersionRepository versionRepository,
      final PluginPackageVerifier packageVerifier,
      final PluginJsonSupport jsonSupport) {
    this.extensionRepository = extensionRepository;
    this.catalogRepository = catalogRepository;
    this.versionRepository = versionRepository;
    this.packageVerifier = packageVerifier;
    this.jsonSupport = jsonSupport;
  }

  /**
   * Validates a Tier 3 low-code package authoring payload and renders a deterministic canonical
   * {@code plugin-manifest.json}, optional {@code bundles/templates.json}, and SHA-256 digests.
   *
   * @param tenantId owning tenant identifier when authoring at tenant scope, or {@code null}
   * @param platformScope {@code true} when invoked from platform governance scope
   * @param request authoring payload
   * @return structured preview response with canonical JSON, checksums, and errors/warnings
   */
  @Transactional(readOnly = true)
  public LowCodeManifestPreviewResponse previewLowCodePackage(
      final @Nullable String tenantId,
      final boolean platformScope,
      final @Nullable LowCodePackageBuildRequest request) {
    List<PluginValidationIssue> issues = new ArrayList<>();
    if (request == null) {
      issues.add(
          PluginValidationIssue.error(
              "PLUGIN_REQUEST_REQUIRED", "request", "低代码打包参数不能为空"));
      return new LowCodeManifestPreviewResponse(false, "{}\n", null, Map.of(), issues);
    }

    String normalizedTenantId = PluginActorAccess.trimToNull(tenantId);
    String pluginId = validatePluginId(request.pluginId(), normalizedTenantId, platformScope, issues);
    String version = validateVersion(request.version(), pluginId, issues);
    String name = validateName(request.name(), request.nameLocalization(), issues);
    String description = validateDescription(request.description(), issues);
    String minPlatformVersion = validateMinPlatformVersion(request.minPlatformVersion(), issues);
    UninstallPolicyMode uninstallMode =
        validateUninstallPolicyMode(request.uninstallDefaultMode(), issues);

    validateExtensions(pluginId, normalizedTenantId, platformScope, request.extensions(), issues);

    Map<String, Object> manifestMap =
        buildCanonicalManifestMap(
            pluginId,
            version,
            name,
            request.nameLocalization(),
            description,
            request.descriptionLocalization(),
            request.publisher(),
            request.icon(),
            minPlatformVersion,
            uninstallMode,
            request.extensions(),
            platformScope);

    String canonicalManifestJson = jsonSupport.toPrettyCanonicalJson(manifestMap);
    byte[] manifestBytes = canonicalManifestJson.getBytes(StandardCharsets.UTF_8);

    String templatesBundleJson = null;
    byte[] bundleBytes = null;
    if (request.templatesBundle() != null && !request.templatesBundle().isEmpty()) {
      templatesBundleJson = jsonSupport.toPrettyCanonicalJson(request.templatesBundle());
      bundleBytes = templatesBundleJson.getBytes(StandardCharsets.UTF_8);
      if (bundleBytes.length > PluginRegistryModels.MAX_PACKAGE_BYTES) {
        issues.add(
            PluginValidationIssue.error(
                "PLUGIN_PACKAGE_TOO_LARGE",
                "templatesBundle",
                "声明式模板包 bundles/templates.json 超过 32 MiB 安全上限"));
      }
    }

    Map<String, String> fileChecksums = new LinkedHashMap<>();
    fileChecksums.put(
        PluginPackageVerifier.MANIFEST_ENTRY, PluginPackageVerifier.sha256Hex(manifestBytes));
    if (bundleBytes != null) {
      fileChecksums.put(BUNDLE_TEMPLATES_ENTRY, PluginPackageVerifier.sha256Hex(bundleBytes));
    }

    boolean valid = issues.stream().noneMatch(PluginValidationIssue::isError);
    return new LowCodeManifestPreviewResponse(
        valid, canonicalManifestJson, templatesBundleJson, fileChecksums, issues);
  }

  /**
   * Validates, packages, and self-verifies a deterministic Tier 3 low-code {@code .sppkg} ZIP
   * archive containing {@code plugin-manifest.json}, optional {@code bundles/templates.json}, and
   * {@code CHECKSUMS.sha256}.
   *
   * @param tenantId owning tenant identifier when authoring at tenant scope, or {@code null}
   * @param platformScope {@code true} when invoked from platform governance scope
   * @param request authoring payload
   * @return self-verified built package with filename, SHA-256 digest, and raw ZIP bytes
   * @throws PluginRegistryException if any blocking {@code ERROR} issue is detected or packaging
   *     fails
   */
  @Transactional(readOnly = true)
  public BuiltPluginPackage buildLowCodePackageArchive(
      final @Nullable String tenantId,
      final boolean platformScope,
      final @Nullable LowCodePackageBuildRequest request) {
    LowCodeManifestPreviewResponse preview =
        previewLowCodePackage(tenantId, platformScope, request);
    if (request == null || !preview.valid()) {
      PluginValidationIssue firstError =
          preview.issues().stream()
              .filter(PluginValidationIssue::isError)
              .findFirst()
              .orElseGet(
                  () ->
                      PluginValidationIssue.error(
                          "PLUGIN_PACKAGE_VALIDATION_FAILED",
                          "request",
                          "低代码扩展包清单校验失败"));
      throw toDomainException(firstError);
    }

    String pluginId = request.pluginId().trim();
    String version = request.version().trim();
    String filename = pluginId + "-" + version + ".sppkg";

    byte[] manifestBytes = preview.canonicalManifestJson().getBytes(StandardCharsets.UTF_8);
    byte[] bundleBytes =
        preview.templatesBundleJson() == null
            ? null
            : preview.templatesBundleJson().getBytes(StandardCharsets.UTF_8);
    byte[] checksumsBytes = buildChecksumsContent(preview.fileChecksums()).getBytes(StandardCharsets.UTF_8);

    byte[] zipBytes = buildDeterministicZip(manifestBytes, bundleBytes, checksumsBytes);
    VerifiedPluginPackage verified = packageVerifier.verify(filename, zipBytes);
    if (!verified.checksumVerified()) {
      throw new PluginRegistryException(
          500,
          "PLUGIN_PACKAGE_SELF_VERIFY_FAILED",
          "plugin.error.packageSelfVerifyFailed",
          "生成的 .sppkg 插件包未通过内置完整性自检");
    }
    return new BuiltPluginPackage(
        filename, verified.packageSha256(), zipBytes, preview.canonicalManifestJson());
  }

  /**
   * Validates direct Tier 3 low-code registration requests through the same structural, reserved
   * prefix, extension key, bounded bundle, and Tier 3 remoteComponent rules as {@link
   * #buildLowCodePackageArchive}.
   *
   * @return validated and trimmed {@code bundleJson}, or {@code null} when absent
   */
  @Nullable
  String validateLowCodeRegistration(
      final @Nullable String tenantId,
      final boolean platformScope,
      final @Nullable RegisterLowCodeExtensionRequest request) {
    if (request == null) {
      throw new PluginRegistryException(
          400, "PLUGIN_REQUEST_REQUIRED", "plugin.error.requestRequired", "低代码扩展注册参数不能为空");
    }
    List<PluginValidationIssue> issues = new ArrayList<>();
    String normalizedTenantId = PluginActorAccess.trimToNull(tenantId);
    String pluginId =
        validatePluginId(request.pluginId(), normalizedTenantId, platformScope, issues);
    validateVersion(request.version(), pluginId, issues);
    validateName(
        request.name(),
        request.nameLocalization() == null ? null : request.nameLocalization().translations(),
        issues);
    validateDescription(request.summary(), issues);
    validateExtensions(pluginId, normalizedTenantId, platformScope, request.extensions(), issues);

    String validatedBundle = null;
    if (request.bundleJson() != null && !request.bundleJson().isBlank()) {
      byte[] rawBytes = request.bundleJson().getBytes(StandardCharsets.UTF_8);
      if (rawBytes.length > MAX_LOWCODE_BUNDLE_BYTES) {
        issues.add(
            PluginValidationIssue.error(
                "PLUGIN_PACKAGE_TOO_LARGE",
                "bundleJson",
                "低代码扩展包 bundleJson 超过 2 MiB 安全上限"));
      } else {
        validatedBundle =
            jsonSupport.validateOptionalJson(request.bundleJson(), "低代码扩展包 bundleJson");
      }
    }

    Optional<PluginValidationIssue> firstError =
        issues.stream().filter(PluginValidationIssue::isError).findFirst();
    if (firstError.isPresent()) {
      throw toDomainException(firstError.get());
    }
    return validatedBundle;
  }

  private @Nullable String validatePluginId(
      final @Nullable String rawPluginId,
      final @Nullable String tenantId,
      final boolean platformScope,
      final List<PluginValidationIssue> issues) {
    String normalized = PluginActorAccess.trimToNull(rawPluginId);
    if (normalized == null
        || normalized.contains("..")
        || !PLUGIN_ID_PATTERN.matcher(normalized).matches()) {
      issues.add(
          PluginValidationIssue.error(
              "PLUGIN_ID_INVALID",
              "pluginId",
              "插件标识 pluginId 格式非法，仅允许字母、数字、点、下划线和连字符（2~127 字符）"));
      return null;
    }

    if (!platformScope) {
      if (PluginBuiltInCatalogDefaults.hasReservedTenantPrefix(normalized)) {
        issues.add(
            PluginValidationIssue.error(
                "PLUGIN_ID_RESERVED",
                "pluginId",
                "租户低代码扩展包不允许使用平台官方保留前缀 (com.simplepoint.* / invoice.* / platform.* / system.*)"));
        return normalized;
      }
      Optional<PluginCatalogEntity> existing = catalogRepository.findByPluginId(normalized);
      if (existing.isPresent()) {
        String ownerTenant = existing.get().getScopeOwnerTenantId();
        if (ownerTenant == null || !ownerTenant.equals(tenantId)) {
          issues.add(
              PluginValidationIssue.error(
                  "PLUGIN_ID_CONFLICT",
                  "pluginId",
                  "插件标识不可用，请更换其他命名空间标识"));
        }
      }
      if (!normalized.startsWith(TENANT_NAMESPACE_PREFIX)) {
        issues.add(
            PluginValidationIssue.warning(
                "PLUGIN_TENANT_NAMESPACE_RECOMMENDED",
                "pluginId",
                "建议租户低代码扩展包使用 tenant.<租户标识>.<包名> 命名空间以避免跨租户冲突"));
      }
    }
    return normalized;
  }

  private @Nullable String validateVersion(
      final @Nullable String rawVersion,
      final @Nullable String validPluginId,
      final List<PluginValidationIssue> issues) {
    String normalized = PluginActorAccess.trimToNull(rawVersion);
    if (normalized == null
        || normalized.contains("..")
        || !VERSION_PATTERN.matcher(normalized).matches()) {
      issues.add(
          PluginValidationIssue.error(
              "PLUGIN_VERSION_INVALID", "version", "插件版本号格式非法，请使用字母数字或语义化版本号"));
      return null;
    }
    if (!SEMVER_PATTERN.matcher(normalized).matches()) {
      issues.add(
          PluginValidationIssue.warning(
              "PLUGIN_VERSION_SEMVER_RECOMMENDED",
              "version",
              "建议使用标准语义化版本号（如 1.0.0）"));
    }
    if (validPluginId != null
        && versionRepository.findByPluginIdAndPluginVersion(validPluginId, normalized).isPresent()) {
      issues.add(
          PluginValidationIssue.warning(
              "PLUGIN_VERSION_ALREADY_EXISTS",
              "version",
              "版本 " + normalized + " 在插件目录中已存在，上传安装前请递增版本号"));
    }
    return normalized;
  }

  private @Nullable String validateName(
      final @Nullable String rawName,
      final @Nullable Map<String, String> nameLocalization,
      final List<PluginValidationIssue> issues) {
    String normalized = PluginActorAccess.trimToNull(rawName);
    if (normalized == null || normalized.length() > MAX_NAME_LENGTH) {
      issues.add(
          PluginValidationIssue.error(
              "PLUGIN_NAME_INVALID", "name", "插件名称不能为空且长度不能超过 160 个字符"));
      return null;
    }
    if (!hasEnglishTranslation(nameLocalization)) {
      issues.add(
          PluginValidationIssue.warning(
              "PLUGIN_LOCALIZATION_EN_MISSING",
              "nameLocalization",
              "建议补充英文名称本地化 (en-US) 以支持多语言工作空间"));
    }
    return normalized;
  }

  private @Nullable String validateDescription(
      final @Nullable String rawDescription, final List<PluginValidationIssue> issues) {
    String normalized = PluginActorAccess.trimToNull(rawDescription);
    if (normalized == null) {
      issues.add(
          PluginValidationIssue.warning(
              "PLUGIN_DESCRIPTION_MISSING",
              "description",
              "建议填写插件简介说明，便于插件市场展示与管理员审核"));
      return null;
    }
    if (normalized.length() > MAX_DESCRIPTION_LENGTH) {
      issues.add(
          PluginValidationIssue.error(
              "PLUGIN_DESCRIPTION_TOO_LONG",
              "description",
              "插件简介长度不能超过 1000 个字符"));
    }
    return normalized;
  }

  private @Nullable String validateMinPlatformVersion(
      final @Nullable String rawMinVersion, final List<PluginValidationIssue> issues) {
    String normalized = PluginActorAccess.trimToNull(rawMinVersion);
    if (normalized == null) {
      return null;
    }
    if (normalized.contains("..") || !VERSION_PATTERN.matcher(normalized).matches()) {
      issues.add(
          PluginValidationIssue.error(
              "PLUGIN_MIN_PLATFORM_VERSION_INVALID",
              "minPlatformVersion",
              "最低平台版本号格式非法: " + normalized));
      return null;
    }
    return normalized;
  }

  private UninstallPolicyMode validateUninstallPolicyMode(
      final @Nullable String rawMode, final List<PluginValidationIssue> issues) {
    String normalized = PluginActorAccess.trimToNull(rawMode);
    if (normalized == null) {
      return UninstallPolicyMode.ARCHIVE_AND_DEGRADE;
    }
    try {
      return UninstallPolicyMode.valueOf(normalized.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      issues.add(
          PluginValidationIssue.error(
              "PLUGIN_UNINSTALL_POLICY_INVALID",
              "uninstallDefaultMode",
              "不支持的卸载策略模式: " + normalized + "（仅支持 ARCHIVE_AND_DEGRADE 或 STRICT_BLOCK）"));
      return UninstallPolicyMode.ARCHIVE_AND_DEGRADE;
    }
  }

  private void validateExtensions(
      final @Nullable String ownerPluginId,
      final @Nullable String tenantId,
      final boolean platformScope,
      final List<ExtensionDeclaration> extensions,
      final List<PluginValidationIssue> issues) {
    if (extensions == null || extensions.isEmpty()) {
      issues.add(
          PluginValidationIssue.error(
              "PLUGIN_EXTENSIONS_REQUIRED",
              "extensions",
              "低代码扩展包至少需要声明一个扩展点"));
      return;
    }
    Set<String> seenKeys = new LinkedHashSet<>();
    for (int i = 0; i < extensions.size(); i++) {
      String prefix = "extensions[" + i + "]";
      ExtensionDeclaration decl = extensions.get(i);
      if (decl == null || decl.extensionType() == null) {
        issues.add(
            PluginValidationIssue.error(
                "PLUGIN_EXTENSION_INVALID",
                prefix + ".extensionType",
                "扩展点声明缺少有效的 extensionType"));
        continue;
      }
      ExtensionType type = decl.extensionType();
      String key = PluginActorAccess.trimToNull(decl.extensionKey());
      if (key == null
          || key.length() > MAX_EXTENSION_KEY_LENGTH
          || key.contains("..")
          || !EXTENSION_KEY_PATTERN.matcher(key).matches()) {
        issues.add(
            PluginValidationIssue.error(
                "PLUGIN_EXTENSION_KEY_INVALID",
                prefix + ".extensionKey",
                "扩展点标识 extensionKey 不能为空且仅允许字母、数字及 . _ : @ / - 字符（2~192 字符）"));
        continue;
      }
      if (!platformScope && PluginBuiltInCatalogDefaults.hasReservedTenantPrefix(key)) {
        issues.add(
            PluginValidationIssue.error(
                "PLUGIN_EXTENSION_KEY_RESERVED",
                prefix + ".extensionKey",
                "租户低代码扩展点不允许使用平台保留前缀 (com.simplepoint.* / invoice.* / platform.* / system.*)"));
        continue;
      }

      String composite = type.name() + "::" + key;
      if (!seenKeys.add(composite)) {
        issues.add(
            PluginValidationIssue.error(
                "PLUGIN_EXTENSION_KEY_CONFLICT",
                prefix + ".extensionKey",
                "插件清单内存在重复的扩展点标识: " + key));
      } else {
        Optional<PluginExtensionIndexEntity> platformExisting =
            extensionRepository.findByScopeOwnerKeyAndExtensionTypeAndExtensionKey(
                PluginExtensionIndexEntity.PLATFORM_SCOPE_OWNER_KEY, type.name(), key);
        if (platformExisting.isPresent()
            && (ownerPluginId == null
                || !ownerPluginId.equals(platformExisting.get().getPluginId()))) {
          issues.add(
              PluginValidationIssue.error(
                  "PLUGIN_EXTENSION_KEY_CONFLICT",
                  prefix + ".extensionKey",
                  "扩展点标识与平台已注册扩展冲突: " + key));
        } else if (!platformScope && tenantId != null) {
          Optional<PluginExtensionIndexEntity> tenantExisting =
              extensionRepository.findByScopeOwnerKeyAndExtensionTypeAndExtensionKey(
                  tenantId, type.name(), key);
          if (tenantExisting.isPresent()
              && (ownerPluginId == null
                  || !ownerPluginId.equals(tenantExisting.get().getPluginId()))) {
            issues.add(
                PluginValidationIssue.error(
                    "PLUGIN_EXTENSION_KEY_CONFLICT",
                    prefix + ".extensionKey",
                    "扩展点标识在当前租户工作空间内已被占用: " + key));
          }
        }
      }

      if (PluginActorAccess.trimToNull(decl.remoteComponent()) != null
          || asTrimmedString(decl.descriptor().get("remoteComponent")) != null
          || asTrimmedString(decl.descriptor().get("remoteModule")) != null) {
        issues.add(
            PluginValidationIssue.error(
                "PLUGIN_LOWCODE_REMOTE_COMPONENT_FORBIDDEN",
                prefix + ".remoteComponent",
                "Tier 3 低代码扩展包仅支持声明式配置，禁止声明远程 MF 组件坐标"));
      }

      validateExtensionConfig(prefix, type, decl, issues);
    }
  }

  private void validateExtensionConfig(
      final String prefix,
      final ExtensionType type,
      final ExtensionDeclaration decl,
      final List<PluginValidationIssue> issues) {
    Map<String, Object> descriptor = decl.descriptor();
    String title = PluginActorAccess.trimToNull(decl.title());

    switch (type) {
      case FORM_COMPONENT -> validateFormComponent(prefix, title, descriptor, issues);
      case PORTAL_WIDGET -> validatePortalWidget(prefix, title, descriptor, issues);
      case ANALYTICS_DATASOURCE -> validateAnalyticsDataSource(prefix, title, descriptor, issues);
      case ANALYTICS_WIDGET -> validateAnalyticsWidget(prefix, title, descriptor, issues);
      case PROVIDER_CHANNEL -> validateProviderChannel(prefix, title, descriptor, issues);
      case FORM_LIFECYCLE_HOOK -> validateLifecycleHook(prefix, title, descriptor, issues);
      case EVENT_SCHEDULE -> validateEventSchedule(prefix, title, descriptor, issues);
      case MCP_TOOL -> validateMcpTool(prefix, title, decl.description(), issues);
      default -> warnIfTitleMissing(prefix, title, issues);
    }
  }

  private static void validateFormComponent(
      final String prefix,
      final @Nullable String title,
      final Map<String, Object> descriptor,
      final List<PluginValidationIssue> issues) {
    warnIfTitleMissing(prefix, title, issues);
    Object subFields =
        descriptor.containsKey("subFields") ? descriptor.get("subFields") : descriptor.get("fields");
    if (subFields != null) {
      if (!(subFields instanceof List<?> list) || list.isEmpty()) {
        issues.add(
            PluginValidationIssue.error(
                "PLUGIN_FORM_COMPONENT_FIELDS_INVALID",
                prefix + ".descriptor.subFields",
                "表单复合组件的 subFields/fields 必须为非空数组"));
      } else {
        for (int j = 0; j < list.size(); j++) {
          Object item = list.get(j);
          if (!(item instanceof Map<?, ?> fieldMap)
              || (asTrimmedString(fieldMap.get("code")) == null
                  && asTrimmedString(fieldMap.get("key")) == null
                  && asTrimmedString(fieldMap.get("name")) == null)) {
            issues.add(
                PluginValidationIssue.error(
                    "PLUGIN_FORM_COMPONENT_FIELDS_INVALID",
                    prefix + ".descriptor.subFields[" + j + "]",
                    "表单子字段定义必须包含非空的 code、key 或 name"));
          }
        }
      }
    }
    if (asTrimmedString(descriptor.get("fallbackDisplaySpec")) == null
        && asTrimmedString(descriptor.get("fallbackSummaryField")) == null) {
      issues.add(
          PluginValidationIssue.warning(
              "PLUGIN_FALLBACK_DISPLAY_SPEC_MISSING",
              prefix + ".descriptor.fallbackDisplaySpec",
              "建议配置卸载降级只读展示模板 fallbackDisplaySpec，确保插件卸载后历史单据仍可读"));
    }
  }

  private static void validatePortalWidget(
      final String prefix,
      final @Nullable String title,
      final Map<String, Object> descriptor,
      final List<PluginValidationIssue> issues) {
    String effectiveTitle = title != null ? title : asTrimmedString(descriptor.get("title"));
    if (effectiveTitle == null) {
      issues.add(
          PluginValidationIssue.error(
              "PLUGIN_PORTAL_WIDGET_TITLE_REQUIRED",
              prefix + ".title",
              "门户卡片组件必须提供可读标题"));
    }
    boolean hasSizeSpec = false;
    Object spanValue =
        descriptor.containsKey("defaultSpan")
            ? descriptor.get("defaultSpan")
            : descriptor.get("span");
    if (spanValue != null) {
      hasSizeSpec = true;
      Integer span = asStrictInteger(spanValue);
      if (span == null || span < 1 || span > MAX_PORTAL_SPAN) {
        issues.add(
            PluginValidationIssue.error(
                "PLUGIN_PORTAL_WIDGET_SIZE_INVALID",
                prefix + ".descriptor.defaultSpan",
                "门户卡片栅格宽度 defaultSpan 必须为 1 到 24 之间的整数"));
      }
    }
    for (String dimKey : List.of("width", "height", "w", "h")) {
      if (descriptor.containsKey(dimKey)) {
        hasSizeSpec = true;
        Integer dim = asStrictInteger(descriptor.get(dimKey));
        if (dim == null || dim <= 0) {
          issues.add(
              PluginValidationIssue.error(
                  "PLUGIN_PORTAL_WIDGET_SIZE_INVALID",
                  prefix + ".descriptor." + dimKey,
                  "门户卡片尺寸参数 " + dimKey + " 必须为正整数"));
        }
      }
    }
    if (descriptor.get("size") != null) {
      hasSizeSpec = true;
    }
    if (!hasSizeSpec) {
      issues.add(
          PluginValidationIssue.warning(
              "PLUGIN_PORTAL_WIDGET_SIZE_RECOMMENDED",
              prefix + ".descriptor.defaultSpan",
              "建议声明门户卡片默认栅格宽度 defaultSpan（1~24）或尺寸规格 size"));
    }
  }

  private static void validateAnalyticsDataSource(
      final String prefix,
      final @Nullable String title,
      final Map<String, Object> descriptor,
      final List<PluginValidationIssue> issues) {
    warnIfTitleMissing(prefix, title, issues);
    Object metrics = descriptor.get("metrics");
    if (metrics != null) {
      if (!(metrics instanceof List<?> list) || list.isEmpty()) {
        issues.add(
            PluginValidationIssue.error(
                "PLUGIN_ANALYTICS_METRICS_INVALID",
                prefix + ".descriptor.metrics",
                "经营分析数据源 metrics 必须为非空数组"));
      } else {
        for (int j = 0; j < list.size(); j++) {
          Object item = list.get(j);
          boolean validItem =
              (item instanceof String text && !text.isBlank())
                  || (item instanceof Map<?, ?> map
                      && (asTrimmedString(map.get("key")) != null
                          || asTrimmedString(map.get("code")) != null
                          || asTrimmedString(map.get("name")) != null));
          if (!validItem) {
            issues.add(
                PluginValidationIssue.error(
                    "PLUGIN_ANALYTICS_METRICS_INVALID",
                    prefix + ".descriptor.metrics[" + j + "]",
                    "指标项必须为非空字符串或包含 key/code/name 的对象"));
          }
        }
      }
    } else if (!(descriptor.get("supportedCharts") instanceof List<?> charts && !charts.isEmpty())) {
      issues.add(
          PluginValidationIssue.warning(
              "PLUGIN_ANALYTICS_METRICS_MISSING",
              prefix + ".descriptor.metrics",
              "建议声明经营驾驶舱指标 metrics 或支持的图表类型 supportedCharts"));
    }
  }

  private static void validateAnalyticsWidget(
      final String prefix,
      final @Nullable String title,
      final Map<String, Object> descriptor,
      final List<PluginValidationIssue> issues) {
    warnIfTitleMissing(prefix, title, issues);
    if (asTrimmedString(descriptor.get("chartType")) == null
        && asTrimmedString(descriptor.get("dataSourceKey")) == null) {
      issues.add(
          PluginValidationIssue.warning(
              "PLUGIN_ANALYTICS_WIDGET_SPEC_INCOMPLETE",
              prefix + ".descriptor",
              "建议配置分析卡片图表类型 chartType 与关联数据源 dataSourceKey"));
    }
  }

  private static void validateProviderChannel(
      final String prefix,
      final @Nullable String title,
      final Map<String, Object> descriptor,
      final List<PluginValidationIssue> issues) {
    warnIfTitleMissing(prefix, title, issues);
    String category =
        firstNonNull(
            asTrimmedString(descriptor.get("category")),
            asTrimmedString(descriptor.get("channelType")));
    if (category == null) {
      issues.add(
          PluginValidationIssue.error(
              "PLUGIN_PROVIDER_CATEGORY_REQUIRED",
              prefix + ".descriptor.category",
              "能力通道扩展点必须声明 category（如 OCR、VERIFICATION、SMS）"));
    }
    if (descriptor.get("template") == null
        && descriptor.get("requestTemplate") == null
        && descriptor.get("configSchema") == null) {
      issues.add(
          PluginValidationIssue.warning(
              "PLUGIN_PROVIDER_TEMPLATE_MISSING",
              prefix + ".descriptor.template",
              "建议提供能力通道参数配置模板 template 或 configSchema"));
    }
  }

  private static void validateLifecycleHook(
      final String prefix,
      final @Nullable String title,
      final Map<String, Object> descriptor,
      final List<PluginValidationIssue> issues) {
    warnIfTitleMissing(prefix, title, issues);
    if (descriptor.get("trigger") == null
        && descriptor.get("triggers") == null
        && descriptor.get("hookMode") == null
        && descriptor.get("mode") == null) {
      issues.add(
          PluginValidationIssue.warning(
              "PLUGIN_LIFECYCLE_HOOK_TRIGGER_MISSING",
              prefix + ".descriptor.trigger",
              "建议明确声明生命周期触发时机 trigger 与执行模式 hookMode"));
    }
  }

  private static void validateEventSchedule(
      final String prefix,
      final @Nullable String title,
      final Map<String, Object> descriptor,
      final List<PluginValidationIssue> issues) {
    warnIfTitleMissing(prefix, title, issues);
    if (asTrimmedString(descriptor.get("cron")) == null
        && asTrimmedString(descriptor.get("eventType")) == null) {
      issues.add(
          PluginValidationIssue.warning(
              "PLUGIN_EVENT_SCHEDULE_CONFIG_MISSING",
              prefix + ".descriptor",
              "建议声明定时调度表达式 cron 或订阅事件类型 eventType"));
    }
  }

  private static void validateMcpTool(
      final String prefix,
      final @Nullable String title,
      final @Nullable String description,
      final List<PluginValidationIssue> issues) {
    warnIfTitleMissing(prefix, title, issues);
    if (PluginActorAccess.trimToNull(description) == null) {
      issues.add(
          PluginValidationIssue.warning(
              "PLUGIN_MCP_TOOL_DESCRIPTION_MISSING",
              prefix + ".description",
              "建议为 AI/MCP 工具补充清晰的功能说明，便于模型准确选择与调用"));
    }
  }

  private static void warnIfTitleMissing(
      final String prefix,
      final @Nullable String title,
      final List<PluginValidationIssue> issues) {
    if (title == null) {
      issues.add(
          PluginValidationIssue.warning(
              "PLUGIN_EXTENSION_TITLE_MISSING",
              prefix + ".title",
              "建议为扩展点提供可读标题"));
    }
  }

  private Map<String, Object> buildCanonicalManifestMap(
      final @Nullable String pluginId,
      final @Nullable String version,
      final @Nullable String name,
      final @Nullable Map<String, String> nameLocalization,
      final @Nullable String description,
      final @Nullable Map<String, String> descriptionLocalization,
      final @Nullable String publisher,
      final @Nullable String icon,
      final @Nullable String minPlatformVersion,
      final UninstallPolicyMode uninstallMode,
      final List<ExtensionDeclaration> extensions,
      final boolean platformScope) {
    Map<String, Object> manifest = new LinkedHashMap<>();
    manifest.put("schemaVersion", PluginRegistryModels.SCHEMA_VERSION);
    manifest.put("pluginId", pluginId == null ? "" : pluginId);
    manifest.put("version", version == null ? "" : version);
    manifest.put("tier", PluginTier.LOWCODE_PACK.name());
    manifest.put("name", name == null ? "" : name);
    Map<String, String> sortedNameLoc = sortedLocalizationMap(nameLocalization);
    if (!sortedNameLoc.isEmpty()) {
      manifest.put("nameLocalization", sortedNameLoc);
    }
    if (description != null) {
      manifest.put("summary", description);
    }
    Map<String, String> sortedDescLoc = sortedLocalizationMap(descriptionLocalization);
    if (!sortedDescLoc.isEmpty()) {
      manifest.put("summaryLocalization", sortedDescLoc);
    }
    String normalizedVendor = PluginActorAccess.trimToNull(publisher);
    manifest.put(
        "vendor",
        normalizedVendor != null
            ? normalizedVendor
            : (platformScope ? "Platform Low-Code Studio" : "Tenant Low-Code Studio"));
    String normalizedIcon = PluginActorAccess.trimToNull(icon);
    if (normalizedIcon != null) {
      manifest.put("icon", normalizedIcon);
    }

    Map<String, Object> compat = new LinkedHashMap<>();
    if (minPlatformVersion != null) {
      compat.put("minPlatformVersion", minPlatformVersion);
    }
    compat.put("requiredModules", List.of("app-form"));
    manifest.put("platformCompatibility", compat);
    manifest.put("scopes", List.of("TENANT"));

    List<Map<String, Object>> normalizedExtensions = new ArrayList<>();
    for (ExtensionDeclaration decl : extensions) {
      if (decl == null || decl.extensionType() == null) {
        continue;
      }
      String key = PluginActorAccess.trimToNull(decl.extensionKey());
      Map<String, Object> extMap = new LinkedHashMap<>();
      extMap.put("extensionType", decl.extensionType().name());
      extMap.put("extensionKey", key == null ? "" : key);
      String extVersion = PluginActorAccess.trimToNull(decl.version());
      extMap.put("version", extVersion != null ? extVersion : (version == null ? "1.0.0" : version));
      String extTitle = PluginActorAccess.trimToNull(decl.title());
      extMap.put("title", extTitle != null ? extTitle : (key == null ? "" : key));
      String extDesc = PluginActorAccess.trimToNull(decl.description());
      if (extDesc != null) {
        extMap.put("description", extDesc);
      }
      String extAuth = PluginActorAccess.trimToNull(decl.requiredAuthority());
      if (extAuth != null) {
        extMap.put("requiredAuthority", extAuth);
      }
      extMap.put("descriptor", decl.descriptor());
      normalizedExtensions.add(extMap);
    }
    manifest.put("extensions", normalizedExtensions);

    Map<String, Object> uninstallPolicy = new LinkedHashMap<>();
    uninstallPolicy.put("defaultMode", uninstallMode.name());
    uninstallPolicy.put("allowPurgeAfterDays", PluginRegistryModels.DEFAULT_PURGE_AFTER_DAYS);
    uninstallPolicy.put("activeReferenceGuard", Boolean.TRUE);
    manifest.put("uninstallPolicy", uninstallPolicy);
    return manifest;
  }

  private static String buildChecksumsContent(final Map<String, String> fileChecksums) {
    StringBuilder sb = new StringBuilder();
    fileChecksums.forEach(
        (path, sha256) -> sb.append(sha256).append("  ").append(path).append('\n'));
    return sb.toString();
  }

  private static byte[] buildDeterministicZip(
      final byte[] manifestBytes,
      final @Nullable byte[] bundleBytes,
      final byte[] checksumsBytes) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zos = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
      writeDeterministicEntry(zos, PluginPackageVerifier.MANIFEST_ENTRY, manifestBytes);
      if (bundleBytes != null) {
        writeDeterministicEntry(zos, BUNDLE_TEMPLATES_ENTRY, bundleBytes);
      }
      writeDeterministicEntry(zos, PluginPackageVerifier.CHECKSUMS_ENTRY, checksumsBytes);
    } catch (IOException ex) {
      throw new PluginRegistryException(
          500,
          "PLUGIN_PACKAGE_BUILD_FAILED",
          "plugin.error.packageBuildFailed",
          "生成 .sppkg 插件归档文件失败",
          ex);
    }
    return out.toByteArray();
  }

  private static void writeDeterministicEntry(
      final ZipOutputStream zos, final String entryName, final byte[] content) throws IOException {
    ZipEntry entry = new ZipEntry(entryName);
    entry.setLastModifiedTime(DETERMINISTIC_ENTRY_TIME);
    zos.putNextEntry(entry);
    zos.write(content);
    zos.closeEntry();
  }

  private static PluginRegistryException toDomainException(final PluginValidationIssue error) {
    String code = error.code();
    int status =
        switch (code) {
          case "PLUGIN_EXTENSION_KEY_CONFLICT", "PLUGIN_ID_CONFLICT" -> 409;
          case "PLUGIN_PACKAGE_TOO_LARGE" -> 413;
          default -> 400;
        };
    String messageKey =
        switch (code) {
          case "PLUGIN_EXTENSION_KEY_CONFLICT" -> "plugin.error.extensionKeyConflict";
          case "PLUGIN_EXTENSION_KEY_RESERVED" -> "plugin.error.extensionKeyReserved";
          case "PLUGIN_LOWCODE_REMOTE_COMPONENT_FORBIDDEN" ->
              "plugin.error.lowcodeRemoteComponentForbidden";
          case "PLUGIN_PACKAGE_TOO_LARGE" -> "plugin.error.packageTooLarge";
          case "PLUGIN_ID_CONFLICT" -> "plugin.error.pluginAlreadyExists";
          case "PLUGIN_ID_INVALID", "PLUGIN_ID_RESERVED" -> "plugin.error.pluginIdInvalid";
          case "PLUGIN_VERSION_INVALID" -> "plugin.error.versionInvalid";
          case "PLUGIN_NAME_INVALID" -> "plugin.error.nameInvalid";
          case "PLUGIN_REQUEST_REQUIRED" -> "plugin.error.requestRequired";
          default -> "plugin.error.packageValidationFailed";
        };
    return new PluginRegistryException(status, code, messageKey, error.message());
  }

  private static Map<String, String> sortedLocalizationMap(
      final @Nullable Map<String, String> source) {
    if (source == null || source.isEmpty()) {
      return Map.of();
    }
    Map<String, String> sorted = new TreeMap<>();
    source.forEach(
        (locale, value) -> {
          String k = PluginActorAccess.trimToNull(locale);
          String v = PluginActorAccess.trimToNull(value);
          if (k != null && v != null) {
            sorted.put(k, v);
          }
        });
    return sorted;
  }

  private static boolean hasEnglishTranslation(final @Nullable Map<String, String> loc) {
    if (loc == null || loc.isEmpty()) {
      return false;
    }
    for (Map.Entry<String, String> entry : loc.entrySet()) {
      String key = PluginActorAccess.trimToNull(entry.getKey());
      String val = PluginActorAccess.trimToNull(entry.getValue());
      if (key != null
          && val != null
          && (key.equalsIgnoreCase("en-US") || key.equalsIgnoreCase("en"))) {
        return true;
      }
    }
    return false;
  }

  private static @Nullable String asTrimmedString(final @Nullable Object value) {
    return value instanceof String text ? PluginActorAccess.trimToNull(text) : null;
  }

  private static @Nullable Integer asStrictInteger(final @Nullable Object value) {
    if (value instanceof Integer i) {
      return i;
    }
    if (value instanceof Long l && l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
      return l.intValue();
    }
    if (value instanceof Short s) {
      return s.intValue();
    }
    return null;
  }

  private static @Nullable String firstNonNull(
      final @Nullable String first, final @Nullable String second) {
    return first != null ? first : second;
  }
}
