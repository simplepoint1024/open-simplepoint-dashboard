package org.simplepoint.plugin.infra.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Durable alert event recording threshold breaches, operator acknowledgements, and automatic
 * recovery transitions.
 */
@Entity
@Table(
    name = "simpoint_infra_alert_events",
    indexes = {
      @Index(
          name = "idx_infra_alert_evt_rule_status",
          columnList = "rule_id, status, triggered_at"),
      @Index(name = "idx_infra_alert_evt_triggered", columnList = "triggered_at")
    })
public class InfraAlertEventEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "rule_id", length = 64, nullable = false)
  private String ruleId;

  @Column(name = "rule_code", length = 64, nullable = false)
  private String ruleCode;

  @Column(name = "rule_name", length = 128, nullable = false)
  private String ruleName;

  @Column(name = "metric_key", length = 64, nullable = false)
  private String metricKey;

  @Column(name = "metric_value", nullable = false)
  private double metricValue;

  @Column(name = "threshold_value", nullable = false)
  private double thresholdValue;

  @Column(name = "severity", length = 16, nullable = false)
  private String severity;

  @Column(name = "status", length = 32, nullable = false)
  private String status;

  @Column(name = "message", length = 512, nullable = false)
  private String message;

  @Column(name = "triggered_at", nullable = false)
  private Instant triggeredAt;

  @Column(name = "resolved_at")
  private Instant resolvedAt;

  @Column(name = "acknowledged_by", length = 128)
  private String acknowledgedBy;

  @Column(name = "acknowledged_at")
  private Instant acknowledgedAt;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getRuleId() {
    return ruleId;
  }

  public void setRuleId(final String ruleId) {
    this.ruleId = ruleId;
  }

  public String getRuleCode() {
    return ruleCode;
  }

  public void setRuleCode(final String ruleCode) {
    this.ruleCode = ruleCode;
  }

  public String getRuleName() {
    return ruleName;
  }

  public void setRuleName(final String ruleName) {
    this.ruleName = ruleName;
  }

  public String getMetricKey() {
    return metricKey;
  }

  public void setMetricKey(final String metricKey) {
    this.metricKey = metricKey;
  }

  public double getMetricValue() {
    return metricValue;
  }

  public void setMetricValue(final double metricValue) {
    this.metricValue = metricValue;
  }

  public double getThresholdValue() {
    return thresholdValue;
  }

  public void setThresholdValue(final double thresholdValue) {
    this.thresholdValue = thresholdValue;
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

  public String getMessage() {
    return message;
  }

  public void setMessage(final String message) {
    this.message = message;
  }

  public Instant getTriggeredAt() {
    return triggeredAt;
  }

  public void setTriggeredAt(final Instant triggeredAt) {
    this.triggeredAt = triggeredAt;
  }

  public Instant getResolvedAt() {
    return resolvedAt;
  }

  public void setResolvedAt(final Instant resolvedAt) {
    this.resolvedAt = resolvedAt;
  }

  public String getAcknowledgedBy() {
    return acknowledgedBy;
  }

  public void setAcknowledgedBy(final String acknowledgedBy) {
    this.acknowledgedBy = acknowledgedBy;
  }

  public Instant getAcknowledgedAt() {
    return acknowledgedAt;
  }

  public void setAcknowledgedAt(final Instant acknowledgedAt) {
    this.acknowledgedAt = acknowledgedAt;
  }
}
