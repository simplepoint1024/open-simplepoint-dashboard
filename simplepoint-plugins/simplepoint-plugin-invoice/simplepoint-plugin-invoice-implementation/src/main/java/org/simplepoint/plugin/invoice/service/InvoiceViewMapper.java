package org.simplepoint.plugin.invoice.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAccountingEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAllocationEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceAllocationEventEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceComplianceRuleEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceLineEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceProviderConfigEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceRiskAlertEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceShareGrantEntity;
import org.simplepoint.plugin.invoice.api.entity.InvoiceVerificationEntity;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationEventView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BudgetBasis;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ComplianceRuleConfigView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ExtractionConfidence;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceEntityView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceLineView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceUsageStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceVerifyStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.OwnershipScope;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderCategory;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderConfigView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ProviderScope;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RiskAlertView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RuleAction;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ShareGrantView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ShareTargetType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SplitMode;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.TaxpayerType;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerificationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.VerifyStage;
import org.springframework.stereotype.Component;

/**
 * Cohesive mapper converting invoice JPA entities into transportable DTO views, deriving quota
 * usage statuses, and building the self-contained {@code field.invoice@1} JSON snapshot payload.
 */
@Component
public class InvoiceViewMapper {

  private final InvoiceJsonSupport jsonSupport;
  private final InvoiceCredentialCipher credentialCipher;

  /**
   * Creates the entity-to-DTO view mapper.
   *
   * @param jsonSupport JSON helper
   * @param credentialCipher credential cipher for secret masking
   */
  public InvoiceViewMapper(
      final InvoiceJsonSupport jsonSupport, final InvoiceCredentialCipher credentialCipher) {
    this.jsonSupport = jsonSupport;
    this.credentialCipher = credentialCipher;
  }

  /** Derives the {@link InvoiceUsageStatus} from total, reserved, and consumed gross amounts. */
  public static InvoiceUsageStatus deriveUsageStatus(final InvoiceEntity invoice) {
    BigDecimal total = InvoiceAllocationCalculator.scaleMoney(invoice.getTotalAmount());
    BigDecimal used =
        InvoiceAllocationCalculator.scaleMoney(invoice.getReservedGross())
            .add(InvoiceAllocationCalculator.scaleMoney(invoice.getConsumedGross()));
    if (used.signum() <= 0) {
      return InvoiceUsageStatus.UNUSED;
    }
    if (total.signum() > 0 && used.compareTo(total) >= 0) {
      return InvoiceUsageStatus.FULLY_USED;
    }
    return InvoiceUsageStatus.PARTIALLY_USED;
  }

  /** Computes remaining available gross amount for an invoice. */
  public static BigDecimal availableGross(final InvoiceEntity invoice) {
    BigDecimal total = InvoiceAllocationCalculator.scaleMoney(invoice.getTotalAmount());
    BigDecimal used =
        InvoiceAllocationCalculator.scaleMoney(invoice.getReservedGross())
            .add(InvoiceAllocationCalculator.scaleMoney(invoice.getConsumedGross()));
    BigDecimal rem = total.subtract(used);
    return rem.signum() < 0 ? InvoiceAllocationCalculator.ZERO_MONEY : rem;
  }

  /** Computes remaining available net amount for an invoice. */
  public static BigDecimal availableNet(final InvoiceEntity invoice) {
    BigDecimal total = InvoiceAllocationCalculator.scaleMoney(invoice.getAmountExclTax());
    BigDecimal used =
        InvoiceAllocationCalculator.scaleMoney(invoice.getReservedNet())
            .add(InvoiceAllocationCalculator.scaleMoney(invoice.getConsumedNet()));
    BigDecimal rem = total.subtract(used);
    return rem.signum() < 0 ? InvoiceAllocationCalculator.ZERO_MONEY : rem;
  }

  /** Computes remaining available tax amount for an invoice. */
  public static BigDecimal availableTax(final InvoiceEntity invoice) {
    BigDecimal total = InvoiceAllocationCalculator.scaleMoney(invoice.getTaxAmount());
    BigDecimal used =
        InvoiceAllocationCalculator.scaleMoney(invoice.getReservedTax())
            .add(InvoiceAllocationCalculator.scaleMoney(invoice.getConsumedTax()));
    BigDecimal rem = total.subtract(used);
    return rem.signum() < 0 ? InvoiceAllocationCalculator.ZERO_MONEY : rem;
  }

