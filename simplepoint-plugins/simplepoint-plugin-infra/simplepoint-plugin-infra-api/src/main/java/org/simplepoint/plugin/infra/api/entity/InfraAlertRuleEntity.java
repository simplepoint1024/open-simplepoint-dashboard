package org.simplepoint.plugin.infra.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/**
 * Threshold alert rule evaluated against periodic infrastructure metric snapshots with cooldown
 * fencing and pluggable notification channels.
 */
@Entity
@Table(
    name = "simpoint_infra_alert_rules",
    uniqueConstraints = {
      @UniqueConstraint(name = "uk_infra_alert_rule_code", columnNames = {"code"})
    },
    indexes = {
      @Index(name = "idx_infra_alert_rule_enabled", columnList = "enabled, deleted_at")
    })
public class InfraAlertRuleEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "code", length = 64, nullable = false)
  private String code;

  @Column(name = "name", length = 128, nullable = false)
  private String name;

  @Column(name = "metric_key", length = 64, nullable = false)
  private String metricKey;

  @Column(name = "operator", length = 16, nullable = false)
  private String operator;

  @Column(name = "threshold_value", nullable = false)
  private double thresholdValue;

  @Column(name = "severity", length = 16, nullable = false)
  private String severity;

  @Column(name = "cooldown_minutes", nullable = false)
  private int cooldownMinutes = 15;

  @Column(name = "notify_channels_json", columnDefinition = "text")
  private String notifyChannelsJson;

  @Column(name = "webhook_url", length = 512)
  private String webhookUrl;

  @Column(name = "enabled", nullable = false)
  private boolean enabled = true;

  @Column(name = "last_triggered_at")
  private Instant lastTriggeredAt;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getCode() {
    return code;
  }

  public void setCode(final String code) {
    this.code = code;
  }

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }

  public String getMetricKey() {
    return metricKey;
  }

  public void setMetricKey(final String metricKey) {
    this.metricKey = metricKey;
  }

  public String getOperator() {
    return operator;
  }

  public void setOperator(final String operator) {
    this.operator = operator;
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

  public int getCooldownMinutes() {
    return cooldownMinutes;
  }

  public void setCooldownMinutes(final int cooldownMinutes) {
    this.cooldownMinutes = cooldownMinutes;
  }

  public String getNotifyChannelsJson() {
    return notifyChannelsJson;
  }

  public void setNotifyChannelsJson(final String notifyChannelsJson) {
    this.notifyChannelsJson = notifyChannelsJson;
  }

  public String getWebhookUrl() {
    return webhookUrl;
  }

  public void setWebhookUrl(final String webhookUrl) {
    this.webhookUrl = webhookUrl;
  }

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(final boolean enabled) {
    this.enabled = enabled;
  }

  public Instant getLastTriggeredAt() {
    return lastTriggeredAt;
  }

  public void setLastTriggeredAt(final Instant lastTriggeredAt) {
    this.lastTriggeredAt = lastTriggeredAt;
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
}
