package org.simplepoint.plugin.infra.api.spi;

import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigCenterType;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigFormat;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConnectionTestResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderRuntimeConfig;
import org.simplepoint.plugin.infra.api.model.InfraModels.RefreshConfigResult;

/**
 * Extensible SPI for configuration center backends using a unified 3-dimensional key model
 * ({@code namespace / group / dataId}).
 *
 * <p>First-party adapters cover Consul KV and Local Profile; Nacos, Apollo, and Spring Cloud Config
 * plug in cleanly by implementing this interface.
 */
public interface ConfigCenterProvider {

  /** Config center middleware type owned by this adapter. */
  ConfigCenterType configCenterType();

  /** Human-readable adapter label. */
  String displayName();

  /** Tests connectivity to the backing config center. */
  ProviderConnectionTestResult testConnection(ProviderRuntimeConfig config);

  /** Lists raw config entries matching optional namespace, group, and keyword filters. */
  List<RawConfigEntry> listEntries(
      ProviderRuntimeConfig config,
      @Nullable String namespace,
      @Nullable String groupName,
      @Nullable String keyword);

  /** Reads a single config entry by 3-dimensional key. */
  Optional<RawConfigEntry> getEntry(
      ProviderRuntimeConfig config, String namespace, String groupName, String dataId);

  /** Writes or updates a config entry in the backing store. */
  void putEntry(
      ProviderRuntimeConfig config,
      String namespace,
      String groupName,
      String dataId,
      ConfigFormat format,
      String content);

  /** Deletes a config entry from the backing store. */
  boolean deleteEntry(
      ProviderRuntimeConfig config, String namespace, String groupName, String dataId);

  /** Triggers a controlled configuration refresh notification. */
  RefreshConfigResult triggerRefresh(
      ProviderRuntimeConfig config, @Nullable String targetService);

  /** Minimal raw entry returned by a config center adapter before masking/version enrichment. */
  record RawConfigEntry(
      String namespace, String groupName, String dataId, ConfigFormat format, String content) {}
}
