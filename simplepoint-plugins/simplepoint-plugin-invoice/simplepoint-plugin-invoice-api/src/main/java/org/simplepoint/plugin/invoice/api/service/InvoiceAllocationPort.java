package org.simplepoint.plugin.invoice.api.service;

import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsReceipt;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SettleAllocationsCommand;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Transport-neutral remote contract allowing low-code forms, workflow orchestration, and plugin
 * lifecycle controllers to atomically reserve, consume, release, and re-verify invoice allocations.
 */
@RemoteContract(name = "invoice.allocation", version = "1")
public interface InvoiceAllocationPort {

  /** Atomically locks and reserves invoice quotas with tenant-scoped idempotency protection. */
  @RemoteOperation(idempotent = true)
  ReserveAllocationsReceipt reserveAllocations(ReserveAllocationsCommand command);

  /** Idempotently transitions reserved allocations for a business record to CONSUMED on approval. */
  @RemoteOperation(idempotent = true)
  int consumeAllocations(SettleAllocationsCommand command);

  /** Idempotently releases reserved or risk-flagged allocations on rejection, withdrawal, or rollback. */
  @RemoteOperation(idempotent = true)
  int releaseAllocations(SettleAllocationsCommand command);

  /** Executes pre-payment re-verification across all active invoices bound to a business record. */
  @RemoteOperation(idempotent = true)
  InvoiceComplianceReport prePaymentReverify(
      String tenantId, String actorId, String sourceRecordId);

  /** Counts active RESERVED allocations in a tenant (used to block unsafe plugin uninstallation). */
  @RemoteOperation(idempotent = true)
  long countActiveReservations(String tenantId);
}
