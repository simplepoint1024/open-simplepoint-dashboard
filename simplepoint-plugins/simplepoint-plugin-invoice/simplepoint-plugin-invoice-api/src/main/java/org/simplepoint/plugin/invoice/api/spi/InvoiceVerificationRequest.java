package org.simplepoint.plugin.invoice.api.spi;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerifyStage;

/**
 * Input payload passed to an {@link InvoiceVerificationProvider} to validate authenticity and
 * current tax status (normal, voided, or red-flushed).
 *
 * @param invoiceId invoice identifier
 * @param invoiceCategory invoice category
 * @param invoiceNo invoice number
 * @param invoiceCode traditional invoice code (nullable for digital VAT invoices)
 * @param checkCode optional check code
 * @param issueDate issue date
 * @param amountExclTax amount excluding tax
 * @param taxAmount tax amount
 * @param totalAmount gross total amount
 * @param buyerName buyer legal name
 * @param buyerTaxNo buyer taxpayer identification number
 * @param sellerName seller legal name
 * @param sellerTaxNo seller taxpayer identification number
 * @param stage verification lifecycle stage
 */
public record InvoiceVerificationRequest(
    String invoiceId,
    InvoiceCategory invoiceCategory,
    String invoiceNo,
    String invoiceCode,
    String checkCode,
    LocalDate issueDate,
    BigDecimal amountExclTax,
    BigDecimal taxAmount,
    BigDecimal totalAmount,
    String buyerName,
    String buyerTaxNo,
    String sellerName,
    String sellerTaxNo,
    VerifyStage stage) {}
