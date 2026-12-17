package org.simplepoint.plugin.invoice.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.permission.DomainDataAuthorization;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCapabilitiesView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePageView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ResolveRiskAlertRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerificationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerifyInvoiceRequest;
import org.simplepoint.plugin.invoice.api.service.InvoiceVerificationService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated REST endpoints for two-stage invoice authenticity verification, pre-payment record
 * re-verification, verification history, platform table schemas, and risk alert ticket resolution
 * under {@code /common/invoice}.
 */
@RestController
@RequestMapping("/invoice")
@DomainDataAuthorization
@PreAuthorize("isAuthenticated()")
@Tag(name = "发票验真与风险预警", description = "两阶段真伪查验、付款前红冲复验、查验历史与风险预警工单处理")
public class InvoiceVerificationController {

  private final InvoiceVerificationService verificationService;
  private final AnnotatedTableSchemaProvider schemas;

  /**
   * Creates the verification and risk alert controller backed by the owning domain service.
   *
   * @param verificationService invoice verification domain service
   */
  public InvoiceVerificationController(final InvoiceVerificationService verificationService) {
    this(verificationService, null);
  }

  /**
   * Creates the verification and risk alert controller with platform table schema support.
   *
   * @param verificationService invoice verification domain service
   * @param detailsProvider optional platform schema generator provider
   */
  @Autowired
  public InvoiceVerificationController(
      final InvoiceVerificationService verificationService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.verificationService = verificationService;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Executes manual or staged authenticity verification on one invoice. */
  @PostMapping("/{id}/verify")
  @Operation(summary = "触发单张发票真伪查验")
  public Response<VerificationView> verify(
      @PathVariable("id") final String id,
      @RequestBody(required = false) final VerifyInvoiceRequest request) {
    return Response.okay(verificationService.verifyInvoice(id, request));
  }

  /** Re-verifies all active invoices bound to one business record before approval or payment. */
  @PostMapping("/reverify/record/{sourceRecordId}")
  @Operation(summary = "付款/终审前批量复验业务单据关联发票")
  public Response<InvoiceComplianceReport> reverifyRecord(
      @PathVariable("sourceRecordId") final String sourceRecordId) {
    return Response.okay(verificationService.reverifyRecord(sourceRecordId));
  }

  /** Lists chronological verification history records for one invoice. */
  @GetMapping("/{id}/verifications")
  @Operation(summary = "查询发票历次查验存证记录")
  public Response<List<VerificationView>> listVerifications(@PathVariable("id") final String id) {
    return Response.okay(verificationService.listVerifications(id));
  }

  /** Lists financial risk alert tickets in the current tenant with filtering and sorting. */
  @GetMapping("/risks")
  @Operation(summary = "分页查询发票风险预警工单")
  public Response<InvoicePageView<RiskAlertView>> listRisks(
      @RequestParam(name = "invoiceNo", required = false) final String invoiceNo,
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    Page<RiskAlertView> page =
        verificationService.queryRiskAlertsPage(invoiceNo, filters, pageable);
    return Response.okay(InvoiceTableSchemaSupport.toPageView(page));
  }

  /** Queries financial risk alert tickets using the Spring Data {@link Page} table contract. */
  @GetMapping("/risks/page")
  @Operation(summary = "按平台表格契约分页查询发票风险预警工单")
  public Response<Page<RiskAlertView>> risksPage(
      @RequestParam(name = "invoiceNo", required = false) final String invoiceNo,
      @RequestParam final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.limit(
        verificationService.queryRiskAlertsPage(invoiceNo, filters, pageable),
        RiskAlertView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for risk alerts. */
  @GetMapping({"/risks/schema", "/risks/page/schema"})
  @Operation(summary = "查询发票风险预警表格结构与操作权限")
  public Response<Map<String, Object>> risksSchema() {
    InvoiceCapabilitiesView caps = verificationService.capabilities();
    if (!caps.canViewRisks()) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_ACCESS_DENIED, "缺少查看发票风险预警工单的权限");
    }
    return Response.okay(
        InvoiceTableSchemaSupport.schema(
            schemas, RiskAlertView.class, button -> allowRiskButton(button.key(), caps)));
  }

  /** Acknowledges or resolves one risk alert ticket with finance handling notes. */
  @PostMapping("/risks/{alertId}/resolve")
  @Operation(summary = "确认或办结发票风险预警工单")
  public Response<RiskAlertView> resolveRisk(
      @PathVariable("alertId") final String alertId,
      @RequestBody final ResolveRiskAlertRequest request) {
    return Response.okay(verificationService.resolveRiskAlert(alertId, request));
  }

  private static boolean allowRiskButton(final String key, final InvoiceCapabilitiesView caps) {
    return switch (key) {
      case "runPatrol", "acknowledge", "resolve" -> caps.canManageRisks();
      default -> false;
    };
  }
}
