package org.simplepoint.plugin.invoice.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.invoice.api.entity.InvoiceShareGrantEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** JPA repository for cross-user and enterprise-pool share grants ({@code simpoint_inv_share_grants}). */
public interface InvoiceShareGrantRepository
    extends JpaRepository<InvoiceShareGrantEntity, String> {

  /** Lists all sharing grants for one invoice ordered newest first. */
  List<InvoiceShareGrantEntity> findByTenantIdAndInvoiceIdOrderByGrantedAtDesc(
      String tenantId, String invoiceId);

  /** Lists sharing grants for one invoice filtered by grant status. */
  List<InvoiceShareGrantEntity> findByTenantIdAndInvoiceIdAndGrantStatus(
      String tenantId, String invoiceId, String grantStatus);

  /** Lists sharing grants for multiple invoices filtered by status. */
  List<InvoiceShareGrantEntity> findByTenantIdAndInvoiceIdInAndGrantStatus(
      String tenantId, Collection<String> invoiceIds, String grantStatus);

  /** Lists all sharing grants in a tenant matching the specified status. */
  List<InvoiceShareGrantEntity> findByTenantIdAndGrantStatus(String tenantId, String grantStatus);

  /** Finds one share grant by tenant and identifier. */
  Optional<InvoiceShareGrantEntity> findByTenantIdAndId(String tenantId, String id);
}
