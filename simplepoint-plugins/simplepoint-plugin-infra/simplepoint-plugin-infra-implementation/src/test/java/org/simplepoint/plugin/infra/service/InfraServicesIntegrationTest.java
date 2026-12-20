package org.simplepoint.plugin.infra.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

import com.simplepoint.service.router.config.ServiceRouterProperties;
import com.simplepoint.service.router.metrics.ServiceRouterMetricsRegistry;
import jakarta.persistence.EntityManagerFactory;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.Aggregation;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsTargetPage;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.Tone;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetKind;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetSpec;
import org.simplepoint.plugin.infra.api.InfraException;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigDiffView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigFormat;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigItemDetailView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigRevisionView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventJobView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventLedgerSummaryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraCapabilitiesView;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraMonitoringSnapshot;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderCategory;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConfigView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConnectionTestResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.RefreshConfigRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.ReplayEventsRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.ReplayEventsResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.RollbackConfigRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.RouteLayer;
import org.simplepoint.plugin.infra.api.model.InfraModels.SaveConfigItemRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.SaveProviderConfigRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceMetricsView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRouteEntryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceSummaryView;
import org.simplepoint.plugin.infra.repository.InfraConfigRevisionRepository;
import org.simplepoint.plugin.infra.repository.InfraOperationAuditRepository;
import org.simplepoint.plugin.infra.repository.InfraProviderConfigRepository;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/** End-to-end H2 JPA integration tests for the extensible infrastructure operations module. */
class InfraServicesIntegrationTest {

  private AnnotationConfigApplicationContext context;
  private DataSource dataSource;
  private JdbcTemplate jdbc;
  private InfraProviderConfigRepository providerRepo;
  private InfraConfigRevisionRepository revisionRepo;
  private InfraOperationAuditRepository auditRepo;
  private InfraSecretCipher secretCipher;
  private InfraActorAccess actorAccess;
  private InfraProviderConfigServiceImpl providerService;
  private InfraConfigCenterServiceImpl configCenterService;
  private InfraServiceMonitorServiceImpl serviceMonitorService;
  private InfraMessageBrokerServiceImpl messageBrokerService;
  private InfraMonitoringSnapshotPortImpl snapshotPort;
  private InfraAnalyticsDataSourceContributor analyticsContributor;
  private ServiceRouterMetricsRegistry metricsRegistry;
  private MockedStatic<AuthorizationContextHolder> holderMock;
  private AuthorizationContext activeContext;

