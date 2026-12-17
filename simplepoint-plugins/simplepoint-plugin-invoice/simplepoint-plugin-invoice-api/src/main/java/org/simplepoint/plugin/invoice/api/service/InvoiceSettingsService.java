package org.simplepoint.plugin.invoice.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AiVisionModelOption;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ComplianceRuleConfigView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCapabilitiesView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceEntityView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceTaxAnalyticsView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderConfigView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderTestResult;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpdateComplianceRuleConfigRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpsertInvoiceEntityRequest;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.UpsertProviderConfigRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Domain service contract for managing tenant accounting entities, compliance rules, dual-scope
 * OCR/verification provider channels, and financial analytics views.
 */
public interface InvoiceSettingsService {

  /** Returns server-derived invoice capabilities for the active actor and workspace. */
  InvoiceCapabilitiesView capabilities();

  /** Lists all active accounting entities in the current tenant. */
  List<InvoiceEntityView> listEntities();

  /** Queries active accounting entities using the platform table query contract. */
  Page<InvoiceEntityView> queryEntitiesPage(Map<String, String> filters, Pageable pageable);

  /** Creates a new accounting entity in the current tenant. */
  InvoiceEntityView createEntity(UpsertInvoiceEntityRequest request);

  /** Updates an existing accounting entity in the current tenant. */
  InvoiceEntityView updateEntity(String id, UpsertInvoiceEntityRequest request);

  /** Soft-deletes an accounting entity in the current tenant. */
  void deleteEntity(String id);

  /** Returns the current tenant's compliance and accounting rule configuration (auto-seeded). */
  ComplianceRuleConfigView getComplianceRules();

  /** Updates the current tenant's compliance and accounting rule configuration. */
  ComplianceRuleConfigView updateComplianceRules(UpdateComplianceRuleConfigRequest request);

  /** Lists OCR and/or verification provider channels visible in the current scope. */
  List<ProviderConfigView> listProviders(ProviderCategory category);

  /** Queries OCR and/or verification provider channels using the platform table query contract. */
  Page<ProviderConfigView> queryProvidersPage(
      ProviderCategory category, Map<String, String> filters, Pageable pageable);

  /** Creates a new platform-scoped or tenant-scoped OCR/verification provider channel. */
  ProviderConfigView createProvider(UpsertProviderConfigRequest request);

  /** Updates an existing OCR/verification provider channel. */
  ProviderConfigView updateProvider(String id, UpsertProviderConfigRequest request);

  /** Soft-deletes an OCR/verification provider channel. */
  void deleteProvider(String id);

  /** Executes a live connectivity test against the specified provider channel. */
  ProviderTestResult testProvider(String id);

  /** Atomically designates an enabled provider as the unique default in its scope and category. */
  ProviderConfigView setDefaultProvider(String id);

  /** Evaluates input VAT and invoice amount analytics for the active tenant. */
  InvoiceTaxAnalyticsView taxSummary(String dateRange);

  /** Evaluates compliance, verification, reuse, and risk metrics for the active tenant. */
  InvoiceComplianceAnalyticsView complianceMetrics(String dateRange);

  /** Lists available AI vision models accessible to the active workspace for OCR selection. */
  List<AiVisionModelOption> listAvailableAiVisionModels();
}
