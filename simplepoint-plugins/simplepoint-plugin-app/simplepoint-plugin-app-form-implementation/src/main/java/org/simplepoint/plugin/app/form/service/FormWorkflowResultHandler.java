package org.simplepoint.plugin.app.form.service;

import org.simplepoint.events.api.EventHandler;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventSubscription;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Projects authoritative workflow outcomes into the APP submission journal. */
@Component
@ConditionalOnProperty(prefix = "simplepoint.events", name = "enabled", havingValue = "true")
public class FormWorkflowResultHandler implements EventHandler {
  private final FormSubmissionJournal journal;

  /** Creates the workflow result event handler. */
  public FormWorkflowResultHandler(FormSubmissionJournal journal) {
    this.journal = journal;
  }

  @Override
  public EventSubscription subscription() {
    return WorkflowSubmissionEvents.PROJECT;
  }

  @Override
  public void handle(EventMessage event) {
    journal.project(
        event.tenantId(),
        WorkflowSubmissionEvents.submission(event),
        (int) event.generation(),
        WorkflowSubmissionEvents.outcome(event));
  }
}