  @BeforeEach
  void setUp() {
    context = new AnnotationConfigApplicationContext(InfraJpaTestConfig.class);
    dataSource = context.getBean(DataSource.class);
    jdbc = new JdbcTemplate(dataSource);
    final PlatformTransactionManager txManager = context.getBean(PlatformTransactionManager.class);
    providerRepo = context.getBean(InfraProviderConfigRepository.class);
    revisionRepo = context.getBean(InfraConfigRevisionRepository.class);
    auditRepo = context.getBean(InfraOperationAuditRepository.class);

    createEventLedgerTables(jdbc);

    MockEnvironment env = new MockEnvironment();
    env.setProperty("spring.application.name", "simplepoint-standalone");
    env.setProperty("server.port", "8080");
    env.setProperty("spring.cloud.gateway.server.webflux.routes[0].id", "auditing-api");
    env.setProperty("spring.cloud.gateway.server.webflux.routes[0].uri", "lb://auditing");
    env.setProperty("spring.cloud.gateway.server.webflux.routes[0].predicates[0]", "Path=/auditing/**");

    secretCipher = new InfraSecretCipher("unit-test-secret-seed-32-bytes!!");
    actorAccess = new InfraActorAccess();
    InfraHttpClientSupport httpSupport = new InfraHttpClientSupport();
    Clock fixedClock = Clock.fixed(Instant.parse("2026-12-19T08:00:00Z"), ZoneOffset.UTC);
    InfraDefaultProviderSeeder seeder =
        new InfraDefaultProviderSeeder(providerRepo, secretCipher, env, txManager, fixedClock);

    RabbitMqManagementAdapter rabbitAdapter = new RabbitMqManagementAdapter(httpSupport);
    KafkaBrokerAdapter kafkaAdapter = new KafkaBrokerAdapter(httpSupport);
    RocketMqBrokerAdapter rocketMqAdapter = new RocketMqBrokerAdapter(httpSupport);
    LocalStandaloneRegistryAdapter localRegistry = new LocalStandaloneRegistryAdapter(env, null, null);
    ConsulRegistryAdapter consulRegistry = new ConsulRegistryAdapter(httpSupport);
    NacosRegistryAdapter nacosRegistry = new NacosRegistryAdapter(httpSupport);
    LocalProfileConfigAdapter localConfig = new LocalProfileConfigAdapter(revisionRepo);
    ConsulKvConfigAdapter consulKv = new ConsulKvConfigAdapter(httpSupport);
    NacosConfigAdapter nacosConfig = new NacosConfigAdapter(httpSupport);
    ApolloConfigAdapter apolloConfig = new ApolloConfigAdapter(httpSupport);

    providerService =
        new InfraProviderConfigServiceImpl(
            providerRepo,
            auditRepo,
            seeder,
            secretCipher,
            httpSupport,
            actorAccess,
            List.of(rabbitAdapter, kafkaAdapter, rocketMqAdapter),
            List.of(localRegistry, consulRegistry, nacosRegistry),
            List.of(localConfig, consulKv, nacosConfig, apolloConfig),
            txManager,
            fixedClock);

    metricsRegistry = new ServiceRouterMetricsRegistry();
    metricsRegistry.record("infra.monitoring:1", "collectSnapshot", "auditing", false, true, 12L, null);
    metricsRegistry.record("infra.monitoring:1", "collectSnapshot", "auditing", false, false, 48L, "TIMEOUT");

    ServiceRouterProperties routerProps = new ServiceRouterProperties();
    routerProps.setRoutes(Map.of("infra.monitoring:1", "auditing"));
    StaticListableBeanFactory beanFactory = new StaticListableBeanFactory();
    beanFactory.addBean("routerProps", routerProps);
    beanFactory.addBean("metricsRegistry", metricsRegistry);

    RpcRouteInspector rpcInspector =
        new RpcRouteInspector(
            null,
            null,
            beanFactory.getBeanProvider(ServiceRouterProperties.class),
            beanFactory.getBeanProvider(ServiceRouterMetricsRegistry.class),
            env);
    GatewayRouteInspector gwInspector = new GatewayRouteInspector(httpSupport);
    HttpModuleRouteInspector httpInspector = new HttpModuleRouteInspector(null, null, env);

    serviceMonitorService =
        new InfraServiceMonitorServiceImpl(
            providerService,
            List.of(rpcInspector, httpInspector, gwInspector),
            null,
            actorAccess,
            txManager,
            fixedClock);

    PlatformEventLedgerService ledgerService = new PlatformEventLedgerService(dataSource, txManager);
    messageBrokerService =
        new InfraMessageBrokerServiceImpl(providerService, ledgerService, actorAccess, txManager, fixedClock);

    configCenterService =
        new InfraConfigCenterServiceImpl(
            providerService, revisionRepo, secretCipher, actorAccess, txManager, fixedClock);

    snapshotPort =
        new InfraMonitoringSnapshotPortImpl(
            serviceMonitorService, messageBrokerService, configCenterService, actorAccess, fixedClock);

    analyticsContributor = new InfraAnalyticsDataSourceContributor(snapshotPort, actorAccess);
    holderMock = mockStatic(AuthorizationContextHolder.class);
    holderMock.when(AuthorizationContextHolder::getContext).thenAnswer(inv -> activeContext);
  }

  @AfterEach
  void tearDown() {
    activeContext = null;
    if (holderMock != null) {
      holderMock.close();
    }
    SecurityContextHolder.clearContext();
    if (context != null) {
      context.close();
    }
  }

