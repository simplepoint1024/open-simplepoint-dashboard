package org.simplepoint.plugin.invoice.api.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.api.schema.ReferenceLabel;
import org.simplepoint.api.schema.ReferenceLabelField;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.enums.ButtonType;
import org.simplepoint.core.enums.ButtonVariantTypes;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.invoice.api.constants.InvoiceDictionaryCodes;
import org.springframework.core.annotation.Order;

/**
 * Pure, transportable enums and DTO records for invoice ingestion, wallet management,
 * deduplication, multi-workflow allocation ledgers, verification, compliance rules, risk alerts,
 * and financial analytics.
 */
public final class InvoiceModels {

  private InvoiceModels() {}

  private static <T> List<T> immutableList(final List<T> source) {
    return source == null ? List.of() : List.copyOf(source);
  }

  private static <V> Map<String, V> immutableNullableMap(final Map<String, V> source) {
    if (source == null || source.isEmpty()) {
      return Map.of();
    }
    Map<String, V> copy = new LinkedHashMap<>();
    source.forEach(
        (key, value) -> {
          if (key != null) {
            copy.put(key, value);
          }
        });
    return Collections.unmodifiableMap(copy);
  }

  /** Normalized invoice document categories. */
  public enum InvoiceCategory {
    DIGITAL_VAT_SPECIAL,
    DIGITAL_VAT_NORMAL,
    TRAD_VAT_SPECIAL,
    TRAD_VAT_NORMAL,
    RAIL,
    AIR,
    TOLL,
    QUOTA,
    FISCAL,
    OTHER
  }

  /** Quota usage lifecycle state of a physical invoice. */
  public enum InvoiceUsageStatus {
    UNUSED,
    PARTIALLY_USED,
    FULLY_USED
  }

  /** Authenticity and tax-status verification state. */
  public enum InvoiceVerifyStatus {
    UNVERIFIED,
    VERIFIED,
    SANDBOX_VERIFIED,
    FAILED,
    VOIDED,
    RED_FLUSHED,
    PARTIAL_RED_FLUSHED,
    ABNORMAL
  }

  /** Visibility and ownership scope of an invoice inside a tenant. */
  public enum OwnershipScope {
    PRIVATE,
    SHARED,
    ENTERPRISE_POOL
  }

  /** Allocation split mode on a physical invoice. */
  public enum SplitMode {
    FULL,
    BY_LINE,
    BY_AMOUNT
  }

  /** Lifecycle status of one invoice allocation ledger record. */
  public enum AllocationStatus {
    RESERVED,
    CONSUMED,
    RELEASED,
    RISK_FLAGGED
  }

  /** Expense and budget accounting basis for deductible VAT invoices. */
  public enum BudgetBasis {
    GROSS,
    EXCL_DEDUCTIBLE_TAX
  }

  /** Enforcement level for configurable compliance rules. */
  public enum RuleAction {
    OFF,
    WARN,
    BLOCK
  }

  /** Target scope for cross-user invoice sharing grants. */
  public enum ShareTargetType {
    USER,
    DEPARTMENT,
    TENANT_POOL
  }

  /** External/built-in channel category. */
  public enum ProviderCategory {
    OCR,
    VERIFICATION
  }

  /** Administrative ownership scope of a provider channel configuration. */
  public enum ProviderScope {
    PLATFORM,
    TENANT
  }

  /** Lifecycle stage at which an invoice verification was executed. */
  public enum VerifyStage {
    INITIAL,
    PRE_PAYMENT,
    SCHEDULED_RECHECK,
    MANUAL
  }

  /** Category of invoice risk alert ticket. */
  public enum RiskAlertType {
    RED_FLUSHED,
    VOIDED,
    PARTIAL_RED_FLUSHED,
    SUSPECTED_DUPLICATE,
    BUYER_MISMATCH,
    SENSITIVE_GOODS,
    VERIFY_FAILED
  }

  /** Resolution status of a financial risk alert ticket. */
  public enum RiskAlertStatus {
    OPEN,
    ACKNOWLEDGED,
    RESOLVED
  }

  /** Extraction confidence tier produced by the parsing pipeline. */
  public enum ExtractionConfidence {
    EXACT,
    HIGH,
    MEDIUM,
    LOW,
    MANUAL
  }

  /** VAT taxpayer qualification classification for an accounting entity. */
  public enum TaxpayerType {
    GENERAL,
    SMALL_SCALE
  }

  /**
   * Server-derived UI and action capabilities for the active authenticated actor and workspace.
   *
   * @param canUploadWallet whether the actor can upload or manually create invoices in wallet
   * @param canEditWallet whether the actor can edit or delete own unused wallet invoices
   * @param canShareWallet whether the actor can share invoices with colleagues or departments
   * @param canVerify whether the actor can trigger authenticity verification across pool/invoices
   * @param canViewPool whether the actor can view the enterprise invoice pool and tax summary
   * @param canManagePool whether the actor can manage enterprise pool invoices and settlements
   * @param canViewRisks whether the actor can view risk alert tickets and compliance analytics
   * @param canManageRisks whether the actor can resolve risk alerts and run manual patrols
   * @param canViewEntities whether the actor can view accounting entity headers
   * @param canManageEntities whether the actor can create, update, or delete accounting entities
   * @param canViewProviders whether the actor can view OCR and verification provider channels
   * @param canManageProviders whether the actor can create, edit, test, or delete provider channels
   * @param canManagePlatformProviders whether the actor can manage PLATFORM-scoped providers
   * @param canManageSettings whether the actor can manage tenant compliance rules and settings
   * @param scopeType active authorization scope type ({@code TENANT}, {@code PLATFORM}, {@code SYSTEM})
   */
  public record InvoiceCapabilitiesView(
      boolean canUploadWallet,
      boolean canEditWallet,
      boolean canShareWallet,
      boolean canVerify,
      boolean canViewPool,
      boolean canManagePool,
      boolean canViewRisks,
      boolean canManageRisks,
      boolean canViewEntities,
      boolean canManageEntities,
      boolean canViewProviders,
      boolean canManageProviders,
      boolean canManagePlatformProviders,
      boolean canManageSettings,
      String scopeType) {}

  /**
   * Generic transportable paged result view.
   *
   * @param content page items
   * @param page zero-based page index
   * @param size page size
   * @param totalElements total matched elements
   * @param totalPages total pages
   * @param <T> element type
   */
  public record InvoicePageView<T>(
      List<T> content, int page, int size, long totalElements, int totalPages) {

    /** Defensively copies the page content list. */
    public InvoicePageView {
      content = immutableList(content);
    }
  }

