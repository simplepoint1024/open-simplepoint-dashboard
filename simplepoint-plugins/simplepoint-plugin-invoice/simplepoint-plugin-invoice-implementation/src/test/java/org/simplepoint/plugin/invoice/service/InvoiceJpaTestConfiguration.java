package org.simplepoint.plugin.invoice.service;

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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.simplepoint.plugin.ai.core.api.service.AiVisionPort;
import org.simplepoint.plugin.invoice.api.spi.InvoiceOcrProvider;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationProvider;
import org.simplepoint.plugin.invoice.repository.InvoiceAccountingEntityRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceAllocationEventRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceAllocationRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceComplianceRuleRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceFileRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceLineRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceProviderConfigRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceRiskAlertRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceShareGrantRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceVerificationRepository;
import org.simplepoint.plugin.invoice.service.parser.DigitalXmlInvoiceParser;
import org.simplepoint.plugin.invoice.service.parser.InvoiceParsingPipeline;
import org.simplepoint.plugin.invoice.service.parser.OfdInvoiceParser;
import org.simplepoint.plugin.invoice.service.parser.PdfInvoiceParser;
import org.simplepoint.plugin.invoice.service.provider.AiVisionOcrProvider;
import org.simplepoint.plugin.invoice.service.provider.BuiltinSandboxVerificationProvider;
import org.simplepoint.plugin.invoice.service.provider.HttpWebhookOcrProvider;
import org.simplepoint.plugin.invoice.service.provider.HttpWebhookVerificationProvider;
import org.simplepoint.plugin.invoice.service.provider.InvoiceProviderRegistry;
import org.simplepoint.plugin.invoice.service.provider.WebhookEndpointValidator;
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;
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
 * Lightweight H2 (PostgreSQL mode) Spring Data JPA test configuration initializing the real
 * {@code V1__invoice_foundation.sql} migration and validating all 10 JPA entities against it.
 */
@Configuration
@EnableTransactionManagement
@EnableJpaRepositories(basePackages = "org.simplepoint.plugin.invoice.repository")
class InvoiceJpaTestConfiguration {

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
    String dbName = "invoicetest_" + UUID.randomUUID().toString().replace("-", "");
    DriverManagerDataSource ds = new DriverManagerDataSource();
    ds.setDriverClassName("org.h2.Driver");
    ds.setUrl(
        "jdbc:h2:mem:"
            + dbName
            + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1");
    ds.setUsername("sa");
    ds.setPassword("");

    List<Path> ddlPaths = resolveMigrationSqlPaths();
    if (!ddlPaths.isEmpty()) {
      try (Connection connection = ds.getConnection()) {
        for (Path ddlPath : ddlPaths) {
          ScriptUtils.executeSqlScript(connection, new FileSystemResource(ddlPath));
        }
      }
    }
    return ds;
  }

  @Bean
  LocalContainerEntityManagerFactoryBean entityManagerFactory(final DataSource dataSource) {
    LocalContainerEntityManagerFactoryBean emf = new LocalContainerEntityManagerFactoryBean();
    emf.setDataSource(dataSource);
    emf.setPackagesToScan("org.simplepoint.plugin.invoice.api.entity");
    emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());