  @Test
  void enforcesFailClosedSystemScopeAndCapabilities() {
    setActor(AuthorizationScopeType.TENANT, false, Set.of("infra.services.view", "infra.config.view"));
    InfraCapabilitiesView tenantCaps = providerService.capabilities();
    assertFalse(tenantCaps.canViewCockpit());
    assertFalse(tenantCaps.canViewServices());
    assertFalse(tenantCaps.canViewConfig());
    assertThrows(
        AccessDeniedException.class,
        () -> serviceMonitorService.queryServices(null, Map.of(), PageRequest.of(0, 50)));
    assertTrue(analyticsContributor.listTargets("t-1", null).isEmpty());

    setActor(
        AuthorizationScopeType.SYSTEM,
        false,
        Set.of("infra.services.view", "infra.routes.view", "infra.cockpit.view"));
    InfraCapabilitiesView sreCaps = providerService.capabilities();
    assertTrue(sreCaps.canViewCockpit());
    assertTrue(sreCaps.canViewServices());
    assertTrue(sreCaps.canViewRoutes());
    assertFalse(sreCaps.canManageProviders());
    assertFalse(sreCaps.canOperateMq());
    assertFalse(sreCaps.canEditConfig());
  }

  @Test
  void managesMiddlewareProvidersWithEncryptedSecretsAndExtensibleAdapters() {
    setSystemAdmin();
    var adapters = providerService.listAdapters(null);
    assertTrue(adapters.stream().anyMatch(a -> "RABBITMQ".equals(a.providerType()) && a.implemented()));
    assertTrue(adapters.stream().anyMatch(a -> "KAFKA".equals(a.providerType()) && a.implemented()));
    assertTrue(adapters.stream().anyMatch(a -> "ROCKETMQ".equals(a.providerType()) && a.implemented()));
    assertTrue(
        adapters.stream()
            .anyMatch(
                a ->
                    a.category() == ProviderCategory.SERVICE_REGISTRY
                        && "NACOS".equals(a.providerType())
                        && a.implemented()));
    assertTrue(
        adapters.stream()
            .anyMatch(
                a ->
                    a.category() == ProviderCategory.CONFIG_CENTER
                        && "NACOS".equals(a.providerType())
                        && a.implemented()));
    assertTrue(adapters.stream().anyMatch(a -> "APOLLO".equals(a.providerType()) && a.implemented()));
    assertTrue(adapters.stream().anyMatch(a -> "PULSAR".equals(a.providerType()) && !a.implemented()));
    assertTrue(adapters.stream().anyMatch(a -> "EUREKA".equals(a.providerType()) && !a.implemented()));

    ProviderConfigView created =
        providerService.createProvider(
            new SaveProviderConfigRequest(
                "eureka-reserved",
                "预留 Eureka 注册中心",
                ProviderCategory.SERVICE_REGISTRY,
                "EUREKA",
                "http://eureka.internal:8761",
                "eureka",
                "super-secret-pass",
                "prod",
                "{\"cluster\":\"DEFAULT\"}",
                true,
                false));
    assertEquals("eureka-reserved", created.code());
    assertTrue(created.hasSecret());

    var stored = providerRepo.findByCode("eureka-reserved").orElseThrow();
    assertNotNull(stored.getSecretEncrypted());
    assertNotEquals("super-secret-pass", stored.getSecretEncrypted());
    assertEquals("super-secret-pass", secretCipher.decrypt(stored.getSecretEncrypted()));

    Page<ProviderConfigView> page = providerService.queryProviders(Map.of(), PageRequest.of(0, 50));
    assertTrue(page.getTotalElements() >= 4);

    ProviderConfigView localStandalone =
        page.getContent().stream()
            .filter(p -> "local-standalone".equals(p.code()))
            .findFirst()
            .orElseThrow();
    ProviderConnectionTestResult testResult = providerService.testProvider(localStandalone.id());
    assertEquals(HealthStatus.UP, testResult.status());

    ProviderConnectionTestResult eurekaTest = providerService.testProvider(created.id());
    assertEquals(HealthStatus.UNKNOWN, eurekaTest.status());

    providerService.deleteProvider(created.id());
    assertTrue(providerRepo.findByCode("eureka-reserved").isEmpty());
  }

