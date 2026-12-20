package org.simplepoint.plugin.registry.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.entity.PluginCatalogEntity;
import org.simplepoint.plugin.registry.api.entity.PluginExtensionIndexEntity;
import org.simplepoint.plugin.registry.api.entity.PluginTenantActivationEntity;
import org.simplepoint.plugin.registry.api.entity.PluginVersionEntity;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PlatformPluginStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginExtensionView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteExposeView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteManifestView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantActivationStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginView;
import org.simplepoint.plugin.registry.repository.PluginCatalogRepository;
import org.simplepoint.plugin.registry.repository.PluginExtensionIndexRepository;
import org.simplepoint.plugin.registry.repository.PluginTenantActivationRepository;
import org.simplepoint.plugin.registry.repository.PluginVersionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Shared read-only tenant activation and extension discovery queries reused by both {@link
 * PluginManagementServiceImpl} and {@link PluginRegistryPortImpl}.
 */
@Component
class PluginTenantQuerySupport {

  private static final Logger LOG = LoggerFactory.getLogger(PluginTenantQuerySupport.class);
  private static final String SCOPE_TENANT = "TENANT";
  private static final String BUILTIN_HOST_REMOTE_NAME = "common";

  private final PluginCatalogRepository catalogRepository;
  private final PluginVersionRepository versionRepository;
  private final PluginExtensionIndexRepository extensionRepository;
  private final PluginTenantActivationRepository activationRepository;
  private final PluginCatalogViewMapper viewMapper;
  private final PluginEndpointSafetyGuard endpointSafetyGuard;
  private final PluginJsonSupport jsonSupport;

  PluginTenantQuerySupport(
      final PluginCatalogRepository catalogRepository,
      final PluginVersionRepository versionRepository,
      final PluginExtensionIndexRepository extensionRepository,
      final PluginTenantActivationRepository activationRepository,
      final PluginCatalogViewMapper viewMapper,
      final PluginEndpointSafetyGuard endpointSafetyGuard,
      final PluginJsonSupport jsonSupport) {
    this.catalogRepository = catalogRepository;
    this.versionRepository = versionRepository;
    this.extensionRepository = extensionRepository;
    this.activationRepository = activationRepository;
    this.viewMapper = viewMapper;
    this.endpointSafetyGuard = endpointSafetyGuard;
    this.jsonSupport = jsonSupport;
  }

  @Transactional(readOnly = true)
  boolean isPluginActiveForTenant(final String tenantId, final String pluginId) {
    String normalizedTenant = PluginActorAccess.trimToNull(tenantId);
    String normalizedPlugin = PluginActorAccess.trimToNull(pluginId);
    if (normalizedTenant == null || normalizedPlugin == null) {
      return false;
    }
    Optional<PluginCatalogEntity> catalogOpt = catalogRepository.findByPluginId(normalizedPlugin);
    if (catalogOpt.isEmpty()) {
      return false;
    }
    PluginCatalogEntity catalog = catalogOpt.get();
    if (!PlatformPluginStatus.ENABLED.name().equals(catalog.getPlatformStatus())) {
      return false;
    }
    if (catalog.getScopeOwnerTenantId() != null
        && !normalizedTenant.equals(catalog.getScopeOwnerTenantId())) {
      return false;
    }
    return activationRepository
        .findByTenantIdAndPluginId(normalizedTenant, normalizedPlugin)
        .map(a -> TenantActivationStatus.ACTIVE.name().equals(a.getStatus()))
        .orElse(false);
  }

