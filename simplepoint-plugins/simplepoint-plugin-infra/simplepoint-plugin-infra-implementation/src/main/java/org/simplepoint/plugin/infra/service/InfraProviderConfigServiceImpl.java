package org.simplepoint.plugin.infra.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.InfraException;
import org.simplepoint.plugin.infra.api.entity.InfraOperationAuditEntity;
import org.simplepoint.plugin.infra.api.entity.InfraProviderConfigEntity;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigCenterType;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraCapabilitiesView;
import org.simplepoint.plugin.infra.api.model.InfraModels.MessageBrokerType;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderAdapterDescriptor;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderCategory;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConfigView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConnectionTestResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderRuntimeConfig;
import org.simplepoint.plugin.infra.api.model.InfraModels.SaveProviderConfigRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRegistryType;
import org.simplepoint.plugin.infra.api.service.InfraProviderConfigService;
import org.simplepoint.plugin.infra.api.spi.ConfigCenterProvider;
import org.simplepoint.plugin.infra.api.spi.MessageBrokerProvider;
import org.simplepoint.plugin.infra.api.spi.ServiceRegistryProvider;
import org.simplepoint.plugin.infra.repository.InfraOperationAuditRepository;
import org.simplepoint.plugin.infra.repository.InfraProviderConfigRepository;
import org.simplepoint.plugin.infra.service.InfraActorAccess.ActorScope;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Manages extensible middleware provider configurations and resolves active runtime adapters across
 * {@link MessageBrokerProvider}, {@link ServiceRegistryProvider}, and {@link ConfigCenterProvider}.
 */
@Service
public class InfraProviderConfigServiceImpl implements InfraProviderConfigService {

  private final InfraProviderConfigRepository repository;
  private final InfraOperationAuditRepository auditRepository;
  private final InfraDefaultProviderSeeder seeder;
  private final InfraSecretCipher secretCipher;
  private final InfraHttpClientSupport httpSupport;
  private final InfraActorAccess actorAccess;
  private final List<MessageBrokerProvider> brokerProviders;
  private final List<ServiceRegistryProvider> registryProviders;
  private final List<ConfigCenterProvider> configProviders;
  private final @Nullable TransactionTemplate writeTx;
  private final Clock clock;
  private final ObjectMapper mapper = new ObjectMapper();

  /** Creates the middleware provider configuration service. */
  @Autowired
  public InfraProviderConfigServiceImpl(
      final InfraProviderConfigRepository repository,
      final InfraOperationAuditRepository auditRepository,
      final InfraDefaultProviderSeeder seeder,
      final InfraSecretCipher secretCipher,
      final InfraHttpClientSupport httpSupport,
      final InfraActorAccess actorAccess,
      final List<MessageBrokerProvider> brokerProviders,
      final List<ServiceRegistryProvider> registryProviders,
      final List<ConfigCenterProvider> configProviders,
      @Autowired(required = false) @Nullable final PlatformTransactionManager txManager) {
    this(
        repository,
        auditRepository,
        seeder,
        secretCipher,
        httpSupport,
        actorAccess,
        brokerProviders,
        registryProviders,
        configProviders,
        txManager,
        Clock.systemUTC());
  }

