package org.simplepoint.plugin.invoice.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.CreateManualInvoiceRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.CreateShareGrantRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCapabilitiesView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceFilePayload;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePageView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceUsageStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceWalletSummaryView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.OwnershipScope;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ShareGrantView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UploadParseResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Domain service contract for invoice ingestion, personal/shared/enterprise wallet browsing,
 * manual editing, deletion, and cross-user sharing grants.
 */
public interface InvoiceWalletService {

  /**
   * Uploads raw document or image bytes, parses through the L1/L2/L3 pipeline, applies four-tier
   * deduplication, optionally triggers initial verification, and saves new invoices.
   *
   * @param bytes raw file bytes
   * @param filename original filename
   * @param contentType MIME content type
   * @param providerCode optional explicit OCR provider code
   * @param ownershipScope optional initial ownership scope (defaults to PRIVATE)
   * @param autoVerify whether to trigger initial verification automatically
   * @return parse and persistence result including duplicate reuse guidance
   */
  UploadParseResult uploadAndParse(
      byte[] bytes,
      String filename,
      String contentType,
      String providerCode,
      OwnershipScope ownershipScope,
      boolean autoVerify);

  /** Creates a new physical invoice manually after deduplication and compliance checks. */
  InvoiceView createManual(CreateManualInvoiceRequest request);

  /** Queries invoices visible to the current actor under MINE, SHARED, POOL, or ALL scope. */
  InvoicePageView<InvoiceView> listWallet(
      String scope,
      String keyword,
      InvoiceUsageStatus usageStatus,
      InvoiceVerifyStatus verifyStatus,
      InvoiceCategory category,
      int page,
      int size);

  /**
   * Queries wallet invoices using the platform table query contract (filters, sorting, optional
   * keyword/availability filters, and bounded server pagination).
   */
  Page<InvoiceView> queryWalletPage(
      String scope,
      String keyword,
      Boolean availableOnly,
      Map<String, String> filters,
      Pageable pageable);

  /**
   * Queries enterprise pool / finance invoices using the platform table query contract after
   * verifying enterprise pool viewing privileges.
   */
  Page<InvoiceView> queryPoolPage(
      String scope,
      String keyword,
      Boolean availableOnly,
      Map<String, String> filters,
      Pageable pageable);

  /** Returns server-derived invoice capabilities for the active actor and workspace. */
  InvoiceCapabilitiesView capabilities();

  /** Retrieves full details, lines, and live compliance report for one accessible invoice. */
  InvoiceView getInvoice(String id);

  /**
   * Loads the original uploaded document bytes for one accessible invoice after enforcing tenant
   * and owner/share/pool visibility rules.
   */
  InvoiceFilePayload loadInvoiceFile(String id);

  /** Updates an unused invoice owned by the current actor or a tenant administrator. */
  InvoiceView updateInvoice(String id, CreateManualInvoiceRequest request);

  /** Soft-deletes an unused invoice and frees its deduplication fingerprint. */
  void deleteInvoice(String id);

  /** Returns summary counters for the current actor's invoice wallet. */
  InvoiceWalletSummaryView walletSummary();

  /** Lists all sharing grants (active and revoked) for an invoice. */
  List<ShareGrantView> listShares(String invoiceId);

  /** Creates a new USER, DEPARTMENT, or TENANT_POOL share grant on an invoice. */
  ShareGrantView createShare(String invoiceId, CreateShareGrantRequest request);

  /** Revokes an active share grant while preserving existing RESERVED and CONSUMED allocations. */
  void revokeShare(String invoiceId, String grantId);
}
