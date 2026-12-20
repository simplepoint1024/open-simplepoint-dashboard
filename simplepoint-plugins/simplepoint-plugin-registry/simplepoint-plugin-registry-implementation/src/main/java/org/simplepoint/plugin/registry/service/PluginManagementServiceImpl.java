package org.simplepoint.plugin.registry.service;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.schema.ReferenceLabel;
import org.simplepoint.core.jackson.FieldPermissionPolicy;
import org.simplepoint.core.query.FilterCondition;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.core.query.QueryCapabilities;
import org.simplepoint.core.query.QueryDocument;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.data.jpa.QueryPredicates;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityLabels;
import org.simplepoint.plugin.rbac.tenant.api.vo.GlobalAuditIdentityRequest;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.entity.PluginCatalogEntity;
import org.simplepoint.plugin.registry.api.entity.PluginExtensionIndexEntity;
import org.simplepoint.plugin.registry.api.entity.PluginLifecycleAuditEntity;
import org.simplepoint.plugin.registry.api.entity.PluginTenantActivationEntity;
import org.simplepoint.plugin.registry.api.entity.PluginVersionEntity;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.BuiltPluginPackage;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionDeclaration;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodeManifestPreviewResponse;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.LowCodePackageBuildRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PlatformPluginStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCapabilitiesView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCatalogView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginExtensionView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginHealthResult;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginLifecycleAuditView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginManifestSpec;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginPreflightItem;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginPreflightResult;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteManifestView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterLowCodeExtensionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterRemotePluginRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantActivationStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginActionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UninstallPolicyMode;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UpgradePluginRequest;
import org.simplepoint.plugin.registry.api.service.PluginManagementService;
import org.simplepoint.plugin.registry.api.spi.PluginCatalogContributor;
import org.simplepoint.plugin.registry.api.spi.PluginUninstallGuard;
import org.simplepoint.plugin.registry.repository.PluginCatalogRepository;
import org.simplepoint.plugin.registry.repository.PluginExtensionIndexRepository;
import org.simplepoint.plugin.registry.repository.PluginLifecycleAuditRepository;
import org.simplepoint.plugin.registry.repository.PluginTenantActivationRepository;
import org.simplepoint.plugin.registry.repository.PluginVersionRepository;
import org.simplepoint.plugin.registry.service.PluginActorAccess.ActorScope;
import org.simplepoint.plugin.registry.service.PluginPackageVerifier.VerifiedPluginPackage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.query.EscapeCharacter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Core domain implementation of {@link PluginManagementService} governing the two-layer (platform
 * and tenant) lifecycle across Tier 1 native modules, Tier 2 remote services, and Tier 3 low-code
 * extension packs.
 */
@Service
public class PluginManagementServiceImpl implements PluginManagementService {

  private static final Logger LOG = LoggerFactory.getLogger(PluginManagementServiceImpl.class);
  private static final String SCOPE_PLATFORM = "PLATFORM";
  private static final String SCOPE_TENANT = "TENANT";
  private static final String RESERVED_HOST_REMOTE_NAME = "common";

  private static final Set<String> CATALOG_EXCLUDED_PARAMS =
      Set.of("page", "size", "sort", "keyword");
  private static final Map<String, String> CATALOG_FILTER_ALIASES =
      Map.of("status", "platformStatus");
  private static final Set<String> CATALOG_BARE_LIKE_FIELDS = Set.of("pluginId", "name", "vendor");

  private static final Set<String> TENANT_EXCLUDED_PARAMS =
      Set.of("page", "size", "sort", "keyword", "installed");
  private static final Map<String, String> TENANT_FILTER_ALIASES =
      Map.of("tenantStatus", "activationStatus");
  private static final Set<String> TENANT_BARE_LIKE_FIELDS = Set.of("pluginId", "name", "vendor");

  private static final Set<String> AUDIT_EXCLUDED_PARAMS = Set.of("page", "size", "sort");
  private static final Map<String, String> AUDIT_FILTER_ALIASES =
      Map.of("actorId", "operatorId", "pluginVersion", "version");
  private static final Map<String, String> AUDIT_SORT_FIELDS =
      Map.ofEntries(
          Map.entry("id", "id"),
          Map.entry("pluginId", "pluginId"),
          Map.entry("scopeType", "scopeType"),
          Map.entry("tenantId", "tenantId"),
          Map.entry("action", "action"),
          Map.entry("version", "pluginVersion"),
          Map.entry("pluginVersion", "pluginVersion"),
          Map.entry("previousStatus", "previousStatus"),
          Map.entry("targetStatus", "targetStatus"),
          Map.entry("operatorId", "operatorId"),
          Map.entry("actorId", "operatorId"),
          Map.entry("operatorName", "operatorName"),
          Map.entry("createdAt", "createdAt"));

  private final PluginCatalogRepository catalogRepository;
  private final PluginVersionRepository versionRepository;
  private final PluginExtensionIndexRepository extensionRepository;
  private final PluginTenantActivationRepository activationRepository;
  private final PluginLifecycleAuditRepository auditRepository;
  private final PluginPackageVerifier packageVerifier;
  private final PluginPackageBuilder packageBuilder;
  private final PluginEndpointSafetyGuard endpointSafetyGuard;
  private final PluginRemoteHealthChecker healthChecker;
  private final PluginExtensionIndexSupport extensionSupport;
  private final PluginCatalogViewMapper viewMapper;
  private final PluginTenantQuerySupport tenantQuerySupport;
  private final PluginActorAccess actorAccess;
  private final PluginJsonSupport jsonSupport;
  private final PluginBuiltInCatalogSynchronizer builtInSynchronizer;
  private final @Nullable ObjectProvider<PluginUninstallGuard> uninstallGuardProvider;
  private final @Nullable List<PluginUninstallGuard> staticUninstallGuards;
  private final @Nullable AuditIdentityDirectory auditIdentityDirectory;
  private final @Nullable PluginResourceCoordinator resourceCoordinator;
  private final @Nullable TransactionTemplate writeTx;
  private final Clock clock;

  /**
   * Spring-managed constructor discovering {@link PluginUninstallGuard} SPI beans dynamically and
   * sharing the concurrency-safe built-in catalog synchronizer.
   */
  @Autowired
  public PluginManagementServiceImpl(
      final PluginCatalogRepository catalogRepository,
      final PluginVersionRepository versionRepository,
      final PluginExtensionIndexRepository extensionRepository,
      final PluginTenantActivationRepository activationRepository,
      final PluginLifecycleAuditRepository auditRepository,
      final PluginPackageVerifier packageVerifier,
      final PluginPackageBuilder packageBuilder,
      final PluginEndpointSafetyGuard endpointSafetyGuard,
      final PluginRemoteHealthChecker healthChecker,
      final PluginExtensionIndexSupport extensionSupport,
      final PluginCatalogViewMapper viewMapper,
      final PluginTenantQuerySupport tenantQuerySupport,
      final PluginActorAccess actorAccess,
      final PluginJsonSupport jsonSupport,
      final PluginBuiltInCatalogSynchronizer builtInSynchronizer,
      final ObjectProvider<PluginUninstallGuard> uninstallGuardProvider,
      final ObjectProvider<AuditIdentityDirectory> auditIdentityDirectoryProvider,
      final ObjectProvider<PluginResourceCoordinator> resourceCoordinatorProvider,
      @Autowired(required = false) @Nullable final PlatformTransactionManager transactionManager) {
    this(
        catalogRepository,
        versionRepository,
        extensionRepository,
        activationRepository,
        auditRepository,
        packageVerifier,
        packageBuilder,
        endpointSafetyGuard,
        healthChecker,
        extensionSupport,
        viewMapper,
        tenantQuerySupport,
        actorAccess,
        jsonSupport,
        builtInSynchronizer,
        uninstallGuardProvider,
        null,
        auditIdentityDirectoryProvider == null
            ? null
            : auditIdentityDirectoryProvider.getIfAvailable(),
        resourceCoordinatorProvider == null
            ? null
            : resourceCoordinatorProvider.getIfAvailable(),
        transactionManager,
        Clock.systemUTC());
  }

  /** Test constructor allowing deterministic clock injection and explicit SPI lists. */
  PluginManagementServiceImpl(
      final PluginCatalogRepository catalogRepository,
      final PluginVersionRepository versionRepository,
      final PluginExtensionIndexRepository extensionRepository,
      final PluginTenantActivationRepository activationRepository,
      final PluginLifecycleAuditRepository auditRepository,
      final PluginPackageVerifier packageVerifier,
      final PluginPackageBuilder packageBuilder,
      final PluginEndpointSafetyGuard endpointSafetyGuard,
      final PluginRemoteHealthChecker healthChecker,
      final PluginExtensionIndexSupport extensionSupport,
      final PluginCatalogViewMapper viewMapper,
      final PluginTenantQuerySupport tenantQuerySupport,
      final PluginActorAccess actorAccess,
      final PluginJsonSupport jsonSupport,
      final List<PluginCatalogContributor> contributors,
      final List<PluginUninstallGuard> uninstallGuards,
      final Clock clock) {
    this(
        catalogRepository,
        versionRepository,
        extensionRepository,
        activationRepository,
        auditRepository,
        packageVerifier,
        packageBuilder,
        endpointSafetyGuard,
        healthChecker,
        extensionSupport,
        viewMapper,
        tenantQuerySupport,
        actorAccess,
        jsonSupport,
        new PluginBuiltInCatalogSynchronizer(
            catalogRepository,
            versionRepository,
            auditRepository,
            extensionSupport,
            jsonSupport,
            contributors,
            null,
            clock),
        null,
        uninstallGuards == null ? List.of() : List.copyOf(uninstallGuards),
        null,
        null,
        null,
        clock == null ? Clock.systemUTC() : clock);
  }

  /** Test constructor injecting a shared {@link PluginBuiltInCatalogSynchronizer}. */
  PluginManagementServiceImpl(
      final PluginCatalogRepository catalogRepository,
      final PluginVersionRepository versionRepository,
      final PluginExtensionIndexRepository extensionRepository,
      final PluginTenantActivationRepository activationRepository,
      final PluginLifecycleAuditRepository auditRepository,
      final PluginPackageVerifier packageVerifier,
      final PluginPackageBuilder packageBuilder,
      final PluginEndpointSafetyGuard endpointSafetyGuard,
      final PluginRemoteHealthChecker healthChecker,
      final PluginExtensionIndexSupport extensionSupport,
      final PluginCatalogViewMapper viewMapper,
      final PluginTenantQuerySupport tenantQuerySupport,
      final PluginActorAccess actorAccess,
      final PluginJsonSupport jsonSupport,
      final PluginBuiltInCatalogSynchronizer builtInSynchronizer,
      final List<PluginUninstallGuard> uninstallGuards,
      final Clock clock) {
    this(
        catalogRepository,
        versionRepository,
        extensionRepository,
        activationRepository,
        auditRepository,
        packageVerifier,
        packageBuilder,
        endpointSafetyGuard,
        healthChecker,
        extensionSupport,
        viewMapper,
        tenantQuerySupport,
        actorAccess,
        jsonSupport,
        builtInSynchronizer,
        uninstallGuards,
        null,
        null,
        clock);
  }