  @Transactional(readOnly = true)
  List<String> listActivePluginIdsForTenant(final String tenantId) {
    String normalizedTenant = PluginActorAccess.trimToNull(tenantId);
    if (normalizedTenant == null) {
      return List.of();
    }
    List<PluginTenantActivationEntity> activeRows =
        activationRepository.findByTenantIdAndStatus(
            normalizedTenant, TenantActivationStatus.ACTIVE.name());
    if (activeRows.isEmpty()) {
      return List.of();
    }
    List<String> candidateIds =
        activeRows.stream().map(PluginTenantActivationEntity::getPluginId).toList();
    Map<String, PluginCatalogEntity> catalogs =
        catalogRepository.findByPluginIdIn(candidateIds).stream()
            .collect(Collectors.toMap(PluginCatalogEntity::getPluginId, c -> c));
    return candidateIds.stream()
        .filter(
            id -> {
              PluginCatalogEntity catalog = catalogs.get(id);
              return catalog != null
                  && PlatformPluginStatus.ENABLED.name().equals(catalog.getPlatformStatus())
                  && (catalog.getScopeOwnerTenantId() == null
                      || normalizedTenant.equals(catalog.getScopeOwnerTenantId()));
            })
        .sorted()
        .toList();
  }

  @Transactional(readOnly = true)
  Map<String, String> findActiveResourceCodesByPluginId(final String tenantId) {
    String normalizedTenant = PluginActorAccess.trimToNull(tenantId);
    if (normalizedTenant == null) {
      return Map.of();
    }
    Map<String, String> result = new LinkedHashMap<>();
    for (PluginTenantActivationEntity row :
        activationRepository.findByTenantIdAndStatus(
            normalizedTenant, TenantActivationStatus.ACTIVE.name())) {
      String code = PluginActorAccess.trimToNull(row.getResourceCode());
      if (code != null) {
        result.put(row.getPluginId(), code);
      }
    }
    return result;
  }

  @Transactional(readOnly = true)
  List<PluginExtensionView> listActiveExtensionsForTenant(
      final String tenantId, final ExtensionType type) {
    List<String> activePluginIds = listActivePluginIdsForTenant(tenantId);
    if (activePluginIds.isEmpty()) {
      return List.of();
    }
    Map<String, PluginCatalogEntity> catalogs =
        catalogRepository.findByPluginIdIn(activePluginIds).stream()
            .collect(Collectors.toMap(PluginCatalogEntity::getPluginId, c -> c));
    List<PluginExtensionIndexEntity> extensions =
        type == null
            ? extensionRepository.findEnabledByPluginIdIn(activePluginIds)
            : extensionRepository.findEnabledByPluginIdInAndType(activePluginIds, type.name());
    return extensions.stream()
        .map(ext -> viewMapper.toExtensionView(ext, catalogs.get(ext.getPluginId())))
        .toList();
  }

  @Transactional(readOnly = true)
  List<TenantPluginView> listTenantPluginsForTenant(final String tenantId) {
    String normalizedTenant = PluginActorAccess.trimToNull(tenantId);
    if (normalizedTenant == null) {
      return List.of();
    }
    List<PluginCatalogEntity> visibleCatalogs =
        catalogRepository.findVisibleForTenant(normalizedTenant);
    Map<String, PluginTenantActivationEntity> activations =
        activationRepository.findByTenantId(normalizedTenant).stream()
            .collect(Collectors.toMap(PluginTenantActivationEntity::getPluginId, a -> a));

    List<PluginCatalogEntity> eligible =
        visibleCatalogs.stream()
            .filter(
                catalog -> {
                  boolean hasActivation = activations.containsKey(catalog.getPluginId());
                  boolean enabled =
                      PlatformPluginStatus.ENABLED.name().equals(catalog.getPlatformStatus());
                  boolean tenantOwned = normalizedTenant.equals(catalog.getScopeOwnerTenantId());
                  if (!hasActivation && !tenantOwned && !supportsTenantScope(catalog)) {
                    return false;
                  }
                  return enabled || hasActivation || tenantOwned;
                })
            .toList();
    if (eligible.isEmpty()) {
      return List.of();
    }
    List<String> pluginIds = eligible.stream().map(PluginCatalogEntity::getPluginId).toList();
    Map<String, List<PluginExtensionIndexEntity>> extByPlugin =
        extensionRepository.findByPluginIdInOrdered(pluginIds).stream()
            .collect(Collectors.groupingBy(PluginExtensionIndexEntity::getPluginId));
    return eligible.stream()
        .map(
            catalog ->
                viewMapper.toTenantPluginView(
                    catalog,
                    activations.get(catalog.getPluginId()),
                    extByPlugin.getOrDefault(catalog.getPluginId(), List.of()),
                    normalizedTenant))
        .toList();
  }