  @Test
  void supportsConfigCenterValidationMaskingDiffRollbackAndRefresh() {
    setSystemAdmin();

    // Invalid JSON rejected before persisting
    assertThrows(
        InfraException.class,
        () ->
            configCenterService.saveItem(
                new SaveConfigItemRequest(
                    "local-profile",
                    "default",
                    "DEFAULT_GROUP",
                    "bad.json",
                    ConfigFormat.JSON,
                    "{not-valid-json",
                    "broken")));

    // Publish v1 with sensitive key
    ConfigItemDetailView v1 =
        configCenterService.saveItem(
            new SaveConfigItemRequest(
                "local-profile",
                "prod",
                "PLATFORM",
                "application.properties",
                ConfigFormat.PROPERTIES,
                "server.port=8080\ndb.password=TopSecret123!\nfeature.flag=false",
                "initial publish"));
    assertEquals(1L, v1.latestVersion());
    assertTrue(v1.masked());
    assertTrue(v1.content().contains("db.password=******"));
    assertFalse(v1.content().contains("TopSecret123!"));

    // Reveal secrets allowed for actor with infra.config.edit
    ConfigItemDetailView revealed =
        configCenterService.getItem("local-profile", "prod", "PLATFORM", "application.properties", true);
    assertFalse(revealed.masked());
    assertTrue(revealed.content().contains("db.password=TopSecret123!"));

    // Update to v2
    ConfigItemDetailView v2 =
        configCenterService.saveItem(
            new SaveConfigItemRequest(
                "local-profile",
                "prod",
                "PLATFORM",
                "application.properties",
                ConfigFormat.PROPERTIES,
                "server.port=9090\ndb.password=TopSecret123!\nfeature.flag=true",
                "bump port & enable flag"));
    assertEquals(2L, v2.latestVersion());

    List<ConfigRevisionView> history =
        configCenterService.listRevisions("local-profile", "prod", "PLATFORM", "application.properties");
    assertEquals(2, history.size());
    assertEquals(2L, history.get(0).versionNo());
    assertTrue(history.get(0).content().contains("db.password=******"));

    // Line-level diff between v1 and v2
    ConfigDiffView diff =
        configCenterService.diffRevisions("local-profile", "prod", "PLATFORM", "application.properties", 1L, 2L);
    assertTrue(diff.lines().stream().anyMatch(l -> "REMOVED".equals(l.type()) && l.text().contains("8080")));
    assertTrue(diff.lines().stream().anyMatch(l -> "ADDED".equals(l.type()) && l.text().contains("9090")));

    // Rollback to v1 creates v3
    ConfigItemDetailView rolledBack =
        configCenterService.rollbackItem(
            new RollbackConfigRequest(
                "local-profile", "prod", "PLATFORM", "application.properties", 1L, "rollback port"));
    assertEquals(3L, rolledBack.latestVersion());
    assertTrue(rolledBack.content().contains("server.port=8080"));

    // Trigger refresh & audited delete
    var refreshRes =
        configCenterService.triggerRefresh(
            new RefreshConfigRequest("local-profile", "auditing", "apply config"));
    assertTrue(refreshRes.accepted());

    configCenterService.deleteItem(
        "local-profile", "prod", "PLATFORM", "application.properties", "decommission key");
    assertTrue(
        configCenterService.queryItems("local-profile", "prod", "PLATFORM", Map.of(), PageRequest.of(0, 50))
            .isEmpty());
    assertEquals(
        4,
        configCenterService
            .listRevisions("local-profile", "prod", "PLATFORM", "application.properties")
            .size());
  }

