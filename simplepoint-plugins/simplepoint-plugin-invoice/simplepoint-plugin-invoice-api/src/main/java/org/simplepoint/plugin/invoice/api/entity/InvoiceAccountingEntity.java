package org.simplepoint.plugin.invoice.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Tenant legal accounting entity (buyer title, taxpayer ID, taxpayer type, and default budget
 * accounting basis) used for buyer-header compliance validation and input VAT deductibility.
 */
@Entity
@Table(
    name = "simpoint_inv_entities",
    indexes = {
      @Index(
          name = "idx_inv_entities_tenant_default",
          columnList = "tenant_id, default_entity, deleted_at")
    })
public class InvoiceAccountingEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "entity_name", length = 200, nullable = false)
  private String entityName;

  @Column(name = "tax_no", length = 64)
  private String taxNo;

  @Column(name = "taxpayer_type", length = 24, nullable = false)
  private String taxpayerType = "GENERAL";

  @Column(name = "default_budget_basis", length = 32, nullable = false)
  private String defaultBudgetBasis = "GROSS";

  @Column(name = "default_entity", nullable = false)
  private boolean defaultEntity;

  @Column(name = "enabled", nullable = false)
  private boolean enabled = true;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  @Column(name = "created_by", length = 128)
  private String createdBy;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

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

  public String getEntityName() {
    return entityName;
  }

  public void setEntityName(final String entityName) {
    this.entityName = entityName;
  }

  public String getTaxNo() {
    return taxNo;
  }

  public void setTaxNo(final String taxNo) {
    this.taxNo = taxNo;
  }

  public String getTaxpayerType() {
    return taxpayerType;
  }

  public void setTaxpayerType(final String taxpayerType) {
    this.taxpayerType = taxpayerType;
  }

  public String getDefaultBudgetBasis() {
    return defaultBudgetBasis;
  }

  public void setDefaultBudgetBasis(final String defaultBudgetBasis) {
    this.defaultBudgetBasis = defaultBudgetBasis;
  }

  public boolean isDefaultEntity() {
    return defaultEntity;
  }

  public void setDefaultEntity(final boolean defaultEntity) {
    this.defaultEntity = defaultEntity;
  }

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(final boolean enabled) {
    this.enabled = enabled;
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

  public String getCreatedBy() {
    return createdBy;
  }

  public void setCreatedBy(final String createdBy) {
    this.createdBy = createdBy;
  }

  public String getUpdatedBy() {
    return updatedBy;
  }

  public void setUpdatedBy(final String updatedBy) {
    this.updatedBy = updatedBy;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }
}
