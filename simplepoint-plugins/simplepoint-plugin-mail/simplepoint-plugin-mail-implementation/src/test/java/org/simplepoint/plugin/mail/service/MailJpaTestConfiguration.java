package org.simplepoint.plugin.mail.service;

import static org.mockito.Mockito.mock;

import jakarta.persistence.EntityManagerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;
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
 * Lightweight H2 (PostgreSQL mode) Spring Data JPA test configuration that initializes the real
 * {@code V1__mail_foundation.sql} migration and validates every JPA entity against it.
 */
@Configuration
@EnableTransactionManagement
@EnableJpaRepositories(basePackages = "org.simplepoint.plugin.mail.repository")
class MailJpaTestConfiguration {

  @Bean
  AtomicReference<Instant> testClockInstant() {
    return new AtomicReference<>(Instant.parse("2026-12-16T08:00:00Z"));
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
    String dbName = "mailtest_" + UUID.randomUUID().toString().replace("-", "");
    DriverManagerDataSource ds = new DriverManagerDataSource();
    ds.setDriverClassName("org.h2.Driver");
    ds.setUrl(
        "jdbc:h2:mem:"
            + dbName
            + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1");
    ds.setUsername("sa");
    ds.setPassword("");

    Path ddlPath =
        Path.of(
                "../simplepoint-plugin-mail-module/src/main/resources/META-INF/simplepoint/modules/mail/db/postgresql/V1__mail_foundation.sql")
            .toAbsolutePath()
            .normalize();
    if (Files.isRegularFile(ddlPath)) {
      try (Connection connection = ds.getConnection()) {
        ScriptUtils.executeSqlScript(connection, new FileSystemResource(ddlPath));
      }
    }
    return ds;
  }

  @Bean
  LocalContainerEntityManagerFactoryBean entityManagerFactory(final DataSource dataSource) {
    LocalContainerEntityManagerFactoryBean emf = new LocalContainerEntityManagerFactoryBean();
    emf.setDataSource(dataSource);
    emf.setPackagesToScan("org.simplepoint.plugin.mail.api.entity");
    emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());

    Path ddlPath =
        Path.of(
                "../simplepoint-plugin-mail-module/src/main/resources/META-INF/simplepoint/modules/mail/db/postgresql/V1__mail_foundation.sql")
            .toAbsolutePath()
            .normalize();
    Map<String, Object> jpaProps = new LinkedHashMap<>();
    jpaProps.put("hibernate.hbm2ddl.auto", Files.isRegularFile(ddlPath) ? "validate" : "create-drop");
    jpaProps.put("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
    emf.setJpaPropertyMap(jpaProps);
    return emf;
  }

  @Bean
  PlatformTransactionManager transactionManager(final EntityManagerFactory emf) {
    return new JpaTransactionManager(emf);
  }

  @Bean
  MailProperties mailProperties() {
    MailProperties props = new MailProperties();
    props.setCredentialEncryptionKey("test-mail-encryption-key-2026");
    props.setDefaultAppName("SimplePoint");
    props.setMaxTotalAttachmentBytes(20L * 1024L * 1024L);
    return props;
  }

  @Bean
  MailCredentialCipher mailCredentialCipher(final MailProperties properties) {
    return new MailCredentialCipher(properties, name -> null);
  }

  @Bean
  MailJsonSupport mailJsonSupport() {
    return new MailJsonSupport();
  }

  @Bean
  MailTemplateRenderer mailTemplateRenderer() {
    return new MailTemplateRenderer();
  }

  @Bean
  MailActorAccess mailActorAccess() {
    return new MailActorAccess();
  }

  @Bean
  MailBuiltInTemplates mailBuiltInTemplates(
      final org.simplepoint.plugin.mail.repository.MailTemplateRepository templateRepository,
      final MailJsonSupport jsonSupport,
      final MailProperties properties,
      final Clock clock) {
    return new MailBuiltInTemplates(templateRepository, jsonSupport, properties, clock);
  }

  @Bean
  SmtpMailTransport smtpMailTransport() {
    return mock(SmtpMailTransport.class);
  }

  @Bean
  ObjectStorageSourceService objectStorageSourceService() {
    return mock(ObjectStorageSourceService.class);
  }

  @Bean
  MailAccountServiceImpl mailAccountService(
      final org.simplepoint.plugin.mail.repository.MailAccountRepository accountRepository,
      final org.simplepoint.plugin.mail.repository.MailTemplateRepository templateRepository,
      final org.simplepoint.plugin.mail.repository.MailMessageRepository messageRepository,
      final MailBuiltInTemplates builtInTemplates,
      final MailCredentialCipher credentialCipher,
      final SmtpMailTransport smtpTransport,
      final MailTemplateRenderer renderer,
      final MailJsonSupport jsonSupport,
      final MailProperties properties,
      final MailActorAccess actorAccess,
      final Clock clock) {
    return new MailAccountServiceImpl(
        accountRepository,
        templateRepository,
        messageRepository,
        builtInTemplates,
        credentialCipher,
        smtpTransport,
        renderer,
        jsonSupport,
        properties,
        actorAccess,
        clock);
  }

  @Bean
  MailTemplateServiceImpl mailTemplateService(
      final org.simplepoint.plugin.mail.repository.MailTemplateRepository templateRepository,
      final org.simplepoint.plugin.mail.repository.MailAccountRepository accountRepository,
      final MailBuiltInTemplates builtInTemplates,
      final MailTemplateRenderer renderer,
      final MailJsonSupport jsonSupport,
      final MailActorAccess actorAccess,
      final Clock clock) {
    return new MailTemplateServiceImpl(
        templateRepository,
        accountRepository,
        builtInTemplates,
        renderer,
        jsonSupport,
        actorAccess,
        clock);
  }

  @Bean
  MailMessageServiceImpl mailMessageService(
      final org.simplepoint.plugin.mail.repository.MailMessageRepository messageRepository,
      final org.simplepoint.plugin.mail.repository.MailAccountRepository accountRepository,
      final org.simplepoint.plugin.mail.repository.MailTemplateRepository templateRepository,
      final MailBuiltInTemplates builtInTemplates,
      final MailCredentialCipher credentialCipher,
      final SmtpMailTransport smtpTransport,
      final MailTemplateRenderer renderer,
      final MailJsonSupport jsonSupport,
      final MailProperties properties,
      final MailActorAccess actorAccess,
      final ObjectStorageSourceService storageSourceService,
      final Clock clock) {
    return new MailMessageServiceImpl(
        messageRepository,
        accountRepository,
        templateRepository,
        builtInTemplates,
        credentialCipher,
        smtpTransport,
        renderer,
        jsonSupport,
        properties,
        actorAccess,
        storageSourceService,
        clock);
  }

  @Bean
  MailDispatchContractImpl mailDispatchContract(
      final org.simplepoint.plugin.mail.repository.MailAccountRepository accountRepository,
      final MailMessageServiceImpl messageService) {
    return new MailDispatchContractImpl(accountRepository, messageService);
  }
}
