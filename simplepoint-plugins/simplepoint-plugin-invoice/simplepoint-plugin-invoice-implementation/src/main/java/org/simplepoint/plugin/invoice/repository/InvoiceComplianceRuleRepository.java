package org.simplepoint.plugin.invoice.repository;

import java.util.Optional;
import org.simplepoint.plugin.invoice.api.entity.InvoiceComplianceRuleEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** JPA repository for tenant compliance rule configurations ({@code simpoint_inv_compliance_rules}). */
public interface InvoiceComplianceRuleRepository
    extends JpaRepository<InvoiceComplianceRuleEntity, String> {

  /** Finds the unique compliance rule set configured for one tenant. */
  Optional<InvoiceComplianceRuleEntity> findByTenantId(String tenantId);
}
