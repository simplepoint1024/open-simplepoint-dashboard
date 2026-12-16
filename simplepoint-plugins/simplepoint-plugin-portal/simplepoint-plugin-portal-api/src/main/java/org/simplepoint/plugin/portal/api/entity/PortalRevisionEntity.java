package org.simplepoint.plugin.portal.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/**
 * Immutable snapshot captured whenever an enterprise portal is published, enabling auditability
 * and one-click rollback to any prior published revision.
 */
@Entity
@Table(
    name = "simpoint_portal_revisions",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_portal_revision_portal_number",
          columnNames = {"portal_id", "revision_number"})
    },
    indexes = {
      @Index(
          name = "idx_portal_revision_tenant_portal",
          columnList = "tenant_id, portal_id, revision_number")
    })
public class PortalRevisionEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "portal_id", length = 64, nullable = false)
  private String portalId;

  @Column(name = "revision_number", nullable = false)
  private int revisionNumber;

  @Column(name = "summary", length = 240)
  private String summary;

  @Column(name = "priority", nullable = false)
  private int priority;

  @Column(name = "allow_user_customization", nullable = false)
  private boolean allowUserCustomization = true;

  @Column(name = "audience_json", columnDefinition = "text", nullable = false)
  private String audienceJson;

  @Column(name = "document_json", columnDefinition = "text", nullable = false)
  private String documentJson;

  @Column(name = "effective_from")
  private Instant effectiveFrom;

  @Column(name = "effective_to")
  private Instant effectiveTo;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "created_by", length = 128)
  private String createdBy;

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

  public String getPortalId() {
    return portalId;
  }

  public void setPortalId(final String portalId) {
    this.portalId = portalId;
  }

  public int getRevisionNumber() {
    return revisionNumber;
  }

  public void setRevisionNumber(final int revisionNumber) {
    this.revisionNumber = revisionNumber;
  }

  public String getSummary() {
    return summary;
  }

  public void setSummary(final String summary) {
    this.summary = summary;
  }

  public int getPriority() {
    return priority;
  }

  public void setPriority(final int priority) {
    this.priority = priority;
  }

  public boolean isAllowUserCustomization() {
    return allowUserCustomization;
  }

  public void setAllowUserCustomization(final boolean allowUserCustomization) {
    this.allowUserCustomization = allowUserCustomization;
  }

  public String getAudienceJson() {
    return audienceJson;
  }

  public void setAudienceJson(final String audienceJson) {
    this.audienceJson = audienceJson;
  }

  public String getDocumentJson() {
    return documentJson;
  }

  public void setDocumentJson(final String documentJson) {
    this.documentJson = documentJson;
  }

  public Instant getEffectiveFrom() {
    return effectiveFrom;
  }

  public void setEffectiveFrom(final Instant effectiveFrom) {
    this.effectiveFrom = effectiveFrom;
  }

  public Instant getEffectiveTo() {
    return effectiveTo;
  }

  public void setEffectiveTo(final Instant effectiveTo) {
    this.effectiveTo = effectiveTo;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(final Instant createdAt) {
    this.createdAt = createdAt;
  }

  public String getCreatedBy() {
    return createdBy;
  }

  public void setCreatedBy(final String createdBy) {
    this.createdBy = createdBy;
  }
}
