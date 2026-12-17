package org.simplepoint.plugin.invoice.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Audit trail record storing initial, pre-payment, scheduled, or manual invoice authenticity
 * verification invocations and raw response snapshots.
 */
@Entity
@Table(
    name = "simpoint_inv_verifications",
    indexes = {
      @Index(name = "idx_inv_verifications_invoice", columnList = "invoice_id, verified_at"),
      @Index(name = "idx_inv_verifications_tenant_stage", columnList = "tenant_id, verify_stage")
    })
public class InvoiceVerificationEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "invoice_id", length = 64, nullable = false)
  private String invoiceId;

  @Column(name = "verify_stage", length = 24, nullable = false)
  private String verifyStage;

  @Column(name = "provider_id", length = 64)
  private String providerId;

  @Column(name = "provider_code", length = 64, nullable = false)
  private String providerCode;

  @Column(name = "provider_type", length = 64, nullable = false)
  private String providerType;

  @Column(name = "verify_status", length = 32, nullable = false)
  private String verifyStatus;

  @Column(name = "provider_status", length = 64)
  private String providerStatus;

  @Column(name = "sandbox", nullable = false)
  private boolean sandbox;

  @Column(name = "message", length = 500)
  private String message;

  @Column(name = "raw_payload_json", columnDefinition = "text")
  private String rawPayloadJson;

  @Column(name = "verified_by", length = 128)
  private String verifiedBy;

  @Column(name = "verified_at", nullable = false)
  private Instant verifiedAt;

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

  public String getVerifyStage() {
    return verifyStage;
  }

  public void setVerifyStage(final String verifyStage) {
    this.verifyStage = verifyStage;
  }

  public String getProviderId() {
    return providerId;
  }

  public void setProviderId(final String providerId) {
    this.providerId = providerId;
  }

  public String getProviderCode() {
    return providerCode;
  }

  public void setProviderCode(final String providerCode) {
    this.providerCode = providerCode;
  }

  public String getProviderType() {
    return providerType;
  }

  public void setProviderType(final String providerType) {
    this.providerType = providerType;
  }

  public String getVerifyStatus() {
    return verifyStatus;
  }

  public void setVerifyStatus(final String verifyStatus) {
    this.verifyStatus = verifyStatus;
  }

  public String getProviderStatus() {
    return providerStatus;
  }

  public void setProviderStatus(final String providerStatus) {
    this.providerStatus = providerStatus;
  }

  public boolean isSandbox() {
    return sandbox;
  }

  public void setSandbox(final boolean sandbox) {
    this.sandbox = sandbox;
  }

  public String getMessage() {
    return message;
  }

  public void setMessage(final String message) {
    this.message = message;
  }

  public String getRawPayloadJson() {
    return rawPayloadJson;
  }

  public void setRawPayloadJson(final String rawPayloadJson) {
    this.rawPayloadJson = rawPayloadJson;
  }

  public String getVerifiedBy() {
    return verifiedBy;
  }

  public void setVerifiedBy(final String verifiedBy) {
    this.verifiedBy = verifiedBy;
  }

  public Instant getVerifiedAt() {
    return verifiedAt;
  }

  public void setVerifiedAt(final Instant verifiedAt) {
    this.verifiedAt = verifiedAt;
  }
}
