package org.simplepoint.plugin.invoice.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AiVisionModelOption;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationPreviewResponse;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BudgetBasis;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ComplianceRuleConfigView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ExtractionConfidence;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCapabilitiesView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceEntityView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceFilePayload;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolScheduleView;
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
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsReceipt;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RuleAction;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ShareGrantView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ShareTargetType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SplitMode;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.TaxpayerType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UploadParseResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerificationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerifyStage;
import org.simplepoint.plugin.invoice.api.service.InvoiceAllocationService;
import org.simplepoint.plugin.invoice.api.service.InvoicePatrolService;
import org.simplepoint.plugin.invoice.api.service.InvoiceSettingsService;
import org.simplepoint.plugin.invoice.api.service.InvoiceVerificationService;
import org.simplepoint.plugin.invoice.api.service.InvoiceWalletService;
import org.simplepoint.plugin.invoice.rest.configuration.InvoiceHttpModule;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InvoiceControllersMockMvcTest {

  private static final Instant NOW = Instant.parse("2026-12-17T08:00:00Z");

  private final ObjectMapper mapper = new ObjectMapper();
  private InvoiceWalletService walletService;
  private InvoiceAllocationService allocationService;
  private InvoiceVerificationService verificationService;
  private InvoiceSettingsService settingsService;
  private InvoicePatrolService patrolService;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    walletService = mock(InvoiceWalletService.class);
    allocationService = mock(InvoiceAllocationService.class);
    verificationService = mock(InvoiceVerificationService.class);
    settingsService = mock(InvoiceSettingsService.class);
    patrolService = mock(InvoicePatrolService.class);
    ObjectProvider<DetailsProviderService> detailsProvider = detailsProvider();
    mockMvc =
        MockMvcBuilders.standaloneSetup(
                new InvoiceWalletController(walletService, detailsProvider),
                new InvoiceAllocationController(allocationService),
                new InvoiceVerificationController(verificationService, detailsProvider),
                new InvoiceSettingsController(settingsService, patrolService, detailsProvider))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .setControllerAdvice(new InvoiceExceptionHandler())
            .build();
  }

  @Test
  void walletControllerCoversUploadManualCrudSummaryAndSharingEndpoints() throws Exception {
    InvoiceView sample = sampleInvoice("inv-1");
    UploadParseResult uploadResult =
        new UploadParseResult(
            false, null, null, null, List.of(sample), List.of(), "sha1", null, "inv.xml", List.of());
    when(walletService.uploadAndParse(any(), any(), any(), any(), any(), anyBoolean()))
        .thenReturn(uploadResult);
    when(walletService.createManual(any())).thenReturn(sample);
    when(walletService.queryWalletPage(any(), any(), any(), any(), any()))
        .thenReturn(new PageImpl<>(List.of(sample), PageRequest.of(0, 50), 1L));
    when(walletService.queryPoolPage(any(), any(), any(), any(), any()))
        .thenReturn(new PageImpl<>(List.of(sample), PageRequest.of(0, 50), 1L));
    when(walletService.getInvoice("inv-1")).thenReturn(sample);
    when(walletService.updateInvoice(eq("inv-1"), any())).thenReturn(sample);
    doNothing().when(walletService).deleteInvoice("inv-1");
    when(walletService.walletSummary())
        .thenReturn(
            new InvoiceWalletSummaryView(
                3, 2, 1, 0, new BigDecimal("1060.00"), 1, new BigDecimal("424.00"), 2, 1));
    ShareGrantView grant =
        new ShareGrantView(
            "g-1", "inv-1", ShareTargetType.USER, "lisi", "李四", new BigDecimal("424.00"),
            "ACTIVE", "zhangsan", NOW, null, null);
    when(walletService.listShares("inv-1")).thenReturn(List.of(grant));
    when(walletService.createShare(eq("inv-1"), any())).thenReturn(grant);
    doNothing().when(walletService).revokeShare("inv-1", "g-1");

    MockMultipartFile xmlFile =
        new MockMultipartFile(
            "file", "inv.xml", "application/xml", "<EInvoice/>".getBytes(StandardCharsets.UTF_8));
    mockMvc
        .perform(multipart("/invoice/wallet/upload").file(xmlFile))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.savedInvoices[0].id").value("inv-1"));

    mockMvc
        .perform(
            post("/invoice/wallet/manual")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"invoiceNo\":\"24442000000012345678\",\"totalAmount\":1060.00}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.availableGross").value(1060.00));

    mockMvc
        .perform(get("/invoice/wallet").param("scope", "MINE").param("page", "0").param("size", "50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1));

    mockMvc
        .perform(get("/invoice/wallet/page").param("scope", "MINE"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("inv-1"));

    mockMvc
        .perform(get("/invoice/pool").param("scope", "ALL"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1));

    mockMvc
        .perform(get("/invoice/pool/page").param("scope", "ALL"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("inv-1"));

    mockMvc
        .perform(get("/invoice/wallet/summary"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sharedWithMeCount").value(1));

    mockMvc
        .perform(get("/invoice/wallet/inv-1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("inv-1"));

    mockMvc
        .perform(
            put("/invoice/wallet/inv-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"totalAmount\":1060.00}"))
        .andExpect(status().isOk());

    mockMvc.perform(delete("/invoice/wallet/inv-1")).andExpect(status().isOk());
    verify(walletService).deleteInvoice("inv-1");

    mockMvc
        .perform(get("/invoice/inv-1/shares"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].grantTargetId").value("lisi"));

    mockMvc
        .perform(
            post("/invoice/inv-1/shares")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"grantTargetType\":\"USER\",\"grantTargetId\":\"lisi\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.grantStatus").value("ACTIVE"));

    mockMvc.perform(delete("/invoice/inv-1/shares/g-1")).andExpect(status().isOk());
    verify(walletService).revokeShare("inv-1", "g-1");

    when(walletService.loadInvoiceFile("inv-1"))
        .thenReturn(
            new InvoiceFilePayload(
                "receipt.pdf",
                "application/pdf",
                4L,
                "%PDF".getBytes(StandardCharsets.UTF_8),
                true));
    mockMvc
        .perform(get("/invoice/wallet/inv-1/file"))
        .andExpect(status().isOk())
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(header().string("Cache-Control", containsString("no-store")))
        .andExpect(header().string("Content-Disposition", containsString("inline")))
        .andExpect(content().contentType("application/pdf"));

    mockMvc
        .perform(get("/invoice/wallet/inv-1/file").param("download", "true"))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition", containsString("attachment")));

    when(walletService.loadInvoiceFile("inv-xml"))
        .thenReturn(
            new InvoiceFilePayload(
                "invoice.xml",
                "application/xml",
                11L,
                "<EInvoice/>".getBytes(StandardCharsets.UTF_8),
                false));
    mockMvc
        .perform(get("/invoice/wallet/inv-xml/file"))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition", containsString("attachment")))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"));
  }

  @Test
  void allocationAndVerificationAndSettingsControllersExposeCompleteRestSurface()
      throws Exception {
    InvoiceView sample = sampleInvoice("inv-1");
    AllocationView alloc =
        new AllocationView(
            "a-1", "t1", "inv-1", "l-1", "idem#0", SplitMode.BY_LINE, "app", "form", "EXP-1",
            "row-1", "wf-1", "u1", "6601", "bdg-1", new BigDecimal("636.00"),
            new BigDecimal("600.00"), new BigDecimal("36.00"), true, new BigDecimal("36.00"),
            BudgetBasis.EXCL_DEDUCTIBLE_TAX, new BigDecimal("600.00"), AllocationStatus.RESERVED,
            "预占", NOW, NOW);

    when(allocationService.preview(any()))
        .thenReturn(
            new AllocationPreviewResponse(
                List.of(), new BigDecimal("636.00"), new BigDecimal("600.00"),
                new BigDecimal("36.00"), new BigDecimal("36.00"), new BigDecimal("600.00"),
                new InvoiceComplianceReport("PASS", List.of()), false));
    when(allocationService.reserveForCurrentActor(any()))
        .thenReturn(
            new ReserveAllocationsReceipt(
                "idem-1", false, List.of(alloc), new BigDecimal("636.00"),
                new BigDecimal("600.00"), new BigDecimal("36.00"), new BigDecimal("36.00"),
                new BigDecimal("600.00"), Map.of("schemaVersion", 1)));
    when(allocationService.consumeForCurrentActor(any())).thenReturn(1);
    when(allocationService.releaseForCurrentActor(any())).thenReturn(1);
    when(allocationService.traceByInvoice("inv-1"))
        .thenReturn(
            new InvoiceTraceabilityView(
                sample, List.of(alloc), List.of(), new BigDecimal("636.00"), BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("424.00"), true, "账目平衡"));
    when(allocationService.traceBySourceRecord("EXP-1")).thenReturn(List.of(alloc));

    mockMvc
        .perform(
            post("/invoice/allocations/preview")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[]}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.grossTotal").value(636.00));

    mockMvc
        .perform(
            post("/invoice/allocations/reserve")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"idempotencyKey\":\"idem-1\",\"sourceRecordId\":\"EXP-1\",\"items\":[]}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fieldSnapshot.schemaVersion").value(1));

    mockMvc
        .perform(
            post("/invoice/allocations/consume")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sourceRecordId\":\"EXP-1\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").value(1));

    mockMvc
        .perform(
            post("/invoice/allocations/release")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sourceRecordId\":\"EXP-1\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").value(1));

    mockMvc
        .perform(get("/invoice/allocations/trace/invoice/inv-1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.balanced").value(true));

    mockMvc
        .perform(get("/invoice/allocations/trace/record/EXP-1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value("a-1"));

    // Verification & risks.
    VerificationView verView =
        new VerificationView(
            "v-1", "inv-1", VerifyStage.MANUAL, null, "builtin-sandbox", "BUILTIN_SANDBOX",
            InvoiceVerifyStatus.SANDBOX_VERIFIED, "NORMAL", true, "通过", "u1", NOW);
    RiskAlertView riskView =
        new RiskAlertView(
            "r-1", "t1", "inv-1", RiskAlertType.RED_FLUSHED, "HIGH", RiskAlertStatus.OPEN,
            "红冲预警", "desc", null, List.of("EXP-1"), List.of("a-1"), null, null, null, NOW, NOW);
    when(verificationService.verifyInvoice(eq("inv-1"), any())).thenReturn(verView);
    when(verificationService.reverifyRecord("EXP-1"))
        .thenReturn(new InvoiceComplianceReport("PASS", List.of()));
    when(verificationService.listVerifications("inv-1")).thenReturn(List.of(verView));
    when(verificationService.queryRiskAlertsPage(any(), any(), any()))
        .thenReturn(new PageImpl<>(List.of(riskView), PageRequest.of(0, 50), 1L));
    when(verificationService.resolveRiskAlert(eq("r-1"), any())).thenReturn(riskView);

    mockMvc
        .perform(post("/invoice/inv-1/verify"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.verifyStatus").value("SANDBOX_VERIFIED"));

    mockMvc
        .perform(post("/invoice/reverify/record/EXP-1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.overallLevel").value("PASS"));

    mockMvc
        .perform(get("/invoice/inv-1/verifications"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].providerType").value("BUILTIN_SANDBOX"));

    mockMvc
        .perform(get("/invoice/risks"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].alertType").value("RED_FLUSHED"));

    mockMvc
        .perform(get("/invoice/risks/page"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("r-1"));

    mockMvc
        .perform(
            post("/invoice/risks/r-1/resolve")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"RESOLVED\",\"resolutionNote\":\"done\"}"))
        .andExpect(status().isOk());

    // Settings, paging & analytics.
    InvoiceEntityView entityView =
        new InvoiceEntityView(
            "e-1", "t1", "测试公司", "911101", TaxpayerType.GENERAL, BudgetBasis.GROSS,
            true, true, NOW, NOW, 0L);
    ComplianceRuleConfigView ruleView =
        new ComplianceRuleConfigView(
            "cr-1", "t1", RuleAction.BLOCK, RuleAction.WARN, true, 180, RuleAction.WARN,
            RuleAction.WARN, RuleAction.WARN, List.of("烟"), RuleAction.WARN, true,
            new BigDecimal("5000.00"), 7, true, BudgetBasis.GROSS, NOW, 0L);
    ProviderConfigView providerView =
        new ProviderConfigView(
            "p-1", ProviderScope.TENANT, "t1", ProviderCategory.VERIFICATION, "sb", "Sandbox",
            "BUILTIN_SANDBOX", null, null, null, null, false, Map.of(), 5000, true, true,
            "SUCCESS", "OK", NOW, NOW, NOW, 0L);

    when(settingsService.capabilities()).thenReturn(fullTenantCaps());
    when(settingsService.listEntities()).thenReturn(List.of(entityView));
    when(settingsService.queryEntitiesPage(any(), any()))
        .thenReturn(new PageImpl<>(List.of(entityView), PageRequest.of(0, 50), 1L));
    when(settingsService.createEntity(any())).thenReturn(entityView);
    when(settingsService.updateEntity(eq("e-1"), any())).thenReturn(entityView);
    doNothing().when(settingsService).deleteEntity("e-1");
    when(settingsService.getComplianceRules()).thenReturn(ruleView);
    when(settingsService.updateComplianceRules(any())).thenReturn(ruleView);
    when(settingsService.listProviders(any())).thenReturn(List.of(providerView));
    when(settingsService.queryProvidersPage(any(), any(), any()))
        .thenReturn(new PageImpl<>(List.of(providerView), PageRequest.of(0, 50), 1L));
    when(settingsService.createProvider(any())).thenReturn(providerView);
    when(settingsService.updateProvider(eq("p-1"), any())).thenReturn(providerView);
    doNothing().when(settingsService).deleteProvider("p-1");
    when(settingsService.testProvider("p-1"))
        .thenReturn(new ProviderTestResult(true, "BUILTIN_SANDBOX", "OK", 1L, NOW));
    when(settingsService.setDefaultProvider("p-1")).thenReturn(providerView);
    when(settingsService.taxSummary("THIS_MONTH"))
        .thenReturn(
            new InvoiceTaxAnalyticsView(
                "t1", "THIS_MONTH", 5, new BigDecimal("5300.00"), new BigDecimal("5000.00"),
                new BigDecimal("300.00"), new BigDecimal("180.00"), new BigDecimal("120.00"),
                Map.of(), Map.of()));
    when(settingsService.complianceMetrics("THIS_MONTH"))
        .thenReturn(
            new InvoiceComplianceAnalyticsView(
                "t1", "THIS_MONTH", 5, 5, new BigDecimal("1.0000"), 0, 2, 1, 0, Map.of()));
    when(settingsService.listAvailableAiVisionModels())
        .thenReturn(
            List.of(
                new AiVisionModelOption(
                    "m-1", "gpt-4o", "GPT-4o Vision", "p-ai", "OpenAI", "MULTIMODAL", "SYSTEM", true)));
    InvoicePatrolScheduleView scheduleView =
        new InvoicePatrolScheduleView(
            true,
            "0 0 2 * * *",
            "Asia/Shanghai",
            180,
            new BigDecimal("5000.00"),
            7,
            100,
            "job-patrol-1",
            "ACTIVE",
            NOW.plusSeconds(3600),
            NOW,
            "上次定时巡检执行成功");
    when(patrolService.getPatrolSchedule()).thenReturn(scheduleView);
    when(patrolService.updatePatrolSchedule(any())).thenReturn(scheduleView);
    when(patrolService.runPatrolNow())
        .thenReturn(new InvoicePatrolExecutionResult(5, 4, 1, 1, 0, "巡检完成"));

    mockMvc
        .perform(get("/invoice/capabilities"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.scopeType").value("TENANT"))
        .andExpect(jsonPath("$.canManagePool").value(true));
    mockMvc.perform(get("/invoice/entities")).andExpect(status().isOk());
    mockMvc
        .perform(get("/invoice/entities/page"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].entityName").value("测试公司"));
    mockMvc
        .perform(post("/invoice/entities").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(put("/invoice/entities/e-1").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isOk());
    mockMvc.perform(delete("/invoice/entities/e-1")).andExpect(status().isOk());
    mockMvc.perform(get("/invoice/compliance-rules")).andExpect(status().isOk());
    mockMvc
        .perform(put("/invoice/compliance-rules").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isOk());
    mockMvc.perform(get("/invoice/providers")).andExpect(status().isOk());
    mockMvc
        .perform(get("/invoice/providers/page"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].code").value("sb"));
    mockMvc
        .perform(post("/invoice/providers").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(put("/invoice/providers/p-1").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isOk());
    mockMvc.perform(delete("/invoice/providers/p-1")).andExpect(status().isOk());
    mockMvc
        .perform(post("/invoice/providers/p-1/test"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true));
    mockMvc
        .perform(post("/invoice/providers/p-1/default"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.defaultProvider").value(true));
    mockMvc
        .perform(get("/invoice/analytics/tax-summary"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.verifiedDeductibleTaxTotal").value(180.00));
    mockMvc
        .perform(get("/invoice/analytics/compliance"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.multiClaimInvoiceCount").value(2));
    mockMvc
        .perform(get("/invoice/providers/ai-vision-models"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].modelDefinitionId").value("m-1"))
        .andExpect(jsonPath("$[0].multimodal").value(true));
    mockMvc
        .perform(get("/invoice/patrol/schedule"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enabled").value(true))
        .andExpect(jsonPath("$.jobId").value("job-patrol-1"));
    mockMvc
        .perform(
            put("/invoice/patrol/schedule")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":true,\"cronExpression\":\"0 0 2 * * *\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"));
    mockMvc
        .perform(post("/invoice/patrol/run-now"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.scannedCount").value(5))
        .andExpect(jsonPath("$.riskFlaggedCount").value(1));
  }

  @Test
  void schemaEndpointsEnforceCapabilitiesAndFilterButtonsByPermissions() throws Exception {
    when(walletService.capabilities()).thenReturn(fullTenantCaps());
    when(verificationService.capabilities()).thenReturn(fullTenantCaps());
    when(settingsService.capabilities()).thenReturn(fullTenantCaps());

    for (String path :
        List.of(
            "/invoice/wallet/schema",
            "/invoice/pool/schema",
            "/invoice/risks/schema",
            "/invoice/entities/schema",
            "/invoice/providers/schema")) {
      mockMvc
          .perform(get(path))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.schema.x-query.maxPageSize").value(500))
          .andExpect(jsonPath("$.buttons").isArray())
          .andExpect(jsonPath("$.buttons.length()").value(org.hamcrest.Matchers.greaterThan(0)));
    }

    // View-only actor sees schemas for permitted pages with zero write buttons, and gets 403 elsewhere.
    InvoiceCapabilitiesView readOnlyViewer =
        new InvoiceCapabilitiesView(
            true, true, true, false, false, false, false, false, true, false, true, false, false,
            false, "TENANT");
    when(walletService.capabilities()).thenReturn(readOnlyViewer);
    when(verificationService.capabilities()).thenReturn(readOnlyViewer);
    when(settingsService.capabilities()).thenReturn(readOnlyViewer);

    mockMvc
        .perform(get("/invoice/pool/schema"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("INVOICE_ACCESS_DENIED"));
    mockMvc
        .perform(get("/invoice/risks/schema"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("INVOICE_ACCESS_DENIED"));
    mockMvc
        .perform(get("/invoice/entities/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons.length()").value(0));
    mockMvc
        .perform(get("/invoice/providers/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.buttons.length()").value(0));
  }

  @Test
  void patrolEndpointsReturn503UnavailableEnvelopeWhenPatrolServiceNotWired() throws Exception {
    MockMvc noPatrolMvc =
        MockMvcBuilders.standaloneSetup(
                new InvoiceSettingsController(settingsService, null, detailsProvider()))
            .setControllerAdvice(new InvoiceExceptionHandler())
            .build();

    noPatrolMvc
        .perform(get("/invoice/patrol/schedule"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("INVOICE_PATROL_UNAVAILABLE"))
        .andExpect(jsonPath("$.messageKey").value("invoice.error.patrolUnavailable"));
  }

  @Test
  void exceptionHandlerMapsSanitizedDomainInvalidAccessConflictAndInternalEnvelopes()
      throws Exception {
    when(allocationService.reserveForCurrentActor(any()))
        .thenThrow(
            new InvoiceException(
                InvoiceErrorCode.INVOICE_QUOTA_EXCEEDED,
                "额度不足",
                Map.of("available", "424.00")));
    mockMvc
        .perform(
            post("/invoice/allocations/reserve")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVOICE_QUOTA_EXCEEDED"))
        .andExpect(jsonPath("$.messageKey").value("invoice.error.quotaExceeded"))
        .andExpect(jsonPath("$.details.available").value("424.00"));

    when(walletService.getInvoice("bad"))
        .thenThrow(new IllegalArgumentException("secret-internal-arg-detail"));
    mockMvc
        .perform(get("/invoice/wallet/bad"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVOICE_INVALID_REQUEST"))
        .andExpect(jsonPath("$.messageKey").value("invoice.error.invalidRequest"))
        .andExpect(content().string(not(containsString("secret-internal-arg-detail"))));

    when(walletService.queryWalletPage(any(), any(), any(), any(), any()))
        .thenThrow(new InvalidQueryException("Unsupported filter: secretColumn"));
    mockMvc
        .perform(get("/invoice/wallet"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVOICE_INVALID_REQUEST"))
        .andExpect(jsonPath("$.messageKey").value("invoice.error.invalidRequest"))
        .andExpect(content().string(not(containsString("secretColumn"))));

    mockMvc
        .perform(
            post("/invoice/wallet/manual")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{malformed-json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVOICE_INVALID_REQUEST"))
        .andExpect(jsonPath("$.messageKey").value("invoice.error.invalidRequest"))
        .andExpect(content().string(not(containsString("JsonParseException"))));

    when(walletService.getInvoice("denied"))
        .thenThrow(new AccessDeniedException("internal-role-check-failed"));
    mockMvc
        .perform(get("/invoice/wallet/denied"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("INVOICE_ACCESS_DENIED"))
        .andExpect(jsonPath("$.messageKey").value("invoice.error.accessDenied"))
        .andExpect(content().string(not(containsString("internal-role-check-failed"))));

    when(walletService.getInvoice("opt")).thenThrow(new OptimisticLockingFailureException("stale"));
    mockMvc
        .perform(get("/invoice/wallet/opt"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVOICE_CONFLICT"));

    when(walletService.createManual(any())).thenThrow(new DataIntegrityViolationException("dup"));
    mockMvc
        .perform(
            post("/invoice/wallet/manual")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVOICE_CONFLICT"));

    when(walletService.getInvoice("boom"))
        .thenThrow(new RuntimeException("jdbc:postgresql://internal-db:5432/secret"));
    mockMvc
        .perform(get("/invoice/wallet/boom"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value("INVOICE_INTERNAL_ERROR"))
        .andExpect(jsonPath("$.messageKey").value("invoice.error.internalError"))
        .andExpect(content().string(not(containsString("internal-db"))));
  }

  @Test
  void invoiceHttpModuleMetadataMatchesCompositionStandards() throws Exception {
    assertNotNull(new InvoiceHttpModule());
    PlatformModule mod = InvoiceHttpModule.class.getAnnotation(PlatformModule.class);
    assertNotNull(mod);
    assertEquals("invoice-http", mod.id());
    assertEquals(ModuleAuthorizationInitializer.class, mod.initializers()[0]);
    assertEquals("invoice", mod.requires()[0].id());

    ModuleHttp http = InvoiceHttpModule.class.getAnnotation(ModuleHttp.class);
    assertNotNull(http);
    assertEquals("/common", http.namespace());
    assertEquals(ControllerHttpRoutes.class, http.routes());

    ModuleMigrations migrations = InvoiceHttpModule.class.getAnnotation(ModuleMigrations.class);
    assertNotNull(migrations);
    assertFalse(migrations.ownsSchema());

    try (InputStream in =
        InvoiceHttpModule.class
            .getClassLoader()
            .getResourceAsStream("META-INF/simplepoint/modules.imports")) {
      assertNotNull(in);
      assertEquals(
          InvoiceHttpModule.class.getName(),
          new String(in.readAllBytes(), StandardCharsets.UTF_8).trim());
    }
  }

  @SuppressWarnings("unchecked")
  private ObjectProvider<DetailsProviderService> detailsProvider() {
    DetailsProviderService details = mock(DetailsProviderService.class);
    when(details.getDialect(JsonSchemaDetailsService.class))
        .thenReturn(mock(JsonSchemaDetailsService.class));
    JsonSchemaGenerator generator =
        modelClass -> {
          ObjectNode root = mapper.createObjectNode();
          root.put("type", "object");
          root.putObject("properties");
          return root;
        };
    when(details.getDialect(JsonSchemaGenerator.class)).thenReturn(generator);
    ObjectProvider<DetailsProviderService> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(details);
    return provider;
  }

  private static InvoiceCapabilitiesView fullTenantCaps() {
    return new InvoiceCapabilitiesView(
        true, true, true, true, true, true, true, true, true, true, true, true, false, true,
        "TENANT");
  }

  private static InvoiceView sampleInvoice(final String id) {
    return new InvoiceView(
        id, "t1", "DIGITAL:24442000000012345678", InvoiceCategory.DIGITAL_VAT_SPECIAL,
        "24442000000012345678", null, null, LocalDate.of(2026, 12, 15),
        "北京简单点科技有限公司", "91110108MA01CORP99", "深圳某某大酒店有限公司", "91440300MA5HOTEL01",
        new BigDecimal("1060.00"), new BigDecimal("1000.00"), new BigDecimal("60.00"),
        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
        BigDecimal.ZERO, new BigDecimal("1060.00"), new BigDecimal("1000.00"),
        new BigDecimal("60.00"), InvoiceUsageStatus.UNUSED, InvoiceVerifyStatus.SANDBOX_VERIFIED,
        NOW, OwnershipScope.PRIVATE, "zhangsan", null, "hotel.xml", "sha1",
        ExtractionConfidence.EXACT, "L1_DIGITAL_XML", null, List.of(),
        new InvoiceComplianceReport("PASS", List.of()), 0, 0, true, true, NOW, NOW, 0L);
  }
}