  InfraProviderConfigServiceImpl(
      final InfraProviderConfigRepository repository,
      final InfraOperationAuditRepository auditRepository,
      final InfraDefaultProviderSeeder seeder,
      final InfraSecretCipher secretCipher,
      final InfraHttpClientSupport httpSupport,
      final InfraActorAccess actorAccess,
      final List<MessageBrokerProvider> brokerProviders,
      final List<ServiceRegistryProvider> registryProviders,
      final List<ConfigCenterProvider> configProviders,
      final @Nullable PlatformTransactionManager txManager,
      final Clock clock) {
    this.repository = repository;
    this.auditRepository = auditRepository;
    this.seeder = seeder;
    this.secretCipher = secretCipher;
    this.httpSupport = httpSupport;
    this.actorAccess = actorAccess;
    this.brokerProviders = brokerProviders == null ? List.of() : List.copyOf(brokerProviders);
    this.registryProviders = registryProviders == null ? List.of() : List.copyOf(registryProviders);
    this.configProviders = configProviders == null ? List.of() : List.copyOf(configProviders);
    this.writeTx = txManager == null ? null : new TransactionTemplate(txManager);
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  @Override
  public InfraCapabilitiesView capabilities() {
    return actorAccess.resolveCapabilities();
  }

  @Override
  public List<ProviderAdapterDescriptor> listAdapters(final @Nullable ProviderCategory category) {
    actorAccess.requireAnySystemView();
    List<ProviderAdapterDescriptor> out = new ArrayList<>();
    if (category == null || category == ProviderCategory.MESSAGE_BROKER) {
      Set<String> impl =
          brokerProviders.stream()
              .map(p -> p.brokerType().name())
              .collect(Collectors.toSet());
      for (MessageBrokerType type : MessageBrokerType.values()) {
        boolean available = impl.contains(type.name());
        boolean supportsWrite =
            brokerProviders.stream()
                .filter(p -> p.brokerType() == type)
                .map(MessageBrokerProvider::supportsWrite)
                .findFirst()
                .orElse(false);
        String label =
            brokerProviders.stream()
                .filter(p -> p.brokerType() == type)
                .map(MessageBrokerProvider::displayName)
                .findFirst()
                .orElse(type.name() + " (SPI 预留拓展)");
        out.add(
            new ProviderAdapterDescriptor(
                ProviderCategory.MESSAGE_BROKER,
                type.name(),
                label,
                available,
                supportsWrite,
                available ? "已内置一级适配器" : "实现 MessageBrokerProvider SPI 即可无缝接入"));
      }
    }
    if (category == null || category == ProviderCategory.SERVICE_REGISTRY) {
      Set<String> impl =
          registryProviders.stream()
              .map(p -> p.registryType().name())
              .collect(Collectors.toSet());
      for (ServiceRegistryType type : ServiceRegistryType.values()) {
        boolean available = impl.contains(type.name());
        String label =
            registryProviders.stream()
                .filter(p -> p.registryType() == type)
                .map(ServiceRegistryProvider::displayName)
                .findFirst()
                .orElse(type.name() + " (SPI 预留拓展)");
        out.add(
            new ProviderAdapterDescriptor(
                ProviderCategory.SERVICE_REGISTRY,
                type.name(),
                label,
                available,
                false,
                available ? "已内置一级适配器" : "实现 ServiceRegistryProvider SPI 即可无缝接入"));
      }
    }
    if (category == null || category == ProviderCategory.CONFIG_CENTER) {
      Set<String> impl =
          configProviders.stream()
              .map(p -> p.configCenterType().name())
              .collect(Collectors.toSet());
      for (ConfigCenterType type : ConfigCenterType.values()) {
        boolean available = impl.contains(type.name());
        String label =
            configProviders.stream()
                .filter(p -> p.configCenterType() == type)
                .map(ConfigCenterProvider::displayName)
                .findFirst()
                .orElse(type.name() + " (SPI 预留拓展)");
        out.add(
            new ProviderAdapterDescriptor(
                ProviderCategory.CONFIG_CENTER,
                type.name(),
                label,
                available,
                available,
                available ? "已内置一级适配器" : "实现 ConfigCenterProvider SPI 即可无缝接入"));
      }
    }
    return out;
  }

  @Override
  public Page<ProviderConfigView> queryProviders(
      final Map<String, String> filters, final Pageable pageable) {
    actorAccess.requireSystemAuthority("infra.providers.view");
    seeder.ensureSeeded();
    String keyword = filters == null ? null : InfraActorAccess.trimToNull(filters.get("keyword"));
    List<ProviderConfigView> rows =
        repository.findAll().stream()
            .filter(
                e ->
                    keyword == null
                        || e.getCode().toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT))
                        || e.getName().toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT))
                        || e.getProviderType()
                            .toLowerCase(Locale.ROOT)
                            .contains(keyword.toLowerCase(Locale.ROOT)))
            .map(this::toView)
            .toList();
    Comparator<ProviderConfigView> defaultOrder =
        Comparator.comparing(
                ProviderConfigView::createdAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(ProviderConfigView::id, Comparator.nullsLast(Comparator.reverseOrder()));
    return InfraTableQuerySupport.pageList(rows, filters, pageable, defaultOrder);
  }

  @Override
  public List<ProviderConfigView> listEnabledProviders(final ProviderCategory category) {
    actorAccess.requireAnySystemView();
    seeder.ensureSeeded();
    if (category == null) {
      return repository.findAll().stream()
          .filter(InfraProviderConfigEntity::isEnabled)
          .map(this::toView)
          .toList();
    }
    return repository
        .findByCategoryAndEnabledTrueOrderByDefaultProviderDescNameAsc(category.name())
        .stream()
        .map(this::toView)
        .toList();
  }

  @Override
  public ProviderConfigView createProvider(final SaveProviderConfigRequest request) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.providers.manage");
    seeder.ensureSeeded();
    validateSaveRequest(request);
    return inWriteTx(
        () -> {
          String code = request.code().trim();
          if (repository.findByCode(code).isPresent()) {
            throw new InfraException(
                409,
                "INFRA_PROVIDER_CODE_EXISTS",
                "infra.error.providerCodeExists",
                "中间件连接编码已存在");
          }
          final Instant now = clock.instant();
          boolean isDefault = Boolean.TRUE.equals(request.defaultProvider());
          if (isDefault) {
            clearDefaultForCategory(request.category());
          }
          InfraProviderConfigEntity entity = new InfraProviderConfigEntity();
          entity.setId(UUID.randomUUID().toString());
          entity.setCode(code);
          entity.setName(request.name().trim());
          entity.setCategory(request.category().name());
          entity.setProviderType(request.providerType().trim().toUpperCase(Locale.ROOT));
          entity.setEndpoint(normalizeOptionalEndpoint(request.providerType(), request.endpoint()));
          entity.setUsername(InfraActorAccess.trimToNull(request.username()));
          entity.setSecretEncrypted(secretCipher.encrypt(InfraActorAccess.trimToNull(request.secret())));
          entity.setNamespaceOrVhost(InfraActorAccess.trimToNull(request.namespaceOrVhost()));
          entity.setOptionsJson(InfraActorAccess.trimToNull(request.optionsJson()));
          entity.setEnabled(request.enabled() == null || Boolean.TRUE.equals(request.enabled()));
          entity.setDefaultProvider(isDefault);
          entity.setHealthStatus(HealthStatus.UNKNOWN.name());
          entity.setCreatedAt(now);
          entity.setUpdatedAt(now);
          entity.setCreatedBy(actor.userId());
          entity.setUpdatedBy(actor.userId());
          repository.save(entity);
          recordAudit("PROVIDER", "CREATE", code, "新增中间件连接配置: " + entity.getName(), actor, now);
          return toView(entity);
        });
  }

  @Override
  public ProviderConfigView updateProvider(
      final String id, final SaveProviderConfigRequest request) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.providers.manage");
    validateSaveRequest(request);
    return inWriteTx(
        () -> {
          InfraProviderConfigEntity entity =
              repository
                  .findById(id)
                  .orElseThrow(
                      () ->
                          new InfraException(
                              404,
                              "INFRA_PROVIDER_NOT_FOUND",
                              "infra.error.providerNotFound",
                              "中间件连接配置不存在"));
          final Instant now = clock.instant();
          boolean isDefault = Boolean.TRUE.equals(request.defaultProvider());
          if (isDefault) {
            clearDefaultForCategory(request.category());
          }
          entity.setName(request.name().trim());
          entity.setCategory(request.category().name());
          entity.setProviderType(request.providerType().trim().toUpperCase(Locale.ROOT));
          entity.setEndpoint(normalizeOptionalEndpoint(request.providerType(), request.endpoint()));
          entity.setUsername(InfraActorAccess.trimToNull(request.username()));
          String newSecret = InfraActorAccess.trimToNull(request.secret());
          if (newSecret != null) {
            entity.setSecretEncrypted(secretCipher.encrypt(newSecret));
          }
          entity.setNamespaceOrVhost(InfraActorAccess.trimToNull(request.namespaceOrVhost()));
          entity.setOptionsJson(InfraActorAccess.trimToNull(request.optionsJson()));
          if (request.enabled() != null) {
            entity.setEnabled(request.enabled());
          }
          entity.setDefaultProvider(isDefault);
          entity.setUpdatedAt(now);
          entity.setUpdatedBy(actor.userId());
          repository.save(entity);
          recordAudit("PROVIDER", "UPDATE", entity.getCode(), "更新中间件连接配置: " + entity.getName(), actor, now);
          return toView(entity);
        });
  }

  @Override
  public void deleteProvider(final String id) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.providers.manage");
    inWriteTx(
        () -> {
          InfraProviderConfigEntity entity =
              repository
                  .findById(id)
                  .orElseThrow(
                      () ->
                          new InfraException(
                              404,
                              "INFRA_PROVIDER_NOT_FOUND",
                              "infra.error.providerNotFound",
                              "中间件连接配置不存在"));
          repository.delete(entity);
          recordAudit("PROVIDER", "DELETE", entity.getCode(), "删除中间件连接配置", actor, clock.instant());
          return null;
        });
  }

  /** Executes outbound connection probe strictly OUTSIDE any database transaction. */
  @Override
  public ProviderConnectionTestResult testProvider(final String id) {
    actorAccess.requireSystemAuthority("infra.providers.manage");
    InfraProviderConfigEntity entity =
        repository
            .findById(id)
            .orElseThrow(
                () ->
                    new InfraException(
                        404,
                        "INFRA_PROVIDER_NOT_FOUND",
                        "infra.error.providerNotFound",
                        "中间件连接配置不存在"));
    ProviderRuntimeConfig runtime = toRuntimeConfig(entity);
    ProviderConnectionTestResult result = executeProbeOutsideTx(runtime);
    inWriteTx(
        () -> {
          repository
              .findById(id)
              .ifPresent(
                  stored -> {
                    stored.setHealthStatus(result.status().name());
                    stored.setLastCheckedAt(result.checkedAt());
                    stored.setLastError(
                        result.status() == HealthStatus.UP ? null : result.message());
                    repository.save(stored);
                  });
          return null;
        });
    return result;
  }

  ProviderRuntimeConfig resolveActiveRuntimeConfig(
      final ProviderCategory category, final @Nullable String providerCode) {
    seeder.ensureSeeded();
    InfraProviderConfigEntity entity = null;
    if (providerCode != null && !providerCode.isBlank()) {
      entity =
          repository
              .findByCode(providerCode.trim())
              .filter(e -> category.name().equals(e.getCategory()) && e.isEnabled())
              .orElseThrow(
                  () ->
                      new InfraException(
                          404,
                          "INFRA_PROVIDER_NOT_FOUND",
                          "infra.error.providerNotFound",
                          "指定的中间件连接不可用或已停用"));
    } else {
      List<InfraProviderConfigEntity> candidates =
          repository.findByCategoryAndEnabledTrueOrderByDefaultProviderDescNameAsc(category.name());
      if (!candidates.isEmpty()) {
        entity = candidates.getFirst();
      }
    }
    if (entity == null) {
      throw new InfraException(
          404,
          "INFRA_NO_ACTIVE_PROVIDER",
          "infra.error.noActiveProvider",
          "当前分类尚未启用可用的中间件连接配置");
    }
    return toRuntimeConfig(entity);
  }

  MessageBrokerProvider resolveBrokerProvider(final String providerType) {
    return brokerProviders.stream()
        .filter(p -> p.brokerType().name().equalsIgnoreCase(providerType))
        .findFirst()
        .orElseThrow(
            () ->
                new InfraException(
                    501,
                    "INFRA_ADAPTER_NOT_IMPLEMENTED",
                    "infra.error.adapterNotImplemented",
                    "该消息队列类型的 SPI 适配器尚未安装: " + providerType));
  }

  ServiceRegistryProvider resolveRegistryProvider(final String providerType) {
    return registryProviders.stream()
        .filter(p -> p.registryType().name().equalsIgnoreCase(providerType))
        .findFirst()
        .orElseThrow(
            () ->
                new InfraException(
                    501,
                    "INFRA_ADAPTER_NOT_IMPLEMENTED",
                    "infra.error.adapterNotImplemented",
                    "该注册中心类型的 SPI 适配器尚未安装: " + providerType));
  }

  ConfigCenterProvider resolveConfigProvider(final String providerType) {
    return configProviders.stream()
        .filter(p -> p.configCenterType().name().equalsIgnoreCase(providerType))
        .findFirst()
        .orElseThrow(
            () ->
                new InfraException(
                    501,
                    "INFRA_ADAPTER_NOT_IMPLEMENTED",
                    "infra.error.adapterNotImplemented",
                    "该配置中心类型的 SPI 适配器尚未安装: " + providerType));
  }

  void recordAudit(
      final String domain,
      final String action,
      final String targetKey,
      final String summary,
      final ActorScope actor,
      final Instant now) {
    InfraOperationAuditEntity audit = new InfraOperationAuditEntity();
    audit.setId(UUID.randomUUID().toString());
    audit.setDomain(domain);
    audit.setAction(action);
    audit.setTargetKey(targetKey);
    audit.setSummary(summary);
    audit.setOperatorId(actor.userId());
    audit.setOperatorName(actor.operatorName());
    audit.setCreatedAt(now);
    auditRepository.save(audit);
  }

  private ProviderConnectionTestResult executeProbeOutsideTx(final ProviderRuntimeConfig runtime) {
    try {
      return switch (runtime.category()) {
        case MESSAGE_BROKER ->
            resolveBrokerProvider(runtime.providerType()).testConnection(runtime);
        case SERVICE_REGISTRY ->
            resolveRegistryProvider(runtime.providerType()).testConnection(runtime);
        case CONFIG_CENTER ->
            resolveConfigProvider(runtime.providerType()).testConnection(runtime);
      };
    } catch (InfraException ex) {
      return new ProviderConnectionTestResult(
          runtime.code(),
          runtime.providerType(),
          HealthStatus.UNKNOWN,
          0L,
          ex.getMessage(),
          clock.instant());
    }
  }

  private void validateSaveRequest(final SaveProviderConfigRequest request) {
    if (request == null
        || request.category() == null
        || InfraActorAccess.trimToNull(request.code()) == null
        || InfraActorAccess.trimToNull(request.name()) == null
        || InfraActorAccess.trimToNull(request.providerType()) == null) {
      throw new InfraException(
          400,
          "INFRA_PROVIDER_INVALID",
          "infra.error.providerInvalid",
          "编码、名称、分类与中间件类型均为必填项");
    }
  }

  private @Nullable String normalizeOptionalEndpoint(
      final String providerType, final @Nullable String endpoint) {
    String trimmed = InfraActorAccess.trimToNull(endpoint);
    if (trimmed == null) {
      if ("LOCAL_STANDALONE".equalsIgnoreCase(providerType)
          || "LOCAL_PROFILE".equalsIgnoreCase(providerType)) {
        return null;
      }
      throw new InfraException(
          400,
          "INFRA_ENDPOINT_REQUIRED",
          "infra.error.endpointRequired",
          "远程中间件必须配置 http 或 https 端点地址");
    }
    return httpSupport.validateEndpoint(trimmed);
  }

  private void clearDefaultForCategory(final ProviderCategory category) {
    List<InfraProviderConfigEntity> existing =
        repository.findByCategoryOrderByDefaultProviderDescNameAsc(category.name());
    for (InfraProviderConfigEntity item : existing) {
      if (item.isDefaultProvider()) {
        item.setDefaultProvider(false);
        repository.save(item);
      }
    }
  }

  @SuppressWarnings("unchecked")
  private ProviderRuntimeConfig toRuntimeConfig(final InfraProviderConfigEntity entity) {
    Map<String, Object> opts = Map.of();
    if (entity.getOptionsJson() != null && !entity.getOptionsJson().isBlank()) {
      try {
        opts = mapper.readValue(entity.getOptionsJson(), LinkedHashMap.class);
      } catch (Exception ignored) {
        opts = Map.of();
      }
    }
    return new ProviderRuntimeConfig(
        entity.getId(),
        entity.getCode(),
        entity.getName(),
        ProviderCategory.valueOf(entity.getCategory()),
        entity.getProviderType(),
        entity.getEndpoint(),
        entity.getUsername(),
        secretCipher.decrypt(entity.getSecretEncrypted()),
        entity.getNamespaceOrVhost(),
        opts);
  }

  private ProviderConfigView toView(final InfraProviderConfigEntity entity) {
    HealthStatus status;
    try {
      status = HealthStatus.valueOf(entity.getHealthStatus());
    } catch (Exception ignored) {
      status = HealthStatus.UNKNOWN;
    }
    return new ProviderConfigView(
        entity.getId(),
        entity.getCode(),
        entity.getName(),
        ProviderCategory.valueOf(entity.getCategory()),
        entity.getProviderType(),
        entity.getEndpoint(),
        entity.getUsername(),
        entity.getSecretEncrypted() != null && !entity.getSecretEncrypted().isBlank(),
        entity.getNamespaceOrVhost(),
        entity.isEnabled(),
        entity.isDefaultProvider(),
        status,
        entity.getLastCheckedAt(),
        entity.getLastError(),
        entity.getOptionsJson(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  private <T> T inWriteTx(final java.util.function.Supplier<T> action) {
    if (writeTx == null) {
      return action.get();
    }
    return writeTx.execute(status -> action.get());
  }
}