  /** Converts a line entity into {@link InvoiceLineView}. */
  public InvoiceLineView toLineView(final InvoiceLineEntity line) {
    BigDecimal usedGross =
        InvoiceAllocationCalculator.scaleMoney(line.getReservedGross())
            .add(InvoiceAllocationCalculator.scaleMoney(line.getConsumedGross()));
    BigDecimal usedNet =
        InvoiceAllocationCalculator.scaleMoney(line.getReservedNet())
            .add(InvoiceAllocationCalculator.scaleMoney(line.getConsumedNet()));
    BigDecimal usedTax =
        InvoiceAllocationCalculator.scaleMoney(line.getReservedTax())
            .add(InvoiceAllocationCalculator.scaleMoney(line.getConsumedTax()));
    BigDecimal availGross =
        InvoiceAllocationCalculator.scaleMoney(line.getLineGross()).subtract(usedGross);
    BigDecimal availNet =
        InvoiceAllocationCalculator.scaleMoney(line.getLineNet()).subtract(usedNet);
    BigDecimal availTax =
        InvoiceAllocationCalculator.scaleMoney(line.getLineTax()).subtract(usedTax);
    return new InvoiceLineView(
        line.getId(),
        line.getInvoiceId(),
        line.getLineNo(),
        line.getGoodsName(),
        line.getSpecification(),
        line.getUnit(),
        line.getQuantity(),
        line.getUnitPrice(),
        line.getTaxClassCode(),
        line.getTaxRate(),
        line.isDeductibleDefault(),
        InvoiceAllocationCalculator.scaleMoney(line.getLineNet()),
        InvoiceAllocationCalculator.scaleMoney(line.getLineTax()),
        InvoiceAllocationCalculator.scaleMoney(line.getLineGross()),
        InvoiceAllocationCalculator.scaleMoney(line.getReservedGross()),
        InvoiceAllocationCalculator.scaleMoney(line.getConsumedGross()),
        availGross.signum() < 0 ? InvoiceAllocationCalculator.ZERO_MONEY : availGross,
        availNet.signum() < 0 ? InvoiceAllocationCalculator.ZERO_MONEY : availNet,
        availTax.signum() < 0 ? InvoiceAllocationCalculator.ZERO_MONEY : availTax);
  }

  /** Converts an invoice entity with hydrated metadata into {@link InvoiceView}. */
  public InvoiceView toInvoiceView(
      final InvoiceEntity invoice,
      final List<InvoiceLineEntity> lines,
      final InvoiceComplianceReport complianceReport,
      final int activeShareCount,
      final int activeAllocationCount,
      final boolean canEdit,
      final boolean canShare) {
    List<InvoiceLineView> lineViews =
        lines == null ? List.of() : lines.stream().map(this::toLineView).toList();
    return new InvoiceView(
        invoice.getId(),
        invoice.getTenantId(),
        invoice.getDedupKey(),
        parseEnum(InvoiceCategory.class, invoice.getInvoiceCategory(), InvoiceCategory.OTHER),
        invoice.getInvoiceNo(),
        invoice.getInvoiceCode(),
        invoice.getCheckCode(),
        invoice.getIssueDate(),
        invoice.getBuyerName(),
        invoice.getBuyerTaxNo(),
        invoice.getSellerName(),
        invoice.getSellerTaxNo(),
        InvoiceAllocationCalculator.scaleMoney(invoice.getTotalAmount()),
        InvoiceAllocationCalculator.scaleMoney(invoice.getAmountExclTax()),
        InvoiceAllocationCalculator.scaleMoney(invoice.getTaxAmount()),
        InvoiceAllocationCalculator.scaleMoney(invoice.getReservedGross()),
        InvoiceAllocationCalculator.scaleMoney(invoice.getConsumedGross()),
        InvoiceAllocationCalculator.scaleMoney(invoice.getReservedNet()),
        InvoiceAllocationCalculator.scaleMoney(invoice.getConsumedNet()),
        InvoiceAllocationCalculator.scaleMoney(invoice.getReservedTax()),
        InvoiceAllocationCalculator.scaleMoney(invoice.getConsumedTax()),
        availableGross(invoice),
        availableNet(invoice),
        availableTax(invoice),
        parseEnum(InvoiceUsageStatus.class, invoice.getUsageStatus(), InvoiceUsageStatus.UNUSED),
        parseEnum(
            InvoiceVerifyStatus.class,
            invoice.getVerifyStatus(),
            InvoiceVerifyStatus.UNVERIFIED),
        invoice.getLastVerifiedAt(),
        parseEnum(OwnershipScope.class, invoice.getOwnershipScope(), OwnershipScope.PRIVATE),
        invoice.getOwnerUserId(),
        invoice.getStorageObjectId(),
        invoice.getFileName(),
        invoice.getFileSha256(),
        parseEnum(
            ExtractionConfidence.class,
            invoice.getExtractionConfidence(),
            ExtractionConfidence.MANUAL),
        invoice.getExtractionSource(),
        invoice.getRemark(),
        lineViews,
        complianceReport,
        activeShareCount,
        activeAllocationCount,
        canEdit,
        canShare,
        invoice.getCreatedAt(),
        invoice.getUpdatedAt(),
        invoice.getVersion());
  }

