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
import java.time.LocalDate;

/**
 * Tenant-unique physical invoice master record tracking gross/net/tax totals, real-time reserved
 * and consumed balances, authenticity verification state, ownership scope, and deduplication
 * fingerprint.
 */
@Entity
@Table(
    name = "simpoint_inv_invoices",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_inv_tenant_dedup",
          columnNames = {"tenant_id", "dedup_key"})
    },
    indexes = {
      @Index(name = "idx_inv_tenant_sha256", columnList = "tenant_id, file_sha256"),
      @Index(
          name = "idx_inv_tenant_owner_created",
          columnList = "tenant_id, owner_user_id, created_at"),
      @Index(
          name = "idx_inv_tenant_fuzzy",
          columnList = "tenant_id, issue_date, total_amount, deleted_at")
    })
public class InvoiceEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "dedup_key", length = 160, nullable = false)
  private String dedupKey;

  @Column(name = "invoice_category", length = 32, nullable = false)
  private String invoiceCategory = "OTHER";

  @Column(name = "invoice_no", length = 64)
  private String invoiceNo;

  @Column(name = "invoice_code", length = 32)
  private String invoiceCode;

  @Column(name = "check_code", length = 64)
  private String checkCode;

  @Column(name = "issue_date")
  private LocalDate issueDate;

  @Column(name = "buyer_name", length = 200)
  private String buyerName;

  @Column(name = "buyer_tax_no", length = 64)
  private String buyerTaxNo;

  @Column(name = "seller_name", length = 200)
  private String sellerName;

  @Column(name = "seller_tax_no", length = 64)
  private String sellerTaxNo;

  @Column(name = "total_amount", precision = 18, scale = 2, nullable = false)
  private BigDecimal totalAmount = BigDecimal.ZERO.setScale(2);

  @Column(name = "amount_excl_tax", precision = 18, scale = 2, nullable = false)
  private BigDecimal amountExclTax = BigDecimal.ZERO.setScale(2);

  @Column(name = "tax_amount", precision = 18, scale = 2, nullable = false)
  private BigDecimal taxAmount = BigDecimal.ZERO.setScale(2);

  @Column(name = "reserved_gross", precision = 18, scale = 2, nullable = false)
  private BigDecimal reservedGross = BigDecimal.ZERO.setScale(2);

  @Column(name = "consumed_gross", precision = 18, scale = 2, nullable = false)
  private BigDecimal consumedGross = BigDecimal.ZERO.setScale(2);

  @Column(name = "reserved_net", precision = 18, scale = 2, nullable = false)
  private BigDecimal reservedNet = BigDecimal.ZERO.setScale(2);

  @Column(name = "consumed_net", precision = 18, scale = 2, nullable = false)
  private BigDecimal consumedNet = BigDecimal.ZERO.setScale(2);

  @Column(name = "reserved_tax", precision = 18, scale = 2, nullable = false)
  private BigDecimal reservedTax = BigDecimal.ZERO.setScale(2);

  @Column(name = "consumed_tax", precision = 18, scale = 2, nullable = false)
  private BigDecimal consumedTax = BigDecimal.ZERO.setScale(2);

  @Column(name = "usage_status", length = 24, nullable = false)
  private String usageStatus = "UNUSED";

  @Column(name = "verify_status", length = 32, nullable = false)
  private String verifyStatus = "UNVERIFIED";

  @Column(name = "last_verified_at")
  private Instant lastVerifiedAt;

  @Column(name = "owner_user_id", length = 128, nullable = false)
  private String ownerUserId;

  @Column(name = "ownership_scope", length = 24, nullable = false)
  private String ownershipScope = "PRIVATE";

  @Column(name = "storage_object_id", length = 64)
  private String storageObjectId;

  @Column(name = "file_name", length = 255)
  private String fileName;

  @Column(name = "file_sha256", length = 64)
  private String fileSha256;

  @Column(name = "extraction_confidence", length = 16, nullable = false)
  private String extractionConfidence = "MANUAL";

  @Column(name = "extraction_source", length = 64)
  private String extractionSource;

  @Column(name = "record_status", length = 24, nullable = false)
  private String recordStatus = "ACTIVE";

  @Column(name = "remark", length = 500)
  private String remark;

  @Column(name = "raw_metadata_json", columnDefinition = "text")
  private String rawMetadataJson;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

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

  public String getDedupKey() {
    return dedupKey;
  }

  public void setDedupKey(final String dedupKey) {
    this.dedupKey = dedupKey;
  }

  public String getInvoiceCategory() {
    return invoiceCategory;
  }

  public void setInvoiceCategory(final String invoiceCategory) {
    this.invoiceCategory = invoiceCategory;
  }

  public String getInvoiceNo() {
    return invoiceNo;
  }

  public void setInvoiceNo(final String invoiceNo) {
    this.invoiceNo = invoiceNo;
  }

  public String getInvoiceCode() {
    return invoiceCode;
  }

  public void setInvoiceCode(final String invoiceCode) {
    this.invoiceCode = invoiceCode;
  }

  public String getCheckCode() {
    return checkCode;
  }

  public void setCheckCode(final String checkCode) {
    this.checkCode = checkCode;
  }

  public LocalDate getIssueDate() {
    return issueDate;
  }

  public void setIssueDate(final LocalDate issueDate) {
    this.issueDate = issueDate;
  }

  public String getBuyerName() {
    return buyerName;
  }

  public void setBuyerName(final String buyerName) {
    this.buyerName = buyerName;
  }

  public String getBuyerTaxNo() {
    return buyerTaxNo;
  }

  public void setBuyerTaxNo(final String buyerTaxNo) {
    this.buyerTaxNo = buyerTaxNo;
  }

  public String getSellerName() {
    return sellerName;
  }

  public void setSellerName(final String sellerName) {
    this.sellerName = sellerName;
  }

  public String getSellerTaxNo() {
    return sellerTaxNo;
  }

  public void setSellerTaxNo(final String sellerTaxNo) {
    this.sellerTaxNo = sellerTaxNo;
  }

  public BigDecimal getTotalAmount() {
    return totalAmount;
  }

  public void setTotalAmount(final BigDecimal totalAmount) {
    this.totalAmount = totalAmount;
  }

  public BigDecimal getAmountExclTax() {
    return amountExclTax;
  }

  public void setAmountExclTax(final BigDecimal amountExclTax) {
    this.amountExclTax = amountExclTax;
  }

  public BigDecimal getTaxAmount() {
    return taxAmount;
  }

  public void setTaxAmount(final BigDecimal taxAmount) {
    this.taxAmount = taxAmount;
  }

  public BigDecimal getReservedGross() {
    return reservedGross;
  }

  public void setReservedGross(final BigDecimal reservedGross) {
    this.reservedGross = reservedGross;
  }

  public BigDecimal getConsumedGross() {
    return consumedGross;
  }

  public void setConsumedGross(final BigDecimal consumedGross) {
    this.consumedGross = consumedGross;
  }

  public BigDecimal getReservedNet() {
    return reservedNet;
  }

  public void setReservedNet(final BigDecimal reservedNet) {
    this.reservedNet = reservedNet;
  }

  public BigDecimal getConsumedNet() {
    return consumedNet;
  }

  public void setConsumedNet(final BigDecimal consumedNet) {
    this.consumedNet = consumedNet;
  }

  public BigDecimal getReservedTax() {
    return reservedTax;
  }

  public void setReservedTax(final BigDecimal reservedTax) {
    this.reservedTax = reservedTax;
  }

  public BigDecimal getConsumedTax() {
    return consumedTax;
  }

  public void setConsumedTax(final BigDecimal consumedTax) {
    this.consumedTax = consumedTax;
  }

  public String getUsageStatus() {
    return usageStatus;
  }

  public void setUsageStatus(final String usageStatus) {
    this.usageStatus = usageStatus;
  }

  public String getVerifyStatus() {
    return verifyStatus;
  }

  public void setVerifyStatus(final String verifyStatus) {
    this.verifyStatus = verifyStatus;
  }

  public Instant getLastVerifiedAt() {
    return lastVerifiedAt;
  }

  public void setLastVerifiedAt(final Instant lastVerifiedAt) {
    this.lastVerifiedAt = lastVerifiedAt;
  }

  public String getOwnerUserId() {
    return ownerUserId;
  }

  public void setOwnerUserId(final String ownerUserId) {
    this.ownerUserId = ownerUserId;
  }

  public String getOwnershipScope() {
    return ownershipScope;
  }

  public void setOwnershipScope(final String ownershipScope) {
    this.ownershipScope = ownershipScope;
  }

  public String getStorageObjectId() {
    return storageObjectId;
  }

  public void setStorageObjectId(final String storageObjectId) {
    this.storageObjectId = storageObjectId;
  }

  public String getFileName() {
    return fileName;
  }

  public void setFileName(final String fileName) {
    this.fileName = fileName;
  }

  public String getFileSha256() {
    return fileSha256;
  }

  public void setFileSha256(final String fileSha256) {
    this.fileSha256 = fileSha256;
  }

  public String getExtractionConfidence() {
    return extractionConfidence;
  }

  public void setExtractionConfidence(final String extractionConfidence) {
    this.extractionConfidence = extractionConfidence;
  }

  public String getExtractionSource() {
    return extractionSource;
  }

  public void setExtractionSource(final String extractionSource) {
    this.extractionSource = extractionSource;
  }

  public String getRecordStatus() {
    return recordStatus;
  }

  public void setRecordStatus(final String recordStatus) {
    this.recordStatus = recordStatus;
  }

  public String getRemark() {
    return remark;
  }

  public void setRemark(final String remark) {
    this.remark = remark;
  }

  public String getRawMetadataJson() {
    return rawMetadataJson;
  }

  public void setRawMetadataJson(final String rawMetadataJson) {
    this.rawMetadataJson = rawMetadataJson;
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

  public Instant getDeletedAt() {
    return deletedAt;
  }

  public void setDeletedAt(final Instant deletedAt) {
    this.deletedAt = deletedAt;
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
