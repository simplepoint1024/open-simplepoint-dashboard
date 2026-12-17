package org.simplepoint.plugin.invoice.api.spi;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceLineInput;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;

/**
 * Authoritative or sandbox verification outcome returned by an
 * {@link InvoiceVerificationProvider}.
 *
 * @param verifyStatus normalized platform verification status
 * @param providerStatus raw provider status token (e.g. NORMAL, RED_FLUSHED, VOIDED)
 * @param providerCode logical provider code used for this verification
 * @param message human-readable Chinese verification summary
 * @param authoritativeBuyerName optional authoritative buyer name for backfill
 * @param authoritativeBuyerTaxNo optional authoritative buyer tax number for backfill
 * @param authoritativeSellerName optional authoritative seller name for backfill
 * @param authoritativeSellerTaxNo optional authoritative seller tax number for backfill
 * @param authoritativeTotalAmount optional authoritative total gross amount
 * @param authoritativeAmountExclTax optional authoritative amount excluding tax
 * @param authoritativeTaxAmount optional authoritative tax amount
 * @param authoritativeIssueDate optional authoritative issue date
 * @param authoritativeLines optional authoritative invoice lines for backfill
 * @param rawPayloadJson raw verification payload stored for audit evidence
 * @param sandbox whether this outcome came from a sandbox/rule-simulation provider
 */
public record InvoiceVerificationOutcome(
    InvoiceVerifyStatus verifyStatus,
    String providerStatus,
    String providerCode,
    String message,
    String authoritativeBuyerName,
    String authoritativeBuyerTaxNo,
    String authoritativeSellerName,
    String authoritativeSellerTaxNo,
    BigDecimal authoritativeTotalAmount,
    BigDecimal authoritativeAmountExclTax,
    BigDecimal authoritativeTaxAmount,
    LocalDate authoritativeIssueDate,
    List<InvoiceLineInput> authoritativeLines,
    String rawPayloadJson,
    boolean sandbox) {

  /** Defensively copies optional authoritative lines. */
  public InvoiceVerificationOutcome {
    authoritativeLines = authoritativeLines == null ? List.of() : List.copyOf(authoritativeLines);
  }
}
