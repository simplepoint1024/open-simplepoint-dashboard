package org.simplepoint.app.form.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Instant;
import lombok.Getter;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Subselect;
import org.hibernate.annotations.Synchronize;

/**
 * History pages never load the accepted authority, request payload or complete business snapshot.
 */
@Entity
@Immutable
@Subselect(
    """
    select s.id, s.title, s.tenant_id, s.application_id, s.page_id, s.actor_id, s.form_version,
           s.definition_id, s.definition_version, s.process_instance_id, s.process_status,
           s.record_id, s.status, s.step, s.error_code, s.created_at, s.updated_at,
           s.execution_plan,
           case when s.snapshot_json is not null then true else false end as snapshot_available,
           receipt.state as receipt_status,
           external.state as external_status, external.error_code as external_reason,
           case when external.state = 'ATTENTION' and external.command_json is null
             then true else false end as external_retry_allowed
    from simpoint_app_form_submissions s
    left join simpoint_app_form_approval_executions receipt
      on receipt.submission_id = s.id and receipt.tenant_id = s.tenant_id
        and receipt.plan_step is null and receipt.kind = 'CREATE_RECEIPT'
    left join simpoint_app_form_approval_executions external
      on external.submission_id = s.id and external.tenant_id = s.tenant_id
        and external.plan_step is null and external.kind = 'REQUEST_EXTERNAL_RESULT'
    """)
@Synchronize({"simpoint_app_form_submissions", "simpoint_app_form_approval_executions"})
@Getter
public class ApplicationFormSubmissionReadModel {
  @Id private String id;
  private String title;

  @Column(name = "tenant_id")
  private String tenantId;

  @Column(name = "application_id")
  private String applicationId;

  @Column(name = "page_id")
  private String pageId;

  @Column(name = "actor_id")
  private String actorId;

  @Column(name = "form_version")
  private int formVersion;

  @Column(name = "definition_id")
  private String definitionId;

  @Column(name = "definition_version")
  private int definitionVersion;

  @Column(name = "process_instance_id")
  private String processInstanceId;

  @Column(name = "process_status")
  private String processStatus;

  @Column(name = "execution_plan")
  private boolean executionPlan;

  @Column(name = "receipt_status")
  private String receiptStatus;

  @Column(name = "external_status")
  private String externalStatus;

  @Column(name = "external_reason")
  private String externalReason;

  @Column(name = "external_retry_allowed")
  private boolean externalRetryAllowed;

  @Column(name = "record_id")
  private String recordId;

  private String status;
  private String step;

  @Column(name = "error_code")
  private String errorCode;

  @Column(name = "created_at")
  private Instant createdAt;

  @Column(name = "updated_at")
  private Instant updatedAt;

  @Column(name = "snapshot_available")
  private boolean snapshotAvailable;
}
