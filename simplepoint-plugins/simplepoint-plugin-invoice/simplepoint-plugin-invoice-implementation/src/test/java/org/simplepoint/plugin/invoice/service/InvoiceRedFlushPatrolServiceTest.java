package org.simplepoint.plugin.invoice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.entity.InvoiceComplianceRuleEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolScheduleView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpdateInvoicePatrolScheduleRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerificationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerifyStage;
import org.simplepoint.plugin.invoice.repository.InvoiceRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceRiskAlertRepository;
import org.simplepoint.plugin.scheduler.api.model.ExecutionStatus;
import org.simplepoint.plugin.scheduler.api.model.HolidayPolicy;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobStatus;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobUpsertRequest;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobView;
import org.simplepoint.plugin.scheduler.api.model.SchedulerScope;
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;

class InvoiceRedFlushPatrolServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-17T08:00:00Z");

  private InvoiceRepository invoiceRepository;
  private InvoiceRiskAlertRepository riskAlertRepository;
  private InvoiceTenantDefaults tenantDefaults;
  private InvoiceVerificationOperations verificationOperations;
  private SchedulerControlPort schedulerControl;
  private InvoiceRedFlushPatrolService patrolService;

  @BeforeEach
  void setUp() {
    invoiceRepository = mock(InvoiceRepository.class);
    riskAlertRepository = mock(InvoiceRiskAlertRepository.class);
    tenantDefaults = mock(InvoiceTenantDefaults.class);
    verificationOperations = mock(InvoiceVerificationOperations.class);
    schedulerControl = mock(SchedulerControlPort.class);

    InvoiceComplianceRuleEntity rule = new InvoiceComplianceRuleEntity();
    rule.setTenantId("tenant-1");
    rule.setPrePaymentReverifyMinAmount(new BigDecimal("5000.00"));
    rule.setPrePaymentReverifyIntervalDays(7);
    when(tenantDefaults.readComplianceRuleOrDefault("tenant-1")).thenReturn(rule);

    patrolService =
        new InvoiceRedFlushPatrolService(
            invoiceRepository,
            riskAlertRepository,
            tenantDefaults,
            verificationOperations,
            new InvoiceActorAccess(),
            new InvoiceJsonSupport(),
            schedulerControl,
            null,
            Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @AfterEach
  void clearContext() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void isolatesPerInvoiceErrorsSoBatchContinuesProcessingRemainingCandidates() {
    InvoiceEntity badInvoice = invoice("inv-bad");
    InvoiceEntity redInvoice = invoice("inv-red");
    InvoiceEntity okInvoice = invoice("inv-ok");

    when(invoiceRepository.findPatrolCandidates(any(), any(), any(), any(), any(), any(), any()))
        .thenReturn(List.of(badInvoice, redInvoice, okInvoice));

    when(verificationOperations.verifyById(
            eq("tenant-1"), eq("inv-bad"), any(), eq(VerifyStage.SCHEDULED_RECHECK), eq(null)))
        .thenThrow(new IllegalStateException("tax bureau timeout"));
    when(verificationOperations.verifyById(
            eq("tenant-1"), eq("inv-red"), any(), eq(VerifyStage.SCHEDULED_RECHECK), eq(null)))
        .thenReturn(
            Optional.of(
                new VerificationView(
                    "v-red",
                    "inv-red",
                    VerifyStage.SCHEDULED_RECHECK,
                    null,
                    "sandbox",
                    "BUILTIN_SANDBOX",
                    InvoiceVerifyStatus.RED_FLUSHED,
                    "RED_FLUSHED",
                    true,
                    "红冲",
                    "patrol",
                    NOW)));
    when(verificationOperations.verifyById(
            eq("tenant-1"), eq("inv-ok"), any(), eq(VerifyStage.SCHEDULED_RECHECK), eq(null)))
        .thenReturn(
            Optional.of(
                new VerificationView(
                    "v-ok",
                    "inv-ok",
                    VerifyStage.SCHEDULED_RECHECK,
                    null,
                    "sandbox",
                    "BUILTIN_SANDBOX",
                    InvoiceVerifyStatus.VERIFIED,
                    "NORMAL",
                    false,
                    "正常",
                    "patrol",
                    NOW)));

    when(riskAlertRepository.countByTenantIdAndInvoiceIdAndStatus("tenant-1", "inv-red", "OPEN"))
        .thenReturn(0L, 1L);
    when(riskAlertRepository.countByTenantIdAndInvoiceIdAndStatus("tenant-1", "inv-ok", "OPEN"))
        .thenReturn(0L, 0L);

    InvoicePatrolExecutionResult result =
        patrolService.executeRedFlushPatrol(
            new InvoicePatrolExecutionCommand("tenant-1", "job-1", "exec-1", null));

    assertEquals(3, result.scannedCount());
    assertEquals(1, result.verifiedCount());
    assertEquals(1, result.riskFlaggedCount());
    assertEquals(1, result.alertsCreatedCount());
    assertEquals(1, result.failedCount());
    assertTrue(result.summary().contains("扫描 3 张"));
    verify(tenantDefaults, never()).ensureComplianceRule(any(), any());
  }

  @Test
  void upsertsDisablesValidatesAndReadsTenantPatrolScheduleThroughSchedulerControlPort() {
    setTenantAdmin("tenant-1", "admin-1");
    when(schedulerControl.listManagedJobs(
            "tenant-1",
            InvoiceRedFlushPatrolService.SOURCE_MODULE,
            InvoiceRedFlushPatrolService.SOURCE_RECORD_ID))
        .thenReturn(List.of());

    InvoicePatrolScheduleView initial = patrolService.getPatrolSchedule();
    assertFalse(initial.enabled());
    assertEquals("DISABLED", initial.status());
    assertEquals(new BigDecimal("5000.00"), initial.minAmount());

    ScheduledJobView activeJob =
        new ScheduledJobView(
            "job-patrol-1",
            SchedulerScope.TENANT,
            "tenant-1",
            "invoice:patrol",
            "发票红冲/作废定时巡检",
            "desc",
            InvoiceRedFlushPatrolService.SOURCE_MODULE,
            InvoiceRedFlushPatrolService.BUSINESS_KEY_PREFIX + "tenant-1",
            InvoiceRedFlushPatrolService.SOURCE_RECORD_ID,
            ScheduledJobHandlerType.INVOICE_RED_FLUSH_PATROL,
            Map.of(
                "lookbackDays",
                90,
                "minAmount",
                "1000.00",
                "recheckIntervalDays",
                3,
                "batchSize",
                200),
            new ScheduleRuleSpec(
                ScheduleMode.CRON,
                null,
                "0 30 3 * * *",
                null,
                "Asia/Shanghai",
                null,
                HolidayPolicy.RUN,
                null,
                null),
            2,
            60,
            5,
            0,
            ScheduledJobStatus.ACTIVE,
            NOW.plusSeconds(7200),
            NOW,
            ExecutionStatus.SUCCEEDED,
            null,
            "admin-1",
            NOW,
            NOW);
    when(schedulerControl.upsertManagedJob(any())).thenReturn(activeJob);

    InvoicePatrolScheduleView enabled =
        patrolService.updatePatrolSchedule(
            new UpdateInvoicePatrolScheduleRequest(
                true, "30 3 * * *", "Asia/Shanghai", 90, new BigDecimal("1000.00"), 3, 200));
    assertTrue(enabled.enabled());
    assertEquals("job-patrol-1", enabled.jobId());
    assertEquals("0 30 3 * * *", enabled.cronExpression());
    assertEquals(200, enabled.batchSize());

    ArgumentCaptor<ScheduledJobUpsertRequest> upsertCaptor =
        ArgumentCaptor.forClass(ScheduledJobUpsertRequest.class);
    verify(schedulerControl).upsertManagedJob(upsertCaptor.capture());
    assertEquals(
        ScheduledJobHandlerType.INVOICE_RED_FLUSH_PATROL, upsertCaptor.getValue().handlerType());
    assertEquals(
        InvoiceRedFlushPatrolService.BUSINESS_KEY_PREFIX + "tenant-1",
        upsertCaptor.getValue().businessKey());

    InvoicePatrolScheduleView disabled =
        patrolService.updatePatrolSchedule(
            new UpdateInvoicePatrolScheduleRequest(false, null, null, null, null, null, null));
    assertFalse(disabled.enabled());
    assertEquals("CANCELLED", disabled.status());
    verify(schedulerControl, times(1)).upsertManagedJob(any());
    verify(schedulerControl)
        .cancelManagedJob(
            "tenant-1",
            InvoiceRedFlushPatrolService.SOURCE_MODULE,
            InvoiceRedFlushPatrolService.BUSINESS_KEY_PREFIX + "tenant-1",
            "admin-1");

    // Rejects invalid cron expressions cleanly without leaking parser internals.
    InvoiceException cronEx =
        assertThrows(
            InvoiceException.class,
            () ->
                patrolService.updatePatrolSchedule(
                    new UpdateInvoicePatrolScheduleRequest(
                        true, "invalid cron", "Asia/Shanghai", null, null, null, null)));
    assertFalse(cronEx.getMessage().contains("invalid cron"));
  }

  @Test
  void enforcesFineGrainedPatrolPermissionsOnScheduleAndRunNow() {
    setTenantMember("tenant-1", "employee-1", Set.of());
    assertEquals(
        403, assertThrows(InvoiceException.class, () -> patrolService.getPatrolSchedule()).httpStatus());
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class,
                () ->
                    patrolService.updatePatrolSchedule(
                        new UpdateInvoicePatrolScheduleRequest(
                            false, null, null, null, null, null, null)))
            .httpStatus());
    assertEquals(
        403, assertThrows(InvoiceException.class, () -> patrolService.runPatrolNow()).httpStatus());

    // View-only risks role cannot run patrol now or edit schedule.
    setTenantMember("tenant-1", "risk-viewer", Set.of("invoice.risks.view"));
    assertEquals(
        403, assertThrows(InvoiceException.class, () -> patrolService.runPatrolNow()).httpStatus());
    assertEquals(
        403, assertThrows(InvoiceException.class, () -> patrolService.getPatrolSchedule()).httpStatus());

    // invoice.risks.manage can run patrol now and read schedule.
    setTenantMember("tenant-1", "risk-mgr", Set.of("invoice.risks.manage"));
    when(invoiceRepository.findPatrolCandidates(any(), any(), any(), any(), any(), any(), any()))
        .thenReturn(List.of());
    when(schedulerControl.listManagedJobs(any(), any(), any())).thenReturn(List.of());
    assertEquals(0, patrolService.runPatrolNow().scannedCount());
    assertFalse(patrolService.getPatrolSchedule().enabled());
  }

  private static InvoiceEntity invoice(final String id) {
    InvoiceEntity entity = new InvoiceEntity();
    entity.setId(id);
    entity.setTenantId("tenant-1");
    return entity;
  }

  private static void setTenantAdmin(final String tenantId, final String userId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setIsAdministrator(true);
    ctx.setActorRole(AuthorizationActorRole.TENANT_ADMIN);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-User-Name", userId));
    ctx.setResources(Set.of("invoice.settings.manage"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static void setTenantMember(
      final String tenantId, final String userId, final Set<String> authorities) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setIsAdministrator(false);
    ctx.setActorRole(AuthorizationActorRole.TENANT_MEMBER);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-User-Name", userId));
    ctx.setResources(authorities);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }
}
