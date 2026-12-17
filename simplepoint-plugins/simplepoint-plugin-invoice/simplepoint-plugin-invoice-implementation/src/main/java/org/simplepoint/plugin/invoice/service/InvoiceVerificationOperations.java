package org.simplepoint.plugin.invoice.service;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.invoice.api.entity.InvoiceRiskAlertEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerificationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerifyStage;

/**
 * Package-internal contract exposing verification and risk-alert helpers across invoice services
 * so Spring JDK dynamic proxies never break cross-service injection and outbound HTTP calls run
 * outside database transactions and row locks.
 */
interface InvoiceVerificationOperations {

  /**
   * Executes verification for one invoice using short read tx -> external provider call outside
   * transaction -> short row-locked write tx with concurrent-mutation re-validation.
   *
   * @return verification view, or empty if the invoice no longer exists
   */
  Optional<VerificationView> verifyById(
      String tenantId,
      String invoiceId,
      String actorUserId,
      VerifyStage stage,
      String explicitProviderCode);

  InvoiceComplianceReport reverifyForSourceRecord(
      String tenantId, String actorUserId, String sourceRecordId);

  InvoiceRiskAlertEntity createRiskAlert(
      String tenantId,
      String invoiceId,
      RiskAlertType alertType,
      String severity,
      String title,
      String description,
      String relatedInvoiceId,
      List<String> affectedRecordIds,
      List<String> affectedAllocationIds);
}
