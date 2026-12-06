package org.simplepoint.plugin.app.form.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Durable local operation for approval-triggered downstream drafts, writebacks or external actions. */
@Entity
@Table(name = "simpoint_app_form_approval_executions",
    indexes = @Index(name = "idx_app_approval_due", columnList = "next_attempt_at,id"))
@Getter
@Setter
public class FormApprovalExecution {
  @Id
  @Column(length = 64)
  private String id;
  @Column(name = "submission_id", length = 64, nullable = false, updatable = false)
  private String submissionId;
  @Column(name = "tenant_id", length = 64, nullable = false, updatable = false)
  private String tenantId;
  @Column(length = 24, nullable = false, updatable = false)
  private String kind;
  @Column(name = "plan_step", length = 64, updatable = false)
  private String planStep;
  @Column(name = "trigger_json", columnDefinition = "text", updatable = false)
  private String triggerJson;
  @Column(name = "triggered_at", updatable = false)
  private Instant triggeredAt;
  @Column(name = "completed_at")
  private Instant completedAt;
  @Column(name = "writeback_json", columnDefinition = "text")
  private String writebackJson;
  @Column(name = "external_output_json", columnDefinition = "text")
  private String externalOutputJson;
  @Column(length = 24, nullable = false)
  private String state;
  @Column(name = "next_attempt_at")
  private Instant nextAttemptAt;
  @Column(name = "execution_token", length = 36)
  private String executionToken;
  @Column(nullable = false)
  private int attempts;
  @Column(name = "command_json", columnDefinition = "text")
  private String commandJson;
  @Column(name = "result_record_id", length = 64)
  private String resultRecordId;
  @Column(name = "error_code", length = 80)
  private String errorCode;
}
