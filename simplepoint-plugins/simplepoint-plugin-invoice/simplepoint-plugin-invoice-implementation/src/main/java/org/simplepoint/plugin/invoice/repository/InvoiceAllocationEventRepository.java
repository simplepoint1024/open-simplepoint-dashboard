package org.simplepoint.plugin.invoice.repository;

import java.util.Collection;
import java.util.List;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAllocationEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** JPA repository for immutable allocation audit events ({@code simpoint_inv_allocation_events}). */
public interface InvoiceAllocationEventRepository
    extends JpaRepository<InvoiceAllocationEventEntity, String> {

  /** Lists all immutable audit events for one invoice chronologically. */
  List<InvoiceAllocationEventEntity> findByInvoiceIdOrderByCreatedAtAsc(String invoiceId);

  /** Lists all immutable audit events for one allocation chronologically. */
  List<InvoiceAllocationEventEntity> findByAllocationIdOrderByCreatedAtAsc(String allocationId);

  /** Lists all audit events for a set of allocations inside a tenant. */
  List<InvoiceAllocationEventEntity> findByTenantIdAndAllocationIdIn(
      String tenantId, Collection<String> allocationIds);
}
