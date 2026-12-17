package org.simplepoint.plugin.invoice.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.invoice.api.entity.InvoiceRiskAlertEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** JPA repository for invoice risk alert tickets ({@code simpoint_inv_risk_alerts}). */
public interface InvoiceRiskAlertRepository
    extends JpaRepository<InvoiceRiskAlertEntity, String>,
        JpaSpecificationExecutor<InvoiceRiskAlertEntity> {

  /** Lists all risk alerts in a tenant ordered newest first with stable ID tie-breaker. */
  List<InvoiceRiskAlertEntity> findByTenantIdOrderByCreatedAtDescIdDesc(String tenantId);

  /** Finds one risk alert ticket within a tenant. */
  Optional<InvoiceRiskAlertEntity> findByTenantIdAndId(String tenantId, String id);

  /** Counts risk alerts in a tenant matching the specified status. */
  long countByTenantIdAndStatus(String tenantId, String status);

  /** Counts risk alerts for one specific invoice matching the specified status. */
  long countByTenantIdAndInvoiceIdAndStatus(String tenantId, String invoiceId, String status);

  /** Finds the latest alert matching tenant, invoice, alert type, and status for idempotent refresh. */
  Optional<InvoiceRiskAlertEntity>
      findFirstByTenantIdAndInvoiceIdAndAlertTypeAndStatusOrderByCreatedAtDesc(
          String tenantId, String invoiceId, String alertType, String status);
}
