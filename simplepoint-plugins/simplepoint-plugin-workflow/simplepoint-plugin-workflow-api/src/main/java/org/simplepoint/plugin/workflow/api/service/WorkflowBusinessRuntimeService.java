package org.simplepoint.plugin.workflow.api.service;

import java.util.List;
import org.simplepoint.plugin.workflow.api.WorkflowErrorDecoder;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents.Outcome;
import org.simplepoint.plugin.workflow.api.model.WorkflowInvocationContext;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.BoundVersion;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.ProcessInstanceSummary;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.RuntimeForm;
import org.simplepoint.remoting.RemoteContract;

/** Narrow trusted business-engine boundary; it grants no definition administration authority. */
@RemoteContract(
    name = "workflow.business-runtime",
    version = "1",
    errorDecoder = WorkflowErrorDecoder.class)
public interface WorkflowBusinessRuntimeService {
  /** Pages published process definitions bound to the exact authorized form version. */
  org.simplepoint.plugin.workflow.api.model.WorkflowModels.PageResult<
          org.simplepoint.plugin.workflow.api.model.WorkflowModels.BoundDefinition>
      boundDefinitions(
          WorkflowInvocationContext context,
          String provider,
          String formId,
          int formVersion,
          String keyword,
          int page,
          int size);

  /** Returns only current definition keys for a trusted form owner's authorized draft operation. */
  List<BoundVersion> activeFormBindings(
      WorkflowInvocationContext context, String provider, String formId, int formVersion);

  /** Reads the current task form after checking the effective actor and task participation. */
  RuntimeForm taskForm(WorkflowInvocationContext context, String taskId);

  /** Reads the authorized starter contract for a pinned process version. */
  RuntimeForm startForm(WorkflowInvocationContext context, String definitionId, Integer version);

  /** Reads the approval nodes and receipt waits from the exact published executable version. */
  org.simplepoint.plugin.workflow.api.model.WorkflowAutomationTopology automationTopology(
      WorkflowInvocationContext context, String definitionId, int version);

  /** Validates starter values and directory identities without creating a process. */
  RuntimeForm validateStartForm(
      WorkflowInvocationContext context,
      String definitionId,
      int version,
      java.util.Map<String, Object> variables,
      java.util.List<String> ccUserIds);

  /** Reads a durable outcome by submission after an exceptional projection delay. */
  Outcome submissionOutcome(String tenantId, String submissionId, int definitionVersion);

  /** Returns the original contract only when this actor can resubmit the terminal round. */
  org.simplepoint.plugin.workflow.api.model.WorkflowResubmission resubmissionForm(
      WorkflowInvocationContext context, String processInstanceId);

  /** The same tenant and participant boundary used by the workflow progress page. */
  ProcessInstanceSummary instance(WorkflowInvocationContext context, String processInstanceId);
}
