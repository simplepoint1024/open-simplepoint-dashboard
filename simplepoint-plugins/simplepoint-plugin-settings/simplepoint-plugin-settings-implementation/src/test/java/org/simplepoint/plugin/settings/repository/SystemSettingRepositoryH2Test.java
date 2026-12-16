package org.simplepoint.plugin.settings.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.persistence.EntityManagerFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.settings.api.constants.SystemSettingKeys;
import org.simplepoint.plugin.settings.api.entity.SystemSettingEntity;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingUpdateRequest;
import org.simplepoint.plugin.settings.service.SystemSettingServiceImpl;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * Verifies the PostgreSQL migration DDL on H2 in PostgreSQL compatibility mode, validates
 * {@link SystemSettingEntity} JPA schema mapping, and exercises real Spring Data JPA queries.
 */
class SystemSettingRepositoryH2Test {

  private static AnnotationConfigApplicationContext context;
  private static SystemSettingRepository repository;
  private static SystemSettingServiceImpl service;

  @BeforeAll
  static void setUpAll() throws Exception {
    context = new AnnotationConfigApplicationContext(H2JpaTestConfig.class);
    repository = context.getBean(SystemSettingRepository.class);
    service = new SystemSettingServiceImpl(repository, null, null);
  }

  @AfterAll
  static void tearDownAll() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    if (context != null) {
      context.close();
    }
  }

  @Test
  void migrationSqlMatchesJpaEntityAndSupportsFullRepositoryAndServiceFlow() {
    service.ensureBuiltInSettings();

    List<SystemSettingEntity> active =
        repository.findAllByDeletedAtIsNullOrderBySortOrderAscSettingKeyAsc();
    assertEquals(3, active.size());
    assertEquals(
        SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_EMAIL_VERIFICATION,
        active.get(0).getSettingKey());
    assertEquals(
        SystemSettingKeys.AUTH_REGISTRATION_REQUIRE_PHONE_VERIFICATION,
        active.get(1).getSettingKey());
    assertEquals(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, active.get(2).getSettingKey());

    assertEquals(3, repository.findByPublicReadableTrueAndDeletedAtIsNull().size());
    assertTrue(
        repository
            .findBySettingKeyAndDeletedAtIsNull(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA)
            .isPresent());

    AuthorizationContext adminCtx = new AuthorizationContext();
    adminCtx.setUserId("h2-sys-admin");
    adminCtx.setScopeType(AuthorizationScopeType.SYSTEM);
    adminCtx.setIsAdministrator(true);
    adminCtx.setAttributes(Map.of("username", "root-admin"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, adminCtx);

    service.update(
        SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA,
        new SystemSettingUpdateRequest(null, null, null, "true", null, null, null));

    AuthSecurityPolicyView policy = service.getAuthSecurityPolicy();
    assertFalse(policy.requireEmailVerificationOnRegister());
    assertFalse(policy.requirePhoneVerificationOnRegister());
    assertTrue(policy.enforceTwoFactor());

    // Soft-deleted entity excluded by DeletedAtIsNull queries
    SystemSettingEntity custom = new SystemSettingEntity();
    custom.setId("custom-h2-1");
    custom.setSettingKey("general.h2.deleted_probe");
    custom.setCategory("GENERAL");
    custom.setName("Deleted Probe");
    custom.setValueType("STRING");
    custom.setSettingValue("v");
    custom.setPublicReadable(true);
    custom.setCreatedAt(Instant.now());
    custom.setUpdatedAt(Instant.now());
    custom.setDeletedAt(Instant.now());
    repository.save(custom);

    assertTrue(repository.findBySettingKey("general.h2.deleted_probe").isPresent());
    assertTrue(repository.findBySettingKeyAndDeletedAtIsNull("general.h2.deleted_probe").isEmpty());
  }

  @Configuration
  @EnableTransactionManagement
  @EnableJpaRepositories(basePackageClasses = SystemSettingRepository.class)
  static class H2JpaTestConfig {

    @Bean
    DataSource dataSource() throws Exception {
      DriverManagerDataSource ds = new DriverManagerDataSource();
      ds.setDriverClassName("org.h2.Driver");
      ds.setUrl("jdbc:h2:mem:settings_h2_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
      ds.setUsername("sa");
      ds.setPassword("");

      Path migrationPath =
          Path.of(
              "../simplepoint-plugin-settings-module/src/main/resources/META-INF/simplepoint"
                  + "/modules/settings/db/postgresql/V1__system_settings_foundation.sql");
      String ddl =
          Files.readAllLines(migrationPath, StandardCharsets.UTF_8).stream()
              .filter(line -> !line.trim().startsWith("--"))
              .reduce("", (a, b) -> a + "\n" + b);
      try (Connection conn = ds.getConnection();
          Statement stmt = conn.createStatement()) {
        for (String statement : ddl.split(";")) {
          String trimmed = statement.trim();
          if (!trimmed.isEmpty()) {
            stmt.execute(trimmed);
          }
        }
      }
      return ds;
    }

    @Bean
    LocalContainerEntityManagerFactoryBean entityManagerFactory(final DataSource dataSource) {
      LocalContainerEntityManagerFactoryBean emf = new LocalContainerEntityManagerFactoryBean();
      emf.setDataSource(dataSource);
      emf.setPackagesToScan("org.simplepoint.plugin.settings.api.entity");
      emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
      Properties jpaProps = new Properties();
      jpaProps.setProperty("hibernate.hbm2ddl.auto", "validate");
      jpaProps.setProperty("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
      emf.setJpaProperties(jpaProps);
      return emf;
    }

    @Bean
    PlatformTransactionManager transactionManager(final EntityManagerFactory emf) {
      return new JpaTransactionManager(emf);
    }
  }
}
