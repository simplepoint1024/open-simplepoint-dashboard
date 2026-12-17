package org.simplepoint.plugin.invoice.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.permission.DomainDataAuthorization;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AiVisionModelOption;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ComplianceRuleConfigView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCapabilitiesView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceEntityView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolExecutionResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePatrolScheduleView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceTaxAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderConfigView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderTestResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpdateComplianceRuleConfigRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpdateInvoicePatrolScheduleRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpsertInvoiceEntityRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpsertProviderConfigRequest;
import org.simplepoint.plugin.invoice.api.service.InvoicePatrolService;
import org.simplepoint.plugin.invoice.api.service.InvoiceSettingsService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated REST endpoints for invoice capabilities, accounting entity headers, compliance
 * rules, dual-scope OCR/verification provider channels, platform table schemas, red-flush patrols,
 * and financial analytics under {@code /common/invoice}.
 */
@RestController
@RequestMapping("/invoice")
@DomainDataAuthorization
@PreAuthorize("isAuthenticated()")
@Tag(name = "发票配置与统计分析", description = "核算主体抬头、合规规则、OCR/验真通道配置及进项税合规驾驶舱指标")
public class InvoiceSettingsController {

  private final InvoiceSettingsService settingsService;
  private final @Nullable InvoicePatrolService patrolService;
  private final AnnotatedTableSchemaProvider schemas;

  /**
   * Creates the invoice settings and analytics REST controller without patrol service (test helper).
   *
   * @param settingsService invoice settings domain service
   */
  public InvoiceSettingsController(final InvoiceSettingsService settingsService) {
    this(settingsService, null, null);
  }

  /**
   * Creates the invoice settings and patrol controller without schema provider (test helper).
   *
   * @param settingsService invoice settings domain service
   * @param patrolService scheduled red-flush patrol domain service
   */
  public InvoiceSettingsController(
      final InvoiceSettingsService settingsService,
      final @Nullable InvoicePatrolService patrolService) {
    this(settingsService, patrolService, null);
  }

