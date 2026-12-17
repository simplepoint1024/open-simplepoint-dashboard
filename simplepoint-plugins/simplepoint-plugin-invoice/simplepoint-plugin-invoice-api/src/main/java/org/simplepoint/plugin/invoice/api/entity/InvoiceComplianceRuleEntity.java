package org.simplepoint.plugin.invoice.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Tenant-scoped tax compliance rule set, sharing policy, pre-payment re-verification thresholds,
 * and default expense/budget accounting basis.
 */
@Entity
@Table(
    name = "simpoint_inv_compliance_rules",
    uniqueConstraints = {
      @UniqueConstraint(name = "uk_inv_compliance_tenant", columnNames = {"tenant_id"})
    })
public class InvoiceComplianceRuleEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "buyer_match_action", length = 16, nullable = false)
  private String buyerMatchAction = "BLOCK";

  @Column(name = "require_verified_action", length = 16, nullable = false)
  private String requireVerifiedAction = "WARN";

  @Column(name = "allow_sandbox_as_verified", nullable = false)
  private boolean allowSandboxAsVerified = true;

  @Column(name = "issue_date_max_days", nullable = false)
  private int issueDateMaxDays = 180;

  @Column(name = "issue_date_action", length = 16, nullable = false)
  private String issueDateAction = "WARN";

  @Column(name = "cross_year_action", length = 16, nullable = false)
  private String crossYearAction = "WARN";

  @Column(name = "sensitive_goods_action", length = 16, nullable = false)
  private String sensitiveGoodsAction = "WARN";

  @Column(name = "sensitive_goods_keywords_json", columnDefinition = "text")
  private String sensitiveGoodsKeywordsJson;

  @Column(name = "require_original_archive_action", length = 16, nullable = false)
  private String requireOriginalArchiveAction = "WARN";

  @Column(name = "pre_payment_reverify_enabled", nullable = false)
  private boolean prePaymentReverifyEnabled = true;

  @Column(name = "pre_payment_reverify_min_amount", precision = 18, scale = 2, nullable = false)
  private BigDecimal prePaymentReverifyMinAmount = new BigDecimal("5000.00");

  @Column(name = "pre_payment_reverify_interval_days", nullable = false)
  private int prePaymentReverifyIntervalDays = 7;

  @Column(name = "allow_cross_user_share", nullable = false)
  private boolean allowCrossUserShare = true;

  @Column(name = "default_budget_basis", length = 32, nullable = false)
  private String defaultBudgetBasis = "GROSS";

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

  public String getBuyerMatchAction() {
    return buyerMatchAction;
  }

  public void setBuyerMatchAction(final String buyerMatchAction) {
    this.buyerMatchAction = buyerMatchAction;
  }

  public String getRequireVerifiedAction() {
    return requireVerifiedAction;
  }

  public void setRequireVerifiedAction(final String requireVerifiedAction) {
    this.requireVerifiedAction = requireVerifiedAction;
  }

  public boolean isAllowSandboxAsVerified() {
    return allowSandboxAsVerified;
  }

  public void setAllowSandboxAsVerified(final boolean allowSandboxAsVerified) {
    this.allowSandboxAsVerified = allowSandboxAsVerified;
  }

  public int getIssueDateMaxDays() {
    return issueDateMaxDays;
  }

  public void setIssueDateMaxDays(final int issueDateMaxDays) {
    this.issueDateMaxDays = issueDateMaxDays;
  }

  public String getIssueDateAction() {
    return issueDateAction;
  }

  public void setIssueDateAction(final String issueDateAction) {
    this.issueDateAction = issueDateAction;
  }

  public String getCrossYearAction() {
    return crossYearAction;
  }

  public void setCrossYearAction(final String crossYearAction) {
    this.crossYearAction = crossYearAction;
  }

  public String getSensitiveGoodsAction() {
    return sensitiveGoodsAction;
  }

  public void setSensitiveGoodsAction(final String sensitiveGoodsAction) {
    this.sensitiveGoodsAction = sensitiveGoodsAction;
  }

  public String getSensitiveGoodsKeywordsJson() {
    return sensitiveGoodsKeywordsJson;
  }

  public void setSensitiveGoodsKeywordsJson(final String sensitiveGoodsKeywordsJson) {
    this.sensitiveGoodsKeywordsJson = sensitiveGoodsKeywordsJson;
  }

  public String getRequireOriginalArchiveAction() {
    return requireOriginalArchiveAction;
  }

  public void setRequireOriginalArchiveAction(final String requireOriginalArchiveAction) {
    this.requireOriginalArchiveAction = requireOriginalArchiveAction;
  }

  public boolean isPrePaymentReverifyEnabled() {
    return prePaymentReverifyEnabled;
  }

  public void setPrePaymentReverifyEnabled(final boolean prePaymentReverifyEnabled) {
    this.prePaymentReverifyEnabled = prePaymentReverifyEnabled;
  }

  public BigDecimal getPrePaymentReverifyMinAmount() {
    return prePaymentReverifyMinAmount;
  }

  public void setPrePaymentReverifyMinAmount(final BigDecimal prePaymentReverifyMinAmount) {
    this.prePaymentReverifyMinAmount = prePaymentReverifyMinAmount;
  }

  public int getPrePaymentReverifyIntervalDays() {
    return prePaymentReverifyIntervalDays;
  }

  public void setPrePaymentReverifyIntervalDays(final int prePaymentReverifyIntervalDays) {
    this.prePaymentReverifyIntervalDays = prePaymentReverifyIntervalDays;
  }

  public boolean isAllowCrossUserShare() {
    return allowCrossUserShare;
  }

  public void setAllowCrossUserShare(final boolean allowCrossUserShare) {
    this.allowCrossUserShare = allowCrossUserShare;
  }

  public String getDefaultBudgetBasis() {
    return defaultBudgetBasis;
  }

  public void setDefaultBudgetBasis(final String defaultBudgetBasis) {
    this.defaultBudgetBasis = defaultBudgetBasis;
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
