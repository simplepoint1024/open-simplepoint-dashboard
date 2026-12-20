package org.simplepoint.plugin.scheduler.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.app.form.api.model.FormScheduleCallbackResult;
import org.simplepoint.plugin.app.form.api.service.AppFormScheduleCallbackPort;
import org.simplepoint.plugin.content.api.service.ContentLifecycleCallbackPort;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionResult;
import org.simplepoint.plugin.invoice.api.service.InvoicePatrolCallbackPort;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.notification.api.vo.NotificationDeliveryCommand;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.simplepoint.plugin.scheduler.api.error.SchedulerErrorCode;
import org.simplepoint.plugin.scheduler.api.error.SchedulerException;
import org.simplepoint.plugin.scheduler.api.model.ExecutionStatus;
import org.simplepoint.plugin.scheduler.api.model.HolidayPolicy;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobCommand;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobStatus;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobUpsertRequest;
import org.simplepoint.plugin.scheduler.api.model.SchedulerScope;
import org.simplepoint.plugin.scheduler.config.SchedulerProperties;
import org.simplepoint.plugin.scheduler.engine.DbSchedulerDispatchBackend;
import org.simplepoint.plugin.scheduler.engine.SchedulerDispatchBackend;
import org.simplepoint.plugin.scheduler.engine.SchedulerTaskPayload;
import org.simplepoint.plugin.scheduler.entity.ScheduledJobDefinitionEntity;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Real JPA + db-scheduler verification for dual-scope scheduler services and calendar rules. */
class SchedulerJobServiceDatabaseTest {

  private EntityManagerFactory emf;
  private EntityManager em;
  private JdbcDataSource h2DataSource;
  private SchedulerProperties properties;
  private WorkCalendarDirectory calendarDirectory;
  private NotificationDeliveryService notificationDelivery;
  private AppFormScheduleCallbackPort appFormCallbacks;
  private InvoicePatrolCallbackPort invoicePatrolCallbacks;
  private List<ScheduledCall> recordedSchedules;
  private List<String> recordedCancels;
  private SchedulerDispatchBackend fakeBackend;
  private SchedulerExecutionService executionService;
  private SchedulerJobService jobService;

  private record ScheduledCall(String instanceId, SchedulerTaskPayload payload, Instant fireAt) {}

  @BeforeEach
  void setUp() {
    String dbName = "sched_" + UUID.randomUUID().toString().replace("-", "");
    String jdbcUrl = "jdbc:h2:mem:" + dbName + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
    h2DataSource = new JdbcDataSource();
    h2DataSource.setURL(jdbcUrl);
    h2DataSource.setUser("sa");
    h2DataSource.setPassword("");

    var factoryBean = new LocalContainerEntityManagerFactoryBean();
    factoryBean.setDataSource(h2DataSource);
    factoryBean.setPackagesToScan(ScheduledJobDefinitionEntity.class.getPackageName());
    var vendor = new HibernateJpaVendorAdapter();
    vendor.setGenerateDdl(true);
    factoryBean.setJpaVendorAdapter(vendor);
    factoryBean.setJpaPropertyMap(
        Map.of(
            "hibernate.hbm2ddl.auto",
            "create-drop",
            "hibernate.hbm2ddl.halt_on_error",
            "true",
            "hibernate.physical_naming_strategy",
            "org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl"));
    factoryBean.afterPropertiesSet();
    emf = factoryBean.getObject();
    em = emf.createEntityManager();

    properties = new SchedulerProperties();
    properties.setTenantMaxActiveJobs(2);
    calendarDirectory = mock(WorkCalendarDirectory.class);
    notificationDelivery = mock(NotificationDeliveryService.class);
    appFormCallbacks = mock(AppFormScheduleCallbackPort.class);
    invoicePatrolCallbacks = mock(InvoicePatrolCallbackPort.class);

    recordedSchedules = new ArrayList<>();
    recordedCancels = new ArrayList<>();
    fakeBackend =
        new SchedulerDispatchBackend() {
          @Override
          public void schedule(
              final String instanceId, final SchedulerTaskPayload payload, final Instant fireAt) {
            recordedSchedules.add(new ScheduledCall(instanceId, payload, fireAt));
          }

          @Override
          public void cancel(final String instanceId) {
            recordedCancels.add(instanceId);
          }

          @Override
          public String nodeName() {
            return "test-node-1";
          }
        };

    @SuppressWarnings("unchecked")
    ObjectProvider<SchedulerDispatchBackend> backendProvider = mock(ObjectProvider.class);
    when(backendProvider.getIfAvailable()).thenReturn(fakeBackend);

    var calendarService = new SchedulerCalendarService(calendarDirectory);
    executionService =
        new SchedulerExecutionService(
            em,
            calendarService,
            properties,
            backendProvider,
            notificationDelivery,
            appFormCallbacks,
            invoicePatrolCallbacks);
    jobService =
        new SchedulerJobService(em, calendarService, properties, backendProvider, executionService);
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    if (em != null && em.isOpen()) {
      if (em.getTransaction().isActive()) {
        em.getTransaction().rollback();
      }
      em.close();
    }
    if (emf != null && emf.isOpen()) {
      emf.close();
    }
  }