  /** Test constructor injecting resource coordinator and transaction manager. */
  PluginManagementServiceImpl(
      final PluginCatalogRepository catalogRepository,
      final PluginVersionRepository versionRepository,
      final PluginExtensionIndexRepository extensionRepository,
      final PluginTenantActivationRepository activationRepository,
      final PluginLifecycleAuditRepository auditRepository,
      final PluginPackageVerifier packageVerifier,
      final PluginPackageBuilder packageBuilder,
      final PluginEndpointSafetyGuard endpointSafetyGuard,
      final PluginRemoteHealthChecker healthChecker,
      final PluginExtensionIndexSupport extensionSupport,
      final PluginCatalogViewMapper viewMapper,
      final PluginTenantQuerySupport tenantQuerySupport,
      final PluginActorAccess actorAccess,
      final PluginJsonSupport jsonSupport,
      final PluginBuiltInCatalogSynchronizer builtInSynchronizer,
      final List<PluginUninstallGuard> uninstallGuards,
      final @Nullable PluginResourceCoordinator resourceCoordinator,
      final @Nullable PlatformTransactionManager transactionManager,
      final Clock clock) {
    this(
        catalogRepository,
        versionRepository,
        extensionRepository,
        activationRepository,
        auditRepository,
        packageVerifier,
        packageBuilder,
        endpointSafetyGuard,
        healthChecker,
        extensionSupport,
        viewMapper,
        tenantQuerySupport,
        actorAccess,
        jsonSupport,
        builtInSynchronizer,
        null,
        uninstallGuards == null ? List.of() : List.copyOf(uninstallGuards),
        null,
        resourceCoordinator,
        transactionManager,
        clock == null ? Clock.systemUTC() : clock);
  }

  private PluginManagementServiceImpl(
      final PluginCatalogRepository catalogRepository,
      final PluginVersionRepository versionRepository,
      final PluginExtensionIndexRepository extensionRepository,
      final PluginTenantActivationRepository activationRepository,
      final PluginLifecycleAuditRepository auditRepository,
      final PluginPackageVerifier packageVerifier,
      final PluginPackageBuilder packageBuilder,
      final PluginEndpointSafetyGuard endpointSafetyGuard,
      final PluginRemoteHealthChecker healthChecker,
      final PluginExtensionIndexSupport extensionSupport,
      final PluginCatalogViewMapper viewMapper,
      final PluginTenantQuerySupport tenantQuerySupport,
      final PluginActorAccess actorAccess,
      final PluginJsonSupport jsonSupport,
      final PluginBuiltInCatalogSynchronizer builtInSynchronizer,
      final @Nullable ObjectProvider<PluginUninstallGuard> uninstallGuardProvider,
      final @Nullable List<PluginUninstallGuard> staticUninstallGuards,
      final @Nullable AuditIdentityDirectory auditIdentityDirectory,
      final @Nullable PluginResourceCoordinator resourceCoordinator,
      final @Nullable PlatformTransactionManager transactionManager,
      final Clock clock) {
    this.catalogRepository = catalogRepository;
    this.versionRepository = versionRepository;
    this.extensionRepository = extensionRepository;
    this.activationRepository = activationRepository;
    this.auditRepository = auditRepository;
    this.packageVerifier = packageVerifier;
    this.packageBuilder = packageBuilder;
    this.endpointSafetyGuard = endpointSafetyGuard;
    this.healthChecker = healthChecker;
    this.extensionSupport = extensionSupport;
    this.viewMapper = viewMapper;
    this.tenantQuerySupport = tenantQuerySupport;
    this.actorAccess = actorAccess;
    this.jsonSupport = jsonSupport;
    this.builtInSynchronizer = builtInSynchronizer;
    this.uninstallGuardProvider = uninstallGuardProvider;
    this.staticUninstallGuards = staticUninstallGuards;
    this.auditIdentityDirectory = auditIdentityDirectory;
    this.resourceCoordinator = resourceCoordinator;
    this.writeTx = transactionManager == null ? null : new TransactionTemplate(transactionManager);
    this.clock = clock;
  }

  @Override
  public PluginCapabilitiesView capabilities() {
    return actorAccess.resolveCapabilities();
  }

  @Override
  public void syncBuiltInCatalog() {
    actorAccess.requirePlatformAdmin();
    syncBuiltInCatalogInternal();
  }

  /** Internal bootstrap entry point used by startup seeding without an HTTP actor context. */
  void syncBuiltInCatalogInternal() {
    builtInSynchronizer.syncNow();
  }

  private void ensureBuiltInSynced() {
    builtInSynchronizer.ensureSynced();
  }

  @Override
  @Transactional(readOnly = true)
  public List<PluginCatalogView> listCatalog(
      final PluginTier tier, final PlatformPluginStatus status, final String keyword) {
    actorAccess.requirePlatformViewer();
    ensureBuiltInSynced();
    String normalizedKeyword = normalizeKeyword(keyword);
    List<PluginCatalogEntity> entities =
        catalogRepository.findAllOrdered().stream()
            .filter(c -> tier == null || tier.name().equals(c.getTier()))
            .filter(c -> status == null || status.name().equals(c.getPlatformStatus()))
            .filter(c -> matchesKeyword(c, normalizedKeyword))
            .toList();
    return mapCatalogViews(entities);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<PluginCatalogView> queryCatalogPage(
      final Map<String, String> filters, final Pageable pageable) {
    actorAccess.requirePlatformViewer();
    ensureBuiltInSynced();
    String keyword =
        filters == null ? null : normalizeKeyword(filters.get("keyword"));
    Map<String, String> prepared =
        PluginTableQuerySupport.prepareFilters(
            filters, CATALOG_EXCLUDED_PARAMS, CATALOG_FILTER_ALIASES, CATALOG_BARE_LIKE_FIELDS);
    List<PluginCatalogEntity> entities =
        catalogRepository.findAllOrdered().stream()
            .filter(c -> matchesKeyword(c, keyword))
            .toList();
    List<PluginCatalogView> rows = mapCatalogViews(entities);
    Comparator<PluginCatalogView> defaultOrder =
        Comparator.comparing(
                PluginCatalogView::createdAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(PluginCatalogView::id, Comparator.nullsLast(Comparator.reverseOrder()));
    return PluginTableQuerySupport.executePage(
        PluginCatalogView.class, prepared, pageable, defaultOrder, rows);
  }

  @Override
  @Transactional(readOnly = true)
  public PluginCatalogView getCatalogDetail(final String pluginId) {
    actorAccess.requirePlatformViewer();
    ensureBuiltInSynced();
    PluginCatalogEntity catalog = requireCatalog(pluginId);
    return toCatalogView(catalog);
  }

  @Override
  @Transactional
  public PluginCatalogView uploadPackage(final String filename, final byte[] sppkgBytes) {
    final ActorScope actor = actorAccess.requirePlatformAdmin();
    VerifiedPluginPackage verified = packageVerifier.verify(filename, sppkgBytes);
    PluginManifestSpec manifest = verified.manifest();
    String pluginId = PluginBuiltInCatalogDefaults.validatePluginId(manifest.pluginId());
    String version = PluginBuiltInCatalogDefaults.validateVersion(manifest.version());
    PluginBuiltInCatalogDefaults.requireName(manifest.name());

    String normalizedRemoteEndpoint = null;
    if (manifest.tier() == PluginTier.REMOTE_SERVICE) {
      normalizedRemoteEndpoint = endpointSafetyGuard.validateAndNormalize(manifest.remoteEndpoint());
    }
    ValidatedFrontendRemote frontendRemote =
        validateOptionalFrontendRemote(
            manifest.tier(),
            manifest.frontendRemoteName(),
            manifest.frontendRemoteEntry(),
            manifest.frontendMfVersion(),
            manifest.frontendRemoteIntegrity());
    PluginManifestSpec normalizedManifest =
        new PluginManifestSpec(
            manifest.schemaVersion(),
            pluginId,
            version,
            manifest.tier(),
            manifest.name(),
            manifest.nameLocalization(),
            manifest.summary(),
            manifest.summaryLocalization(),
            manifest.vendor(),
            manifest.icon(),
            manifest.minPlatformVersion(),
            manifest.requiredModules(),
            manifest.scopes(),
            manifest.moduleId(),
            manifest.httpNamespace(),
            normalizedRemoteEndpoint != null ? normalizedRemoteEndpoint : manifest.remoteEndpoint(),
            frontendRemote.name(),
            frontendRemote.entry(),
            manifest.frontendRemoteVersion(),
            manifest.extensions(),
            manifest.uninstallPolicyMode(),
            manifest.allowPurgeAfterDays(),
            manifest.activeReferenceGuard(),
            frontendRemote.mfVersion(),
            frontendRemote.integrity());

    if (versionRepository.findByPluginIdAndPluginVersion(pluginId, version).isPresent()) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_VERSION_ALREADY_EXISTS",
          "plugin.error.versionAlreadyExists",
          "插件版本已存在，禁止覆盖不可变发布版本: " + pluginId + "@" + version);
    }

    Instant now = clock.instant();
    Optional<PluginCatalogEntity> existingOpt = catalogRepository.findByPluginId(pluginId);
    PluginCatalogEntity catalog;
    String previousStatus;
    boolean extEnabled;
    if (existingOpt.isEmpty()) {
      previousStatus = PlatformPluginStatus.VERIFIED.name();
      catalog =
          buildCatalogEntity(
              normalizedManifest,
              PlatformPluginStatus.INSTALLED,
              null,
              false,
              actor.userId(),
              now);
      if (normalizedRemoteEndpoint != null) {
        catalog.setRemoteEndpoint(normalizedRemoteEndpoint);
      }
      catalogRepository.save(catalog);
      extEnabled = false;
    } else {
      catalog = existingOpt.get();
      if (catalog.getScopeOwnerTenantId() != null) {
        throw new PluginRegistryException(
            409,
            "PLUGIN_OWNER_CONFLICT",
            "plugin.error.ownerConflict",
            "该插件标识归属于租户私有扩展包，不允许通过平台包覆盖");
      }
      if (!catalog.getTier().equals(normalizedManifest.tier().name())) {
        throw new PluginRegistryException(
            409,
            "PLUGIN_TIER_IMMUTABLE",
            "plugin.error.tierImmutable",
            "插件运行层级 tier 一经注册不可变更");
      }
      if (PlatformPluginStatus.PURGED.name().equals(catalog.getPlatformStatus())) {
        throw new PluginRegistryException(
            409,
            "PLUGIN_PURGED",
            "plugin.error.pluginPurged",
            "插件已执行物理清理，无法通过升级包恢复");
      }
      PluginBuiltInCatalogDefaults.assertVersionProgression(catalog.getCurrentVersion(), version);
      previousStatus = catalog.getPlatformStatus();
      deactivatePriorVersions(pluginId);
      applyManifestMetadata(catalog, normalizedManifest, now, actor.userId());
      if (normalizedRemoteEndpoint != null) {
        catalog.setRemoteEndpoint(normalizedRemoteEndpoint);
      }
      if (PlatformPluginStatus.UNINSTALLED.name().equals(catalog.getPlatformStatus())) {
        catalog.setPlatformStatus(PlatformPluginStatus.INSTALLED.name());
      }
      catalogRepository.save(catalog);
      extEnabled = PlatformPluginStatus.ENABLED.name().equals(catalog.getPlatformStatus());
    }

    saveVersionRecord(
        pluginId,
        version,
        normalizedManifest,
        jsonSupport.toCanonicalManifestJson(normalizedManifest),
        verified.bundleJson(),
        verified.filename(),
        verified.packageSha256(),
        verified.packageSizeBytes(),
        verified.checksumVerified(),
        true,
        actor.userId(),
        now);
    extensionSupport.replaceExtensions(
        pluginId,
        version,
        catalog.getScopeOwnerTenantId(),
        normalizedManifest.extensions(),
        extEnabled,
        now);

    recordAudit(
        pluginId,
        SCOPE_PLATFORM,
        null,
        "UPLOAD_PACKAGE",
        version,
        previousStatus,
        catalog.getPlatformStatus(),
        "上传并校验插件包: " + verified.filename(),
        null,
        actor.userId(),
        actor.operatorName(),
        now);
    return toCatalogView(catalog);
  }

