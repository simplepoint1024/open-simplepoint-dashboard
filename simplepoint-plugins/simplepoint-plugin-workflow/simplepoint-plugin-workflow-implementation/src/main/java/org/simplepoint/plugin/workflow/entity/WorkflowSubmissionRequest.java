package org.simplepoint.plugin.workflow.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Workflow-owned admission and start receipt for an APP submission. */
@Entity
@Table(name = "simpoint_workflow_submission_requests", indexes =
    @Index(name = "idx_workflow_submission_due", columnList = "next_attempt_at,id"))
@Getter
@Setter
public class WorkflowSubmissionRequest {
  @Id @Column(length = 64)
  private String id;
  @Column(name = "tenant_id", length = 64, nullable = false, updatable = false)
  private String tenantId;
  @Column(name = "definition_version", nullable = false, updatable = false)
  private int definitionVersion;
  @Column(name = "instance_id", length = 64)
  private String instanceId;
  @Column(name = "error_code", length = 60)
  private String errorCode;
  @Column(name = "automation_nodes", columnDefinition = "text")
  private String automationNodes;
  @Column(name = "next_attempt_at")
  private Instant nextAttemptAt;
  @Column(nullable = false)
  private int attempts;
}