  @Test
  void scheduleCalculatorHonorsMinIntervalAndWorkCalendarHolidayPolicies() {
    var fastInterval =
        new ScheduleRuleSpec(
            ScheduleMode.INTERVAL,
            null,
            null,
            15,
            "Asia/Shanghai",
            null,
            HolidayPolicy.RUN,
            null,
            null);
    assertThatThrownBy(() -> ScheduleCalculator.validateRule(fastInterval, SchedulerScope.TENANT))
        .isInstanceOf(SchedulerException.class)
        .extracting(ex -> ((SchedulerException) ex).errorCode())
        .isEqualTo(SchedulerErrorCode.INTERVAL_TOO_FREQUENT);
    assertThat(ScheduleCalculator.validateRule(fastInterval, SchedulerScope.PLATFORM))
        .isEqualTo(ZoneId.of("Asia/Shanghai"));

    // 5-field cron (0 9 * * *) on national holiday (2026-10-01 Thu, 10-02 Fri) with make-up
    // Saturday (2026-10-03).
    var calendar =
        new WorkCalendarSnapshot(
            "CN_LEGAL",
            "中国法定节假日",
            Set.of("SATURDAY", "SUNDAY"),
            List.of("2026-10-01", "2026-10-02"),
            List.of("2026-10-03"));
    var cronSkip =
        new ScheduleRuleSpec(
            ScheduleMode.CRON,
            null,
            "0 9 * * *",
            null,
            "Asia/Shanghai",
            "CN_LEGAL",
            HolidayPolicy.SKIP,
            null,
            null);
    Instant sep30Morning =
        ZonedDateTime.of(2026, 9, 30, 8, 0, 0, 0, ZoneId.of("Asia/Shanghai")).toInstant();
    var preview =
        ScheduleCalculator.preview(cronSkip, sep30Morning, calendar, SchedulerScope.TENANT, 3);
    assertThat(preview).hasSize(3);
    var dates =
        preview.stream()
            .map(i -> i.atZone(ZoneId.of("Asia/Shanghai")).toLocalDate())
            .toList();
    assertThat(dates)
        .containsExactly(
            LocalDate.of(2026, 9, 30), LocalDate.of(2026, 10, 3), LocalDate.of(2026, 10, 5));

    // ONCE scheduled on holiday 2026-10-01 10:30 with NEXT_WORKDAY defers to 2026-10-03 10:30.
    Instant oct1At1030 =
        ZonedDateTime.of(2026, 10, 1, 10, 30, 0, 0, ZoneId.of("Asia/Shanghai")).toInstant();
    var onceDefer =
        new ScheduleRuleSpec(
            ScheduleMode.ONCE,
            oct1At1030,
            null,
            null,
            "Asia/Shanghai",
            "CN_LEGAL",
            HolidayPolicy.NEXT_WORKDAY,
            null,
            null);
    Instant deferred =
        ScheduleCalculator.nextFireTime(onceDefer, sep30Morning, calendar, SchedulerScope.TENANT)
            .orElseThrow();
    assertThat(deferred.atZone(ZoneId.of("Asia/Shanghai")).toLocalDate())
        .isEqualTo(LocalDate.of(2026, 10, 3));
    assertThat(deferred.atZone(ZoneId.of("Asia/Shanghai")).getHour()).isEqualTo(10);
    assertThat(deferred.atZone(ZoneId.of("Asia/Shanghai")).getMinute()).isEqualTo(30);
  }

  @Test
  void dualScopeIsolationTenantQuotaAndLifecycleWorkEndToEnd() {
    setPlatformContext("super-1");
    em.getTransaction().begin();
    var platformJob =
        jobService.create(
            new ScheduledJobCommand(
                "heartbeat",
                "平台心跳任务",
                "平台内置健康检查",
                ScheduledJobHandlerType.PLATFORM_BUILTIN,
                Map.of("taskKey", "scheduler.heartbeat.ping"),
                new ScheduleRuleSpec(
                    ScheduleMode.INTERVAL,
                    null,
                    null,
                    30,
                    "Asia/Shanghai",
                    null,
                    HolidayPolicy.RUN,
                    null,
                    null),
                2,
                10,
                3,
                true));
    em.getTransaction().commit();
    assertThat(platformJob.scope()).isEqualTo(SchedulerScope.PLATFORM);
    assertThat(platformJob.tenantId()).isNull();
    assertThat(recordedSchedules).hasSize(1);

    // Tenant A cannot create PLATFORM_BUILTIN, and cannot see platform or Tenant B jobs.
    setTenantContext("user-a", "tenant-a");
    var badTenantCmd =
        new ScheduledJobCommand(
            "illegal",
            "非法内置任务",
            null,
            ScheduledJobHandlerType.PLATFORM_BUILTIN,
            Map.of("taskKey", "scheduler.heartbeat.ping"),
            new ScheduleRuleSpec(
                ScheduleMode.INTERVAL,
                null,
                null,
                120,
                "Asia/Shanghai",
                null,
                HolidayPolicy.RUN,
                null,
                null),
            1,
            30,
            3,
            true);
    assertThatThrownBy(() -> jobService.create(badTenantCmd))
        .isInstanceOf(SchedulerException.class)
        .extracting(ex -> ((SchedulerException) ex).errorCode())
        .isEqualTo(SchedulerErrorCode.ACCESS_DENIED);

    // Create 2 active tenant jobs (reaching quota=2), 3rd must fail with TENANT_QUOTA_EXCEEDED.
    em.getTransaction().begin();
    final var jobA1 =
        jobService.create(
            new ScheduledJobCommand(
                "remind-1",
                "租户提醒 1",
                "每日提醒",
                ScheduledJobHandlerType.NOTIFICATION_DISPATCH,
                Map.of(
                    "title",
                    "日报提醒",
                    "content",
                    "请填写日报",
                    "recipientUserIds",
                    List.of("user-a")),
                new ScheduleRuleSpec(
                    ScheduleMode.INTERVAL,
                    null,
                    null,
                    300,
                    "Asia/Shanghai",
                    null,
                    HolidayPolicy.RUN,
                    null,
                    null),
                2,
                30,
                3,
                true));
    var jobA2 =
        jobService.create(
            new ScheduledJobCommand(
                "remind-2",
                "租户提醒 2",
                "每周提醒",
                ScheduledJobHandlerType.NOTIFICATION_DISPATCH,
                Map.of(
                    "title",
                    "周报提醒",
                    "content",
                    "请填写周报",
                    "recipientUserIds",
                    List.of("user-a")),
                new ScheduleRuleSpec(
                    ScheduleMode.INTERVAL,
                    null,
                    null,
                    600,
                    "Asia/Shanghai",
                    null,
                    HolidayPolicy.RUN,
                    null,
                    null),
                2,
                30,
                3,
                true));
    em.getTransaction().commit();

    var jobA3Cmd =
        new ScheduledJobCommand(
            "remind-3",
            "超配额任务",
            null,
            ScheduledJobHandlerType.NOTIFICATION_DISPATCH,
            Map.of("title", "超额", "recipientUserIds", List.of("user-a")),
            new ScheduleRuleSpec(
                ScheduleMode.INTERVAL,
                null,
                null,
                600,
                "Asia/Shanghai",
                null,
                HolidayPolicy.RUN,
                null,
                null),
            1,
            30,
            3,
            true);
    assertThatThrownBy(() -> jobService.create(jobA3Cmd))
        .isInstanceOf(SchedulerException.class)
        .extracting(ex -> ((SchedulerException) ex).errorCode())
        .isEqualTo(SchedulerErrorCode.TENANT_QUOTA_EXCEEDED);

    // Pause jobA2, verify cancel recorded; resume restores ACTIVE.
    em.getTransaction().begin();
    var paused = jobService.pause(jobA2.id());
    em.getTransaction().commit();
    assertThat(paused.status()).isEqualTo(ScheduledJobStatus.PAUSED);
    assertThat(paused.nextFireAt()).isNull();
    assertThat(recordedCancels).contains(jobA2.id());

    em.getTransaction().begin();
    var resumed = jobService.resume(jobA2.id());
    em.getTransaction().commit();
    assertThat(resumed.status()).isEqualTo(ScheduledJobStatus.ACTIVE);
    assertThat(resumed.nextFireAt()).isNotNull();

    // Tenant B sees 0 jobs and gets ACCESS_DENIED when probing Tenant A's job ID.
    setTenantContext("user-b", "tenant-b");
    assertThat(jobService.list(Map.of(), PageRequest.of(0, 50)).getTotalElements()).isZero();
    assertThatThrownBy(() -> jobService.get(jobA1.id()))
        .isInstanceOf(SchedulerException.class)
        .extracting(ex -> ((SchedulerException) ex).errorCode())
        .isEqualTo(SchedulerErrorCode.ACCESS_DENIED);

    // Platform admin sees all 3 jobs (1 platform + 2 tenant) and can filter by scope=PLATFORM.
    setPlatformContext("super-1");
    assertThat(jobService.list(Map.of(), PageRequest.of(0, 50)).getTotalElements()).isEqualTo(3);
    assertThat(
            jobService.list(Map.of("scope", "PLATFORM"), PageRequest.of(0, 50)).getTotalElements())
        .isEqualTo(1);
  }

