package org.simplepoint.plugin.invoice.repository;

import java.util.List;
import org.simplepoint.plugin.invoice.api.entity.InvoiceVerificationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** JPA repository for invoice authenticity verification history ({@code simpoint_inv_verifications}). */
public interface InvoiceVerificationRepository
    extends JpaRepository<InvoiceVerificationEntity, String> {

  /** Lists verification history records for one invoice ordered newest first. */
  List<InvoiceVerificationEntity> findByTenantIdAndInvoiceIdOrderByVerifiedAtDesc(
      String tenantId, String invoiceId);
}
