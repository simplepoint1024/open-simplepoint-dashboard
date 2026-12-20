package org.simplepoint.plugin.invoice.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Multi-workflow, multi-subject, and cross-user invoice allocation ledger entry linking a physical
 * invoice (and optional commodity line) to a specific business claim and workflow instance.
 */
@Entity
@Table(
    name = "simpoint_inv_allocations",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_inv_alloc_idem",
          columnNames = {"tenant_id", "idempotency_key"})
    },
    indexes = {
      @Index(name = "idx_inv_alloc_cmd_idem", columnList = "tenant_id, command_idempotency_key"),
      @Index(name = "idx_inv_alloc_tenant_record", columnList = "tenant_id, source_record_id"),
      @Index(name = "idx_inv_alloc_invoice_status", columnList = "invoice_id, allocation_status"),
      @Index(name = "idx_inv_alloc_tenant_bill_no", columnList = "tenant_id, source_bill_no")
    })
public class InvoiceAllocationEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "invoice_id", length = 64, nullable = false)
  private String invoiceId;

  @Column(name = "invoice_line_id", length = 64)
  private String invoiceLineId;

  @Column(name = "idempotency_key", length = 160, nullable = false)
  private String idempotencyKey;

  @Column(name = "command_idempotency_key", length = 128, nullable = false)
  private String commandIdempotencyKey;

  @Column(name = "split_mode", length = 24, nullable = false)
  private String splitMode;

  @Column(name = "source_app_id", length = 64)
  private String sourceAppId;

  @Column(name = "source_form_id", length = 64)
  private String sourceFormId;

  @Column(name = "source_page_id", length = 64)
  private String sourcePageId;

  @Column(name = "source_record_id", length = 128, nullable = false)
  private String sourceRecordId;

  @Column(name = "source_bill_no", length = 128)
  private String sourceBillNo;

  @Column(name = "source_title", length = 255)
  private String sourceTitle;

  @Column(name = "source_detail_row_id", length = 128)
  private String sourceDetailRowId;

  @Column(name = "workflow_instance_id", length = 128)
  private String workflowInstanceId;

  @Column(name = "claimant_user_id", length = 128, nullable = false)
  private String claimantUserId;

  @Column(name = "claimant_display_name", length = 160)
  private String claimantDisplayName;

  @Column(name = "expense_subject_code", length = 64)
  private String expenseSubjectCode;

  @Column(name = "budget_ledger_id", length = 64)
  private String budgetLedgerId;

  @Column(name = "allocated_gross", precision = 18, scale = 2, nullable = false)
  private BigDecimal allocatedGross;

  @Column(name = "allocated_net", precision = 18, scale = 2, nullable = false)
  private BigDecimal allocatedNet;

  @Column(name = "allocated_tax", precision = 18, scale = 2, nullable = false)
  private BigDecimal allocatedTax;

  @Column(name = "tax_deductible", nullable = false)
  private boolean taxDeductible;

  @Column(name = "deductible_tax_amount", precision = 18, scale = 2, nullable = false)
  private BigDecimal deductibleTaxAmount;

  @Column(name = "budget_basis", length = 32, nullable = false)
  private String budgetBasis;

  @Column(name = "expense_book_amount", precision = 18, scale = 2, nullable = false)
  private BigDecimal expenseBookAmount;

  @Column(name = "allocation_status", length = 24, nullable = false)
  private String allocationStatus;

  @Column(name = "prior_status", length = 24)
  private String priorStatus;

  @Column(name = "reason", length = 500)
  private String reason;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "created_by", length = 128)
  private String createdBy;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Version
  @Column(name = "version")
  private Long version;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(final String tenantId) {
    this.tenantId = tenantId;
  }

  public String getInvoiceId() {
    return invoiceId;
  }

  public void setInvoiceId(final String invoiceId) {
    this.invoiceId = invoiceId;
  }

  public String getInvoiceLineId() {
    return invoiceLineId;
  }

  public void setInvoiceLineId(final String invoiceLineId) {
    this.invoiceLineId = invoiceLineId;
  }

  public String getIdempotencyKey() {
    return idempotencyKey;
  }

  public void setIdempotencyKey(final String idempotencyKey) {
    this.idempotencyKey = idempotencyKey;
  }

  public String getCommandIdempotencyKey() {
    return commandIdempotencyKey;
  }

  public void setCommandIdempotencyKey(final String commandIdempotencyKey) {
    this.commandIdempotencyKey = commandIdempotencyKey;
  }

  public String getSplitMode() {
    return splitMode;
  }

  public void setSplitMode(final String splitMode) {
    this.splitMode = splitMode;
  }

  public String getSourceAppId() {
    return sourceAppId;
  }

  public void setSourceAppId(final String sourceAppId) {
    this.sourceAppId = sourceAppId;
  }

  public String getSourceFormId() {
    return sourceFormId;
  }

  public void setSourceFormId(final String sourceFormId) {
    this.sourceFormId = sourceFormId;
  }

  public String getSourcePageId() {
    return sourcePageId;
  }

  public void setSourcePageId(final String sourcePageId) {
    this.sourcePageId = sourcePageId;
  }

  public String getSourceRecordId() {
    return sourceRecordId;
  }

  public void setSourceRecordId(final String sourceRecordId) {
    this.sourceRecordId = sourceRecordId;
  }

  public String getSourceBillNo() {
    return sourceBillNo;
  }

  public void setSourceBillNo(final String sourceBillNo) {
    this.sourceBillNo = sourceBillNo;
  }

  public String getSourceTitle() {
    return sourceTitle;
  }

  public void setSourceTitle(final String sourceTitle) {
    this.sourceTitle = sourceTitle;
  }

  public String getSourceDetailRowId() {
    return sourceDetailRowId;
  }

  public void setSourceDetailRowId(final String sourceDetailRowId) {
    this.sourceDetailRowId = sourceDetailRowId;
  }

  public String getWorkflowInstanceId() {
    return workflowInstanceId;
  }

  public void setWorkflowInstanceId(final String workflowInstanceId) {
    this.workflowInstanceId = workflowInstanceId;
  }

  public String getClaimantUserId() {
    return claimantUserId;
  }

  public void setClaimantUserId(final String claimantUserId) {
    this.claimantUserId = claimantUserId;
  }

  public String getClaimantDisplayName() {
    return claimantDisplayName;
  }

  public void setClaimantDisplayName(final String claimantDisplayName) {
    this.claimantDisplayName = claimantDisplayName;
  }

  public String getExpenseSubjectCode() {
    return expenseSubjectCode;
  }

  public void setExpenseSubjectCode(final String expenseSubjectCode) {
    this.expenseSubjectCode = expenseSubjectCode;
  }

  public String getBudgetLedgerId() {
    return budgetLedgerId;
  }

  public void setBudgetLedgerId(final String budgetLedgerId) {
    this.budgetLedgerId = budgetLedgerId;
  }

  public BigDecimal getAllocatedGross() {
    return allocatedGross;
  }

  public void setAllocatedGross(final BigDecimal allocatedGross) {
    this.allocatedGross = allocatedGross;
  }

  public BigDecimal getAllocatedNet() {
    return allocatedNet;
  }

  public void setAllocatedNet(final BigDecimal allocatedNet) {
    this.allocatedNet = allocatedNet;
  }

  public BigDecimal getAllocatedTax() {
    return allocatedTax;
  }

  public void setAllocatedTax(final BigDecimal allocatedTax) {
    this.allocatedTax = allocatedTax;
  }

  public boolean isTaxDeductible() {
    return taxDeductible;
  }

  public void setTaxDeductible(final boolean taxDeductible) {
    this.taxDeductible = taxDeductible;
  }

  public BigDecimal getDeductibleTaxAmount() {
    return deductibleTaxAmount;
  }

  public void setDeductibleTaxAmount(final BigDecimal deductibleTaxAmount) {
    this.deductibleTaxAmount = deductibleTaxAmount;
  }

  public String getBudgetBasis() {
    return budgetBasis;
  }

  public void setBudgetBasis(final String budgetBasis) {
    this.budgetBasis = budgetBasis;
  }

  public BigDecimal getExpenseBookAmount() {
    return expenseBookAmount;
  }

  public void setExpenseBookAmount(final BigDecimal expenseBookAmount) {
    this.expenseBookAmount = expenseBookAmount;
  }

  public String getAllocationStatus() {
    return allocationStatus;
  }

  public void setAllocationStatus(final String allocationStatus) {
    this.allocationStatus = allocationStatus;
  }

  public String getPriorStatus() {
    return priorStatus;
  }

  public void setPriorStatus(final String priorStatus) {
    this.priorStatus = priorStatus;
  }

  public String getReason() {
    return reason;
  }

  public void setReason(final String reason) {
    this.reason = reason;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(final Instant createdAt) {
    this.createdAt = createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(final Instant updatedAt) {
    this.updatedAt = updatedAt;
  }

  public String getCreatedBy() {
    return createdBy;
  }

  public void setCreatedBy(final String createdBy) {
    this.createdBy = createdBy;
  }

  public String getUpdatedBy() {
    return updatedBy;
  }

  public void setUpdatedBy(final String updatedBy) {
    this.updatedBy = updatedBy;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }
}
