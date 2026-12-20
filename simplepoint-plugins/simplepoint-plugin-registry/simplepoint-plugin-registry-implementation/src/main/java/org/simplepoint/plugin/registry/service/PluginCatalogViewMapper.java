package org.simplepoint.plugin.registry.service;

import java.util.List;
import org.simplepoint.plugin.registry.api.entity.PluginCatalogEntity;
import org.simplepoint.plugin.registry.api.entity.PluginExtensionIndexEntity;
import org.simplepoint.plugin.registry.api.entity.PluginLifecycleAuditEntity;
import org.simplepoint.plugin.registry.api.entity.PluginTenantActivationEntity;
import org.simplepoint.plugin.registry.api.entity.PluginVersionEntity;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PlatformPluginStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginCatalogView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginExtensionView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginLifecycleAuditView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginVersionView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantActivationStatus;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UninstallPolicyMode;
import org.springframework.stereotype.Component;

/** Maps JPA entities to transportable immutable view records. */
@Component
class PluginCatalogViewMapper {

  private final PluginJsonSupport jsonSupport;

  PluginCatalogViewMapper(final PluginJsonSupport jsonSupport) {
    this.jsonSupport = jsonSupport;
  }

  PluginExtensionView toExtensionView(
      final PluginExtensionIndexEntity entity, final PluginCatalogEntity catalog) {
    return new PluginExtensionView(
        entity.getId(),
        entity.getPluginId(),
        catalog == null ? entity.getPluginId() : catalog.getName(),
        entity.getPluginVersion(),
        catalog == null ? PluginTier.NATIVE_COMPOSABLE : PluginTier.valueOf(catalog.getTier()),
        ExtensionType.valueOf(entity.getExtensionType()),
        entity.getExtensionKey(),
        entity.getExtensionVersion(),
        entity.getTitle(),
        entity.getDescription(),
        entity.getRequiredAuthority(),
        entity.getRemoteComponent(),
        jsonSupport.parseObjectMap(entity.getDescriptorJson()),
        entity.isEnabled());
  }

  PluginVersionView toVersionView(final PluginVersionEntity entity) {
    return new PluginVersionView(
        entity.getId(),
        entity.getPluginId(),
        entity.getPluginVersion(),
        entity.getSchemaVersion(),
        entity.getPackageFilename(),
        entity.getPackageSha256(),
        entity.getPackageSizeBytes(),
        entity.isChecksumVerified(),
        entity.isActive(),
        jsonSupport.parseManifest(entity.getManifestJson()),
        entity.getBundleJson(),
        entity.getCreatedAt(),
        entity.getCreatedBy());
  }

  PluginCatalogView toCatalogView(
      final PluginCatalogEntity entity,
      final long activeTenantCount,
      final List<PluginExtensionIndexEntity> extensionEntities,
      final List<PluginVersionEntity> versionEntities) {
    List<PluginExtensionView> extensions =
        extensionEntities.stream().map(ext -> toExtensionView(ext, entity)).toList();
    List<PluginVersionView> versions =
        versionEntities.stream().map(this::toVersionView).toList();
    return new PluginCatalogView(
        entity.getId(),
        entity.getPluginId(),
        PluginTier.valueOf(entity.getTier()),
        entity.getName(),
        jsonSupport.parseLocalizedText(entity.getNameLocalizationJson()),
        entity.getSummary(),
        jsonSupport.parseLocalizedText(entity.getSummaryLocalizationJson()),
        entity.getVendor(),
        entity.getIcon(),
        entity.getCurrentVersion(),
        PlatformPluginStatus.valueOf(entity.getPlatformStatus()),
        entity.getScopeOwnerTenantId(),
        entity.isBuiltIn(),
        entity.getModuleId(),
        entity.getHttpNamespace(),
        entity.getRemoteEndpoint(),
        entity.getFrontendRemoteName(),
        entity.getFrontendRemoteEntry(),
        entity.getFrontendRemoteVersion(),
        jsonSupport.parseStringList(entity.getRequiredModulesJson()),
        jsonSupport.parseStringList(entity.getScopesJson()),
        UninstallPolicyMode.valueOf(entity.getUninstallPolicyMode()),
        entity.getAllowPurgeAfterDays(),
        entity.isActiveReferenceGuard(),
        activeTenantCount,
        extensions,
        versions,
        entity.getCreatedAt(),
        entity.getUpdatedAt(),
        entity.getCreatedBy(),
        entity.getUpdatedBy());
  }

  TenantPluginView toTenantPluginView(
      final PluginCatalogEntity catalog,
      final PluginTenantActivationEntity activation,
      final List<PluginExtensionIndexEntity> extensionEntities,
      final String tenantId) {
    PlatformPluginStatus platformStatus = PlatformPluginStatus.valueOf(catalog.getPlatformStatus());
    TenantActivationStatus activationStatus =
        activation == null ? null : TenantActivationStatus.valueOf(activation.getStatus());
    List<String> scopes = jsonSupport.parseStringList(catalog.getScopesJson());
    boolean tenantScopeAllowed = scopes.isEmpty() || scopes.contains("TENANT");
    boolean availableForInstall =
        platformStatus == PlatformPluginStatus.ENABLED
            && tenantScopeAllowed
            && (activationStatus == null || activationStatus == TenantActivationStatus.UNINSTALLED);
    List<PluginExtensionView> extensions =
        extensionEntities.stream().map(ext -> toExtensionView(ext, catalog)).toList();
    return new TenantPluginView(
        catalog.getPluginId(),
        PluginTier.valueOf(catalog.getTier()),
        catalog.getName(),
        jsonSupport.parseLocalizedText(catalog.getNameLocalizationJson()),
        catalog.getSummary(),
        jsonSupport.parseLocalizedText(catalog.getSummaryLocalizationJson()),
        catalog.getVendor(),
        catalog.getIcon(),
        catalog.getCurrentVersion(),
        activation == null ? null : activation.getInstalledVersion(),
        platformStatus,
        activationStatus,
        availableForInstall,
        tenantId != null && tenantId.equals(catalog.getScopeOwnerTenantId()),
        catalog.getModuleId(),
        catalog.getHttpNamespace(),
        catalog.getFrontendRemoteName(),
        catalog.getFrontendRemoteEntry(),
        catalog.getFrontendRemoteVersion(),
        UninstallPolicyMode.valueOf(catalog.getUninstallPolicyMode()),
        catalog.isActiveReferenceGuard(),
        activation == null ? null : activation.getConfigJson(),
        extensions,
        activation == null ? null : activation.getActivatedAt(),
        activation == null ? null : activation.getSuspendedAt(),
        activation == null ? null : activation.getUninstalledAt(),
        activation == null ? catalog.getUpdatedBy() : activation.getUpdatedBy(),
        activation == null ? null : activation.getResourceCode());
  }

  PluginLifecycleAuditView toAuditView(final PluginLifecycleAuditEntity entity) {
    return new PluginLifecycleAuditView(
        entity.getId(),
        entity.getPluginId(),
        entity.getScopeType(),
        entity.getTenantId(),
        entity.getAction(),
        entity.getPluginVersion(),
        entity.getPreviousStatus(),
        entity.getTargetStatus(),
        entity.getReason(),
        entity.getPreflightSnapshotJson(),
        entity.getOperatorId(),
        entity.getOperatorName(),
        entity.getCreatedAt());
  }
}
