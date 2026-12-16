package org.simplepoint.plugin.mail.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Reusable mail template definition scoped to SYSTEM, PLATFORM, or a specific TENANT workspace.
 */
@Entity
@Table(
    name = "simpoint_mail_templates",
    indexes = {
      @Index(
          name = "idx_mail_templates_scope_tenant_code",
          columnList = "scope_type, tenant_id, code, deleted_at"),
      @Index(
          name = "idx_mail_templates_category_enabled",
          columnList = "category, enabled, deleted_at")
    })
public class MailTemplateEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "scope_type", length = 16, nullable = false)
  private String scopeType;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "code", length = 80, nullable = false)
  private String code;

  @Column(name = "name", length = 120, nullable = false)
  private String name;

  @Column(name = "category", length = 32, nullable = false)
  private String category = "CUSTOM";

  @Column(name = "description", length = 500)
  private String description;

  @Column(name = "subject_template", length = 500, nullable = false)
  private String subjectTemplate;

  @Column(name = "html_body_template", columnDefinition = "text")
  private String htmlBodyTemplate;

  @Column(name = "text_body_template", columnDefinition = "text")
  private String textBodyTemplate;

  @Column(name = "content_type", length = 16, nullable = false)
  private String contentType = "HTML";

  @Column(name = "preferred_account_code", length = 64)
  private String preferredAccountCode;

  @Column(name = "variables_json", columnDefinition = "text")
  private String variablesJson;

  @Column(name = "built_in", nullable = false)
  private boolean builtIn;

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

  public String getCategory() {
    return category;
  }

  public void setCategory(final String category) {
    this.category = category;
  }

  public String getDescription() {
    return description;
  }

  public void setDescription(final String description) {
    this.description = description;
  }

  public String getSubjectTemplate() {
    return subjectTemplate;
  }

  public void setSubjectTemplate(final String subjectTemplate) {
    this.subjectTemplate = subjectTemplate;
  }

  public String getHtmlBodyTemplate() {
    return htmlBodyTemplate;
  }

  public void setHtmlBodyTemplate(final String htmlBodyTemplate) {
    this.htmlBodyTemplate = htmlBodyTemplate;
  }

  public String getTextBodyTemplate() {
    return textBodyTemplate;
  }

  public void setTextBodyTemplate(final String textBodyTemplate) {
    this.textBodyTemplate = textBodyTemplate;
  }

  public String getContentType() {
    return contentType;
  }

  public void setContentType(final String contentType) {
    this.contentType = contentType;
  }

  public String getPreferredAccountCode() {
    return preferredAccountCode;
  }

  public void setPreferredAccountCode(final String preferredAccountCode) {
    this.preferredAccountCode = preferredAccountCode;
  }

  public String getVariablesJson() {
    return variablesJson;
  }

  public void setVariablesJson(final String variablesJson) {
    this.variablesJson = variablesJson;
  }

  public boolean isBuiltIn() {
    return builtIn;
  }

  public void setBuiltIn(final boolean builtIn) {
    this.builtIn = builtIn;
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
