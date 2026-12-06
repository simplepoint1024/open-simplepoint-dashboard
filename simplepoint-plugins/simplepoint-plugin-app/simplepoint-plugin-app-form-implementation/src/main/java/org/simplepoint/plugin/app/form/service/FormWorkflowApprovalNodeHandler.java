package org.simplepoint.plugin.app.form.service;

import org.simplepoint.events.api.EventHandler;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventSubscription;
import org.simplepoint.plugin.workflow.api.event.WorkflowFormActionEvents;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "simplepoint.events", name = "enabled", havingValue = "true")
class FormWorkflowApprovalNodeHandler implements EventHandler {
  private final FormSubmissionJournal submissions;

  FormWorkflowApprovalNodeHandler(FormSubmissionJournal submissions) {
    this.submissions = submissions;
  }

  @Override
  public EventSubscription subscription() {
    return WorkflowFormActionEvents.PROJECT_NODE;
  }

  @Override
  public void handle(EventMessage event) {
    var approval = WorkflowFormActionEvents.approval(event);
    submissions.projectApprovalNode(event.tenantId(), event.resourceId(), Math.toIntExact(event.generation()),
        approval, event.occurredAt());
  }
}