  @Override
  @Transactional
  public PluginCatalogView registerRemotePlugin(final RegisterRemotePluginRequest request) {
    ActorScope actor = actorAccess.requirePlatformAdmin();
    if (request == null) {
      throw new PluginRegistryException(
          400, "PLUGIN_REQUEST_REQUIRED", "plugin.error.requestRequired", "注册参数不能为空");
    }
    String pluginId = PluginBuiltInCatalogDefaults.validatePluginId(request.pluginId());
    String version = PluginBuiltInCatalogDefaults.validateVersion(request.version());
    String name = PluginBuiltInCatalogDefaults.requireName(request.name());
    String safeEndpoint = endpointSafetyGuard.validateAndNormalize(request.remoteEndpoint());
    ValidatedFrontendRemote frontendRemote =
        validateOptionalFrontendRemote(
            PluginTier.REMOTE_SERVICE,
            request.frontendRemoteName(),
            request.frontendRemoteEntry(),
            request.frontendMfVersion(),
            request.frontendRemoteIntegrity());

    if (catalogRepository.findByPluginId(pluginId).isPresent()) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_ALREADY_EXISTS",
          "plugin.error.pluginAlreadyExists",
          "插件标识已注册，请使用版本升级接口: " + pluginId);
    }

    PluginManifestSpec manifest =
        new PluginManifestSpec(
            PluginRegistryModels.SCHEMA_VERSION,
            pluginId,
            version,
            PluginTier.REMOTE_SERVICE,
            name,
            request.nameLocalization(),
            PluginActorAccess.trimToNull(request.summary()),
            request.summaryLocalization(),
            PluginActorAccess.trimToNull(request.vendor()),
            PluginActorAccess.trimToNull(request.icon()),
            PluginActorAccess.trimToNull(request.minPlatformVersion()),
            request.requiredModules(),
            request.scopes(),
            null,
            PluginActorAccess.trimToNull(request.httpNamespace()),
            safeEndpoint,
            frontendRemote.name(),
            frontendRemote.entry(),
            PluginActorAccess.trimToNull(request.frontendRemoteVersion()),
            request.extensions(),
            request.uninstallPolicyMode(),
            request.allowPurgeAfterDays(),
            request.activeReferenceGuard(),
            frontendRemote.mfVersion(),
            frontendRemote.integrity());

    Instant now = clock.instant();
    PlatformPluginStatus initialStatus =
        Boolean.TRUE.equals(request.autoEnable())
            ? PlatformPluginStatus.ENABLED
            : PlatformPluginStatus.INSTALLED;
    PluginCatalogEntity catalog =
        buildCatalogEntity(manifest, initialStatus, null, false, actor.userId(), now);
    catalogRepository.save(catalog);
    saveVersionRecord(
        pluginId,
        version,
        manifest,
        jsonSupport.toCanonicalManifestJson(manifest),
        null,
        null,
        null,
        null,
        false,
        true,
        actor.userId(),
        now);
    extensionSupport.replaceExtensions(
        pluginId,
        version,
        null,
        manifest.extensions(),
        initialStatus == PlatformPluginStatus.ENABLED,
        now);

    recordAudit(
        pluginId,
        SCOPE_PLATFORM,
        null,
        "REGISTER_REMOTE",
        version,
        null,
        initialStatus.name(),
        "注册远程进程外插件服务: " + safeEndpoint,
        null,
        actor.userId(),
        actor.operatorName(),
        now);
    return toCatalogView(catalog);
  }

  @Override
  @Transactional
  public PluginCatalogView registerLowCodeExtension(
      final RegisterLowCodeExtensionRequest request) {
    ActorScope actor = actorAccess.requirePlatformAdmin();
    boolean autoEnable = request != null && Boolean.TRUE.equals(request.autoEnable());
    return createLowCodePlugin(request, actor, null, autoEnable);
  }

  @Override
  @Transactional
  public PluginCatalogView upgradePlugin(
      final String pluginId, final UpgradePluginRequest request) {
    final ActorScope actor = actorAccess.requirePlatformAdmin();
    if (request == null) {
      throw new PluginRegistryException(
          400, "PLUGIN_REQUEST_REQUIRED", "plugin.error.requestRequired", "升级参数不能为空");
    }
    PluginCatalogEntity catalog = requireCatalog(pluginId);
    PlatformPluginStatus currentStatus = PlatformPluginStatus.valueOf(catalog.getPlatformStatus());
    if (currentStatus == PlatformPluginStatus.UNINSTALLED
        || currentStatus == PlatformPluginStatus.PURGED) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_INVALID_STATE_TRANSITION",
          "plugin.error.invalidStateTransition",
          "插件当前状态不支持直接升级: " + currentStatus);
    }

    String newVersion = PluginBuiltInCatalogDefaults.validateVersion(request.version());
    if (versionRepository
        .findByPluginIdAndPluginVersion(catalog.getPluginId(), newVersion)
        .isPresent()) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_VERSION_ALREADY_EXISTS",
          "plugin.error.versionAlreadyExists",
          "目标版本已存在: " + newVersion);
    }
    PluginBuiltInCatalogDefaults.assertVersionProgression(catalog.getCurrentVersion(), newVersion);

    final String validatedBundle =
        jsonSupport.validateOptionalJson(request.bundleJson(), "低代码扩展包 bundleJson");
    String endpoint = catalog.getRemoteEndpoint();
    if (PluginTier.REMOTE_SERVICE.name().equals(catalog.getTier())
        && PluginActorAccess.trimToNull(request.remoteEndpoint()) != null) {
      endpoint = endpointSafetyGuard.validateAndNormalize(request.remoteEndpoint());
    }

    List<ExtensionDeclaration> nextExtensions =
        request.extensions() != null
            ? request.extensions()
            : currentExtensionDeclarations(catalog.getPluginId());
    String nextSummary =
        PluginActorAccess.trimToNull(request.summary()) != null
            ? request.summary().trim()
            : catalog.getSummary();
    PluginManifestSpec currentManifest = currentActiveManifest(catalog.getPluginId());
    String rawFrontendName =
        PluginActorAccess.trimToNull(request.frontendRemoteName()) != null
            ? request.frontendRemoteName().trim()
            : catalog.getFrontendRemoteName();
    String rawFrontendEntry =
        PluginActorAccess.trimToNull(request.frontendRemoteEntry()) != null
            ? request.frontendRemoteEntry().trim()
            : catalog.getFrontendRemoteEntry();
    String nextFrontendVersion =
        PluginActorAccess.trimToNull(request.frontendRemoteVersion()) != null
            ? request.frontendRemoteVersion().trim()
            : catalog.getFrontendRemoteVersion();
    String rawFrontendMfVersion =
        PluginActorAccess.trimToNull(request.frontendMfVersion()) != null
            ? request.frontendMfVersion().trim()
            : (currentManifest == null ? null : currentManifest.frontendMfVersion());
    String rawFrontendIntegrity =
        PluginActorAccess.trimToNull(request.frontendRemoteIntegrity()) != null
            ? request.frontendRemoteIntegrity().trim()
            : (currentManifest == null ? null : currentManifest.frontendRemoteIntegrity());
    ValidatedFrontendRemote frontendRemote =
        validateOptionalFrontendRemote(
            PluginTier.valueOf(catalog.getTier()),
            rawFrontendName,
            rawFrontendEntry,
            rawFrontendMfVersion,
            rawFrontendIntegrity);

    final PluginManifestSpec upgradedManifest =
        new PluginManifestSpec(
            PluginRegistryModels.SCHEMA_VERSION,
            catalog.getPluginId(),
            newVersion,
            PluginTier.valueOf(catalog.getTier()),
            catalog.getName(),
            jsonSupport.parseLocalizedText(catalog.getNameLocalizationJson()),
            nextSummary,
            jsonSupport.parseLocalizedText(catalog.getSummaryLocalizationJson()),
            catalog.getVendor(),
            catalog.getIcon(),
            catalog.getMinPlatformVersion(),
            jsonSupport.parseStringList(catalog.getRequiredModulesJson()),
            jsonSupport.parseStringList(catalog.getScopesJson()),
            catalog.getModuleId(),
            catalog.getHttpNamespace(),
            endpoint,
            frontendRemote.name(),
            frontendRemote.entry(),
            nextFrontendVersion,
            nextExtensions,
            UninstallPolicyMode.valueOf(catalog.getUninstallPolicyMode()),
            catalog.getAllowPurgeAfterDays(),
            catalog.isActiveReferenceGuard(),
            frontendRemote.mfVersion(),
            frontendRemote.integrity());

    final Instant now = clock.instant();
    deactivatePriorVersions(catalog.getPluginId());
    catalog.setCurrentVersion(newVersion);
    catalog.setSummary(nextSummary);
    catalog.setRemoteEndpoint(endpoint);
    catalog.setFrontendRemoteName(frontendRemote.name());
    catalog.setFrontendRemoteEntry(frontendRemote.entry());
    catalog.setFrontendRemoteVersion(nextFrontendVersion);
    catalog.setUpdatedAt(now);
    catalog.setUpdatedBy(actor.userId());
    catalogRepository.save(catalog);

    saveVersionRecord(
        catalog.getPluginId(),
        newVersion,
        upgradedManifest,
        jsonSupport.toCanonicalManifestJson(upgradedManifest),
        validatedBundle,
        null,
        null,
        null,
        false,
        true,
        actor.userId(),
        now);
    extensionSupport.replaceExtensions(
        catalog.getPluginId(),
        newVersion,
        catalog.getScopeOwnerTenantId(),
        nextExtensions,
        currentStatus == PlatformPluginStatus.ENABLED,
        now);

    recordAudit(
        catalog.getPluginId(),
        SCOPE_PLATFORM,
        null,
        "UPGRADE",
        newVersion,
        currentStatus.name(),
        currentStatus.name(),
        PluginActorAccess.trimToNull(request.reason()),
        null,
        actor.userId(),
        actor.operatorName(),
        now);
    return toCatalogView(catalog);
  }

  @Override
  @Transactional
  public PluginCatalogView enablePlatformPlugin(final String pluginId, final String reason) {
    final ActorScope actor = actorAccess.requirePlatformAdmin();
    PluginCatalogEntity catalog = requireCatalog(pluginId);
    PlatformPluginStatus current = PlatformPluginStatus.valueOf(catalog.getPlatformStatus());
    if (current == PlatformPluginStatus.ENABLED) {
      return toCatalogView(catalog);
    }
    if (current == PlatformPluginStatus.UNINSTALLED || current == PlatformPluginStatus.PURGED) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_INVALID_STATE_TRANSITION",
          "plugin.error.invalidStateTransition",
          "已卸载或已清理的插件不能直接启用，请先重新安装: " + pluginId);
    }
    Instant now = clock.instant();
    catalog.setPlatformStatus(PlatformPluginStatus.ENABLED.name());
    catalog.setUpdatedAt(now);
    catalog.setUpdatedBy(actor.userId());
    catalogRepository.save(catalog);
    extensionSupport.setExtensionsEnabled(catalog.getPluginId(), true, now);

    recordAudit(
        catalog.getPluginId(),
        SCOPE_PLATFORM,
        null,
        "ENABLE",
        catalog.getCurrentVersion(),
        current.name(),
        PlatformPluginStatus.ENABLED.name(),
        PluginActorAccess.trimToNull(reason),
        null,
        actor.userId(),
        actor.operatorName(),
        now);
    return toCatalogView(catalog);
  }

  @Override
  @Transactional
  public PluginCatalogView disablePlatformPlugin(final String pluginId, final String reason) {
    final ActorScope actor = actorAccess.requirePlatformAdmin();
    PluginCatalogEntity catalog = requireCatalog(pluginId);
    PlatformPluginStatus current = PlatformPluginStatus.valueOf(catalog.getPlatformStatus());
    if (current == PlatformPluginStatus.DISABLED) {
      return toCatalogView(catalog);
    }
    if (current != PlatformPluginStatus.ENABLED) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_INVALID_STATE_TRANSITION",
          "plugin.error.invalidStateTransition",
          "仅处于 ENABLED 状态的插件允许执行平台级停用: " + current);
    }
    Instant now = clock.instant();
    catalog.setPlatformStatus(PlatformPluginStatus.DISABLED.name());
    catalog.setUpdatedAt(now);
    catalog.setUpdatedBy(actor.userId());
    catalogRepository.save(catalog);
    extensionSupport.setExtensionsEnabled(catalog.getPluginId(), false, now);

    recordAudit(
        catalog.getPluginId(),
        SCOPE_PLATFORM,
        null,
        "DISABLE",
        catalog.getCurrentVersion(),
        current.name(),
        PlatformPluginStatus.DISABLED.name(),
        PluginActorAccess.trimToNull(reason),
        null,
        actor.userId(),
        actor.operatorName(),
        now);
    return toCatalogView(catalog);
  }

  @Override
  @Transactional(readOnly = true)
  public PluginPreflightResult preflightUninstallPlatformPlugin(final String pluginId) {
    actorAccess.requirePlatformAdmin();
    PluginCatalogEntity catalog = requireCatalog(pluginId);
    return buildPlatformPreflight(catalog);
  }

  @Override
  @Transactional
  public PluginCatalogView uninstallPlatformPlugin(final String pluginId, final String reason) {
    final ActorScope actor = actorAccess.requirePlatformAdmin();
    PluginCatalogEntity catalog = requireCatalog(pluginId);
    PlatformPluginStatus current = PlatformPluginStatus.valueOf(catalog.getPlatformStatus());
    if (current == PlatformPluginStatus.ENABLED) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_MUST_DISABLE_BEFORE_UNINSTALL",
          "plugin.error.mustDisableBeforeUninstall",
          "卸载前请先将插件从平台停用 (DISABLE)");
    }
    if (current == PlatformPluginStatus.UNINSTALLED || current == PlatformPluginStatus.PURGED) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_INVALID_STATE_TRANSITION",
          "plugin.error.invalidStateTransition",
          "插件当前已处于卸载或清理状态: " + current);
    }

    PluginPreflightResult preflight = buildPlatformPreflight(catalog);
    if (!preflight.canUninstall()) {
      throw buildUninstallBlockedException(preflight);
    }

    Instant now = clock.instant();
    catalog.setPlatformStatus(PlatformPluginStatus.UNINSTALLED.name());
    catalog.setUpdatedAt(now);
    catalog.setUpdatedBy(actor.userId());
    catalogRepository.save(catalog);
    extensionSupport.setExtensionsEnabled(catalog.getPluginId(), false, now);

    recordAudit(
        catalog.getPluginId(),
        SCOPE_PLATFORM,
        null,
        "UNINSTALL_PLATFORM",
        catalog.getCurrentVersion(),
        current.name(),
        PlatformPluginStatus.UNINSTALLED.name(),
        PluginActorAccess.trimToNull(reason),
        jsonSupport.toJson(preflight),
        actor.userId(),
        actor.operatorName(),
        now);
    return toCatalogView(catalog);
  }

  /**
   * Probes remote plugin health OUTSIDE any database transaction so slow or hanging external HTTP
   * calls never retain a database connection.
   */
  @Override
  public PluginHealthResult checkRemoteHealth(final String pluginId) {
    actorAccess.requirePlatformViewer();
    PluginCatalogEntity catalog = requireCatalog(pluginId);
    return healthChecker.check(catalog);
  }

  @Override
  public List<PluginLifecycleAuditView> listAudits(final String pluginId, final String tenantId) {
    actorAccess.requirePlatformAuditViewer();
    List<PluginLifecycleAuditView> views =
        auditRepository
            .findFiltered(
                PluginActorAccess.trimToNull(pluginId),
                PluginActorAccess.trimToNull(tenantId),
                PageRequest.of(0, TablePagination.MAX_PAGE_SIZE))
            .stream()
            .map(viewMapper::toAuditView)
            .toList();
    return enrichAuditViews(views);
  }

  @Override
  public Page<PluginLifecycleAuditView> queryAuditsPage(
      final Map<String, String> filters, final Pageable pageable) {
    actorAccess.requirePlatformAuditViewer();
    Pageable normalized = PluginTableQuerySupport.normalizePageable(pageable);
    Sort validatedSort = resolveAuditSort(normalized.getSort());
    Pageable dbPageable =
        PageRequest.of(normalized.getPageNumber(), normalized.getPageSize(), validatedSort);
    Specification<PluginLifecycleAuditEntity> spec = buildAuditSpecification(filters);
    Page<PluginLifecycleAuditView> page =
        auditRepository.findAll(spec, dbPageable).map(viewMapper::toAuditView);
    return new org.springframework.data.domain.PageImpl<>(
        enrichAuditViews(page.getContent()), page.getPageable(), page.getTotalElements());
  }

  private List<PluginLifecycleAuditView> enrichAuditViews(
      final List<PluginLifecycleAuditView> rows) {
    if (rows == null || rows.isEmpty() || auditIdentityDirectory == null) {
      return rows;
    }
    String tenantAccess = FieldPermissionPolicy.access(PluginLifecycleAuditView.class, "tenantId");
    String operatorAccess =
        FieldPermissionPolicy.access(PluginLifecycleAuditView.class, "operatorId");
    boolean tenantVisible =
        !FieldPermissionPolicy.hidden(tenantAccess) && !"MASKED".equals(tenantAccess);
    boolean operatorVisible =
        !FieldPermissionPolicy.hidden(operatorAccess) && !"MASKED".equals(operatorAccess);
    if (!tenantVisible && !operatorVisible) {
      return rows;
    }
    Set<String> tenantIds = new LinkedHashSet<>();
    Set<String> userIds = new LinkedHashSet<>();
    for (PluginLifecycleAuditView row : rows) {
      if (tenantVisible) {
        String tid = PluginActorAccess.trimToNull(row.tenantId());
        if (tid != null && tid.length() <= 64 && !"***".equals(tid) && tenantIds.size() < 100) {
          tenantIds.add(tid);
        }
      }
      if (operatorVisible) {
        String uid = PluginActorAccess.trimToNull(row.operatorId());
        if (uid != null && uid.length() <= 64 && !"***".equals(uid) && userIds.size() < 100) {
          userIds.add(uid);
        }
      }
    }
    if (tenantIds.isEmpty() && userIds.isEmpty()) {
      return rows;
    }
    GlobalAuditIdentityLabels labels;
    try {
      labels =
          auditIdentityDirectory.resolveGlobal(
              new GlobalAuditIdentityRequest(userIds, tenantIds, Set.of(), Set.of()));
    } catch (RuntimeException ignored) {
      labels = GlobalAuditIdentityLabels.EMPTY;
    }
    GlobalAuditIdentityLabels resolved = labels;
    return rows.stream()
        .map(
            row -> {
              Map<String, ReferenceLabel> map = new LinkedHashMap<>();
              if (tenantVisible && PluginActorAccess.trimToNull(row.tenantId()) != null) {
                map.put(
                    "tenantId",
                    ReferenceLabel.of(row.tenantId(), resolved.tenants().get(row.tenantId())));
              }
              String resolvedOpName = row.operatorName();
              if (operatorVisible && PluginActorAccess.trimToNull(row.operatorId()) != null) {
                String label = resolved.users().get(row.operatorId());
                if (label == null || label.isBlank()) {
                  label = PluginActorAccess.trimToNull(row.operatorName());
                }
                if (PluginActorAccess.trimToNull(resolvedOpName) == null && label != null) {
                  resolvedOpName = label;
                }
                map.put("operatorId", ReferenceLabel.of(row.operatorId(), label));
              }
              if (map.isEmpty()) {
                return row;
              }
              return new PluginLifecycleAuditView(
                  row.id(),
                  row.pluginId(),
                  row.scopeType(),
                  row.tenantId(),
                  row.action(),
                  row.version(),
                  row.previousStatus(),
                  row.targetStatus(),
                  row.reason(),
                  row.preflightSnapshotJson(),
                  row.operatorId(),
                  resolvedOpName,
                  row.createdAt(),
                  map);
            })
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public List<TenantPluginView> listTenantPlugins() {
    ActorScope actor = actorAccess.requireTenantViewer();
    ensureBuiltInSynced();
    return tenantQuerySupport.listTenantPluginsForTenant(actor.tenantId());
  }

  @Override
  @Transactional(readOnly = true)
  public Page<TenantPluginView> queryTenantPluginsPage(
      final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = actorAccess.requireTenantViewer();
    ensureBuiltInSynced();
    String keyword =
        filters == null ? null : normalizeKeyword(filters.get("keyword"));
    Boolean installedFilter = parseOptionalBoolean(filters == null ? null : filters.get("installed"));
    Map<String, String> prepared =
        PluginTableQuerySupport.prepareFilters(
            filters, TENANT_EXCLUDED_PARAMS, TENANT_FILTER_ALIASES, TENANT_BARE_LIKE_FIELDS);
    List<TenantPluginView> rows =
        tenantQuerySupport.listTenantPluginsForTenant(actor.tenantId()).stream()
            .filter(view -> matchesTenantKeyword(view, keyword))
            .filter(view -> matchesInstalledFilter(view, installedFilter))
            .toList();
    Comparator<TenantPluginView> defaultOrder =
        Comparator.comparing(
                TenantPluginView::activatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(
                TenantPluginView::pluginId, Comparator.nullsLast(Comparator.naturalOrder()));
    return PluginTableQuerySupport.executePage(
        TenantPluginView.class, prepared, pageable, defaultOrder, rows);
  }

  @Override
  public TenantPluginView installForTenant(
      final String pluginId, final TenantPluginActionRequest request) {
    ActorScope actor = actorAccess.requireTenantAdmin();
    ensureBuiltInSynced();
    ActivationMutation mutation =
        inWriteTransaction(() -> commitInstallForTenant(actor, pluginId, request));
    return syncActivatedResourceOutsideTx(actor.tenantId(), mutation);
  }

  private ActivationMutation commitInstallForTenant(
      final ActorScope actor, final String pluginId, final TenantPluginActionRequest request) {
    PluginCatalogEntity catalog = requireVisibleCatalogForTenant(pluginId, actor.tenantId());
    if (!PlatformPluginStatus.ENABLED.name().equals(catalog.getPlatformStatus())) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_NOT_ENABLED_ON_PLATFORM",
          "plugin.error.notEnabledOnPlatform",
          "该插件尚未在平台启用，当前无法在工作空间安装");
    }
    List<String> scopes = jsonSupport.parseStringList(catalog.getScopesJson());
    if (!scopes.isEmpty() && !scopes.contains(SCOPE_TENANT)) {
      throw new PluginRegistryException(
          403,
          "PLUGIN_TENANT_SCOPE_NOT_ALLOWED",
          "plugin.error.tenantScopeNotAllowed",
          "该插件不支持租户工作空间安装");
    }

    final String validatedConfig =
        request == null
            ? null
            : jsonSupport.validateOptionalJson(request.configJson(), "租户插件配置 configJson");
    final String reason = request == null ? null : PluginActorAccess.trimToNull(request.reason());
    Instant now = clock.instant();

    Optional<PluginTenantActivationEntity> existingOpt =
        activationRepository.findByTenantIdAndPluginId(actor.tenantId(), catalog.getPluginId());
    PluginTenantActivationEntity activation;
    String previousStatus;
    if (existingOpt.isEmpty()) {
      previousStatus = "AVAILABLE";
      activation = new PluginTenantActivationEntity();
      activation.setId(UUID.randomUUID().toString());
      activation.setTenantId(actor.tenantId());
      activation.setPluginId(catalog.getPluginId());
      activation.setCreatedAt(now);
      activation.setCreatedBy(actor.userId());
    } else {
      activation = existingOpt.get();
      TenantActivationStatus existingStatus = TenantActivationStatus.valueOf(activation.getStatus());
      if (existingStatus == TenantActivationStatus.ACTIVE) {
        throw new PluginRegistryException(
            409,
            "PLUGIN_ALREADY_ACTIVE",
            "plugin.error.alreadyActive",
            "该插件已在当前工作空间启用");
      }
      if (existingStatus == TenantActivationStatus.SUSPENDED) {
        throw new PluginRegistryException(
            409,
            "PLUGIN_ALREADY_INSTALLED",
            "plugin.error.alreadyInstalled",
            "该插件已安装但处于停用状态，请使用恢复启用操作");
      }
      previousStatus = existingStatus.name();
    }

    activation.setStatus(TenantActivationStatus.ACTIVE.name());
    activation.setInstalledVersion(catalog.getCurrentVersion());
    if (validatedConfig != null) {
      activation.setConfigJson(validatedConfig);
    }
    activation.setActivatedAt(now);
    activation.setSuspendedAt(null);
    activation.setUninstalledAt(null);
    activation.setUpdatedAt(now);
    activation.setUpdatedBy(actor.userId());
    activationRepository.save(activation);

    recordAudit(
        catalog.getPluginId(),
        SCOPE_TENANT,
        actor.tenantId(),
        "INSTALL_TENANT",
        catalog.getCurrentVersion(),
        previousStatus,
        TenantActivationStatus.ACTIVE.name(),
        reason,
        null,
        actor.userId(),
        actor.operatorName(),
        now);
    long nextGen = activation.getLifecycleGeneration() + 1L;
    return new ActivationMutation(
        catalog,
        activation,
        nextGen,
        toSingleTenantView(catalog, activation, actor.tenantId()));
  }

  @Override
  public TenantPluginView suspendForTenant(
      final String pluginId, final TenantPluginActionRequest request) {
    ActorScope actor = actorAccess.requireTenantAdmin();
    OfflineMutation mutation =
        inWriteTransaction(() -> commitSuspendForTenant(actor, pluginId, request));
    if (resourceCoordinator != null) {
      resourceCoordinator.offlinePluginResource(
          actor.tenantId(), mutation.managedKey(), mutation.lifecycleGeneration());
    }
    return mutation.view();
  }

  private OfflineMutation commitSuspendForTenant(
      final ActorScope actor, final String pluginId, final TenantPluginActionRequest request) {
    PluginCatalogEntity catalog = requireVisibleCatalogForTenant(pluginId, actor.tenantId());
    PluginTenantActivationEntity activation =
        requireTenantActivation(actor.tenantId(), catalog.getPluginId());
    TenantActivationStatus current = TenantActivationStatus.valueOf(activation.getStatus());
    if (current != TenantActivationStatus.ACTIVE) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_INVALID_STATE_TRANSITION",
          "plugin.error.invalidStateTransition",
          "仅处于 ACTIVE 状态的租户插件允许停用: " + current);
    }

    Instant now = clock.instant();
    activation.setStatus(TenantActivationStatus.SUSPENDED.name());
    activation.setSuspendedAt(now);
    activation.setUpdatedAt(now);
    activation.setUpdatedBy(actor.userId());
    activationRepository.save(activation);

    recordAudit(
        catalog.getPluginId(),
        SCOPE_TENANT,
        actor.tenantId(),
        "SUSPEND_TENANT",
        activation.getInstalledVersion(),
        current.name(),
        TenantActivationStatus.SUSPENDED.name(),
        request == null ? null : PluginActorAccess.trimToNull(request.reason()),
        null,
        actor.userId(),
        actor.operatorName(),
        now);
    return new OfflineMutation(
        activation.getManagedKey(),
        activation.getLifecycleGeneration(),
        toSingleTenantView(catalog, activation, actor.tenantId()));
  }

  @Override
  public TenantPluginView resumeForTenant(
      final String pluginId, final TenantPluginActionRequest request) {
    ActorScope actor = actorAccess.requireTenantAdmin();
    ActivationMutation mutation =
        inWriteTransaction(() -> commitResumeForTenant(actor, pluginId, request));
    return syncActivatedResourceOutsideTx(actor.tenantId(), mutation);
  }

  private ActivationMutation commitResumeForTenant(
      final ActorScope actor, final String pluginId, final TenantPluginActionRequest request) {
    PluginCatalogEntity catalog = requireVisibleCatalogForTenant(pluginId, actor.tenantId());
    if (!PlatformPluginStatus.ENABLED.name().equals(catalog.getPlatformStatus())) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_NOT_ENABLED_ON_PLATFORM",
          "plugin.error.notEnabledOnPlatform",
          "该插件已在平台停用，当前无法恢复启用");
    }
    PluginTenantActivationEntity activation =
        requireTenantActivation(actor.tenantId(), catalog.getPluginId());
    TenantActivationStatus current = TenantActivationStatus.valueOf(activation.getStatus());
    if (current != TenantActivationStatus.SUSPENDED) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_INVALID_STATE_TRANSITION",
          "plugin.error.invalidStateTransition",
          "仅处于 SUSPENDED 状态的租户插件允许恢复启用: " + current);
    }

    String validatedConfig =
        request == null
            ? null
            : jsonSupport.validateOptionalJson(request.configJson(), "租户插件配置 configJson");
    final Instant now = clock.instant();
    activation.setStatus(TenantActivationStatus.ACTIVE.name());
    activation.setInstalledVersion(catalog.getCurrentVersion());
    if (validatedConfig != null) {
      activation.setConfigJson(validatedConfig);
    }
    activation.setActivatedAt(now);
    activation.setSuspendedAt(null);
    activation.setUpdatedAt(now);
    activation.setUpdatedBy(actor.userId());
    activationRepository.save(activation);

    recordAudit(
        catalog.getPluginId(),
        SCOPE_TENANT,
        actor.tenantId(),
        "RESUME_TENANT",
        catalog.getCurrentVersion(),
        current.name(),
        TenantActivationStatus.ACTIVE.name(),
        request == null ? null : PluginActorAccess.trimToNull(request.reason()),
        null,
        actor.userId(),
        actor.operatorName(),
        now);
    long nextGen = activation.getLifecycleGeneration() + 1L;
    return new ActivationMutation(
        catalog,
        activation,
        nextGen,
        toSingleTenantView(catalog, activation, actor.tenantId()));
  }

  @Override
  @Transactional(readOnly = true)
  public PluginPreflightResult preflightUninstallForTenant(final String pluginId) {
    ActorScope actor = actorAccess.requireTenantAdmin();
    PluginCatalogEntity catalog = requireVisibleCatalogForTenant(pluginId, actor.tenantId());
    PluginTenantActivationEntity activation =
        requireTenantActivation(actor.tenantId(), catalog.getPluginId());
    if (TenantActivationStatus.UNINSTALLED.name().equals(activation.getStatus())) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_ALREADY_UNINSTALLED",
          "plugin.error.alreadyUninstalled",
          "该插件在当前工作空间已处于卸载状态");
    }
    return buildTenantPreflight(catalog, actor.tenantId());
  }

  @Override
  public TenantPluginView uninstallForTenant(
      final String pluginId, final TenantPluginActionRequest request) {
    ActorScope actor = actorAccess.requireTenantAdmin();
    OfflineMutation mutation =
        inWriteTransaction(() -> commitUninstallForTenant(actor, pluginId, request));
    if (resourceCoordinator != null) {
      resourceCoordinator.offlinePluginResource(
          actor.tenantId(), mutation.managedKey(), mutation.lifecycleGeneration());
    }
    return mutation.view();
  }

  private OfflineMutation commitUninstallForTenant(
      final ActorScope actor, final String pluginId, final TenantPluginActionRequest request) {
    PluginCatalogEntity catalog = requireVisibleCatalogForTenant(pluginId, actor.tenantId());
    PluginTenantActivationEntity activation =
        requireTenantActivation(actor.tenantId(), catalog.getPluginId());
    TenantActivationStatus current = TenantActivationStatus.valueOf(activation.getStatus());
    if (current == TenantActivationStatus.UNINSTALLED) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_ALREADY_UNINSTALLED",
          "plugin.error.alreadyUninstalled",
          "该插件在当前工作空间已处于卸载状态");
    }

    PluginPreflightResult preflight = buildTenantPreflight(catalog, actor.tenantId());
    if (!preflight.canUninstall()) {
      throw buildUninstallBlockedException(preflight);
    }

    Instant now = clock.instant();
    activation.setStatus(TenantActivationStatus.UNINSTALLED.name());
    activation.setUninstalledAt(now);
    activation.setUpdatedAt(now);
    activation.setUpdatedBy(actor.userId());
    activationRepository.save(activation);

    if (actor.tenantId().equals(catalog.getScopeOwnerTenantId())) {
      catalog.setPlatformStatus(PlatformPluginStatus.UNINSTALLED.name());
      catalog.setUpdatedAt(now);
      catalog.setUpdatedBy(actor.userId());
      catalogRepository.save(catalog);
      extensionSupport.deleteExtensions(catalog.getPluginId());
    }

    recordAudit(
        catalog.getPluginId(),
        SCOPE_TENANT,
        actor.tenantId(),
        "UNINSTALL_TENANT",
        activation.getInstalledVersion(),
        current.name(),
        TenantActivationStatus.UNINSTALLED.name(),
        request == null ? null : PluginActorAccess.trimToNull(request.reason()),
        jsonSupport.toJson(preflight),
        actor.userId(),
        actor.operatorName(),
        now);
    return new OfflineMutation(
        activation.getManagedKey(),
        activation.getLifecycleGeneration(),
        toSingleTenantView(catalog, activation, actor.tenantId()));
  }

  @Override
  public TenantPluginView registerTenantLowCodeExtension(
      final RegisterLowCodeExtensionRequest request) {
    ActorScope actor = actorAccess.requireTenantAdmin();
    ActivationMutation mutation =
        inWriteTransaction(() -> commitRegisterTenantLowCodeExtension(actor, request));
    return syncActivatedResourceOutsideTx(actor.tenantId(), mutation);
  }

  private ActivationMutation commitRegisterTenantLowCodeExtension(
      final ActorScope actor, final RegisterLowCodeExtensionRequest request) {
    PluginCatalogView created = createLowCodePlugin(request, actor, actor.tenantId(), true);
    Instant now = clock.instant();
    PluginTenantActivationEntity activation = new PluginTenantActivationEntity();
    activation.setId(UUID.randomUUID().toString());
    activation.setTenantId(actor.tenantId());
    activation.setPluginId(created.pluginId());
    activation.setStatus(TenantActivationStatus.ACTIVE.name());
    activation.setInstalledVersion(created.currentVersion());
    activation.setActivatedAt(now);
    activation.setCreatedAt(now);
    activation.setUpdatedAt(now);
    activation.setCreatedBy(actor.userId());
    activation.setUpdatedBy(actor.userId());
    activationRepository.save(activation);

    recordAudit(
        created.pluginId(),
        SCOPE_TENANT,
        actor.tenantId(),
        "INSTALL_TENANT",
        created.currentVersion(),
        "AVAILABLE",
        TenantActivationStatus.ACTIVE.name(),
        "租户自助创建并启用低代码扩展包",
        null,
        actor.userId(),
        actor.operatorName(),
        now);
    PluginCatalogEntity catalog = requireCatalog(created.pluginId());
    return new ActivationMutation(
        catalog,
        activation,
        activation.getLifecycleGeneration() + 1L,
        toSingleTenantView(catalog, activation, actor.tenantId()));
  }

  private TenantPluginView syncActivatedResourceOutsideTx(
      final String tenantId, final ActivationMutation mutation) {
    if (resourceCoordinator == null) {
      return mutation.view();
    }
    Optional<PluginResourceCoordinator.ResourceBinding> bindingOpt =
        resourceCoordinator.activatePluginResource(
            tenantId, mutation.catalog(), mutation.nextGeneration());
    if (bindingOpt.isEmpty()) {
      return mutation.view();
    }
    PluginResourceCoordinator.ResourceBinding binding = bindingOpt.get();
    return inWriteTransaction(
        () -> {
          PluginTenantActivationEntity latest =
              activationRepository
                  .findByTenantIdAndPluginId(tenantId, mutation.catalog().getPluginId())
                  .orElse(mutation.activation());
          latest.setResourceId(binding.resourceId());
          latest.setResourceCode(binding.resourceCode());
          latest.setManagedKey(binding.managedKey());
          latest.setLifecycleGeneration(binding.lifecycleGeneration());
          activationRepository.save(latest);
          return toSingleTenantView(mutation.catalog(), latest, tenantId);
        });
  }

  private <T> T inWriteTransaction(final Supplier<T> action) {
    if (writeTx == null) {
      return action.get();
    }
    return writeTx.execute(status -> action.get());
  }

  private record ActivationMutation(
      PluginCatalogEntity catalog,
      PluginTenantActivationEntity activation,
      long nextGeneration,
      TenantPluginView view) {}

  private record OfflineMutation(
      @Nullable String managedKey, long lifecycleGeneration, TenantPluginView view) {}

  @Override
  @Transactional(readOnly = true)
  public List<PluginExtensionView> listActiveExtensionsForCurrentTenant(final ExtensionType type) {
    ActorScope actor = actorAccess.findCurrentTenantMember().orElse(null);
    if (actor == null) {
      return List.of();
    }
    List<PluginExtensionView> all =
        tenantQuerySupport.listActiveExtensionsForTenant(actor.tenantId(), type);
    if (actor.tenantElevated()) {
      return all;
    }
    Map<String, String> pluginResourceCodes =
        tenantQuerySupport.findActiveResourceCodesByPluginId(actor.tenantId());
    return all.stream()
        .filter(
            ext ->
                isExtensionAuthorizedForActor(
                    ext, actor, pluginResourceCodes.get(ext.pluginId())))
        .toList();
  }

  private static boolean isExtensionAuthorizedForActor(
      final PluginExtensionView ext,
      final ActorScope actor,
      final @Nullable String pluginResourceCode) {
    if (ext == null) {
      return false;
    }
    List<String> required = new ArrayList<>();
    String primary = PluginActorAccess.trimToNull(ext.requiredAuthority());
    if (primary != null) {
      required.add(primary);
    }
    Map<String, Object> descriptor = ext.descriptor() == null ? Map.of() : ext.descriptor();
    Object extraRaw = descriptor.get("requiredAuthorities");
    if (extraRaw instanceof List<?> list) {
      for (Object item : list) {
        String auth = item == null ? null : PluginActorAccess.trimToNull(String.valueOf(item));
        if (auth != null && !required.contains(auth)) {
          required.add(auth);
        }
      }
    }
    if (required.isEmpty()) {
      return pluginResourceCode == null || actor.authorities().contains(pluginResourceCode);
    }
    Object rawMatch = descriptor.get("authorityMatch");
    boolean matchAny = rawMatch instanceof String text && "ANY".equalsIgnoreCase(text.trim());
    if (matchAny) {
      for (String auth : required) {
        if (actor.authorities().contains(auth)) {
          return true;
        }
      }
      return false;
    }
    for (String auth : required) {
      if (!actor.authorities().contains(auth)) {
        return false;
      }
    }
    return true;
  }

  @Override
  @Transactional(readOnly = true)
  public List<String> listActivePluginIdsForCurrentTenant() {
    ActorScope actor = actorAccess.findCurrentTenantMember().orElse(null);
    if (actor == null) {
      return List.of();
    }
    return tenantQuerySupport.listActivePluginIdsForTenant(actor.tenantId());
  }

  @Override
  @Transactional(readOnly = true)
  public List<PluginRemoteManifestView> listActiveFrontendRemotes(final String tenantId) {
    String authorizedTenantId = actorAccess.resolveTenantForDiscovery(tenantId);
    if (authorizedTenantId == null) {
      return List.of();
    }
    return tenantQuerySupport.listActiveFrontendRemotesForTenant(authorizedTenantId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<PluginRemoteManifestView> listActiveFrontendRemotesForCurrentTenant() {
    ActorScope actor = actorAccess.findCurrentTenantMember().orElse(null);
    if (actor == null) {
      return List.of();
    }
    return tenantQuerySupport.listActiveFrontendRemotesForTenant(actor.tenantId());
  }

  @Override
  @Transactional(readOnly = true)
  public LowCodeManifestPreviewResponse previewPlatformLowCodePackage(
      final LowCodePackageBuildRequest request) {
    actorAccess.requirePlatformAdmin();
    return packageBuilder.previewLowCodePackage(null, true, request);
  }

  @Override
  @Transactional(readOnly = true)
  public BuiltPluginPackage buildPlatformLowCodePackage(final LowCodePackageBuildRequest request) {
    actorAccess.requirePlatformAdmin();
    return packageBuilder.buildLowCodePackageArchive(null, true, request);
  }

  @Override
  @Transactional(readOnly = true)
  public LowCodeManifestPreviewResponse previewTenantLowCodePackage(
      final LowCodePackageBuildRequest request) {
    ActorScope actor = actorAccess.requireTenantAdmin();
    return packageBuilder.previewLowCodePackage(actor.tenantId(), false, request);
  }

  @Override
  @Transactional(readOnly = true)
  public BuiltPluginPackage buildTenantLowCodePackage(final LowCodePackageBuildRequest request) {
    ActorScope actor = actorAccess.requireTenantAdmin();
    return packageBuilder.buildLowCodePackageArchive(actor.tenantId(), false, request);
  }

  // ---- Internal helpers ----

  private ValidatedFrontendRemote validateOptionalFrontendRemote(
      final PluginTier tier,
      final @Nullable String rawName,
      final @Nullable String rawEntry,
      final @Nullable String rawMfVersion,
      final @Nullable String rawIntegrity) {
    String trimmedName = PluginActorAccess.trimToNull(rawName);
    String trimmedEntry = PluginActorAccess.trimToNull(rawEntry);
    String trimmedIntegrity = PluginActorAccess.trimToNull(rawIntegrity);
    if (trimmedName == null && trimmedEntry == null) {
      if (trimmedIntegrity != null) {
        throw new PluginRegistryException(
            400,
            "PLUGIN_FRONTEND_REMOTE_INCOMPLETE",
            "plugin.error.frontendRemoteIncomplete",
            "配置前端远程模块完整性摘要时必须同时提供 frontendRemoteName 与 frontendRemoteEntry");
      }
      return new ValidatedFrontendRemote(null, null, null, null);
    }
    if (trimmedName == null || trimmedEntry == null) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_FRONTEND_REMOTE_INCOMPLETE",
          "plugin.error.frontendRemoteIncomplete",
          "配置前端远程模块时必须同时提供 frontendRemoteName 与 frontendRemoteEntry");
    }
    String safeName = endpointSafetyGuard.validateFrontendRemoteName(trimmedName);
    if (tier != PluginTier.NATIVE_COMPOSABLE
        && RESERVED_HOST_REMOTE_NAME.equalsIgnoreCase(safeName)) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_FRONTEND_REMOTE_NAME_RESERVED",
          "plugin.error.frontendRemoteNameInvalid",
          "前端远程模块名称 common 为宿主内置保留名称，禁止注册覆盖");
    }
    String safeEntry = endpointSafetyGuard.validateFrontendRemoteEntry(trimmedEntry);
    String safeMfVersion = endpointSafetyGuard.validateFrontendMfVersion(rawMfVersion);
    String safeIntegrity = endpointSafetyGuard.validateFrontendRemoteIntegrity(trimmedIntegrity);
    return new ValidatedFrontendRemote(safeName, safeEntry, safeMfVersion, safeIntegrity);
  }

  private @Nullable PluginManifestSpec currentActiveManifest(final String pluginId) {
    List<PluginVersionEntity> activeVersions = versionRepository.findByPluginIdAndActiveTrue(pluginId);
    if (activeVersions.isEmpty()) {
      return null;
    }
    return jsonSupport.parseManifest(activeVersions.get(0).getManifestJson());
  }

  private PluginCatalogView createLowCodePlugin(
      final RegisterLowCodeExtensionRequest request,
      final ActorScope actor,
      final @Nullable String scopeOwnerTenantId,
      final boolean enableImmediately) {
    final String validatedBundle =
        packageBuilder.validateLowCodeRegistration(
            scopeOwnerTenantId, scopeOwnerTenantId == null, request);
    String pluginId = PluginBuiltInCatalogDefaults.validatePluginId(request.pluginId());
    String version = PluginBuiltInCatalogDefaults.validateVersion(request.version());
    String name = PluginBuiltInCatalogDefaults.requireName(request.name());

    if (catalogRepository.findByPluginId(pluginId).isPresent()) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_ALREADY_EXISTS",
          "plugin.error.pluginAlreadyExists",
          scopeOwnerTenantId == null
              ? "扩展包标识已存在: " + pluginId
              : "扩展包标识不可用，请更换其他命名空间标识");
    }

    PluginManifestSpec manifest =
        new PluginManifestSpec(
            PluginRegistryModels.SCHEMA_VERSION,
            pluginId,
            version,
            PluginTier.LOWCODE_PACK,
            name,
            request.nameLocalization(),
            PluginActorAccess.trimToNull(request.summary()),
            request.summaryLocalization(),
            scopeOwnerTenantId == null ? "Platform Low-Code Studio" : "Tenant Low-Code Studio",
            PluginActorAccess.trimToNull(request.icon()),
            null,
            List.of("app-form"),
            List.of(SCOPE_TENANT),
            null,
            null,
            null,
            null,
            null,
            null,
            request.extensions(),
            UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
            PluginRegistryModels.DEFAULT_PURGE_AFTER_DAYS,
            Boolean.TRUE);

    Instant now = clock.instant();
    PlatformPluginStatus status =
        enableImmediately ? PlatformPluginStatus.ENABLED : PlatformPluginStatus.INSTALLED;
    PluginCatalogEntity catalog =
        buildCatalogEntity(manifest, status, scopeOwnerTenantId, false, actor.userId(), now);
    catalogRepository.save(catalog);
    saveVersionRecord(
        pluginId,
        version,
        manifest,
        jsonSupport.toCanonicalManifestJson(manifest),
        validatedBundle,
        null,
        null,
        null,
        false,
        true,
        actor.userId(),
        now);
    extensionSupport.replaceExtensions(
        pluginId,
        version,
        scopeOwnerTenantId,
        manifest.extensions(),
        status == PlatformPluginStatus.ENABLED,
        now);

    recordAudit(
        pluginId,
        scopeOwnerTenantId == null ? SCOPE_PLATFORM : SCOPE_TENANT,
        scopeOwnerTenantId,
        "REGISTER_LOWCODE",
        version,
        null,
        status.name(),
        "注册声明式低代码扩展包: " + name,
        null,
        actor.userId(),
        actor.operatorName(),
        now);
    return toCatalogView(catalog);
  }

  private PluginPreflightResult buildPlatformPreflight(final PluginCatalogEntity catalog) {
    List<PluginPreflightItem> items = new ArrayList<>();
    List<PluginTenantActivationEntity> activeTenants =
        activationRepository.findByPluginIdAndStatus(
            catalog.getPluginId(), TenantActivationStatus.ACTIVE.name());
    if (!activeTenants.isEmpty()) {
      items.add(
          PluginPreflightItem.blocker(
              "TENANT_ACTIVATION",
              catalog.getPluginId(),
              catalog.getName(),
              "仍有 " + activeTenants.size() + " 个租户处于启用状态，请先引导租户停用或卸载后再执行平台卸载"));
    }
    collectGuardFindings(catalog, null, items);
    items.add(archivePolicyInfo(catalog));
    boolean hasBlockers = items.stream().anyMatch(PluginPreflightItem::isBlocker);
    return new PluginPreflightResult(!hasBlockers, hasBlockers, items);
  }

  private PluginPreflightResult buildTenantPreflight(
      final PluginCatalogEntity catalog, final String tenantId) {
    List<PluginPreflightItem> items = new ArrayList<>();
    collectGuardFindings(catalog, tenantId, items);
    items.add(archivePolicyInfo(catalog));
    boolean hasBlockers = items.stream().anyMatch(PluginPreflightItem::isBlocker);
    return new PluginPreflightResult(!hasBlockers, hasBlockers, items);
  }

  private void collectGuardFindings(
      final PluginCatalogEntity catalog,
      final String tenantId,
      final List<PluginPreflightItem> target) {
    if (!catalog.isActiveReferenceGuard()) {
      return;
    }
    UninstallPolicyMode policyMode = UninstallPolicyMode.valueOf(catalog.getUninstallPolicyMode());
    for (PluginUninstallGuard guard : resolveUninstallGuards()) {
      if (guard == null || !catalog.getPluginId().equals(guard.pluginId())) {
        continue;
      }
      try {
        List<PluginPreflightItem> guardItems = guard.inspectUninstall(tenantId);
        if (guardItems != null) {
          for (PluginPreflightItem item : guardItems) {
            if (item == null) {
              continue;
            }
            if (policyMode == UninstallPolicyMode.STRICT_BLOCK
                && PluginPreflightItem.SEVERITY_WARN.equals(item.severity())) {
              target.add(
                  PluginPreflightItem.blocker(
                      item.targetType(), item.targetId(), item.targetName(), item.message()));
            } else {
              target.add(item);
            }
          }
        }
      } catch (RuntimeException ex) {
        LOG.warn(
            "Uninstall guard {} failed for plugin {}: {}",
            guard.getClass().getSimpleName(),
            catalog.getPluginId(),
            ex.getMessage());
        target.add(
            PluginPreflightItem.blocker(
                "UNINSTALL_GUARD",
                guard.getClass().getSimpleName(),
                catalog.getName(),
                "卸载影响面守卫检查异常，已阻断卸载以保护数据一致性"));
      }
    }
  }

  private static PluginPreflightItem archivePolicyInfo(final PluginCatalogEntity catalog) {
    UninstallPolicyMode policyMode = UninstallPolicyMode.valueOf(catalog.getUninstallPolicyMode());
    String detail =
        policyMode == UninstallPolicyMode.ARCHIVE_AND_DEGRADE
            ? "卸载策略 ARCHIVE_AND_DEGRADE：保留历史归档快照，已提交单据按只读摘要降级展示，冷静期 "
                + catalog.getAllowPurgeAfterDays()
                + " 天"
            : "卸载策略 STRICT_BLOCK：存在任何未清理引用时将阻止卸载";
    return PluginPreflightItem.info("UNINSTALL_POLICY", catalog.getPluginId(), catalog.getName(), detail);
  }

  private static PluginRegistryException buildUninstallBlockedException(
      final PluginPreflightResult preflight) {
    long blockerCount = preflight.items().stream().filter(PluginPreflightItem::isBlocker).count();
    String firstReason =
        preflight.items().stream()
            .filter(PluginPreflightItem::isBlocker)
            .map(PluginPreflightItem::message)
            .findFirst()
            .orElse("存在在途阻塞引用");
    return new PluginRegistryException(
        409,
        "PLUGIN_UNINSTALL_BLOCKED",
        "plugin.error.uninstallBlocked",
        "存在 " + blockerCount + " 项阻塞引用，无法卸载插件: " + firstReason);
  }

  private List<PluginUninstallGuard> resolveUninstallGuards() {
    if (staticUninstallGuards != null) {
      return staticUninstallGuards;
    }
    if (uninstallGuardProvider == null) {
      return List.of();
    }
    return uninstallGuardProvider.orderedStream().toList();
  }

  private PluginCatalogEntity buildCatalogEntity(
      final PluginManifestSpec manifest,
      final PlatformPluginStatus status,
      final String scopeOwnerTenantId,
      final boolean builtIn,
      final String operatorId,
      final Instant now) {
    PluginCatalogEntity entity = new PluginCatalogEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setPluginId(manifest.pluginId().trim());
    entity.setTier(manifest.tier().name());
    entity.setPlatformStatus(status.name());
    entity.setScopeOwnerTenantId(scopeOwnerTenantId);
    entity.setBuiltIn(builtIn);
    entity.setCreatedAt(now);
    entity.setCreatedBy(operatorId);
    applyManifestMetadata(entity, manifest, now, operatorId);
    return entity;
  }

  private void applyManifestMetadata(
      final PluginCatalogEntity entity,
      final PluginManifestSpec manifest,
      final Instant now,
      final String operatorId) {
    entity.setName(manifest.name().trim());
    entity.setNameLocalizationJson(jsonSupport.toJson(manifest.nameLocalization()));
    entity.setSummary(PluginActorAccess.trimToNull(manifest.summary()));
    entity.setSummaryLocalizationJson(jsonSupport.toJson(manifest.summaryLocalization()));
    entity.setVendor(PluginActorAccess.trimToNull(manifest.vendor()));
    entity.setIcon(PluginActorAccess.trimToNull(manifest.icon()));
    entity.setCurrentVersion(manifest.version().trim());
    entity.setModuleId(PluginActorAccess.trimToNull(manifest.moduleId()));
    entity.setHttpNamespace(PluginActorAccess.trimToNull(manifest.httpNamespace()));
    entity.setRemoteEndpoint(PluginActorAccess.trimToNull(manifest.remoteEndpoint()));
    entity.setFrontendRemoteName(PluginActorAccess.trimToNull(manifest.frontendRemoteName()));
    entity.setFrontendRemoteEntry(PluginActorAccess.trimToNull(manifest.frontendRemoteEntry()));
    entity.setFrontendRemoteVersion(PluginActorAccess.trimToNull(manifest.frontendRemoteVersion()));
    entity.setMinPlatformVersion(PluginActorAccess.trimToNull(manifest.minPlatformVersion()));
    entity.setRequiredModulesJson(jsonSupport.toJson(manifest.requiredModules()));
    entity.setScopesJson(jsonSupport.toJson(manifest.scopes()));
    entity.setUninstallPolicyMode(manifest.uninstallPolicyMode().name());
    entity.setAllowPurgeAfterDays(manifest.allowPurgeAfterDays());
    entity.setActiveReferenceGuard(Boolean.TRUE.equals(manifest.activeReferenceGuard()));
    entity.setUpdatedAt(now);
    entity.setUpdatedBy(operatorId);
  }

  private void saveVersionRecord(
      final String pluginId,
      final String version,
      final PluginManifestSpec manifest,
      final String manifestJson,
      final String bundleJson,
      final String packageFilename,
      final String packageSha256,
      final Long packageSizeBytes,
      final boolean checksumVerified,
      final boolean active,
      final String operatorId,
      final Instant now) {
    PluginVersionEntity entity = new PluginVersionEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setPluginId(pluginId);
    entity.setPluginVersion(version);
    entity.setSchemaVersion(manifest.schemaVersion());
    entity.setManifestJson(manifestJson);
    entity.setBundleJson(bundleJson);
    entity.setPackageFilename(packageFilename);
    entity.setPackageSha256(packageSha256);
    entity.setPackageSizeBytes(packageSizeBytes);
    entity.setChecksumVerified(checksumVerified);
    entity.setActive(active);
    entity.setCreatedAt(now);
    entity.setCreatedBy(operatorId);
    versionRepository.save(entity);
  }

  private void deactivatePriorVersions(final String pluginId) {
    List<PluginVersionEntity> activeVersions = versionRepository.findByPluginIdAndActiveTrue(pluginId);
    if (!activeVersions.isEmpty()) {
      for (PluginVersionEntity prior : activeVersions) {
        prior.setActive(false);
      }
      versionRepository.saveAll(activeVersions);
    }
  }

  private List<ExtensionDeclaration> currentExtensionDeclarations(final String pluginId) {
    return extensionRepository.findByPluginIdOrdered(pluginId).stream()
        .map(
            e ->
                new ExtensionDeclaration(
                    ExtensionType.valueOf(e.getExtensionType()),
                    e.getExtensionKey(),
                    e.getExtensionVersion(),
                    e.getTitle(),
                    e.getDescription(),
                    e.getRequiredAuthority(),
                    e.getRemoteComponent(),
                    jsonSupport.parseObjectMap(e.getDescriptorJson())))
        .toList();
  }

  private void recordAudit(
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
      final Instant now) {
    PluginLifecycleAuditEntity audit = new PluginLifecycleAuditEntity();
    audit.setId(UUID.randomUUID().toString());
    audit.setPluginId(pluginId);
    audit.setScopeType(scopeType);
    audit.setTenantId(tenantId);
    audit.setAction(action);
    audit.setPluginVersion(version);
    audit.setPreviousStatus(previousStatus);
    audit.setTargetStatus(targetStatus);
    audit.setReason(reason);
    audit.setPreflightSnapshotJson(preflightSnapshotJson);
    audit.setOperatorId(operatorId);
    audit.setOperatorName(operatorName);
    audit.setCreatedAt(now);
    auditRepository.save(audit);
  }

  private PluginCatalogEntity requireCatalog(final String pluginId) {
    String normalized = PluginActorAccess.trimToNull(pluginId);
    if (normalized == null) {
      throw new PluginRegistryException(
          404, "PLUGIN_NOT_FOUND", "plugin.error.pluginNotFound", "插件标识不能为空");
    }
    return catalogRepository
        .findByPluginId(normalized)
        .orElseThrow(
            () ->
                new PluginRegistryException(
                    404,
                    "PLUGIN_NOT_FOUND",
                    "plugin.error.pluginNotFound",
                    "未找到指定插件: " + normalized));
  }

  private PluginCatalogEntity requireVisibleCatalogForTenant(
      final String pluginId, final String tenantId) {
    PluginCatalogEntity catalog = requireCatalog(pluginId);
    if (catalog.getScopeOwnerTenantId() != null
        && !tenantId.equals(catalog.getScopeOwnerTenantId())) {
      throw new PluginRegistryException(
          404, "PLUGIN_NOT_FOUND", "plugin.error.pluginNotFound", "未找到指定插件: " + pluginId);
    }
    return catalog;
  }

  private PluginTenantActivationEntity requireTenantActivation(
      final String tenantId, final String pluginId) {
    return activationRepository
        .findByTenantIdAndPluginId(tenantId, pluginId)
        .orElseThrow(
            () ->
                new PluginRegistryException(
                    404,
                    "PLUGIN_NOT_INSTALLED_FOR_TENANT",
                    "plugin.error.notInstalledForTenant",
                    "当前工作空间尚未安装插件: " + pluginId));
  }

  private PluginCatalogView toCatalogView(final PluginCatalogEntity catalog) {
    long activeTenants =
        activationRepository.countByPluginIdAndStatus(
            catalog.getPluginId(), TenantActivationStatus.ACTIVE.name());
    List<PluginExtensionIndexEntity> extensions =
        extensionRepository.findByPluginIdOrdered(catalog.getPluginId());
    List<PluginVersionEntity> versions =
        versionRepository.findByPluginIdOrdered(catalog.getPluginId());
    return viewMapper.toCatalogView(catalog, activeTenants, extensions, versions);
  }

  private List<PluginCatalogView> mapCatalogViews(final List<PluginCatalogEntity> catalogs) {
    if (catalogs.isEmpty()) {
      return List.of();
    }
    List<String> pluginIds = catalogs.stream().map(PluginCatalogEntity::getPluginId).toList();
    Map<String, List<PluginExtensionIndexEntity>> extMap =
        extensionRepository.findByPluginIdInOrdered(pluginIds).stream()
            .collect(Collectors.groupingBy(PluginExtensionIndexEntity::getPluginId));
    Map<String, List<PluginVersionEntity>> verMap =
        versionRepository.findByPluginIdInOrdered(pluginIds).stream()
            .collect(Collectors.groupingBy(PluginVersionEntity::getPluginId));
    Map<String, Long> activeTenantCounts = new LinkedHashMap<>();
    for (Object[] row :
        activationRepository.countByPluginIdInAndStatus(
            pluginIds, TenantActivationStatus.ACTIVE.name())) {
      if (row != null && row.length >= 2 && row[0] instanceof String pid && row[1] instanceof Number cnt) {
        activeTenantCounts.put(pid, cnt.longValue());
      }
    }
    List<PluginCatalogView> views = new ArrayList<>(catalogs.size());
    for (PluginCatalogEntity catalog : catalogs) {
      long activeTenants = activeTenantCounts.getOrDefault(catalog.getPluginId(), 0L);
      views.add(
          viewMapper.toCatalogView(
              catalog,
              activeTenants,
              extMap.getOrDefault(catalog.getPluginId(), List.of()),
              verMap.getOrDefault(catalog.getPluginId(), List.of())));
    }
    return views;
  }

  private static Sort resolveAuditSort(final Sort requestedSort) {
    if (requestedSort == null || requestedSort.isUnsorted()) {
      return Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
    }
    List<Sort.Order> orders = new ArrayList<>();
    boolean hasIdOrder = false;
    for (Sort.Order order : requestedSort) {
      String mapped = AUDIT_SORT_FIELDS.get(order.getProperty());
      if (mapped == null) {
        throw new InvalidQueryException("Unsupported audit sort field: " + order.getProperty());
      }
      if ("id".equals(mapped)) {
        hasIdOrder = true;
      }
      orders.add(new Sort.Order(order.getDirection(), mapped));
    }
    if (!hasIdOrder) {
      orders.add(Sort.Order.desc("id"));
    }
    return Sort.by(orders);
  }

  private static Specification<PluginLifecycleAuditEntity> buildAuditSpecification(
      final @Nullable Map<String, String> filters) {
    Map<String, String> active = new LinkedHashMap<>();
    if (filters != null) {
      filters.forEach(
          (rawKey, rawValue) -> {
            String key = PluginActorAccess.trimToNull(rawKey);
            String value = PluginActorAccess.trimToNull(rawValue);
            if (key == null || value == null || AUDIT_EXCLUDED_PARAMS.contains(key)) {
              return;
            }
            active.put(key, value);
          });
    }
    if (active.isEmpty()) {
      return (root, query, cb) -> cb.conjunction();
    }
    QueryDocument.validateBudget(active);
    List<QueryDocument.Node> structuredNodes = new ArrayList<>();
    List<Map.Entry<String, FilterCondition>> simpleConditions = new ArrayList<>();
    for (Map.Entry<String, String> entry : active.entrySet()) {
      String key = entry.getKey();
      String value = entry.getValue();
      if (QueryDocument.PARAMETER.equals(key)) {
        QueryDocument.Node node = QueryDocument.parse(value).where();
        validateAuditNode(node);
        structuredNodes.add(node);
        continue;
      }
      String viewField = AUDIT_FILTER_ALIASES.getOrDefault(key, key);
      String entityField = AUDIT_SORT_FIELDS.get(viewField);
      if (entityField == null) {
        throw new InvalidQueryException("Unsupported audit filter field: " + key);
      }
      if (value.startsWith("{")) {
        QueryDocument.Node node = QueryDocument.parse(value).where();
        if (!node.children().isEmpty() || node.field() == null) {
          throw new InvalidQueryException("Invalid column filter for audit field: " + key);
        }
        String nodeViewField = AUDIT_FILTER_ALIASES.getOrDefault(node.field(), node.field());
        if (!viewField.equals(nodeViewField)) {
          throw new InvalidQueryException("Invalid column filter for audit field: " + key);
        }
        validateAuditNode(node);
        structuredNodes.add(node);
        continue;
      }
      FilterCondition condition = parseAuditFilterCondition(value);
      QueryCapabilities.require(
          PluginLifecycleAuditView.class, viewField, condition.operator(), false);
      simpleConditions.add(Map.entry(entityField, condition));
    }
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>(structuredNodes.size() + simpleConditions.size());
      for (QueryDocument.Node node : structuredNodes) {
        predicates.add(compileAuditNode(cb, root, node));
      }
      for (Map.Entry<String, FilterCondition> conditionEntry : simpleConditions) {
        predicates.add(
            QueryPredicates.build(
                cb,
                root.get(conditionEntry.getKey()),
                conditionEntry.getValue(),
                EscapeCharacter.DEFAULT,
                20));
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }

  private static void validateAuditNode(final QueryDocument.Node node) {
    switch (node.op()) {
      case "and", "or" -> node.children().forEach(PluginManagementServiceImpl::validateAuditNode);
      case "not" -> {
        if (node.children().isEmpty()) {
          throw new InvalidQueryException("Invalid audit negation query");
        }
        validateAuditNode(node.children().getFirst());
      }
      case "exists" -> throw new InvalidQueryException("Unsupported audit relation query");
      default -> {
        String rawField = node.field();
        if (rawField == null || rawField.isBlank()) {
          throw new InvalidQueryException("Unsupported audit filter field: " + rawField);
        }
        String viewField = AUDIT_FILTER_ALIASES.getOrDefault(rawField, rawField);
        if (!AUDIT_SORT_FIELDS.containsKey(viewField)) {
          throw new InvalidQueryException("Unsupported audit filter field: " + rawField);
        }
        QueryCapabilities.require(PluginLifecycleAuditView.class, viewField, node.op(), false);
      }
    }
  }

  private static Predicate compileAuditNode(
      final CriteriaBuilder cb,
      final Root<PluginLifecycleAuditEntity> root,
      final QueryDocument.Node node) {
    return switch (node.op()) {
      case "and" ->
          cb.and(
              node.children().stream()
                  .map(child -> compileAuditNode(cb, root, child))
                  .toArray(Predicate[]::new));
      case "or" ->
          cb.or(
              node.children().stream()
                  .map(child -> compileAuditNode(cb, root, child))
                  .toArray(Predicate[]::new));
      case "not" -> {
        if (node.children().isEmpty()) {
          throw new InvalidQueryException("Invalid audit negation query");
        }
        yield cb.not(compileAuditNode(cb, root, node.children().getFirst()));
      }
      default -> {
        String rawField = node.field();
        if (rawField == null) {
          throw new InvalidQueryException("Unsupported audit filter field: null");
        }
        String viewField = AUDIT_FILTER_ALIASES.getOrDefault(rawField, rawField);
        String entityField = AUDIT_SORT_FIELDS.get(viewField);
        if (entityField == null) {
          throw new InvalidQueryException("Unsupported audit filter field: " + rawField);
        }
        yield QueryPredicates.build(cb, root.get(entityField), node);
      }
    };
  }

  private static FilterCondition parseAuditFilterCondition(final String value) {
    if ("is:null".equals(value) || "is:not:null".equals(value)) {
      return FilterCondition.parse(value);
    }
    for (String operator : FilterCondition.OPERATORS) {
      if (value.startsWith(operator + ":")) {
        return FilterCondition.parse(value);
      }
    }
    return new FilterCondition("equals", value);
  }

  private static @Nullable Boolean parseOptionalBoolean(final @Nullable String raw) {
    String trimmed = PluginActorAccess.trimToNull(raw);
    if (trimmed == null) {
      return null;
    }
    if ("true".equalsIgnoreCase(trimmed) || "equals:true".equalsIgnoreCase(trimmed)) {
      return Boolean.TRUE;
    }
    if ("false".equalsIgnoreCase(trimmed) || "equals:false".equalsIgnoreCase(trimmed)) {
      return Boolean.FALSE;
    }
    throw new InvalidQueryException("Invalid boolean filter value for installed");
  }

  private static boolean matchesTenantKeyword(
      final TenantPluginView view, final @Nullable String keyword) {
    if (keyword == null) {
      return true;
    }
    return containsIgnoreCase(view.pluginId(), keyword)
        || containsIgnoreCase(view.name(), keyword)
        || containsIgnoreCase(view.summary(), keyword)
        || containsIgnoreCase(view.vendor(), keyword);
  }

  private static boolean matchesInstalledFilter(
      final TenantPluginView view, final @Nullable Boolean installedFilter) {
    if (installedFilter == null) {
      return true;
    }
    boolean isInstalled =
        view.activationStatus() != null
            && view.activationStatus() != TenantActivationStatus.UNINSTALLED;
    return installedFilter.booleanValue() == isInstalled;
  }

  private TenantPluginView toSingleTenantView(
      final PluginCatalogEntity catalog,
      final PluginTenantActivationEntity activation,
      final String tenantId) {
    List<PluginExtensionIndexEntity> extensions =
        extensionRepository.findByPluginIdOrdered(catalog.getPluginId());
    return viewMapper.toTenantPluginView(catalog, activation, extensions, tenantId);
  }

  private static String normalizeKeyword(final String keyword) {
    String trimmed = PluginActorAccess.trimToNull(keyword);
    return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
  }

  private static boolean matchesKeyword(final PluginCatalogEntity entity, final String keyword) {
    if (keyword == null) {
      return true;
    }
    return containsIgnoreCase(entity.getPluginId(), keyword)
        || containsIgnoreCase(entity.getName(), keyword)
        || containsIgnoreCase(entity.getSummary(), keyword)
        || containsIgnoreCase(entity.getVendor(), keyword);
  }

  private static boolean containsIgnoreCase(final String field, final String loweredKeyword) {
    return field != null && field.toLowerCase(Locale.ROOT).contains(loweredKeyword);
  }

  private record ValidatedFrontendRemote(
      @Nullable String name,
      @Nullable String entry,
      @Nullable String mfVersion,
      @Nullable String integrity) {}
}
