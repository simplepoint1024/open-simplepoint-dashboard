package org.simplepoint.plugin.invoice.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Append-only immutable audit ledger event recording every reserve, consume, release, and
 * red-flush flagging operation on an invoice allocation.
 */
@Entity
@Table(
    name = "simpoint_inv_allocation_events",
    indexes = {
      @Index(name = "idx_inv_alloc_events_invoice", columnList = "invoice_id, created_at"),
      @Index(name = "idx_inv_alloc_events_alloc", columnList = "allocation_id, created_at")
    })
public class InvoiceAllocationEventEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "allocation_id", length = 64, nullable = false)
  private String allocationId;

  @Column(name = "invoice_id", length = 64, nullable = false)
  private String invoiceId;

  @Column(name = "event_type", length = 32, nullable = false)
  private String eventType;

  @Column(name = "actor_user_id", length = 128, nullable = false)
  private String actorUserId;

  @Column(name = "source_record_id", length = 128)
  private String sourceRecordId;

  @Column(name = "workflow_instance_id", length = 128)
  private String workflowInstanceId;

  @Column(name = "delta_gross", precision = 18, scale = 2, nullable = false)
  private BigDecimal deltaGross;

  @Column(name = "delta_net", precision = 18, scale = 2, nullable = false)
  private BigDecimal deltaNet;

  @Column(name = "delta_tax", precision = 18, scale = 2, nullable = false)
  private BigDecimal deltaTax;

  @Column(name = "before_status", length = 24)
  private String beforeStatus;

  @Column(name = "after_status", length = 24, nullable = false)
  private String afterStatus;

  @Column(name = "snapshot_json", columnDefinition = "text")
  private String snapshotJson;

  @Column(name = "reason", length = 500)
  private String reason;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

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

  public String getAllocationId() {
    return allocationId;
  }

  public void setAllocationId(final String allocationId) {
    this.allocationId = allocationId;
  }

  public String getInvoiceId() {
    return invoiceId;
  }

  public void setInvoiceId(final String invoiceId) {
    this.invoiceId = invoiceId;
  }

  public String getEventType() {
    return eventType;
  }

  public void setEventType(final String eventType) {
    this.eventType = eventType;
  }

  public String getActorUserId() {
    return actorUserId;
  }

  public void setActorUserId(final String actorUserId) {
    this.actorUserId = actorUserId;
  }

  public String getSourceRecordId() {
    return sourceRecordId;
  }

  public void setSourceRecordId(final String sourceRecordId) {
    this.sourceRecordId = sourceRecordId;
  }

  public String getWorkflowInstanceId() {
    return workflowInstanceId;
  }

  public void setWorkflowInstanceId(final String workflowInstanceId) {
    this.workflowInstanceId = workflowInstanceId;
  }

  public BigDecimal getDeltaGross() {
    return deltaGross;
  }

  public void setDeltaGross(final BigDecimal deltaGross) {
    this.deltaGross = deltaGross;
  }

  public BigDecimal getDeltaNet() {
    return deltaNet;
  }

  public void setDeltaNet(final BigDecimal deltaNet) {
    this.deltaNet = deltaNet;
  }

  public BigDecimal getDeltaTax() {
    return deltaTax;
  }

  public void setDeltaTax(final BigDecimal deltaTax) {
    this.deltaTax = deltaTax;
  }

  public String getBeforeStatus() {
    return beforeStatus;
  }

  public void setBeforeStatus(final String beforeStatus) {
    this.beforeStatus = beforeStatus;
  }

  public String getAfterStatus() {
    return afterStatus;
  }

  public void setAfterStatus(final String afterStatus) {
    this.afterStatus = afterStatus;
  }

  public String getSnapshotJson() {
    return snapshotJson;
  }

  public void setSnapshotJson(final String snapshotJson) {
    this.snapshotJson = snapshotJson;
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
}
