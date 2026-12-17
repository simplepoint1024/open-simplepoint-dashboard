package org.simplepoint.plugin.registry.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.registry.api.entity.PluginCatalogEntity;
import org.simplepoint.plugin.registry.api.entity.PluginLifecycleAuditEntity;
import org.simplepoint.plugin.registry.api.entity.PluginVersionEntity;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PlatformPluginStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginManifestSpec;
import org.simplepoint.plugin.registry.api.spi.PluginCatalogContributor;
import org.simplepoint.plugin.registry.repository.PluginCatalogRepository;
import org.simplepoint.plugin.registry.repository.PluginLifecycleAuditRepository;
import org.simplepoint.plugin.registry.repository.PluginVersionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Concurrency-safe, idempotent synchronizer for built-in Tier 1 plugin manifests.
 *
 * <p>Runs each built-in manifest upsert inside an isolated {@code REQUIRES_NEW} writable
 * transaction serialized by an in-JVM lock and hardened against cross-node unique-key races so
 * startup seeding and cold-start read/install paths never fail with HTTP 409 or read-only
 * transaction errors.
 */
@Component
class PluginBuiltInCatalogSynchronizer {

  private static final Logger LOG =
      LoggerFactory.getLogger(PluginBuiltInCatalogSynchronizer.class);

  private static final String SCOPE_PLATFORM = "PLATFORM";

  private final PluginCatalogRepository catalogRepository;
  private final PluginVersionRepository versionRepository;
  private final PluginLifecycleAuditRepository auditRepository;
  private final PluginExtensionIndexSupport extensionSupport;
  private final PluginJsonSupport jsonSupport;
  private final @Nullable ObjectProvider<PluginCatalogContributor> contributorProvider;
  private final @Nullable List<PluginCatalogContributor> staticContributors;
  private final @Nullable TransactionTemplate requiresNewTx;
  private final Clock clock;
  private final Object syncLock = new Object();
  private volatile boolean builtInSynced;

  @Autowired
  PluginBuiltInCatalogSynchronizer(
      final PluginCatalogRepository catalogRepository,
      final PluginVersionRepository versionRepository,
      final PluginLifecycleAuditRepository auditRepository,
      final PluginExtensionIndexSupport extensionSupport,
      final PluginJsonSupport jsonSupport,
      final ObjectProvider<PluginCatalogContributor> contributorProvider,
      @Autowired(required = false) @Nullable final PlatformTransactionManager transactionManager) {
    this(
        catalogRepository,
        versionRepository,
        auditRepository,
        extensionSupport,
        jsonSupport,
        contributorProvider,
        null,
        transactionManager,
        Clock.systemUTC());
  }

  PluginBuiltInCatalogSynchronizer(
      final PluginCatalogRepository catalogRepository,
      final PluginVersionRepository versionRepository,
      final PluginLifecycleAuditRepository auditRepository,
      final PluginExtensionIndexSupport extensionSupport,
      final PluginJsonSupport jsonSupport,
      final List<PluginCatalogContributor> staticContributors,
      final @Nullable PlatformTransactionManager transactionManager,
      final Clock clock) {
    this(
        catalogRepository,
        versionRepository,
        auditRepository,
        extensionSupport,
        jsonSupport,
        null,
        staticContributors == null ? List.of() : List.copyOf(staticContributors),
        transactionManager,
        clock == null ? Clock.systemUTC() : clock);
  }

  private PluginBuiltInCatalogSynchronizer(
      final PluginCatalogRepository catalogRepository,
      final PluginVersionRepository versionRepository,
      final PluginLifecycleAuditRepository auditRepository,
      final PluginExtensionIndexSupport extensionSupport,
      final PluginJsonSupport jsonSupport,
      final @Nullable ObjectProvider<PluginCatalogContributor> contributorProvider,
      final @Nullable List<PluginCatalogContributor> staticContributors,
      final @Nullable PlatformTransactionManager transactionManager,
      final Clock clock) {
    this.catalogRepository = catalogRepository;
    this.versionRepository = versionRepository;
    this.auditRepository = auditRepository;
    this.extensionSupport = extensionSupport;
    this.jsonSupport = jsonSupport;
    this.contributorProvider = contributorProvider;
    this.staticContributors = staticContributors;
    if (transactionManager == null) {
      this.requiresNewTx = null;
    } else {
      TransactionTemplate template = new TransactionTemplate(transactionManager);
      template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
      template.setReadOnly(false);
      this.requiresNewTx = template;
    }
    this.clock = clock;
  }

  /** Ensures built-in manifests are synchronized at least once without concurrent cold-start 409s. */
  void ensureSynced() {
    if (builtInSynced) {
      return;
    }
    synchronized (syncLock) {
      if (builtInSynced) {
        return;
      }
      syncInternal();
    }
  }

  /** Forces an explicit idempotent synchronization pass (used on startup and admin sync action). */
  void syncNow() {
    synchronized (syncLock) {
      syncInternal();
    }
  }

  /** Resets the in-memory sync marker (test support when resetting an in-memory database). */
  void resetSyncedForTest() {
    synchronized (syncLock) {
      builtInSynced = false;
    }
  }