  @Test
  void managedAppCallbackRetryAndCircuitBreakerPersistExecutionHistory() {
    em.getTransaction().begin();
    final var managed =
        jobService.upsertManagedJob(
            new ScheduledJobUpsertRequest(
                "tenant-hr",
                "app-form",
                "page-temp:rec-100:expire_revoke",
                "rec-100",
                "临时权限到期回收",
                "自动收回临时角色",
                ScheduledJobHandlerType.APP_FORM_CALLBACK,
                Map.of(
                    "applicationId",
                    "app-hr",
                    "pageId",
                    "page-temp",
                    "recordId",
                    "rec-100",
                    "triggerKey",
                    "expire_revoke",
                    "actorId",
                    "admin-1"),
                new ScheduleRuleSpec(
                    ScheduleMode.ONCE,
                    Instant.now().plusSeconds(120),
                    null,
                    null,
                    "Asia/Shanghai",
                    null,
                    HolidayPolicy.RUN,
                    null,
                    null),
                1,
                10,
                "admin-1"));
    em.getTransaction().commit();
    assertThat(jobService.listManagedJobs("tenant-hr", "app-form", "rec-100")).hasSize(1);

    // 1st attempt fails -> RETRYING with attempt=2 scheduled.
    when(appFormCallbacks.onScheduleTriggered(any()))
        .thenThrow(new IllegalStateException("downstream timeout"))
        .thenReturn(new FormScheduleCallbackResult(true, "已自动收回临时财务只读角色", null));

    em.getTransaction().begin();
    executionService.executeTask(
        new SchedulerTaskPayload(managed.id(), 1L, "SCHEDULED", 1, null), Instant.now());
    em.getTransaction().commit();

    setTenantContext("admin-1", "tenant-hr");
    var afterFail = jobService.get(managed.id());
    assertThat(afterFail.lastStatus()).isEqualTo(ExecutionStatus.RETRYING);
    assertThat(afterFail.consecutiveFailures()).isEqualTo(1);
    assertThat(afterFail.status()).isEqualTo(ScheduledJobStatus.ACTIVE);

    // 2nd attempt succeeds -> ONCE job transitions to COMPLETED and records SUCCEEDED execution.
    em.getTransaction().begin();
    executionService.executeTask(
        new SchedulerTaskPayload(managed.id(), 1L, "SCHEDULED", 2, null), Instant.now());
    em.getTransaction().commit();

    var afterSuccess = jobService.get(managed.id());
    assertThat(afterSuccess.status()).isEqualTo(ScheduledJobStatus.COMPLETED);
    assertThat(afterSuccess.lastStatus()).isEqualTo(ExecutionStatus.SUCCEEDED);
    assertThat(afterSuccess.consecutiveFailures()).isZero();
    var executions = jobService.executions(managed.id(), PageRequest.of(0, 50)).getContent();
    assertThat(executions).hasSize(2);
    assertThat(executions.get(0).resultSummary()).contains("已自动收回临时财务只读角色");

    // Verify circuit breaker opens on consecutive failures reaching threshold=5 (default).
    em.getTransaction().begin();
    var flaky =
        jobService.upsertManagedJob(
            new ScheduledJobUpsertRequest(
                "tenant-hr",
                "app-form",
                "page-temp:rec-200:flaky",
                "rec-200",
                "熔断测试任务",
                null,
                ScheduledJobHandlerType.APP_FORM_CALLBACK,
                Map.of(
                    "applicationId",
                    "app-hr",
                    "pageId",
                    "page-temp",
                    "recordId",
                    "rec-200",
                    "triggerKey",
                    "flaky"),
                new ScheduleRuleSpec(
                    ScheduleMode.INTERVAL,
                    null,
                    null,
                    300,
                    "Asia/Shanghai",
                    null,
                    HolidayPolicy.RUN,
                    null,
                    null),
                5,
                5,
                "admin-1"));
    em.getTransaction().commit();

    when(appFormCallbacks.onScheduleTriggered(any()))
        .thenThrow(new IllegalStateException("persistent error"));
    for (int attempt = 1; attempt <= 5; attempt++) {
      em.getTransaction().begin();
      executionService.executeTask(
          new SchedulerTaskPayload(flaky.id(), 1L, "SCHEDULED", attempt, null), Instant.now());
      em.getTransaction().commit();
    }

    var opened = jobService.get(flaky.id());
    assertThat(opened.status()).isEqualTo(ScheduledJobStatus.CIRCUIT_OPEN);
    assertThat(opened.consecutiveFailures()).isEqualTo(5);
    assertThat(opened.nextFireAt()).isNull();
  }

