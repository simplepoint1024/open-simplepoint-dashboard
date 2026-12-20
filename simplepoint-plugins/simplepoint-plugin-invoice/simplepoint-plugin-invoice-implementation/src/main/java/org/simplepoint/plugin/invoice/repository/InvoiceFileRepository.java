package org.simplepoint.plugin.invoice.repository;

import java.util.Optional;
import org.simplepoint.plugin.invoice.api.entity.InvoiceFileEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** JPA repository for deduplicated original invoice document archives ({@code simpoint_inv_files}). */
public interface InvoiceFileRepository extends JpaRepository<InvoiceFileEntity, String> {

  /** Finds a stored invoice file by tenant and SHA-256 digest. */
  Optional<InvoiceFileEntity> findByTenantIdAndFileSha256(String tenantId, String fileSha256);

  /** Returns whether a tenant has already archived a file with the given SHA-256 digest. */
  boolean existsByTenantIdAndFileSha256(String tenantId, String fileSha256);
}
