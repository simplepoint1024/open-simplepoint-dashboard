package org.simplepoint.plugin.registry.service;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedTenantResourceCommand;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedTenantResourceView;
import org.simplepoint.plugin.rbac.tenant.api.service.ManagedTenantResourceService;
import org.simplepoint.plugin.registry.api.entity.PluginCatalogEntity;
import org.simplepoint.security.entity.PermissionPolicyMode;
import org.simplepoint.security.entity.ResourceType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Coordinates tenant-scoped {@code ACCESS_ONLY} {@link ResourceType#FEATURE} resource registration
 * for installed plugins via {@link ManagedTenantResourceService}.
 *
 * <p>All methods MUST be invoked outside local database transactions so remote RPC calls never
 * retain database connections or row locks.
 */
@Component
class PluginResourceCoordinator {

  static final String PLUGIN_ROOT_MANAGED_KEY = "plugin:root";
  static final String PLUGIN_ROOT_CODE = "plugin.root";

  private static final LocalizedText ROOT_LOCALIZATION =
      new LocalizedText("插件能力", "zh-CN", Map.of("zh-CN", "插件能力", "en-US", "Plugins"));

  private final @Nullable ObjectProvider<ManagedTenantResourceService> managedResourcesProvider;
  private final @Nullable ManagedTenantResourceService directManagedResources;
  private final PluginJsonSupport jsonSupport;

  @Autowired
  PluginResourceCoordinator(
      final ObjectProvider<ManagedTenantResourceService> managedResourcesProvider,
      final PluginJsonSupport jsonSupport) {
    this.managedResourcesProvider = managedResourcesProvider;
    this.directManagedResources = null;
    this.jsonSupport = jsonSupport;
  }

  PluginResourceCoordinator(
      final @Nullable ManagedTenantResourceService directManagedResources,
      final PluginJsonSupport jsonSupport) {
    this.managedResourcesProvider = null;
    this.directManagedResources = directManagedResources;
    this.jsonSupport = jsonSupport;
  }

  Optional<ResourceBinding> activatePluginResource(
      final String tenantId,
      final PluginCatalogEntity catalog,
      final long nextGeneration) {
    ManagedTenantResourceService client = resolveClient();
    if (client == null || tenantId == null || tenantId.isBlank() || catalog == null) {
      return Optional.empty();
    }
    ensurePluginRootDirectory(client, tenantId);
    final String managedKey = managedKeyFor(catalog.getPluginId());
    final String resourceCode = resourceCodeFor(catalog.getPluginId());
    final String displayName = safeName(catalog.getName(), catalog.getPluginId());
    final LocalizedText localization =
        sanitizeLocalization(jsonSupport.parseLocalizedText(catalog.getNameLocalizationJson()), displayName);
    final String icon =
        catalog.getIcon() == null || catalog.getIcon().isBlank()
            ? "ApiOutlined"
            : trimMax(catalog.getIcon(), 100);
    final String description = trimMax(catalog.getSummary(), 255);

    ManagedTenantResourceView prepared =
        client.prepare(
            new ManagedTenantResourceCommand(
                tenantId,
                managedKey,
                resourceCode,
                displayName,
                ResourceType.FEATURE,
                PLUGIN_ROOT_MANAGED_KEY,
                null,
                null,
                null,
                icon,
                100,
                description,
                localization,
                null,
                null,
                PermissionPolicyMode.ACCESS_ONLY));
    ManagedTenantResourceView activated =
        client.activateGeneration(tenantId, managedKey, nextGeneration);
    ManagedTenantResourceView effective = activated != null ? activated : prepared;
    return Optional.of(
        new ResourceBinding(
            effective.id(),
            effective.resourceCode() != null ? effective.resourceCode() : resourceCode,
            managedKey,
            nextGeneration));
  }

  void offlinePluginResource(
      final String tenantId, final @Nullable String managedKey, final long generation) {
    ManagedTenantResourceService client = resolveClient();
    if (client == null
        || tenantId == null
        || tenantId.isBlank()
        || managedKey == null
        || managedKey.isBlank()
        || generation <= 0L) {
      return;
    }
    client.offlineGeneration(tenantId, managedKey, generation);
  }

  static String managedKeyFor(final String pluginId) {
    return "plugin:" + safeIdentifier(pluginId, 145);
  }

  static String resourceCodeFor(final String pluginId) {
    return "plugin." + safeIdentifier(pluginId, 110);
  }

  private void ensurePluginRootDirectory(
      final ManagedTenantResourceService client, final String tenantId) {
    ManagedTenantResourceView root =
        client.prepare(
            new ManagedTenantResourceCommand(
                tenantId,
                PLUGIN_ROOT_MANAGED_KEY,
                PLUGIN_ROOT_CODE,
                "插件能力",
                ResourceType.GROUP,
                null,
                null,
                null,
                null,
                "AppstoreOutlined",
                90,
                "已安装插件访问控制目录",
                ROOT_LOCALIZATION,
                null,
                null,
                PermissionPolicyMode.ACCESS_ONLY));
    if (root != null && !root.enabled()) {
      client.activate(tenantId, PLUGIN_ROOT_MANAGED_KEY);
    }
  }

  private @Nullable ManagedTenantResourceService resolveClient() {
    if (directManagedResources != null) {
      return directManagedResources;
    }
    return managedResourcesProvider == null ? null : managedResourcesProvider.getIfAvailable();
  }

  private static String safeIdentifier(final String raw, final int maxLength) {
    String source = raw == null ? "" : raw.trim();
    StringBuilder cleaned = new StringBuilder(source.length());
    for (int i = 0; i < source.length(); i++) {
      char ch = source.charAt(i);
      boolean ok =
          (ch >= 'A' && ch <= 'Z')
              || (ch >= 'a' && ch <= 'z')
              || (ch >= '0' && ch <= '9')
              || ch == '.'
              || ch == '_'
              || ch == ':'
              || ch == '-';
      cleaned.append(ok ? ch : '_');
    }
    String result = cleaned.toString();
    if (result.isEmpty() || !Character.isLetterOrDigit(result.charAt(0))) {
      result = "p" + result;
    }
    if (result.length() <= maxLength) {
      return result;
    }
    String hash =
        UUID.nameUUIDFromBytes(source.getBytes(StandardCharsets.UTF_8))
            .toString()
            .replace("-", "")
            .substring(0, 12);
    int prefixLen = Math.max(1, maxLength - 13);
    return result.substring(0, prefixLen) + "_" + hash;
  }

  private static String safeName(final @Nullable String name, final String fallback) {
    String candidate = name == null || name.isBlank() ? fallback : name.trim();
    return trimMax(candidate, 100);
  }

  private static @Nullable LocalizedText sanitizeLocalization(
      final @Nullable LocalizedText raw, final String fallbackName) {
    if (raw == null || raw.translations() == null || raw.translations().isEmpty()) {
      return null;
    }
    Map<String, String> trimmed = new java.util.LinkedHashMap<>();
    raw.translations()
        .forEach(
            (locale, text) -> {
              if (locale != null && !locale.isBlank() && text != null && !text.isBlank()) {
                trimmed.put(locale.trim(), trimMax(text.trim(), 100));
              }
            });
    if (trimmed.isEmpty()) {
      return null;
    }
    String defaultLocale =
        raw.defaultLocale() == null || raw.defaultLocale().isBlank()
            ? "zh-CN"
            : raw.defaultLocale().trim();
    String defaultValue =
        raw.defaultValue() == null || raw.defaultValue().isBlank()
            ? fallbackName
            : trimMax(raw.defaultValue().trim(), 100);
    return new LocalizedText(defaultValue, defaultLocale, trimmed);
  }

  private static @Nullable String trimMax(final @Nullable String value, final int maxCodePoints) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String trimmed = value.trim();
    if (trimmed.codePointCount(0, trimmed.length()) <= maxCodePoints) {
      return trimmed;
    }
    int endIndex = trimmed.offsetByCodePoints(0, maxCodePoints);
    return trimmed.substring(0, endIndex);
  }

  record ResourceBinding(
      String resourceId, String resourceCode, String managedKey, long lifecycleGeneration) {}
}
