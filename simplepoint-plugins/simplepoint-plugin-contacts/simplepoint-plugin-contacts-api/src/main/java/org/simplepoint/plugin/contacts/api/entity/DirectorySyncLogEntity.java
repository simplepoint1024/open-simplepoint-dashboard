package org.simplepoint.plugin.contacts.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;

/** Audit log entry recording one dry-run or live external directory synchronization execution. */
@Entity
@Table(
    name = "simpoint_contacts_directory_sync_logs",
    indexes = {
      @Index(
          name = "idx_contacts_dir_sync_log_tenant_started",
          columnList = "tenant_id, started_at"),
      @Index(name = "idx_contacts_dir_sync_log_connector", columnList = "connector_id, started_at")
    })
@TableQuery(
    value = {
      @QueryField("connectorId"),
      @QueryField("connectorType"),
      @QueryField("mode"),
      @QueryField("status"),
      @QueryField("departmentsFetched"),
      @QueryField("usersFetched"),
      @QueryField("createdCount"),
      @QueryField("updatedCount"),
      @QueryField("skippedCount"),
      @QueryField("startedAt"),
      @QueryField("finishedAt"),
      @QueryField("operatorId")
    },
    maxPageSize = TablePagination.MAX_PAGE_SIZE)
public class DirectorySyncLogEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "connector_id", length = 64, nullable = false)
  private String connectorId;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "connector_type", length = 24, nullable = false)
  private String connectorType;

  @Column(name = "mode", length = 32, nullable = false)
  private String mode;

  @Column(name = "status", length = 24, nullable = false)
  private String status;

  @Column(name = "departments_fetched", nullable = false)
  private int departmentsFetched;

  @Column(name = "users_fetched", nullable = false)
  private int usersFetched;

  @Column(name = "created_count", nullable = false)
  private int createdCount;

  @Column(name = "updated_count", nullable = false)
  private int updatedCount;

  @Column(name = "skipped_count", nullable = false)
  private int skippedCount;

  @Column(name = "diff_preview_json", columnDefinition = "text")
  private String diffPreviewJson;

  @Column(name = "error_message", length = 1000)
  private String errorMessage;

  @Column(name = "started_at", nullable = false)
  private Instant startedAt;

  @Column(name = "finished_at", nullable = false)
  private Instant finishedAt;

  @Column(name = "operator_id", length = 64)
  private String operatorId;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getConnectorId() {
    return connectorId;
  }

  public void setConnectorId(final String connectorId) {
    this.connectorId = connectorId;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(final String tenantId) {
    this.tenantId = tenantId;
  }

  public String getConnectorType() {
    return connectorType;
  }

  public void setConnectorType(final String connectorType) {
    this.connectorType = connectorType;
  }

  public String getMode() {
    return mode;
  }

  public void setMode(final String mode) {
    this.mode = mode;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(final String status) {
    this.status = status;
  }

  public int getDepartmentsFetched() {
    return departmentsFetched;
  }

  public void setDepartmentsFetched(final int departmentsFetched) {
    this.departmentsFetched = departmentsFetched;
  }

  public int getUsersFetched() {
    return usersFetched;
  }

  public void setUsersFetched(final int usersFetched) {
    this.usersFetched = usersFetched;
  }

  public int getCreatedCount() {
    return createdCount;
  }

  public void setCreatedCount(final int createdCount) {
    this.createdCount = createdCount;
  }

  public int getUpdatedCount() {
    return updatedCount;
  }

  public void setUpdatedCount(final int updatedCount) {
    this.updatedCount = updatedCount;
  }

  public int getSkippedCount() {
    return skippedCount;
  }

  public void setSkippedCount(final int skippedCount) {
    this.skippedCount = skippedCount;
  }

  public String getDiffPreviewJson() {
    return diffPreviewJson;
  }

  public void setDiffPreviewJson(final String diffPreviewJson) {
    this.diffPreviewJson = diffPreviewJson;
  }

  public String getErrorMessage() {
    return errorMessage;
  }

  public void setErrorMessage(final String errorMessage) {
    this.errorMessage = errorMessage;
  }

  public Instant getStartedAt() {
    return startedAt;
  }

  public void setStartedAt(final Instant startedAt) {
    this.startedAt = startedAt;
  }

  public Instant getFinishedAt() {
    return finishedAt;
  }

  public void setFinishedAt(final Instant finishedAt) {
    this.finishedAt = finishedAt;
  }

  public String getOperatorId() {
    return operatorId;
  }

  public void setOperatorId(final String operatorId) {
    this.operatorId = operatorId;
  }
}
