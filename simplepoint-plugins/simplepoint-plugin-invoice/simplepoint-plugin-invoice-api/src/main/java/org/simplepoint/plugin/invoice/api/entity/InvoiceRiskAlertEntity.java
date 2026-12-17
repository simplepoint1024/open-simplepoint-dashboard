package org.simplepoint.plugin.invoice.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Financial risk alert ticket raised by red-flush/void verification drift, L4 fuzzy duplicate
 * detection, buyer header mismatches, or sensitive commodity findings.
 */
@Entity
@Table(
    name = "simpoint_inv_risk_alerts",
    indexes = {
      @Index(
          name = "idx_inv_risks_tenant_status_created",
          columnList = "tenant_id, status, created_at"),
      @Index(name = "idx_inv_risks_invoice", columnList = "invoice_id, alert_type")
    })
public class InvoiceRiskAlertEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "invoice_id", length = 64, nullable = false)
  private String invoiceId;

  @Column(name = "alert_type", length = 32, nullable = false)
  private String alertType;

  @Column(name = "severity", length = 16, nullable = false)
  private String severity = "HIGH";

  @Column(name = "status", length = 16, nullable = false)
  private String status = "OPEN";

  @Column(name = "title", length = 200, nullable = false)
  private String title;

  @Column(name = "description", length = 1000)
  private String description;

  @Column(name = "related_invoice_id", length = 64)
  private String relatedInvoiceId;

  @Column(name = "affected_record_ids_json", columnDefinition = "text")
  private String affectedRecordIdsJson;

  @Column(name = "affected_allocation_ids_json", columnDefinition = "text")
  private String affectedAllocationIdsJson;

  @Column(name = "resolution_note", length = 1000)
  private String resolutionNote;

  @Column(name = "resolved_by", length = 128)
  private String resolvedBy;

  @Column(name = "resolved_at")
  private Instant resolvedAt;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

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

  public String getAlertType() {
    return alertType;
  }

  public void setAlertType(final String alertType) {
    this.alertType = alertType;
  }

  public String getSeverity() {
    return severity;
  }

  public void setSeverity(final String severity) {
    this.severity = severity;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(final String status) {
    this.status = status;
  }

  public String getTitle() {
    return title;
  }

  public void setTitle(final String title) {
    this.title = title;
  }

  public String getDescription() {
    return description;
  }

  public void setDescription(final String description) {
    this.description = description;
  }

  public String getRelatedInvoiceId() {
    return relatedInvoiceId;
  }

  public void setRelatedInvoiceId(final String relatedInvoiceId) {
    this.relatedInvoiceId = relatedInvoiceId;
  }

  public String getAffectedRecordIdsJson() {
    return affectedRecordIdsJson;
  }

  public void setAffectedRecordIdsJson(final String affectedRecordIdsJson) {
    this.affectedRecordIdsJson = affectedRecordIdsJson;
  }

  public String getAffectedAllocationIdsJson() {
    return affectedAllocationIdsJson;
  }

  public void setAffectedAllocationIdsJson(final String affectedAllocationIdsJson) {
    this.affectedAllocationIdsJson = affectedAllocationIdsJson;
  }

  public String getResolutionNote() {
    return resolutionNote;
  }

  public void setResolutionNote(final String resolutionNote) {
    this.resolutionNote = resolutionNote;
  }

  public String getResolvedBy() {
    return resolvedBy;
  }

  public void setResolvedBy(final String resolvedBy) {
    this.resolvedBy = resolvedBy;
  }

  public Instant getResolvedAt() {
    return resolvedAt;
  }

  public void setResolvedAt(final Instant resolvedAt) {
    this.resolvedAt = resolvedAt;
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

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }
}
