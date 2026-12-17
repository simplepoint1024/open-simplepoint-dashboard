package org.simplepoint.plugin.invoice.repository;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import org.simplepoint.plugin.invoice.api.entity.InvoiceLineEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** JPA repository for invoice commodity/service line items ({@code simpoint_inv_invoice_lines}). */
public interface InvoiceLineRepository extends JpaRepository<InvoiceLineEntity, String> {

  /**
   * Acquires deterministic ascending-ID pessimistic row locks across all line items belonging to
   * the specified invoices.
   *
   * @param invoiceIds owning invoice identifiers
   * @return locked invoice lines ordered by {@code invoiceId ASC, id ASC}
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select l from InvoiceLineEntity l "
          + "where l.invoiceId in :invoiceIds "
          + "order by l.invoiceId asc, l.id asc")
  List<InvoiceLineEntity> findByInvoiceIdInOrderByIdForUpdate(
      @Param("invoiceIds") Collection<String> invoiceIds);

  /** Lists all line items belonging to one invoice ordered by line number ascending. */
  List<InvoiceLineEntity> findByInvoiceIdOrderByLineNoAsc(String invoiceId);

  /** Lists all line items for a batch of invoices ordered by invoice id and line number. */
  List<InvoiceLineEntity> findByInvoiceIdInOrderByInvoiceIdAscLineNoAsc(
      Collection<String> invoiceIds);

  /** Deletes all line items belonging to one invoice (used when editing an unused invoice). */
  void deleteByInvoiceId(String invoiceId);
}
