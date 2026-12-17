package org.simplepoint.plugin.invoice.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.permission.DomainDataAuthorization;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationPreviewRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationPreviewResponse;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceTraceabilityView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsReceipt;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SettleAllocationsCommand;
import org.simplepoint.plugin.invoice.api.service.InvoiceAllocationService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated REST endpoints for invoice split preview, synchronous row-locked reservation,
 * consumption, release, and multi-workflow balance traceability under
 * {@code /common/invoice/allocations}.
 */
@RestController
@RequestMapping("/invoice/allocations")
@DomainDataAuthorization
@PreAuthorize("isAuthenticated()")
@Tag(name = "发票分摊与溯源账本", description = "拆票算账预览、同步行锁预占、审批核销释放与整票跨流程去向溯源")
public class InvoiceAllocationController {

  private final InvoiceAllocationService allocationService;

  /**
   * Creates the invoice allocation REST controller backed by the owning domain service.
   *
   * @param allocationService allocation ledger service
   */
  public InvoiceAllocationController(final InvoiceAllocationService allocationService) {
    this.allocationService = allocationService;
  }

  /** Dry-run calculates exact gross/net/tax split, deductible input VAT, and compliance report. */
  @PostMapping("/preview")
  @Operation(summary = "发票分摊算账与合规预检")
  public Response<AllocationPreviewResponse> preview(
      @RequestBody final AllocationPreviewRequest request) {
    return Response.okay(allocationService.preview(request));
  }

  /** Atomically locks and reserves invoice quotas with tenant-scoped idempotency protection. */
  @PostMapping("/reserve")
  @Operation(summary = "同步行锁预占发票额度")
  public Response<ReserveAllocationsReceipt> reserve(
      @RequestBody final ReserveAllocationsCommand command) {
    return Response.okay(allocationService.reserveForCurrentActor(command));
  }

  /** Idempotently marks reserved allocations for a business record as CONSUMED on approval. */
  @PostMapping("/consume")
  @Operation(summary = "审批通过核销发票额度")
  public Response<Integer> consume(@RequestBody final SettleAllocationsCommand command) {
    return Response.okay(allocationService.consumeForCurrentActor(command));
  }

  /** Idempotently releases reserved or risk-flagged allocations on rejection or withdrawal. */
  @PostMapping("/release")
  @Operation(summary = "驳回或撤回释放发票预占额度")
  public Response<Integer> release(@RequestBody final SettleAllocationsCommand command) {
    return Response.okay(allocationService.releaseForCurrentActor(command));
  }

  /** Returns full cross-workflow traceability and mathematical balance proof for one invoice. */
  @GetMapping("/trace/invoice/{invoiceId}")
  @Operation(summary = "整票跨流程去向与账目平衡溯源")
  public Response<InvoiceTraceabilityView> traceByInvoice(
      @PathVariable("invoiceId") final String invoiceId) {
    return Response.okay(allocationService.traceByInvoice(invoiceId));
  }

  /** Lists all invoice allocations associated with a business claim record. */
  @GetMapping("/trace/record/{sourceRecordId}")
  @Operation(summary = "按业务单据查询关联发票分摊记录")
  public Response<List<AllocationView>> traceBySourceRecord(
      @PathVariable("sourceRecordId") final String sourceRecordId) {
    return Response.okay(allocationService.traceBySourceRecord(sourceRecordId));
  }
}
