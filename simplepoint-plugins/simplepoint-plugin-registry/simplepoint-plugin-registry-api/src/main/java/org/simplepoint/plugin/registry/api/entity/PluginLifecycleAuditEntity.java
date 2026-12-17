package org.simplepoint.plugin.registry.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Append-only audit log recording every platform and tenant plugin lifecycle event along with
 * operator identity, status transition, reason, and preflight impact snapshots.
 */
@Entity
@Table(
    name = "simpoint_plg_lifecycle_audits",
    indexes = {
      @Index(name = "idx_plg_audit_plugin_created", columnList = "plugin_id, created_at"),
      @Index(name = "idx_plg_audit_tenant_created", columnList = "tenant_id, created_at")
    })
public class PluginLifecycleAuditEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "plugin_id", length = 128, nullable = false)
  private String pluginId;

  @Column(name = "scope_type", length = 32, nullable = false)
  private String scopeType;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "action", length = 48, nullable = false)
  private String action;

  @Column(name = "plugin_version", length = 64)
  private String pluginVersion;

  @Column(name = "previous_status", length = 32)
  private String previousStatus;

  @Column(name = "target_status", length = 32)
  private String targetStatus;

  @Column(name = "reason", length = 1000)
  private String reason;

  @Column(name = "preflight_snapshot_json", columnDefinition = "text")
  private String preflightSnapshotJson;

  @Column(name = "operator_id", length = 128)
  private String operatorId;

  @Column(name = "operator_name", length = 160)
  private String operatorName;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getPluginId() {
    return pluginId;
  }

  public void setPluginId(final String pluginId) {
    this.pluginId = pluginId;
  }

  public String getScopeType() {
    return scopeType;
  }

  public void setScopeType(final String scopeType) {
    this.scopeType = scopeType;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(final String tenantId) {
    this.tenantId = tenantId;
  }

  public String getAction() {
    return action;
  }

  public void setAction(final String action) {
    this.action = action;
  }

  public String getPluginVersion() {
    return pluginVersion;
  }

  public void setPluginVersion(final String pluginVersion) {
    this.pluginVersion = pluginVersion;
  }

  public String getPreviousStatus() {
    return previousStatus;
  }

  public void setPreviousStatus(final String previousStatus) {
    this.previousStatus = previousStatus;
  }

  public String getTargetStatus() {
    return targetStatus;
  }

  public void setTargetStatus(final String targetStatus) {
    this.targetStatus = targetStatus;
  }

  public String getReason() {
    return reason;
  }

  public void setReason(final String reason) {
    this.reason = reason;
  }

  public String getPreflightSnapshotJson() {
    return preflightSnapshotJson;
  }

  public void setPreflightSnapshotJson(final String preflightSnapshotJson) {
    this.preflightSnapshotJson = preflightSnapshotJson;
  }

  public String getOperatorId() {
    return operatorId;
  }

  public void setOperatorId(final String operatorId) {
    this.operatorId = operatorId;
  }

  public String getOperatorName() {
    return operatorName;
  }

  public void setOperatorName(final String operatorName) {
    this.operatorName = operatorName;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(final Instant createdAt) {
    this.createdAt = createdAt;
  }
}
