package org.simplepoint.plugin.invoice.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCapabilitiesView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePageView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ResolveRiskAlertRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerificationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerifyInvoiceRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Domain service contract for two-stage invoice authenticity verification, pre-payment red-flush
 * re-verification, verification history queries, and financial risk alert resolution.
 */
public interface InvoiceVerificationService {

  /** Triggers authenticity verification for one invoice and cascades risk flags if invalidated. */
  VerificationView verifyInvoice(String invoiceId, VerifyInvoiceRequest request);

  /** Re-verifies all active invoices linked to a source business record prior to approval/payment. */
  InvoiceComplianceReport reverifyRecord(String sourceRecordId);

  /** Lists chronological verification history entries for an accessible invoice. */
  List<VerificationView> listVerifications(String invoiceId);

  /** Queries financial risk alert tickets within the active tenant. */
  InvoicePageView<RiskAlertView> listRiskAlerts(
      RiskAlertStatus status, RiskAlertType alertType, int page, int size);

  /**
   * Queries financial risk alert tickets using the platform table query contract (filters, sorting,
   * optional invoice number match, and bounded server pagination).
   */
  Page<RiskAlertView> queryRiskAlertsPage(
      String invoiceNo, Map<String, String> filters, Pageable pageable);

  /** Acknowledges or resolves one risk alert ticket with finance resolution notes. */
  RiskAlertView resolveRiskAlert(String alertId, ResolveRiskAlertRequest request);

  /** Returns server-derived invoice capabilities for the active actor and workspace. */
  InvoiceCapabilitiesView capabilities();
}
