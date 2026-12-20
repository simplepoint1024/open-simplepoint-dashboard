package org.simplepoint.plugin.infra.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

/** Durable audit ledger recording sensitive MQ, route, provider, and config center operations. */
@Entity
@Table(
    name = "simpoint_infra_operation_audits",
    indexes = {
      @Index(name = "idx_infra_op_audit_domain_time", columnList = "domain, created_at")
    })
public class InfraOperationAuditEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "domain", length = 32, nullable = false)
  private String domain;

  @Column(name = "action", length = 64, nullable = false)
  private String action;

  @Column(name = "target_key", length = 256, nullable = false)
  private String targetKey;

  @Column(name = "summary", length = 512)
  private String summary;

  @Column(name = "operator_id", length = 128)
  private String operatorId;

  @Column(name = "operator_name", length = 128)
  private String operatorName;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getDomain() {
    return domain;
  }

  public void setDomain(final String domain) {
    this.domain = domain;
  }

  public String getAction() {
    return action;
  }

  public void setAction(final String action) {
    this.action = action;
  }

  public String getTargetKey() {
    return targetKey;
  }

  public void setTargetKey(final String targetKey) {
    this.targetKey = targetKey;
  }

  public String getSummary() {
    return summary;
  }

  public void setSummary(final String summary) {
    this.summary = summary;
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
