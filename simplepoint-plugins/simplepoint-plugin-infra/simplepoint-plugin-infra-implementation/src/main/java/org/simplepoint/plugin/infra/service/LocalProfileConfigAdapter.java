package org.simplepoint.plugin.infra.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.entity.InfraConfigRevisionEntity;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigCenterType;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigFormat;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConnectionTestResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderRuntimeConfig;
import org.simplepoint.plugin.infra.api.model.InfraModels.RefreshConfigResult;
import org.simplepoint.plugin.infra.api.spi.ConfigCenterProvider;
import org.simplepoint.plugin.infra.repository.InfraConfigRevisionRepository;
import org.springframework.stereotype.Component;

/**
 * First-party database-backed {@link ConfigCenterProvider} enabling full 3D config management
 * (create/edit/diff/rollback) in standalone deployments without requiring an external Consul/Nacos.
 */
@Component
class LocalProfileConfigAdapter implements ConfigCenterProvider {

  private final InfraConfigRevisionRepository revisionRepository;

  LocalProfileConfigAdapter(final InfraConfigRevisionRepository revisionRepository) {
    this.revisionRepository = revisionRepository;
  }

  @Override
  public ConfigCenterType configCenterType() {
    return ConfigCenterType.LOCAL_PROFILE;
  }

  @Override
  public String displayName() {
    return "本地配置库 (Local Profile Store)";
  }

  @Override
  public ProviderConnectionTestResult testConnection(final ProviderRuntimeConfig config) {
    return new ProviderConnectionTestResult(
        config.code(),
        configCenterType().name(),
        HealthStatus.UP,
        1L,
        "本地配置持久化存储可用",
        Instant.now());
  }

  @Override
  public List<RawConfigEntry> listEntries(
      final ProviderRuntimeConfig config,
      final @Nullable String namespace,
      final @Nullable String groupName,
      final @Nullable String keyword) {
    String ns = InfraActorAccess.trimToNull(namespace);
    String grp = InfraActorAccess.trimToNull(groupName);
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<RawConfigEntry> out = new ArrayList<>();
    for (InfraConfigRevisionEntity rev :
        revisionRepository.findLatestRevisionsByProvider(config.code())) {
      if ("DELETE".equalsIgnoreCase(rev.getAction())) {
        continue;
      }
      if (ns != null && !ns.equals(rev.getNamespaceName())) {
        continue;
      }
      if (grp != null && !grp.equals(rev.getGroupName())) {
        continue;
      }
      if (!kw.isEmpty()
          && !rev.getDataId().toLowerCase(Locale.ROOT).contains(kw)
          && !rev.getGroupName().toLowerCase(Locale.ROOT).contains(kw)
          && !rev.getNamespaceName().toLowerCase(Locale.ROOT).contains(kw)) {
        continue;
      }
      out.add(
          new RawConfigEntry(
              rev.getNamespaceName(),
              rev.getGroupName(),
              rev.getDataId(),
              parseFormat(rev.getFormat()),
              rev.getContent() == null ? "" : rev.getContent()));
    }
    return out;
  }

  @Override
  public Optional<RawConfigEntry> getEntry(
      final ProviderRuntimeConfig config,
      final String namespace,
      final String groupName,
      final String dataId) {
    return revisionRepository
        .findTopByProviderCodeAndNamespaceNameAndGroupNameAndDataIdOrderByVersionNoDesc(
            config.code(), namespace, groupName, dataId)
        .filter(rev -> !"DELETE".equalsIgnoreCase(rev.getAction()))
        .map(
            rev ->
                new RawConfigEntry(
                    rev.getNamespaceName(),
                    rev.getGroupName(),
                    rev.getDataId(),
                    parseFormat(rev.getFormat()),
                    rev.getContent() == null ? "" : rev.getContent()));
  }

  @Override
  public void putEntry(
      final ProviderRuntimeConfig config,
      final String namespace,
      final String groupName,
      final String dataId,
      final ConfigFormat format,
      final String content) {
    // Persistence is owned atomically by InfraConfigCenterServiceImpl via revision ledger.
  }

  @Override
  public boolean deleteEntry(
      final ProviderRuntimeConfig config,
      final String namespace,
      final String groupName,
      final String dataId) {
    return getEntry(config, namespace, groupName, dataId).isPresent();
  }

  @Override
  public RefreshConfigResult triggerRefresh(
      final ProviderRuntimeConfig config, final @Nullable String targetService) {
    return new RefreshConfigResult(
        config.code(),
        targetService,
        true,
        "本地配置版本已生效，下次读取将立即应用最新配置快照");
  }

  private static ConfigFormat parseFormat(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return ConfigFormat.PROPERTIES;
    }
    try {
      return ConfigFormat.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ignored) {
      return ConfigFormat.TEXT;
    }
  }
}