  /** Converts an accounting entity into {@link InvoiceEntityView}. */
  public InvoiceEntityView toAccountingEntityView(final InvoiceAccountingEntity entity) {
    return new InvoiceEntityView(
        entity.getId(),
        entity.getTenantId(),
        entity.getEntityName(),
        entity.getTaxNo(),
        parseEnum(TaxpayerType.class, entity.getTaxpayerType(), TaxpayerType.GENERAL),
        parseEnum(BudgetBasis.class, entity.getDefaultBudgetBasis(), BudgetBasis.GROSS),
        entity.isDefaultEntity(),
        entity.isEnabled(),
        entity.getCreatedAt(),
        entity.getUpdatedAt(),
        entity.getVersion());
  }

  /** Converts a share grant entity into {@link ShareGrantView}. */
  public ShareGrantView toShareGrantView(final InvoiceShareGrantEntity entity) {
    return new ShareGrantView(
        entity.getId(),
        entity.getInvoiceId(),
        parseEnum(ShareTargetType.class, entity.getGrantTargetType(), ShareTargetType.USER),
        entity.getGrantTargetId(),
        entity.getGrantTargetName(),
        entity.getMaxShareGross() == null
            ? null
            : InvoiceAllocationCalculator.scaleMoney(entity.getMaxShareGross()),
        entity.getGrantStatus(),
        entity.getGrantedBy(),
        entity.getGrantedAt(),
        entity.getRevokedBy(),
        entity.getRevokedAt());
  }

  /** Converts an allocation entity into {@link AllocationView}. */
  public AllocationView toAllocationView(final InvoiceAllocationEntity entity) {
    return new AllocationView(
        entity.getId(),
        entity.getTenantId(),
        entity.getInvoiceId(),
        entity.getInvoiceLineId(),
        entity.getIdempotencyKey(),
        parseEnum(SplitMode.class, entity.getSplitMode(), SplitMode.FULL),
        entity.getSourceAppId(),
        entity.getSourceFormId(),
        entity.getSourceRecordId(),
        entity.getSourceDetailRowId(),
        entity.getWorkflowInstanceId(),
        entity.getClaimantUserId(),
        entity.getExpenseSubjectCode(),
        entity.getBudgetLedgerId(),
        InvoiceAllocationCalculator.scaleMoney(entity.getAllocatedGross()),
        InvoiceAllocationCalculator.scaleMoney(entity.getAllocatedNet()),
        InvoiceAllocationCalculator.scaleMoney(entity.getAllocatedTax()),
        entity.isTaxDeductible(),
        InvoiceAllocationCalculator.scaleMoney(entity.getDeductibleTaxAmount()),
        parseEnum(BudgetBasis.class, entity.getBudgetBasis(), BudgetBasis.GROSS),
        InvoiceAllocationCalculator.scaleMoney(entity.getExpenseBookAmount()),
        parseEnum(AllocationStatus.class, entity.getAllocationStatus(), AllocationStatus.RESERVED),
        entity.getReason(),
        entity.getCreatedAt(),
        entity.getUpdatedAt(),
        entity.getSourcePageId(),
        entity.getSourceBillNo(),
        entity.getSourceTitle(),
        entity.getClaimantDisplayName());
  }

  /** Converts an allocation event entity into {@link AllocationEventView}. */
  public AllocationEventView toAllocationEventView(final InvoiceAllocationEventEntity entity) {
    return new AllocationEventView(
        entity.getId(),
        entity.getAllocationId(),
        entity.getInvoiceId(),
        entity.getEventType(),
        entity.getActorUserId(),
        entity.getSourceRecordId(),
        entity.getWorkflowInstanceId(),
        InvoiceAllocationCalculator.scaleMoney(entity.getDeltaGross()),
        InvoiceAllocationCalculator.scaleMoney(entity.getDeltaNet()),
        InvoiceAllocationCalculator.scaleMoney(entity.getDeltaTax()),
        entity.getBeforeStatus(),
        entity.getAfterStatus(),
        entity.getReason(),
        entity.getCreatedAt());
  }

