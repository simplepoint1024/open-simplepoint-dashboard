package org.simplepoint.plugin.invoice.api.constants;

/** Dictionary codes used by the enterprise invoice management domain. */
public final class InvoiceDictionaryCodes {

  /** Normalized invoice document categories. */
  public static final String CATEGORY = "invoice.category";

  /** Quota usage statuses of physical invoices. */
  public static final String USAGE_STATUS = "invoice.usage.status";

  /** Authenticity and tax verification statuses. */
  public static final String VERIFY_STATUS = "invoice.verify.status";

  /** Invoice ownership and visibility scopes. */
  public static final String OWNERSHIP_SCOPE = "invoice.ownership.scope";

  /** Accounting entity VAT taxpayer types. */
  public static final String TAXPAYER_TYPE = "invoice.taxpayer.type";

  /** Expense and budget accounting deduction bases. */
  public static final String BUDGET_BASIS = "invoice.budget.basis";

  /** OCR and verification provider ownership scopes. */
  public static final String PROVIDER_SCOPE = "invoice.provider.scope";

  /** OCR and verification provider categories. */
  public static final String PROVIDER_CATEGORY = "invoice.provider.category";

  /** OCR and verification provider SPI implementation types. */
  public static final String PROVIDER_TYPE = "invoice.provider.type";

  /** Financial risk alert ticket categories. */
  public static final String RISK_TYPE = "invoice.risk.type";

  /** Financial risk alert severities. */
  public static final String RISK_SEVERITY = "invoice.risk.severity";

  /** Financial risk alert resolution statuses. */
  public static final String RISK_STATUS = "invoice.risk.status";

  private InvoiceDictionaryCodes() {}
}