  @Test
  void realDbSchedulerEngineDispatchesJsonPayloadUsingExactMigrationSchema() throws Exception {
    try (Connection conn = h2DataSource.getConnection();
        Statement stmt = conn.createStatement()) {
      stmt.execute(
          """
          create table sp_scheduler_tasks (
              task_name varchar(128) not null,
              task_instance varchar(128) not null,
              task_data bytea,
              execution_time timestamp(6) with time zone not null,
              picked boolean not null,
              picked_by varchar(128),
              last_success timestamp(6) with time zone,
              last_failure timestamp(6) with time zone,
              consecutive_failures integer,
              last_heartbeat timestamp(6) with time zone,
              version bigint not null,
              priority smallint,
              primary key (task_name, task_instance)
          )
          """);
    }

    CountDownLatch fired = new CountDownLatch(1);
    AtomicReference<SchedulerTaskPayload> received = new AtomicReference<>();
    var engine =
        new DbSchedulerDispatchBackend(
            h2DataSource,
            2,
            1,
            true,
            (payload, scheduledAt) -> {
              received.set(payload);
              fired.countDown();
            });
    try {
      engine.start();
      var payload = new SchedulerTaskPayload("job-real-1", 3L, "SCHEDULED", 1, "tester");
      engine.schedule("job-real-1", payload, Instant.now().minusSeconds(1));
      assertThat(fired.await(10, TimeUnit.SECONDS)).isTrue();
      assertThat(received.get()).isEqualTo(payload);
      engine.cancel("non-existent-id");
    } finally {
      engine.stop();
      assertThat(engine.isRunning()).isFalse();
    }
  }

  @Test
  void cancelByRecordAndPrefixAndTerminalCallbackAndCircuitOpenAlertWork() {
    // 1. Create two managed jobs on page-p1 (rec-1 and rec-2) and verify cancelByRecord + prefix.
    em.getTransaction().begin();
    var j1 =
        jobService.upsertManagedJob(
            new ScheduledJobUpsertRequest(
                "tenant-c",
                "app-form",
                "page-p1:rec-1:t1",
                "rec-1",
                "记录1定时提醒",
                "desc",
                ScheduledJobHandlerType.APP_FORM_CALLBACK,
                Map.of(
                    "applicationId", "app-1",
                    "pageId", "page-p1",
                    "recordId", "rec-1",
                    "triggerKey", "t1",
                    "actorId", "admin-1"),
                new ScheduleRuleSpec(
                    ScheduleMode.INTERVAL,
                    null,
                    null,
                    60,
                    "Asia/Shanghai",
                    null,
                    HolidayPolicy.RUN,
                    null,
                    null),
                2,
                10,
                "admin-1"));
    var j2 =
        jobService.upsertManagedJob(
            new ScheduledJobUpsertRequest(
                "tenant-c",
                "app-form",
                "page-p1:rec-2:t2",
                "rec-2",
                "记录2定时提醒",
                "desc",
                ScheduledJobHandlerType.APP_FORM_CALLBACK,
                Map.of(
                    "applicationId", "app-1",
                    "pageId", "page-p1",
                    "recordId", "rec-2",
                    "triggerKey", "t2",
                    "actorId", "admin-1"),
                new ScheduleRuleSpec(
                    ScheduleMode.INTERVAL,
                    null,
                    null,
                    60,
                    "Asia/Shanghai",
                    null,
                    HolidayPolicy.RUN,
                    null,
                    null),
                2,
                10,
                "admin-1"));
    em.getTransaction().commit();

    em.getTransaction().begin();
    int cancelledRec = jobService.cancelManagedJobsByRecord("tenant-c", "app-form", "rec-1", "u1");
    em.getTransaction().commit();
    assertThat(cancelledRec).isEqualTo(1);
    assertThat(recordedCancels).contains(j1.id());

    em.getTransaction().begin();
    int cancelledPage =
        jobService.cancelManagedJobsByBusinessKeyPrefix("tenant-c", "app-form", "page-p1:", "u1");
    em.getTransaction().commit();
    assertThat(cancelledPage).isEqualTo(1);
    assertThat(recordedCancels).contains(j2.id());

    // 2. Verify permanent callback cancelJob=true transitions immediately to CANCELLED (no retry).
    em.getTransaction().begin();
    final var terminalJob =
        jobService.upsertManagedJob(
            new ScheduledJobUpsertRequest(
                "tenant-c",
                "app-form",
                "page-p2:rec-gone:t1",
                "rec-gone",
                "已删除记录任务",
                "desc",
                ScheduledJobHandlerType.APP_FORM_CALLBACK,
                Map.of(
                    "applicationId", "app-1",
                    "pageId", "page-p2",
                    "recordId", "rec-gone",
                    "triggerKey", "t1",
                    "actorId", "admin-1"),
                new ScheduleRuleSpec(
                    ScheduleMode.INTERVAL,
                    null,
                    null,
                    60,
                    "Asia/Shanghai",
                    null,
                    HolidayPolicy.RUN,
                    null,
                    null),
                3,
                10,
                "admin-1"));
    em.getTransaction().commit();

    when(appFormCallbacks.onScheduleTriggered(any()))
        .thenReturn(new FormScheduleCallbackResult(false, "目标记录已删除", null, true));
    em.getTransaction().begin();
    executionService.executeTask(
        new SchedulerTaskPayload(terminalJob.id(), 1L, "SCHEDULED", 1, null), Instant.now());
    em.getTransaction().commit();
    setTenantContext("admin-1", "tenant-c");
    assertThat(jobService.get(terminalJob.id()).status()).isEqualTo(ScheduledJobStatus.CANCELLED);

    // 3. Verify CIRCUIT_OPEN dispatches a HIGH-priority notification alert to job creator.
    setPlatformContext("super-alert");
    em.getTransaction().begin();
    final var circuitJob =
        jobService.create(
            new ScheduledJobCommand(
                "circuit-alert",
                "熔断告警测试任务",
                null,
                ScheduledJobHandlerType.PLATFORM_BUILTIN,
                Map.of("taskKey", "unknown.failing.task"),
                new ScheduleRuleSpec(
                    ScheduleMode.INTERVAL,
                    null,
                    null,
                    60,
                    "Asia/Shanghai",
                    null,
                    HolidayPolicy.RUN,
                    null,
                    null),
                0,
                10,
                1,
                true));
    em.getTransaction().commit();

    em.getTransaction().begin();
    executionService.executeTask(
        new SchedulerTaskPayload(circuitJob.id(), 1L, "SCHEDULED", 1, null), Instant.now());
    em.getTransaction().commit();
    assertThat(jobService.get(circuitJob.id()).status()).isEqualTo(ScheduledJobStatus.CIRCUIT_OPEN);
    verify(notificationDelivery)
        .deliver(
            argThat(
                (NotificationDeliveryCommand cmd) ->
                    "super-alert".equals(cmd.targetUserId())
                        && cmd.title().contains("已熔断")));
  }

