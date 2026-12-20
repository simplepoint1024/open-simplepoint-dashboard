package org.simplepoint.plugin.invoice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationLineRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationPreviewRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationPreviewResponse;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BindSourceRecordCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BudgetBasis;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.CreateManualInvoiceRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.CreateShareGrantRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceFilePayload;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePageView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceTaxAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceTraceabilityView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceUsageStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceWalletSummaryView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.OwnershipScope;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderConfigView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderScope;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderTestResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReconcileAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsReceipt;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ResolveRiskAlertRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SettleAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ShareGrantView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ShareTargetType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SplitMode;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.TaxpayerType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UploadParseResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpsertInvoiceEntityRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpsertProviderConfigRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerifyInvoiceRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerifyStage;
import org.simplepoint.plugin.invoice.api.service.InvoiceAllocationPort;
import org.simplepoint.plugin.invoice.api.service.InvoiceAllocationService;
import org.simplepoint.plugin.invoice.api.service.InvoiceAnalyticsPort;
import org.simplepoint.plugin.invoice.api.service.InvoicePatrolCallbackPort;
import org.simplepoint.plugin.invoice.api.service.InvoiceSettingsService;
import org.simplepoint.plugin.invoice.api.service.InvoiceVerificationService;
import org.simplepoint.plugin.invoice.api.service.InvoiceWalletService;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class InvoiceDomainIntegrationTest {

  private static AnnotationConfigApplicationContext context;
  private static InvoiceWalletService walletService;
  private static InvoiceAllocationService allocationService;
  private static InvoiceAllocationPort allocationPort;
  private static InvoiceVerificationService verificationService;
  private static InvoiceSettingsService settingsService;
  private static InvoiceAnalyticsPort analyticsPort;
  private static InvoicePatrolCallbackPort patrolCallbackPort;

  @BeforeAll
  static void setUpContext() {
    context = new AnnotationConfigApplicationContext(InvoiceJpaTestConfiguration.class);
    walletService = context.getBean(InvoiceWalletService.class);
    allocationService = context.getBean(InvoiceAllocationService.class);
    allocationPort = context.getBean(InvoiceAllocationPort.class);
    verificationService = context.getBean(InvoiceVerificationService.class);
    settingsService = context.getBean(InvoiceSettingsService.class);
    analyticsPort = context.getBean(InvoiceAnalyticsPort.class);
    patrolCallbackPort = context.getBean(InvoicePatrolCallbackPort.class);
  }

  @AfterEach
  void clearAuth() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void fourTierDedupSelfReuseOtherUserBlockAndFuzzyAlert() {
    String tenant = "tenant-dedup";
    byte[] hotelXml = buildHotelXml("24442000000010000001").getBytes(StandardCharsets.UTF_8);

    setTenantActor(tenant, "zhangsan", false, Set.of());
    UploadParseResult first =
        walletService.uploadAndParse(
            hotelXml, "hotel.xml", "application/xml", null, OwnershipScope.PRIVATE, true);
    assertFalse(first.duplicateReusable());
    assertEquals(1, first.savedInvoices().size());
    InvoiceView saved = first.savedInvoices().get(0);
    assertEquals(InvoiceVerifyStatus.SANDBOX_VERIFIED, saved.verifyStatus());
    assertEquals(new BigDecimal("1060.00"), saved.availableGross());
    assertEquals(2, saved.lines().size());

    // Self re-upload -> smart reusable guidance, no harsh error!
    UploadParseResult selfRepeat =
        walletService.uploadAndParse(
            hotelXml, "hotel.xml", "application/xml", null, OwnershipScope.PRIVATE, true);
    assertTrue(selfRepeat.duplicateReusable());
    assertEquals(saved.id(), selfRepeat.existingInvoiceId());
    assertEquals(new BigDecimal("1060.00"), selfRepeat.existingAvailableGross());

    // Unauthorized colleague upload -> masked 409 INVOICE_DUPLICATE_EXISTS (no owner leaked).
    setTenantActor(tenant, "lisi", false, Set.of());
    InvoiceException dupEx =
        assertThrows(
            InvoiceException.class,
            () ->
                walletService.uploadAndParse(
                    hotelXml, "hotel.xml", "application/xml", null, OwnershipScope.PRIVATE, true));
    assertEquals(InvoiceErrorCode.INVOICE_DUPLICATE_EXISTS.code(), dupEx.code());
    assertEquals(409, dupEx.httpStatus());
    assertFalse(dupEx.getMessage().contains("zhangsan"));

    // L4 fuzzy duplicate: separate manual receipt matching seller + issueDate + totalAmount.
    setTenantActor(tenant, "zhangsan", false, Set.of());
    InvoiceView receipt1 =
        walletService.createManual(
            new CreateManualInvoiceRequest(
                InvoiceCategory.QUOTA,
                "TAXI-001",
                null,
                null,
                LocalDate.of(2026, 12, 14),
                null,
                null,
                "深圳鹏程出租车有限公司",
                "91440300TAXI0001",
                new BigDecimal("88.00"),
                new BigDecimal("88.00"),
                new BigDecimal("0.00"),
                OwnershipScope.PRIVATE,
                null,
                null,
                null,
                null,
                false,
                List.of()));
    assertNotNull(receipt1.id());

    walletService.createManual(
        new CreateManualInvoiceRequest(
            InvoiceCategory.QUOTA,
            "TAXI-002",
            null,
            null,
            LocalDate.of(2026, 12, 14),
            null,
            null,
            "深圳鹏程出租车有限公司",
            "91440300TAXI0001",
            new BigDecimal("88.00"),
            new BigDecimal("88.00"),
            new BigDecimal("0.00"),
            OwnershipScope.PRIVATE,
            null,
            null,
            null,
            null,
            false,
            List.of()));

    setTenantActor(tenant, "finance-1", false, Set.of("invoice.risks.view"));
    InvoicePageView<RiskAlertView> fuzzyAlerts =
        verificationService.listRiskAlerts(
            RiskAlertStatus.OPEN, RiskAlertType.SUSPECTED_DUPLICATE, 0, 50);
    assertEquals(1L, fuzzyAlerts.totalElements());
    assertEquals(receipt1.id(), fuzzyAlerts.content().get(0).relatedInvoiceId());
  }

  @Test
  void hotelMultiWorkflowSplitCrossUserShareCapRevocationAndMutex() {
    String tenant = "tenant-hotel";
    setTenantActor(tenant, "admin", true, Set.of());
    settingsService.createEntity(
        new UpsertInvoiceEntityRequest(
            "北京简单点科技有限公司",
            "91110108MA01CORP99",
            TaxpayerType.GENERAL,
            BudgetBasis.EXCL_DEDUCTIBLE_TAX,
            true,
            true));

    // Zhang San uploads ¥1,060 hotel invoice (line 1: ¥636 stay, line 2: ¥424 dining).
    setTenantActor(tenant, "zhangsan", false, Set.of());
    InvoiceView hotel =
        walletService
            .uploadAndParse(
                buildHotelXml("24442000000020000001").getBytes(StandardCharsets.UTF_8),
                "hotel.xml",
                "application/xml",
                null,
                OwnershipScope.PRIVATE,
                true)
            .savedInvoices()
            .get(0);
    String stayLineId = hotel.lines().get(0).id();
    final String diningLineId = hotel.lines().get(1).id();

    // Workflow A (Travel): Zhang San previews & reserves line 1 (¥636 -> net 600 + deductible tax 36).
    AllocationPreviewResponse preview =
        allocationService.preview(
            new AllocationPreviewRequest(
                BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                null,
                List.of(
                    new AllocationLineRequest(
                        hotel.id(), stayLineId, SplitMode.BY_LINE, new BigDecimal("636.00"),
                        null, "6601-TRAVEL", "BDG-TRAVEL"))));
    assertFalse(preview.blocked());
    assertEquals(new BigDecimal("600.00"), preview.expenseBookTotal());
    assertEquals(new BigDecimal("36.00"), preview.deductibleTaxTotal());

    ReserveAllocationsCommand travelCmd =
        new ReserveAllocationsCommand(
            tenant,
            "zhangsan",
            "idem-travel-001",
            "app-fin",
            "form-exp",
            "EXP-001",
            "row-1",
            "WF-TRAVEL-001",
            BudgetBasis.EXCL_DEDUCTIBLE_TAX,
            null,
            List.of(
                new AllocationLineRequest(
                    hotel.id(), stayLineId, SplitMode.BY_LINE, new BigDecimal("636.00"),
                    null, "6601-TRAVEL", "BDG-TRAVEL")));
    ReserveAllocationsReceipt travelReceipt = allocationService.reserveForCurrentActor(travelCmd);
    assertFalse(travelReceipt.idempotentReplay());
    assertEquals(new BigDecimal("636.00"), travelReceipt.grossTotal());
    assertEquals(new BigDecimal("600.00"), travelReceipt.expenseBookTotal());
    assertEquals(1, travelReceipt.fieldSnapshot().get("schemaVersion"));

    // Idempotency replay returns identical receipt without double-reserving!
    ReserveAllocationsReceipt replay = allocationService.reserveForCurrentActor(travelCmd);
    assertTrue(replay.idempotentReplay());
    assertEquals(travelReceipt.allocations().get(0).id(), replay.allocations().get(0).id());

    // Split-mode mutex: attempting BY_AMOUNT on an invoice already allocated BY_LINE fails 409!
    InvoiceException mutexEx =
        assertThrows(
            InvoiceException.class,
            () ->
                allocationService.reserveForCurrentActor(
                    new ReserveAllocationsCommand(
                        tenant,
                        "zhangsan",
                        "idem-mutex-bad",
                        "app-fin",
                        "form-exp",
                        "EXP-BAD",
                        null,
                        null,
                        null,
                        null,
                        List.of(
                            new AllocationLineRequest(
                                hotel.id(), null, SplitMode.BY_AMOUNT, new BigDecimal("100.00"),
                                null, null, null)))));
    assertEquals(InvoiceErrorCode.INVOICE_SPLIT_MODE_CONFLICT.code(), mutexEx.code());

    // Zhang San shares the hotel invoice with Li Si capped at ¥424.00.
    ShareGrantView grant =
        walletService.createShare(
            hotel.id(),
            new CreateShareGrantRequest(
                ShareTargetType.USER, "lisi", "李四", new BigDecimal("424.00")));
    assertEquals("ACTIVE", grant.grantStatus());

    // Li Si sees it in SHARED wallet and can claim ¥424.00 dining line (non-deductible -> budget 424).
    setTenantActor(tenant, "lisi", false, Set.of());
    InvoicePageView<InvoiceView> sharedWallet =
        walletService.listWallet("SHARED", null, null, null, null, 0, 50);
    assertEquals(1L, sharedWallet.totalElements());

    // Attempting to claim more than share cap (e.g., if cap were exceeded) is blocked.
    setTenantActor(tenant, "zhangsan", false, Set.of());
    walletService.createShare(
        hotel.id(),
        new CreateShareGrantRequest(
            ShareTargetType.USER, "lisi", "李四", new BigDecimal("300.00")));

    setTenantActor(tenant, "lisi", false, Set.of());
    InvoiceException capEx =
        assertThrows(
            InvoiceException.class,
            () ->
                allocationService.reserveForCurrentActor(
                    new ReserveAllocationsCommand(
                        tenant,
                        "lisi",
                        "idem-lisi-overcap",
                        "app-fin",
                        "form-exp",
                        "EXP-002",
                        null,
                        "WF-ENT-001",
                        BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                        null,
                        List.of(
                            new AllocationLineRequest(
                                hotel.id(), diningLineId, SplitMode.BY_LINE, new BigDecimal("424.00"),
                                null, "6601-DINING", "BDG-ENT")))));
    assertEquals(InvoiceErrorCode.INVOICE_SHARE_LIMIT_EXCEEDED.code(), capEx.code());

    // Raise Li Si's cap back to ¥424.00 -> Li Si claims dining line cleanly.
    setTenantActor(tenant, "zhangsan", false, Set.of());
    walletService.createShare(
        hotel.id(),
        new CreateShareGrantRequest(
            ShareTargetType.USER, "lisi", "李四", new BigDecimal("424.00")));

    setTenantActor(tenant, "lisi", false, Set.of());
    ReserveAllocationsReceipt diningReceipt =
        allocationService.reserveForCurrentActor(
            new ReserveAllocationsCommand(
                tenant,
                "lisi",
                "idem-lisi-dining",
                "app-fin",
                "form-exp",
                "EXP-002",
                null,
                "WF-ENT-001",
                BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                null,
                List.of(
                    new AllocationLineRequest(
                        hotel.id(), diningLineId, SplitMode.BY_LINE, new BigDecimal("424.00"),
                        null, "6601-DINING", "BDG-ENT"))));
    assertEquals(new BigDecimal("424.00"), diningReceipt.grossTotal());
    assertEquals(new BigDecimal("0.00"), diningReceipt.deductibleTaxTotal());
    assertEquals(new BigDecimal("424.00"), diningReceipt.expenseBookTotal());

    // Travel workflow approves -> CONSUMED.
    int consumed =
        allocationPort.consumeAllocations(
            new SettleAllocationsCommand(
                tenant, "approver-1", "settle-travel-1", "EXP-001", "WF-TRAVEL-001", "同意报销"));
    assertEquals(1, consumed);
    // Repeat consume is idempotent (0 new transitions).
    assertEquals(
        0,
        allocationPort.consumeAllocations(
            new SettleAllocationsCommand(
                tenant, "approver-1", "settle-travel-1", "EXP-001", "WF-TRAVEL-001", "重复回调")));

    // Revoke Li Si's share grant -> existing RESERVED allocation preserved, new access denied!
    setTenantActor(tenant, "zhangsan", false, Set.of());
    walletService.revokeShare(hotel.id(), grant.id());

    InvoiceTraceabilityView trace = allocationService.traceByInvoice(hotel.id());
    assertTrue(trace.balanced());
    assertEquals(new BigDecimal("636.00"), trace.consumedTotal());
    assertEquals(new BigDecimal("424.00"), trace.reservedTotal());
    assertEquals(new BigDecimal("0.00"), trace.availableTotal());
    assertEquals(2, trace.allocations().size());

    // Li Si can no longer reserve new quota on this invoice after revocation.
    setTenantActor(tenant, "lisi", false, Set.of());
    InvoiceException revokedEx =
        assertThrows(
            InvoiceException.class,
            () ->
                allocationService.reserveForCurrentActor(
                    new ReserveAllocationsCommand(
                        tenant,
                        "lisi",
                        "idem-lisi-after-revoke",
                        "app-fin",
                        "form-exp",
                        "EXP-003",
                        null,
                        null,
                        null,
                        null,
                        List.of(
                            new AllocationLineRequest(
                                hotel.id(), diningLineId, SplitMode.BY_LINE, new BigDecimal("1.00"),
                                null, null, null)))));
    assertEquals(InvoiceErrorCode.INVOICE_ACCESS_DENIED.code(), revokedEx.code());
  }

  @Test
  void threeWaySplitTailAdjustmentReleaseAndConcurrentOverAllocationGuard() throws Exception {
    String tenant = "tenant-split";
    setTenantActor(tenant, "u1", false, Set.of());
    InvoiceView inv100 =
        walletService.createManual(
            new CreateManualInvoiceRequest(
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                "24442000000030000001",
                null,
                null,
                LocalDate.of(2026, 12, 16),
                "测试企业",
                "91110108MA01TEST01",
                "办公耗材供应商",
                "91440300OFFICE0001",
                new BigDecimal("100.00"),
                new BigDecimal("88.50"),
                new BigDecimal("11.50"),
                OwnershipScope.PRIVATE,
                null,
                "office.xml",
                "abc123",
                null,
                true,
                List.of()));

    allocationPort.reserveAllocations(
        new ReserveAllocationsCommand(
            tenant, "u1", "split-1", "app", "form", "REC-1", null, "WF-1",
            BudgetBasis.EXCL_DEDUCTIBLE_TAX, null,
            List.of(
                new AllocationLineRequest(
                    inv100.id(), null, SplitMode.BY_AMOUNT, new BigDecimal("33.33"),
                    null, null, null))));
    allocationPort.reserveAllocations(
        new ReserveAllocationsCommand(
            tenant, "u1", "split-2", "app", "form", "REC-2", null, "WF-2",
            BudgetBasis.EXCL_DEDUCTIBLE_TAX, null,
            List.of(
                new AllocationLineRequest(
                    inv100.id(), null, SplitMode.BY_AMOUNT, new BigDecimal("33.33"),
                    null, null, null))));
    ReserveAllocationsReceipt third =
        allocationPort.reserveAllocations(
            new ReserveAllocationsCommand(
                tenant, "u1", "split-3", "app", "form", "REC-3", null, "WF-3",
                BudgetBasis.EXCL_DEDUCTIBLE_TAX, null,
                List.of(
                    new AllocationLineRequest(
                        inv100.id(), null, SplitMode.BY_AMOUNT, new BigDecimal("33.34"),
                        null, null, null))));

    assertEquals(new BigDecimal("29.50"), third.netTotal());
    assertEquals(new BigDecimal("3.84"), third.taxTotal());
    assertEquals(InvoiceUsageStatus.FULLY_USED, walletService.getInvoice(inv100.id()).usageStatus());

    // Reject workflow 2 -> releases exact 33.33 / 29.50 / 3.83 and restores PARTIALLY_USED.
    int released =
        allocationPort.releaseAllocations(
            new SettleAllocationsCommand(tenant, "approver", "rel-2", "REC-2", "WF-2", "驳回修改"));
    assertEquals(1, released);
    InvoiceView afterRelease = walletService.getInvoice(inv100.id());
    assertEquals(InvoiceUsageStatus.PARTIALLY_USED, afterRelease.usageStatus());
    assertEquals(new BigDecimal("33.33"), afterRelease.availableGross());
    assertEquals(new BigDecimal("29.50"), afterRelease.availableNet());
    assertEquals(new BigDecimal("3.83"), afterRelease.availableTax());

    // Concurrent over-allocation stress check: 2 threads simultaneously request 636 and 600 on 1060.
    // Ordinary employee cannot create ENTERPRISE_POOL invoices; requires invoice.pool.manage.
    setTenantActor(tenant, "u1", false, Set.of("invoice.pool.manage"));
    InvoiceView raceInvoice =
        walletService.createManual(
            new CreateManualInvoiceRequest(
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                "24442000000030000002",
                null,
                null,
                LocalDate.of(2026, 12, 16),
                "测试企业",
                "91110108MA01TEST01",
                "并发测试酒店",
                "91440300RACE000001",
                new BigDecimal("1060.00"),
                new BigDecimal("1000.00"),
                new BigDecimal("60.00"),
                OwnershipScope.ENTERPRISE_POOL,
                null,
                "race.xml",
                "def456",
                null,
                true,
                List.of()));

    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch ready = new CountDownLatch(2);
    CountDownLatch go = new CountDownLatch(1);
    try {
      Future<Boolean> f1 =
          pool.submit(
              () -> {
                ready.countDown();
                go.await();
                try {
                  allocationPort.reserveAllocations(
                      new ReserveAllocationsCommand(
                          tenant, "u1", "race-1", "app", "form", "RACE-1", null, "WF-R1",
                          BudgetBasis.GROSS, null,
                          List.of(
                              new AllocationLineRequest(
                                  raceInvoice.id(), null, SplitMode.BY_AMOUNT,
                                  new BigDecimal("636.00"), null, null, null))));
                  return true;
                } catch (InvoiceException ex) {
                  return false;
                }
              });
      Future<Boolean> f2 =
          pool.submit(
              () -> {
                ready.countDown();
                go.await();
                try {
                  allocationPort.reserveAllocations(
                      new ReserveAllocationsCommand(
                          tenant, "u2", "race-2", "app", "form", "RACE-2", null, "WF-R2",
                          BudgetBasis.GROSS, null,
                          List.of(
                              new AllocationLineRequest(
                                  raceInvoice.id(), null, SplitMode.BY_AMOUNT,
                                  new BigDecimal("600.00"), null, null, null))));
                  return true;
                } catch (InvoiceException ex) {
                  return false;
                }
              });
      ready.await();
      go.countDown();
      boolean r1 = f1.get();
      boolean r2 = f2.get();
      assertTrue(r1 ^ r2, "Exactly one concurrent over-allocation request must succeed");
    } finally {
      pool.shutdownNow();
    }
    InvoiceView raceAfter = walletService.getInvoice(raceInvoice.id());
    assertTrue(raceAfter.reservedGross().compareTo(new BigDecimal("1060.00")) <= 0);
  }

  @Test
  void redFlushCascadeFlagsReservedAllocationsBlocksConsumeAndAlertsConsumedClaims() {
    String tenant = "tenant-redflush";
    setTenantActor(tenant, "u1", false, Set.of());
    // Create invoice ending with 9991 (no autoVerify initially so we simulate "valid first, then red-flushed").
    InvoiceView inv =
        walletService.createManual(
            new CreateManualInvoiceRequest(
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                "24442000000040009991",
                null,
                null,
                LocalDate.of(2026, 12, 16),
                "测试企业",
                "91110108MA01TEST02",
                "风险供应商",
                "91440300RISK000001",
                new BigDecimal("1000.00"),
                new BigDecimal("943.40"),
                new BigDecimal("56.60"),
                OwnershipScope.PRIVATE,
                null,
                "risk.xml",
                "sha9991",
                null,
                false,
                List.of()));

    // Claim 1 (¥400) reserved & already CONSUMED (paid).
    allocationPort.reserveAllocations(
        new ReserveAllocationsCommand(
            tenant, "u1", "rf-1", "app", "form", "REC-PAID", null, "WF-PAID",
            BudgetBasis.GROSS, null,
            List.of(
                new AllocationLineRequest(
                    inv.id(), null, SplitMode.BY_AMOUNT, new BigDecimal("400.00"),
                    null, null, null))));
    allocationPort.consumeAllocations(
        new SettleAllocationsCommand(tenant, "approver", "rf-c1", "REC-PAID", "WF-PAID", "已付款入账"));

    // Claim 2 (¥600) currently RESERVED (in-flight approval).
    allocationPort.reserveAllocations(
        new ReserveAllocationsCommand(
            tenant, "u1", "rf-2", "app", "form", "REC-INFLIGHT", null, "WF-INFLIGHT",
            BudgetBasis.GROSS, null,
            List.of(
                new AllocationLineRequest(
                    inv.id(), null, SplitMode.BY_AMOUNT, new BigDecimal("600.00"),
                    null, null, null))));

    // Pre-payment re-verification discovers RED_FLUSHED via built-in sandbox rule (*9991)!
    InvoiceComplianceReport report =
        allocationPort.prePaymentReverify(tenant, "finance-bot", "REC-INFLIGHT");
    assertEquals("BLOCKED", report.overallLevel());

    // In-flight RESERVED allocation is now RISK_FLAGGED, blocking approval consumption!
    var inflightAllocs = allocationService.traceBySourceRecord("REC-INFLIGHT");
    assertEquals(AllocationStatus.RISK_FLAGGED, inflightAllocs.get(0).allocationStatus());
    InvoiceException blockedConsume =
        assertThrows(
            InvoiceException.class,
            () ->
                allocationPort.consumeAllocations(
                    new SettleAllocationsCommand(
                        tenant, "approver", "rf-c2", "REC-INFLIGHT", "WF-INFLIGHT", "尝试放行")));
    assertEquals(InvoiceErrorCode.INVOICE_RISK_BLOCKED.code(), blockedConsume.code());

    // Risk alert references BOTH REC-PAID (CONSUMED) and REC-INFLIGHT (RESERVED)!
    setTenantActor(tenant, "finance-mgr", true, Set.of());
    InvoicePageView<RiskAlertView> alerts =
        verificationService.listRiskAlerts(RiskAlertStatus.OPEN, RiskAlertType.RED_FLUSHED, 0, 50);
    assertEquals(1L, alerts.totalElements());
    RiskAlertView alert = alerts.content().get(0);
    assertTrue(alert.affectedRecordIds().contains("REC-PAID"));
    assertTrue(alert.affectedRecordIds().contains("REC-INFLIGHT"));
    assertEquals(2, alert.affectedAllocationIds().size());

    // Finance resolves the alert ticket.
    RiskAlertView resolved =
        verificationService.resolveRiskAlert(
            alert.id(), new ResolveRiskAlertRequest(RiskAlertStatus.RESOLVED, "已冲销凭证并向供应商追索"));
    assertEquals(RiskAlertStatus.RESOLVED, resolved.status());
  }

  @Test
  void settingsProvidersAnalyticsAndUninstallGuardWorkEndToEnd() {
    String tenant = "tenant-settings";
    setTenantActor(tenant, "admin", true, Set.of());

    // Auto-seeded default entity and compliance rules work on first access.
    assertFalse(settingsService.listEntities().isEmpty());
    assertNotNull(settingsService.getComplianceRules().id());

    // Create encrypted provider channel, test connection, and set default.
    ProviderConfigView provider =
        settingsService.createProvider(
            new UpsertProviderConfigRequest(
                ProviderScope.TENANT,
                ProviderCategory.VERIFICATION,
                "local-sandbox",
                "本地沙箱验真",
                "BUILTIN_SANDBOX",
                null,
                "app-1",
                "key-1",
                "sk_secret_1234567890",
                false,
                Map.of("env", "test"),
                5000,
                true,
                true));
    assertTrue(provider.hasSecret());
    assertEquals("sk_****7890", provider.maskedSecret());
    assertTrue(provider.defaultProvider());

    ProviderTestResult testRes = settingsService.testProvider(provider.id());
    assertTrue(testRes.success());

    // Create one verified invoice & verify analytics & active reservation counter.
    InvoiceView inv =
        walletService.createManual(
            new CreateManualInvoiceRequest(
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                "24442000000050000001",
                null,
                null,
                LocalDate.of(2026, 12, 16),
                "默认核算主体",
                null,
                "云服务商",
                "91440300CLOUD00001",
                new BigDecimal("106.00"),
                new BigDecimal("100.00"),
                new BigDecimal("6.00"),
                OwnershipScope.PRIVATE,
                null,
                "cloud.xml",
                "shacloud",
                null,
                false,
                List.of()));
    verificationService.verifyInvoice(inv.id(), new VerifyInvoiceRequest(VerifyStage.MANUAL, "local-sandbox"));
    allocationPort.reserveAllocations(
        new ReserveAllocationsCommand(
            tenant, "admin", "set-1", "app", "form", "REC-SET-1", null, null,
            BudgetBasis.EXCL_DEDUCTIBLE_TAX, null,
            List.of(
                new AllocationLineRequest(
                    inv.id(), null, SplitMode.FULL, new BigDecimal("106.00"),
                    null, null, null))));

    assertEquals(1L, allocationPort.countActiveReservations(tenant));
    InvoiceTaxAnalyticsView tax = analyticsPort.evaluateTaxSummary(tenant, "THIS_MONTH");
    assertEquals(1L, tax.invoiceCount());
    assertEquals(new BigDecimal("6.00"), tax.verifiedDeductibleTaxTotal());

    InvoiceComplianceAnalyticsView comp =
        analyticsPort.evaluateComplianceMetrics(tenant, "THIS_MONTH");
    assertEquals(1L, comp.verifiedCount());
    assertEquals(1L, comp.activeReservationCount());

    InvoiceWalletSummaryView summary = analyticsPort.walletSummary(tenant, "admin");
    assertEquals(1L, summary.totalOwnCount());
    assertEquals(1L, summary.fullyUsedCount());
  }

  @Test
  void scheduledRedFlushPatrolFiltersCandidatesFlagsRiskAndDeduplicatesOpenAlerts() {
    String tenant = "tenant-patrol";
    setTenantActor(tenant, "finance-1", true, Set.of());

    // 1. Eligible normal high-value invoice (unverified, >= 5000, recent date).
    final InvoiceView normalHigh =
        walletService.createManual(
            new CreateManualInvoiceRequest(
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                "24442000000060000001",
                null,
                null,
                LocalDate.of(2026, 12, 10),
                "默认核算主体",
                null,
                "正常大额供应商",
                "91440300NORM000001",
                new BigDecimal("8000.00"),
                new BigDecimal("7547.17"),
                new BigDecimal("452.83"),
                OwnershipScope.PRIVATE,
                null,
                "normal.xml",
                "sha-patrol-1",
                null,
                false,
                List.of()));

    // 2. Eligible red-flushed high-value invoice (*9991) with an active reservation.
    InvoiceView redFlushHigh =
        walletService.createManual(
            new CreateManualInvoiceRequest(
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                "24442000000060009991",
                null,
                null,
                LocalDate.of(2026, 12, 12),
                "默认核算主体",
                null,
                "红冲风险供应商",
                "91440300RISK000002",
                new BigDecimal("6000.00"),
                new BigDecimal("5660.38"),
                new BigDecimal("339.62"),
                OwnershipScope.PRIVATE,
                null,
                "risk.xml",
                "sha-patrol-2",
                null,
                false,
                List.of()));
    allocationPort.reserveAllocations(
        new ReserveAllocationsCommand(
            tenant, "finance-1", "patrol-res-1", "app", "form", "REC-PATROL-1", null, "WF-P1",
            BudgetBasis.GROSS, null,
            List.of(
                new AllocationLineRequest(
                    redFlushHigh.id(), null, SplitMode.FULL, new BigDecimal("6000.00"),
                    null, null, null))));

    // 3. Below minAmount threshold (200 < 5000) -> must be excluded.
    walletService.createManual(
        new CreateManualInvoiceRequest(
            InvoiceCategory.DIGITAL_VAT_SPECIAL,
            "24442000000060000002",
            null,
            null,
            LocalDate.of(2026, 12, 12),
            "默认核算主体",
            null,
            "小额供应商",
            "91440300SMALL00001",
            new BigDecimal("200.00"),
            new BigDecimal("188.68"),
            new BigDecimal("11.32"),
            OwnershipScope.PRIVATE,
            null,
            "small.xml",
            "sha-patrol-3",
            null,
            false,
            List.of()));

    // 4. Older than lookback window (2025-01-01) -> must be excluded.
    walletService.createManual(
        new CreateManualInvoiceRequest(
            InvoiceCategory.DIGITAL_VAT_SPECIAL,
            "24442000000060000003",
            null,
            null,
            LocalDate.of(2025, 1, 1),
            "默认核算主体",
            null,
            "历史老旧供应商",
            "91440300OLD0000001",
            new BigDecimal("9000.00"),
            new BigDecimal("8490.57"),
            new BigDecimal("509.43"),
            OwnershipScope.PRIVATE,
            null,
            "old.xml",
            "sha-patrol-4",
            null,
            false,
            List.of()));

    InvoicePatrolExecutionResult result =
        patrolCallbackPort.executeRedFlushPatrol(
            new InvoicePatrolExecutionCommand(
                tenant,
                "job-1",
                "exec-1",
                "{\"lookbackDays\":180,\"minAmount\":\"5000.00\",\"recheckIntervalDays\":7,\"batchSize\":50}"));

    assertEquals(2, result.scannedCount());
    assertEquals(1, result.verifiedCount());
    assertEquals(1, result.riskFlaggedCount());
    assertEquals(1, result.alertsCreatedCount());
    assertEquals(0, result.failedCount());
    assertEquals(InvoiceVerifyStatus.SANDBOX_VERIFIED, walletService.getInvoice(normalHigh.id()).verifyStatus());
    assertEquals(InvoiceVerifyStatus.RED_FLUSHED, walletService.getInvoice(redFlushHigh.id()).verifyStatus());
    assertEquals(
        AllocationStatus.RISK_FLAGGED,
        allocationService.traceBySourceRecord("REC-PATROL-1").get(0).allocationStatus());

    // Re-verifying the red-flushed invoice manually must refresh the existing OPEN alert idempotently!
    verificationService.verifyInvoice(
        redFlushHigh.id(), new VerifyInvoiceRequest(VerifyStage.MANUAL, null));
    InvoicePageView<RiskAlertView> openAlerts =
        verificationService.listRiskAlerts(RiskAlertStatus.OPEN, RiskAlertType.RED_FLUSHED, 0, 50);
    assertEquals(1L, openAlerts.totalElements());
  }

  @Test
  void settleMatchesNullWorkflowReservationAndBackfillsWorkflowInstanceId() {
    String tenant = "tenant-wf-settle";
    setTenantActor(tenant, "u1", false, Set.of());
    InvoiceView inv =
        walletService.createManual(
            new CreateManualInvoiceRequest(
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                "24442000000090001234",
                null,
                null,
                LocalDate.of(2026, 12, 17),
                "测试企业",
                "91110108MA01TEST02",
                "云服务商",
                "91440300CLOUD0001",
                new BigDecimal("636.00"),
                new BigDecimal("600.00"),
                new BigDecimal("36.00"),
                OwnershipScope.PRIVATE,
                null,
                "wf.xml",
                "shawf1234",
                null,
                true,
                List.of()));

    // Reserve prior to workflow start (workflowInstanceId = null, matching FormInvoiceLifecycleCoordinator)
    allocationPort.reserveAllocations(
        new ReserveAllocationsCommand(
            tenant,
            "u1",
            "wf-pre-1",
            "app",
            "form",
            "op:submission:sub-999",
            null,
            null,
            BudgetBasis.EXCL_DEDUCTIBLE_TAX,
            null,
            List.of(
                new AllocationLineRequest(
                    inv.id(), null, SplitMode.FULL, null, null, null, null))));

    // Workflow finishes with instanceId="WF-12345" -> must match null-wf reservation & stamp WF-12345!
    int consumed =
        allocationPort.consumeAllocations(
            new SettleAllocationsCommand(
                tenant, "u1", "wf-con-1", "op:submission:sub-999", "WF-12345", "审批通过核销"));
    assertEquals(1, consumed);
    var allocs = allocationService.traceBySourceRecord("op:submission:sub-999");
    assertEquals(1, allocs.size());
    assertEquals(AllocationStatus.CONSUMED, allocs.get(0).allocationStatus());
    assertEquals("WF-12345", allocs.get(0).workflowInstanceId());
  }

  @Test
  void bindSourceRecordReconcileAllocationsAndOriginalFileArchiveEndToEnd() {
    String tenant = "tenant-reconcile-file";
    setTenantActor(tenant, "zhangsan", false, Set.of());

    byte[] xmlA = buildHotelXml("24442000000091000001").getBytes(StandardCharsets.UTF_8);
    InvoiceView invA =
        walletService
            .uploadAndParse(xmlA, "hotel-a.xml", "application/xml", null, OwnershipScope.PRIVATE, true)
            .savedInvoices()
            .get(0);
    byte[] xmlB = buildHotelXml("24442000000091000002").getBytes(StandardCharsets.UTF_8);
    final InvoiceView invB =
        walletService
            .uploadAndParse(xmlB, "hotel-b.xml", "application/xml", null, OwnershipScope.PRIVATE, true)
            .savedInvoices()
            .get(0);

    // 1. Original file archive is readable by owner, blocked for unauthorized colleague, 404 for manual.
    InvoiceFilePayload fileA = walletService.loadInvoiceFile(invA.id());
    assertEquals("hotel-a.xml", fileA.fileName());
    assertEquals("application/xml", fileA.contentType());
    assertEquals(xmlA.length, fileA.fileSize());
    assertFalse(fileA.inlinePreviewable());

    setTenantActor(tenant, "lisi", false, Set.of());
    InvoiceException denied =
        assertThrows(InvoiceException.class, () -> walletService.loadInvoiceFile(invA.id()));
    assertEquals(InvoiceErrorCode.INVOICE_ACCESS_DENIED.code(), denied.code());

    setTenantActor(tenant, "zhangsan", false, Set.of());
    InvoiceView manual =
        walletService.createManual(
            new CreateManualInvoiceRequest(
                InvoiceCategory.QUOTA,
                "MANUAL-NO-FILE",
                null,
                null,
                LocalDate.of(2026, 12, 18),
                null,
                null,
                "无原件商户",
                null,
                new BigDecimal("50.00"),
                new BigDecimal("50.00"),
                BigDecimal.ZERO,
                OwnershipScope.PRIVATE,
                null,
                null,
                null,
                null,
                false,
                List.of()));
    InvoiceException noFile =
        assertThrows(InvoiceException.class, () -> walletService.loadInvoiceFile(manual.id()));
    assertEquals(InvoiceErrorCode.INVOICE_NOT_FOUND.code(), noFile.code());

    // 2. Reserve with provisional op:key, then bindSourceRecord -> real recordId + billNo + title + claimant.
    String stayLineA = invA.lines().get(0).id();
    ReserveAllocationsReceipt reserved =
        allocationPort.reserveAllocations(
            new ReserveAllocationsCommand(
                tenant,
                "zhangsan",
                "idem-bind-1",
                "app-fin",
                "form-exp",
                "op:sub-bind-1",
                null,
                null,
                BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                null,
                List.of(
                    new AllocationLineRequest(
                        invA.id(), stayLineA, SplitMode.BY_LINE, new BigDecimal("636.00"),
                        null, "6601", "BDG-1"))));
    assertEquals(1, reserved.allocations().size());
    String allocId = reserved.allocations().get(0).id();

    int bound =
        allocationPort.bindSourceRecord(
            new BindSourceRecordCommand(
                tenant,
                "zhangsan",
                List.of(allocId),
                "op:sub-bind-1",
                "rec-real-001",
                "page-exp-001",
                "EXP-2026-0888",
                "上海出差住宿费",
                "张三"));
    assertEquals(1, bound);

    // Traceable by both real recordId AND sourceBillNo!
    List<AllocationView> byRec = allocationService.traceBySourceRecord("rec-real-001");
    assertEquals(1, byRec.size());
    assertEquals("page-exp-001", byRec.get(0).sourcePageId());
    assertEquals("EXP-2026-0888", byRec.get(0).sourceBillNo());
    assertEquals("上海出差住宿费", byRec.get(0).sourceTitle());
    assertEquals("张三", byRec.get(0).claimantDisplayName());
    List<AllocationView> byBillNo = allocationService.traceBySourceRecord("EXP-2026-0888");
    assertEquals(1, byBillNo.size());
    assertEquals("rec-real-001", byBillNo.get(0).sourceRecordId());

    // 3. Reconcile no-op with identical desired item -> replays existing allocation without churn.
    ReserveAllocationsReceipt noop =
        allocationPort.reconcileAllocations(
            new ReconcileAllocationsCommand(
                tenant,
                "zhangsan",
                "idem-reconcile-noop",
                "app-fin",
                "form-exp",
                "page-exp-001",
                "rec-real-001",
                List.of("op:sub-bind-1"),
                "EXP-2026-0888",
                "上海出差住宿费",
                "张三",
                null,
                null,
                BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                null,
                List.of(
                    new AllocationLineRequest(
                        invA.id(), stayLineA, SplitMode.BY_LINE, new BigDecimal("636.00"),
                        null, "6601", "BDG-1"))));
    assertTrue(noop.idempotentReplay());
    assertEquals(allocId, noop.allocations().get(0).id());

    // 4. Reconcile over-quota replacement -> fails atomically and preserves original reservation on invA!
    InvoiceException overQuota =
        assertThrows(
            InvoiceException.class,
            () ->
                allocationPort.reconcileAllocations(
                    new ReconcileAllocationsCommand(
                        tenant,
                        "zhangsan",
                        "idem-reconcile-over",
                        "app-fin",
                        "form-exp",
                        "page-exp-001",
                        "rec-real-001",
                        List.of(),
                        "EXP-2026-0888",
                        "上海出差住宿费",
                        "张三",
                        null,
                        null,
                        BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                        null,
                        List.of(
                            new AllocationLineRequest(
                                invB.id(), null, SplitMode.BY_AMOUNT, new BigDecimal("9999.00"),
                                null, "6601", "BDG-1")))));
    assertEquals(InvoiceErrorCode.INVOICE_QUOTA_EXCEEDED.code(), overQuota.code());
    assertEquals(new BigDecimal("424.00"), walletService.getInvoice(invA.id()).availableGross());
    assertEquals(new BigDecimal("1060.00"), walletService.getInvoice(invB.id()).availableGross());

    // 5. Reconcile swap from invA -> invB full amount -> invA fully released, invB fully reserved!
    ReserveAllocationsReceipt swapped =
        allocationPort.reconcileAllocations(
            new ReconcileAllocationsCommand(
                tenant,
                "zhangsan",
                "idem-reconcile-swap",
                "app-fin",
                "form-exp",
                "page-exp-001",
                "rec-real-001",
                List.of(),
                "EXP-2026-0888",
                "上海出差住宿费",
                "张三",
                null,
                null,
                BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                null,
                List.of(
                    new AllocationLineRequest(
                        invB.id(), null, SplitMode.FULL, null, null, "6601", "BDG-1"))));
    assertFalse(swapped.idempotentReplay());
    assertEquals(new BigDecimal("1060.00"), swapped.grossTotal());
    assertEquals(new BigDecimal("1060.00"), walletService.getInvoice(invA.id()).availableGross());
    assertEquals(InvoiceUsageStatus.UNUSED, walletService.getInvoice(invA.id()).usageStatus());
    assertEquals(new BigDecimal("0.00"), walletService.getInvoice(invB.id()).availableGross());
    assertEquals(InvoiceUsageStatus.FULLY_USED, walletService.getInvoice(invB.id()).usageStatus());
    assertEquals("EXP-2026-0888", swapped.allocations().get(0).sourceBillNo());

    // 6. Consume invB allocation -> subsequent reconcile attempt MUST fail with 409 INVOICE_IN_USE!
    int consumed =
        allocationPort.consumeAllocations(
            new SettleAllocationsCommand(
                tenant, "zhangsan", "idem-con-reconcile", "rec-real-001", "WF-REC-1", "核销"));
    assertEquals(1, consumed);
    InvoiceException consumedErr =
        assertThrows(
            InvoiceException.class,
            () ->
                allocationPort.reconcileAllocations(
                    new ReconcileAllocationsCommand(
                        tenant,
                        "zhangsan",
                        "idem-reconcile-after-consume",
                        "app-fin",
                        "form-exp",
                        "page-exp-001",
                        "rec-real-001",
                        List.of(),
                        "EXP-2026-0888",
                        "上海出差住宿费",
                        "张三",
                        null,
                        null,
                        BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                        null,
                        List.of())));
    assertEquals(InvoiceErrorCode.INVOICE_IN_USE.code(), consumedErr.code());
  }

  private static String buildHotelXml(final String invoiceNo) {
    return """
        <?xml version="1.0" encoding="UTF-8"?>
        <EInvoice>
          <Header>
            <EIid>%s</EIid>
            <InvoiceTypeCode>81</InvoiceTypeCode>
          </Header>
          <EInvoiceData>
            <SellerInformation>
              <SellerIdNum>91440300MA5HOTEL01</SellerIdNum>
              <SellerName>深圳某某大酒店有限公司</SellerName>
            </SellerInformation>
            <BuyerInformation>
              <BuyerIdNum>91110108MA01CORP99</BuyerIdNum>
              <BuyerName>北京简单点科技有限公司</BuyerName>
            </BuyerInformation>
            <BasicInformation>
              <TotalAmWithoutTax>1000.00</TotalAmWithoutTax>
              <TotalTaxAm>60.00</TotalTaxAm>
              <TotalTax-includedAmount>1060.00</TotalTax-includedAmount>
              <IssueTime>2026-12-15 14:20:00</IssueTime>
            </BasicInformation>
            <IssuItemInformation>
              <ItemName>*住宿服务*标准间住宿费</ItemName>
              <Amount>600.00</Amount>
              <TaxRate>6%%</TaxRate>
              <ComTaxAm>36.00</ComTaxAm>
            </IssuItemInformation>
            <IssuItemInformation>
              <ItemName>*餐饮服务*商务晚餐</ItemName>
              <Amount>400.00</Amount>
              <TaxRate>6%%</TaxRate>
              <ComTaxAm>24.00</ComTaxAm>
            </IssuItemInformation>
          </EInvoiceData>
        </EInvoice>
        """
        .formatted(invoiceNo);
  }

  private static void setTenantActor(
      final String tenantId,
      final String userId,
      final boolean admin,
      final Set<String> authorities) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setIsAdministrator(admin);
    ctx.setActorRole(
        admin ? AuthorizationActorRole.TENANT_ADMIN : AuthorizationActorRole.TENANT_MEMBER);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-User-Name", userId));
    ctx.setResources(authorities);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }
}