  private void syncInternal() {
    List<PluginManifestSpec> manifests = collectBuiltInManifests();
    for (PluginManifestSpec manifest : manifests) {
      try {
        if (requiresNewTx != null) {
          requiresNewTx.executeWithoutResult(status -> syncSingleManifest(manifest));
        } else {
          syncSingleManifest(manifest);
        }
      } catch (DataIntegrityViolationException concurrent) {
        LOG.debug(
            "Built-in plugin '{}' was synchronized concurrently by another node: {}",
            manifest.pluginId(),
            concurrent.getMessage());
      }
    }
    builtInSynced = true;
  }

  private void syncSingleManifest(final PluginManifestSpec manifest) {
    String pluginId = PluginBuiltInCatalogDefaults.validatePluginId(manifest.pluginId());
    String version = PluginBuiltInCatalogDefaults.validateVersion(manifest.version());
    Instant now = clock.instant();
    Optional<PluginCatalogEntity> existingOpt = catalogRepository.findByPluginId(pluginId);
    if (existingOpt.isEmpty()) {
      PluginCatalogEntity catalog = buildCatalogEntity(manifest, now);
      catalogRepository.save(catalog);
      saveVersionRecord(pluginId, version, manifest, now);
      extensionSupport.replaceExtensions(
          pluginId, version, null, manifest.extensions(), true, now);
      recordSyncAudit(pluginId, version, now);
      catalogRepository.flush();
    } else {
      PluginCatalogEntity existing = existingOpt.get();
      if (versionRepository.findByPluginIdAndPluginVersion(pluginId, version).isEmpty()) {
        deactivatePriorVersions(pluginId);
        saveVersionRecord(pluginId, version, manifest, now);
        applyManifestMetadata(existing, manifest, now);
        catalogRepository.save(existing);
        boolean extEnabled =
            PlatformPluginStatus.ENABLED.name().equals(existing.getPlatformStatus());
        extensionSupport.replaceExtensions(
            pluginId, version, null, manifest.extensions(), extEnabled, now);
        catalogRepository.flush();
      }
    }
  }

  private List<PluginManifestSpec> collectBuiltInManifests() {
    Map<String, PluginManifestSpec> byId = new LinkedHashMap<>();
    for (PluginCatalogContributor contributor : resolveContributors()) {
      if (contributor != null && contributor.manifest() != null) {
        PluginManifestSpec spec = contributor.manifest();
        if (spec.pluginId() != null && !spec.pluginId().isBlank()) {
          byId.put(spec.pluginId().trim(), spec);
        }
      }
    }
    byId.putIfAbsent(
        PluginBuiltInCatalogDefaults.BUILTIN_INVOICE_PLUGIN_ID,
        PluginBuiltInCatalogDefaults.defaultInvoiceManifest());
    return new ArrayList<>(byId.values());
  }

  private List<PluginCatalogContributor> resolveContributors() {
    if (staticContributors != null) {
      return staticContributors;
    }
    if (contributorProvider == null) {
      return List.of();
    }
    return contributorProvider.orderedStream().toList();
  }

  private PluginCatalogEntity buildCatalogEntity(
      final PluginManifestSpec manifest, final Instant now) {
    PluginCatalogEntity entity = new PluginCatalogEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setPluginId(manifest.pluginId().trim());
    entity.setTier(manifest.tier().name());
    entity.setPlatformStatus(PlatformPluginStatus.ENABLED.name());
    entity.setScopeOwnerTenantId(null);
    entity.setBuiltIn(true);
    entity.setCreatedAt(now);
    entity.setCreatedBy("system");
    applyManifestMetadata(entity, manifest, now);
    return entity;
  }

  private void applyManifestMetadata(
      final PluginCatalogEntity entity, final PluginManifestSpec manifest, final Instant now) {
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
    entity.setUpdatedBy("system");
  }

  private void saveVersionRecord(
      final String pluginId,
      final String version,
      final PluginManifestSpec manifest,
      final Instant now) {
    PluginVersionEntity entity = new PluginVersionEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setPluginId(pluginId);
    entity.setPluginVersion(version);
    entity.setSchemaVersion(manifest.schemaVersion());
    entity.setManifestJson(jsonSupport.toCanonicalManifestJson(manifest));
    entity.setBundleJson(null);
    entity.setPackageFilename(null);
    entity.setPackageSha256(null);
    entity.setPackageSizeBytes(null);
    entity.setChecksumVerified(false);
    entity.setActive(true);
    entity.setCreatedAt(now);
    entity.setCreatedBy("system");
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

  private void recordSyncAudit(
      final String pluginId, final String version, final Instant now) {
    PluginLifecycleAuditEntity audit = new PluginLifecycleAuditEntity();
    audit.setId(UUID.randomUUID().toString());
    audit.setPluginId(pluginId);
    audit.setScopeType(SCOPE_PLATFORM);
    audit.setTenantId(null);
    audit.setAction("SYNC_BUILTIN");
    audit.setPluginVersion(version);
    audit.setPreviousStatus(null);
    audit.setTargetStatus(PlatformPluginStatus.ENABLED.name());
    audit.setReason("自动发现并注册平台内置原生插件");
    audit.setPreflightSnapshotJson(null);
    audit.setOperatorId("system");
    audit.setOperatorName("System Bootstrap");
    audit.setCreatedAt(now);
    auditRepository.save(audit);
  }
}
