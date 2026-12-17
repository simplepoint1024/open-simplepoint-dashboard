package org.simplepoint.plugin.invoice.api.service;

import java.util.List;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationPreviewRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationPreviewResponse;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceTraceabilityView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsReceipt;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SettleAllocationsCommand;

/**
 * Application-layer service contract for allocation previews, authenticated reservation/settlement
 * actions, and cross-workflow traceability views.
 */
public interface InvoiceAllocationService {

  /** Executes a dry-run preview calculating exact net/tax split, deductible VAT, and compliance. */
  AllocationPreviewResponse preview(AllocationPreviewRequest request);

  /** Reserves invoice quotas for the active authenticated tenant actor. */
  ReserveAllocationsReceipt reserveForCurrentActor(ReserveAllocationsCommand command);

  /** Consumes reserved allocations for a business record under the active tenant context. */
  int consumeForCurrentActor(SettleAllocationsCommand command);

  /** Releases reserved or risk-flagged allocations under the active tenant context. */
  int releaseForCurrentActor(SettleAllocationsCommand command);

  /** Returns full cross-workflow traceability and mathematical balance proof for one invoice. */
  InvoiceTraceabilityView traceByInvoice(String invoiceId);

  /** Lists all allocation records linked to one source business record in the active tenant. */
  List<AllocationView> traceBySourceRecord(String sourceRecordId);

  /** Counts active RESERVED allocations in a tenant for uninstall safety preflight checks. */
  long countActiveReservations(String tenantId);
}
