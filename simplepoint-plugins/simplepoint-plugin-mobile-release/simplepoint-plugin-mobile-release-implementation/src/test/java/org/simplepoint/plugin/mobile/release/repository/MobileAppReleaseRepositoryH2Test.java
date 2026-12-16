package org.simplepoint.plugin.mobile.release.repository;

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
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.mobile.release.api.entity.MobileAppReleaseEntity;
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

class MobileAppReleaseRepositoryH2Test {

  @Test
  void migrationSqlMatchesJpaMappingAndRepositoryQueriesInH2PostgreSqlMode() throws Exception {
    String jdbcUrl = "jdbc:h2:mem:mobile_release_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
    DriverManagerDataSource dataSource = new DriverManagerDataSource(jdbcUrl, "sa", "");

    Path sqlFile =
        Path.of(
            "../simplepoint-plugin-mobile-release-module/src/main/resources/META-INF/simplepoint/"
                + "modules/mobile-release/db/postgresql/V1__mobile_release_foundation.sql");
    String ddl = Files.readString(sqlFile, StandardCharsets.UTF_8);
    try (Connection conn = dataSource.getConnection();
        Statement stmt = conn.createStatement()) {
      for (String rawStatement : ddl.split(";")) {
        String trimmed = rawStatement.trim();
        if (!trimmed.isEmpty()) {
          stmt.execute(trimmed);
        }
      }
    }

    try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
      ctx.registerBean(DataSource.class, () -> dataSource);
      ctx.register(TestJpaConfig.class);
      ctx.refresh();

      MobileAppReleaseRepository repo = ctx.getBean(MobileAppReleaseRepository.class);
      Instant now = Instant.parse("2026-12-16T09:30:00Z");

      MobileAppReleaseEntity oldRel = release("r1", "ANDROID", "1.0.0", 100L, "PUBLISHED", now);
      MobileAppReleaseEntity newRel =
          release("r2", "ANDROID", "1.1.0", 200L, "PUBLISHED", now.plusSeconds(10));
      MobileAppReleaseEntity deletedRel =
          release("r3", "ANDROID", "2.0.0", 300L, "PUBLISHED", now.plusSeconds(20));
      deletedRel.setDeletedAt(now.plusSeconds(30));
      repo.saveAll(List.of(oldRel, newRel, deletedRel));

      assertTrue(repo.findByIdAndDeletedAtIsNull("r2").isPresent());
      assertTrue(repo.findByIdAndDeletedAtIsNull("r3").isEmpty());
      assertEquals(
          "r2",
          repo.findTopByPlatformAndStatusAndDeletedAtIsNullOrderByBuildNumberDesc(
                  "ANDROID", "PUBLISHED")
              .orElseThrow()
              .getId());
      assertTrue(repo.existsByPlatformAndBuildNumberAndDeletedAtIsNull("ANDROID", 200L));
      assertFalse(repo.existsByPlatformAndBuildNumberAndDeletedAtIsNull("ANDROID", 300L));
      assertFalse(repo.existsByPlatformAndBuildNumberAndIdNotAndDeletedAtIsNull("ANDROID", 200L, "r2"));
      assertTrue(repo.existsByPlatformAndBuildNumberAndIdNotAndDeletedAtIsNull("ANDROID", 200L, "r1"));

      List<MobileAppReleaseEntity> ordered =
          repo.findAllByDeletedAtIsNullOrderByBuildNumberDescCreatedAtDesc();
      assertEquals(List.of("r2", "r1"), ordered.stream().map(MobileAppReleaseEntity::getId).toList());
    }
  }

  private static MobileAppReleaseEntity release(
      final String id,
      final String platform,
      final String versionName,
      final long buildNumber,
      final String status,
      final Instant createdAt) {
    MobileAppReleaseEntity entity = new MobileAppReleaseEntity();
    entity.setId(id);
    entity.setPlatform(platform);
    entity.setVersionName(versionName);
    entity.setBuildNumber(buildNumber);
    entity.setStatus(status);
    entity.setForceUpdate(false);
    entity.setCreatedAt(createdAt);
    entity.setUpdatedAt(createdAt);
    return entity;
  }

  @Configuration(proxyBeanMethods = false)
  @EnableTransactionManagement
  @EnableJpaRepositories(basePackageClasses = MobileAppReleaseRepository.class)
  static class TestJpaConfig {

    @Bean
    LocalContainerEntityManagerFactoryBean entityManagerFactory(final DataSource dataSource) {
      LocalContainerEntityManagerFactoryBean bean = new LocalContainerEntityManagerFactoryBean();
      bean.setDataSource(dataSource);
      bean.setPackagesToScan("org.simplepoint.plugin.mobile.release.api.entity");
      bean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
      bean.setJpaPropertyMap(
          Map.of(
              "hibernate.hbm2ddl.auto", "validate",
              "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect"));
      return bean;
    }

    @Bean
    PlatformTransactionManager transactionManager(final EntityManagerFactory emf) {
      return new JpaTransactionManager(emf);
    }
  }
}
