package org.simplepoint.plugin.invoice.api.service;

import org.simplepoint.plugin.invoice.api.InvoiceErrorDecoder;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceTaxAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceWalletSummaryView;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Transport-neutral remote contract exposing invoice tax summaries, compliance metrics, and
 * personal wallet counters for finance cockpits, tax filings, and enterprise portal widgets.
 */
@RemoteContract(
    name = "invoice.analytics",
    version = "1",
    errorDecoder = InvoiceErrorDecoder.class)
public interface InvoiceAnalyticsPort {

  /** Evaluates input VAT and invoice amount metrics for a tenant over the requested date range. */
  @RemoteOperation(idempotent = true)
  InvoiceTaxAnalyticsView evaluateTaxSummary(String tenantId, String dateRange);

  /** Evaluates verification rate, reuse statistics, and risk alert counts for a tenant. */
  @RemoteOperation(idempotent = true)
  InvoiceComplianceAnalyticsView evaluateComplianceMetrics(String tenantId, String dateRange);

  /** Computes personal, shared, enterprise-pool, and alert summary counters for one user. */
  @RemoteOperation(idempotent = true)
  InvoiceWalletSummaryView walletSummary(String tenantId, String userId);
}
