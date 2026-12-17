package org.simplepoint.plugin.registry.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.entity.PluginExtensionIndexEntity;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionDeclaration;
import org.simplepoint.plugin.registry.repository.PluginExtensionIndexRepository;
import org.springframework.stereotype.Component;

/**
 * Validates extension declarations, detects scope-aware cross-plugin extension key collisions, and
 * maintains the flattened {@code simpoint_plg_extension_index} table.
 */
@Component
class PluginExtensionIndexSupport {

  private final PluginExtensionIndexRepository extensionRepository;
  private final PluginJsonSupport jsonSupport;

  PluginExtensionIndexSupport(
      final PluginExtensionIndexRepository extensionRepository,
      final PluginJsonSupport jsonSupport) {
    this.extensionRepository = extensionRepository;
    this.jsonSupport = jsonSupport;
  }

  static String resolveScopeOwnerKey(final @Nullable String scopeOwnerTenantId) {
    String normalized = PluginActorAccess.trimToNull(scopeOwnerTenantId);
    return normalized == null ? PluginExtensionIndexEntity.PLATFORM_SCOPE_OWNER_KEY : normalized;
  }

  /**
   * Validates extension declarations for format completeness, intra-manifest duplicates, reserved
   * prefixes, and scope-aware conflicts without disclosing another tenant's private plugin IDs.
   */
  void validateNoConflicts(
      final String ownerPluginId,
      final @Nullable String scopeOwnerTenantId,
      final List<ExtensionDeclaration> declarations) {
    if (declarations == null || declarations.isEmpty()) {
      return;
    }
    String ownerScopeKey = resolveScopeOwnerKey(scopeOwnerTenantId);
    boolean tenantScoped =
        !PluginExtensionIndexEntity.PLATFORM_SCOPE_OWNER_KEY.equals(ownerScopeKey);
    Set<String> seenInRequest = new HashSet<>();
    for (ExtensionDeclaration decl : declarations) {
      if (decl == null || decl.extensionType() == null) {
        throw new PluginRegistryException(
            400,
            "PLUGIN_EXTENSION_INVALID",
            "plugin.error.extensionInvalid",
            "扩展点声明缺少 extensionType");
      }
      String key = PluginActorAccess.trimToNull(decl.extensionKey());
      if (key == null || key.length() > 192) {
        throw new PluginRegistryException(
            400,
            "PLUGIN_EXTENSION_KEY_INVALID",
            "plugin.error.extensionKeyInvalid",
            "扩展点标识 extensionKey 不能为空且长度不能超过 192 字符");
      }
      if (tenantScoped && PluginBuiltInCatalogDefaults.hasReservedTenantPrefix(key)) {
        throw new PluginRegistryException(
            400,
            "PLUGIN_EXTENSION_KEY_RESERVED",
            "plugin.error.extensionKeyReserved",
            "租户低代码扩展点不允许使用平台保留前缀: " + key);
      }
      String composite = decl.extensionType().name() + "::" + key;
      if (!seenInRequest.add(composite)) {
        throw new PluginRegistryException(
            409,
            "PLUGIN_EXTENSION_KEY_CONFLICT",
            "plugin.error.extensionKeyConflict",
            "插件清单内存在重复的扩展点标识: " + key);
      }
      Optional<PluginExtensionIndexEntity> platformExisting =
          extensionRepository.findByScopeOwnerKeyAndExtensionTypeAndExtensionKey(
              PluginExtensionIndexEntity.PLATFORM_SCOPE_OWNER_KEY, decl.extensionType().name(), key);
      if (platformExisting.isPresent()
          && !ownerPluginId.equals(platformExisting.get().getPluginId())) {
        throw new PluginRegistryException(
            409,
            "PLUGIN_EXTENSION_KEY_CONFLICT",
            "plugin.error.extensionKeyConflict",
            "扩展点标识与平台保留或已注册扩展冲突: " + key);
      }
      if (tenantScoped) {
        Optional<PluginExtensionIndexEntity> tenantExisting =
            extensionRepository.findByScopeOwnerKeyAndExtensionTypeAndExtensionKey(
                ownerScopeKey, decl.extensionType().name(), key);
        if (tenantExisting.isPresent()
            && !ownerPluginId.equals(tenantExisting.get().getPluginId())) {
          throw new PluginRegistryException(
              409,
              "PLUGIN_EXTENSION_KEY_CONFLICT",
              "plugin.error.extensionKeyConflict",
              "扩展点标识在当前租户工作空间内已被占用: " + key);
        }
      }
    }
  }

