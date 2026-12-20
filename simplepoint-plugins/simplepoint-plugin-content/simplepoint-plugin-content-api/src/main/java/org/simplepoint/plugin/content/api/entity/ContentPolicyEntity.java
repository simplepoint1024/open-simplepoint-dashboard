package org.simplepoint.plugin.content.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/**
 * Enterprise policy / regulation entity with document numbering, version series lineage,
 * effective/repealed lifecycle, employee acknowledgement, and automatic AI knowledge-base sync.
 */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_content_policies",
    indexes = {
      @Index(name = "idx_content_pol_scope_status", columnList = "scope_type, tenant_id, status, deleted_at"),
      @Index(name = "idx_content_pol_series", columnList = "policy_series_id, version_number")
    })
public class ContentPolicyEntity {

  @Id
  @Column(length = 64, nullable = false)
  private String id;

  @Column(name = "scope_type", length = 24, nullable = false)
  private String scopeType = "TENANT";

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "policy_series_id", length = 64, nullable = false)
  private String policySeriesId;

  @Column(name = "document_number", length = 80, nullable = false)
  private String documentNumber;

  @Column(name = "title", length = 240, nullable = false)
  private String title;

  @Column(name = "title_localization_json", columnDefinition = "text")
  private String titleLocalizationJson;

  @Column(name = "category", length = 32, nullable = false)
  private String category = "HR";

  @Column(name = "issuing_department_id", length = 64)
  private String issuingDepartmentId;

  @Column(name = "issuing_department_name", length = 160)
  private String issuingDepartmentName;

  @Column(name = "summary", length = 500)
  private String summary;

  @Column(name = "content_markdown", columnDefinition = "text", nullable = false)
  private String contentMarkdown;

  @Column(name = "change_notes", length = 1000)
  private String changeNotes;

  @Column(name = "version_number", nullable = false)
  private int versionNumber = 1;

  @Column(name = "version_label", length = 32, nullable = false)
  private String versionLabel = "v1.0";

  @Column(name = "supersedes_policy_id", length = 64)
  private String supersedesPolicyId;

  @Column(name = "status", length = 24, nullable = false)
  private String status = "DRAFT";

  @Column(name = "effective_date")
  private LocalDate effectiveDate;

  @Column(name = "review_date")
  private LocalDate reviewDate;

  @Column(name = "repealed_at")
  private Instant repealedAt;

  @Column(name = "repeal_reason", length = 500)
  private String repealReason;

  @Column(name = "require_ack", nullable = false)
  private boolean requireAck;

  @Column(name = "audience_type", length = 24, nullable = false)
  private String audienceType = "ALL";

  @Column(name = "audience_ids_json", columnDefinition = "text")
  private String audienceIdsJson;

  @Column(name = "attachments_json", columnDefinition = "text")
  private String attachmentsJson;

  @Column(name = "workflow_definition_key", length = 128)
  private String workflowDefinitionKey;

  @Column(name = "workflow_instance_id", length = 64)
  private String workflowInstanceId;

  @Column(name = "ai_knowledge_sync_enabled", nullable = false)
  private boolean aiKnowledgeSyncEnabled = true;

  @Column(name = "ai_knowledge_base_id", length = 64)
  private String aiKnowledgeBaseId;

  @Column(name = "ai_knowledge_document_id", length = 64)
  private String aiKnowledgeDocumentId;

  @Column(name = "ai_knowledge_sync_status", length = 24, nullable = false)
  private String aiKnowledgeSyncStatus = "NOT_SYNCED";

  @Column(name = "ai_knowledge_synced_at")
  private Instant aiKnowledgeSyncedAt;

  @Column(name = "published_by", length = 128)
  private String publishedBy;

  @Column(name = "published_by_name", length = 160)
  private String publishedByName;

  @Column(name = "published_at")
  private Instant publishedAt;

  @Column(name = "view_count", nullable = false)
  private long viewCount;

  @Column(name = "ack_count", nullable = false)
  private long ackCount;

  @Column(name = "target_user_count", nullable = false)
  private long targetUserCount;

  @Column(name = "created_by", length = 128)
  private String createdBy;

  @Column(name = "created_by_name", length = 160)
  private String createdByName;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  @Version
  private Long version;
}
