package org.simplepoint.plugin.invoice.repository;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.invoice.api.entity.InvoiceEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** JPA repository for tenant-unique physical invoices ({@code simpoint_inv_invoices}). */
public interface InvoiceRepository
    extends JpaRepository<InvoiceEntity, String>, JpaSpecificationExecutor<InvoiceEntity> {

  /**
   * Acquires deterministic ascending-ID pessimistic row locks across all requested invoices inside
   * a tenant to prevent concurrent over-allocation and AB-BA deadlocks.
   *
   * @param tenantId owning tenant id
   * @param ids invoice identifiers
   * @return locked invoices sorted by {@code id ASC}
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select i from InvoiceEntity i "
          + "where i.tenantId = :tenantId and i.id in :ids and i.deletedAt is null "
          + "order by i.id asc")
  List<InvoiceEntity> findByTenantIdAndIdInOrderByIdForUpdate(
      @Param("tenantId") String tenantId, @Param("ids") Collection<String> ids);

  /** Finds one active invoice by tenant and id. */
  Optional<InvoiceEntity> findByTenantIdAndIdAndDeletedAtIsNull(String tenantId, String id);

  /** Finds one active invoice by tenant and normalized deduplication fingerprint. */
  Optional<InvoiceEntity> findByTenantIdAndDedupKeyAndDeletedAtIsNull(
      String tenantId, String dedupKey);

  /** Lists all active invoices in a tenant ordered by creation time descending with stable tie-breaker. */
  List<InvoiceEntity> findByTenantIdAndDeletedAtIsNullOrderByCreatedAtDescIdDesc(String tenantId);

  /** Finds active invoices matching a tenant, issue date window, and gross total for L4 fuzzy checks. */
  List<InvoiceEntity> findByTenantIdAndIssueDateBetweenAndTotalAmountAndDeletedAtIsNull(
      String tenantId, LocalDate startDate, LocalDate endDate, BigDecimal totalAmount);

  /**
   * Queries bounded red-flush/void patrol candidates in one tenant prioritizing never-verified and
   * oldest-verified invoices first.
   *
   * @param tenantId owning tenant id
   * @param usageStatuses eligible usage statuses
   * @param verifyStatuses eligible verification statuses
   * @param minAmount minimum gross invoice total
   * @param minIssueDate earliest eligible issue date (inclusive)
   * @param cutoff latest eligible {@code lastVerifiedAt} timestamp (inclusive)
   * @param pageable batch limit
   * @return bounded candidate invoices
   */
  @Query(
      "select i from InvoiceEntity i "
          + "where i.tenantId = :tenantId "
          + "and i.deletedAt is null "
          + "and i.recordStatus = 'ACTIVE' "
          + "and i.usageStatus in :usageStatuses "
          + "and i.verifyStatus in :verifyStatuses "
          + "and i.totalAmount >= :minAmount "
          + "and i.issueDate >= :minIssueDate "
          + "and (i.lastVerifiedAt is null or i.lastVerifiedAt <= :cutoff) "
          + "order by case when i.lastVerifiedAt is null then 0 else 1 end asc, "
          + "i.lastVerifiedAt asc, i.id asc")
  List<InvoiceEntity> findPatrolCandidates(
      @Param("tenantId") String tenantId,
      @Param("usageStatuses") Collection<String> usageStatuses,
      @Param("verifyStatuses") Collection<String> verifyStatuses,
      @Param("minAmount") BigDecimal minAmount,
      @Param("minIssueDate") LocalDate minIssueDate,
      @Param("cutoff") Instant cutoff,
      Pageable pageable);
}
