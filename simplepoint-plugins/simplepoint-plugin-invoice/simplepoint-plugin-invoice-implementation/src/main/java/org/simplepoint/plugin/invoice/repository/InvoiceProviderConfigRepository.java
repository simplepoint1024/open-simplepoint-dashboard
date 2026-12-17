package org.simplepoint.plugin.invoice.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.invoice.api.entity.InvoiceProviderConfigEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** JPA repository for dual-scope OCR and verification provider configs ({@code simpoint_inv_providers}). */
public interface InvoiceProviderConfigRepository
    extends JpaRepository<InvoiceProviderConfigEntity, String>,
        JpaSpecificationExecutor<InvoiceProviderConfigEntity> {

  /** Lists all active providers across scopes ordered by scope, category, default flag, and recency. */
  List<InvoiceProviderConfigEntity>
      findByDeletedAtIsNullOrderByScopeTypeAscCategoryAscDefaultProviderDescCreatedAtDesc();

  /** Finds one active provider by identifier. */
  Optional<InvoiceProviderConfigEntity> findByIdAndDeletedAtIsNull(String id);

  /** Finds one active tenant-scoped provider by tenant, category, and code. */
  Optional<InvoiceProviderConfigEntity>
      findFirstByScopeTypeAndTenantIdAndCategoryAndCodeAndDeletedAtIsNull(
          String scopeType, String tenantId, String category, String code);

  /** Finds one active platform-scoped provider by category and code. */
  Optional<InvoiceProviderConfigEntity>
      findFirstByScopeTypeAndCategoryAndCodeAndDeletedAtIsNull(
          String scopeType, String category, String code);

  /** Finds the enabled default tenant-scoped provider for a category. */
  Optional<InvoiceProviderConfigEntity>
      findFirstByScopeTypeAndTenantIdAndCategoryAndEnabledTrueAndDefaultProviderTrueAndDeletedAtIsNull(
          String scopeType, String tenantId, String category);

  /** Finds the enabled default platform-scoped provider for a category. */
  Optional<InvoiceProviderConfigEntity>
      findFirstByScopeTypeAndCategoryAndEnabledTrueAndDefaultProviderTrueAndDeletedAtIsNull(
          String scopeType, String category);

  /** Lists active tenant-scoped providers for a category. */
  List<InvoiceProviderConfigEntity>
      findByScopeTypeAndTenantIdAndCategoryAndDeletedAtIsNull(
          String scopeType, String tenantId, String category);

  /** Lists active platform-scoped providers for a category. */
  List<InvoiceProviderConfigEntity> findByScopeTypeAndCategoryAndDeletedAtIsNull(
      String scopeType, String category);
}
