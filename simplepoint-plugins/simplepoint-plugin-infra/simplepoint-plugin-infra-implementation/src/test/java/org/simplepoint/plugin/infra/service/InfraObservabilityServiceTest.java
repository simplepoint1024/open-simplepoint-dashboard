package org.simplepoint.plugin.infra.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import jakarta.persistence.EntityManagerFactory;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.infra.api.InfraException;
import org.simplepoint.plugin.infra.api.entity.InfraMetricSnapshotEntity;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerOverviewView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerQueueView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventLedgerSummaryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraMonitoringSnapshot;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceSummaryView;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertEvaluationSummary;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertEventStatus;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertEventView;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertMetricKey;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertOperator;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertRuleView;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.AlertSeverity;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.MetricSnapshotPoint;
import org.simplepoint.plugin.infra.api.model.InfraObservabilityModels.SaveAlertRuleRequest;
import org.simplepoint.plugin.infra.repository.InfraAlertEventRepository;
import org.simplepoint.plugin.infra.repository.InfraAlertRuleRepository;
import org.simplepoint.plugin.infra.repository.InfraMetricSnapshotRepository;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * End-to-end JPA + local webhook tests for {@link InfraObservabilityServiceImpl} covering snapshot
 * capture, history &amp; 7-day retention pruning, default seeding, alert rule CRUD, threshold
 * evaluation, cooldown fencing, auto-resolution, acknowledgement, and SSRF protection.
 */
class InfraObservabilityServiceTest {

  private AnnotationConfigApplicationContext context;
  private InfraMetricSnapshotRepository snapshotRepo;
  private InfraAlertRuleRepository ruleRepo;
  private InfraAlertEventRepository eventRepo;
  private InfraMonitoringSnapshotPortImpl snapshotPort;
  private InfraMessageBrokerServiceImpl messageBroker;
  private InfraProviderConfigServiceImpl providerService;
  private NotificationDeliveryService notificationDelivery;
  private InfraHttpClientSupport httpSupport;
  private MutableClock clock;
  private InfraObservabilityServiceImpl observabilityService;
  private MockedStatic<AuthorizationContextHolder> holderMock;
  private AuthorizationContext activeContext;
  private HttpServer webhookServer;
  private final List<String> receivedWebhooks = new CopyOnWriteArrayList<>();

  @BeforeEach
  void setUp() throws Exception {
    context = new AnnotationConfigApplicationContext(ObservabilityJpaTestConfig.class);
    snapshotRepo = context.getBean(InfraMetricSnapshotRepository.class);
    ruleRepo = context.getBean(InfraAlertRuleRepository.class);
    eventRepo = context.getBean(InfraAlertEventRepository.class);
    final PlatformTransactionManager txManager = context.getBean(PlatformTransactionManager.class);

    snapshotPort = mock(InfraMonitoringSnapshotPortImpl.class);
    messageBroker = mock(InfraMessageBrokerServiceImpl.class);
    providerService = mock(InfraProviderConfigServiceImpl.class);
    notificationDelivery = mock(NotificationDeliveryService.class);
    when(notificationDelivery.deliver(any())).thenReturn("notif-1");

    httpSupport = new InfraHttpClientSupport();
    clock = new MutableClock(Instant.parse("2026-12-20T06:00:00Z"));
    observabilityService =
        new InfraObservabilityServiceImpl(
            snapshotRepo,
            ruleRepo,
            eventRepo,
            snapshotPort,
            messageBroker,
            providerService,
            httpSupport,
            new InfraActorAccess(),
            notificationDelivery,
            txManager,
            clock,
            true,
            true,
            "system-admin");

    webhookServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    webhookServer.createContext(
        "/hook",
        ex -> {
          receivedWebhooks.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          byte[] ok = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
          ex.sendResponseHeaders(200, ok.length);
          ex.getResponseBody().write(ok);
          ex.close();
        });
    webhookServer.start();

    holderMock = mockStatic(AuthorizationContextHolder.class);
    holderMock.when(AuthorizationContextHolder::getContext).thenAnswer(inv -> activeContext);
  }