  @Test
  void seedsBuiltInNightlyPruneJobOnceAndRespectsAdminSoftDelete() {
    em.getTransaction().begin();
    boolean firstSeed = jobService.ensureBuiltInMaintenanceJobs();
    em.getTransaction().commit();
    assertThat(firstSeed).isTrue();

    // Second call is an idempotent no-op.
    em.getTransaction().begin();
    boolean secondSeed = jobService.ensureBuiltInMaintenanceJobs();
    em.getTransaction().commit();
    assertThat(secondSeed).isFalse();

    setPlatformContext("platform-admin");
    var listed =
        jobService.list(
            Map.of("keyword", SchedulerJobService.BUILTIN_EXECUTION_PRUNE_CODE),
            PageRequest.of(0, 10));
    assertThat(listed.getTotalElements()).isEqualTo(1L);
    var seeded = listed.getContent().get(0);
    assertThat(seeded.code()).isEqualTo(SchedulerJobService.BUILTIN_EXECUTION_PRUNE_CODE);
    assertThat(seeded.status()).isEqualTo(ScheduledJobStatus.ACTIVE);
    assertThat(seeded.payload()).containsEntry("taskKey", "scheduler.execution.prune");

    // Soft-deleting the seeded job must NOT be resurrected on future startups.
    em.getTransaction().begin();
    jobService.delete(seeded.id());
    em.getTransaction().commit();

    em.getTransaction().begin();
    boolean afterDeleteSeed = jobService.ensureBuiltInMaintenanceJobs();
    em.getTransaction().commit();
    assertThat(afterDeleteSeed).isFalse();
  }

