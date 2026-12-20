package org.simplepoint.plugin.registry.service;

import jakarta.persistence.EntityManagerFactory;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionDeclaration;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginManifestSpec;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginPreflightItem;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UninstallPolicyMode;
import org.simplepoint.plugin.registry.api.spi.PluginCatalogContributor;
import org.simplepoint.plugin.registry.api.spi.PluginUninstallGuard;
import org.simplepoint.plugin.registry.repository.PluginCatalogRepository;
import org.simplepoint.plugin.registry.repository.PluginExtensionIndexRepository;
import org.simplepoint.plugin.registry.repository.PluginLifecycleAuditRepository;
import org.simplepoint.plugin.registry.repository.PluginTenantActivationRepository;
import org.simplepoint.plugin.registry.repository.PluginVersionRepository;
import org.simplepoint.plugin.registry.service.PluginRemoteHealthChecker.HealthProbeClient;
import org.simplepoint.plugin.registry.service.PluginRemoteHealthChecker.ProbeResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.FileSystemResource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * Lightweight H2 (PostgreSQL mode) Spring Data JPA test configuration that executes the real {@code
 * V1__plugin_registry_foundation.sql} migration and validates all 5 JPA entities against it.
 */
@Configuration
@EnableTransactionManagement
@EnableJpaRepositories(basePackages = "org.simplepoint.plugin.registry.repository")
class PluginJpaTestConfiguration {

  @Bean
  AtomicReference<Instant> testClockInstant() {
    return new AtomicReference<>(Instant.parse("2026-12-17T08:00:00Z"));
  }

  @Bean
  Clock testClock(final AtomicReference<Instant> currentInstant) {
    return new Clock() {
      @Override
      public ZoneId getZone() {
        return ZoneOffset.UTC;
      }

      @Override
      public Clock withZone(final ZoneId zone) {
        return this;
      }

      @Override
      public Instant instant() {
        return currentInstant.get();
      }
    };
  }