  @AfterEach
  void tearDown() {
    receivedWebhooks.clear();
    if (webhookServer != null) {
      webhookServer.stop(0);
    }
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
  void seedsDefaultRulesAndSupportsCrudPaginationValidationAndSsrfBlocking() {
    setSystemAdmin();

    Page<AlertRuleView> defaults =
        observabilityService.queryRules(Map.of(), PageRequest.of(0, 50));
    assertEquals(3, defaults.getTotalElements());
    assertTrue(defaults.getContent().stream().anyMatch(r -> "dlq-backlog".equals(r.code())));
    assertTrue(defaults.getContent().stream().anyMatch(r -> "service-down".equals(r.code())));
    assertTrue(defaults.getContent().stream().anyMatch(r -> "mq-ready-surge".equals(r.code())));

    // Create custom rule
    AlertRuleView created =
        observabilityService.createRule(
            new SaveAlertRuleRequest(
                "route-err-high",
                "路由错误率告警",
                AlertMetricKey.ROUTE_ERROR_RATE,
                AlertOperator.GT,
                5.0,
                AlertSeverity.WARNING,
                10,
                List.of("IN_APP", "WEBHOOK"),
                "https://alerts.example.com/hook",
                true));
    assertEquals("route-err-high", created.code());
    assertEquals(List.of("IN_APP", "WEBHOOK"), created.notifyChannels());

    // Duplicate code rejected with 409
    InfraException dup =
        assertThrows(
            InfraException.class,
            () ->
                observabilityService.createRule(
                    new SaveAlertRuleRequest(
                        "route-err-high",
                        "重复编码",
                        AlertMetricKey.OUTBOX_DEAD_COUNT,
                        AlertOperator.GTE,
                        1.0,
                        AlertSeverity.CRITICAL,
                        15,
                        List.of("IN_APP"),
                        null,
                        true)));
    assertEquals(409, dup.httpStatus());

    // Cloud metadata webhook blocked even when loopback allowed for tests
    InfraException ssrf =
        assertThrows(
            InfraException.class,
            () ->
                observabilityService.createRule(
                    new SaveAlertRuleRequest(
                        "bad-ssrf",
                        "SSRF",
                        AlertMetricKey.OUTBOX_DEAD_COUNT,
                        AlertOperator.GTE,
                        1.0,
                        AlertSeverity.CRITICAL,
                        15,
                        List.of("WEBHOOK"),
                        "http://169.254.169.254/latest/meta-data",
                        true)));
    assertEquals(400, ssrf.httpStatus());

    // Loopback webhook blocked when allowLoopbackWebhook=false
    InfraObservabilityServiceImpl strictService =
        new InfraObservabilityServiceImpl(
            snapshotRepo,
            ruleRepo,
            eventRepo,
            snapshotPort,
            messageBroker,
            providerService,
            httpSupport,
            new InfraActorAccess(),
            notificationDelivery,
            context.getBean(PlatformTransactionManager.class),
            clock,
            false,
            false,
            "system-admin");
    assertThrows(
        InfraException.class,
        () ->
            strictService.createRule(
                new SaveAlertRuleRequest(
                    "loopback-blocked",
                    "Loopback",
                    AlertMetricKey.OUTBOX_DEAD_COUNT,
                    AlertOperator.GTE,
                    1.0,
                    AlertSeverity.CRITICAL,
                    15,
                    List.of("WEBHOOK"),
                    "http://127.0.0.1:9999/hook",
                    true)));

    // Update rule + filter + sort validation
    AlertRuleView updated =
        observabilityService.updateRule(
            created.id(),
            new SaveAlertRuleRequest(
                "route-err-high",
                "路由错误率严重告警",
                AlertMetricKey.ROUTE_ERROR_RATE,
                AlertOperator.GTE,
                10.0,
                AlertSeverity.CRITICAL,
                5,
                List.of("IN_APP"),
                null,
                true));
    assertEquals(AlertSeverity.CRITICAL, updated.severity());
    assertEquals(10.0, updated.thresholdValue());

    Page<AlertRuleView> filtered =
        observabilityService.queryRules(
            Map.of("severity", "equals:CRITICAL"), PageRequest.of(0, 50, Sort.by("code").ascending()));
    assertEquals(3, filtered.getTotalElements());

    // Invalid sort column rejected cleanly
    assertThrows(
        InfraException.class,
        () ->
            observabilityService.queryRules(
                Map.of(), PageRequest.of(0, 50, Sort.by("nonExistentColumn"))));

    // Soft-delete hides rule and allows recreating with same code
    observabilityService.deleteRule(created.id());
    assertEquals(3, observabilityService.queryRules(Map.of(), PageRequest.of(0, 50)).getTotalElements());
    AlertRuleView recreated =
        observabilityService.createRule(
            new SaveAlertRuleRequest(
                "route-err-high",
                "重建规则",
                AlertMetricKey.ROUTE_ERROR_RATE,
                AlertOperator.EQ,
                0.0,
                AlertSeverity.WARNING,
                10,
                List.of("IN_APP"),
                null,
                false));
    assertEquals("route-err-high", recreated.code());
    assertFalse(recreated.enabled());
  }

  @Test
  void evaluatesThresholdsWithCooldownDispatchAcknowledgeAutoResolveAndHistoryPruning() {
    setSystemAdmin();
    final int hookPort = webhookServer.getAddress().getPort();

    // Seed an 8-day-old snapshot to verify 7-day retention pruning
    InfraMetricSnapshotEntity stale = new InfraMetricSnapshotEntity();
    stale.setId("snap-old-1");
    stale.setCapturedAt(clock.instant().minus(Duration.ofDays(8)));
    stale.setPayloadJson("{}");
    snapshotRepo.save(stale);

    // Trigger default seeding, then attach webhook channel to dlq-backlog rule
    Page<AlertRuleView> seeded = observabilityService.queryRules(Map.of(), PageRequest.of(0, 50));
    AlertRuleView dlqRule =
        seeded.getContent().stream()
            .filter(r -> "dlq-backlog".equals(r.code()))
            .findFirst()
            .orElseThrow();
    observabilityService.updateRule(
        dlqRule.id(),
        new SaveAlertRuleRequest(
            dlqRule.code(),
            dlqRule.name(),
            AlertMetricKey.MQ_DLQ_MESSAGES,
            AlertOperator.GTE,
            1.0,
            AlertSeverity.CRITICAL,
            15,
            List.of("IN_APP", "WEBHOOK"),
            "http://127.0.0.1:" + hookPort + "/hook",
            true));

    // Configure unhealthy snapshot: 1 service DOWN, 3 DLQ messages, 1 outbox dead
    when(snapshotPort.collectSnapshotInternal())
        .thenReturn(
            mockSnapshot(
                2,
                1,
                List.of(
                    new ServiceSummaryView("svc-a", HealthStatus.UP, 1, 1, 1, "NACOS", List.of(), List.of()),
                    new ServiceSummaryView("svc-b", HealthStatus.DOWN, 0, 1, 0, "NACOS", List.of(), List.of())),
                100L,
                10L,
                200L,
                1L));
    when(messageBroker.listQueuesInternal(null, null))
        .thenReturn(
            List.of(
                new BrokerQueueView("/", "orders.dlq", "dlq", "running", true, 3L, 0L, 0, "n1"),
                new BrokerQueueView("/", "orders.main", "classic", "running", true, 200L, 0L, 2, "n1")));

    // 1. First evaluation fires both dlq-backlog and service-down, prunes 8-day-old snapshot
    AlertEvaluationSummary first = observabilityService.captureAndEvaluateNow();
    assertEquals(3, first.evaluatedRules());
    assertEquals(2, first.firedCount());
    assertEquals(0, first.resolvedCount());
    assertEquals(0, first.suppressedByCooldownCount());
    assertEquals(3, first.dispatchedNotifications()); // 2 IN_APP + 1 WEBHOOK
    assertEquals(3L, first.snapshot().mqDlqMessages());
    assertEquals(1, first.snapshot().servicesDown());
    assertEquals(10.0, first.snapshot().routeErrorRate());
    assertTrue(snapshotRepo.findById("snap-old-1").isEmpty());
    assertEquals(1, receivedWebhooks.size());
    assertTrue(receivedWebhooks.get(0).contains("\"ruleCode\":\"dlq-backlog\""));
    verify(notificationDelivery, atLeastOnce()).deliver(any());

    // 2. Second evaluation 5 minutes later (within 10/15 min cooldown) -> suppressed!
    clock.advance(Duration.ofMinutes(5));
    AlertEvaluationSummary suppressed = observabilityService.captureAndEvaluateNow();
    assertEquals(0, suppressed.firedCount());
    assertEquals(2, suppressed.suppressedByCooldownCount());
    assertEquals(0, suppressed.dispatchedNotifications());

    // 3. Operator acknowledges the firing dlq-backlog event
    Page<AlertEventView> firingEvents =
        observabilityService.queryEvents(Map.of("status", "equals:FIRING"), PageRequest.of(0, 50));
    assertEquals(2, firingEvents.getTotalElements());
    AlertEventView dlqEvent =
        firingEvents.getContent().stream()
            .filter(e -> "dlq-backlog".equals(e.ruleCode()))
            .findFirst()
            .orElseThrow();
    AlertEventView acked = observabilityService.acknowledgeEvent(dlqEvent.id(), "正在排查死信消费者");
    assertEquals(AlertEventStatus.ACKNOWLEDGED, acked.status());
    assertEquals("Ops Admin", acked.acknowledgedBy());
    assertNotNull(acked.acknowledgedAt());
    assertTrue(acked.message().contains("正在排查死信消费者"));

    // 4. Advance clock 20 minutes past cooldown while still breached -> fires again
    clock.advance(Duration.ofMinutes(20));
    AlertEvaluationSummary reFired = observabilityService.captureAndEvaluateNow();
    assertEquals(2, reFired.firedCount());

    // 5. Metrics recover -> all active FIRING and ACKNOWLEDGED events auto-resolve
    clock.advance(Duration.ofMinutes(6));
    when(snapshotPort.collectSnapshotInternal())
        .thenReturn(
            mockSnapshot(
                2,
                2,
                List.of(
                    new ServiceSummaryView("svc-a", HealthStatus.UP, 1, 1, 1, "NACOS", List.of(), List.of()),
                    new ServiceSummaryView("svc-b", HealthStatus.UP, 1, 1, 1, "NACOS", List.of(), List.of())),
                100L,
                0L,
                10L,
                0L));
    when(messageBroker.listQueuesInternal(null, null)).thenReturn(List.of());

    AlertEvaluationSummary recovered = observabilityService.captureAndEvaluateNow();
    assertEquals(0, recovered.firedCount());
    assertEquals(4, recovered.resolvedCount()); // 1 ACKNOWLEDGED + 3 FIRING

    Page<AlertEventView> remainingFiring =
        observabilityService.queryEvents(Map.of("status", "equals:FIRING"), PageRequest.of(0, 50));
    assertEquals(0, remainingFiring.getTotalElements());

    // Acknowledging an already-resolved event returns 409
    InfraException alreadyResolved =
        assertThrows(
            InfraException.class, () -> observabilityService.acknowledgeEvent(dlqEvent.id(), "late"));
    assertEquals(409, alreadyResolved.httpStatus());

    // History returns chronological points within window
    List<MetricSnapshotPoint> history = observabilityService.history(24);
    assertEquals(4, history.size());
    assertTrue(history.get(0).capturedAt().isBefore(history.get(3).capturedAt()));

    // Opportunistic captureIfStale skips if < 5 min, captures once >= 5 min
    observabilityService.captureIfStale(snapshotPort.collectSnapshotInternal());
    assertEquals(4, observabilityService.history(24).size());
    clock.advance(Duration.ofMinutes(6));
    observabilityService.captureIfStale(snapshotPort.collectSnapshotInternal());
    assertEquals(5, observabilityService.history(24).size());
  }

  @Test
  void enforcesFailClosedSystemScopeAndReadWriteAuthorities() {
    setActor(AuthorizationScopeType.TENANT, false, Set.of("infra.cockpit.view", "infra.providers.manage"));
    assertThrows(AccessDeniedException.class, () -> observabilityService.history(24));
    assertThrows(
        AccessDeniedException.class,
        () -> observabilityService.queryRules(Map.of(), PageRequest.of(0, 50)));

    setActor(AuthorizationScopeType.SYSTEM, false, Set.of("infra.cockpit.view"));
    assertNotNull(observabilityService.history(24));
    assertNotNull(observabilityService.queryRules(Map.of(), PageRequest.of(0, 50)));
    assertNotNull(observabilityService.queryEvents(Map.of(), PageRequest.of(0, 50)));
    assertThrows(AccessDeniedException.class, () -> observabilityService.captureAndEvaluateNow());
    assertThrows(AccessDeniedException.class, () -> observabilityService.deleteRule("any-id"));
  }

  private InfraMonitoringSnapshot mockSnapshot(
      final int totalServices,
      final int healthyServices,
      final List<ServiceSummaryView> services,
      final long rpcCalls,
      final long rpcFailed,
      final long mqReady,
      final long outboxDead) {
    return new InfraMonitoringSnapshot(
        totalServices,
        healthyServices,
        totalServices,
        healthyServices,
        5,
        10,
        2,
        rpcCalls,
        rpcFailed,
        new BrokerOverviewView(
            "rmq-default",
            "RABBITMQ",
            HealthStatus.UP,
            "cluster",
            "3.13",
            1,
            2,
            2,
            1,
            1,
            2,
            mqReady,
            0L,
            1.0,
            1.0,
            "OK",
            clock.instant()),
        new EventLedgerSummaryView(true, 0L, 0L, outboxDead, 0L, 0L, 0L, 0L),
        0L,
        List.of(),
        services,
        clock.instant());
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

  private static final class MutableClock extends Clock {
    private final AtomicReference<Instant> current;

    MutableClock(final Instant initial) {
      this.current = new AtomicReference<>(initial);
    }

    void advance(final Duration delta) {
      current.updateAndGet(t -> t.plus(delta));
    }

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
      return current.get();
    }
  }

  @Configuration
  @EnableTransactionManagement
  @EnableJpaRepositories(basePackages = "org.simplepoint.plugin.infra.repository")
  static class ObservabilityJpaTestConfig {

    @Bean
    DataSource dataSource() {
      return new DriverManagerDataSource(
          "jdbc:h2:mem:infra_obs_test_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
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
