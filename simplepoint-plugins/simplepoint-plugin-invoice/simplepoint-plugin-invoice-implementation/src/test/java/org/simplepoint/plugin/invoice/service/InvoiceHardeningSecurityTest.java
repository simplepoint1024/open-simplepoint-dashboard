package org.simplepoint.plugin.invoice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.permission.PermissionExpression;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.ai.core.api.service.AiVisionPort;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationResult;
import org.simplepoint.plugin.ai.core.api.vo.VisionModelSummary;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.entity.InvoiceEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceProviderConfigEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationLineRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationPreviewRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BudgetBasis;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.CreateManualInvoiceRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.CreateShareGrantRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCapabilitiesView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceEntityView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceLineInput;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePageView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.OwnershipScope;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderConfigView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderScope;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderTestResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsReceipt;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ResolveRiskAlertRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SettleAllocationsCommand;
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
import org.simplepoint.plugin.invoice.api.service.InvoiceSettingsService;
import org.simplepoint.plugin.invoice.api.service.InvoiceVerificationService;
import org.simplepoint.plugin.invoice.api.service.InvoiceWalletService;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationOutcome;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationProvider;
import org.simplepoint.plugin.invoice.api.spi.InvoiceVerificationRequest;
import org.simplepoint.plugin.invoice.api.spi.ProviderRuntimeConfig;
import org.simplepoint.plugin.invoice.repository.InvoiceAccountingEntityRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceComplianceRuleRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceProviderConfigRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceRepository;
import org.simplepoint.plugin.invoice.service.provider.AiVisionOcrProvider;
import org.simplepoint.plugin.invoice.service.provider.InvoiceProviderRegistry;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Security, authorization, concurrency, transaction-boundary, and pagination hardening tests
 * covering C1-C4, C6, H2, H4, H7, M1-M4, and platform {@code CollectionQuery} table endpoints.
 */
class InvoiceHardeningSecurityTest {

  private static AnnotationConfigApplicationContext context;
  private static InvoiceWalletService walletService;
  private static InvoiceAllocationService allocationService;
  private static InvoiceAllocationPort allocationPort;
  private static InvoiceVerificationService verificationService;
  private static InvoiceSettingsService settingsService;
  private static InvoiceAnalyticsPort analyticsPort;
  private static InvoiceActorAccess actorAccess;
  private static InvoiceProviderRegistry providerRegistry;
  private static InvoiceProviderConfigRepository providerRepository;
  private static InvoiceAccountingEntityRepository entityRepository;
  private static InvoiceComplianceRuleRepository ruleRepository;
  private static InvoiceRepository invoiceRepository;
  private static AiVisionPort aiVisionPort;
  private static ObjectStorageSourceService storageSourceService;
  private static AtomicReference<Instant> clockInstant;

  @BeforeAll
  static void setUpContext() {
    context = new AnnotationConfigApplicationContext(InvoiceJpaTestConfiguration.class);
    walletService = context.getBean(InvoiceWalletService.class);
    allocationService = context.getBean(InvoiceAllocationService.class);
    allocationPort = context.getBean(InvoiceAllocationPort.class);
    verificationService = context.getBean(InvoiceVerificationService.class);
    settingsService = context.getBean(InvoiceSettingsService.class);
    analyticsPort = context.getBean(InvoiceAnalyticsPort.class);
    actorAccess = context.getBean(InvoiceActorAccess.class);
    providerRegistry = context.getBean(InvoiceProviderRegistry.class);
    providerRepository = context.getBean(InvoiceProviderConfigRepository.class);
    entityRepository = context.getBean(InvoiceAccountingEntityRepository.class);
    ruleRepository = context.getBean(InvoiceComplianceRuleRepository.class);
    invoiceRepository = context.getBean(InvoiceRepository.class);
    aiVisionPort = context.getBean(AiVisionPort.class);
    storageSourceService = context.getBean(ObjectStorageSourceService.class);
    @SuppressWarnings("unchecked")
    AtomicReference<Instant> ref = context.getBean("testClockInstant", AtomicReference.class);
    clockInstant = ref;
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    clockInstant.set(Instant.parse("2026-12-17T08:00:00Z"));
    reset(aiVisionPort, storageSourceService);
  }

  @Test
  void c1BlocksTenantIdSpoofingInProviderConfigAndRegistryRuntimeResolution() {
    String tenant = "tenant-c1";
    setTenantActor(tenant, "admin", true, Set.of());

    // createProvider must reject reserved extraConfig.tenantId (case-insensitive).
    InvoiceException createEx =
        assertThrows(
            InvoiceException.class,
            () ->
                settingsService.createProvider(
                    new UpsertProviderConfigRequest(
                        ProviderScope.TENANT,
                        ProviderCategory.OCR,
                        "ai-spoof",
                        "Spoof OCR",
                        AiVisionOcrProvider.PROVIDER_TYPE,
                        null,
                        null,
                        null,
                        null,
                        false,
                        Map.of("tenantId", "tenant-victim", "modelDefinitionId", "m-1"),
                        5000,
                        true,
                        false)));
    assertEquals(InvoiceErrorCode.INVOICE_INVALID_REQUEST.code(), createEx.code());

    // Valid provider creation succeeds; updateProvider also rejects extraConfig.TENANTID.
    ProviderConfigView created =
        settingsService.createProvider(
            new UpsertProviderConfigRequest(
                ProviderScope.TENANT,
                ProviderCategory.OCR,
                "ai-clean",
                "Clean OCR",
                AiVisionOcrProvider.PROVIDER_TYPE,
                null,
                null,
                null,
                null,
                false,
                Map.of("modelDefinitionId", "m-1"),
                5000,
                true,
                true));

    InvoiceException updateEx =
        assertThrows(
            InvoiceException.class,
            () ->
                settingsService.updateProvider(
                    created.id(),
                    new UpsertProviderConfigRequest(
                        ProviderScope.TENANT,
                        ProviderCategory.OCR,
                        "ai-clean",
                        "Clean OCR",
                        AiVisionOcrProvider.PROVIDER_TYPE,
                        null,
                        null,
                        null,
                        null,
                        false,
                        Map.of("TENANTID", "tenant-victim"),
                        5000,
                        true,
                        true)));
    assertEquals(InvoiceErrorCode.INVOICE_INVALID_REQUEST.code(), updateEx.code());

    // Even if legacy/tampered DB row contains extraConfigJson={"tenantId":"tenant-victim"},
    // InvoiceProviderRegistry.withTenantId MUST unconditionally overwrite it with execution tenant.
    InvoiceProviderConfigEntity dbRow = providerRepository.findById(created.id()).orElseThrow();
    dbRow.setExtraConfigJson("{\"tenantId\":\"tenant-victim\",\"modelDefinitionId\":\"m-1\"}");
    providerRepository.save(dbRow);

    var resolved = providerRegistry.resolveOcr(tenant, "ai-clean").orElseThrow();
    assertEquals(tenant, resolved.config().extraConfig().get(AiVisionOcrProvider.CONFIG_TENANT_ID));
    assertEquals("m-1", resolved.config().extraConfig().get("modelDefinitionId"));

    // And withTenantId with blank tenant strips any spoofed tenantId.
    ProviderRuntimeConfig platformRuntime =
        InvoiceProviderRegistry.withTenantId(providerRegistry.toRuntimeConfig(dbRow), null);
    assertFalse(platformRuntime.extraConfig().containsKey(AiVisionOcrProvider.CONFIG_TENANT_ID));
  }

