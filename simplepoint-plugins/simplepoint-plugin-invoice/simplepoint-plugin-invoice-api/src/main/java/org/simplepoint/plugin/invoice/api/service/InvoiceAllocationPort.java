package org.simplepoint.plugin.invoice.api.service;

import org.simplepoint.plugin.invoice.api.InvoiceErrorDecoder;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BindSourceRecordCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReconcileAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsReceipt;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SettleAllocationsCommand;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Transport-neutral remote contract allowing low-code forms, workflow orchestration, and plugin
 * lifecycle controllers to atomically reserve, reconcile, bind, consume, release, and re-verify
 * invoice allocations.
 */
@RemoteContract(
    name = "invoice.allocation",
    version = "1",
    errorDecoder = InvoiceErrorDecoder.class)
public interface InvoiceAllocationPort {

  /** Atomically locks and reserves invoice quotas with tenant-scoped idempotency protection. */
  @RemoteOperation(idempotent = true)
  ReserveAllocationsReceipt reserveAllocations(ReserveAllocationsCommand command);

  /**
   * Atomically reconciles active {@code RESERVED} allocations on an edited business record,
   * releasing removed/changed entries and reserving replacements in one locked transaction while
   * rejecting mutations to already {@code CONSUMED} allocations.
   */
  @RemoteOperation(idempotent = true)
  ReserveAllocationsReceipt reconcileAllocations(ReconcileAllocationsCommand command);

  /**
   * Idempotently binds the authoritative persisted business record identity, published page id,
   * generated bill number, title, and claimant name onto reserved allocations after form creation.
   */
  @RemoteOperation(idempotent = true)
  int bindSourceRecord(BindSourceRecordCommand command);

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
