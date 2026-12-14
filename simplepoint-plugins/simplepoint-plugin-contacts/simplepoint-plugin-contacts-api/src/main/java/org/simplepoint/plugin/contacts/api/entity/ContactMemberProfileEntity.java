package org.simplepoint.plugin.contacts.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;

/** Tenant-scoped work profile and field privacy preference for an organization member. */
@Entity
@Table(
    name = "simpoint_contacts_member_profiles",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_contacts_member_profile_tenant_user",
            columnNames = {"tenant_id", "user_id"}),
    indexes =
        @Index(
            name = "idx_contacts_member_profile_tenant",
            columnList = "tenant_id, user_id"))
public class ContactMemberProfileEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "user_id", length = 64, nullable = false)
  private String userId;

  @Column(name = "job_title", length = 120)
  private String jobTitle;

  @Column(name = "employee_no", length = 64)
  private String employeeNo;

  @Column(name = "work_phone", length = 40)
  private String workPhone;

  @Column(name = "work_email", length = 128)
  private String workEmail;

  @Column(name = "work_location", length = 160)
  private String workLocation;

  @Column(name = "phone_visibility", length = 16, nullable = false)
  private String phoneVisibility;

  @Column(name = "email_visibility", length = 16, nullable = false)
  private String emailVisibility;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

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

  public String getUserId() {
    return userId;
  }

  public void setUserId(final String userId) {
    this.userId = userId;
  }

  public String getJobTitle() {
    return jobTitle;
  }

  public void setJobTitle(final String jobTitle) {
    this.jobTitle = jobTitle;
  }

  public String getEmployeeNo() {
    return employeeNo;
  }

  public void setEmployeeNo(final String employeeNo) {
    this.employeeNo = employeeNo;
  }

  public String getWorkPhone() {
    return workPhone;
  }

  public void setWorkPhone(final String workPhone) {
    this.workPhone = workPhone;
  }

  public String getWorkEmail() {
    return workEmail;
  }

  public void setWorkEmail(final String workEmail) {
    this.workEmail = workEmail;
  }

  public String getWorkLocation() {
    return workLocation;
  }

  public void setWorkLocation(final String workLocation) {
    this.workLocation = workLocation;
  }

  public String getPhoneVisibility() {
    return phoneVisibility;
  }

  public void setPhoneVisibility(final String phoneVisibility) {
    this.phoneVisibility = phoneVisibility;
  }

  public String getEmailVisibility() {
    return emailVisibility;
  }

  public void setEmailVisibility(final String emailVisibility) {
    this.emailVisibility = emailVisibility;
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
