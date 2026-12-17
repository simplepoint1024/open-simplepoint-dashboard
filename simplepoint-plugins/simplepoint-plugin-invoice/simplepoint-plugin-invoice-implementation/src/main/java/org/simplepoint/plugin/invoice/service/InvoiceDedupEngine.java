package org.simplepoint.plugin.invoice.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.entity.InvoiceEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceShareGrantEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.repository.InvoiceRepository;
import org.simplepoint.plugin.invoice.repository.InvoiceShareGrantRepository;
import org.simplepoint.plugin.invoice.service.InvoiceActorAccess.ActorScope;
import org.springframework.stereotype.Component;

/**
 * Four-tier physical invoice deduplication engine.
 *
 * <ul>
 *   <li>L1 strong identity: 20-digit digital VAT number ({@code DIGITAL:{no}}) or traditional VAT
 *       ({@code VAT:{code}:{no}}).
 *   <li>L2 ticket identity: rail, air, toll, and fiscal ticket keys.
 *   <li>L3 file digest: SHA-256 hash of binary document ({@code FILE_SHA256:{sha256}}).
 *   <li>L4 fuzzy warning: same tenant within 90 days matching seller + issue date + total amount.
 * </ul>
 */
@Component
public class InvoiceDedupEngine {

  private static final int FUZZY_WINDOW_DAYS = 90;

  private final InvoiceRepository invoiceRepository;
  private final InvoiceShareGrantRepository shareGrantRepository;
  private final InvoiceAccessPolicy accessPolicy;

  /**
   * Creates the four-tier deduplication engine.
   *
   * @param invoiceRepository invoice repository
   * @param shareGrantRepository share grant repository
   * @param accessPolicy invoice access policy
   */
  public InvoiceDedupEngine(
      final InvoiceRepository invoiceRepository,
      final InvoiceShareGrantRepository shareGrantRepository,
      final InvoiceAccessPolicy accessPolicy) {
    this.invoiceRepository = invoiceRepository;
    this.shareGrantRepository = shareGrantRepository;
    this.accessPolicy = accessPolicy;
  }

  /**
   * Builds the canonical tenant-unique {@code dedupKey} for an invoice according to its category
   * and extracted identifiers.
   *
   * @param category invoice category
   * @param invoiceNo invoice number
   * @param invoiceCode traditional invoice code
   * @param issueDate issue date
   * @param totalAmount gross amount
   * @param fileSha256 SHA-256 digest of uploaded original file
   * @return normalized deduplication key
   */
  public String buildDedupKey(
      final InvoiceCategory category,
      final String invoiceNo,
      final String invoiceCode,
      final LocalDate issueDate,
      final BigDecimal totalAmount,
      final String fileSha256) {
    String cleanNo = normalizeToken(invoiceNo);
    String cleanCode = normalizeToken(invoiceCode);
    InvoiceCategory resolved = category == null ? InvoiceCategory.OTHER : category;

    // L1: 20-digit digital VAT invoice number takes highest precedence.
    if ((resolved == InvoiceCategory.DIGITAL_VAT_SPECIAL
            || resolved == InvoiceCategory.DIGITAL_VAT_NORMAL)
        && cleanNo != null) {
      return "DIGITAL:" + cleanNo;
    }
    if (cleanNo != null && cleanNo.matches("\\d{20}")) {
      return "DIGITAL:" + cleanNo;
    }
    // L1: Traditional VAT code + number.
    if ((resolved == InvoiceCategory.TRAD_VAT_SPECIAL
            || resolved == InvoiceCategory.TRAD_VAT_NORMAL)
        && cleanCode != null
        && cleanNo != null) {
      return "VAT:" + cleanCode + ":" + cleanNo;
    }
    if (cleanCode != null && cleanNo != null
        && (cleanCode.matches("\\d{10,12}") && cleanNo.matches("\\d{8}"))) {
      return "VAT:" + cleanCode + ":" + cleanNo;
    }
    // L2: Standard transport / fiscal ticket keys.
    if (resolved == InvoiceCategory.RAIL && cleanNo != null) {
      String dateToken = issueDate == null ? "NA" : issueDate.toString();
      String amtToken =
          totalAmount == null
              ? "0.00"
              : InvoiceAllocationCalculator.scaleMoney(totalAmount).toPlainString();
      return "RAIL:" + cleanNo + ":" + dateToken + ":" + amtToken;
    }
    if (resolved == InvoiceCategory.AIR && cleanNo != null) {
      return "AIR:" + cleanNo;
    }
    if (resolved == InvoiceCategory.TOLL && cleanCode != null && cleanNo != null) {
      return "TOLL:" + cleanCode + ":" + cleanNo;
    }
    if (resolved == InvoiceCategory.FISCAL && cleanCode != null && cleanNo != null) {
      return "FISCAL:" + cleanCode + ":" + cleanNo;
    }
    // L3: Exact file binary digest fallback.
    String cleanSha = normalizeToken(fileSha256);
    if (cleanSha != null) {
      return "FILE_SHA256:" + cleanSha.toLowerCase(Locale.ROOT);
    }
    if (cleanNo != null) {
      return resolved.name() + ":" + cleanNo;
    }
    return "MANUAL:" + UUID.randomUUID();
  }

