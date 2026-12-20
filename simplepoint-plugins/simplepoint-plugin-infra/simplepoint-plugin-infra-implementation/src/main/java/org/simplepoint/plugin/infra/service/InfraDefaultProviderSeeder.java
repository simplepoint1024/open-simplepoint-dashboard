package org.simplepoint.plugin.infra.service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.entity.InfraProviderConfigEntity;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigCenterType;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.MessageBrokerType;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderCategory;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRegistryType;
import org.simplepoint.plugin.infra.repository.InfraProviderConfigRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Concurrency-safe, idempotent first-boot seeder ensuring every fresh empty-database boot comes up
 * with default working providers for service discovery, config center, and message broker.
 */
@Component
class InfraDefaultProviderSeeder {

  private final InfraProviderConfigRepository repository;
  private final InfraSecretCipher secretCipher;
  private final @Nullable Environment environment;
  private final @Nullable TransactionTemplate requiresNewTx;
  private final Clock clock;
  private final Object lock = new Object();
  private volatile boolean seeded;

  @Autowired
  InfraDefaultProviderSeeder(
      final InfraProviderConfigRepository repository,
      final InfraSecretCipher secretCipher,
      final @Nullable Environment environment,
      @Autowired(required = false) @Nullable final PlatformTransactionManager txManager) {
    this(repository, secretCipher, environment, txManager, Clock.systemUTC());
  }

  InfraDefaultProviderSeeder(
      final InfraProviderConfigRepository repository,
      final InfraSecretCipher secretCipher,
      final @Nullable Environment environment,
      final @Nullable PlatformTransactionManager txManager,
      final Clock clock) {
    this.repository = repository;
    this.secretCipher = secretCipher;
    this.environment = environment;
    if (txManager == null) {
      this.requiresNewTx = null;
    } else {
      TransactionTemplate template = new TransactionTemplate(txManager);
      template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
      template.setReadOnly(false);
      this.requiresNewTx = template;
    }
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  void ensureSeeded() {
    if (seeded) {
      return;
    }
    synchronized (lock) {
      if (seeded) {
        return;
      }
      try {
        if (requiresNewTx != null) {
          requiresNewTx.executeWithoutResult(status -> seedDefaultsInternal());
        } else {
          seedDefaultsInternal();
        }
      } catch (DataIntegrityViolationException ignored) {
        // Another node seeded concurrently
      }
      seeded = true;
    }
  }

  void resetForTest() {
    synchronized (lock) {
      seeded = false;
    }
  }

  private void seedDefaultsInternal() {
    Instant now = clock.instant();
    boolean consulEnabled =
        environment != null
            && Boolean.parseBoolean(environment.getProperty("spring.cloud.consul.enabled", "false"));
    String consulHost =
        environment == null
            ? "127.0.0.1"
            : environment.getProperty("spring.cloud.consul.host", "127.0.0.1");
    String consulPort =
        environment == null
            ? "8500"
            : environment.getProperty("spring.cloud.consul.port", "8500");
    String consulEndpoint = "http://" + consulHost + ":" + consulPort;
    String consulToken =
        environment == null
            ? null
            : InfraActorAccess.trimToNull(
                environment.getProperty(
                    "simplepoint.infra.consul.acl-token",
                    environment.getProperty(
                        "spring.cloud.consul.discovery.acl-token",
                        environment.getProperty("spring.cloud.consul.config.acl-token"))));
    String consulKvPrefix =
        environment == null
            ? "config"
            : environment.getProperty("simplepoint.infra.consul.kv-prefix", "config");

    if (!repository.existsByCategory(ProviderCategory.SERVICE_REGISTRY.name())) {
      saveIfAbsent(
          "local-standalone",
          "本地单机服务实例",
          ProviderCategory.SERVICE_REGISTRY,
          ServiceRegistryType.LOCAL_STANDALONE.name(),
          null,
          null,
          null,
          null,
          !consulEnabled,
          HealthStatus.UP,
          now);
      if (consulEnabled) {
        saveIfAbsent(
            "consul-default",
            "Consul 注册中心",
            ProviderCategory.SERVICE_REGISTRY,
            ServiceRegistryType.CONSUL.name(),
            consulEndpoint,
            null,
            consulToken,
            null,
            true,
            HealthStatus.UNKNOWN,
            now);
      }
    }

    if (!repository.existsByCategory(ProviderCategory.CONFIG_CENTER.name())) {
      saveIfAbsent(
          "local-profile",
          "本地配置库",
          ProviderCategory.CONFIG_CENTER,
          ConfigCenterType.LOCAL_PROFILE.name(),
          null,
          null,
          null,
          "default",
          !consulEnabled,
          HealthStatus.UP,
          now);
      if (consulEnabled) {
        saveIfAbsent(
            "consul-kv-default",
            "Consul KV 配置中心",
            ProviderCategory.CONFIG_CENTER,
            ConfigCenterType.CONSUL_KV.name(),
            consulEndpoint,
            null,
            consulToken,
            consulKvPrefix,
            true,
            HealthStatus.UNKNOWN,
            now);
      }
    }

    if (!repository.existsByCategory(ProviderCategory.MESSAGE_BROKER.name())) {
      String rabbitHost =
          environment == null
              ? "127.0.0.1"
              : environment.getProperty("spring.rabbitmq.host", "127.0.0.1");
      String mgmtPort =
          environment == null
              ? "15672"
              : environment.getProperty("simplepoint.infra.rabbitmq.management-port", "15672");
      String rabbitUser =
          environment == null
              ? "guest"
              : environment.getProperty(
                  "simplepoint.infra.rabbitmq.management-username",
                  environment.getProperty("spring.rabbitmq.username", "guest"));
      String rabbitPass =
          environment == null
              ? null
              : environment.getProperty(
                  "simplepoint.infra.rabbitmq.management-password",
                  environment.getProperty("spring.rabbitmq.password"));
      String rabbitVhost =
          environment == null
              ? "/"
              : environment.getProperty("spring.rabbitmq.virtual-host", "/");
      saveIfAbsent(
          "rabbitmq-default",
          "RabbitMQ 集群",
          ProviderCategory.MESSAGE_BROKER,
          MessageBrokerType.RABBITMQ.name(),
          "http://" + rabbitHost + ":" + mgmtPort,
          rabbitUser,
          rabbitPass,
          rabbitVhost,
          true,
          HealthStatus.UNKNOWN,
          now);
    }
  }

  private void saveIfAbsent(
      final String code,
      final String name,
      final ProviderCategory category,
      final String providerType,
      final @Nullable String endpoint,
      final @Nullable String username,
      final @Nullable String rawSecret,
      final @Nullable String namespaceOrVhost,
      final boolean isDefault,
      final HealthStatus status,
      final Instant now) {
    if (repository.findByCode(code).isPresent()) {
      return;
    }
    InfraProviderConfigEntity entity = new InfraProviderConfigEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setCode(code);
    entity.setName(name);
    entity.setCategory(category.name());
    entity.setProviderType(providerType);
    entity.setEndpoint(endpoint);
    entity.setUsername(username);
    entity.setSecretEncrypted(secretCipher.encrypt(rawSecret));
    entity.setNamespaceOrVhost(namespaceOrVhost);
    entity.setEnabled(true);
    entity.setDefaultProvider(isDefault);
    entity.setHealthStatus(status.name());
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    entity.setCreatedBy("system");
    entity.setUpdatedBy("system");
    repository.save(entity);
  }
}
