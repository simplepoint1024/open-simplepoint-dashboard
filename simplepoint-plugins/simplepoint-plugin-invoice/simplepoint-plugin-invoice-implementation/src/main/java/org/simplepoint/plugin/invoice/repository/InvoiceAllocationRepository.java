package org.simplepoint.plugin.invoice.repository;

import java.util.Collection;
import java.util.List;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAllocationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** JPA repository for invoice multi-workflow allocation ledgers ({@code simpoint_inv_allocations}). */
public interface InvoiceAllocationRepository
    extends JpaRepository<InvoiceAllocationEntity, String> {

  /**
   * Returns distinct invoice identifiers linked to one business record as scalar strings so
   * settlement flows can acquire {@code FOR UPDATE} invoice row locks before loading mutable
   * allocation entities into the persistence context.
   */
  @Query(
      "select distinct a.invoiceId from InvoiceAllocationEntity a "
          + "where a.tenantId = :tenantId and a.sourceRecordId = :sourceRecordId "
          + "order by a.invoiceId asc")
  List<String> findDistinctInvoiceIdsByTenantIdAndSourceRecordId(
      @Param("tenantId") String tenantId, @Param("sourceRecordId") String sourceRecordId);

  /** Finds all allocation rows produced by a single idempotent reservation command. */
  List<InvoiceAllocationEntity> findByTenantIdAndCommandIdempotencyKeyOrderByCreatedAtAsc(
      String tenantId, String commandIdempotencyKey);

  /** Lists all allocations associated with one source business record inside a tenant. */
  List<InvoiceAllocationEntity> findByTenantIdAndSourceRecordIdOrderByCreatedAtAsc(
      String tenantId, String sourceRecordId);

  /** Lists all allocations matching any candidate source record identifier inside a tenant. */
  List<InvoiceAllocationEntity> findByTenantIdAndSourceRecordIdInOrderByCreatedAtAsc(
      String tenantId, Collection<String> sourceRecordIds);

  /** Lists all allocations matching the given allocation identifiers inside a tenant. */
  List<InvoiceAllocationEntity> findByTenantIdAndIdInOrderByCreatedAtAsc(
      String tenantId, Collection<String> ids);

  /** Lists all allocations matching a human-readable bill number inside a tenant. */
  List<InvoiceAllocationEntity> findByTenantIdAndSourceBillNoOrderByCreatedAtAsc(
      String tenantId, String sourceBillNo);

  /** Lists all allocations for one physical invoice ordered chronologically. */
  List<InvoiceAllocationEntity> findByTenantIdAndInvoiceIdOrderByCreatedAtAsc(
      String tenantId, String invoiceId);

  /** Lists allocations for one invoice filtered by status set. */
  List<InvoiceAllocationEntity> findByInvoiceIdAndAllocationStatusIn(
      String invoiceId, Collection<String> statuses);

  /** Lists allocations for multiple invoices filtered by status set. */
  List<InvoiceAllocationEntity> findByInvoiceIdInAndAllocationStatusIn(
      Collection<String> invoiceIds, Collection<String> statuses);

  /** Lists all allocations in a tenant matching the given status. */
  List<InvoiceAllocationEntity> findByTenantIdAndAllocationStatus(
      String tenantId, String allocationStatus);

  /** Lists all allocations in a tenant. */
  List<InvoiceAllocationEntity> findByTenantId(String tenantId);

  /** Counts allocations in a tenant with the given lifecycle status. */
  long countByTenantIdAndAllocationStatus(String tenantId, String allocationStatus);
}
