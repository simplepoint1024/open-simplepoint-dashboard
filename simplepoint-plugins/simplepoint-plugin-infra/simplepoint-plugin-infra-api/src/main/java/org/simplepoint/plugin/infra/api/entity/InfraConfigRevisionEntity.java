package org.simplepoint.plugin.infra.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Immutable versioned revision ledger for configuration center entries across all backends
 * (Consul KV, Local Profile, Nacos, Apollo, Spring Cloud Config), enabling Diff and rollback.
 */
@Entity
@Table(
    name = "simpoint_infra_config_revisions",
    indexes = {
      @Index(
          name = "idx_infra_cfg_rev_key_ver",
          columnList = "provider_code, namespace_name, group_name, data_id, version_no"),
      @Index(name = "idx_infra_cfg_rev_created", columnList = "created_at")
    })
public class InfraConfigRevisionEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "provider_code", length = 64, nullable = false)
  private String providerCode;

  @Column(name = "namespace_name", length = 128, nullable = false)
  private String namespaceName;

  @Column(name = "group_name", length = 128, nullable = false)
  private String groupName;

  @Column(name = "data_id", length = 256, nullable = false)
  private String dataId;

  @Column(name = "format", length = 32, nullable = false)
  private String format;

  @Column(name = "version_no", nullable = false)
  private long versionNo;

  @Column(name = "content", columnDefinition = "text")
  private String content;

  @Column(name = "content_sha256", length = 64, nullable = false)
  private String contentSha256;

  @Column(name = "action", length = 32, nullable = false)
  private String action;

  @Column(name = "change_summary", length = 512)
  private String changeSummary;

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

  public String getProviderCode() {
    return providerCode;
  }

  public void setProviderCode(final String providerCode) {
    this.providerCode = providerCode;
  }

  public String getNamespaceName() {
    return namespaceName;
  }

  public void setNamespaceName(final String namespaceName) {
    this.namespaceName = namespaceName;
  }

  public String getGroupName() {
    return groupName;
  }

  public void setGroupName(final String groupName) {
    this.groupName = groupName;
  }

  public String getDataId() {
    return dataId;
  }

  public void setDataId(final String dataId) {
    this.dataId = dataId;
  }

  public String getFormat() {
    return format;
  }

  public void setFormat(final String format) {
    this.format = format;
  }

  public long getVersionNo() {
    return versionNo;
  }

  public void setVersionNo(final long versionNo) {
    this.versionNo = versionNo;
  }

  public String getContent() {
    return content;
  }

  public void setContent(final String content) {
    this.content = content;
  }

  public String getContentSha256() {
    return contentSha256;
  }

  public void setContentSha256(final String contentSha256) {
    this.contentSha256 = contentSha256;
  }

  public String getAction() {
    return action;
  }

  public void setAction(final String action) {
    this.action = action;
  }

  public String getChangeSummary() {
    return changeSummary;
  }

  public void setChangeSummary(final String changeSummary) {
    this.changeSummary = changeSummary;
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