  @Bean
  DataSource dataSource() throws Exception {
    String dbName = "plgtest_" + UUID.randomUUID().toString().replace("-", "");
    DriverManagerDataSource ds = new DriverManagerDataSource();
    ds.setDriverClassName("org.h2.Driver");
    ds.setUrl(
        "jdbc:h2:mem:"
            + dbName
            + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1");
    ds.setUsername("sa");
    ds.setPassword("");

    Path ddlDir =
        Path.of(
                "../simplepoint-plugin-registry-module/src/main/resources/META-INF/simplepoint/"
                    + "modules/plugin-registry/db/postgresql")
            .toAbsolutePath()
            .normalize();
    Path v1Path = ddlDir.resolve("V1__plugin_registry_foundation.sql");
    Path v2Path = ddlDir.resolve("V2__plugin_registry_extension_scope.sql");
    Path v3Path = ddlDir.resolve("V3__plugin_registry_resource_binding.sql");
    if (Files.isRegularFile(v1Path)) {
      try (Connection connection = ds.getConnection()) {
        ScriptUtils.executeSqlScript(connection, new FileSystemResource(v1Path));
        if (Files.isRegularFile(v2Path)) {
          ScriptUtils.executeSqlScript(connection, new FileSystemResource(v2Path));
        }
        if (Files.isRegularFile(v3Path)) {
          ScriptUtils.executeSqlScript(connection, new FileSystemResource(v3Path));
        }
      }
    }
    return ds;
  }

  @Bean
  LocalContainerEntityManagerFactoryBean entityManagerFactory(final DataSource dataSource) {
    LocalContainerEntityManagerFactoryBean emf = new LocalContainerEntityManagerFactoryBean();
    emf.setDataSource(dataSource);
    emf.setPackagesToScan("org.simplepoint.plugin.registry.api.entity");
    emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());

    Path ddlPath =
        Path.of(
                "../simplepoint-plugin-registry-module/src/main/resources/META-INF/simplepoint/"
                    + "modules/plugin-registry/db/postgresql/V1__plugin_registry_foundation.sql")
            .toAbsolutePath()
            .normalize();
    Map<String, Object> jpaProps = new LinkedHashMap<>();
    jpaProps.put(
        "hibernate.hbm2ddl.auto", Files.isRegularFile(ddlPath) ? "validate" : "create-drop");
    jpaProps.put("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
    emf.setJpaPropertyMap(jpaProps);
    return emf;
  }

  @Bean
  PlatformTransactionManager transactionManager(final EntityManagerFactory emf) {
    return new JpaTransactionManager(emf);
  }

  @Bean
  PluginRegistryProperties pluginRegistryProperties() {
    return new PluginRegistryProperties();
  }

  @Bean
  PluginJsonSupport pluginJsonSupport() {
    return new PluginJsonSupport();
  }

  @Bean
  PluginPackageVerifier pluginPackageVerifier(final PluginJsonSupport jsonSupport) {
    return new PluginPackageVerifier(jsonSupport);
  }

  @Bean
  PluginEndpointSafetyGuard pluginEndpointSafetyGuard(final PluginRegistryProperties properties) {
    return new PluginEndpointSafetyGuard(
        properties,
        host -> {
          if (host.endsWith(".example.com") || host.endsWith(".example")) {
            return new InetAddress[] {
              InetAddress.getByAddress(host, new byte[] {93, (byte) 184, (byte) 216, 34})
            };
          }
          return InetAddress.getAllByName(host);
        });
  }

  @Bean
  AtomicInteger testHealthStatusCode() {
    return new AtomicInteger(200);
  }

  @Bean
  PluginRemoteHealthChecker pluginRemoteHealthChecker(
      final PluginEndpointSafetyGuard safetyGuard,
      final PluginRegistryProperties properties,
      final AtomicInteger healthStatusCode,
      final Clock clock) {
    HealthProbeClient stubClient =
        (uri, timeoutMs) -> {
          int status = healthStatusCode.get();
          if (status < 0) {
            throw new IOException("connection refused");
          }
          return new ProbeResponse(status);
        };
    return new PluginRemoteHealthChecker(safetyGuard, properties, stubClient, clock);
  }

  @Bean
  PluginExtensionIndexSupport pluginExtensionIndexSupport(
      final PluginExtensionIndexRepository extensionRepository,
      final PluginJsonSupport jsonSupport) {
    return new PluginExtensionIndexSupport(extensionRepository, jsonSupport);
  }

  @Bean
  PluginCatalogViewMapper pluginCatalogViewMapper(final PluginJsonSupport jsonSupport) {
    return new PluginCatalogViewMapper(jsonSupport);
  }

  @Bean
  PluginPackageBuilder pluginPackageBuilder(
      final PluginExtensionIndexRepository extensionRepository,
      final PluginCatalogRepository catalogRepository,
      final PluginVersionRepository versionRepository,
      final PluginPackageVerifier packageVerifier,
      final PluginJsonSupport jsonSupport) {
    return new PluginPackageBuilder(
        extensionRepository, catalogRepository, versionRepository, packageVerifier, jsonSupport);
  }

  @Bean
  PluginTenantQuerySupport pluginTenantQuerySupport(
      final PluginCatalogRepository catalogRepository,
      final PluginVersionRepository versionRepository,
      final PluginExtensionIndexRepository extensionRepository,
      final PluginTenantActivationRepository activationRepository,
      final PluginCatalogViewMapper viewMapper,
      final PluginEndpointSafetyGuard endpointSafetyGuard,
      final PluginJsonSupport jsonSupport) {
    return new PluginTenantQuerySupport(
        catalogRepository,
        versionRepository,
        extensionRepository,
        activationRepository,
        viewMapper,
        endpointSafetyGuard,
        jsonSupport);
  }

  @Bean
  PluginActorAccess pluginActorAccess() {
    return new PluginActorAccess();
  }

  @Bean
  AtomicReference<List<PluginPreflightItem>> invoiceGuardFindings() {
    return new AtomicReference<>(List.of());
  }

  @Bean
  PluginCatalogContributor sampleExtraContributor() {
    return () ->
        new PluginManifestSpec(
            PluginRegistryModels.SCHEMA_VERSION,
            "com.simplepoint.seal",
            "1.0.0",
            PluginTier.NATIVE_COMPOSABLE,
            "电子印章",
            null,
            "企业电子印章用印审批与存证",
            null,
            "SimplePoint Official",
            "SafetyCertificateOutlined",
            "1.0.0",
            List.of("identity"),
            List.of("PLATFORM", "TENANT"),
            "seal",
            "/seal",
            null,
            "seal",
            "/seal/mf/mf-manifest.json",
            "1.0.0",
            List.of(
                new ExtensionDeclaration(
                    ExtensionType.PORTAL_WIDGET,
                    "seal.pending_approvals@1",
                    "1.0.0",
                    "待审批用印",
                    "展示待处理用印申请数量",
                    "seal.view",
                    "mf://seal/PendingWidget",
                    Map.of())),
            UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
            30,
            Boolean.TRUE);
  }

  @Bean
  PluginUninstallGuard invoiceUninstallGuard(
      final AtomicReference<List<PluginPreflightItem>> findingsRef) {
    return new PluginUninstallGuard() {
      @Override
      public String pluginId() {
        return PluginBuiltInCatalogDefaults.BUILTIN_INVOICE_PLUGIN_ID;
      }

      @Override
      public List<PluginPreflightItem> inspectUninstall(final String tenantId) {
        return findingsRef.get();
      }
    };
  }

  @Bean
  PluginBuiltInCatalogSynchronizer pluginBuiltInCatalogSynchronizer(
      final PluginCatalogRepository catalogRepository,
      final PluginVersionRepository versionRepository,
      final PluginLifecycleAuditRepository auditRepository,
      final PluginExtensionIndexSupport extensionSupport,
      final PluginJsonSupport jsonSupport,
      final List<PluginCatalogContributor> contributors,
      final PlatformTransactionManager transactionManager,
      final Clock clock) {
    return new PluginBuiltInCatalogSynchronizer(
        catalogRepository,
        versionRepository,
        auditRepository,
        extensionSupport,
        jsonSupport,
        contributors,
        transactionManager,
        clock);
  }

  @Bean
  PluginBuiltInCatalogSeeder pluginBuiltInCatalogSeeder(
      final PluginRegistryProperties properties,
      final PluginBuiltInCatalogSynchronizer synchronizer) {
    return new PluginBuiltInCatalogSeeder(properties, synchronizer);
  }

  @Bean
  PluginManagementServiceImpl pluginManagementService(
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
      final PluginBuiltInCatalogSynchronizer synchronizer,
      final List<PluginUninstallGuard> guards,
      final PlatformTransactionManager transactionManager,
      final Clock clock) {
    return new PluginManagementServiceImpl(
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
        synchronizer,
        guards,
        null,
        transactionManager,
        clock);
  }

  @Bean
  PluginRegistryPortImpl pluginRegistryPort(
      final PluginTenantQuerySupport tenantQuerySupport,
      final PluginBuiltInCatalogSynchronizer synchronizer) {
    return new PluginRegistryPortImpl(tenantQuerySupport, synchronizer);
  }
}