  @Transactional(readOnly = true)
  List<PluginRemoteManifestView> listActiveFrontendRemotesForTenant(final String tenantId) {
    List<String> activePluginIds = listActivePluginIdsForTenant(tenantId);
    if (activePluginIds.isEmpty()) {
      return List.of();
    }
    Map<String, PluginCatalogEntity> catalogs =
        catalogRepository.findByPluginIdIn(activePluginIds).stream()
            .collect(Collectors.toMap(PluginCatalogEntity::getPluginId, c -> c));
    Map<String, PluginVersionEntity> activeVersions = new LinkedHashMap<>();
    versionRepository.findByPluginIdInAndActiveTrue(activePluginIds).stream()
        .sorted(
            Comparator.comparing(
                PluginVersionEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
        .forEach(version -> activeVersions.putIfAbsent(version.getPluginId(), version));
    Map<String, List<PluginExtensionIndexEntity>> extByPlugin =
        extensionRepository.findEnabledByPluginIdIn(activePluginIds).stream()
            .collect(Collectors.groupingBy(PluginExtensionIndexEntity::getPluginId));

    List<PluginRemoteManifestView> manifests = new ArrayList<>();
    for (String pluginId : activePluginIds) {
      PluginCatalogEntity catalog = catalogs.get(pluginId);
      if (catalog == null) {
        continue;
      }
      // Tier 1 built-in native host modules (e.g. 'common') are already statically configured
      // in the host shell; never re-register them dynamically or overwrite built-in remotes.
      if (catalog.isBuiltIn()
          || PluginTier.NATIVE_COMPOSABLE.name().equalsIgnoreCase(catalog.getTier())) {
        continue;
      }
      PluginVersionEntity activeVersion = activeVersions.get(pluginId);
      RawFrontendRemote raw = extractFrontendRemote(catalog, activeVersion);
      if (raw == null || BUILTIN_HOST_REMOTE_NAME.equalsIgnoreCase(raw.remoteName())) {
        continue;
      }

      String safeName;
      String safeEntry;
      String safeMfVersion;
      String safeIntegrity;
      try {
        safeName = endpointSafetyGuard.validateFrontendRemoteName(raw.remoteName());
        safeEntry = endpointSafetyGuard.validateFrontendRemoteEntry(raw.entryUrl());
        safeMfVersion = endpointSafetyGuard.validateFrontendMfVersion(raw.mfVersion());
        safeIntegrity = endpointSafetyGuard.validateFrontendRemoteIntegrity(raw.integrity());
      } catch (PluginRegistryException ex) {
        LOG.warn(
            "Skipping unsafe frontend remote manifest for plugin {} (code={})",
            pluginId,
            ex.code());
        continue;
      }

      List<PluginRemoteExposeView> exposes =
          collectRemoteExposes(extByPlugin.getOrDefault(pluginId, List.of()));
      String pluginVersion =
          activeVersion != null && PluginActorAccess.trimToNull(activeVersion.getPluginVersion()) != null
              ? activeVersion.getPluginVersion().trim()
              : catalog.getCurrentVersion();
      manifests.add(
          new PluginRemoteManifestView(
              pluginId,
              pluginVersion,
              catalog.getTier(),
              safeName,
              safeEntry,
              safeMfVersion,
              safeIntegrity,
              exposes));
    }
    return manifests;
  }

  private boolean supportsTenantScope(final PluginCatalogEntity catalog) {
    List<String> scopes = jsonSupport.parseStringList(catalog.getScopesJson());
    return scopes.isEmpty() || scopes.contains(SCOPE_TENANT);
  }

  private @Nullable RawFrontendRemote extractFrontendRemote(
      final PluginCatalogEntity catalog, final @Nullable PluginVersionEntity activeVersion) {
    String remoteName = null;
    String entryUrl = null;
    String mfVersion = null;
    String integrity = null;

    if (activeVersion != null && PluginActorAccess.trimToNull(activeVersion.getManifestJson()) != null) {
      try {
        JsonNode root = jsonSupport.mapper().readTree(activeVersion.getManifestJson());
        if (root != null && root.isObject()) {
          JsonNode frontendRemote = root.path("runtime").path("frontendRemote");
          if (frontendRemote.isObject()) {
            remoteName = textOrNull(frontendRemote.get("name"));
            entryUrl = textOrNull(frontendRemote.get("entry"));
            mfVersion = textOrNull(frontendRemote.get("mfVersion"));
            integrity = textOrNull(frontendRemote.get("integrity"));
          }
          if (remoteName == null) {
            remoteName = textOrNull(root.get("frontendRemoteName"));
          }
          if (entryUrl == null) {
            entryUrl = textOrNull(root.get("frontendRemoteEntry"));
          }
          if (mfVersion == null) {
            mfVersion = textOrNull(root.get("frontendMfVersion"));
          }
          if (integrity == null) {
            integrity = textOrNull(root.get("frontendRemoteIntegrity"));
          }
        }
      } catch (Exception ex) {
        LOG.warn("Failed to parse active manifestJson for plugin {}", catalog.getPluginId(), ex);
      }
    }

    if (remoteName == null) {
      remoteName = PluginActorAccess.trimToNull(catalog.getFrontendRemoteName());
    }
    if (entryUrl == null) {
      entryUrl = PluginActorAccess.trimToNull(catalog.getFrontendRemoteEntry());
    }
    if (remoteName == null || entryUrl == null) {
      return null;
    }
    return new RawFrontendRemote(remoteName, entryUrl, mfVersion, integrity);
  }

  private List<PluginRemoteExposeView> collectRemoteExposes(
      final List<PluginExtensionIndexEntity> extensions) {
    if (extensions.isEmpty()) {
      return List.of();
    }
    List<PluginRemoteExposeView> exposes = new ArrayList<>();
    for (PluginExtensionIndexEntity ext : extensions) {
      Map<String, Object> descriptor = jsonSupport.parseObjectMap(ext.getDescriptorJson());
      String remoteComponent = PluginActorAccess.trimToNull(ext.getRemoteComponent());
      if (remoteComponent == null) {
        remoteComponent = stringValue(descriptor.get("remoteComponent"));
      }
      if (remoteComponent == null) {
        remoteComponent = stringValue(descriptor.get("remoteModule"));
      }
      if (remoteComponent == null) {
        continue;
      }
      String routePath = stringValue(descriptor.get("routePath"));
      String title = PluginActorAccess.trimToNull(ext.getTitle());
      Map<String, Object> config = descriptor.isEmpty() ? null : descriptor;
      exposes.add(
          new PluginRemoteExposeView(
              ext.getExtensionType(),
              ext.getExtensionKey(),
              remoteComponent,
              routePath,
              title,
              config));
    }
    return exposes;
  }

  private static @Nullable String textOrNull(final @Nullable JsonNode node) {
    if (node == null || !node.isTextual()) {
      return null;
    }
    return PluginActorAccess.trimToNull(node.asText());
  }

  private static @Nullable String stringValue(final @Nullable Object value) {
    return value instanceof String text ? PluginActorAccess.trimToNull(text) : null;
  }

  private record RawFrontendRemote(
      String remoteName,
      String entryUrl,
      @Nullable String mfVersion,
      @Nullable String integrity) {}
}
