package org.simplepoint.plugin.registry.api.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.api.schema.ReferenceLabel;
import org.simplepoint.api.schema.ReferenceLabelField;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.enums.ButtonType;
import org.simplepoint.core.enums.ButtonVariantTypes;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.registry.api.constants.PluginDictionaryCodes;
import org.springframework.core.annotation.Order;

/**
 * Versioned, transportable DTO contracts and lifecycle enumerations for the SimplePoint Extension
 * &amp; Plugin Platform (SEPP) control plane.
 */
public final class PluginRegistryModels {

  /** Canonical plugin manifest schema version defined by SEPP. */
  public static final String SCHEMA_VERSION = "sepp/v1";

  /** Maximum allowed size of an uploaded {@code .sppkg} archive (32 MiB). */
  public static final long MAX_PACKAGE_BYTES = 32L * 1024L * 1024L;

  /** Maximum allowed number of ZIP entries inside a {@code .sppkg} archive. */
  public static final int MAX_PACKAGE_ENTRIES = 2000;

  /** Maximum total uncompressed payload size guarded against zip-bomb attacks (128 MiB). */
  public static final long MAX_UNCOMPRESSED_BYTES = 128L * 1024L * 1024L;

  /** Default cooling-off retention window before physical purge is permitted. */
  public static final int DEFAULT_PURGE_AFTER_DAYS = 30;

  /** Default Module Federation protocol version for dynamic frontend remotes. */
  public static final String DEFAULT_MF_VERSION = "2.0";

  private PluginRegistryModels() {}

  private static <T> List<T> immutableList(final List<T> source) {
    return source == null ? List.of() : List.copyOf(source);
  }

  private static Map<String, Object> immutableNullableValueMap(
      final Map<String, Object> source) {
    if (source == null || source.isEmpty()) {
      return Map.of();
    }
    Map<String, Object> copy = new LinkedHashMap<>();
    source.forEach(
        (key, value) -> {
          if (key != null) {
            copy.put(key, value);
          }
        });
    return Collections.unmodifiableMap(copy);
  }

  private static @Nullable Map<String, String> immutableNullableStringMap(
      final @Nullable Map<String, String> source) {
    if (source == null) {
      return null;
    }
    if (source.isEmpty()) {
      return Map.of();
    }
    Map<String, String> copy = new LinkedHashMap<>();
    source.forEach(
        (key, value) -> {
          if (key != null && value != null) {
            copy.put(key, value);
          }
        });
    return Collections.unmodifiableMap(copy);
  }

  /** Three-tier runtime execution classification of a SimplePoint plugin. */
  public enum PluginTier {
    /** Official or high-consistency native {@code @PlatformModule} composable plugin. */
    NATIVE_COMPOSABLE,
    /** Out-of-process hot-pluggable remote extension service following SEP v1. */
    REMOTE_SERVICE,
    /** Declarative zero-code low-code extension pack authored by consultants or tenants. */
    LOWCODE_PACK
  }

  /** Platform-level lifecycle status controlling plugin supply and governance. */
  public enum PlatformPluginStatus {
    /** Package archive has been received and awaits manifest/checksum verification. */
    UPLOADED,
    /** Package archive passed manifest, checksum, and safety checks. */
    VERIFIED,
    /** Installed on the platform but not yet exposed to tenants. */
    INSTALLED,
    /** Active on the platform and available for tenant installation. */
    ENABLED,
    /** Suspended on the platform; blocks new activations and disables extension discovery. */
    DISABLED,
    /** Soft-uninstalled on the platform while retaining historical snapshots and archives. */
    UNINSTALLED,
    /** Physically purged after the configured cooling-off window. */
    PURGED
  }

  /** Tenant-level activation status within a single workspace. */
  public enum TenantActivationStatus {
    /** Installed and actively exposing extensions in this tenant workspace. */
    ACTIVE,
    /** Temporarily suspended for this tenant while preserving read-only history. */
    SUSPENDED,
    /** Soft-uninstalled for this tenant with permissions revoked and read-only degradation. */
    UNINSTALLED
  }

  /** Platform-wide standardized extension point categories defined in SEPP. */
  public enum ExtensionType {
    /** Custom form designer and runtime field component. */
    FORM_COMPONENT,
    /** Synchronous guard or asynchronous post-transition form lifecycle hook. */
    FORM_LIFECYCLE_HOOK,
    /** Enterprise portal widget card contribution. */
    PORTAL_WIDGET,
    /** Standardized analytics cockpit metric data source. */
    ANALYTICS_DATASOURCE,
    /** Custom analytics cockpit visualization widget. */
    ANALYTICS_WIDGET,
    /** Multi-channel infrastructure provider SPI (OCR, verification, SMS, etc.). */
    PROVIDER_CHANNEL,
    /** Durable Outbox event or managed scheduled task contribution. */
    EVENT_SCHEDULE,
    /** RBAC-enforced AI / MCP tool declaration. */
    MCP_TOOL
  }

  /** Uninstall behavior policy when references exist. */
  public enum UninstallPolicyMode {
    /** Archive business data and degrade historical records to read-only fallback summaries. */
    ARCHIVE_AND_DEGRADE,
    /** Strictly block uninstall whenever any active or warning reference remains. */
    STRICT_BLOCK
  }

