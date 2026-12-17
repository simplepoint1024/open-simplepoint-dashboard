package org.simplepoint.plugin.invoice.api.spi;

import java.util.List;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ParsedInvoiceDraft;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderTestResult;

/**
 * Pluggable SPI for invoice OCR recognition channels supporting single-receipt and multi-invoice
 * mixed-photo extraction.
 */
public interface InvoiceOcrProvider {

  /** Returns the unique provider type code (for example {@code HTTP_WEBHOOK}, {@code ALIYUN_OCR}). */
  String providerType();

  /**
   * Recognizes one or more invoices from raw uploaded document or image bytes.
   *
   * @param bytes raw file bytes
   * @param filename original filename
   * @param contentType MIME content type
   * @param config resolved runtime channel configuration
   * @return recognized invoice drafts
   */
  List<ParsedInvoiceDraft> recognize(
      byte[] bytes, String filename, String contentType, ProviderRuntimeConfig config);

  /**
   * Performs a connectivity and credential health check against this OCR channel.
   *
   * @param config resolved runtime channel configuration
   * @return connectivity check result
   */
  ProviderTestResult testConnection(ProviderRuntimeConfig config);
}