  /** Converts a verification history entity into {@link VerificationView}. */
  public VerificationView toVerificationView(final InvoiceVerificationEntity entity) {
    return new VerificationView(
        entity.getId(),
        entity.getInvoiceId(),
        parseEnum(VerifyStage.class, entity.getVerifyStage(), VerifyStage.MANUAL),
        entity.getProviderId(),
        entity.getProviderCode(),
        entity.getProviderType(),
        parseEnum(
            InvoiceVerifyStatus.class, entity.getVerifyStatus(), InvoiceVerifyStatus.UNVERIFIED),
        entity.getProviderStatus(),
        entity.isSandbox(),
        entity.getMessage(),
        entity.getVerifiedBy(),
        entity.getVerifiedAt());
  }

  /** Converts a provider config entity into {@link ProviderConfigView} without exposing plaintext secrets. */
  public ProviderConfigView toProviderConfigView(final InvoiceProviderConfigEntity entity) {
    boolean hasSecret =
        entity.getEncryptedSecret() != null && !entity.getEncryptedSecret().isBlank();
    Map<String, String> extraConfig = new LinkedHashMap<>(jsonSupport.parseStringMap(entity.getExtraConfigJson()));
    extraConfig.keySet().removeIf(k -> k != null && "tenantId".equalsIgnoreCase(k.trim()));
    return new ProviderConfigView(
        entity.getId(),
        parseEnum(ProviderScope.class, entity.getScopeType(), ProviderScope.TENANT),
        entity.getTenantId(),
        parseEnum(ProviderCategory.class, entity.getCategory(), ProviderCategory.VERIFICATION),
        entity.getCode(),
        entity.getName(),
        entity.getProviderType(),
        entity.getEndpointUrl(),
        entity.getAppId(),
        entity.getAppKey(),
        hasSecret ? credentialCipher.maskEncryptedSecret(entity.getEncryptedSecret()) : null,
        hasSecret,
        extraConfig,
        entity.getTimeoutMs(),
        entity.isEnabled(),
        entity.isDefaultProvider(),
        entity.getLastTestStatus(),
        entity.getLastTestMessage(),
        entity.getLastTestedAt(),
        entity.getCreatedAt(),
        entity.getUpdatedAt(),
        entity.getVersion());
  }

  /** Converts a compliance rule entity into {@link ComplianceRuleConfigView}. */
  public ComplianceRuleConfigView toComplianceRuleView(final InvoiceComplianceRuleEntity entity) {
    return new ComplianceRuleConfigView(
        entity.getId(),
        entity.getTenantId(),
        parseEnum(RuleAction.class, entity.getBuyerMatchAction(), RuleAction.BLOCK),
        parseEnum(RuleAction.class, entity.getRequireVerifiedAction(), RuleAction.WARN),
        entity.isAllowSandboxAsVerified(),
        entity.getIssueDateMaxDays(),
        parseEnum(RuleAction.class, entity.getIssueDateAction(), RuleAction.WARN),
        parseEnum(RuleAction.class, entity.getCrossYearAction(), RuleAction.WARN),
        parseEnum(RuleAction.class, entity.getSensitiveGoodsAction(), RuleAction.WARN),
        jsonSupport.parseStringList(entity.getSensitiveGoodsKeywordsJson()),
        parseEnum(RuleAction.class, entity.getRequireOriginalArchiveAction(), RuleAction.WARN),
        entity.isPrePaymentReverifyEnabled(),
        InvoiceAllocationCalculator.scaleMoney(entity.getPrePaymentReverifyMinAmount()),
        entity.getPrePaymentReverifyIntervalDays(),
        entity.isAllowCrossUserShare(),
        parseEnum(BudgetBasis.class, entity.getDefaultBudgetBasis(), BudgetBasis.GROSS),
        entity.getUpdatedAt(),
        entity.getVersion());
  }

