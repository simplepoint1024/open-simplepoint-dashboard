package org.simplepoint.plugin.workflow.service;

import org.flowable.engine.RuntimeService;
import org.simplepoint.events.api.EventHandler;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventSubscription;
import org.simplepoint.plugin.workflow.api.event.WorkflowFormActionEvents;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Resumes only the exact registered message wait, inside Workflow's inbox transaction. */
@Component
@ConditionalOnProperty(prefix = "simplepoint.events", name = "enabled", havingValue = "true")
class WorkflowFormResumeHandler implements EventHandler {
  private final WorkflowSubmissionJournal submissions;
  private final WorkflowCenterServiceImpl engine;
  private final RuntimeService runtime;

  WorkflowFormResumeHandler(
      WorkflowSubmissionJournal submissions,
      WorkflowCenterServiceImpl engine,
      RuntimeService runtime) {
    this.submissions = submissions;
    this.engine = engine;
    this.runtime = runtime;
  }

  @Override
  public EventSubscription subscription() {
    return WorkflowFormActionEvents.RESUME_WAIT;
  }

  @Override
  public void handle(EventMessage event) {
    var wait = WorkflowFormActionEvents.wait(event);
    if (submissions.resume(runtime, event, wait)) {
      engine.synchronizeEngineState(wait.instance());
    }
  }
}