  /**
   * Creates the invoice settings, AI vision discovery, analytics, table schema, and red-flush
   * patrol controller.
   *
   * @param settingsService invoice settings domain service
   * @param patrolService scheduled red-flush patrol domain service
   * @param detailsProvider optional platform schema generator provider
   */
  @Autowired
  public InvoiceSettingsController(
      final InvoiceSettingsService settingsService,
      @Autowired(required = false) @Nullable final InvoicePatrolService patrolService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.settingsService = settingsService;
    this.patrolService = patrolService;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Returns server-derived invoice capabilities for the active actor and workspace. */
  @GetMapping("/capabilities")
  @Operation(summary = "查询当前用户发票模块权限能力")
  public Response<InvoiceCapabilitiesView> capabilities() {
    return Response.okay(settingsService.capabilities());
  }

  /** Lists active tenant legal accounting entities (auto-seeded on first access). */
  @GetMapping("/entities")
  @Operation(summary = "查询企业核算主体抬头列表")
  public Response<List<InvoiceEntityView>> listEntities() {
    return Response.okay(settingsService.listEntities());
  }

  /** Queries tenant accounting entities using the platform table query contract. */
  @GetMapping("/entities/page")
  @Operation(summary = "按平台表格契约分页查询企业核算主体抬头")
  public Response<Page<InvoiceEntityView>> entitiesPage(
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(
        settingsService.queryEntitiesPage(filters, pageable), InvoiceEntityView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for accounting entities. */
  @GetMapping({"/entities/schema", "/entities/page/schema"})
  @Operation(summary = "查询企业核算主体抬头表格结构与操作权限")
  public Response<Map<String, Object>> entitiesSchema() {
    InvoiceCapabilitiesView caps = settingsService.capabilities();
    if (!caps.canViewEntities()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少查看企业核算主体抬头的权限");
    }
    return Response.okay(
        InvoiceTableSchemaSupport.schema(
            schemas, InvoiceEntityView.class, button -> allowEntityButton(button.key(), caps)));
  }

  /** Creates a new tenant accounting entity header profile. */
  @PostMapping("/entities")
  @Operation(summary = "新增企业核算主体抬头")
  public Response<InvoiceEntityView> createEntity(
      @RequestBody final UpsertInvoiceEntityRequest request) {
    return Response.okay(settingsService.createEntity(request));
  }

  /** Updates an existing tenant accounting entity header profile. */
  @PutMapping("/entities/{id}")
  @Operation(summary = "编辑企业核算主体抬头")
  public Response<InvoiceEntityView> updateEntity(
      @PathVariable("id") final String id,
      @RequestBody final UpsertInvoiceEntityRequest request) {
    return Response.okay(settingsService.updateEntity(id, request));
  }

  /** Soft-deletes a tenant accounting entity header profile. */
  @DeleteMapping("/entities/{id}")
  @Operation(summary = "删除企业核算主体抬头")
  public Response<Void> deleteEntity(@PathVariable("id") final String id) {
    settingsService.deleteEntity(id);
    return Response.okay(null);
  }

  /** Returns the current tenant's compliance and accounting rule settings. */
  @GetMapping("/compliance-rules")
  @Operation(summary = "查询租户发票合规规则与预算口径配置")
  public Response<ComplianceRuleConfigView> getComplianceRules() {
    return Response.okay(settingsService.getComplianceRules());
  }

  /** Updates the current tenant's compliance and accounting rule settings. */
  @PutMapping("/compliance-rules")
  @Operation(summary = "更新租户发票合规规则与预算口径配置")
  public Response<ComplianceRuleConfigView> updateComplianceRules(
      @RequestBody final UpdateComplianceRuleConfigRequest request) {
    return Response.okay(settingsService.updateComplianceRules(request));
  }

  /** Lists OCR and/or verification provider channels visible in the current scope. */
  @GetMapping("/providers")
  @Operation(summary = "查询 OCR 与真伪查验通道列表")
  public Response<List<ProviderConfigView>> listProviders(
      @RequestParam(name = "category", required = false) final ProviderCategory category) {
    return Response.okay(settingsService.listProviders(category));
  }

  /** Queries OCR and/or verification provider channels using the platform table query contract. */
  @GetMapping("/providers/page")
  @Operation(summary = "按平台表格契约分页查询 OCR 与真伪查验通道")
  public Response<Page<ProviderConfigView>> providersPage(
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(
        settingsService.queryProvidersPage(null, filters, pageable),
        ProviderConfigView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for provider channels. */
  @GetMapping({"/providers/schema", "/providers/page/schema"})
  @Operation(summary = "查询 OCR 与真伪查验通道表格结构与操作权限")
  public Response<Map<String, Object>> providersSchema() {
    InvoiceCapabilitiesView caps = settingsService.capabilities();
    if (!caps.canViewProviders()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少查看发票识别或验真通道配置的权限");
    }
    return Response.okay(
        InvoiceTableSchemaSupport.schema(
            schemas, ProviderConfigView.class, button -> allowProviderButton(button.key(), caps)));
  }

  /** Creates a new platform-scoped or tenant-scoped OCR/verification channel. */
  @PostMapping("/providers")
  @Operation(summary = "新增 OCR 或真伪查验通道")
  public Response<ProviderConfigView> createProvider(
      @RequestBody final UpsertProviderConfigRequest request) {
    return Response.okay(settingsService.createProvider(request));
  }

  /** Updates an existing OCR/verification channel configuration. */
  @PutMapping("/providers/{id}")
  @Operation(summary = "编辑 OCR 或真伪查验通道")
  public Response<ProviderConfigView> updateProvider(
      @PathVariable("id") final String id,
      @RequestBody final UpsertProviderConfigRequest request) {
    return Response.okay(settingsService.updateProvider(id, request));
  }

  /** Soft-deletes an OCR/verification channel configuration. */
  @DeleteMapping("/providers/{id}")
  @Operation(summary = "删除 OCR 或真伪查验通道")
  public Response<Void> deleteProvider(@PathVariable("id") final String id) {
    settingsService.deleteProvider(id);
    return Response.okay(null);
  }

  /** Runs a live connectivity check against one OCR or verification channel. */
  @PostMapping("/providers/{id}/test")
  @Operation(summary = "测试 OCR 或真伪查验通道连通性")
  public Response<ProviderTestResult> testProvider(@PathVariable("id") final String id) {
    return Response.okay(settingsService.testProvider(id));
  }

  /** Designates an enabled channel as the unique default within its scope and category. */
  @PostMapping("/providers/{id}/default")
  @Operation(summary = "设为同类别默认通道")
  public Response<ProviderConfigView> setDefaultProvider(@PathVariable("id") final String id) {
    return Response.okay(settingsService.setDefaultProvider(id));
  }

  /** Lists available platform/tenant AI vision models for OCR provider configuration. */
  @GetMapping("/providers/ai-vision-models")
  @Operation(summary = "查询当前作用域可用的 AI 视觉识别模型列表")
  public Response<List<AiVisionModelOption>> listAiVisionModels() {
    return Response.okay(settingsService.listAvailableAiVisionModels());
  }

  /** Returns the current tenant's scheduled red-flush re-verification patrol configuration. */
  @GetMapping("/patrol/schedule")
  @Operation(summary = "查询租户发票红冲定时巡检计划配置与状态")
  public Response<InvoicePatrolScheduleView> getPatrolSchedule() {
    return Response.okay(requirePatrolService().getPatrolSchedule());
  }

  /** Updates, enables, or disables the current tenant's recurring red-flush patrol schedule. */
  @PutMapping("/patrol/schedule")
  @Operation(summary = "保存或启停租户发票红冲定时巡检计划")
  public Response<InvoicePatrolScheduleView> updatePatrolSchedule(
      @RequestBody final UpdateInvoicePatrolScheduleRequest request) {
    return Response.okay(requirePatrolService().updatePatrolSchedule(request));
  }

  /** Executes an immediate synchronous red-flush re-verification patrol batch for the current tenant. */
  @PostMapping("/patrol/run-now")
  @Operation(summary = "立即执行一次发票红冲复验巡检")
  public Response<InvoicePatrolExecutionResult> runPatrolNow() {
    return Response.okay(requirePatrolService().runPatrolNow());
  }

  private InvoicePatrolService requirePatrolService() {
    if (patrolService == null) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_PATROL_UNAVAILABLE);
    }
    return patrolService;
  }

  /** Evaluates input VAT and invoice amount analytics for the active tenant. */
  @GetMapping("/analytics/tax-summary")
  @Operation(summary = "查询进项税额与发票金额汇总指标")
  public Response<InvoiceTaxAnalyticsView> taxSummary(
      @RequestParam(name = "dateRange", required = false, defaultValue = "THIS_MONTH")
          final String dateRange) {
    return Response.okay(settingsService.taxSummary(dateRange));
  }

  /** Evaluates verification rate, multi-claim reuse, and risk alert analytics. */
  @GetMapping("/analytics/compliance")
  @Operation(summary = "查询发票验真率、复用率与风险告警指标")
  public Response<InvoiceComplianceAnalyticsView> complianceMetrics(
      @RequestParam(name = "dateRange", required = false, defaultValue = "THIS_MONTH")
          final String dateRange) {
    return Response.okay(settingsService.complianceMetrics(dateRange));
  }

  private static boolean allowEntityButton(final String key, final InvoiceCapabilitiesView caps) {
    return switch (key) {
      case "add", "edit", "delete" -> caps.canManageEntities();
      default -> false;
    };
  }

  private static boolean allowProviderButton(
      final String key, final InvoiceCapabilitiesView caps) {
    return switch (key) {
      case "add", "edit", "test", "setDefault", "delete" -> caps.canManageProviders();
      default -> false;
    };
  }
}