  /** Converts a risk alert entity into {@link RiskAlertView}. */
  public RiskAlertView toRiskAlertView(final InvoiceRiskAlertEntity entity) {
    return new RiskAlertView(
        entity.getId(),
        entity.getTenantId(),
        entity.getInvoiceId(),
        parseEnum(RiskAlertType.class, entity.getAlertType(), RiskAlertType.VERIFY_FAILED),
        entity.getSeverity(),
        parseEnum(RiskAlertStatus.class, entity.getStatus(), RiskAlertStatus.OPEN),
        entity.getTitle(),
        entity.getDescription(),
        entity.getRelatedInvoiceId(),
        jsonSupport.parseStringList(entity.getAffectedRecordIdsJson()),
        jsonSupport.parseStringList(entity.getAffectedAllocationIdsJson()),
        entity.getResolutionNote(),
        entity.getResolvedBy(),
        entity.getResolvedAt(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  /**
   * Builds the self-contained {@code field.invoice@1} JSON snapshot map persisted inside low-code
   * form records so historical claims degrade cleanly to read-only summaries after plugin removal.
   *
   * @param allocations created or replayed allocation views
   * @param invoicesById map of referenced invoice entities
   * @param linesById map of referenced line entities
   * @param grossTotal total gross amount
   * @param netTotal total net amount
   * @param taxTotal total tax amount
   * @param deductibleTaxTotal total deductible VAT
   * @param expenseBookTotal total expense/budget amount
   * @return structured snapshot map matching {@code field.invoice@1} contract
   */
  public Map<String, Object> buildFieldInvoiceSnapshot(
      final List<AllocationView> allocations,
      final Map<String, InvoiceEntity> invoicesById,
      final Map<String, InvoiceLineEntity> linesById,
      final BigDecimal grossTotal,
      final BigDecimal netTotal,
      final BigDecimal taxTotal,
      final BigDecimal deductibleTaxTotal,
      final BigDecimal expenseBookTotal) {
    List<Map<String, Object>> allocSnapshots = new ArrayList<>();
    for (AllocationView alloc : allocations) {
      final InvoiceEntity inv = invoicesById.get(alloc.invoiceId());
      final InvoiceLineEntity line =
          alloc.invoiceLineId() == null ? null : linesById.get(alloc.invoiceLineId());
      Map<String, Object> entry = new LinkedHashMap<>();
      entry.put("allocationId", alloc.id());
      entry.put("invoiceId", alloc.invoiceId());
      entry.put("invoiceLineId", alloc.invoiceLineId());
      entry.put("splitMode", alloc.splitMode().name());
      entry.put("allocatedGross", alloc.allocatedGross().toPlainString());
      entry.put("allocatedNet", alloc.allocatedNet().toPlainString());
      entry.put("allocatedTax", alloc.allocatedTax().toPlainString());
      entry.put("taxDeductible", alloc.taxDeductible());
      entry.put("deductibleTaxAmount", alloc.deductibleTaxAmount().toPlainString());
      entry.put("budgetBasis", alloc.budgetBasis().name());
      entry.put("expenseBookAmount", alloc.expenseBookAmount().toPlainString());

      Map<String, Object> snap = new LinkedHashMap<>();
      if (inv != null) {
        snap.put("invoiceNo", inv.getInvoiceNo());
        snap.put("invoiceCategory", inv.getInvoiceCategory());
        snap.put("sellerName", inv.getSellerName());
        snap.put("issueDate", inv.getIssueDate() == null ? null : inv.getIssueDate().toString());
        snap.put("verifyStatus", inv.getVerifyStatus());
        snap.put("totalAmount", InvoiceAllocationCalculator.scaleMoney(inv.getTotalAmount()).toPlainString());
        boolean multiClaim =
            alloc.allocatedGross().compareTo(InvoiceAllocationCalculator.scaleMoney(inv.getTotalAmount())) < 0;
        snap.put("sharedMultiClaim", multiClaim);
      }
      snap.put("goodsSummary", line != null ? line.getGoodsName() : (inv == null ? null : inv.getSellerName()));
      entry.put("snapshot", snap);
      allocSnapshots.add(entry);
    }

    Map<String, Object> totals = new LinkedHashMap<>();
    totals.put("count", allocations.size());
    totals.put("grossTotal", grossTotal.toPlainString());
    totals.put("netTotal", netTotal.toPlainString());
    totals.put("taxTotal", taxTotal.toPlainString());
    totals.put("deductibleTaxTotal", deductibleTaxTotal.toPlainString());
    totals.put("expenseBookTotal", expenseBookTotal.toPlainString());

    Map<String, Object> root = new LinkedHashMap<>();
    root.put("schemaVersion", 1);
    root.put("allocations", allocSnapshots);
    root.put("totals", totals);
    return root;
  }

  static <E extends Enum<E>> E parseEnum(
      final Class<E> enumType, final String raw, final E fallback) {
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    try {
      return Enum.valueOf(enumType, raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return fallback;
    }
  }
}