  @Test
  void listAndExecutionsSupportTableQueryFilteringDynamicSortingAndPagination() {
    setPlatformContext("admin-query");
    em.getTransaction().begin();
    final var jobAlpha =
        jobService.create(
            new ScheduledJobCommand(
                "alpha-job",
                "Alpha 巡检任务",
                "平台健康巡检",
                ScheduledJobHandlerType.PLATFORM_BUILTIN,
                Map.of("taskKey", "scheduler.heartbeat.ping"),
                new ScheduleRuleSpec(
                    ScheduleMode.INTERVAL,
                    null,
                    null,
                    60,
                    "Asia/Shanghai",
                    null,
                    HolidayPolicy.RUN,
                    null,
                    null),
                2,
                10,
                5,
                true));
    final var jobBeta =
        jobService.create(
            new ScheduledJobCommand(
                "beta-job",
                "Beta 通知任务",
                "每日播报",
                ScheduledJobHandlerType.NOTIFICATION_DISPATCH,
                Map.of("title", "播报", "content", "内容", "recipientUserIds", List.of("admin-query")),
                new ScheduleRuleSpec(
                    ScheduleMode.INTERVAL,
                    null,
                    null,
                    120,
                    "Asia/Shanghai",
                    null,
                    HolidayPolicy.RUN,
                    null,
                    null),
                3,
                15,
                5,
                false));
    em.getTransaction().commit();

    setTenantContext("user-q", "tenant-q");
    em.getTransaction().begin();
    final var jobGamma =
        jobService.create(
            new ScheduledJobCommand(
                "gamma-job",
                "Gamma 租户任务",
                "租户提醒",
                ScheduledJobHandlerType.NOTIFICATION_DISPATCH,
                Map.of("title", "提醒", "content", "租户消息", "recipientUserIds", List.of("user-q")),
                new ScheduleRuleSpec(
                    ScheduleMode.INTERVAL,
                    null,
                    null,
                    300,
                    "Asia/Shanghai",
                    null,
                    HolidayPolicy.RUN,
                    null,
                    null),
                1,
                30,
                5,
                true));
    em.getTransaction().commit();

    // Tenant scope cannot bypass isolation with a scope=PLATFORM column filter.
    assertThat(
            jobService
                .list(Map.of("scope", "PLATFORM"), PageRequest.of(0, 50))
                .getTotalElements())
        .isZero();
    assertThat(jobService.list(Map.of(), PageRequest.of(0, 50)).getContent())
        .extracting(j -> j.code())
        .containsExactly("gamma-job");

    // Platform scope: column-header structured JSON AST filter, legacy op filter, and multi-sort.
    setPlatformContext("admin-query");
    var byNameLike =
        jobService.list(
            Map.of(
                "name",
                "{\"version\":1,\"where\":{\"op\":\"like\",\"field\":\"name\",\"value\":\"通知\"}}"),
            PageRequest.of(0, 50));
    assertThat(byNameLike.getContent()).extracting(j -> j.code()).containsExactly("beta-job");

    var byStatusIn =
        jobService.list(
            Map.of(
                "status",
                "{\"version\":1,\"where\":{\"op\":\"in\",\"field\":\"status\","
                    + "\"value\":[\"ACTIVE\",\"PAUSED\"]}}"),
            PageRequest.of(0, 50, Sort.by(Sort.Order.asc("code"))));
    assertThat(byStatusIn.getContent())
        .extracting(j -> j.code())
        .containsExactly("alpha-job", "beta-job", "gamma-job");

    var byMultiSort =
        jobService.list(
            Map.of("handlerType", "equals:NOTIFICATION_DISPATCH"),
            PageRequest.of(0, 50, Sort.by(Sort.Order.desc("status"), Sort.Order.desc("code"))));
    assertThat(byMultiSort.getContent())
        .extracting(j -> j.code())
        .containsExactly("beta-job", "gamma-job");

    var byCompoundQuery =
        jobService.list(
            Map.of(
                "$query",
                "{\"version\":1,\"where\":{\"op\":\"or\",\"children\":["
                    + "{\"op\":\"equals\",\"field\":\"code\",\"value\":\"alpha-job\"},"
                    + "{\"op\":\"equals\",\"field\":\"scope\",\"value\":\"TENANT\"}]}}"),
            PageRequest.of(0, 1, Sort.by(Sort.Order.asc("code"))));
    assertThat(byCompoundQuery.getTotalElements()).isEqualTo(2L);
    assertThat(byCompoundQuery.getContent()).extracting(j -> j.code()).containsExactly("alpha-job");

    // Reject unknown/non-queryable fields and oversized pages.
    assertThatThrownBy(
            () ->
                jobService.list(
                    Map.of("payload", "equals:secret"), PageRequest.of(0, 50)))
        .isInstanceOf(InvalidQueryException.class);
    assertThatThrownBy(
            () ->
                jobService.list(
                    Map.of(), PageRequest.of(0, TablePagination.MAX_PAGE_SIZE + 1)))
        .isInstanceOf(SchedulerException.class)
        .extracting(ex -> ((SchedulerException) ex).errorCode())
        .isEqualTo(SchedulerErrorCode.JOB_INVALID);

    // Record two executions (one SCHEDULED, one MANUAL) on jobAlpha and verify filtering/sorting.
    em.getTransaction().begin();
    executionService.executeTask(
        new SchedulerTaskPayload(jobAlpha.id(), 1L, "SCHEDULED", 1, null),
        Instant.now().minusSeconds(60));
    executionService.executeTask(
        new SchedulerTaskPayload(jobAlpha.id(), 1L, "MANUAL", 2, "admin-query"), Instant.now());
    em.getTransaction().commit();

    var manualOnly =
        jobService.executions(
            jobAlpha.id(),
            Map.of(
                "triggerType",
                "{\"version\":1,\"where\":{\"op\":\"equals\",\"field\":\"triggerType\","
                    + "\"value\":\"MANUAL\"}}"),
            PageRequest.of(0, 50));
    assertThat(manualOnly.getTotalElements()).isEqualTo(1L);
    assertThat(manualOnly.getContent().get(0).triggerType()).isEqualTo("MANUAL");
    assertThat(manualOnly.getContent().get(0).attempt()).isEqualTo(2);

    var sortedAscAttempt =
        jobService.executions(
            jobAlpha.id(),
            Map.of("status", "equals:SUCCEEDED"),
            PageRequest.of(0, 1, Sort.by(Sort.Order.asc("attempt"))));
    assertThat(sortedAscAttempt.getTotalElements()).isEqualTo(2L);
    assertThat(sortedAscAttempt.getContent()).hasSize(1);
    assertThat(sortedAscAttempt.getContent().get(0).attempt()).isEqualTo(1);

    var secondPageAttempt =
        jobService.executions(
            jobAlpha.id(),
            Map.of("status", "equals:SUCCEEDED"),
            PageRequest.of(1, 1, Sort.by(Sort.Order.asc("attempt"))));
    assertThat(secondPageAttempt.getContent()).hasSize(1);
    assertThat(secondPageAttempt.getContent().get(0).attempt()).isEqualTo(2);

    // Reject disallowed filter field on executions.
    assertThatThrownBy(
            () ->
                jobService.executions(
                    jobAlpha.id(), Map.of("jobId", "equals:" + jobAlpha.id()), PageRequest.of(0, 50)))
        .isInstanceOf(InvalidQueryException.class);
    assertThat(jobBeta.id()).isNotBlank();
    assertThat(jobGamma.id()).isNotBlank();
  }