  /** Backward-compatible overload validating platform-scoped extension declarations. */
  void validateNoConflicts(
      final String ownerPluginId, final List<ExtensionDeclaration> declarations) {
    validateNoConflicts(ownerPluginId, null, declarations);
  }

  /** Atomically replaces all indexed extensions for one plugin inside its owner scope. */
  List<PluginExtensionIndexEntity> replaceExtensions(
      final String pluginId,
      final String pluginVersion,
      final @Nullable String scopeOwnerTenantId,
      final List<ExtensionDeclaration> declarations,
      final boolean enabled,
      final Instant now) {
    validateNoConflicts(pluginId, scopeOwnerTenantId, declarations);
    extensionRepository.deleteByPluginId(pluginId);
    extensionRepository.flush();
    if (declarations == null || declarations.isEmpty()) {
      return List.of();
    }
    String ownerScopeKey = resolveScopeOwnerKey(scopeOwnerTenantId);
    List<PluginExtensionIndexEntity> entities = new ArrayList<>(declarations.size());
    for (ExtensionDeclaration decl : declarations) {
      PluginExtensionIndexEntity entity = new PluginExtensionIndexEntity();
      entity.setId(UUID.randomUUID().toString());
      entity.setScopeOwnerKey(ownerScopeKey);
      entity.setPluginId(pluginId);
      entity.setPluginVersion(pluginVersion);
      entity.setExtensionType(decl.extensionType().name());
      entity.setExtensionKey(decl.extensionKey().trim());
      entity.setExtensionVersion(
          PluginActorAccess.trimToNull(decl.version()) == null
              ? pluginVersion
              : decl.version().trim());
      entity.setTitle(
          PluginActorAccess.trimToNull(decl.title()) == null
              ? decl.extensionKey().trim()
              : decl.title().trim());
      entity.setDescription(PluginActorAccess.trimToNull(decl.description()));
      entity.setRequiredAuthority(PluginActorAccess.trimToNull(decl.requiredAuthority()));
      entity.setRemoteComponent(PluginActorAccess.trimToNull(decl.remoteComponent()));
      entity.setDescriptorJson(
          decl.descriptor().isEmpty() ? null : jsonSupport.toJson(decl.descriptor()));
      entity.setEnabled(enabled);
      entity.setCreatedAt(now);
      entity.setUpdatedAt(now);
      entities.add(entity);
    }
    return extensionRepository.saveAll(entities);
  }

  /** Backward-compatible overload replacing platform-scoped indexed extensions. */
  List<PluginExtensionIndexEntity> replaceExtensions(
      final String pluginId,
      final String pluginVersion,
      final List<ExtensionDeclaration> declarations,
      final boolean enabled,
      final Instant now) {
    return replaceExtensions(pluginId, pluginVersion, null, declarations, enabled, now);
  }

  /** Permanently deletes all indexed extension rows owned by a plugin (e.g. on tenant uninstall). */
  void deleteExtensions(final String pluginId) {
    extensionRepository.deleteByPluginId(pluginId);
    extensionRepository.flush();
  }

  /** Toggles the enabled state on all indexed extensions belonging to one plugin. */
  void setExtensionsEnabled(final String pluginId, final boolean enabled, final Instant now) {
    List<PluginExtensionIndexEntity> rows = extensionRepository.findByPluginIdOrdered(pluginId);
    if (rows.isEmpty()) {
      return;
    }
    for (PluginExtensionIndexEntity row : rows) {
      row.setEnabled(enabled);
      row.setUpdatedAt(now);
    }
    extensionRepository.saveAll(rows);
  }
}
