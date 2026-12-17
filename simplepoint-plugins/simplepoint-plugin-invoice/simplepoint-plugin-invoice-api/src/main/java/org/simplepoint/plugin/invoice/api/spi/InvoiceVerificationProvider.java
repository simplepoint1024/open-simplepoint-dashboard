package org.simplepoint.plugin.invoice.api.spi;

import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderTestResult;

/**
 * Pluggable SPI for invoice authenticity and red-flush/void verification channels.
 */
public interface InvoiceVerificationProvider {

  /** Returns the unique provider type code (for example {@code BUILTIN_SANDBOX}, {@code HTTP_WEBHOOK}). */
  String providerType();

  /**
   * Verifies authenticity and tax status of an invoice.
   *
   * @param request verification input payload
   * @param config resolved runtime channel configuration
   * @return verification outcome
   */
  InvoiceVerificationOutcome verify(
      InvoiceVerificationRequest request, ProviderRuntimeConfig config);

  /**
   * Performs a connectivity and credential health check against this verification channel.
   *
   * @param config resolved runtime channel configuration
   * @return connectivity check result
   */
  ProviderTestResult testConnection(ProviderRuntimeConfig config);
}