  /**
   * View of a tenant's configured legal accounting entity (buyer header profile).
   *
   * @param id entity identifier
   * @param tenantId owning tenant id
   * @param entityName legal entity title
   * @param taxNo taxpayer identification number
   * @param taxpayerType taxpayer qualification type
   * @param defaultBudgetBasis default expense/budget deduction basis
   * @param defaultEntity whether this entity is the tenant default
   * @param enabled whether this entity is active
   * @param createdAt creation timestamp
   * @param updatedAt last update timestamp
   * @param version optimistic locking version
   */
  @Schema(title = "i18n:invoice.entities.title", description = "i18n:invoice.entities.subtitle")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "add",
        title = "i18n:invoice.entities.add",
        authority = "invoice.entities.manage",
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID),
    @ButtonDeclaration(
        key = "edit",
        title = "i18n:invoice.entities.edit",
        authority = "invoice.entities.manage",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "delete",
        title = "i18n:invoice.entities.delete",
        authority = "invoice.entities.manage",
        icon = Icons.MINUS_CIRCLE,
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        danger = true,
        color = "danger",
        type = ButtonType.DEFAULT)
  })
  @TableQuery(
      value = {
        @QueryField("entityName"),
        @QueryField("taxNo"),
        @QueryField("taxpayerType"),
        @QueryField("defaultBudgetBasis"),
        @QueryField("defaultEntity"),
        @QueryField("enabled"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record InvoiceEntityView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String tenantId,
      @Order(2)
          @Schema(
              title = "i18n:invoice.entities.entityName",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String entityName,
      @Order(3)
          @Schema(
              title = "i18n:invoice.entities.taxNo",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String taxNo,
      @Order(4)
          @DictionaryField(InvoiceDictionaryCodes.TAXPAYER_TYPE)
          @Schema(
              title = "i18n:invoice.entities.taxpayerType",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          TaxpayerType taxpayerType,
      @Order(5)
          @DictionaryField(InvoiceDictionaryCodes.BUDGET_BASIS)
          @Schema(
              title = "i18n:invoice.entities.defaultBudgetBasis",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          BudgetBasis defaultBudgetBasis,
      @Order(6)
          @Schema(
              title = "i18n:invoice.entities.defaultEntity",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean defaultEntity,
      @Order(7)
          @Schema(
              title = "i18n:invoice.entities.enabled",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean enabled,
      @Order(8)
          @Schema(
              title = "i18n:invoice.field.createdAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant createdAt,
      @Order(9)
          @Schema(
              title = "i18n:invoice.field.updatedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant updatedAt,
      @Order(10)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Long version) {}

  /**
   * Request payload to create or update a tenant accounting entity.
   *
   * @param entityName legal entity name
   * @param taxNo taxpayer identification number
   * @param taxpayerType taxpayer qualification type
   * @param defaultBudgetBasis default budget basis
   * @param defaultEntity whether to designate as tenant default
   * @param enabled whether enabled
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record UpsertInvoiceEntityRequest(
      String entityName,
      String taxNo,
      TaxpayerType taxpayerType,
      BudgetBasis defaultBudgetBasis,
      Boolean defaultEntity,
      Boolean enabled) {}

  /**
   * View of one invoice commodity/service line item with real-time quota balances.
   *
   * @param id line identifier
   * @param invoiceId parent invoice identifier
   * @param lineNo 1-based line sequence number
   * @param goodsName goods or service name
   * @param specification optional model/specification
   * @param unit optional unit of measurement
   * @param quantity optional quantity
   * @param unitPrice optional unit price
   * @param taxClassCode optional tax classification code
   * @param taxRate statutory tax rate (e.g. 0.0600, 0.1300)
   * @param deductibleDefault whether eligible for input VAT deduction by default
   * @param lineNet line net amount excluding tax
   * @param lineTax line tax amount
   * @param lineGross line gross amount including tax
   * @param reservedGross currently reserved gross amount
   * @param consumedGross consumed gross amount
   * @param availableGross remaining available gross amount
   * @param availableNet remaining available net amount
   * @param availableTax remaining available tax amount
   */
  public record InvoiceLineView(
      String id,
      String invoiceId,
      int lineNo,
      String goodsName,
      String specification,
      String unit,
      BigDecimal quantity,
      BigDecimal unitPrice,
      String taxClassCode,
      BigDecimal taxRate,
      boolean deductibleDefault,
      BigDecimal lineNet,
      BigDecimal lineTax,
      BigDecimal lineGross,
      BigDecimal reservedGross,
      BigDecimal consumedGross,
      BigDecimal availableGross,
      BigDecimal availableNet,
      BigDecimal availableTax) {}

  /**
   * Input payload for creating or updating one invoice line item.
   *
   * @param lineNo optional line number (auto-assigned if null)
   * @param goodsName goods or service name
   * @param specification optional specification
   * @param unit optional unit
   * @param quantity optional quantity
   * @param unitPrice optional unit price
   * @param taxClassCode optional tax classification code
   * @param taxRate tax rate (0.0000 ~ 0.2500)
   * @param deductibleDefault optional explicit deductibility default (auto-inferred if null)
   * @param lineNet net amount excluding tax
   * @param lineTax tax amount
   * @param lineGross gross amount including tax
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record InvoiceLineInput(
      Integer lineNo,
      String goodsName,
      String specification,
      String unit,
      BigDecimal quantity,
      BigDecimal unitPrice,
      String taxClassCode,
      BigDecimal taxRate,
      Boolean deductibleDefault,
      BigDecimal lineNet,
      BigDecimal lineTax,
      BigDecimal lineGross) {}

  /**
   * One compliance check item evaluated against a physical invoice.
   *
   * @param ruleCode stable rule code
   * @param level evaluation level ({@code PASS}, {@code WARN}, or {@code BLOCK})
   * @param messageKey namespaced i18n message key
   * @param message human-readable Chinese message
   * @param suggestion actionable remediation guidance
   */
  public record ComplianceCheckItem(
      String ruleCode, String level, String messageKey, String message, String suggestion) {}

  /**
   * Aggregated compliance inspection report for one or more invoices.
   *
   * @param overallLevel overall status ({@code PASS}, {@code WARNING}, or {@code BLOCKED})
   * @param items individual rule check items
   */
  public record InvoiceComplianceReport(String overallLevel, List<ComplianceCheckItem> items) {

    /** Defensively copies compliance items. */
    public InvoiceComplianceReport {
      items = immutableList(items);
    }
  }

  /**
   * Comprehensive read model of a physical invoice including remaining quotas, lines, compliance
   * report, sharing/allocation counters, and caller permission flags.
   *
   * @param id invoice identifier
   * @param tenantId owning tenant identifier
   * @param dedupKey normalized tenant-unique deduplication fingerprint
   * @param invoiceCategory invoice category
   * @param invoiceNo invoice number
   * @param invoiceCode traditional invoice code
   * @param checkCode optional check code
   * @param issueDate issue date
   * @param buyerName buyer legal name
   * @param buyerTaxNo buyer taxpayer identification number
   * @param sellerName seller legal name
   * @param sellerTaxNo seller taxpayer identification number
   * @param totalAmount gross invoice total
   * @param amountExclTax net invoice total excluding tax
   * @param taxAmount invoice tax total
   * @param reservedGross currently reserved gross amount across active workflows
   * @param consumedGross consumed gross amount across approved workflows
   * @param reservedNet currently reserved net amount
   * @param consumedNet consumed net amount
   * @param reservedTax currently reserved tax amount
   * @param consumedTax consumed tax amount
   * @param availableGross remaining available gross amount
   * @param availableNet remaining available net amount
   * @param availableTax remaining available tax amount
   * @param usageStatus derived usage status
   * @param verifyStatus authenticity verification status
   * @param lastVerifiedAt last verification timestamp
   * @param ownershipScope visibility and ownership scope
   * @param ownerUserId owner user id
   * @param storageObjectId optional object-storage id for original archive file
   * @param fileName optional original filename
   * @param fileSha256 optional SHA-256 hex digest of original file
   * @param extractionConfidence extraction confidence tier
   * @param extractionSource extraction parser or provider source
   * @param remark optional remark
   * @param lines invoice line items
   * @param complianceReport live compliance inspection report
   * @param activeShareCount active share grant count
   * @param activeAllocationCount active (RESERVED/CONSUMED/RISK_FLAGGED) allocation count
   * @param canEdit whether current actor can edit or delete this invoice
   * @param canShare whether current actor can manage sharing grants for this invoice
   * @param createdAt creation timestamp
   * @param updatedAt last update timestamp
   * @param version optimistic locking version
   */
  @Schema(title = "i18n:invoice.wallet.title", description = "i18n:invoice.wallet.subtitle")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "upload",
        title = "i18n:invoice.action.upload",
        authority = "invoice.wallet.upload",
        icon = "UploadOutlined",
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID),
    @ButtonDeclaration(
        key = "add",
        title = "i18n:invoice.action.manualEntry",
        authority = "invoice.wallet.upload",
        icon = Icons.PLUS_CIRCLE,
        sort = 1,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "edit",
        title = "i18n:invoice.action.edit",
        authority = "invoice.wallet.upload",
        icon = Icons.EDIT,
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "verify",
        title = "i18n:invoice.action.verify",
        authority = "invoice.verify",
        icon = "SafetyCertificateOutlined",
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = -1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "share",
        title = "i18n:invoice.action.share",
        authority = "invoice.wallet.share",
        icon = "ShareAltOutlined",
        sort = 4,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "trace",
        title = "i18n:invoice.action.trace",
        authority = "invoice.wallet.view",
        icon = "BranchesOutlined",
        sort = 5,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "delete",
        title = "i18n:invoice.action.delete",
        authority = "invoice.wallet.upload",
        icon = Icons.MINUS_CIRCLE,
        sort = 6,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        danger = true,
        color = "danger",
        type = ButtonType.DEFAULT)
  })
  @TableQuery(
      value = {
        @QueryField("invoiceCategory"),
        @QueryField("invoiceNo"),
        @QueryField("invoiceCode"),
        @QueryField("issueDate"),
        @QueryField("buyerName"),
        @QueryField("buyerTaxNo"),
        @QueryField("sellerName"),
        @QueryField("sellerTaxNo"),
        @QueryField("totalAmount"),
        @QueryField("amountExclTax"),
        @QueryField("taxAmount"),
        @QueryField("reservedGross"),
        @QueryField("consumedGross"),
        @QueryField("availableGross"),
        @QueryField("usageStatus"),
        @QueryField("verifyStatus"),
        @QueryField("ownershipScope"),
        @QueryField("ownerUserId"),
        @QueryField("extractionConfidence"),
        @QueryField("lastVerifiedAt"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record InvoiceView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String tenantId,
      @Order(2)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String dedupKey,
      @Order(4)
          @DictionaryField(InvoiceDictionaryCodes.CATEGORY)
          @Schema(
              title = "i18n:invoice.field.invoiceCategory",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          InvoiceCategory invoiceCategory,
      @Order(3)
          @Schema(
              title = "i18n:invoice.field.invoiceNo",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String invoiceNo,
      @Order(15)
          @Schema(
              title = "i18n:invoice.field.invoiceCode",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String invoiceCode,
      @Order(16)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String checkCode,
      @Order(5)
          @Schema(
              title = "i18n:invoice.field.issueDate",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          LocalDate issueDate,
      @Order(7)
          @Schema(
              title = "i18n:invoice.field.buyerName",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String buyerName,
      @Order(17)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String buyerTaxNo,
      @Order(6)
          @Schema(
              title = "i18n:invoice.field.sellerName",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String sellerName,
      @Order(18)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String sellerTaxNo,
      @Order(8)
          @Schema(
              title = "i18n:invoice.field.totalAmount",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          BigDecimal totalAmount,
      @Order(19)
          @Schema(
              title = "i18n:invoice.field.amountExclTax",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          BigDecimal amountExclTax,
      @Order(9)
          @Schema(
              title = "i18n:invoice.field.taxAmount",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          BigDecimal taxAmount,
      @Order(20)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          BigDecimal reservedGross,
      @Order(21)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          BigDecimal consumedGross,
      @Order(22)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          BigDecimal reservedNet,
      @Order(23)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          BigDecimal consumedNet,
      @Order(24)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          BigDecimal reservedTax,
      @Order(25)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          BigDecimal consumedTax,
      @Order(10)
          @Schema(
              title = "i18n:invoice.field.availableGross",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          BigDecimal availableGross,
      @Order(26)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          BigDecimal availableNet,
      @Order(27)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          BigDecimal availableTax,
      @Order(11)
          @DictionaryField(InvoiceDictionaryCodes.USAGE_STATUS)
          @Schema(
              title = "i18n:invoice.field.usageStatus",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          InvoiceUsageStatus usageStatus,
      @Order(12)
          @DictionaryField(InvoiceDictionaryCodes.VERIFY_STATUS)
          @Schema(
              title = "i18n:invoice.field.verifyStatus",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          InvoiceVerifyStatus verifyStatus,
      @Order(28)
          @Schema(
              title = "i18n:invoice.field.lastVerifiedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant lastVerifiedAt,
      @Order(13)
          @DictionaryField(InvoiceDictionaryCodes.OWNERSHIP_SCOPE)
          @Schema(
              title = "i18n:invoice.field.ownershipScope",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          OwnershipScope ownershipScope,
      @Order(29)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String ownerUserId,
      @Order(30)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String storageObjectId,
      @Order(31)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String fileName,
      @Order(32)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String fileSha256,
      @Order(33)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          ExtractionConfidence extractionConfidence,
      @Order(34)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String extractionSource,
      @Order(35)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String remark,
      @Order(36)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<InvoiceLineView> lines,
      @Order(37)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          InvoiceComplianceReport complianceReport,
      @Order(38)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          int activeShareCount,
      @Order(39)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          int activeAllocationCount,
      @Order(40)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean canEdit,
      @Order(41)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean canShare,
      @Order(14)
          @Schema(
              title = "i18n:invoice.field.createdAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant createdAt,
      @Order(42)
          @Schema(
              title = "i18n:invoice.field.updatedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant updatedAt,
      @Order(43)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Long version) {

    /** Defensively copies line views. */
    public InvoiceView {
      lines = immutableList(lines);
    }
  }

  /**
   * Request payload for manually creating or updating an invoice in the wallet.
   *
   * @param invoiceCategory invoice category
   * @param invoiceNo invoice number
   * @param invoiceCode optional traditional invoice code
   * @param checkCode optional check code
   * @param issueDate issue date
   * @param buyerName buyer legal name
   * @param buyerTaxNo buyer taxpayer identification number
   * @param sellerName seller legal name
   * @param sellerTaxNo seller taxpayer identification number
   * @param totalAmount total gross amount
   * @param amountExclTax net amount excluding tax (inferred if omitted)
   * @param taxAmount tax amount (inferred if omitted)
   * @param ownershipScope optional ownership scope (defaults to PRIVATE)
   * @param storageObjectId optional storage object id
   * @param fileName optional filename
   * @param fileSha256 optional file SHA-256
   * @param remark optional remark
   * @param autoVerify whether to trigger initial verification after saving
   * @param lines optional line items
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record CreateManualInvoiceRequest(
      InvoiceCategory invoiceCategory,
      String invoiceNo,
      String invoiceCode,
      String checkCode,
      LocalDate issueDate,
      String buyerName,
      String buyerTaxNo,
      String sellerName,
      String sellerTaxNo,
      BigDecimal totalAmount,
      BigDecimal amountExclTax,
      BigDecimal taxAmount,
      OwnershipScope ownershipScope,
      String storageObjectId,
      String fileName,
      String fileSha256,
      String remark,
      Boolean autoVerify,
      List<InvoiceLineInput> lines) {

    /** Defensively copies line inputs while preserving {@code null} (omitted) vs empty list. */
    public CreateManualInvoiceRequest {
      lines = lines == null ? null : List.copyOf(lines);
    }
  }

  /**
   * Structured draft extracted by L1 native parsers, L2 OCR providers, or L3 fallback.
   *
   * @param invoiceCategory parsed invoice category
   * @param invoiceNo parsed invoice number
   * @param invoiceCode parsed traditional invoice code
   * @param checkCode parsed check code
   * @param issueDate parsed issue date
   * @param buyerName parsed buyer name
   * @param buyerTaxNo parsed buyer tax number
   * @param sellerName parsed seller name
   * @param sellerTaxNo parsed seller tax number
   * @param totalAmount parsed total gross amount
   * @param amountExclTax parsed net amount excluding tax
   * @param taxAmount parsed tax amount
   * @param lines parsed line items
   * @param confidence extraction confidence tier
   * @param source parser or provider source identifier
   * @param remark optional parsed remark
   * @param warnings non-fatal parser warnings
   */
  public record ParsedInvoiceDraft(
      InvoiceCategory invoiceCategory,
      String invoiceNo,
      String invoiceCode,
      String checkCode,
      LocalDate issueDate,
      String buyerName,
      String buyerTaxNo,
      String sellerName,
      String sellerTaxNo,
      BigDecimal totalAmount,
      BigDecimal amountExclTax,
      BigDecimal taxAmount,
      List<InvoiceLineInput> lines,
      ExtractionConfidence confidence,
      String source,
      String remark,
      List<String> warnings) {

    /** Defensively copies lines and warnings. */
    public ParsedInvoiceDraft {
      lines = immutableList(lines);
      warnings = immutableList(warnings);
    }
  }

  /**
   * Result returned after uploading and parsing an invoice file (including multi-invoice images
   * and smart self/shared duplicate reuse guidance).
   *
   * @param duplicateReusable whether an accessible existing invoice was detected for direct reuse
   * @param existingInvoiceId existing invoice id when {@code duplicateReusable} is true
   * @param existingAvailableGross remaining available gross quota on the existing invoice
   * @param existingInvoice full view of the reusable existing invoice when applicable
   * @param savedInvoices newly persisted invoices (supports multiple invoices from one photo)
   * @param drafts raw parsed drafts (including manual fallback drafts when parsing is incomplete)
   * @param fileSha256 SHA-256 hex digest of uploaded bytes
   * @param storageObjectId persisted storage object id when stored
   * @param fileName original filename
   * @param warnings non-fatal upload, parse, or fuzzy duplicate warnings
   */
  public record UploadParseResult(
      boolean duplicateReusable,
      String existingInvoiceId,
      BigDecimal existingAvailableGross,
      InvoiceView existingInvoice,
      List<InvoiceView> savedInvoices,
      List<ParsedInvoiceDraft> drafts,
      String fileSha256,
      String storageObjectId,
      String fileName,
      List<String> warnings) {

    /** Defensively copies lists. */
    public UploadParseResult {
      savedInvoices = immutableList(savedInvoices);
      drafts = immutableList(drafts);
      warnings = immutableList(warnings);
    }
  }

  /**
   * View of one cross-user/department/enterprise-pool share grant.
   *
   * @param id share grant id
   * @param invoiceId shared invoice id
   * @param grantTargetType target type (USER, DEPARTMENT, TENANT_POOL)
   * @param grantTargetId target user id, department id, or tenant pool marker
   * @param grantTargetName optional human-readable target display name
   * @param maxShareGross optional maximum share gross cap (null means full remaining quota)
   * @param grantStatus ACTIVE or REVOKED
   * @param grantedBy granting user id
   * @param grantedAt grant timestamp
   * @param revokedBy revoking user id
   * @param revokedAt revoke timestamp
   */
  public record ShareGrantView(
      String id,
      String invoiceId,
      ShareTargetType grantTargetType,
      String grantTargetId,
      String grantTargetName,
      BigDecimal maxShareGross,
      String grantStatus,
      String grantedBy,
      Instant grantedAt,
      String revokedBy,
      Instant revokedAt) {}

  /**
   * Request payload to share an invoice with a colleague, department, or the enterprise pool.
   *
   * @param grantTargetType target type
   * @param grantTargetId target identifier (optional for TENANT_POOL)
   * @param grantTargetName optional display label
   * @param maxShareGross optional maximum gross quota cap
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record CreateShareGrantRequest(
      ShareTargetType grantTargetType,
      String grantTargetId,
      String grantTargetName,
      BigDecimal maxShareGross) {}

  /**
   * One requested invoice (or invoice line) allocation entry inside a preview or reservation
   * command.
   *
   * @param invoiceId physical invoice identifier
   * @param invoiceLineId optional line item identifier for BY_LINE allocation
   * @param splitMode requested split mode (FULL, BY_LINE, BY_AMOUNT)
   * @param requestedGross requested gross amount (defaults to remaining quota when null in FULL)
   * @param taxDeductibleOverride optional explicit finance override for input VAT deductibility
   * @param expenseSubjectCode optional expense subject / GL account code
   * @param budgetLedgerId optional budget ledger identifier
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record AllocationLineRequest(
      String invoiceId,
      String invoiceLineId,
      SplitMode splitMode,
      BigDecimal requestedGross,
      Boolean taxDeductibleOverride,
      String expenseSubjectCode,
      String budgetLedgerId) {}

  /**
   * Dry-run preview request calculating exact net/tax split, deductible VAT, and budget amounts.
   *
   * @param budgetBasisOverride optional component-level budget basis override
   * @param requireVerifiedOverride optional component-level verification policy override
   * @param items requested allocation entries
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record AllocationPreviewRequest(
      BudgetBasis budgetBasisOverride,
      RuleAction requireVerifiedOverride,
      List<AllocationLineRequest> items) {

    /** Defensively copies allocation items. */
    public AllocationPreviewRequest {
      items = immutableList(items);
    }
  }

  /**
   * Deterministic calculation result for one invoice allocation entry.
   *
   * @param invoiceId invoice id
   * @param invoiceLineId optional line id
   * @param splitMode resolved split mode
   * @param allocatedGross allocated gross amount
   * @param allocatedNet allocated net amount excluding tax
   * @param allocatedTax allocated tax amount
   * @param taxDeductible whether input VAT is deductible
   * @param deductibleTaxAmount deductible input VAT amount
   * @param budgetBasis effective budget deduction basis
   * @param expenseBookAmount amount booked against expense/budget under the effective basis
   * @param tailAdjusted whether last-allocation tail adjustment was applied
   */
  public record AllocationCalculationResult(
      String invoiceId,
      String invoiceLineId,
      SplitMode splitMode,
      BigDecimal allocatedGross,
      BigDecimal allocatedNet,
      BigDecimal allocatedTax,
      boolean taxDeductible,
      BigDecimal deductibleTaxAmount,
      BudgetBasis budgetBasis,
      BigDecimal expenseBookAmount,
      boolean tailAdjusted) {}

  /**
   * Aggregated dry-run allocation preview response.
   *
   * @param items per-line calculation results
   * @param grossTotal sum of allocated gross amounts
   * @param netTotal sum of allocated net amounts
   * @param taxTotal sum of allocated tax amounts
   * @param deductibleTaxTotal sum of deductible input VAT amounts
   * @param expenseBookTotal sum of expense/budget amounts
   * @param complianceReport combined compliance inspection report
   * @param blocked whether submission would be blocked by compliance or quota rules
   */
  public record AllocationPreviewResponse(
      List<AllocationCalculationResult> items,
      BigDecimal grossTotal,
      BigDecimal netTotal,
      BigDecimal taxTotal,
      BigDecimal deductibleTaxTotal,
      BigDecimal expenseBookTotal,
      InvoiceComplianceReport complianceReport,
      boolean blocked) {

    /** Defensively copies item calculations. */
    public AllocationPreviewResponse {
      items = immutableList(items);
    }
  }

  /**
   * Synchronous idempotent command to lock and reserve invoice quotas for a business claim.
   *
   * @param tenantId owning tenant identifier
   * @param actorId claiming user identifier
   * @param idempotencyKey globally unique command idempotency key within the tenant
   * @param sourceAppId source low-code application id
   * @param sourceFormId source form/page id
   * @param sourceRecordId source business record id
   * @param sourceDetailRowId optional source detail row id
   * @param workflowInstanceId optional workflow instance id
   * @param budgetBasisOverride optional component-level budget basis override
   * @param requireVerifiedOverride optional component-level verification policy override
   * @param items allocation entries to reserve atomically
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record ReserveAllocationsCommand(
      String tenantId,
      String actorId,
      String idempotencyKey,
      String sourceAppId,
      String sourceFormId,
      String sourceRecordId,
      String sourceDetailRowId,
      String workflowInstanceId,
      BudgetBasis budgetBasisOverride,
      RuleAction requireVerifiedOverride,
      List<AllocationLineRequest> items) {

    /** Defensively copies requested items. */
    public ReserveAllocationsCommand {
      items = immutableList(items);
    }
  }

  /**
   * View of a persisted invoice allocation ledger row.
   *
   * @param id allocation identifier
   * @param tenantId tenant identifier
   * @param invoiceId physical invoice identifier
   * @param invoiceLineId optional line item identifier
   * @param idempotencyKey row idempotency key
   * @param splitMode split mode used
   * @param sourceAppId source application id
   * @param sourceFormId source form id
   * @param sourceRecordId source business record id
   * @param sourceDetailRowId optional source detail row id
   * @param workflowInstanceId optional workflow instance id
   * @param claimantUserId claiming user id
   * @param expenseSubjectCode optional expense subject code
   * @param budgetLedgerId optional budget ledger id
   * @param allocatedGross allocated gross amount
   * @param allocatedNet allocated net amount
   * @param allocatedTax allocated tax amount
   * @param taxDeductible whether input VAT is deductible
   * @param deductibleTaxAmount deductible VAT amount
   * @param budgetBasis effective budget basis
   * @param expenseBookAmount amount booked against expense/budget
   * @param allocationStatus current ledger status
   * @param reason optional latest transition reason
   * @param createdAt creation timestamp
   * @param updatedAt last update timestamp
   * @param sourcePageId optional source published page id for traceability drill-through
   * @param sourceBillNo optional human-readable business document serial number (e.g. EXP-2026120001)
   * @param sourceTitle optional business document summary title
   * @param claimantDisplayName optional human-readable claimant display name
   */
  public record AllocationView(
      String id,
      String tenantId,
      String invoiceId,
      String invoiceLineId,
      String idempotencyKey,
      SplitMode splitMode,
      String sourceAppId,
      String sourceFormId,
      String sourceRecordId,
      String sourceDetailRowId,
      String workflowInstanceId,
      String claimantUserId,
      String expenseSubjectCode,
      String budgetLedgerId,
      BigDecimal allocatedGross,
      BigDecimal allocatedNet,
      BigDecimal allocatedTax,
      boolean taxDeductible,
      BigDecimal deductibleTaxAmount,
      BudgetBasis budgetBasis,
      BigDecimal expenseBookAmount,
      AllocationStatus allocationStatus,
      String reason,
      Instant createdAt,
      Instant updatedAt,
      @Nullable String sourcePageId,
      @Nullable String sourceBillNo,
      @Nullable String sourceTitle,
      @Nullable String claimantDisplayName) {

    /** Backward-compatible constructor omitting optional traceability presentation metadata. */
    public AllocationView(
        final String id,
        final String tenantId,
        final String invoiceId,
        final String invoiceLineId,
        final String idempotencyKey,
        final SplitMode splitMode,
        final String sourceAppId,
        final String sourceFormId,
        final String sourceRecordId,
        final String sourceDetailRowId,
        final String workflowInstanceId,
        final String claimantUserId,
        final String expenseSubjectCode,
        final String budgetLedgerId,
        final BigDecimal allocatedGross,
        final BigDecimal allocatedNet,
        final BigDecimal allocatedTax,
        final boolean taxDeductible,
        final BigDecimal deductibleTaxAmount,
        final BudgetBasis budgetBasis,
        final BigDecimal expenseBookAmount,
        final AllocationStatus allocationStatus,
        final String reason,
        final Instant createdAt,
        final Instant updatedAt) {
      this(
          id,
          tenantId,
          invoiceId,
          invoiceLineId,
          idempotencyKey,
          splitMode,
          sourceAppId,
          sourceFormId,
          sourceRecordId,
          sourceDetailRowId,
          workflowInstanceId,
          claimantUserId,
          expenseSubjectCode,
          budgetLedgerId,
          allocatedGross,
          allocatedNet,
          allocatedTax,
          taxDeductible,
          deductibleTaxAmount,
          budgetBasis,
          expenseBookAmount,
          allocationStatus,
          reason,
          createdAt,
          updatedAt,
          null,
          null,
          null,
          null);
    }
  }

  /**
   * Receipt returned after atomically reserving invoice quotas, including a self-contained
   * {@code field.invoice@1} JSON snapshot map for read-only degradation after plugin uninstall.
   *
   * @param idempotencyKey command idempotency key
   * @param idempotentReplay whether this receipt was replayed from an earlier reservation
   * @param allocations created or replayed allocations
   * @param grossTotal total reserved gross amount
   * @param netTotal total reserved net amount
   * @param taxTotal total reserved tax amount
   * @param deductibleTaxTotal total deductible input VAT amount
   * @param expenseBookTotal total expense/budget amount
   * @param fieldSnapshot structured {@code field.invoice@1} snapshot payload
   */
  public record ReserveAllocationsReceipt(
      String idempotencyKey,
      boolean idempotentReplay,
      List<AllocationView> allocations,
      BigDecimal grossTotal,
      BigDecimal netTotal,
      BigDecimal taxTotal,
      BigDecimal deductibleTaxTotal,
      BigDecimal expenseBookTotal,
      Map<String, Object> fieldSnapshot) {

    /** Defensively copies allocations and snapshot map. */
    public ReserveAllocationsReceipt {
      allocations = immutableList(allocations);
      fieldSnapshot = immutableNullableMap(fieldSnapshot);
    }
  }

  /**
   * Idempotent command to consume (on approval) or release (on rejection/withdrawal/rollback)
   * reserved allocations belonging to a source business record.
   *
   * @param tenantId owning tenant identifier
   * @param actorId acting user or system identifier
   * @param idempotencyKey operation idempotency key
   * @param sourceRecordId source business record id
   * @param workflowInstanceId optional workflow instance id filter
   * @param reason human-readable settlement reason
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record SettleAllocationsCommand(
      String tenantId,
      String actorId,
      String idempotencyKey,
      String sourceRecordId,
      String workflowInstanceId,
      String reason) {}

  /**
   * Idempotent post-commit command binding the authoritative persisted business record identifier,
   * published page identifier, human-readable bill number, title, and claimant display name onto
   * previously created invoice allocations so traceability drawers drill straight back to the form.
   *
   * @param tenantId owning tenant identifier
   * @param actorId acting user identifier
   * @param allocationIds optional explicit allocation identifiers created during pre-reservation
   * @param previousSourceRecordId provisional reservation key (e.g. {@code op:<uuid>})
   * @param sourceRecordId authoritative committed DNA record identifier
   * @param sourcePageId published low-code page identifier
   * @param sourceBillNo optional generated business bill number (e.g. {@code EXP-2026120001})
   * @param sourceTitle optional human-readable record title
   * @param claimantDisplayName optional human-readable claimant display name
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record BindSourceRecordCommand(
      String tenantId,
      String actorId,
      List<String> allocationIds,
      String previousSourceRecordId,
      String sourceRecordId,
      @Nullable String sourcePageId,
      @Nullable String sourceBillNo,
      @Nullable String sourceTitle,
      @Nullable String claimantDisplayName) {

    /** Defensively copies allocation identifiers. */
    public BindSourceRecordCommand {
      allocationIds = immutableList(allocationIds);
    }
  }

  /**
   * Atomic, deadlock-free reconciliation command updating active {@code RESERVED} invoice
   * allocations when an existing business record is edited (releasing removed/changed reservations
   * and reserving replacements in one locked transaction while blocking edits to {@code CONSUMED}
   * allocations).
   *
   * @param tenantId owning tenant identifier
   * @param actorId acting user identifier
   * @param idempotencyKey globally unique command idempotency key within the tenant
   * @param sourceAppId source application id
   * @param sourceFormId source form id
   * @param sourcePageId optional source page id
   * @param sourceRecordId authoritative business record id
   * @param previousSourceRecordIds optional historical source keys (e.g. {@code op:<uuid>})
   * @param sourceBillNo optional business bill number
   * @param sourceTitle optional business record title
   * @param claimantDisplayName optional human-readable claimant display name
   * @param sourceDetailRowId optional detail row identifier (null for parent-level reconciliation)
   * @param workflowInstanceId optional workflow instance id
   * @param budgetBasisOverride optional component-level budget basis override
   * @param requireVerifiedOverride optional component-level verification policy override
   * @param items desired allocation entries after the edit (empty releases all active reservations)
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record ReconcileAllocationsCommand(
      String tenantId,
      String actorId,
      String idempotencyKey,
      String sourceAppId,
      String sourceFormId,
      @Nullable String sourcePageId,
      String sourceRecordId,
      List<String> previousSourceRecordIds,
      @Nullable String sourceBillNo,
      @Nullable String sourceTitle,
      @Nullable String claimantDisplayName,
      @Nullable String sourceDetailRowId,
      @Nullable String workflowInstanceId,
      @Nullable BudgetBasis budgetBasisOverride,
      @Nullable RuleAction requireVerifiedOverride,
      List<AllocationLineRequest> items) {

    /** Defensively copies lists. */
    public ReconcileAllocationsCommand {
      previousSourceRecordIds = immutableList(previousSourceRecordIds);
      items = immutableList(items);
    }
  }

  /**
   * Authorized binary payload of an original uploaded invoice document for safe preview or download.
   *
   * @param fileName sanitized filename
   * @param contentType normalized safe MIME content type
   * @param fileSize byte length
   * @param contentBytes raw bytes (defensively copied)
   * @param inlinePreviewable whether the content type is safe for inline browser preview
   */
  public record InvoiceFilePayload(
      String fileName,
      String contentType,
      long fileSize,
      byte[] contentBytes,
      boolean inlinePreviewable) {

    /** Defensively copies binary bytes. */
    public InvoiceFilePayload {
      contentBytes = contentBytes == null ? new byte[0] : contentBytes.clone();
    }

    /** Returns a defensive copy of the binary bytes. */
    @Override
    public byte[] contentBytes() {
      return contentBytes.clone();
    }
  }

  /**
   * Immutable audit ledger event recorded for every allocation transition.
   *
   * @param id event id
   * @param allocationId allocation id
   * @param invoiceId invoice id
   * @param eventType event type ({@code RESERVE}, {@code CONSUME}, {@code RELEASE}, {@code RED_FLUSH_MARK})
   * @param actorUserId acting user id
   * @param sourceRecordId source record id
   * @param workflowInstanceId optional workflow instance id
   * @param deltaGross gross delta
   * @param deltaNet net delta
   * @param deltaTax tax delta
   * @param beforeStatus status prior to transition
   * @param afterStatus status after transition
   * @param reason transition reason
   * @param createdAt event timestamp
   */
  public record AllocationEventView(
      String id,
      String allocationId,
      String invoiceId,
      String eventType,
      String actorUserId,
      String sourceRecordId,
      String workflowInstanceId,
      BigDecimal deltaGross,
      BigDecimal deltaNet,
      BigDecimal deltaTax,
      String beforeStatus,
      String afterStatus,
      String reason,
      Instant createdAt) {}

  /**
   * Full cross-workflow traceability and mathematical balance proof view for an invoice.
   *
   * @param invoice invoice summary view
   * @param allocations all allocation records across all workflows
   * @param events immutable ledger audit events
   * @param reservedTotal sum of currently reserved/risk-flagged-reserved allocations
   * @param consumedTotal sum of consumed allocations
   * @param releasedTotal sum of released allocations
   * @param availableTotal remaining available gross quota
   * @param balanced whether {@code consumedTotal + reservedTotal + availableTotal == totalAmount}
   * @param balanceSummary human-readable Chinese balance summary string
   */
  public record InvoiceTraceabilityView(
      InvoiceView invoice,
      List<AllocationView> allocations,
      List<AllocationEventView> events,
      BigDecimal reservedTotal,
      BigDecimal consumedTotal,
      BigDecimal releasedTotal,
      BigDecimal availableTotal,
      boolean balanced,
      String balanceSummary) {

    /** Defensively copies allocations and events. */
    public InvoiceTraceabilityView {
      allocations = immutableList(allocations);
      events = immutableList(events);
    }
  }

  /**
   * Historical verification record view.
   *
   * @param id verification id
   * @param invoiceId invoice id
   * @param verifyStage verification lifecycle stage
   * @param providerId provider config id
   * @param providerCode logical provider code
   * @param providerType provider SPI type
   * @param verifyStatus resulting verification status
   * @param providerStatus raw provider status token
   * @param sandbox whether executed by sandbox provider
   * @param message verification summary message
   * @param verifiedBy acting user id
   * @param verifiedAt verification timestamp
   */
  public record VerificationView(
      String id,
      String invoiceId,
      VerifyStage verifyStage,
      String providerId,
      String providerCode,
      String providerType,
      InvoiceVerifyStatus verifyStatus,
      String providerStatus,
      boolean sandbox,
      String message,
      String verifiedBy,
      Instant verifiedAt) {}

  /**
   * Optional request body when triggering manual or staged invoice verification.
   *
   * @param stage verification stage (defaults to MANUAL)
   * @param providerCode optional explicit verification provider code
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record VerifyInvoiceRequest(VerifyStage stage, String providerCode) {}

  /**
   * Administrative view of an OCR or verification channel configuration; never leaks secrets.
   *
   * @param id provider id
   * @param scopeType PLATFORM or TENANT
   * @param tenantId owning tenant id (null for PLATFORM)
   * @param category OCR or VERIFICATION
   * @param code logical channel code
   * @param name display name
   * @param providerType SPI provider type
   * @param endpointUrl optional external endpoint URL
   * @param appId optional app id
   * @param appKey optional app key
   * @param maskedSecret masked secret preview (e.g. {@code sk_****9f2a})
   * @param hasSecret whether an encrypted secret is stored
   * @param extraConfig additional non-secret key-value config
   * @param timeoutMs timeout in milliseconds
   * @param enabled whether enabled
   * @param defaultProvider whether marked as default within its scope and category
   * @param lastTestStatus last health check status
   * @param lastTestMessage last health check message
   * @param lastTestedAt last health check timestamp
   * @param createdAt creation timestamp
   * @param updatedAt last update timestamp
   * @param version optimistic locking version
   */
  @Schema(title = "i18n:invoice.providers.title", description = "i18n:invoice.providers.subtitle")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "add",
        title = "i18n:invoice.providers.add",
        authority = "invoice.providers.manage",
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID),
    @ButtonDeclaration(
        key = "edit",
        title = "i18n:invoice.providers.edit",
        authority = "invoice.providers.manage",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "test",
        title = "i18n:invoice.providers.test",
        authority = "invoice.providers.manage",
        icon = "ApiOutlined",
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "setDefault",
        title = "i18n:invoice.providers.setDefault",
        authority = "invoice.providers.manage",
        icon = "StarOutlined",
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "delete",
        title = "i18n:invoice.providers.delete",
        authority = "invoice.providers.manage",
        icon = Icons.MINUS_CIRCLE,
        sort = 4,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        danger = true,
        color = "danger",
        type = ButtonType.DEFAULT)
  })
  @TableQuery(
      value = {
        @QueryField("scopeType"),
        @QueryField("category"),
        @QueryField("code"),
        @QueryField("name"),
        @QueryField("providerType"),
        @QueryField("enabled"),
        @QueryField("defaultProvider"),
        @QueryField("lastTestStatus"),
        @QueryField("lastTestedAt"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record ProviderConfigView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(6)
          @DictionaryField(InvoiceDictionaryCodes.PROVIDER_SCOPE)
          @Schema(
              title = "i18n:invoice.providers.scopeType",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          ProviderScope scopeType,
      @Order(12)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String tenantId,
      @Order(4)
          @DictionaryField(InvoiceDictionaryCodes.PROVIDER_CATEGORY)
          @Schema(
              title = "i18n:invoice.providers.category",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          ProviderCategory category,
      @Order(3)
          @Schema(
              title = "i18n:invoice.providers.code",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String code,
      @Order(2)
          @Schema(
              title = "i18n:invoice.providers.name",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(5)
          @DictionaryField(InvoiceDictionaryCodes.PROVIDER_TYPE)
          @Schema(
              title = "i18n:invoice.providers.providerType",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String providerType,
      @Order(13)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String endpointUrl,
      @Order(14)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String appId,
      @Order(15)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String appKey,
      @Order(16)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String maskedSecret,
      @Order(17)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean hasSecret,
      @Order(18)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Map<String, String> extraConfig,
      @Order(19)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          int timeoutMs,
      @Order(7)
          @Schema(
              title = "i18n:invoice.providers.enabled",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean enabled,
      @Order(8)
          @Schema(
              title = "i18n:invoice.providers.defaultProvider",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean defaultProvider,
      @Order(9)
          @Schema(
              title = "i18n:invoice.providers.lastTestStatus",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String lastTestStatus,
      @Order(20)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String lastTestMessage,
      @Order(10)
          @Schema(
              title = "i18n:invoice.providers.lastTestedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant lastTestedAt,
      @Order(11)
          @Schema(
              title = "i18n:invoice.field.createdAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant createdAt,
      @Order(21)
          @Schema(
              title = "i18n:invoice.field.updatedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant updatedAt,
      @Order(22)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Long version) {

    /** Defensively copies extra configuration map. */
    public ProviderConfigView {
      extraConfig = immutableNullableMap(extraConfig);
    }
  }

  /**
   * Request payload to create or update an OCR or verification provider channel.
   *
   * @param scopeType optional scope (PLATFORM for platform admins, TENANT for tenant admins)
   * @param category OCR or VERIFICATION
   * @param code logical channel code
   * @param name display name
   * @param providerType SPI provider type
   * @param endpointUrl optional external endpoint URL
   * @param appId optional app id
   * @param appKey optional app key
   * @param appSecret optional plaintext secret (blank keeps existing on update)
   * @param clearSecret when true clears existing stored secret on update
   * @param extraConfig optional extra key-value settings
   * @param timeoutMs optional request timeout ms
   * @param enabled whether enabled
   * @param defaultProvider whether to mark as default
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record UpsertProviderConfigRequest(
      ProviderScope scopeType,
      ProviderCategory category,
      String code,
      String name,
      String providerType,
      String endpointUrl,
      String appId,
      String appKey,
      String appSecret,
      Boolean clearSecret,
      Map<String, String> extraConfig,
      Integer timeoutMs,
      Boolean enabled,
      Boolean defaultProvider) {

    /** Defensively copies extra config map. */
    public UpsertProviderConfigRequest {
      extraConfig = immutableNullableMap(extraConfig);
    }
  }

  /**
   * Connectivity test outcome for an OCR or verification channel.
   *
   * @param success whether test succeeded
   * @param providerType tested SPI provider type
   * @param message diagnostic summary message
   * @param latencyMs elapsed test latency in milliseconds
   * @param testedAt test execution timestamp
   */
  public record ProviderTestResult(
      boolean success, String providerType, String message, long latencyMs, Instant testedAt) {}

  /**
   * Tenant-level invoice compliance and accounting rule configuration view.
   *
   * @param id rule record id
   * @param tenantId owning tenant id
   * @param buyerMatchAction buyer title/taxNo matching rule action
   * @param requireVerifiedAction verification requirement rule action
   * @param allowSandboxAsVerified whether sandbox verification counts as verified
   * @param issueDateMaxDays maximum allowed invoice age in days
   * @param issueDateAction action when invoice exceeds max age
   * @param crossYearAction action when invoice is from a previous calendar year
   * @param sensitiveGoodsAction action when line goods hit sensitive keywords
   * @param sensitiveGoodsKeywords sensitive keyword list
   * @param requireOriginalArchiveAction action when electronic invoice lacks original file
   * @param prePaymentReverifyEnabled whether pre-payment automatic re-verification is enabled
   * @param prePaymentReverifyMinAmount minimum invoice amount triggering auto pre-payment reverify
   * @param prePaymentReverifyIntervalDays minimum days since last verification before reverify
   * @param allowCrossUserShare whether cross-user invoice sharing is enabled
   * @param defaultBudgetBasis default tenant budget deduction basis
   * @param updatedAt last update timestamp
   * @param version optimistic locking version
   */
  public record ComplianceRuleConfigView(
      String id,
      String tenantId,
      RuleAction buyerMatchAction,
      RuleAction requireVerifiedAction,
      boolean allowSandboxAsVerified,
      int issueDateMaxDays,
      RuleAction issueDateAction,
      RuleAction crossYearAction,
      RuleAction sensitiveGoodsAction,
      List<String> sensitiveGoodsKeywords,
      RuleAction requireOriginalArchiveAction,
      boolean prePaymentReverifyEnabled,
      BigDecimal prePaymentReverifyMinAmount,
      int prePaymentReverifyIntervalDays,
      boolean allowCrossUserShare,
      BudgetBasis defaultBudgetBasis,
      Instant updatedAt,
      Long version) {

    /** Defensively copies sensitive goods keywords. */
    public ComplianceRuleConfigView {
      sensitiveGoodsKeywords = immutableList(sensitiveGoodsKeywords);
    }
  }

  /**
   * Request payload to update tenant compliance and accounting rules.
   *
   * @param buyerMatchAction buyer matching rule action
   * @param requireVerifiedAction verification requirement action
   * @param allowSandboxAsVerified whether sandbox verification satisfies requireVerified
   * @param issueDateMaxDays max invoice age days
   * @param issueDateAction expired invoice action
   * @param crossYearAction cross-year invoice action
   * @param sensitiveGoodsAction sensitive goods rule action
   * @param sensitiveGoodsKeywords custom sensitive keywords
   * @param requireOriginalArchiveAction original archive requirement action
   * @param prePaymentReverifyEnabled enable pre-payment auto reverify
   * @param prePaymentReverifyMinAmount minimum amount threshold
   * @param prePaymentReverifyIntervalDays minimum interval days
   * @param allowCrossUserShare enable cross-user sharing
   * @param defaultBudgetBasis default budget basis
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record UpdateComplianceRuleConfigRequest(
      RuleAction buyerMatchAction,
      RuleAction requireVerifiedAction,
      Boolean allowSandboxAsVerified,
      Integer issueDateMaxDays,
      RuleAction issueDateAction,
      RuleAction crossYearAction,
      RuleAction sensitiveGoodsAction,
      List<String> sensitiveGoodsKeywords,
      RuleAction requireOriginalArchiveAction,
      Boolean prePaymentReverifyEnabled,
      BigDecimal prePaymentReverifyMinAmount,
      Integer prePaymentReverifyIntervalDays,
      Boolean allowCrossUserShare,
      BudgetBasis defaultBudgetBasis) {

    /** Defensively copies keywords list when provided. */
    public UpdateComplianceRuleConfigRequest {
      sensitiveGoodsKeywords =
          sensitiveGoodsKeywords == null ? null : List.copyOf(sensitiveGoodsKeywords);
    }
  }

  /**
   * Financial risk alert ticket view.
   *
   * @param id alert identifier
   * @param tenantId owning tenant id
   * @param invoiceId related invoice id
   * @param alertType alert category
   * @param severity severity ({@code HIGH}, {@code MEDIUM}, {@code LOW})
   * @param status alert lifecycle status
   * @param title concise Chinese alert title
   * @param description detailed alert description
   * @param relatedInvoiceId optional suspected duplicate original invoice id
   * @param affectedRecordIds affected source business record ids
   * @param affectedAllocationIds affected allocation ids
   * @param resolutionNote optional resolution conclusion
   * @param resolvedBy resolving user id
   * @param resolvedAt resolution timestamp
   * @param createdAt creation timestamp
   * @param updatedAt last update timestamp
   */
  @Schema(title = "i18n:invoice.risks.title", description = "i18n:invoice.risks.subtitle")
  @ButtonDeclarations({
    @ButtonDeclaration(
        key = "runPatrol",
        title = "i18n:invoice.risks.runPatrol",
        authority = "invoice.risks.manage",
        icon = "RadarChartOutlined",
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = -1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "acknowledge",
        title = "i18n:invoice.risks.acknowledge",
        authority = "invoice.risks.manage",
        icon = "EyeOutlined",
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.DEFAULT),
    @ButtonDeclaration(
        key = "resolve",
        title = "i18n:invoice.risks.resolve",
        authority = "invoice.risks.manage",
        icon = "CheckCircleOutlined",
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        type = ButtonType.PRIMARY,
        variant = ButtonVariantTypes.SOLID)
  })
  @TableQuery(
      value = {
        @QueryField("alertType"),
        @QueryField("severity"),
        @QueryField("status"),
        @QueryField("title"),
        @QueryField("invoiceId"),
        @QueryField("resolvedBy"),
        @QueryField("resolvedAt"),
        @QueryField("createdAt"),
        @QueryField("updatedAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record RiskAlertView(
      @Order(0)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String id,
      @Order(1)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String tenantId,
      @Order(6)
          @Schema(
              title = "i18n:invoice.risks.invoiceId",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String invoiceId,
      @Order(3)
          @DictionaryField(InvoiceDictionaryCodes.RISK_TYPE)
          @Schema(
              title = "i18n:invoice.risks.alertType",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          RiskAlertType alertType,
      @Order(2)
          @DictionaryField(InvoiceDictionaryCodes.RISK_SEVERITY)
          @Schema(
              title = "i18n:invoice.risks.severity",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String severity,
      @Order(5)
          @DictionaryField(InvoiceDictionaryCodes.RISK_STATUS)
          @Schema(
              title = "i18n:invoice.risks.status",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          RiskAlertStatus status,
      @Order(4)
          @Schema(
              title = "i18n:invoice.risks.alertTitle",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String title,
      @Order(10)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String description,
      @Order(11)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String relatedInvoiceId,
      @Order(12)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<String> affectedRecordIds,
      @Order(13)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          List<String> affectedAllocationIds,
      @Order(14)
          @Schema(
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String resolutionNote,
      @Order(7)
          @ReferenceLabelField
          @Schema(
              title = "i18n:invoice.risks.resolvedBy",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String resolvedBy,
      @Order(8)
          @Schema(
              title = "i18n:invoice.risks.resolvedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant resolvedAt,
      @Order(9)
          @Schema(
              title = "i18n:invoice.field.createdAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant createdAt,
      @Order(15)
          @Schema(
              title = "i18n:invoice.field.updatedAt",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          Instant updatedAt,
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY)
          @JsonProperty("$displayLabels")
          @JsonInclude(JsonInclude.Include.NON_EMPTY)
          Map<String, ReferenceLabel> displayLabels) {

    /** Defensively copies affected id lists. */
    public RiskAlertView {
      affectedRecordIds = immutableList(affectedRecordIds);
      affectedAllocationIds = immutableList(affectedAllocationIds);
      displayLabels =
          displayLabels == null || displayLabels.isEmpty() ? null : immutableNullableMap(displayLabels);
    }

    /** Backward-compatible constructor omitting {@code displayLabels}. */
    public RiskAlertView(
        final String id,
        final String tenantId,
        final String invoiceId,
        final RiskAlertType alertType,
        final String severity,
        final RiskAlertStatus status,
        final String title,
        final String description,
        final String relatedInvoiceId,
        final List<String> affectedRecordIds,
        final List<String> affectedAllocationIds,
        final String resolutionNote,
        final String resolvedBy,
        final Instant resolvedAt,
        final Instant createdAt,
        final Instant updatedAt) {
      this(
          id,
          tenantId,
          invoiceId,
          alertType,
          severity,
          status,
          title,
          description,
          relatedInvoiceId,
          affectedRecordIds,
          affectedAllocationIds,
          resolutionNote,
          resolvedBy,
          resolvedAt,
          createdAt,
          updatedAt,
          null);
    }
  }

  /**
   * Request payload to acknowledge or resolve a risk alert ticket.
   *
   * @param status target status (ACKNOWLEDGED or RESOLVED)
   * @param resolutionNote finance handling conclusion
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record ResolveRiskAlertRequest(RiskAlertStatus status, String resolutionNote) {}

  /**
   * Personal and shared invoice wallet summary metrics (used by wallet header and portal widget).
   *
   * @param totalOwnCount total invoices owned by the user
   * @param unusedCount unused own invoices count
   * @param partiallyUsedCount partially used own invoices count
   * @param fullyUsedCount fully used own invoices count
   * @param ownAvailableGross sum of remaining available gross across own invoices
   * @param sharedWithMeCount active invoices shared with the user or their departments
   * @param sharedAvailableGross sum of available gross across shared invoices
   * @param enterprisePoolCount enterprise pool invoices with remaining quota
   * @param openRiskAlertCount open risk alerts in the tenant
   */
  public record InvoiceWalletSummaryView(
      long totalOwnCount,
      long unusedCount,
      long partiallyUsedCount,
      long fullyUsedCount,
      BigDecimal ownAvailableGross,
      long sharedWithMeCount,
      BigDecimal sharedAvailableGross,
      long enterprisePoolCount,
      long openRiskAlertCount) {}

  /**
   * Tenant input VAT and invoice amount analytics view (used by finance cockpit and tax filings).
   *
   * @param tenantId tenant id
   * @param dateRange applied date range label
   * @param invoiceCount total invoices in range
   * @param totalGrossAmount sum of gross invoice amounts
   * @param totalNetAmount sum of net amounts excluding tax
   * @param totalTaxAmount sum of invoice tax amounts
   * @param verifiedDeductibleTaxTotal verified deductible input VAT total across allocations
   * @param nonDeductibleTaxTotal non-deductible VAT total
   * @param grossByCategory gross amount breakdown keyed by {@link InvoiceCategory} name
   * @param taxByCategory tax amount breakdown keyed by {@link InvoiceCategory} name
   */
  public record InvoiceTaxAnalyticsView(
      String tenantId,
      String dateRange,
      long invoiceCount,
      BigDecimal totalGrossAmount,
      BigDecimal totalNetAmount,
      BigDecimal totalTaxAmount,
      BigDecimal verifiedDeductibleTaxTotal,
      BigDecimal nonDeductibleTaxTotal,
      Map<String, BigDecimal> grossByCategory,
      Map<String, BigDecimal> taxByCategory) {

    /** Defensively copies breakdown maps. */
    public InvoiceTaxAnalyticsView {
      grossByCategory = immutableNullableMap(grossByCategory);
      taxByCategory = immutableNullableMap(taxByCategory);
    }
  }

  /**
   * Tenant compliance, verification, reuse, and risk alert analytics view.
   *
   * @param tenantId tenant id
   * @param dateRange applied date range label
   * @param totalInvoices total active invoices in range
   * @param verifiedCount count of VERIFIED or SANDBOX_VERIFIED invoices
   * @param verificationRate ratio of verified invoices (0.0000 ~ 1.0000)
   * @param redFlushedOrVoidedCount count of RED_FLUSHED, PARTIAL_RED_FLUSHED, or VOIDED invoices
   * @param multiClaimInvoiceCount count of invoices reused across multiple allocations/workflows
   * @param activeReservationCount count of currently RESERVED allocations
   * @param openRiskAlerts count of OPEN risk alerts
   * @param riskAlertsByType open alert counts keyed by {@link RiskAlertType} name
   */
  public record InvoiceComplianceAnalyticsView(
      String tenantId,
      String dateRange,
      long totalInvoices,
      long verifiedCount,
      BigDecimal verificationRate,
      long redFlushedOrVoidedCount,
      long multiClaimInvoiceCount,
      long activeReservationCount,
      long openRiskAlerts,
      Map<String, Long> riskAlertsByType) {

    /** Defensively copies alert breakdown map. */
    public InvoiceComplianceAnalyticsView {
      riskAlertsByType = immutableNullableMap(riskAlertsByType);
    }
  }

  /**
   * Read-only option representing an available AI vision/multimodal model for OCR channel setup.
   *
   * @param modelDefinitionId AI model definition id
   * @param modelId remote vendor model identifier
   * @param displayName human-readable model display name
   * @param providerId AI provider definition id
   * @param providerName AI provider display name
   * @param modelType normalized AI model type ({@code MULTIMODAL} or {@code LLM})
   * @param scopeType ownership scope ({@code SYSTEM} or {@code TENANT})
   * @param multimodal whether the model is explicitly multimodal
   */
  public record AiVisionModelOption(
      String modelDefinitionId,
      String modelId,
      String displayName,
      String providerId,
      @Nullable String providerName,
      String modelType,
      String scopeType,
      boolean multimodal) {}

  /**
   * Trusted callback command dispatched by the scheduler module to trigger a tenant-scoped
   * red-flush/void re-verification patrol batch.
   *
   * @param tenantId target tenant identifier
   * @param jobId scheduler job definition identifier (nullable for direct manual run)
   * @param executionId scheduler execution identifier (nullable for direct manual run)
   * @param payloadJson optional JSON string carrying patrol parameter overrides
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record InvoicePatrolExecutionCommand(
      String tenantId,
      @Nullable String jobId,
      @Nullable String executionId,
      @Nullable String payloadJson) {}

  /**
   * Structured batch execution metrics returned after running one red-flush re-verification patrol.
   *
   * @param scannedCount number of candidate invoices scanned
   * @param verifiedCount number of invoices verified as normal/valid
   * @param riskFlaggedCount number of invoices flagged as RED_FLUSHED/VOIDED/PARTIAL_RED_FLUSHED/ABNORMAL
   * @param alertsCreatedCount number of new OPEN risk alerts created during this batch
   * @param failedCount number of invoices whose verification failed or raised an error
   * @param summary human-readable Chinese execution summary
   */
  public record InvoicePatrolExecutionResult(
      int scannedCount,
      int verifiedCount,
      int riskFlaggedCount,
      int alertsCreatedCount,
      int failedCount,
      String summary) {}

  /**
   * Current tenant's scheduled red-flush re-verification patrol configuration and scheduler status.
   *
   * @param enabled whether recurring db-scheduler patrol is currently active
   * @param cronExpression recurring cron expression
   * @param zoneId IANA timezone identifier (for example {@code Asia/Shanghai})
   * @param lookbackDays maximum invoice issue-date lookback window in days
   * @param minAmount minimum invoice gross amount included in patrol
   * @param recheckIntervalDays minimum days elapsed since last verification before rechecking
   * @param batchSize maximum candidate invoices processed per patrol run
   * @param jobId linked scheduler job id when persisted
   * @param status scheduler job lifecycle status ({@code ACTIVE}, {@code CANCELLED}, {@code DISABLED}, etc.)
   * @param nextFireAt next scheduled execution timestamp
   * @param lastFireAt most recent scheduled execution timestamp
   * @param lastExecutionSummary most recent execution summary or error diagnostic
   */
  public record InvoicePatrolScheduleView(
      boolean enabled,
      String cronExpression,
      String zoneId,
      int lookbackDays,
      BigDecimal minAmount,
      int recheckIntervalDays,
      int batchSize,
      @Nullable String jobId,
      String status,
      @Nullable Instant nextFireAt,
      @Nullable Instant lastFireAt,
      @Nullable String lastExecutionSummary) {}

  /**
   * Request payload to configure, enable, or disable the tenant's scheduled red-flush patrol.
   *
   * @param enabled whether the recurring patrol job should be active
   * @param cronExpression recurring 5-field or 6-field cron expression
   * @param zoneId optional IANA timezone identifier (defaults to {@code Asia/Shanghai})
   * @param lookbackDays optional lookback window in days (1 ~ 3650, defaults to 180)
   * @param minAmount optional minimum gross amount threshold
   * @param recheckIntervalDays optional minimum days since last verification (0 ~ 365)
   * @param batchSize optional maximum batch size per run (1 ~ 500, defaults to 100)
   */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record UpdateInvoicePatrolScheduleRequest(
      @Nullable Boolean enabled,
      @Nullable String cronExpression,
      @Nullable String zoneId,
      @Nullable Integer lookbackDays,
      @Nullable BigDecimal minAmount,
      @Nullable Integer recheckIntervalDays,
      @Nullable Integer batchSize) {}
}