  @Test
  void invoiceRedFlushPatrolDispatchesCallbackAndTrustsInvoiceModuleClient() {
    final var controlPort = new SchedulerControlPortImpl(jobService, properties);
    String clientId = "simplepoint-module-invoice-deployment-0123456789abcdef0123456789abcdef";
    var principal =
        new DefaultOAuth2AuthenticatedPrincipal(
            clientId,
            Map.of("client_id", clientId, "grant_type", "client_credentials"),
            List.of());
    var serviceToken = new TestingAuthenticationToken(principal, "", "SCOPE_service-router.invoke");
    serviceToken.setAuthenticated(true);
    SecurityContextHolder.getContext().setAuthentication(serviceToken);

    em.getTransaction().begin();
    var patrolJob =
        controlPort.upsertManagedJob(
            new ScheduledJobUpsertRequest(
                "tenant-inv",
                "invoice",
                "invoice.red_flush_patrol.tenant-inv",
                "red-flush-patrol",
                "发票红冲定时巡检",
                "夜间自动复验",
                ScheduledJobHandlerType.INVOICE_RED_FLUSH_PATROL,
                Map.of("lookbackDays", 180, "batchSize", 50, "minAmount", "5000.00"),
                new ScheduleRuleSpec(
                    ScheduleMode.CRON,
                    null,
                    "0 0 2 * * *",
                    null,
                    "Asia/Shanghai",
                    null,
                    HolidayPolicy.RUN,
                    null,
                    null),
                2,
                60,
                "finance-admin"));
    em.getTransaction().commit();

    assertThat(patrolJob.handlerType()).isEqualTo(ScheduledJobHandlerType.INVOICE_RED_FLUSH_PATROL);
    assertThat(controlPort.listManagedJobs("tenant-inv", "invoice", "red-flush-patrol")).hasSize(1);

    when(invoicePatrolCallbacks.executeRedFlushPatrol(any()))
        .thenReturn(
            new InvoicePatrolExecutionResult(
                12, 10, 2, 2, 0, "扫描 12 张，核验通过 10 张，红冲/作废风险 2 张，新增预警 2 条"));

    em.getTransaction().begin();
    executionService.executeTask(
        new SchedulerTaskPayload(patrolJob.id(), 1L, "SCHEDULED", 1, null), Instant.now());
    em.getTransaction().commit();

    verify(invoicePatrolCallbacks)
        .executeRedFlushPatrol(
            argThat(
                (InvoicePatrolExecutionCommand cmd) ->
                    "tenant-inv".equals(cmd.tenantId())
                        && patrolJob.id().equals(cmd.jobId())
                        && cmd.executionId() != null
                        && cmd.payloadJson() != null
                        && cmd.payloadJson().contains("\"batchSize\":50")));

    setTenantContext("finance-admin", "tenant-inv");
    var refreshed = jobService.get(patrolJob.id());
    assertThat(refreshed.lastStatus()).isEqualTo(ExecutionStatus.SUCCEEDED);
    var executions = jobService.executions(patrolJob.id(), PageRequest.of(0, 10)).getContent();
    assertThat(executions).hasSize(1);
    assertThat(executions.get(0).resultSummary()).contains("红冲/作废风险 2 张");
  }

  @Test
  void remotePatrolAndManualTriggerExecuteOutsideActiveDatabaseTransactionAndPersistRunningPhase() {
    JpaTransactionManager txManager = new JpaTransactionManager(emf);
    EntityManager sharedEm = SharedEntityManagerCreator.createSharedEntityManager(emf);
    @SuppressWarnings("unchecked")
    ObjectProvider<SchedulerDispatchBackend> backendProvider = mock(ObjectProvider.class);
    when(backendProvider.getIfAvailable()).thenReturn(fakeBackend);
    var calendarService = new SchedulerCalendarService(calendarDirectory);
    var txExecutionService =
        new SchedulerExecutionService(
            sharedEm,
            calendarService,
            properties,
            backendProvider,
            notificationDelivery,
            appFormCallbacks,
            invoicePatrolCallbacks,
            txManager);
    var txJobService =
        new SchedulerJobService(
            sharedEm, calendarService, properties, backendProvider, txExecutionService, txManager);

    TransactionTemplate writeTx = new TransactionTemplate(txManager);
    var patrolJob =
        writeTx.execute(
            status ->
                txJobService.upsertManagedJob(
                    new ScheduledJobUpsertRequest(
                        "tenant-tx-check",
                        "invoice",
                        "invoice.red_flush_patrol.tenant-tx-check",
                        "red-flush-patrol",
                        "事务边界验证巡检",
                        "验证远程回调不在事务内",
                        ScheduledJobHandlerType.INVOICE_RED_FLUSH_PATROL,
                        Map.of("lookbackDays", 90, "batchSize", 20),
                        new ScheduleRuleSpec(
                            ScheduleMode.INTERVAL,
                            null,
                            null,
                            300,
                            "Asia/Shanghai",
                            null,
                            HolidayPolicy.RUN,
                            null,
                            null),
                        1,
                        60,
                        "finance-admin")));

    AtomicBoolean txActiveDuringScheduledPatrol = new AtomicBoolean(true);
    AtomicReference<ExecutionStatus> committedMidRunStatus = new AtomicReference<>();
    when(invoicePatrolCallbacks.executeRedFlushPatrol(any()))
        .thenAnswer(
            inv -> {
              InvoicePatrolExecutionCommand cmd = inv.getArgument(0);
              txActiveDuringScheduledPatrol.set(
                  TransactionSynchronizationManager.isActualTransactionActive());
              // Verify Phase 1 already committed the RUNNING execution log row!
              EntityManager observer = emf.createEntityManager();
              try {
                var row =
                    observer.find(
                        org.simplepoint.plugin.scheduler.entity.ScheduledJobExecutionEntity.class,
                        cmd.executionId());
                committedMidRunStatus.set(row == null ? null : row.getStatus());
              } finally {
                observer.close();
              }
              return new InvoicePatrolExecutionResult(5, 5, 0, 0, 0, "事务外巡检完成");
            });

    // 1. Scheduled execution via executeTask runs remote patrol OUTSIDE any DB transaction.
    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    txExecutionService.executeTask(
        new SchedulerTaskPayload(patrolJob.id(), 1L, "SCHEDULED", 1, null), Instant.now());
    assertThat(txActiveDuringScheduledPatrol.get())
        .as("invoicePatrolCallbacks.executeRedFlushPatrol must run outside any DB transaction")
        .isFalse();
    assertThat(committedMidRunStatus.get()).isEqualTo(ExecutionStatus.RUNNING);

    // 2. Manual trigger via triggerNow ALSO runs remote patrol OUTSIDE any DB transaction.
    txActiveDuringScheduledPatrol.set(true);
    committedMidRunStatus.set(null);
    setTenantContext("finance-admin", "tenant-tx-check");
    var afterManual = txJobService.triggerNow(patrolJob.id());
    assertThat(txActiveDuringScheduledPatrol.get())
        .as("triggerNow must run remote patrol outside any DB transaction")
        .isFalse();
    assertThat(committedMidRunStatus.get()).isEqualTo(ExecutionStatus.RUNNING);
    assertThat(afterManual.lastStatus()).isEqualTo(ExecutionStatus.SUCCEEDED);

    var history =
        txJobService.executions(patrolJob.id(), PageRequest.of(0, 10)).getContent();
    assertThat(history).hasSize(2);
    assertThat(history).allMatch(e -> e.status() == ExecutionStatus.SUCCEEDED);
    assertThat(history).allMatch(e -> e.finishedAt() != null && e.durationMs() != null);
  }