  /**
   * Checks for an exact L1/L2/L3 duplicate inside the tenant.
   *
   * <p>If an active record already exists and the current actor owns it, holds an active share
   * grant, or it is in the enterprise pool, returns the existing invoice so the caller can guide
   * reuse seamlessly. If the existing invoice belongs to a colleague without sharing access, throws
   * a masked HTTP 409 {@code INVOICE_DUPLICATE_EXISTS} error without revealing colleague details.
   *
   * @param actor active tenant actor
   * @param dedupKey normalized deduplication key
   * @param excludeInvoiceId optional invoice id to exclude when editing an existing invoice
   * @return reusable existing invoice when accessible, or empty when no duplicate exists
   */
  public Optional<InvoiceEntity> checkExactDuplicate(
      final ActorScope actor, final String dedupKey, final String excludeInvoiceId) {
    Optional<InvoiceEntity> found =
        invoiceRepository.findByTenantIdAndDedupKeyAndDeletedAtIsNull(actor.tenantId(), dedupKey);
    if (found.isEmpty()) {
      return Optional.empty();
    }
    InvoiceEntity existing = found.get();
    if (excludeInvoiceId != null && excludeInvoiceId.equals(existing.getId())) {
      return Optional.empty();
    }
    List<InvoiceShareGrantEntity> activeGrants =
        shareGrantRepository.findByTenantIdAndInvoiceIdAndGrantStatus(
            actor.tenantId(), existing.getId(), InvoiceAccessPolicy.GRANT_ACTIVE);
    if (accessPolicy.canAllocate(actor, existing, activeGrants)) {
      return Optional.of(existing);
    }
    throw new InvoiceException(
        InvoiceErrorCode.INVOICE_DUPLICATE_EXISTS,
        "该发票已由同事登记，如需合用请联系持票人发起共享",
        Map.of("dedupKey", dedupKey));
  }

  /**
   * Performs L4 fuzzy duplicate detection across active invoices within +/- 90 days matching
   * identical issue date, identical gross total, and identical seller tax number or seller name.
   *
   * @param tenantId owning tenant id
   * @param candidate newly saved invoice
   * @return matching suspected duplicate invoices (never includes {@code candidate} itself)
   */
  public List<InvoiceEntity> findFuzzyDuplicates(
      final String tenantId, final InvoiceEntity candidate) {
    if (candidate == null
        || candidate.getIssueDate() == null
        || candidate.getTotalAmount() == null
        || candidate.getTotalAmount().signum() <= 0) {
      return List.of();
    }
    String sellerTax = normalizeToken(candidate.getSellerTaxNo());
    String sellerName = normalizeName(candidate.getSellerName());
    if (sellerTax == null && sellerName == null) {
      return List.of();
    }
    LocalDate start = candidate.getIssueDate().minusDays(FUZZY_WINDOW_DAYS);
    LocalDate end = candidate.getIssueDate().plusDays(FUZZY_WINDOW_DAYS);
    List<InvoiceEntity> sameDateAmount =
        invoiceRepository.findByTenantIdAndIssueDateBetweenAndTotalAmountAndDeletedAtIsNull(
            tenantId, start, end, InvoiceAllocationCalculator.scaleMoney(candidate.getTotalAmount()));
    List<InvoiceEntity> matches = new ArrayList<>();
    for (InvoiceEntity other : sameDateAmount) {
      if (other.getId().equals(candidate.getId())) {
        continue;
      }
      if (!candidate.getIssueDate().equals(other.getIssueDate())) {
        continue;
      }
      boolean sameSellerTax =
          sellerTax != null && sellerTax.equalsIgnoreCase(normalizeToken(other.getSellerTaxNo()));
      boolean sameSellerName =
          sellerName != null && sellerName.equals(normalizeName(other.getSellerName()));
      if (sameSellerTax || sameSellerName) {
        matches.add(other);
      }
    }
    return matches;
  }

  private static String normalizeToken(final String raw) {
    if (raw == null) {
      return null;
    }
    String cleaned = raw.replaceAll("\\s+", "").trim();
    return cleaned.isEmpty() ? null : cleaned.toUpperCase(Locale.ROOT);
  }

  private static String normalizeName(final String raw) {
    if (raw == null) {
      return null;
    }
    String cleaned = raw.replaceAll("\\s+", "").replace("（", "(").replace("）", ")").trim();
    return cleaned.isEmpty() ? null : cleaned;
  }
}
