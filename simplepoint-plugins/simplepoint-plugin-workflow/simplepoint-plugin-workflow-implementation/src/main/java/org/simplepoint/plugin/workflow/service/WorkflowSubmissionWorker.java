package org.simplepoint.plugin.workflow.service;

import java.time.Instant;
import java.util.Objects;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormWorkflowPort;
import org.simplepoint.plugin.workflow.api.WorkflowException;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents.Outcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Resolves the frozen APP input outside the workflow transaction. */
@Component
@ConditionalOnProperty(prefix = "simplepoint.events", name = "enabled", havingValue = "true")
public class WorkflowSubmissionWorker {
  private static final Logger LOG = LoggerFactory.getLogger(WorkflowSubmissionWorker.class);
  private final WorkflowSubmissionJournal journal;
  private final ApplicationFormWorkflowPort forms;
  private final WorkflowBusinessRuntimeServiceImpl workflow;
  private final TransactionTemplate transactions;

  /** Creates a worker that resolves form inputs and starts accepted workflows. */
  public WorkflowSubmissionWorker(
      WorkflowSubmissionJournal journal,
      ApplicationFormWorkflowPort forms,
      WorkflowBusinessRuntimeServiceImpl workflow,
      PlatformTransactionManager manager) {
    this.journal = journal;
    this.forms = forms;
    this.workflow = workflow;
    transactions = new TransactionTemplate(manager);
  }

  /** Polls due workflow submission requests and dispatches them for execution. */
  @Scheduled(
      scheduler = "workflowSubmissionScheduler",
      fixedDelayString = "${simplepoint.workflow.form-submission-delay:1s}")
  public void dispatch() {
    for (var start :
        Objects.requireNonNull(transactions.execute(status -> journal.due(Instant.now())))) {
      dispatch(start);
    }
  }

  void dispatch(WorkflowSubmissionJournal.Start start) {
    try {
      var input = forms.startInput(start.tenant(), start.id(), start.version());
      transactions.executeWithoutResult(
          status -> {
            var row = journal.lockDue(start);
            if (row == null) {
              return;
            }
            var instance = workflow.startAccepted(start, input);
            if (!input.automationNodes().isEmpty()) {
              row.setAutomationNodes(String.join("\n", input.automationNodes()));
            }
            journal.finish(
                row,
                new Outcome(
                    instance.status(),
                    instance.id(),
                    null,
                    instance.endedAt(),
                    "COMPLETED".equals(instance.status()) ? Boolean.FALSE : null));
          });
    } catch (RuntimeException failure) {
      String rejection = rejection(failure);
      LOG.warn(
          "Workflow submission deferred or rejected: submission={}, decision={}, error={}",
          start.id(),
          rejection == null ? "DEFER" : rejection,
          describeFailure(failure));
      transactions.executeWithoutResult(
          status -> {
            var row = journal.lockDue(start);
            if (row == null) {
              return;
            }
            if (rejection == null) {
              journal.defer(row);
            } else {
              journal.finish(
                  row, new Outcome(WorkflowSubmissionEvents.REJECTED_START, null, rejection));
            }
          });
    }
  }

  static String rejection(RuntimeException failure) {
    if (failure instanceof ApplicationFormException form) {
      return switch (form.errorCode()) {
        case RESOURCE_ACCESS_DENIED, TENANT_CONTEXT_REQUIRED, ACTOR_CONTEXT_REQUIRED ->
            "WORKFLOW_FORBIDDEN";
        case APPLICATION_NOT_FOUND,
            FORM_NOT_FOUND,
            VERSION_NOT_FOUND,
            PAGE_NOT_FOUND,
            FORM_ARCHIVED,
            DOCUMENT_INVALID,
            RECORD_NOT_FOUND,
            RECORD_INVALID,
            PAGE_NOT_PUBLISHED,
            RECORD_OPERATION_REJECTED,
            RECORD_REFERENCE_CONFLICT,
            PERSISTENCE_FAILED ->
            "WORKFLOW_VALIDATION";
        default -> null;
      };
    }
    if (failure instanceof WorkflowException workflow) {
      return switch (workflow.getCode()) {
        case FORBIDDEN, VALIDATION, NOT_FOUND, CONFLICT, HISTORY_REMOVAL_BLOCKED ->
            "WORKFLOW_" + workflow.getCode().name();
        default -> null;
      };
    }
    return null;
  }

  private static String describeFailure(RuntimeException failure) {
    if (failure instanceof ApplicationFormException form) {
      return "ApplicationFormException[" + form.errorCode() + "]: " + form.getMessage();
    }
    if (failure instanceof WorkflowException workflow) {
      return "WorkflowException[" + workflow.getCode() + "]: " + workflow.getMessage();
    }
    return failure.getClass().getSimpleName()
        + (failure.getMessage() == null ? "" : ": " + failure.getMessage());
  }
}
