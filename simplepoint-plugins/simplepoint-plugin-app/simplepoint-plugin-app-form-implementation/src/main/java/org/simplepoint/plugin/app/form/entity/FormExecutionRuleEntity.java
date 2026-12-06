package org.simplepoint.plugin.app.form.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Version zero is the mutable draft. Positive versions are append-only publication snapshots. */
@Entity
@Table(name = "simpoint_app_form_execution_rules")
@Getter
@Setter
public class FormExecutionRuleEntity {
  @Id
  @Column(length = 64)
  private String id;
  @Column(name = "binding_id", length = 64, nullable = false)
  private String bindingId;
  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;
  @Column(name = "application_id", length = 36, nullable = false)
  private String applicationId;
  @Column(name = "page_id", length = 36, nullable = false)
  private String pageId;
  @Column(name = "form_id", length = 36, nullable = false)
  private String formId;
  @Column(name = "version_number", nullable = false)
  private int version;
  @Column(name = "draft_revision", nullable = false)
  private long draftRevision;
  @Column(name = "spec_json", columnDefinition = "text", nullable = false)
  private String specJson;
  @Column(name = "modified_at", nullable = false)
  private Instant modifiedAt;
  @Column(name = "modified_by", length = 64, nullable = false)
  private String modifiedBy;
}
