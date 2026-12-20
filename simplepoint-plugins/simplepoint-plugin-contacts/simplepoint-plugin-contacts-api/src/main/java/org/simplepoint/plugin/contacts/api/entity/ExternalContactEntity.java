package org.simplepoint.plugin.contacts.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/** External or personal contact owned within a tenant or personal workspace. */
@Entity
@Table(
    name = "simpoint_contacts_external",
    indexes = {
      @Index(
          name = "idx_contacts_external_workspace_owner",
          columnList = "workspace, owner_user_id, deleted_at, created_at"),
      @Index(
          name = "idx_contacts_external_workspace_scope",
          columnList = "workspace, scope_type, deleted_at, created_at"),
      @Index(
          name = "idx_contacts_external_source_key",
          columnList = "workspace, external_source_key, deleted_at")
    })
public class ExternalContactEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "workspace", length = 160, nullable = false)
  private String workspace;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "owner_user_id", length = 64, nullable = false)
  private String ownerUserId;

  @Column(name = "scope_type", length = 16, nullable = false)
  private String scopeType;

  @Column(name = "name", length = 120, nullable = false)
  private String name;

  @Column(name = "company", length = 160)
  private String company;

  @Column(name = "department", length = 120)
  private String department;

  @Column(name = "job_title", length = 120)
  private String jobTitle;

  @Column(name = "phone_number", length = 40)
  private String phoneNumber;

  @Column(name = "email", length = 128)
  private String email;

  @Column(name = "group_name", length = 80)
  private String groupName;

  @Column(name = "address", length = 300)
  private String address;

  @Column(name = "remark", length = 500)
  private String remark;

  @Column(name = "external_source_key", length = 255)
  private String externalSourceKey;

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

  public String getWorkspace() {
    return workspace;
  }

  public void setWorkspace(final String workspace) {
    this.workspace = workspace;
  }

  public String getTenantId() {
    return tenantId;
  }

  public void setTenantId(final String tenantId) {
    this.tenantId = tenantId;
  }

  public String getOwnerUserId() {
    return ownerUserId;
  }

  public void setOwnerUserId(final String ownerUserId) {
    this.ownerUserId = ownerUserId;
  }

  public String getScopeType() {
    return scopeType;
  }

  public void setScopeType(final String scopeType) {
    this.scopeType = scopeType;
  }

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }

  public String getCompany() {
    return company;
  }

  public void setCompany(final String company) {
    this.company = company;
  }

  public String getDepartment() {
    return department;
  }

  public void setDepartment(final String department) {
    this.department = department;
  }

  public String getJobTitle() {
    return jobTitle;
  }

  public void setJobTitle(final String jobTitle) {
    this.jobTitle = jobTitle;
  }

  public String getPhoneNumber() {
    return phoneNumber;
  }

  public void setPhoneNumber(final String phoneNumber) {
    this.phoneNumber = phoneNumber;
  }

  public String getEmail() {
    return email;
  }

  public void setEmail(final String email) {
    this.email = email;
  }

  public String getGroupName() {
    return groupName;
  }

  public void setGroupName(final String groupName) {
    this.groupName = groupName;
  }

  public String getAddress() {
    return address;
  }

  public void setAddress(final String address) {
    this.address = address;
  }

  public String getRemark() {
    return remark;
  }

  public void setRemark(final String remark) {
    this.remark = remark;
  }

  public String getExternalSourceKey() {
    return externalSourceKey;
  }

  public void setExternalSourceKey(final String externalSourceKey) {
    this.externalSourceKey = externalSourceKey;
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
