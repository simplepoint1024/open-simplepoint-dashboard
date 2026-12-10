package org.simplepoint.plugin.app.form.service;

import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.UpdateApplicationFormRecordCommand;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.springframework.stereotype.Service;

/**
 * Resumes the exact accepted intent through independently committed, idempotent remote boundaries.
 */
@Service
public class FormSubmissionProcessor {
  private static final org.slf4j.Logger LOGGER =
      org.slf4j.LoggerFactory.getLogger(FormSubmissionProcessor.class);
  private final FormSubmissionJournal journal;
  private final ApplicationFormRecordServiceImpl records;
  private final FormWorkflowGateway workflow;

  /** Creates the coordinator with explicit persistence, policy and service dependencies. */
  public FormSubmissionProcessor(
      FormSubmissionJournal journal,
      ApplicationFormRecordServiceImpl records,
      FormWorkflowGateway workflow) {
    this.journal = journal;
    this.records = records;
    this.workflow = workflow;
  }

  /**
   * Bounded immediate progress; the same entry point is used after restart and by the recovery
   * worker.
   */
  public void advance(String id) {
    var work = journal.claim(id);
    if (work == null) {
      return;
    }
    var accepted = work.accepted();
    try {
      if ("PREPARED".equals(work.step())) {
        try (var ignored = new FormSubmissionAuthorization(accepted)) {
          journal.captured(
              id, work.token(), capture(accepted, WorkflowSubmissionEvents.operation(id)));
        }
      } else {
        String tenant = accepted.form().tenantId();
        var outcome = workflow.submissionOutcome(tenant, id, work.definitionVersion());
        journal.reconciled(tenant, id, work.definitionVersion(), work.token(), outcome);
      }
    } catch (RuntimeException failure) {
      var code =
          failure instanceof ApplicationFormException domain
              ? domain.errorCode()
              : org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode
                  .RUNTIME_UNAVAILABLE;
      LOGGER.warn(
          "Submission operation deferred: submission={}, step={}, code={}", id, work.step(), code);
      if ("PREPARED".equals(work.step())
          && (code
                  == org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode
                      .RECORD_OPERATION_REJECTED
              || code
                  == org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode
                      .RECORD_REFERENCE_CONFLICT)) {
        journal.rejected(id, work.token(), code);
      } else {
        journal.failed(id, work.token(), code.name(), false);
      }
    }
  }

  private org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView capture(
      AcceptedFormSubmission accepted, String operationKey) {
    var command = accepted.command();
    if (command.recordId() == null) {
      return records.captureCreate(
          accepted.form(),
          new CreateApplicationFormRecordCommand(
              command.runtime(),
              operationKey,
              FormRecordState.SUBMITTED,
              command.values(),
              command.referenceMappings()),
          accepted.snapshotRequirements());
    }
    var update =
        new UpdateApplicationFormRecordCommand(
            command.runtime(),
            command.expectedVersion(),
            operationKey,
            FormRecordState.SUBMITTED,
            command.values(),
            command.referenceMappings());
    return accepted.relatedScope() == null
        ? records.captureUpdate(
            accepted.form(), command.recordId(), update, accepted.snapshotRequirements())
        : records.captureRelatedUpdate(
            accepted.form(),
            command.recordId(),
            update,
            accepted.snapshotRequirements(),
            accepted.relatedScope());
  }
}
