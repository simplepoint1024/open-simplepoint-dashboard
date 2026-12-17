package org.simplepoint.plugin.app.form.service;

import org.jspecify.annotations.Nullable;
import org.simplepoint.events.api.EventHandler;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventSubscription;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents.Outcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Projects authoritative workflow outcomes into the APP submission journal. */
@Component
@ConditionalOnProperty(prefix = "simplepoint.events", name = "enabled", havingValue = "true")
public class FormWorkflowResultHandler implements EventHandler {
  private static final Logger LOGGER = LoggerFactory.getLogger(FormWorkflowResultHandler.class);

  private final FormSubmissionJournal journal;
  private final @Nullable FormInvoiceLifecycleCoordinator invoiceCoordinator;

  /** Creates the workflow result event handler. */
  public FormWorkflowResultHandler(FormSubmissionJournal journal) {
    this(journal, null);
  }

  /** Creates the workflow result event handler with optional invoice lifecycle settlement. */
  @Autowired
  public FormWorkflowResultHandler(
      FormSubmissionJournal journal,
      @Autowired(required = false) @Nullable FormInvoiceLifecycleCoordinator invoiceCoordinator) {
    this.journal = journal;
    this.invoiceCoordinator = invoiceCoordinator;
  }

  @Override
  public EventSubscription subscription() {
    return WorkflowSubmissionEvents.PROJECT;
  }

  @Override
  public void handle(EventMessage event) {
    String tenant = event.tenantId();
    String submissionId = WorkflowSubmissionEvents.submission(event);
    var outcome = WorkflowSubmissionEvents.outcome(event);
    journal.project(tenant, submissionId, (int) event.generation(), outcome);
    if (invoiceCoordinator != null
        && outcome != null
        && FormInvoiceLifecycleCoordinator.isSettleableState(outcome.state())) {
      var target = journal.findSettlementTarget(tenant, submissionId);
      if (target != null && target.hasInvoiceField()) {
        Runnable settle = () -> settleInvoiceOutcome(tenant, submissionId, target, outcome);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
          TransactionSynchronizationManager.registerSynchronization(
              new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                  settle.run();
                }
              });
        } else {
          settle.run();
        }
      }
    }
  }

  private void settleInvoiceOutcome(
      final String tenant,
      final String submissionId,
      final FormInvoiceLifecycleCoordinator.SettlementTarget target,
      final Outcome outcome) {
    try {
      invoiceCoordinator.onWorkflowTerminalOutcome(target, outcome);
      completeSettlementSafe(tenant, submissionId);
    } catch (InvoiceException ex) {
      String code =
          ex.code() == null || ex.code().isBlank() ? "INVOICE_SETTLEMENT_FAILED" : ex.code();
      boolean permanent = InvoiceErrorCode.INVOICE_RISK_BLOCKED.code().equals(code);
      LOGGER.error(
          "Invoice workflow settlement failed (permanent={}): submission={}, state={}, code={}",
          permanent,
          submissionId,
          outcome.state(),
          code,
          ex);
      recordSettlementFailureSafe(tenant, submissionId, code, permanent);
      throw ex;
    } catch (RuntimeException ex) {
      LOGGER.error(
          "Transient invoice workflow settlement failure: submission={}, state={}",
          submissionId,
          outcome.state(),
          ex);
      recordSettlementFailureSafe(tenant, submissionId, "INVOICE_SETTLEMENT_FAILED", false);
      throw ex;
    }
  }

  private void completeSettlementSafe(final String tenant, final String submissionId) {
    try {
      journal.completeInvoiceSettlement(tenant, submissionId, null);
    } catch (RuntimeException completeEx) {
      LOGGER.warn(
          "Failed to mark invoice settlement completed: submission={}",
          submissionId,
          completeEx);
    }
  }

  private void recordSettlementFailureSafe(
      final String tenant,
      final String submissionId,
      final String errorCode,
      final boolean permanent) {
    try {
      journal.recordInvoiceSettlementFailure(tenant, submissionId, errorCode, permanent);
    } catch (RuntimeException recordEx) {
      LOGGER.warn(
          "Failed to record invoice settlement failure state: submission={}, code={}",
          submissionId,
          errorCode,
          recordEx);
    }
  }
}