  @Test
  void inspectsServicesThreeLayerRoutesAndDurableEventLedgerReplay() {
    setSystemAdmin();

    Page<ServiceSummaryView> services =
        serviceMonitorService.queryServices("local-standalone", Map.of(), PageRequest.of(0, 50));
    assertEquals(1, services.getTotalElements());
    ServiceSummaryView svc = services.getContent().get(0);
    assertEquals("simplepoint-standalone", svc.serviceId());
    assertEquals(HealthStatus.UP, svc.healthStatus());

    ServiceInstanceMetricsView metrics =
        serviceMonitorService.probeInstanceMetrics(
            "local-standalone", svc.serviceId(), svc.instances().get(0).instanceId());
    assertEquals(HealthStatus.UP, metrics.healthStatus());
    assertNotNull(metrics.jvmMemoryUsedMb());
    assertNotNull(metrics.liveThreads());

    Page<ServiceRouteEntryView> rpcRoutes =
        serviceMonitorService.queryRoutes(
            "local-standalone", RouteLayer.RPC, null, Map.of(), PageRequest.of(0, 50));
    assertEquals(1, rpcRoutes.getTotalElements());
    assertEquals("infra.monitoring:1", rpcRoutes.getContent().get(0).routeKey());
    assertEquals(2L, rpcRoutes.getContent().get(0).totalCalls());
    assertEquals(1L, rpcRoutes.getContent().get(0).failedCalls());
    assertTrue(rpcRoutes.getContent().get(0).overrideActive());

    assertEquals(0, serviceMonitorService.refreshRouteCache("ops check"));

    // Seed durable Outbox/Inbox dead event & poison quarantine rows
    long nowMs = System.currentTimeMillis();
    jdbc.update(
        "insert into sp_event_jobs_v1 (id, owner, direction, subscription, event_id, state,"
            + " attempts, last_error, next_at, created_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        "job-dead-1",
        "identity",
        "OUTBOX",
        "identity.user.changed",
        "evt-1001",
        "DEAD",
        5,
        "Broker unreachable",
        nowMs,
        nowMs);
    jdbc.update(
        "insert into sp_event_quarantine_v1 (id, owner, subscription, body_base64,"
            + " original_bytes, created_at) values (?, ?, ?, ?, ?, ?)",
        "q-1",
        "workflow",
        "workflow.member.label",
        Base64.getEncoder().encodeToString("{\"bad\":true}".getBytes(StandardCharsets.UTF_8)),
        12,
        nowMs);

    EventLedgerSummaryView before = messageBrokerService.eventSummary();
    assertTrue(before.tablesAvailable());
    assertEquals(1L, before.outboxDead());
    assertEquals(1L, before.quarantineCount());

    Page<EventJobView> deadJobs =
        messageBrokerService.queryEventJobs(Map.of("state", "DEAD"), PageRequest.of(0, 50));
    assertEquals(1, deadJobs.getTotalElements());

    ReplayEventsResult replay =
        messageBrokerService.replayDeadEvents(
            new ReplayEventsRequest(List.of("job-dead-1"), "broker recovered"));
    assertEquals(1, replay.replayed());
    assertEquals(List.of("job-dead-1"), replay.replayedIds());

    EventLedgerSummaryView after = messageBrokerService.eventSummary();
    assertEquals(0L, after.outboxDead());
    assertEquals(1L, after.outboxPending());
    assertEquals(1, messageBrokerService.queryReplayAudits(PageRequest.of(0, 50)).getTotalElements());
    assertEquals(1, messageBrokerService.queryQuarantine(PageRequest.of(0, 50)).getTotalElements());
  }

