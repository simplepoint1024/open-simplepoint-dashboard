package org.simplepoint.plugin.invoice.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAccountingEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** JPA repository for tenant legal accounting entity profiles ({@code simpoint_inv_entities}). */
public interface InvoiceAccountingEntityRepository
    extends JpaRepository<InvoiceAccountingEntity, String>,
        JpaSpecificationExecutor<InvoiceAccountingEntity> {

  /** Lists active accounting entities in a tenant ordered with the default entity first. */
  List<InvoiceAccountingEntity>
      findByTenantIdAndDeletedAtIsNullOrderByDefaultEntityDescCreatedAtAsc(String tenantId);

  /** Finds one active accounting entity by tenant and identifier. */
  Optional<InvoiceAccountingEntity> findByTenantIdAndIdAndDeletedAtIsNull(
      String tenantId, String id);

  /** Finds the enabled default accounting entity for a tenant, if present. */
  Optional<InvoiceAccountingEntity>
      findFirstByTenantIdAndDefaultEntityTrueAndEnabledTrueAndDeletedAtIsNull(String tenantId);
}
