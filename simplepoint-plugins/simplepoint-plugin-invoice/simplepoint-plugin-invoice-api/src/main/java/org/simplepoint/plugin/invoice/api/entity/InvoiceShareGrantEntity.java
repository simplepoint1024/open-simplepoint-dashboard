package org.simplepoint.plugin.invoice.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Cross-user, department, or enterprise-pool sharing grant permitting authorized colleagues to
 * claim remaining quota from a shared physical invoice.
 */
@Entity
@Table(
    name = "simpoint_inv_share_grants",
    indexes = {
      @Index(
          name = "idx_inv_share_active",
          columnList = "tenant_id, invoice_id, grant_target_type, grant_target_id, grant_status"),
      @Index(
          name = "idx_inv_share_target",
          columnList = "tenant_id, grant_target_type, grant_target_id, grant_status")
    })
public class InvoiceShareGrantEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "invoice_id", length = 64, nullable = false)
  private String invoiceId;

  @Column(name = "grant_target_type", length = 24, nullable = false)
  private String grantTargetType;

  @Column(name = "grant_target_id", length = 128, nullable = false)
  private String grantTargetId;

  @Column(name = "grant_target_name", length = 160)
  private String grantTargetName;

  @Column(name = "max_share_gross", precision = 18, scale = 2)
  private BigDecimal maxShareGross;

  @Column(name = "grant_status", length = 16, nullable = false)
  private String grantStatus = "ACTIVE";

  @Column(name = "granted_by", length = 128, nullable = false)
  private String grantedBy;

  @Column(name = "granted_at", nullable = false)
  private Instant grantedAt;

  @Column(name = "revoked_by", length = 128)
  private String revokedBy;

  @Column(name = "revoked_at")
  private Instant revokedAt;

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

  public String getGrantTargetType() {
    return grantTargetType;
  }

  public void setGrantTargetType(final String grantTargetType) {
    this.grantTargetType = grantTargetType;
  }

  public String getGrantTargetId() {
    return grantTargetId;
  }

  public void setGrantTargetId(final String grantTargetId) {
    this.grantTargetId = grantTargetId;
  }

  public String getGrantTargetName() {
    return grantTargetName;
  }

  public void setGrantTargetName(final String grantTargetName) {
    this.grantTargetName = grantTargetName;
  }

  public BigDecimal getMaxShareGross() {
    return maxShareGross;
  }

  public void setMaxShareGross(final BigDecimal maxShareGross) {
    this.maxShareGross = maxShareGross;
  }

  public String getGrantStatus() {
    return grantStatus;
  }

  public void setGrantStatus(final String grantStatus) {
    this.grantStatus = grantStatus;
  }

  public String getGrantedBy() {
    return grantedBy;
  }

  public void setGrantedBy(final String grantedBy) {
    this.grantedBy = grantedBy;
  }

  public Instant getGrantedAt() {
    return grantedAt;
  }

  public void setGrantedAt(final Instant grantedAt) {
    this.grantedAt = grantedAt;
  }

  public String getRevokedBy() {
    return revokedBy;
  }

  public void setRevokedBy(final String revokedBy) {
    this.revokedBy = revokedBy;
  }

  public Instant getRevokedAt() {
    return revokedAt;
  }

  public void setRevokedAt(final Instant revokedAt) {
    this.revokedAt = revokedAt;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }
}