  @Test
  void declaresFourSystemPortalWidgetsAndEvaluatesSystemCockpitDataSources() {
    InfraPortalWidgetContributor widgetContributor = new InfraPortalWidgetContributor();
    List<PortalWidgetDefinition> widgets = widgetContributor.widgets();
    assertEquals(4, widgets.size());
    for (PortalWidgetDefinition def : widgets) {
      assertEquals(WidgetCategory.INFRASTRUCTURE, def.category());
      assertEquals(List.of("SYSTEM"), def.supportedScopes());
      assertFalse(def.requiredAuthorities().isEmpty());
      assertEquals("/auditing/infra/snapshot", def.dataEndpoint());
      assertEquals("object", def.configSchema().get("type"));
    }

    setSystemAdmin();
    InfraMonitoringSnapshot snapshot = snapshotPort.collectSnapshot();
    assertEquals(1, snapshot.totalServices());
    assertEquals(1, snapshot.healthyServices());
    assertTrue(snapshot.rpcRouteCount() >= 1);
    assertEquals(2L, snapshot.rpcTotalCalls());
    assertEquals(1L, snapshot.rpcFailedCalls());

    List<AnalyticsTargetPage> targets = analyticsContributor.listTargets("system", null);
    assertEquals(4, targets.size());
    assertEquals(Set.of("SYSTEM"), analyticsContributor.supportedScopes());
    assertFalse(analyticsContributor.requiresTenantPluginActivation());

    WidgetSpec spec =
        new WidgetSpec(
            "w-svc",
            "服务健康",
            WidgetKind.BREAKDOWN,
            "plugin:" + InfraAnalyticsDataSourceContributor.MODULE_ID,
            InfraAnalyticsDataSourceContributor.PAGE_SERVICE_AVAILABILITY,
            Aggregation.COUNT,
            "healthyInstances",
            "serviceId",
            null,
            null,
            null,
            null,
            10,
            "个",
            Tone.SUCCESS,
            12);
    WidgetResult result = analyticsContributor.evaluate("system", null, spec, null);
    assertTrue(result.accessible());
    assertEquals(1, result.buckets().size());
    assertEquals("simplepoint-standalone", result.buckets().get(0).key());
  }

  private void setSystemAdmin() {
    setActor(AuthorizationScopeType.SYSTEM, true, Set.of());
  }

  private void setActor(
      final AuthorizationScopeType scope, final boolean admin, final Set<String> authorities) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("ops-admin-1");
    ctx.setScopeType(scope);
    ctx.setIsAdministrator(admin);
    ctx.setResources(authorities);
    ctx.setAttributes(Map.of("X-User-Name", "Ops Admin"));
    activeContext = ctx;
  }

  private static void createEventLedgerTables(final JdbcTemplate jdbc) {
    jdbc.execute(
        "create table if not exists sp_event_jobs_v1 ("
            + "id varchar(64) primary key, owner varchar(64) not null, direction varchar(16) not null,"
            + " subscription varchar(128) not null, event_id varchar(128) not null,"
            + " state varchar(32) not null, attempts int not null default 0,"
            + " last_error text, next_at bigint not null, created_at bigint not null)");
    jdbc.execute(
        "create table if not exists sp_event_quarantine_v1 ("
            + "id varchar(64) primary key, owner varchar(64) not null,"
            + " subscription varchar(128) not null, body_base64 text,"
            + " original_bytes int not null, created_at bigint not null)");
    jdbc.execute(
        "create table if not exists sp_event_replays_v1 ("
            + "id varchar(64) primary key, job_id varchar(64) not null,"
            + " actor varchar(128) not null, reason varchar(512) not null,"
            + " created_at bigint not null)");
  }

  @Configuration
  @EnableTransactionManagement
  @EnableJpaRepositories(basePackages = "org.simplepoint.plugin.infra.repository")
  static class InfraJpaTestConfig {

    @Bean
    DataSource dataSource() {
      return new DriverManagerDataSource(
          "jdbc:h2:mem:infra_test_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
          "sa",
          "");
    }

    @Bean
    LocalContainerEntityManagerFactoryBean entityManagerFactory(final DataSource dataSource) {
      LocalContainerEntityManagerFactoryBean emf = new LocalContainerEntityManagerFactoryBean();
      emf.setDataSource(dataSource);
      emf.setPackagesToScan("org.simplepoint.plugin.infra.api.entity");
      emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
      emf.setJpaPropertyMap(
          Map.of(
              "hibernate.hbm2ddl.auto", "create-drop",
              "hibernate.dialect", "org.hibernate.dialect.H2Dialect"));
      return emf;
    }

    @Bean
    PlatformTransactionManager transactionManager(final EntityManagerFactory emf) {
      return new JpaTransactionManager(emf);
    }
  }
}