  @Test
  void contentLifecycleDispatchesOutsideTransactionAndTrustsContentModuleClient() {
    ContentLifecycleCallbackPort contentCallbacks = mock(ContentLifecycleCallbackPort.class);
    JpaTransactionManager txManager = new JpaTransactionManager(emf);
    EntityManager sharedEm = SharedEntityManagerCreator.createSharedEntityManager(emf);
    @SuppressWarnings("unchecked")
    ObjectProvider<SchedulerDispatchBackend> backendProvider = mock(ObjectProvider.class);
    when(backendProvider.getIfAvailable()).thenReturn(fakeBackend);
    var calendarService = new SchedulerCalendarService(calendarDirectory);
    var txExecutionService =
        new SchedulerExecutionService(
            sharedEm,
            calendarService,
            properties,
            backendProvider,
            notificationDelivery,
            appFormCallbacks,
            invoicePatrolCallbacks,
            contentCallbacks,
            txManager);
    var txJobService =
        new SchedulerJobService(
            sharedEm, calendarService, properties, backendProvider, txExecutionService, txManager);
    var controlPort = new SchedulerControlPortImpl(txJobService, properties);

    String clientId = "simplepoint-module-content-deployment-0123456789abcdef0123456789abcdef";
    var principal =
        new DefaultOAuth2AuthenticatedPrincipal(
            clientId,
            Map.of("client_id", clientId, "grant_type", "client_credentials"),
            List.of());
    var serviceToken = new TestingAuthenticationToken(principal, "", "SCOPE_service-router.invoke");
    serviceToken.setAuthenticated(true);
    SecurityContextHolder.getContext().setAuthentication(serviceToken);

    TransactionTemplate writeTx = new TransactionTemplate(txManager);
    var contentJob =
        writeTx.execute(
            status ->
                controlPort.upsertManagedJob(
                    new ScheduledJobUpsertRequest(
                        "tenant-content",
                        "content",
                        "content:ANNOUNCEMENT:ann-99:PUBLISH",
                        "ann-99",
                        "[定时发布] 年度公告",
                        "企业内容定时发布",
                        ScheduledJobHandlerType.CONTENT_LIFECYCLE,
                        Map.of(
                            "contentType", "ANNOUNCEMENT",
                            "contentId", "ann-99",
                            "action", "PUBLISH"),
                        new ScheduleRuleSpec(
                            ScheduleMode.ONCE,
                            Instant.now().plusSeconds(300),
                            null,
                            null,
                            "Asia/Shanghai",
                            null,
                            HolidayPolicy.RUN,
                            null,
                            null),
                        2,
                        60,
                        "content-admin")));

    assertThat(contentJob.handlerType()).isEqualTo(ScheduledJobHandlerType.CONTENT_LIFECYCLE);

    AtomicBoolean txActiveDuringCallback = new AtomicBoolean(true);
    when(contentCallbacks.executeScheduledLifecycle("tenant-content", "ANNOUNCEMENT", "ann-99", "PUBLISH"))
        .thenAnswer(
            inv -> {
              txActiveDuringCallback.set(
                  TransactionSynchronizationManager.isActualTransactionActive());
              return Map.of(
                  "executed", true,
                  "status", "PUBLISHED",
                  "summary", "公告已按计划自动发布：年度公告");
            });

    txExecutionService.executeTask(
        new SchedulerTaskPayload(contentJob.id(), 1L, "SCHEDULED", 1, null), Instant.now());

    verify(contentCallbacks)
        .executeScheduledLifecycle("tenant-content", "ANNOUNCEMENT", "ann-99", "PUBLISH");
    assertThat(txActiveDuringCallback.get())
        .as("CONTENT_LIFECYCLE callback must execute outside any DB transaction")
        .isFalse();

    setTenantContext("content-admin", "tenant-content");
    var refreshed = txJobService.get(contentJob.id());
    assertThat(refreshed.status()).isEqualTo(ScheduledJobStatus.COMPLETED);
    assertThat(refreshed.lastStatus()).isEqualTo(ExecutionStatus.SUCCEEDED);
    var executions = txJobService.executions(contentJob.id(), PageRequest.of(0, 10)).getContent();
    assertThat(executions).hasSize(1);
    assertThat(executions.get(0).resultSummary()).contains("公告已按计划自动发布");
  }

  private static void setPlatformContext(final String userId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setIsAdministrator(true);
    ctx.setScopeType(AuthorizationScopeType.PLATFORM);
    ctx.setResources(
        Set.of(
            "scheduler.jobs.view",
            "scheduler.jobs.create",
            "scheduler.jobs.edit",
            "scheduler.jobs.control",
            "scheduler.jobs.delete",
            "scheduler.executions.view"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static void setTenantContext(final String userId, final String tenantId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setIsAdministrator(false);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId));
    ctx.setResources(
        Set.of(
            "scheduler.jobs.view",
            "scheduler.jobs.create",
            "scheduler.jobs.edit",
            "scheduler.jobs.control",
            "scheduler.jobs.delete",
            "scheduler.executions.view"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }
}