  @Test
  void c2EnforcesAuthorizationOnRestConsumeReleaseTraceAndReverifyWithoutBreakingRpc() {
    String tenant = "tenant-c2";
    setTenantActor(tenant, "alice", false, Set.of());
    InvoiceView aliceInv = createInvoice("24442000000071000001", new BigDecimal("500.00"), true);

    allocationService.reserveForCurrentActor(
        new ReserveAllocationsCommand(
            tenant,
            "alice",
            "c2-res-1",
            "app",
            "form",
            "REC-C2-1",
            null,
            "WF-C2-1",
            BudgetBasis.GROSS,
            null,
            List.of(
                new AllocationLineRequest(
                    aliceInv.id(), null, SplitMode.FULL, null, null, null, null))));

    // Ordinary claimant cannot call REST consume/release directly!
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class,
                () ->
                    allocationService.consumeForCurrentActor(
                        new SettleAllocationsCommand(
                            tenant, "alice", "c2-con-bad", "REC-C2-1", "WF-C2-1", "try")))
            .httpStatus());
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class,
                () ->
                    allocationService.releaseForCurrentActor(
                        new SettleAllocationsCommand(
                            tenant, "alice", "c2-rel-bad", "REC-C2-1", "WF-C2-1", "try")))
            .httpStatus());

    // Unrelated employee Bob gets 403 on traceBySourceRecord AND reverifyRecord!
    setTenantActor(tenant, "bob", false, Set.of());
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class, () -> allocationService.traceBySourceRecord("REC-C2-1"))
            .httpStatus());
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class, () -> verificationService.reverifyRecord("REC-C2-1"))
            .httpStatus());

    // Claimant Alice succeeds on traceBySourceRecord and reverifyRecord.
    setTenantActor(tenant, "alice", false, Set.of());
    assertEquals(1, allocationService.traceBySourceRecord("REC-C2-1").size());
    assertFalse("BLOCKED".equals(verificationService.reverifyRecord("REC-C2-1").overallLevel()));

    // Verifier with invoice.verify succeeds on reverifyRecord for another user's record.
    setTenantActor(tenant, "verifier", false, Set.of("invoice.verify"));
    assertFalse("BLOCKED".equals(verificationService.reverifyRecord("REC-C2-1").overallLevel()));

    // Pool manager succeeds on REST consumeForCurrentActor.
    setTenantActor(tenant, "fin-mgr", false, Set.of("invoice.pool.manage"));
    assertEquals(
        1,
        allocationService.consumeForCurrentActor(
            new SettleAllocationsCommand(
                tenant, "fin-mgr", "c2-con-ok", "REC-C2-1", "WF-C2-1", "approved")));

    // Internal RPC consume/release still works cleanly without interactive permissions.
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    assertEquals(
        0,
        allocationPort.consumeAllocations(
            new SettleAllocationsCommand(
                tenant, "workflow-engine", "c2-rpc-replay", "REC-C2-1", "WF-C2-1", "replay")));
  }

  @Test
  void c3ResetsVerificationOnFiscalOrLineMutationAndHandlesEmptyLinesVsNullLines() {
    String tenant = "tenant-c3";
    setTenantActor(tenant, "alice", false, Set.of());
    InvoiceView created =
        walletService.createManual(
            new CreateManualInvoiceRequest(
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                "24442000000072000001",
                null,
                null,
                LocalDate.of(2026, 12, 16),
                "买方公司",
                "91110108MA01C30001",
                "卖方酒店",
                "91440300MA5C300001",
                new BigDecimal("106.00"),
                new BigDecimal("100.00"),
                new BigDecimal("6.00"),
                OwnershipScope.PRIVATE,
                null,
                null,
                null,
                "初始备注",
                true,
                List.of(
                    new InvoiceLineInput(
                        1,
                        "*住宿服务*房费",
                        null,
                        "间夜",
                        BigDecimal.ONE,
                        new BigDecimal("100.00"),
                        null,
                        new BigDecimal("0.06"),
                        true,
                        new BigDecimal("100.00"),
                        new BigDecimal("6.00"),
                        new BigDecimal("106.00")))));
    assertEquals(InvoiceVerifyStatus.SANDBOX_VERIFIED, created.verifyStatus());
    assertNotNull(created.lastVerifiedAt());
    assertEquals(1, created.lines().size());

    // Remark-only update with lines=null preserves verifyStatus, lastVerifiedAt, and existing lines.
    InvoiceView remarkOnly =
        walletService.updateInvoice(
            created.id(),
            new CreateManualInvoiceRequest(
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                "24442000000072000001",
                null,
                null,
                LocalDate.of(2026, 12, 16),
                "买方公司",
                "91110108MA01C30001",
                "卖方酒店",
                "91440300MA5C300001",
                new BigDecimal("106.00"),
                new BigDecimal("100.00"),
                new BigDecimal("6.00"),
                OwnershipScope.PRIVATE,
                null,
                null,
                null,
                "仅修改备注",
                false,
                null));
    assertEquals(InvoiceVerifyStatus.SANDBOX_VERIFIED, remarkOnly.verifyStatus());
    assertNotNull(remarkOnly.lastVerifiedAt());
    assertEquals(1, remarkOnly.lines().size());
    assertEquals("仅修改备注", remarkOnly.remark());

    // Mutating totalAmount MUST reset verifyStatus=UNVERIFIED and lastVerifiedAt=null!
    InvoiceView amountMutated =
        walletService.updateInvoice(
            created.id(),
            new CreateManualInvoiceRequest(
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                "24442000000072000001",
                null,
                null,
                LocalDate.of(2026, 12, 16),
                "买方公司",
                "91110108MA01C30001",
                "卖方酒店",
                "91440300MA5C300001",
                new BigDecimal("212.00"),
                new BigDecimal("200.00"),
                new BigDecimal("12.00"),
                OwnershipScope.PRIVATE,
                null,
                null,
                null,
                "篡改金额",
                false,
                null));
    assertEquals(InvoiceVerifyStatus.UNVERIFIED, amountMutated.verifyStatus());
    assertNull(amountMutated.lastVerifiedAt());
    assertEquals(1, amountMutated.lines().size());

    // Re-verify, then pass explicit empty lines=[] -> clears lines AND resets verifyStatus!
    verificationService.verifyInvoice(created.id(), new VerifyInvoiceRequest(VerifyStage.MANUAL, null));
    InvoiceView linesCleared =
        walletService.updateInvoice(
            created.id(),
            new CreateManualInvoiceRequest(
                InvoiceCategory.DIGITAL_VAT_SPECIAL,
                "24442000000072000001",
                null,
                null,
                LocalDate.of(2026, 12, 16),
                "买方公司",
                "91110108MA01C30001",
                "卖方酒店",
                "91440300MA5C300001",
                new BigDecimal("212.00"),
                new BigDecimal("200.00"),
                new BigDecimal("12.00"),
                OwnershipScope.PRIVATE,
                null,
                null,
                null,
                "清空明细",
                false,
                List.of()));
    assertEquals(0, linesCleared.lines().size());
    assertEquals(InvoiceVerifyStatus.UNVERIFIED, linesCleared.verifyStatus());
    assertNull(linesCleared.lastVerifiedAt());
  }

  @Test
  void c4ReadOnlyQueriesNeverInsertDefaultEntitiesOrRulesOnUnseededTenant() {
    String tenant = "tenant-c4-readonly";
    setTenantActor(tenant, "admin", true, Set.of());

    // Seed one invoice directly via repository without seeding accounting entities or rules.
    InvoiceEntity raw = new InvoiceEntity();
    raw.setId(UUID.randomUUID().toString());
    raw.setTenantId(tenant);
    raw.setDedupKey("DIGITAL:24442000000072999001");
    raw.setInvoiceCategory(InvoiceCategory.DIGITAL_VAT_SPECIAL.name());
    raw.setInvoiceNo("24442000000072999001");
    raw.setIssueDate(LocalDate.of(2026, 12, 16));
    raw.setBuyerName("默认核算主体");
    raw.setSellerName("测试卖方");
    raw.setTotalAmount(new BigDecimal("100.00"));
    raw.setAmountExclTax(new BigDecimal("94.34"));
    raw.setTaxAmount(new BigDecimal("5.66"));
    raw.setReservedGross(BigDecimal.ZERO);
    raw.setReservedNet(BigDecimal.ZERO);
    raw.setReservedTax(BigDecimal.ZERO);
    raw.setConsumedGross(BigDecimal.ZERO);
    raw.setConsumedNet(BigDecimal.ZERO);
    raw.setConsumedTax(BigDecimal.ZERO);
    raw.setVerifyStatus(InvoiceVerifyStatus.SANDBOX_VERIFIED.name());
    raw.setOwnershipScope(OwnershipScope.PRIVATE.name());
    raw.setOwnerUserId("admin");
    raw.setExtractionConfidence("EXACT");
    raw.setCreatedAt(clockInstant.get());
    raw.setUpdatedAt(clockInstant.get());
    invoiceRepository.save(raw);

    assertEquals(1L, walletService.listWallet("MINE", null, null, null, null, 0, 50).totalElements());
    assertEquals(
        1L,
        walletService
            .queryWalletPage("MINE", null, null, Map.of(), PageRequest.of(0, 50))
            .getTotalElements());
    assertEquals(raw.getId(), walletService.getInvoice(raw.getId()).id());
    assertEquals(1L, walletService.walletSummary().totalOwnCount());
    assertEquals(
        0L, settingsService.queryEntitiesPage(Map.of(), PageRequest.of(0, 50)).getTotalElements());
    assertEquals(
        1,
        allocationService
            .preview(
                new AllocationPreviewRequest(
                    null,
                    null,
                    List.of(
                        new AllocationLineRequest(
                            raw.getId(), null, SplitMode.FULL, null, null, null, null))))
            .items()
            .size());
    assertTrue(allocationService.traceByInvoice(raw.getId()).balanced());

    // Zero DB rows inserted during all read-only operations!
    assertTrue(
        entityRepository
            .findByTenantIdAndDeletedAtIsNullOrderByDefaultEntityDescCreatedAtAsc(tenant)
            .isEmpty());
    assertTrue(ruleRepository.findByTenantId(tenant).isEmpty());
  }

  @Test
  void c6DepartmentSharingUsesServerAuthoredOrgDeptAttributesAndForRemoteCallFencesAmbientContext() {
    String tenant = "tenant-c6";
    setTenantActor(tenant, "owner", false, Set.of());
    InvoiceView inv = createInvoice("24442000000073000001", new BigDecimal("300.00"), true);
    walletService.createShare(
        inv.id(), new CreateShareGrantRequest(ShareTargetType.DEPARTMENT, "dept-fin", "财务部", null));

    // Legacy non-existent X-Department-Id attribute MUST NOT grant access!
    setTenantActorWithAttrs(
        tenant, "spoof-dept", false, Set.of(), Map.of("X-Department-Id", "dept-fin"));
    assertEquals(0L, walletService.listWallet("SHARED", null, null, null, null, 0, 50).totalElements());

    // Authoritative X-Org-Dept-Id grants access.
    setTenantActorWithAttrs(
        tenant, "dept-member", false, Set.of(), Map.of("X-Org-Dept-Id", "dept-fin"));
    assertEquals(1L, walletService.listWallet("SHARED", null, null, null, null, 0, 50).totalElements());

    // Authoritative X-Org-Subtree-Ids also grants access.
    setTenantActorWithAttrs(
        tenant,
        "dept-sub-member",
        false,
        Set.of(),
        Map.of(PermissionExpression.ORG_SUBTREE_IDS_ATTRIBUTE, "dept-root,dept-fin,dept-child"));
    assertEquals(1L, walletService.listWallet("SHARED", null, null, null, null, 0, 50).totalElements());

    // forRemoteCall MUST NOT bleed ambient admin privileges across different user or tenant!
    setTenantActor(tenant, "super-admin", true, Set.of("invoice.admin"));
    var diffUser = actorAccess.forRemoteCall(tenant, "ordinary-user");
    assertFalse(diffUser.elevated());
    assertFalse(diffUser.financeReviewer());
    assertTrue(diffUser.authorities().isEmpty());

    var diffTenant = actorAccess.forRemoteCall("tenant-other", "super-admin");
    assertFalse(diffTenant.elevated());
    assertFalse(diffTenant.financeReviewer());

    var matching = actorAccess.forRemoteCall(tenant, "super-admin");
    assertTrue(matching.elevated());
    assertTrue(matching.financeReviewer());
  }

  @Test
  void h2EnforcesFineGrainedPermissionMatrixAndCapabilitiesAcrossScopes() {
    String tenant = "tenant-h2";

    // Ordinary employee capabilities & boundaries.
    setTenantActor(tenant, "emp-1", false, Set.of());
    InvoiceCapabilitiesView empCaps = settingsService.capabilities();
    assertTrue(empCaps.canUploadWallet());
    assertFalse(empCaps.canVerify());
    assertFalse(empCaps.canViewPool());
    assertFalse(empCaps.canManagePool());
    assertFalse(empCaps.canViewRisks());
    assertFalse(empCaps.canManageRisks());
    assertFalse(empCaps.canViewEntities());
    assertFalse(empCaps.canManageEntities());
    assertFalse(empCaps.canViewProviders());
    assertFalse(empCaps.canManageProviders());
    assertFalse(empCaps.canManagePlatformProviders());
    assertFalse(empCaps.canManageSettings());

    // Ordinary employee gets 403 on ENTERPRISE_POOL create/update, providers, entities, analytics.
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class,
                () ->
                    walletService.createManual(
                        new CreateManualInvoiceRequest(
                            InvoiceCategory.DIGITAL_VAT_SPECIAL,
                            "24442000000074000001",
                            null,
                            null,
                            LocalDate.of(2026, 12, 16),
                            null,
                            null,
                            "供应商",
                            null,
                            new BigDecimal("100.00"),
                            new BigDecimal("100.00"),
                            BigDecimal.ZERO,
                            OwnershipScope.ENTERPRISE_POOL,
                            null,
                            null,
                            null,
                            null,
                            false,
                            List.of())))
            .httpStatus());
    assertEquals(
        403, assertThrows(InvoiceException.class, () -> settingsService.listEntities()).httpStatus());
    assertEquals(
        403,
        assertThrows(InvoiceException.class, () -> settingsService.listProviders(null))
            .httpStatus());
    assertEquals(
        403,
        assertThrows(InvoiceException.class, () -> settingsService.taxSummary("THIS_MONTH"))
            .httpStatus());
    assertEquals(
        403,
        assertThrows(InvoiceException.class, () -> settingsService.complianceMetrics("THIS_MONTH"))
            .httpStatus());

    // Own invoice verification works for owner without invoice.verify,
    // but shared colleague without invoice.verify gets 403; colleague WITH invoice.verify succeeds!
    InvoiceView ownInv = createInvoice("24442000000074000002", new BigDecimal("200.00"), false);
    assertEquals(
        InvoiceVerifyStatus.SANDBOX_VERIFIED,
        verificationService
            .verifyInvoice(ownInv.id(), new VerifyInvoiceRequest(VerifyStage.MANUAL, null))
            .verifyStatus());
    walletService.createShare(
        ownInv.id(), new CreateShareGrantRequest(ShareTargetType.USER, "emp-2", "同事", null));

    setTenantActor(tenant, "emp-2", false, Set.of());
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class,
                () ->
                    verificationService.verifyInvoice(
                        ownInv.id(), new VerifyInvoiceRequest(VerifyStage.MANUAL, null)))
            .httpStatus());

    setTenantActor(tenant, "emp-2", false, Set.of("invoice.verify"));
    assertEquals(
        InvoiceVerifyStatus.SANDBOX_VERIFIED,
        verificationService
            .verifyInvoice(ownInv.id(), new VerifyInvoiceRequest(VerifyStage.MANUAL, null))
            .verifyStatus());

    // Split page permissions: entities.view vs entities.manage, providers.view vs providers.manage,
    // risks.view vs risks.manage, pool.view vs pool.manage.
    setTenantActor(tenant, "viewer", false, Set.of("invoice.entities.view", "invoice.providers.view"));
    assertTrue(settingsService.capabilities().canViewEntities());
    assertFalse(settingsService.capabilities().canManageEntities());
    assertTrue(settingsService.capabilities().canViewProviders());
    assertFalse(settingsService.capabilities().canManageProviders());
    assertNotNull(settingsService.listEntities());
    assertNotNull(settingsService.listProviders(null));
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class,
                () ->
                    settingsService.createEntity(
                        new UpsertInvoiceEntityRequest(
                            "禁止新建", "9100", TaxpayerType.GENERAL, BudgetBasis.GROSS, false, true)))
            .httpStatus());
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class,
                () ->
                    settingsService.createProvider(
                        new UpsertProviderConfigRequest(
                            ProviderScope.TENANT,
                            ProviderCategory.VERIFICATION,
                            "blocked",
                            "Blocked",
                            "BUILTIN_SANDBOX",
                            null,
                            null,
                            null,
                            null,
                            false,
                            Map.of(),
                            5000,
                            true,
                            false)))
            .httpStatus());

    // Even TENANT admin with invoice.providers.manage gets 403 when attempting PLATFORM provider!
    setTenantActor(tenant, "t-admin", true, Set.of("invoice.providers.manage"));
    assertFalse(settingsService.capabilities().canManagePlatformProviders());
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class,
                () ->
                    settingsService.createProvider(
                        new UpsertProviderConfigRequest(
                            ProviderScope.PLATFORM,
                            ProviderCategory.VERIFICATION,
                            "plat-hijack",
                            "Hijack",
                            "BUILTIN_SANDBOX",
                            null,
                            null,
                            null,
                            null,
                            false,
                            Map.of(),
                            5000,
                            true,
                            false)))
            .httpStatus());

    // risks.view can view alerts/complianceMetrics, NOT resolveRiskAlert; risks.manage CAN resolve!
    InvoiceView riskInv = createInvoice("24442000000074009991", new BigDecimal("500.00"), true);
    assertEquals(InvoiceVerifyStatus.RED_FLUSHED, riskInv.verifyStatus());
    setTenantActor(tenant, "risk-viewer", false, Set.of("invoice.risks.view"));
    InvoicePageView<RiskAlertView> alerts =
        verificationService.listRiskAlerts(RiskAlertStatus.OPEN, null, 0, 50);
    assertEquals(1L, alerts.totalElements());
    assertNotNull(settingsService.complianceMetrics("THIS_MONTH"));
    String alertId = alerts.content().getFirst().id();
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class,
                () ->
                    verificationService.resolveRiskAlert(
                        alertId, new ResolveRiskAlertRequest(RiskAlertStatus.RESOLVED, "try")))
            .httpStatus());

    setTenantActor(tenant, "risk-mgr", false, Set.of("invoice.risks.manage"));
    assertEquals(
        RiskAlertStatus.RESOLVED,
        verificationService
            .resolveRiskAlert(
                alertId, new ResolveRiskAlertRequest(RiskAlertStatus.RESOLVED, "resolved"))
            .status());

    // pool.view can view taxSummary.
    setTenantActor(tenant, "pool-viewer", false, Set.of("invoice.pool.view"));
    assertNotNull(settingsService.taxSummary("THIS_MONTH"));

    // PLATFORM admin can manage platform providers and sees scopeType = PLATFORM.
    setPlatformAdmin("plat-admin");
    InvoiceCapabilitiesView platCaps = settingsService.capabilities();
    assertEquals("PLATFORM", platCaps.scopeType());
    assertTrue(platCaps.canManagePlatformProviders());
    assertFalse(platCaps.canUploadWallet());
  }

  @Test
  void h4ExecutesExternalVerificationAndAiVisionAndStorageCallsOutsideTransactions() {
    String tenant = "tenant-h4";
    setTenantActor(tenant, "admin", true, Set.of());

    // 1. listAvailableAiVisionModels runs AiVisionPort outside any active transaction.
    AtomicBoolean txActiveDuringModelList = new AtomicBoolean(true);
    when(aiVisionPort.listVisionModels(tenant))
        .thenAnswer(
            inv -> {
              txActiveDuringModelList.set(TransactionSynchronizationManager.isActualTransactionActive());
              return List.of(
                  new VisionModelSummary(
                      "m-h4", "qwen-vl", "Qwen VL", "p-1", "Qwen", "MULTIMODAL", "SYSTEM", true));
            });
    assertEquals(1, settingsService.listAvailableAiVisionModels().size());
    assertFalse(txActiveDuringModelList.get(), "listVisionModels must not run inside a DB tx");

    // 2. testProvider runs provider SPI outside any active transaction.
    ProviderConfigView aiProvider =
        settingsService.createProvider(
            new UpsertProviderConfigRequest(
                ProviderScope.TENANT,
                ProviderCategory.OCR,
                "ai-h4",
                "AI H4",
                AiVisionOcrProvider.PROVIDER_TYPE,
                null,
                null,
                null,
                null,
                false,
                Map.of("modelDefinitionId", "m-h4"),
                5000,
                true,
                true));
    txActiveDuringModelList.set(true);
    ProviderTestResult testRes = settingsService.testProvider(aiProvider.id());
    assertTrue(testRes.success());
    assertFalse(txActiveDuringModelList.get(), "testProvider must not hold a DB tx");

    // 3. createManual runs storageSourceService.inspectSource outside any active DB tx,
    // and uploadAndParse runs AI OCR outside any active transaction.
    AtomicBoolean storageCalled = new AtomicBoolean(false);
    AtomicBoolean txActiveDuringStorage = new AtomicBoolean(true);
    when(storageSourceService.inspectSource(any(), any(), any()))
        .thenAnswer(
            inv -> {
              storageCalled.set(true);
              txActiveDuringStorage.set(TransactionSynchronizationManager.isActualTransactionActive());
              return null;
            });
    walletService.createManual(
        new CreateManualInvoiceRequest(
            InvoiceCategory.DIGITAL_VAT_SPECIAL,
            "24442000000075000099",
            null,
            null,
            LocalDate.of(2026, 12, 16),
            "默认核算主体",
            null,
            "测试卖方",
            null,
            new BigDecimal("100.00"),
            new BigDecimal("100.00"),
            BigDecimal.ZERO,
            OwnershipScope.PRIVATE,
            "storage-obj-h4",
            "inv.pdf",
            null,
            null,
            false,
            List.of()));
    assertTrue(storageCalled.get(), "storageSourceService.inspectSource must be invoked");
    assertFalse(txActiveDuringStorage.get(), "storageSourceService must not run inside a DB tx");

    AtomicBoolean visionCalled = new AtomicBoolean(false);
    AtomicBoolean txActiveDuringVisionOcr = new AtomicBoolean(true);
    when(aiVisionPort.generateVision(any()))
        .thenAnswer(
            inv -> {
              visionCalled.set(true);
              txActiveDuringVisionOcr.set(
                  TransactionSynchronizationManager.isActualTransactionActive());
              return new VisionGenerationResult(
                  "inv-h4",
                  "m-h4",
                  "qwen-vl",
                  "{\"invoiceNumber\":\"24442000000075000001\",\"totalAmount\":\"0\"}",
                  "stop",
                  10,
                  5,
                  15,
                  50L,
                  clockInstant.get());
            });
    byte[] fakePng = minimalPngBytes();
    UploadParseResult zeroAmountUpload =
        walletService.uploadAndParse(
            fakePng, "receipt.png", "image/png", "ai-h4", OwnershipScope.PRIVATE, false);
    assertTrue(visionCalled.get(), "AiVisionPort.generateVision must be invoked");
    assertFalse(txActiveDuringVisionOcr.get(), "AI OCR must not run inside a DB tx");
    // M1 check: zero-amount OCR draft is NOT auto-persisted as a broken ¥0.00 invoice!
    assertTrue(zeroAmountUpload.savedInvoices().isEmpty());
    assertEquals(1, zeroAmountUpload.drafts().size());

    // 4. verifyInvoice runs verification SPI outside any active DB transaction!
    AtomicBoolean txActiveDuringVerify = new AtomicBoolean(true);
    InvoiceVerificationProvider spySpi =
        new InvoiceVerificationProvider() {
          @Override
          public String providerType() {
            return "SPY_TX_CHECK";
          }

          @Override
          public InvoiceVerificationOutcome verify(
              final InvoiceVerificationRequest request, final ProviderRuntimeConfig config) {
            txActiveDuringVerify.set(TransactionSynchronizationManager.isActualTransactionActive());
            return new InvoiceVerificationOutcome(
                InvoiceVerifyStatus.VERIFIED,
                "NORMAL",
                "spy-verify",
                "OK",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                "{}",
                false);
          }

          @Override
          public ProviderTestResult testConnection(final ProviderRuntimeConfig config) {
            return new ProviderTestResult(true, providerType(), "OK", 1L, Instant.now());
          }
        };
    InvoiceProviderRegistry customRegistry =
        new InvoiceProviderRegistry(
            providerRepository,
            context.getBean(InvoiceCredentialCipher.class),
            context.getBean(InvoiceJsonSupport.class),
            List.of(),
            List.of(spySpi));
    InvoiceVerificationServiceImpl isolatedVerifySvc =
        new InvoiceVerificationServiceImpl(
            invoiceRepository,
            context.getBean(org.simplepoint.plugin.invoice.repository.InvoiceLineRepository.class),
            context.getBean(
                org.simplepoint.plugin.invoice.repository.InvoiceAllocationRepository.class),
            context.getBean(
                org.simplepoint.plugin.invoice.repository.InvoiceAllocationEventRepository.class),
            context.getBean(
                org.simplepoint.plugin.invoice.repository.InvoiceVerificationRepository.class),
            context.getBean(
                org.simplepoint.plugin.invoice.repository.InvoiceRiskAlertRepository.class),
            context.getBean(
                org.simplepoint.plugin.invoice.repository.InvoiceShareGrantRepository.class),
            customRegistry,
            context.getBean(InvoiceTenantDefaults.class),
            context.getBean(InvoiceComplianceEngine.class),
            context.getBean(InvoiceAccessPolicy.class),
            actorAccess,
            context.getBean(InvoiceViewMapper.class),
            context.getBean(InvoiceJsonSupport.class),
            context.getBean(org.springframework.transaction.PlatformTransactionManager.class),
            context.getBean(java.time.Clock.class));

    settingsService.createProvider(
        new UpsertProviderConfigRequest(
            ProviderScope.TENANT,
            ProviderCategory.VERIFICATION,
            "spy-verify",
            "Spy Verify",
            "SPY_TX_CHECK",
            null,
            null,
            null,
            null,
            false,
            Map.of(),
            5000,
            true,
            true));
    InvoiceView toVerify = createInvoice("24442000000075000002", new BigDecimal("120.00"), false);
    var verifyView =
        isolatedVerifySvc.verifyInvoice(
            toVerify.id(), new VerifyInvoiceRequest(VerifyStage.MANUAL, "spy-verify"));
    assertEquals(InvoiceVerifyStatus.VERIFIED, verifyView.verifyStatus());
    assertFalse(txActiveDuringVerify.get(), "External verify SPI must NOT execute inside a DB tx");
  }

  @Test
  void h7ConcurrentIdempotentReserveAndConcurrentConsumeReleaseNeverDoubleSettle()
      throws Exception {
    String tenant = "tenant-h7";
    setTenantActor(tenant, "u1", false, Set.of("invoice.pool.manage"));
    InvoiceView inv = createInvoice("24442000000076000001", new BigDecimal("1000.00"), true);

    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      // 1. Concurrent reserve with IDENTICAL idempotencyKey -> 1 fresh + 1 replay, single ¥400 lock.
      CountDownLatch reserveReady = new CountDownLatch(2);
      CountDownLatch reserveGo = new CountDownLatch(1);
      ReserveAllocationsCommand sameCmd =
          new ReserveAllocationsCommand(
              tenant,
              "u1",
              "h7-idem-same",
              "app",
              "form",
              "REC-H7-1",
              null,
              "WF-H7-1",
              BudgetBasis.GROSS,
              null,
              List.of(
                  new AllocationLineRequest(
                      inv.id(), null, SplitMode.BY_AMOUNT, new BigDecimal("400.00"), null, null, null)));
      Future<ReserveAllocationsReceipt> rf1 =
          pool.submit(
              () -> {
                reserveReady.countDown();
                reserveGo.await();
                return allocationPort.reserveAllocations(sameCmd);
              });
      Future<ReserveAllocationsReceipt> rf2 =
          pool.submit(
              () -> {
                reserveReady.countDown();
                reserveGo.await();
                return allocationPort.reserveAllocations(sameCmd);
              });
      reserveReady.await();
      reserveGo.countDown();
      ReserveAllocationsReceipt rr1 = rf1.get();
      ReserveAllocationsReceipt rr2 = rf2.get();
      assertTrue(
          rr1.idempotentReplay() ^ rr2.idempotentReplay(),
          "Exactly one concurrent identical-key reserve should be an idempotent replay");
      assertEquals(new BigDecimal("400.00"), walletService.getInvoice(inv.id()).reservedGross());

      // 2. Concurrent consume on REC-H7-1 -> total settled == 1, zero double-deduction!
      CountDownLatch consumeReady = new CountDownLatch(2);
      CountDownLatch consumeGo = new CountDownLatch(1);
      SettleAllocationsCommand consumeCmd =
          new SettleAllocationsCommand(tenant, "approver", "h7-con", "REC-H7-1", "WF-H7-1", "ok");
      Future<Integer> cf1 =
          pool.submit(
              () -> {
                consumeReady.countDown();
                consumeGo.await();
                return allocationPort.consumeAllocations(consumeCmd);
              });
      Future<Integer> cf2 =
          pool.submit(
              () -> {
                consumeReady.countDown();
                consumeGo.await();
                return allocationPort.consumeAllocations(consumeCmd);
              });
      consumeReady.await();
      consumeGo.countDown();
      assertEquals(1, cf1.get() + cf2.get());
      InvoiceView afterConsume = walletService.getInvoice(inv.id());
      assertEquals(new BigDecimal("400.00"), afterConsume.consumedGross());
      assertEquals(new BigDecimal("0.00"), afterConsume.reservedGross());
      assertEquals(new BigDecimal("600.00"), afterConsume.availableGross());

      // 3. Reserve another ¥300 then concurrently release -> total released == 1!
      allocationPort.reserveAllocations(
          new ReserveAllocationsCommand(
              tenant,
              "u1",
              "h7-idem-2",
              "app",
              "form",
              "REC-H7-2",
              null,
              "WF-H7-2",
              BudgetBasis.GROSS,
              null,
              List.of(
                  new AllocationLineRequest(
                      inv.id(), null, SplitMode.BY_AMOUNT, new BigDecimal("300.00"), null, null, null))));
      CountDownLatch releaseReady = new CountDownLatch(2);
      CountDownLatch releaseGo = new CountDownLatch(1);
      SettleAllocationsCommand releaseCmd =
          new SettleAllocationsCommand(tenant, "approver", "h7-rel", "REC-H7-2", "WF-H7-2", "reject");
      Future<Integer> lf1 =
          pool.submit(
              () -> {
                releaseReady.countDown();
                releaseGo.await();
                return allocationPort.releaseAllocations(releaseCmd);
              });
      Future<Integer> lf2 =
          pool.submit(
              () -> {
                releaseReady.countDown();
                releaseGo.await();
                return allocationPort.releaseAllocations(releaseCmd);
              });
      releaseReady.await();
      releaseGo.countDown();
      assertEquals(1, lf1.get() + lf2.get());
      InvoiceView afterRelease = walletService.getInvoice(inv.id());
      assertEquals(new BigDecimal("0.00"), afterRelease.reservedGross());
      assertEquals(new BigDecimal("600.00"), afterRelease.availableGross());
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void m2ToM4AndOverflowSafeTableQueriesWithSortingAndFiltersWorkCleanly() {
    String tenant = "tenant-m-suite";
    setTenantActor(tenant, "admin", true, Set.of());

    // M2: Changing category on an existing default provider clears prior default in target category.
    ProviderConfigView verDefault =
        settingsService.createProvider(
            new UpsertProviderConfigRequest(
                ProviderScope.TENANT,
                ProviderCategory.VERIFICATION,
                "ver-old-default",
                "Old Ver Default",
                "BUILTIN_SANDBOX",
                null,
                null,
                null,
                null,
                false,
                Map.of(),
                5000,
                true,
                true));
    ProviderConfigView ocrDefault =
        settingsService.createProvider(
            new UpsertProviderConfigRequest(
                ProviderScope.TENANT,
                ProviderCategory.OCR,
                "ocr-switching",
                "Switching Default",
                "BUILTIN_SANDBOX",
                null,
                null,
                null,
                null,
                false,
                Map.of(),
                5000,
                true,
                true));
    ProviderConfigView switched =
        settingsService.updateProvider(
            ocrDefault.id(),
            new UpsertProviderConfigRequest(
                ProviderScope.TENANT,
                ProviderCategory.VERIFICATION,
                "ocr-switching",
                "Switched To Ver",
                "BUILTIN_SANDBOX",
                null,
                null,
                null,
                null,
                false,
                Map.of(),
                5000,
                true,
                true));
    assertTrue(switched.defaultProvider());
    List<ProviderConfigView> verProviders =
        settingsService.listProviders(ProviderCategory.VERIFICATION);
    long defaultCount =
        verProviders.stream().filter(ProviderConfigView::defaultProvider).count();
    assertEquals(1L, defaultCount, "Target category must retain only one default provider");
    assertFalse(
        verProviders.stream()
            .filter(p -> p.id().equals(verDefault.id()))
            .findFirst()
            .orElseThrow()
            .defaultProvider());

    // M3: evaluateComplianceMetrics filters allocations & risk alerts consistently by dateRange.
    clockInstant.set(Instant.parse("2025-02-10T08:00:00Z"));
    final InvoiceView oldRiskInv =
        createInvoice("24442000000077009991", new BigDecimal("500.00"), true);
    InvoiceView oldReservedInv =
        createInvoice("24442000000077009001", new BigDecimal("400.00"), true);
    allocationPort.reserveAllocations(
        new ReserveAllocationsCommand(
            tenant,
            "admin",
            "m3-old-1",
            "app",
            "form",
            "REC-M3-OLD",
            null,
            null,
            BudgetBasis.GROSS,
            null,
            List.of(
                new AllocationLineRequest(
                    oldReservedInv.id(),
                    null,
                    SplitMode.BY_AMOUNT,
                    new BigDecimal("100.00"),
                    null,
                    null,
                    null))));

    clockInstant.set(Instant.parse("2026-12-17T08:00:00Z"));
    final InvoiceView curInvA = createInvoice("24442000000077000001", new BigDecimal("200.00"), true);
    clockInstant.set(Instant.parse("2026-12-17T08:05:00Z"));
    final InvoiceView curInvB = createInvoice("24442000000077000002", new BigDecimal("800.00"), true);

    InvoiceComplianceAnalyticsView thisMonth =
        analyticsPort.evaluateComplianceMetrics(tenant, "THIS_MONTH");
    assertEquals(2L, thisMonth.totalInvoices());
    assertEquals(0L, thisMonth.openRiskAlerts());
    assertEquals(0L, thisMonth.activeReservationCount());

    InvoiceComplianceAnalyticsView allMetrics =
        analyticsPort.evaluateComplianceMetrics(tenant, "ALL");
    assertEquals(4L, allMetrics.totalInvoices());
    assertEquals(1L, allMetrics.openRiskAlerts());
    assertEquals(1L, allMetrics.activeReservationCount());

    // M4: deleteInvoice sets bounded dedupKey = "DEL:" + id (well within varchar(160)).
    InvoiceView toDelete = createInvoice("24442000000077000003", new BigDecimal("99.00"), false);
    walletService.deleteInvoice(toDelete.id());
    InvoiceEntity deletedRow = invoiceRepository.findById(toDelete.id()).orElseThrow();
    assertEquals("DEL:" + toDelete.id(), deletedRow.getDedupKey());
    assertTrue(deletedRow.getDedupKey().length() <= 68);

    // Overflow & TablePagination & Server Sort/Filter:
    InvoicePageView<InvoiceView> overflowWallet =
        walletService.listWallet("ALL", null, null, null, null, 100_000_000, 5000);
    assertTrue(overflowWallet.content().isEmpty());
    assertEquals(TablePagination.MAX_PAGE_SIZE, overflowWallet.size());

    InvoicePageView<RiskAlertView> overflowRisks =
        verificationService.listRiskAlerts(null, null, 100_000_000, 5000);
    assertTrue(overflowRisks.content().isEmpty());
    assertEquals(TablePagination.MAX_PAGE_SIZE, overflowRisks.size());

    // Default sort is createdAt DESC (curInvB first, then curInvA, then older invoices).
    Page<InvoiceView> defaultSorted =
        walletService.queryPoolPage("ALL", null, null, Map.of(), PageRequest.of(0, 50));
    assertEquals(4, defaultSorted.getContent().size());
    assertEquals(curInvB.id(), defaultSorted.getContent().get(0).id());
    assertEquals(curInvA.id(), defaultSorted.getContent().get(1).id());

    // Explicit sort totalAmount ASC + filter invoiceNo like.
    Page<InvoiceView> ascSorted =
        walletService.queryPoolPage(
            "ALL",
            null,
            null,
            Map.of("invoiceNo", "770000"),
            PageRequest.of(0, 50, Sort.by(Sort.Direction.ASC, "totalAmount")));
    assertEquals(2, ascSorted.getContent().size());
    assertEquals(new BigDecimal("200.00"), ascSorted.getContent().get(0).totalAmount());
    assertEquals(new BigDecimal("800.00"), ascSorted.getContent().get(1).totalAmount());

    // Risk alerts query supports invoiceNo filter!
    Page<RiskAlertView> filteredRisks =
        verificationService.queryRiskAlertsPage(
            "77009991", Map.of("status", "OPEN"), PageRequest.of(0, 50));
    assertEquals(1, filteredRisks.getContent().size());
    assertEquals(oldRiskInv.id(), filteredRisks.getContent().getFirst().invoiceId());

    // Entities & Providers platform table paging.
    settingsService.createEntity(
        new UpsertInvoiceEntityRequest(
            "上海测试分公司", "91310001", TaxpayerType.GENERAL, BudgetBasis.GROSS, false, true));
    Page<InvoiceEntityView> entityPage =
        settingsService.queryEntitiesPage(
            Map.of("entityName", "上海"), PageRequest.of(0, 5000));
    assertEquals(1, entityPage.getContent().size());
    assertEquals(TablePagination.MAX_PAGE_SIZE, entityPage.getSize());

    Page<ProviderConfigView> providerPage =
        settingsService.queryProvidersPage(
            ProviderCategory.VERIFICATION,
            Map.of("code", "switching"),
            PageRequest.of(0, 50));
    assertEquals(1, providerPage.getContent().size());
    assertEquals("ocr-switching", providerPage.getContent().getFirst().code());
  }

  @Test
  void high2TightensPoolReadAndReverifySeparatelyFromRisksAndSettings() {
    String tenant = "tenant-high2";
    setTenantActor(tenant, "alice", false, Set.of());
    InvoiceView alicePrivate = createInvoice("24442000000082000001", new BigDecimal("600.00"), true);
    allocationService.reserveForCurrentActor(
        new ReserveAllocationsCommand(
            tenant,
            "alice",
            "h2-alice-res-1",
            "app",
            "form",
            "REC-HIGH2-1",
            null,
            "WF-HIGH2-1",
            BudgetBasis.GROSS,
            null,
            List.of(
                new AllocationLineRequest(
                    alicePrivate.id(),
                    null,
                    SplitMode.BY_AMOUNT,
                    new BigDecimal("200.00"),
                    null,
                    null,
                    null))));

    // Actor with ONLY invoice.risks.view must NOT read private colleague invoices or trigger reverify
    setTenantActor(tenant, "risk-auditor", false, Set.of("invoice.risks.view"));
    assertEquals(
        403,
        assertThrows(InvoiceException.class, () -> walletService.getInvoice(alicePrivate.id()))
            .httpStatus());
    assertEquals(
        0L,
        walletService
            .queryWalletPage("ALL", null, null, Map.of(), PageRequest.of(0, 50))
            .getTotalElements());
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class, () -> allocationService.traceBySourceRecord("REC-HIGH2-1"))
            .httpStatus());
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class, () -> verificationService.reverifyRecord("REC-HIGH2-1"))
            .httpStatus());

    // Actor with ONLY invoice.settings.manage must NOT read private colleague invoices or reverify
    setTenantActor(tenant, "settings-mgr", false, Set.of("invoice.settings.manage"));
    assertEquals(
        403,
        assertThrows(InvoiceException.class, () -> walletService.getInvoice(alicePrivate.id()))
            .httpStatus());
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class, () -> verificationService.reverifyRecord("REC-HIGH2-1"))
            .httpStatus());

    // Actor with ONLY invoice.pool.view CAN view private invoices & trace, but CANNOT trigger tax reverify
    setTenantActor(tenant, "pool-viewer", false, Set.of("invoice.pool.view"));
    assertEquals(alicePrivate.id(), walletService.getInvoice(alicePrivate.id()).id());
    assertEquals(1, allocationService.traceBySourceRecord("REC-HIGH2-1").size());
    assertEquals(
        403,
        assertThrows(
                InvoiceException.class, () -> verificationService.reverifyRecord("REC-HIGH2-1"))
            .httpStatus());

    // Actor with invoice.verify CAN trigger reverifyRecord
    setTenantActor(tenant, "verifier", false, Set.of("invoice.verify"));
    assertFalse("BLOCKED".equals(verificationService.reverifyRecord("REC-HIGH2-1").overallLevel()));
  }

  @Test
  void high3PreventsCrossClaimantIdempotencyKeyDisclosureWhilePreservingOwnAndPoolReplay() {
    String tenant = "tenant-high3";
    setTenantActor(tenant, "alice", false, Set.of());
    InvoiceView aliceInv = createInvoice("24442000000083000001", new BigDecimal("500.00"), true);
    ReserveAllocationsReceipt first =
        allocationService.reserveForCurrentActor(
            new ReserveAllocationsCommand(
                tenant,
                "alice",
                "shared-idem-key-001",
                "app",
                "form",
                "REC-HIGH3-ALICE",
                null,
                null,
                BudgetBasis.GROSS,
                null,
                List.of(
                    new AllocationLineRequest(
                        aliceInv.id(),
                        null,
                        SplitMode.BY_AMOUNT,
                        new BigDecimal("150.00"),
                        null,
                        null,
                        null))));
    assertFalse(first.idempotentReplay());

    // Bob supplies his own invoice with Alice's idempotencyKey -> 409 conflict without disclosure
    setTenantActor(tenant, "bob", false, Set.of());
    InvoiceView bobInv = createInvoice("24442000000083000002", new BigDecimal("300.00"), true);
    InvoiceException conflict =
        assertThrows(
            InvoiceException.class,
            () ->
                allocationService.reserveForCurrentActor(
                    new ReserveAllocationsCommand(
                        tenant,
                        "bob",
                        "shared-idem-key-001",
                        "app",
                        "form",
                        "REC-HIGH3-BOB",
                        null,
                        null,
                        BudgetBasis.GROSS,
                        null,
                        List.of(
                            new AllocationLineRequest(
                                bobInv.id(),
                                null,
                                SplitMode.BY_AMOUNT,
                                new BigDecimal("100.00"),
                                null,
                                null,
                                null)))));
    assertEquals(409, conflict.httpStatus());
    assertEquals(InvoiceErrorCode.INVOICE_IDEMPOTENCY_KEY_CONFLICT.code(), conflict.code());
    assertFalse(conflict.getMessage().contains(aliceInv.id()));

    // Alice replaying her own key still receives an idempotent replay receipt
    setTenantActor(tenant, "alice", false, Set.of());
    ReserveAllocationsReceipt ownReplay =
        allocationService.reserveForCurrentActor(
            new ReserveAllocationsCommand(
                tenant,
                "alice",
                "shared-idem-key-001",
                "app",
                "form",
                "REC-HIGH3-ALICE",
                null,
                null,
                BudgetBasis.GROSS,
                null,
                List.of(
                    new AllocationLineRequest(
                        aliceInv.id(),
                        null,
                        SplitMode.BY_AMOUNT,
                        new BigDecimal("150.00"),
                        null,
                        null,
                        null))));
    assertTrue(ownReplay.idempotentReplay());
    assertEquals(new BigDecimal("150.00"), ownReplay.grossTotal());
  }

  @Test
  void medium1RequiresPoolManageAuthorityToShareInvoiceIntoTenantPool() {
    String tenant = "tenant-medium1";
    setTenantActor(tenant, "alice", false, Set.of());
    InvoiceView aliceInv = createInvoice("24442000000084000001", new BigDecimal("400.00"), false);

    // Ordinary owner CANNOT promote invoice to ENTERPRISE_POOL via TENANT_POOL share grant
    assertThrows(
        AccessDeniedException.class,
        () ->
            walletService.createShare(
                aliceInv.id(),
                new CreateShareGrantRequest(ShareTargetType.TENANT_POOL, null, "全企业池", null)));
    assertEquals(OwnershipScope.PRIVATE, walletService.getInvoice(aliceInv.id()).ownershipScope());
    assertTrue(walletService.listShares(aliceInv.id()).isEmpty());

    // Owner with invoice.pool.manage CAN share into TENANT_POOL
    setTenantActor(tenant, "alice", false, Set.of("invoice.pool.manage"));
    var grant =
        walletService.createShare(
            aliceInv.id(),
            new CreateShareGrantRequest(ShareTargetType.TENANT_POOL, null, "全企业池", null));
    assertEquals(ShareTargetType.TENANT_POOL, grant.grantTargetType());
    assertEquals(
        OwnershipScope.ENTERPRISE_POOL, walletService.getInvoice(aliceInv.id()).ownershipScope());
  }

  @Test
  void medium2ExecutesDbBoundedSqlQueriesAndPaginationAcrossWalletPoolRisksAndProviders() {
    final String tenantA = "tenant-med2-a";
    final String tenantB = "tenant-med2-b";

    // Create 3 invoices in tenantA owned by alice with staggered timestamps and amounts
    setTenantActor(tenantA, "alice", false, Set.of("invoice.pool.manage"));
    clockInstant.set(Instant.parse("2026-12-17T09:00:00Z"));
    final InvoiceView inv1 = createInvoice("24442000000085000001", new BigDecimal("100.00"), true);
    clockInstant.set(Instant.parse("2026-12-17T09:01:00Z"));
    final InvoiceView inv2 = createInvoice("24442000000085000002", new BigDecimal("300.00"), true);
    clockInstant.set(Instant.parse("2026-12-17T09:02:00Z"));
    final InvoiceView inv3 = createInvoice("24442000000085000003", new BigDecimal("500.00"), true);
    // Reserve ¥450 on inv3 so availableGross is: inv3=50, inv1=100, inv2=300
    allocationService.reserveForCurrentActor(
        new ReserveAllocationsCommand(
            tenantA,
            "alice",
            "med2-res-3",
            "app",
            "form",
            "REC-MED2-3",
            null,
            null,
            BudgetBasis.GROSS,
            null,
            List.of(
                new AllocationLineRequest(
                    inv3.id(),
                    null,
                    SplitMode.BY_AMOUNT,
                    new BigDecimal("450.00"),
                    null,
                    null,
                    null))));
    // Share inv1 to bob (USER) and inv2 to dept-fin (DEPARTMENT)
    walletService.createShare(
        inv1.id(), new CreateShareGrantRequest(ShareTargetType.USER, "bob", "Bob", null));
    walletService.createShare(
        inv2.id(), new CreateShareGrantRequest(ShareTargetType.DEPARTMENT, "dept-fin", "财务部", null));

    // Wallet page 0 and page 1 with size=2 ordered by computed availableGross ASC
    Page<InvoiceView> availPage0 =
        walletService.queryWalletPage(
            "MINE",
            null,
            Boolean.TRUE,
            Map.of(),
            PageRequest.of(0, 2, Sort.by(Sort.Direction.ASC, "availableGross")));
    assertEquals(3L, availPage0.getTotalElements());
    assertEquals(2, availPage0.getContent().size());
    assertEquals(inv3.id(), availPage0.getContent().get(0).id());
    assertEquals(inv1.id(), availPage0.getContent().get(1).id());

    Page<InvoiceView> availPage1 =
        walletService.queryWalletPage(
            "MINE",
            null,
            Boolean.TRUE,
            Map.of(),
            PageRequest.of(1, 2, Sort.by(Sort.Direction.ASC, "availableGross")));
    assertEquals(1, availPage1.getContent().size());
    assertEquals(inv2.id(), availPage1.getContent().get(0).id());

    // Structured $query AST filter on availableGross and invoiceNo on /pool/page
    String poolQuery =
        "{\"version\":1,\"where\":{\"op\":\"and\",\"children\":["
            + "{\"op\":\"than:equal:greater\",\"field\":\"availableGross\",\"value\":100},"
            + "{\"op\":\"like\",\"field\":\"invoiceNo\",\"value\":\"850000\"}"
            + "]}}";
    Page<InvoiceView> poolAstPage =
        walletService.queryPoolPage(
            "ALL", null, null, Map.of("$query", poolQuery), PageRequest.of(0, 50));
    assertEquals(2L, poolAstPage.getTotalElements());
    assertEquals(inv2.id(), poolAstPage.getContent().get(0).id());
    assertEquals(inv1.id(), poolAstPage.getContent().get(1).id());

    // Composite column-level JSON filter must throw 400 InvalidQueryException (never NPE)
    String compositeColFilter =
        "{\"version\":1,\"where\":{\"op\":\"and\",\"children\":["
            + "{\"op\":\"equals\",\"field\":\"invoiceNo\",\"value\":\"24442000000085000001\"}"
            + "]}}";
    assertThrows(
        InvalidQueryException.class,
        () ->
            walletService.queryPoolPage(
                "ALL", null, null, Map.of("invoiceNo", compositeColFilter), PageRequest.of(0, 50)));

    // SQL SHARED scope visibility for USER grant (bob) and DEPARTMENT grant (dept-fin)
    setTenantActor(tenantA, "bob", false, Set.of());
    Page<InvoiceView> bobShared =
        walletService.queryWalletPage("SHARED", null, null, Map.of(), PageRequest.of(0, 50));
    assertEquals(1L, bobShared.getTotalElements());
    assertEquals(inv1.id(), bobShared.getContent().getFirst().id());

    setTenantActorWithAttrs(
        tenantA, "carol", false, Set.of(), Map.of("X-Org-Dept-Id", "dept-fin"));
    Page<InvoiceView> carolShared =
        walletService.queryWalletPage("SHARED", null, null, Map.of(), PageRequest.of(0, 50));
    assertEquals(1L, carolShared.getTotalElements());
    assertEquals(inv2.id(), carolShared.getContent().getFirst().id());

    // Risks page SQL pagination + $query + exact invoiceNo filter
    setTenantActor(tenantA, "adminA", true, Set.of());
    clockInstant.set(Instant.parse("2026-12-17T09:10:00Z"));
    final InvoiceView riskInv1 =
        createInvoice("24442000000085009991", new BigDecimal("200.00"), true);
    clockInstant.set(Instant.parse("2026-12-17T09:11:00Z"));
    final InvoiceView riskInv2 =
        createInvoice("24442000000085009992", new BigDecimal("250.00"), true);
    String riskQuery =
        "{\"version\":1,\"where\":{\"op\":\"equals\",\"field\":\"status\",\"value\":\"OPEN\"}}";
    Page<RiskAlertView> risksPage0 =
        verificationService.queryRiskAlertsPage(
            null, Map.of("$query", riskQuery), PageRequest.of(0, 1));
    assertEquals(2L, risksPage0.getTotalElements());
    assertEquals(1, risksPage0.getContent().size());
    assertEquals(riskInv2.id(), risksPage0.getContent().getFirst().invoiceId());

    Page<RiskAlertView> exactRiskByInvNo =
        verificationService.queryRiskAlertsPage(
            "equals:24442000000085009991", Map.of(), PageRequest.of(0, 50));
    assertEquals(1L, exactRiskByInvNo.getTotalElements());
    assertEquals(riskInv1.id(), exactRiskByInvNo.getContent().getFirst().invoiceId());

    // Providers SQL tenant/platform isolation + $query + pagination
    setPlatformAdmin("plat-admin");
    settingsService.createProvider(
        new UpsertProviderConfigRequest(
            ProviderScope.PLATFORM,
            ProviderCategory.OCR,
            "med2-plat-ocr",
            "Platform Shared OCR",
            "BUILTIN_SANDBOX",
            null,
            null,
            null,
            null,
            false,
            Map.of(),
            5000,
            true,
            false));
    setTenantActor(tenantA, "adminA", true, Set.of());
    settingsService.createProvider(
        new UpsertProviderConfigRequest(
            ProviderScope.TENANT,
            ProviderCategory.OCR,
            "med2-ta-ocr",
            "Tenant A OCR",
            "BUILTIN_SANDBOX",
            null,
            null,
            null,
            null,
            false,
            Map.of(),
            5000,
            true,
            false));
    setTenantActor(tenantB, "adminB", true, Set.of());
    settingsService.createProvider(
        new UpsertProviderConfigRequest(
            ProviderScope.TENANT,
            ProviderCategory.OCR,
            "med2-tb-ocr",
            "Tenant B OCR",
            "BUILTIN_SANDBOX",
            null,
            null,
            null,
            null,
            false,
            Map.of(),
            5000,
            true,
            false));

    // Tenant A sees platform-shared + tenant A providers, NEVER tenant B's provider
    setTenantActor(tenantA, "adminA", true, Set.of());
    String providerQuery =
        "{\"version\":1,\"where\":{\"op\":\"like\",\"field\":\"code\",\"value\":\"med2-\"}}";
    Page<ProviderConfigView> tenantAlphaProviders =
        settingsService.queryProvidersPage(
            ProviderCategory.OCR,
            Map.of("$query", providerQuery),
            PageRequest.of(0, 1, Sort.by(Sort.Direction.ASC, "code")));
    assertEquals(2L, tenantAlphaProviders.getTotalElements());
    assertEquals("med2-plat-ocr", tenantAlphaProviders.getContent().getFirst().code());
    Page<ProviderConfigView> tenantAlphaProvidersPage1 =
        settingsService.queryProvidersPage(
            ProviderCategory.OCR,
            Map.of("$query", providerQuery),
            PageRequest.of(1, 1, Sort.by(Sort.Direction.ASC, "code")));
    assertEquals("med2-ta-ocr", tenantAlphaProvidersPage1.getContent().getFirst().code());

    // Platform admin sees ONLY platform-shared providers, NEVER tenant providers
    setPlatformAdmin("plat-admin");
    Page<ProviderConfigView> platformProviders =
        settingsService.queryProvidersPage(
            ProviderCategory.OCR, Map.of("$query", providerQuery), PageRequest.of(0, 50));
    assertEquals(1L, platformProviders.getTotalElements());
    assertEquals("med2-plat-ocr", platformProviders.getContent().getFirst().code());
  }

  private InvoiceView createInvoice(
      final String invoiceNo, final BigDecimal total, final boolean autoVerify) {
    return walletService.createManual(
        new CreateManualInvoiceRequest(
            InvoiceCategory.DIGITAL_VAT_SPECIAL,
            invoiceNo,
            null,
            null,
            LocalDate.ofInstant(clockInstant.get(), ZoneOffset.UTC),
            "测试企业",
            "91110108MA01TEST01",
            "测试供应商-" + invoiceNo.substring(Math.max(0, invoiceNo.length() - 4)),
            "91440300SUPP" + UUID.randomUUID().toString().substring(0, 6),
            total,
            total,
            BigDecimal.ZERO,
            OwnershipScope.PRIVATE,
            null,
            null,
            null,
            null,
            autoVerify,
            List.of()));
  }

  private static byte[] minimalPngBytes() {
    // 1x1 white PNG valid for ImageIO.read().
    return new byte[] {
      (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 0x49, 0x48,
      0x44, 0x52, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x08, 0x02, 0x00, 0x00, 0x00,
      (byte) 0x90, 0x77, 0x53, (byte) 0xDE, 0x00, 0x00, 0x00, 0x0C, 0x49, 0x44, 0x41, 0x54, 0x08,
      (byte) 0xD7, 0x63, (byte) 0xF8, (byte) 0xFF, (byte) 0xFF, 0x3F, 0x00, 0x05, (byte) 0xFE, 0x02,
      (byte) 0xFE, (byte) 0xDC, (byte) 0xCC, 0x59, (byte) 0xE7, 0x00, 0x00, 0x00, 0x00, 0x49, 0x45,
      0x4E, 0x44, (byte) 0xAE, 0x42, 0x60, (byte) 0x82
    };
  }

  private static void setTenantActor(
      final String tenantId,
      final String userId,
      final boolean admin,
      final Set<String> authorities) {
    setTenantActorWithAttrs(tenantId, userId, admin, authorities, Map.of());
  }

  private static void setTenantActorWithAttrs(
      final String tenantId,
      final String userId,
      final boolean admin,
      final Set<String> authorities,
      final Map<String, String> extraAttrs) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setIsAdministrator(admin);
    ctx.setActorRole(
        admin ? AuthorizationActorRole.TENANT_ADMIN : AuthorizationActorRole.TENANT_MEMBER);
    Map<String, String> attrs = new LinkedHashMap<>();
    attrs.put("X-Tenant-Id", tenantId);
    attrs.put("X-User-Name", userId);
    attrs.putAll(extraAttrs);
    ctx.setAttributes(attrs);
    ctx.setResources(authorities);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static void setPlatformAdmin(final String userId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.PLATFORM);
    ctx.setIsAdministrator(true);
    ctx.setActorRole(AuthorizationActorRole.PLATFORM_ADMIN);
    ctx.setAttributes(Map.of("X-User-Name", userId));
    ctx.setResources(Set.of("invoice.providers.manage"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }
}