  /**
   * Standard declaration of one extension point contributed by a plugin manifest.
   *
   * @param extensionType standardized extension category
   * @param extensionKey globally unique namespaced extension key (e.g. {@code field.invoice@1})
   * @param version extension contract version
   * @param title human-readable extension title
   * @param description human-readable extension description
   * @param requiredAuthority optional platform authority required to invoke or view this extension
   * @param remoteComponent optional Module Federation coordinate (e.g. {@code mf://invoice/Widget})
   * @param descriptor arbitrary JSON-serializable extension metadata and fallback specs
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record ExtensionDeclaration(
      ExtensionType extensionType,
      String extensionKey,
      String version,
      String title,
      String description,
      String requiredAuthority,
      String remoteComponent,
      Map<String, Object> descriptor) {

    /** Normalizes nullable descriptor maps to an unmodifiable copy. */
    public ExtensionDeclaration {
      descriptor = immutableNullableValueMap(descriptor);
    }
  }

  /**
   * Canonical {@code sepp/v1} plugin manifest specification shared by Tier 1, Tier 2, and Tier 3
   * plugins.
   *
   * @param schemaVersion manifest schema version, defaulting to {@code sepp/v1}
   * @param pluginId globally unique reverse-DNS plugin identifier
   * @param version semantic version of this plugin release
   * @param tier runtime execution tier
   * @param name default display name
   * @param nameLocalization optional multi-locale display name map
   * @param summary default one-sentence business summary
   * @param summaryLocalization optional multi-locale summary map
   * @param vendor publisher or vendor display name
   * @param icon icon name or sanitized asset path
   * @param minPlatformVersion minimum compatible SimplePoint platform version
   * @param requiredModules logical module IDs required by this plugin
   * @param scopes supported authorization scopes (e.g. {@code PLATFORM}, {@code TENANT})
   * @param moduleId logical {@code @PlatformModule} ID for Tier 1 plugins
   * @param httpNamespace mounted HTTP namespace prefix
   * @param remoteEndpoint HTTPS base endpoint for Tier 2 remote extension services
   * @param frontendRemoteName Module Federation remote name
   * @param frontendRemoteEntry Module Federation manifest entry path or URL
   * @param frontendRemoteVersion Module Federation cache-busting release version
   * @param extensions declared platform extension points
   * @param uninstallPolicyMode uninstall degradation policy mode
   * @param allowPurgeAfterDays retention cooling-off days prior to physical purge
   * @param activeReferenceGuard whether active reference guards are enforced before uninstall
   * @param frontendMfVersion optional Module Federation protocol version (default {@code 2.0})
   * @param frontendRemoteIntegrity optional SRI integrity digest for the frontend remote entry
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record PluginManifestSpec(
      String schemaVersion,
      String pluginId,
      String version,
      PluginTier tier,
      String name,
      @Nullable LocalizedText nameLocalization,
      @Nullable String summary,
      @Nullable LocalizedText summaryLocalization,
      @Nullable String vendor,
      @Nullable String icon,
      @Nullable String minPlatformVersion,
      List<String> requiredModules,
      List<String> scopes,
      @Nullable String moduleId,
      @Nullable String httpNamespace,
      @Nullable String remoteEndpoint,
      @Nullable String frontendRemoteName,
      @Nullable String frontendRemoteEntry,
      @Nullable String frontendRemoteVersion,
      List<ExtensionDeclaration> extensions,
      UninstallPolicyMode uninstallPolicyMode,
      Integer allowPurgeAfterDays,
      Boolean activeReferenceGuard,
      @Nullable String frontendMfVersion,
      @Nullable String frontendRemoteIntegrity) {

    /** Normalizes optional manifest defaults and defensively copies collections. */
    public PluginManifestSpec {
      schemaVersion =
          schemaVersion == null || schemaVersion.isBlank()
              ? SCHEMA_VERSION
              : schemaVersion.trim();
      requiredModules = immutableList(requiredModules);
      scopes = scopes == null || scopes.isEmpty() ? List.of("TENANT") : List.copyOf(scopes);
      extensions = immutableList(extensions);
      uninstallPolicyMode =
          uninstallPolicyMode == null
              ? UninstallPolicyMode.ARCHIVE_AND_DEGRADE
              : uninstallPolicyMode;
      allowPurgeAfterDays =
          allowPurgeAfterDays == null || allowPurgeAfterDays < 0
              ? DEFAULT_PURGE_AFTER_DAYS
              : allowPurgeAfterDays;
      activeReferenceGuard = activeReferenceGuard == null ? Boolean.TRUE : activeReferenceGuard;
    }

    /**
     * Backward-compatible 23-argument constructor for callers that omit {@code frontendMfVersion}
     * and {@code frontendRemoteIntegrity}.
     */
    public PluginManifestSpec(
        final String schemaVersion,
        final String pluginId,
        final String version,
        final PluginTier tier,
        final String name,
        final @Nullable LocalizedText nameLocalization,
        final @Nullable String summary,
        final @Nullable LocalizedText summaryLocalization,
        final @Nullable String vendor,
        final @Nullable String icon,
        final @Nullable String minPlatformVersion,
        final List<String> requiredModules,
        final List<String> scopes,
        final @Nullable String moduleId,
        final @Nullable String httpNamespace,
        final @Nullable String remoteEndpoint,
        final @Nullable String frontendRemoteName,
        final @Nullable String frontendRemoteEntry,
        final @Nullable String frontendRemoteVersion,
        final List<ExtensionDeclaration> extensions,
        final UninstallPolicyMode uninstallPolicyMode,
        final Integer allowPurgeAfterDays,
        final Boolean activeReferenceGuard) {
      this(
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
          uninstallPolicyMode,
          allowPurgeAfterDays,
          activeReferenceGuard,
          null,
          null);
    }
  }

  /**
   * Runtime and catalog projection of a registered extension point.
   *
   * @param id extension index record ID
   * @param pluginId owning plugin identifier
   * @param pluginName owning plugin display name
   * @param pluginVersion owning plugin version
   * @param pluginTier owning plugin runtime tier
   * @param extensionType standardized extension category
   * @param extensionKey globally unique extension key
   * @param version extension contract version
   * @param title extension title
   * @param description extension description
   * @param requiredAuthority optional required authority
   * @param remoteComponent optional Module Federation remote coordinate
   * @param descriptor JSON-compatible descriptor map
   * @param enabled whether this extension is currently enabled in the index
   */
  public record PluginExtensionView(
      String id,
      String pluginId,
      String pluginName,
      String pluginVersion,
      PluginTier pluginTier,
      ExtensionType extensionType,
      String extensionKey,
      String version,
      String title,
      String description,
      String requiredAuthority,
      String remoteComponent,
      Map<String, Object> descriptor,
      boolean enabled) {

    /** Defensively copies the extension descriptor map. */
    public PluginExtensionView {
      descriptor = immutableNullableValueMap(descriptor);
    }
  }

  /**
   * Immutable release version projection stored for a plugin.
   *
   * @param id version record identifier
   * @param pluginId owning plugin identifier
   * @param version semantic version
   * @param schemaVersion manifest schema version
   * @param packageFilename uploaded archive filename if installed from {@code .sppkg}
   * @param packageSha256 SHA-256 hex digest of the archive
   * @param packageSizeBytes archive byte length
   * @param checksumVerified whether {@code CHECKSUMS.sha256} verification succeeded
   * @param active whether this version is the current active release
   * @param manifest parsed manifest specification
   * @param bundleJson optional Tier 3 declarative bundle payload
   * @param createdAt version registration timestamp
   * @param createdBy operator identifier
   */
  public record PluginVersionView(
      String id,
      String pluginId,
      String version,
      String schemaVersion,
      String packageFilename,
      String packageSha256,
      Long packageSizeBytes,
      boolean checksumVerified,
      boolean active,
      PluginManifestSpec manifest,
      String bundleJson,
      Instant createdAt,
      String createdBy) {}

  /**
   * Server-derived UI and API capabilities for the active actor across platform and tenant plugin
   * governance surfaces.
   *
   * @param canViewPlatform whether the actor may view the platform plugin catalog
   * @param canManagePlatform whether the actor may upload, register, upgrade, enable, disable, or
   *     uninstall platform plugins
   * @param canViewAudits whether the actor may view platform plugin lifecycle audit trails
   * @param canViewTenant whether the actor may view the tenant plugin marketplace
   * @param canManageTenant whether the actor may install, suspend, resume, uninstall, or author
   *     tenant plugins
   * @param scopeType active authorization scope type ({@code SYSTEM}, {@code PLATFORM}, {@code
   *     TENANT}, or {@code PERSONAL})
   */
  public record PluginCapabilitiesView(
      boolean canViewPlatform,
      boolean canManagePlatform,
      boolean canViewAudits,
      boolean canViewTenant,
      boolean canManageTenant,
      String scopeType) {}

  /**
   * Platform-level administrative projection of a registered plugin and its governance state.
   *
   * @param id catalog record identifier
   * @param pluginId globally unique plugin identifier
   * @param tier runtime execution tier
   * @param name display name
   * @param nameLocalization localized display name
   * @param summary business summary
   * @param summaryLocalization localized summary
   * @param vendor publisher name
   * @param icon icon identifier
   * @param currentVersion active release version
   * @param platformStatus current platform lifecycle status
   * @param scopeOwnerTenantId owning tenant ID when private to a tenant, or {@code null}
   * @param builtIn whether discovered from a built-in native contributor
   * @param moduleId logical module ID for Tier 1 plugins
   * @param httpNamespace mounted HTTP namespace
   * @param remoteEndpoint remote HTTPS endpoint for Tier 2 plugins
   * @param frontendRemoteName Module Federation remote name
   * @param frontendRemoteEntry Module Federation entry manifest path
   * @param frontendRemoteVersion Module Federation release version
   * @param requiredModules required platform modules
   * @param scopes allowed authorization scopes
   * @param uninstallPolicyMode configured uninstall policy mode
   * @param allowPurgeAfterDays cooling-off purge window in days
   * @param activeReferenceGuard whether active reference checks run prior to uninstall
   * @param activeTenantCount number of tenants currently holding an {@code ACTIVE} activation
   * @param extensions indexed extension points of the active version
   * @param versions historical and active release versions
   * @param createdAt creation timestamp
   * @param updatedAt last update timestamp
   * @param createdBy creator operator ID
   * @param updatedBy last updater operator ID
   */
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "upload",
        title = "i18n:plugins.platform.action.upload",
        authority = "plugins.platform.manage",
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID),
    @ButtonDeclaration(
        key = "registerRemote",
        title = "i18n:plugins.platform.action.registerRemote",
        authority = "plugins.platform.manage",
        icon = Icons.PLUS_CIRCLE,
        sort = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "registerLowCode",
        title = "i18n:plugins.platform.action.registerLowCode",
        authority = "plugins.platform.manage",
        icon = Icons.PLUS_CIRCLE,
        sort = 2,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "syncBuiltIn",
        title = "i18n:plugins.platform.action.syncBuiltIn",
        authority = "plugins.platform.manage",
        icon = "SyncOutlined",
        sort = 3,
        type = ButtonType.DEFAULT)
  })
  @TableQuery(
      value = {
        @QueryField("pluginId"),
        @QueryField("name"),
        @QueryField("tier"),
        @QueryField("vendor"),
        @QueryField("currentVersion"),
        @QueryField("platformStatus"),
        @QueryField("builtIn"),
        @QueryField("activeTenantCount"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record PluginCatalogView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              title = "i18n:plugins.catalog.pluginId",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String pluginId,
      @Order(2)
          @DictionaryField(PluginDictionaryCodes.TIER)
          @Schema(
              title = "i18n:plugins.catalog.tier",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          PluginTier tier,
      @Order(3)
          @Schema(
              title = "i18n:plugins.catalog.name",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(4)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          LocalizedText nameLocalization,
      @Order(5)
          @Schema(
              title = "i18n:plugins.catalog.summary",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String summary,
      @Order(6)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          LocalizedText summaryLocalization,
      @Order(7)
          @Schema(
              title = "i18n:plugins.catalog.vendor",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String vendor,
      @Order(8)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String icon,
      @Order(9)
          @Schema(
              title = "i18n:plugins.catalog.currentVersion",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String currentVersion,
      @Order(10)
          @DictionaryField(PluginDictionaryCodes.PLATFORM_STATUS)
          @Schema(
              title = "i18n:plugins.catalog.platformStatus",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          PlatformPluginStatus platformStatus,
      @Order(11)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String scopeOwnerTenantId,
      @Order(12)
          @Schema(
              title = "i18n:plugins.catalog.builtIn",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean builtIn,
      @Order(13)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String moduleId,
      @Order(14)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String httpNamespace,
      @Order(15)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String remoteEndpoint,
      @Order(16)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String frontendRemoteName,
      @Order(17)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String frontendRemoteEntry,
      @Order(18)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String frontendRemoteVersion,
      @Order(19)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<String> requiredModules,
      @Order(20)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<String> scopes,
      @Order(21)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          UninstallPolicyMode uninstallPolicyMode,
      @Order(22)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          int allowPurgeAfterDays,
      @Order(23)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean activeReferenceGuard,
      @Order(24)
          @Schema(
              title = "i18n:plugins.catalog.activeTenantCount",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          long activeTenantCount,
      @Order(25)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<PluginExtensionView> extensions,
      @Order(26)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<PluginVersionView> versions,
      @Order(27)
          @Schema(
              title = "i18n:plugins.catalog.createdAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant createdAt,
      @Order(28)
          @Schema(
              title = "i18n:plugins.catalog.updatedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant updatedAt,
      @Order(29)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String createdBy,
      @Order(30)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String updatedBy) {

    /** Defensively copies nested lists. */
    public PluginCatalogView {
      requiredModules = immutableList(requiredModules);
      scopes = immutableList(scopes);
      extensions = immutableList(extensions);
      versions = immutableList(versions);
    }
  }

  /**
   * Tenant workspace marketplace and activation view for one plugin.
   *
   * @param pluginId globally unique plugin identifier
   * @param tier runtime execution tier
   * @param name display name
   * @param nameLocalization localized display name
   * @param summary business summary
   * @param summaryLocalization localized summary
   * @param vendor publisher name
   * @param icon icon identifier
   * @param availableVersion latest platform version available to install
   * @param installedVersion version currently installed for the tenant, if any
   * @param platformStatus underlying platform status
   * @param activationStatus tenant activation status ({@code null} when not yet installed)
   * @param availableForInstall whether the tenant can install or reinstall this plugin now
   * @param tenantOwned whether this is a tenant-authored private Tier 3 low-code pack
   * @param moduleId logical module ID
   * @param httpNamespace mounted HTTP namespace
   * @param frontendRemoteName Module Federation remote name
   * @param frontendRemoteEntry Module Federation manifest entry
   * @param frontendRemoteVersion Module Federation version
   * @param uninstallPolicyMode configured uninstall policy mode
   * @param activeReferenceGuard whether preflight guards inspect active references
   * @param configJson tenant-specific JSON configuration snapshot
   * @param extensions declared extensions contributed by this plugin
   * @param activatedAt timestamp when last activated
   * @param suspendedAt timestamp when suspended
   * @param uninstalledAt timestamp when soft-uninstalled
   * @param updatedBy operator who performed the latest tenant lifecycle change
   */
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "registerTenantLowCode",
        title = "i18n:plugins.tenant.action.registerLowCode",
        authority = "plugins.tenant.manage",
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID)
  })
  @TableQuery(
      value = {
        @QueryField("pluginId"),
        @QueryField("name"),
        @QueryField("tier"),
        @QueryField("vendor"),
        @QueryField("availableVersion"),
        @QueryField("installedVersion"),
        @QueryField("platformStatus"),
        @QueryField("activationStatus"),
        @QueryField("availableForInstall"),
        @QueryField("tenantOwned"),
        @QueryField("activatedAt"),
        @QueryField("suspendedAt"),
        @QueryField("uninstalledAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record TenantPluginView(
      @Order(0)
          @Schema(
              title = "i18n:plugins.tenant.pluginId",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String pluginId,
      @Order(1)
          @DictionaryField(PluginDictionaryCodes.TIER)
          @Schema(
              title = "i18n:plugins.tenant.tier",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          PluginTier tier,
      @Order(2)
          @Schema(
              title = "i18n:plugins.tenant.name",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(3)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          LocalizedText nameLocalization,
      @Order(4)
          @Schema(
              title = "i18n:plugins.tenant.summary",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String summary,
      @Order(5)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          LocalizedText summaryLocalization,
      @Order(6)
          @Schema(
              title = "i18n:plugins.tenant.vendor",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String vendor,
      @Order(7)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String icon,
      @Order(8)
          @Schema(
              title = "i18n:plugins.tenant.availableVersion",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String availableVersion,
      @Order(9)
          @Schema(
              title = "i18n:plugins.tenant.installedVersion",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String installedVersion,
      @Order(10)
          @DictionaryField(PluginDictionaryCodes.PLATFORM_STATUS)
          @Schema(
              title = "i18n:plugins.tenant.platformStatus",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          PlatformPluginStatus platformStatus,
      @Order(11)
          @DictionaryField(PluginDictionaryCodes.TENANT_STATUS)
          @Schema(
              title = "i18n:plugins.tenant.activationStatus",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          TenantActivationStatus activationStatus,
      @Order(12)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean availableForInstall,
      @Order(13)
          @Schema(
              title = "i18n:plugins.tenant.tenantOwned",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean tenantOwned,
      @Order(14)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String moduleId,
      @Order(15)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String httpNamespace,
      @Order(16)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String frontendRemoteName,
      @Order(17)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String frontendRemoteEntry,
      @Order(18)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String frontendRemoteVersion,
      @Order(19)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          UninstallPolicyMode uninstallPolicyMode,
      @Order(20)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean activeReferenceGuard,
      @Order(21)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String configJson,
      @Order(22)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<PluginExtensionView> extensions,
      @Order(23)
          @Schema(
              title = "i18n:plugins.tenant.activatedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant activatedAt,
      @Order(24)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant suspendedAt,
      @Order(25)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant uninstalledAt,
      @Order(26)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String updatedBy,
      @Order(27)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          @Nullable String resourceCode) {

    /** Defensively copies declared extensions. */
    public TenantPluginView {
      extensions = immutableList(extensions);
    }

    /** Backward-compatible constructor without tenant RBAC resource code. */
    public TenantPluginView(
        String pluginId,
        PluginTier tier,
        String name,
        LocalizedText nameLocalization,
        String summary,
        LocalizedText summaryLocalization,
        String vendor,
        String icon,
        String availableVersion,
        String installedVersion,
        PlatformPluginStatus platformStatus,
        TenantActivationStatus activationStatus,
        boolean availableForInstall,
        boolean tenantOwned,
        String moduleId,
        String httpNamespace,
        String frontendRemoteName,
        String frontendRemoteEntry,
        String frontendRemoteVersion,
        UninstallPolicyMode uninstallPolicyMode,
        boolean activeReferenceGuard,
        String configJson,
        List<PluginExtensionView> extensions,
        Instant activatedAt,
        Instant suspendedAt,
        Instant uninstalledAt,
        String updatedBy) {
      this(
          pluginId,
          tier,
          name,
          nameLocalization,
          summary,
          summaryLocalization,
          vendor,
          icon,
          availableVersion,
          installedVersion,
          platformStatus,
          activationStatus,
          availableForInstall,
          tenantOwned,
          moduleId,
          httpNamespace,
          frontendRemoteName,
          frontendRemoteEntry,
          frontendRemoteVersion,
          uninstallPolicyMode,
          activeReferenceGuard,
          configJson,
          extensions,
          activatedAt,
          suspendedAt,
          uninstalledAt,
          updatedBy,
          null);
    }
  }

  /**
   * Single preflight impact finding reported prior to uninstalling a plugin.
   *
   * @param severity severity level ({@code BLOCK}, {@code WARN}, or {@code INFO})
   * @param targetType impacted resource category (e.g. {@code INVOICE_ALLOCATION}, {@code FORM})
   * @param targetId impacted entity or reference identifier
   * @param targetName human-readable name of the impacted target
   * @param message human-readable impact description
   */
  public record PluginPreflightItem(
      String severity,
      String targetType,
      String targetId,
      String targetName,
      String message) {

    /** Severity that strictly blocks uninstall until resolved. */
    public static final String SEVERITY_BLOCK = "BLOCK";

    /** Severity warning the operator of degraded or affected references. */
    public static final String SEVERITY_WARN = "WARN";

    /** Informational advisory about archival or graceful degradation behavior. */
    public static final String SEVERITY_INFO = "INFO";

    /** Normalizes severity to uppercase {@code BLOCK}, {@code WARN}, or {@code INFO}. */
    public PluginPreflightItem {
      String normalized = severity == null ? SEVERITY_INFO : severity.trim().toUpperCase(Locale.ROOT);
      if (!SEVERITY_BLOCK.equals(normalized)
          && !SEVERITY_WARN.equals(normalized)
          && !SEVERITY_INFO.equals(normalized)) {
        normalized = SEVERITY_WARN;
      }
      severity = normalized;
    }

    /** Creates a blocking preflight finding. */
    public static PluginPreflightItem blocker(
        final String targetType,
        final String targetId,
        final String targetName,
        final String message) {
      return new PluginPreflightItem(SEVERITY_BLOCK, targetType, targetId, targetName, message);
    }

    /** Creates a warning preflight finding. */
    public static PluginPreflightItem warning(
        final String targetType,
        final String targetId,
        final String targetName,
        final String message) {
      return new PluginPreflightItem(SEVERITY_WARN, targetType, targetId, targetName, message);
    }

    /** Creates an informational preflight finding. */
    public static PluginPreflightItem info(
        final String targetType,
        final String targetId,
        final String targetName,
        final String message) {
      return new PluginPreflightItem(SEVERITY_INFO, targetType, targetId, targetName, message);
    }

    /** Returns whether this finding blocks uninstall execution. */
    public boolean isBlocker() {
      return SEVERITY_BLOCK.equals(severity);
    }
  }

  /**
   * Aggregated preflight impact assessment produced before uninstalling a plugin.
   *
   * @param canUninstall whether uninstall is permitted to proceed
   * @param hasBlockers whether at least one {@code BLOCK} item was reported
   * @param items ordered list of impact findings
   */
  public record PluginPreflightResult(
      boolean canUninstall, boolean hasBlockers, List<PluginPreflightItem> items) {

    /** Defensively copies the preflight item list. */
    public PluginPreflightResult {
      items = immutableList(items);
    }
  }

  /**
   * Immutable audit record capturing a platform or tenant plugin lifecycle operation.
   *
   * @param id audit record ID
   * @param pluginId target plugin identifier
   * @param scopeType operation scope ({@code PLATFORM} or {@code TENANT})
   * @param tenantId target tenant ID for tenant-scoped actions, or {@code null}
   * @param action lifecycle action identifier
   * @param version plugin version involved in the action
   * @param previousStatus lifecycle status prior to the action
   * @param targetStatus lifecycle status after the action
   * @param reason optional operator-provided reason
   * @param preflightSnapshotJson serialized preflight impact snapshot when applicable
   * @param operatorId operator user ID
   * @param operatorName operator display name
   * @param createdAt audit timestamp
   */
  @TableQuery(
      value = {
        @QueryField("pluginId"),
        @QueryField("scopeType"),
        @QueryField("tenantId"),
        @QueryField("action"),
        @QueryField("version"),
        @QueryField("previousStatus"),
        @QueryField("targetStatus"),
        @QueryField("operatorId"),
        @QueryField("operatorName"),
        @QueryField("createdAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record PluginLifecycleAuditView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              title = "i18n:plugins.audits.pluginId",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String pluginId,
      @Order(2)
          @DictionaryField(PluginDictionaryCodes.AUDIT_SCOPE_TYPE)
          @Schema(
              title = "i18n:plugins.audits.scopeType",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String scopeType,
      @Order(3)
          @ReferenceLabelField
          @Schema(
              title = "i18n:plugins.audits.tenantId",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String tenantId,
      @Order(4)
          @DictionaryField(PluginDictionaryCodes.AUDIT_ACTION)
          @Schema(
              title = "i18n:plugins.audits.action",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String action,
      @Order(5)
          @Schema(
              title = "i18n:plugins.audits.version",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String version,
      @Order(6)
          @Schema(
              title = "i18n:plugins.audits.previousStatus",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String previousStatus,
      @Order(7)
          @Schema(
              title = "i18n:plugins.audits.targetStatus",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String targetStatus,
      @Order(8)
          @Schema(
              title = "i18n:plugins.audits.reason",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String reason,
      @Order(9)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String preflightSnapshotJson,
      @Order(10)
          @ReferenceLabelField
          @Schema(
              title = "i18n:plugins.audits.operatorId",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String operatorId,
      @Order(11)
          @Schema(
              title = "i18n:plugins.audits.operatorName",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String operatorName,
      @Order(12)
          @Schema(
              title = "i18n:plugins.audits.createdAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant createdAt,
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY)
          @JsonProperty("$displayLabels")
          @JsonInclude(JsonInclude.Include.NON_EMPTY)
          Map<String, ReferenceLabel> displayLabels) {

    /** Defensively copies display labels. */
    public PluginLifecycleAuditView {
      displayLabels =
          displayLabels == null || displayLabels.isEmpty() ? null : Map.copyOf(displayLabels);
    }

    /** Backward-compatible constructor omitting {@code displayLabels}. */
    public PluginLifecycleAuditView(
        final String id,
        final String pluginId,
        final String scopeType,
        final String tenantId,
        final String action,
        final String version,
        final String previousStatus,
        final String targetStatus,
        final String reason,
        final String preflightSnapshotJson,
        final String operatorId,
        final String operatorName,
        final Instant createdAt) {
      this(
          id,
          pluginId,
          scopeType,
          tenantId,
          action,
          version,
          previousStatus,
          targetStatus,
          reason,
          preflightSnapshotJson,
          operatorId,
          operatorName,
          createdAt,
          null);
    }
  }

  /**
   * Request payload for hot-registering a Tier 2 out-of-process remote extension service.
   *
   * @param pluginId globally unique plugin identifier
   * @param version semantic release version
   * @param name display name
   * @param nameLocalization optional localized display name
   * @param summary business summary
   * @param summaryLocalization optional localized summary
   * @param vendor publisher or ISV name
   * @param icon optional icon name
   * @param remoteEndpoint remote plugin HTTPS endpoint (subject to SSRF protection)
   * @param httpNamespace optional logical HTTP namespace
   * @param frontendRemoteName optional Module Federation remote name
   * @param frontendRemoteEntry optional Module Federation entry URL/path
   * @param frontendRemoteVersion optional Module Federation release version
   * @param minPlatformVersion optional minimum platform version
   * @param requiredModules optional required platform modules
   * @param scopes allowed scopes (defaults to {@code TENANT})
   * @param extensions declared platform extension points
   * @param uninstallPolicyMode optional uninstall policy mode
   * @param allowPurgeAfterDays optional purge cooling-off days
   * @param activeReferenceGuard optional active reference guard flag
   * @param autoEnable whether to immediately transition to {@code ENABLED}
   * @param frontendMfVersion optional Module Federation protocol version (defaults to {@code 2.0})
   * @param frontendRemoteIntegrity optional SRI hash for the frontend remote entry (e.g. {@code
   *     sha384-...})
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record RegisterRemotePluginRequest(
      String pluginId,
      String version,
      String name,
      @Nullable LocalizedText nameLocalization,
      @Nullable String summary,
      @Nullable LocalizedText summaryLocalization,
      @Nullable String vendor,
      @Nullable String icon,
      String remoteEndpoint,
      @Nullable String httpNamespace,
      @Nullable String frontendRemoteName,
      @Nullable String frontendRemoteEntry,
      @Nullable String frontendRemoteVersion,
      @Nullable String minPlatformVersion,
      List<String> requiredModules,
      List<String> scopes,
      List<ExtensionDeclaration> extensions,
      @Nullable UninstallPolicyMode uninstallPolicyMode,
      @Nullable Integer allowPurgeAfterDays,
      @Nullable Boolean activeReferenceGuard,
      @Nullable Boolean autoEnable,
      @Nullable String frontendMfVersion,
      @Nullable String frontendRemoteIntegrity) {

    /** Defensively copies request lists and defaults {@code frontendMfVersion} to {@code 2.0}. */
    public RegisterRemotePluginRequest {
      requiredModules = immutableList(requiredModules);
      scopes = scopes == null || scopes.isEmpty() ? List.of("TENANT") : List.copyOf(scopes);
      extensions = immutableList(extensions);
      frontendMfVersion =
          frontendMfVersion == null || frontendMfVersion.isBlank()
              ? DEFAULT_MF_VERSION
              : frontendMfVersion.trim();
    }

    /**
     * Backward-compatible 21-argument constructor defaulting {@code frontendMfVersion} to {@code
     * 2.0} and {@code frontendRemoteIntegrity} to {@code null}.
     */
    public RegisterRemotePluginRequest(
        final String pluginId,
        final String version,
        final String name,
        final @Nullable LocalizedText nameLocalization,
        final @Nullable String summary,
        final @Nullable LocalizedText summaryLocalization,
        final @Nullable String vendor,
        final @Nullable String icon,
        final String remoteEndpoint,
        final @Nullable String httpNamespace,
        final @Nullable String frontendRemoteName,
        final @Nullable String frontendRemoteEntry,
        final @Nullable String frontendRemoteVersion,
        final @Nullable String minPlatformVersion,
        final List<String> requiredModules,
        final List<String> scopes,
        final List<ExtensionDeclaration> extensions,
        final @Nullable UninstallPolicyMode uninstallPolicyMode,
        final @Nullable Integer allowPurgeAfterDays,
        final @Nullable Boolean activeReferenceGuard,
        final @Nullable Boolean autoEnable) {
      this(
          pluginId,
          version,
          name,
          nameLocalization,
          summary,
          summaryLocalization,
          vendor,
          icon,
          remoteEndpoint,
          httpNamespace,
          frontendRemoteName,
          frontendRemoteEntry,
          frontendRemoteVersion,
          minPlatformVersion,
          requiredModules,
          scopes,
          extensions,
          uninstallPolicyMode,
          allowPurgeAfterDays,
          activeReferenceGuard,
          autoEnable,
          DEFAULT_MF_VERSION,
          null);
    }
  }

  /**
   * Request payload for registering a Tier 3 declarative low-code extension pack at either
   * platform or tenant scope.
   *
   * @param name display name
   * @param nameLocalization optional localized display name
   * @param pluginId globally unique plugin identifier
   * @param version semantic version
   * @param summary business summary
   * @param summaryLocalization optional localized summary
   * @param icon optional icon identifier
   * @param extensions declared extension points included in the pack
   * @param bundleJson declarative JSON bundle definition (validated JSON, never executable script)
   * @param autoEnable whether to immediately enable at platform scope
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record RegisterLowCodeExtensionRequest(
      String name,
      LocalizedText nameLocalization,
      String pluginId,
      String version,
      String summary,
      LocalizedText summaryLocalization,
      String icon,
      List<ExtensionDeclaration> extensions,
      String bundleJson,
      Boolean autoEnable) {

    /** Defensively copies the extension declaration list. */
    public RegisterLowCodeExtensionRequest {
      extensions = immutableList(extensions);
    }

    /**
     * Convenience constructor matching the minimal six-field low-code extension registration shape.
     *
     * @param name display name
     * @param pluginId globally unique plugin identifier
     * @param version semantic version
     * @param summary business summary
     * @param extensions declared extension points
     * @param bundleJson declarative JSON bundle definition
     */
    public RegisterLowCodeExtensionRequest(
        final String name,
        final String pluginId,
        final String version,
        final String summary,
        final List<ExtensionDeclaration> extensions,
        final String bundleJson) {
      this(name, null, pluginId, version, summary, null, null, extensions, bundleJson, Boolean.FALSE);
    }
  }

  /**
   * Request payload for rolling a registered plugin forward to a newer semantic version.
   *
   * @param version target semantic version (must not already exist)
   * @param summary optional updated summary
   * @param remoteEndpoint optional updated remote endpoint for Tier 2 plugins
   * @param frontendRemoteEntry optional updated Module Federation entry
   * @param frontendRemoteVersion optional updated Module Federation version
   * @param extensions optional updated extension declarations
   * @param bundleJson optional updated declarative bundle JSON
   * @param reason optional audit reason
   * @param frontendRemoteName optional updated Module Federation remote name
   * @param frontendMfVersion optional updated Module Federation protocol version
   * @param frontendRemoteIntegrity optional updated SRI integrity digest
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record UpgradePluginRequest(
      String version,
      @Nullable String summary,
      @Nullable String remoteEndpoint,
      @Nullable String frontendRemoteEntry,
      @Nullable String frontendRemoteVersion,
      @Nullable List<ExtensionDeclaration> extensions,
      @Nullable String bundleJson,
      @Nullable String reason,
      @Nullable String frontendRemoteName,
      @Nullable String frontendMfVersion,
      @Nullable String frontendRemoteIntegrity) {

    /** Defensively copies the extension list when provided. */
    public UpgradePluginRequest {
      extensions = extensions == null ? null : List.copyOf(extensions);
    }

    /** Backward-compatible 8-argument upgrade request constructor. */
    public UpgradePluginRequest(
        final String version,
        final @Nullable String summary,
        final @Nullable String remoteEndpoint,
        final @Nullable String frontendRemoteEntry,
        final @Nullable String frontendRemoteVersion,
        final @Nullable List<ExtensionDeclaration> extensions,
        final @Nullable String bundleJson,
        final @Nullable String reason) {
      this(
          version,
          summary,
          remoteEndpoint,
          frontendRemoteEntry,
          frontendRemoteVersion,
          extensions,
          bundleJson,
          reason,
          null,
          null,
          null);
    }
  }

  /**
   * Optional action request payload carrying an operator reason and/or tenant JSON configuration.
   *
   * @param reason optional audit reason
   * @param configJson optional tenant configuration JSON snapshot
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record TenantPluginActionRequest(String reason, String configJson) {}

  /**
   * Point-in-time health diagnostic result for a registered plugin.
   *
   * @param pluginId plugin identifier
   * @param tier plugin execution tier
   * @param platformStatus current platform status
   * @param healthy whether the health probe succeeded
   * @param endpoint probed endpoint URL (for Tier 2 remote plugins)
   * @param httpStatus HTTP status returned by the remote probe, if any
   * @param latencyMs probe round-trip latency in milliseconds
   * @param message human-readable health message
   * @param checkedAt UTC timestamp of the health probe
   */
  public record PluginHealthResult(
      String pluginId,
      PluginTier tier,
      PlatformPluginStatus platformStatus,
      boolean healthy,
      String endpoint,
      Integer httpStatus,
      long latencyMs,
      String message,
      Instant checkedAt) {}

  /**
   * Single Module Federation remote expose contributed by an active plugin extension point.
   *
   * @param extensionType standardized extension category name
   * @param extensionKey globally unique extension key
   * @param remoteComponent Module Federation component/module coordinate (e.g. {@code ./Widget} or
   *     {@code mf://remote/Widget})
   * @param routePath optional logical SPA route path exposed by this extension
   * @param title optional human-readable title
   * @param config optional extension descriptor/configuration map
   */
  public record PluginRemoteExposeView(
      String extensionType,
      String extensionKey,
      String remoteComponent,
      @Nullable String routePath,
      @Nullable String title,
      @Nullable Map<String, Object> config) {

    /** Defensively copies the optional configuration map. */
    public PluginRemoteExposeView {
      config = config == null ? null : immutableNullableValueMap(config);
    }
  }

  /**
   * Dynamic Module Federation remote manifest projection for an active plugin in a tenant
   * workspace.
   *
   * @param pluginId logical plugin identifier
   * @param pluginVersion active semantic release version
   * @param tier runtime execution tier name
   * @param remoteName validated Module Federation container identifier
   * @param entryUrl validated same-origin path or HTTPS manifest/remoteEntry URL
   * @param mfVersion Module Federation protocol version (default {@code 2.0})
   * @param integrity optional Subresource Integrity (SRI) hash
   * @param exposes active extension exposes mapped into this remote container
   */
  public record PluginRemoteManifestView(
      String pluginId,
      String pluginVersion,
      String tier,
      String remoteName,
      String entryUrl,
      String mfVersion,
      @Nullable String integrity,
      List<PluginRemoteExposeView> exposes) {

    /** Defensively copies the expose list and normalizes {@code mfVersion}. */
    public PluginRemoteManifestView {
      mfVersion =
          mfVersion == null || mfVersion.isBlank() ? DEFAULT_MF_VERSION : mfVersion.trim();
      exposes = immutableList(exposes);
    }
  }

  /**
   * Authoring payload for previewing or packaging a Tier 3 declarative low-code {@code .sppkg}
   * archive online.
   *
   * @param pluginId logical plugin identifier
   * @param version semantic release version
   * @param name default display name
   * @param nameLocalization optional locale-to-name translation map
   * @param description optional one-sentence plugin description
   * @param descriptionLocalization optional locale-to-description translation map
   * @param publisher optional vendor or publisher display name
   * @param icon optional icon identifier
   * @param minPlatformVersion optional minimum SimplePoint platform version
   * @param uninstallDefaultMode optional uninstall policy mode ({@code ARCHIVE_AND_DEGRADE} or
   *     {@code STRICT_BLOCK})
   * @param extensions declared extension points packaged in the archive
   * @param templatesBundle optional declarative template bundle written to {@code
   *     bundles/templates.json}
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record LowCodePackageBuildRequest(
      String pluginId,
      String version,
      String name,
      @Nullable Map<String, String> nameLocalization,
      @Nullable String description,
      @Nullable Map<String, String> descriptionLocalization,
      @Nullable String publisher,
      @Nullable String icon,
      @Nullable String minPlatformVersion,
      @Nullable String uninstallDefaultMode,
      List<ExtensionDeclaration> extensions,
      @Nullable Map<String, Object> templatesBundle) {

    /** Defensively copies request collections and localization maps. */
    public LowCodePackageBuildRequest {
      nameLocalization = immutableNullableStringMap(nameLocalization);
      descriptionLocalization = immutableNullableStringMap(descriptionLocalization);
      extensions = immutableList(extensions);
      templatesBundle = templatesBundle == null ? null : immutableNullableValueMap(templatesBundle);
    }
  }

  /**
   * Structured validation issue reported during real-time manifest preview and packaging.
   *
   * @param severity severity level ({@code ERROR} or {@code WARNING})
   * @param code stable machine-readable diagnostic code
   * @param field logical request field path (e.g. {@code extensions[0].extensionKey})
   * @param message human-readable diagnostic message
   */
  public record PluginValidationIssue(
      String severity, String code, String field, String message) {

    /** Blocking validation failure that prevents packaging. */
    public static final String SEVERITY_ERROR = "ERROR";

    /** Non-blocking recommendation surfaced to package authors. */
    public static final String SEVERITY_WARNING = "WARNING";

    /** Normalizes severity to {@code ERROR} or {@code WARNING}. */
    public PluginValidationIssue {
      String normalized =
          severity == null ? SEVERITY_ERROR : severity.trim().toUpperCase(Locale.ROOT);
      if (!SEVERITY_ERROR.equals(normalized) && !SEVERITY_WARNING.equals(normalized)) {
        normalized = SEVERITY_WARNING;
      }
      severity = normalized;
    }

    /** Creates a blocking validation error issue. */
    public static PluginValidationIssue error(
        final String code, final String field, final String message) {
      return new PluginValidationIssue(SEVERITY_ERROR, code, field, message);
    }

    /** Creates a non-blocking validation warning issue. */
    public static PluginValidationIssue warning(
        final String code, final String field, final String message) {
      return new PluginValidationIssue(SEVERITY_WARNING, code, field, message);
    }

    /** Returns whether this issue blocks package creation. */
    public boolean isError() {
      return SEVERITY_ERROR.equals(severity);
    }
  }

  /**
   * Real-time preview and validation outcome for a Tier 3 declarative low-code {@code .sppkg}
   * definition.
   *
   * @param valid whether zero {@code ERROR} issues exist and the package can be built
   * @param canonicalManifestJson deterministic canonical {@code plugin-manifest.json} content
   * @param templatesBundleJson optional deterministic {@code bundles/templates.json} content
   * @param fileChecksums ordered map of archive relative path to lowercase SHA-256 hex digest
   * @param issues ordered validation errors and warnings
   */
  public record LowCodeManifestPreviewResponse(
      boolean valid,
      String canonicalManifestJson,
      @Nullable String templatesBundleJson,
      Map<String, String> fileChecksums,
      List<PluginValidationIssue> issues) {

    /** Defensively copies checksum map and issue list while preserving insertion order. */
    public LowCodeManifestPreviewResponse {
      fileChecksums =
          fileChecksums == null
              ? Map.of()
              : Collections.unmodifiableMap(new LinkedHashMap<>(fileChecksums));
      issues = immutableList(issues);
    }
  }

  /**
   * Verified deterministic {@code .sppkg} archive output produced by the online packager.
   *
   * @param filename sanitized download filename ({@code <pluginId>-<version>.sppkg})
   * @param sha256 whole-archive lowercase SHA-256 hex digest
   * @param content raw ZIP archive bytes verified by {@code PluginPackageVerifier}
   * @param canonicalManifestJson canonical {@code plugin-manifest.json} content embedded in the zip
   */
  public record BuiltPluginPackage(
      String filename, String sha256, byte[] content, String canonicalManifestJson) {

    /** Defensively copies the archive byte array. */
    public BuiltPluginPackage {
      content = content == null ? new byte[0] : content.clone();
    }
  }
}