    List<Path> ddlPaths = resolveMigrationSqlPaths();
    Map<String, Object> jpaProps = new LinkedHashMap<>();
    jpaProps.put("hibernate.hbm2ddl.auto", !ddlPaths.isEmpty() ? "validate" : "create-drop");
    jpaProps.put("hibernate.dialect", "org.hibernate.dialect.H2Dialect");
    emf.setJpaPropertyMap(jpaProps);
    return emf;
  }

  private static List<Path> resolveMigrationSqlPaths() {
    Path dir =
        Path.of(
                "../simplepoint-plugin-invoice-module/src/main/resources/META-INF/simplepoint/"
                    + "modules/invoice/db/postgresql")
            .toAbsolutePath()
            .normalize();
    List<Path> paths =
        List.of(
            dir.resolve("V1__invoice_foundation.sql"),
            dir.resolve("V2__invoice_traceability_enrichment.sql"));
    return paths.stream().filter(Files::isRegularFile).toList();
  }

  @Bean
  PlatformTransactionManager transactionManager(final EntityManagerFactory emf) {
    return new JpaTransactionManager(emf);
  }

  @Bean
  InvoiceProperties invoiceProperties() {
    InvoiceProperties props = new InvoiceProperties();
    props.setCredentialEncryptionKey("test-invoice-encryption-key-2026");
    return props;
  }

  @Bean
  InvoiceCredentialCipher invoiceCredentialCipher(final InvoiceProperties props) {
    return new InvoiceCredentialCipher(props, name -> null);
  }

  @Bean
  InvoiceJsonSupport invoiceJsonSupport() {
    return new InvoiceJsonSupport();
  }

  @Bean
  InvoiceActorAccess invoiceActorAccess() {
    return new InvoiceActorAccess();
  }

  @Bean
  InvoiceAccessPolicy invoiceAccessPolicy() {
    return new InvoiceAccessPolicy();
  }

  @Bean
  InvoiceAllocationCalculator invoiceAllocationCalculator() {
    return new InvoiceAllocationCalculator();
  }

  @Bean
  InvoiceTenantDefaults invoiceTenantDefaults(
      final InvoiceAccountingEntityRepository entityRepo,
      final InvoiceComplianceRuleRepository ruleRepo,
      final InvoiceJsonSupport jsonSupport,
      final Clock clock) {
    return new InvoiceTenantDefaults(entityRepo, ruleRepo, jsonSupport, clock);
  }

  @Bean
  InvoiceComplianceEngine invoiceComplianceEngine(
      final InvoiceJsonSupport jsonSupport, final Clock clock) {
    return new InvoiceComplianceEngine(jsonSupport, clock);
  }

  @Bean
  InvoiceDedupEngine invoiceDedupEngine(
      final InvoiceRepository invoiceRepo,
      final InvoiceShareGrantRepository shareRepo,
      final InvoiceAccessPolicy accessPolicy) {
    return new InvoiceDedupEngine(invoiceRepo, shareRepo, accessPolicy);
  }

  @Bean
  InvoiceViewMapper invoiceViewMapper(
      final InvoiceJsonSupport jsonSupport, final InvoiceCredentialCipher cipher) {
    return new InvoiceViewMapper(jsonSupport, cipher);
  }

  @Bean
  WebhookEndpointValidator webhookEndpointValidator(final InvoiceProperties props) {
    return new WebhookEndpointValidator(props);
  }

  @Bean
  BuiltinSandboxVerificationProvider builtinSandboxVerificationProvider(
      final InvoiceJsonSupport jsonSupport, final Clock clock) {
    return new BuiltinSandboxVerificationProvider(jsonSupport, clock);
  }

  @Bean
  HttpWebhookVerificationProvider httpWebhookVerificationProvider(
      final WebhookEndpointValidator validator, final InvoiceJsonSupport jsonSupport) {
    return new HttpWebhookVerificationProvider(validator, jsonSupport);
  }

  @Bean
  HttpWebhookOcrProvider httpWebhookOcrProvider(
      final WebhookEndpointValidator validator, final InvoiceJsonSupport jsonSupport) {
    return new HttpWebhookOcrProvider(validator, jsonSupport);
  }

  @Bean
  AiVisionPort aiVisionPort() {
    return mock(AiVisionPort.class);
  }

  @Bean
  AiVisionOcrProvider aiVisionOcrProvider(
      final AiVisionPort aiVisionPort, final InvoiceJsonSupport jsonSupport, final Clock clock) {
    return new AiVisionOcrProvider(aiVisionPort, jsonSupport, clock);
  }

  @Bean
  SchedulerControlPort schedulerControlPort() {
    return mock(SchedulerControlPort.class);
  }

  @Bean
  InvoiceProviderRegistry invoiceProviderRegistry(
      final InvoiceProviderConfigRepository providerRepo,
      final InvoiceCredentialCipher cipher,
      final InvoiceJsonSupport jsonSupport,
      final List<InvoiceOcrProvider> ocrProviders,
      final List<InvoiceVerificationProvider> verificationProviders) {
    return new InvoiceProviderRegistry(
        providerRepo, cipher, jsonSupport, ocrProviders, verificationProviders);
  }

  @Bean
  DigitalXmlInvoiceParser digitalXmlInvoiceParser(final InvoiceProperties props) {
    return new DigitalXmlInvoiceParser(props);
  }

  @Bean
  OfdInvoiceParser ofdInvoiceParser(
      final DigitalXmlInvoiceParser xmlParser, final InvoiceProperties props) {
    return new OfdInvoiceParser(xmlParser, props);
  }

  @Bean
  PdfInvoiceParser pdfInvoiceParser(final InvoiceProperties props) {
    return new PdfInvoiceParser(props);
  }

  @Bean
  InvoiceParsingPipeline invoiceParsingPipeline(
      final DigitalXmlInvoiceParser xmlParser,
      final OfdInvoiceParser ofdParser,
      final PdfInvoiceParser pdfParser,
      final InvoiceProviderRegistry registry,
      final InvoiceProperties props) {
    return new InvoiceParsingPipeline(xmlParser, ofdParser, pdfParser, registry, props);
  }

  @Bean
  InvoiceShareServiceImpl invoiceShareService(
      final InvoiceRepository invoiceRepo,
      final InvoiceShareGrantRepository shareRepo,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final Clock clock) {
    return new InvoiceShareServiceImpl(
        invoiceRepo, shareRepo, tenantDefaults, accessPolicy, actorAccess, viewMapper, clock);
  }

  @Bean
  InvoiceVerificationServiceImpl invoiceVerificationService(
      final InvoiceRepository invoiceRepo,
      final InvoiceLineRepository lineRepo,
      final InvoiceAllocationRepository allocRepo,
      final InvoiceAllocationEventRepository eventRepo,
      final InvoiceVerificationRepository verRepo,
      final InvoiceRiskAlertRepository riskRepo,
      final InvoiceShareGrantRepository shareRepo,
      final InvoiceProviderRegistry providerRegistry,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final InvoiceJsonSupport jsonSupport,
      final PlatformTransactionManager transactionManager,
      final Clock clock) {
    return new InvoiceVerificationServiceImpl(
        invoiceRepo,
        lineRepo,
        allocRepo,
        eventRepo,
        verRepo,
        riskRepo,
        shareRepo,
        providerRegistry,
        tenantDefaults,
        complianceEngine,
        accessPolicy,
        actorAccess,
        viewMapper,
        jsonSupport,
        transactionManager,
        clock);
  }

  @Bean
  InvoiceAllocationServiceImpl invoiceAllocationService(
      final InvoiceRepository invoiceRepo,
      final InvoiceLineRepository lineRepo,
      final InvoiceAllocationRepository allocRepo,
      final InvoiceAllocationEventRepository eventRepo,
      final InvoiceShareGrantRepository shareRepo,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceAllocationCalculator calculator,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceVerificationOperations verificationService,
      final InvoiceViewMapper viewMapper,
      final InvoiceJsonSupport jsonSupport,
      final Clock clock) {
    return new InvoiceAllocationServiceImpl(
        invoiceRepo,
        lineRepo,
        allocRepo,
        eventRepo,
        shareRepo,
        tenantDefaults,
        calculator,
        complianceEngine,
        accessPolicy,
        actorAccess,
        verificationService,
        viewMapper,
        jsonSupport,
        clock);
  }

  @Bean
  ObjectStorageSourceService objectStorageSourceService() {
    return mock(ObjectStorageSourceService.class);
  }

  @Bean
  InvoiceWalletServiceImpl invoiceWalletService(
      final InvoiceRepository invoiceRepo,
      final InvoiceLineRepository lineRepo,
      final InvoiceAllocationRepository allocRepo,
      final InvoiceShareGrantRepository shareRepo,
      final InvoiceRiskAlertRepository riskRepo,
      final InvoiceFileRepository fileRepo,
      final InvoiceParsingPipeline pipeline,
      final InvoiceDedupEngine dedupEngine,
      final InvoiceComplianceEngine complianceEngine,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceVerificationOperations verificationService,
      final InvoiceShareServiceImpl shareService,
      final InvoiceAccessPolicy accessPolicy,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final ObjectStorageSourceService storageSourceService,
      final PlatformTransactionManager transactionManager,
      final Clock clock) {
    return new InvoiceWalletServiceImpl(
        invoiceRepo,
        lineRepo,
        allocRepo,
        shareRepo,
        riskRepo,
        fileRepo,
        pipeline,
        dedupEngine,
        complianceEngine,
        tenantDefaults,
        verificationService,
        shareService,
        accessPolicy,
        actorAccess,
        viewMapper,
        storageSourceService,
        transactionManager,
        clock);
  }

  @Bean
  InvoiceSettingsServiceImpl invoiceSettingsService(
      final InvoiceAccountingEntityRepository entityRepo,
      final InvoiceComplianceRuleRepository ruleRepo,
      final InvoiceProviderConfigRepository providerRepo,
      final InvoiceRepository invoiceRepo,
      final InvoiceAllocationRepository allocRepo,
      final InvoiceRiskAlertRepository riskRepo,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceCredentialCipher cipher,
      final InvoiceProviderRegistry providerRegistry,
      final WebhookEndpointValidator validator,
      final InvoiceWalletSummaryQuery walletService,
      final InvoiceActorAccess actorAccess,
      final InvoiceViewMapper viewMapper,
      final InvoiceJsonSupport jsonSupport,
      final AiVisionPort aiVisionPort,
      final PlatformTransactionManager transactionManager,
      final Clock clock) {
    return new InvoiceSettingsServiceImpl(
        entityRepo,
        ruleRepo,
        providerRepo,
        invoiceRepo,
        allocRepo,
        riskRepo,
        tenantDefaults,
        cipher,
        providerRegistry,
        validator,
        walletService,
        actorAccess,
        viewMapper,
        jsonSupport,
        aiVisionPort,
        transactionManager,
        clock);
  }

  @Bean
  InvoiceRedFlushPatrolService invoiceRedFlushPatrolService(
      final InvoiceRepository invoiceRepo,
      final InvoiceRiskAlertRepository riskRepo,
      final InvoiceTenantDefaults tenantDefaults,
      final InvoiceVerificationOperations verificationOps,
      final InvoiceActorAccess actorAccess,
      final InvoiceJsonSupport jsonSupport,
      final SchedulerControlPort schedulerControl,
      final PlatformTransactionManager transactionManager,
      final Clock clock) {
    return new InvoiceRedFlushPatrolService(
        invoiceRepo,
        riskRepo,
        tenantDefaults,
        verificationOps,
        actorAccess,
        jsonSupport,
        schedulerControl,
        transactionManager,
        clock);
  }
}
