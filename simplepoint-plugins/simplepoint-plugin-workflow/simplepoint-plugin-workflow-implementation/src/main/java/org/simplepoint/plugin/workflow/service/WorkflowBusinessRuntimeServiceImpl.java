package org.simplepoint.plugin.workflow.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.ResourcePolicyContext;
import org.simplepoint.plugin.app.form.api.model.FormWorkflowStartInput;
import org.simplepoint.plugin.workflow.api.WorkflowException;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents.Outcome;
import org.simplepoint.plugin.workflow.api.model.WorkflowInvocationContext;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.BoundVersion;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.ProcessInstanceSummary;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.RuntimeForm;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.StartProcessCommand;
import org.simplepoint.plugin.workflow.api.service.WorkflowBusinessRuntimeService;
import org.simplepoint.plugin.workflow.api.service.WorkflowCenterService;
import org.simplepoint.plugin.workflow.configuration.WorkflowBusinessRemoteProperties;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Restores accepted user authority for one trusted call; never elevates the caller's authority. */
@Service
@RemoteProvider
@EnableConfigurationProperties(WorkflowBusinessRemoteProperties.class)
public class WorkflowBusinessRuntimeServiceImpl implements WorkflowBusinessRuntimeService {
  private final WorkflowCenterService workflow;
  private final Set<String> allowedCallers;
  private final WorkflowSubmissionJournal submissions;

  /** Creates the coordinator with explicit persistence, policy and service dependencies. */
  public WorkflowBusinessRuntimeServiceImpl(
      WorkflowCenterService workflow,
      WorkflowBusinessRemoteProperties properties,
      @Nullable WorkflowSubmissionJournal submissions) {
    this.workflow = workflow;
    this.submissions = submissions;
    this.allowedCallers = Set.copyOf(properties.getAllowedCallers());
  }

  @Override
  public org.simplepoint.plugin.workflow.api.model.WorkflowModels.PageResult<
          org.simplepoint.plugin.workflow.api.model.WorkflowModels.BoundDefinition>
      boundDefinitions(
          WorkflowInvocationContext context,
          String provider,
          String formId,
          int formVersion,
          String keyword,
          int page,
          int size) {
    return invoke(
        context,
        () -> workflow.boundDefinitions(provider, formId, formVersion, keyword, page, size));
  }

  @Override
  public List<BoundVersion> activeFormBindings(
      WorkflowInvocationContext context, String provider, String formId, int formVersion) {
    return invoke(context, () -> workflow.activeFormBindings(provider, formId, formVersion));
  }

  @Override
  public RuntimeForm taskForm(WorkflowInvocationContext context, String taskId) {
    return invoke(context, () -> workflow.taskForm(taskId));
  }

  @Override
  public RuntimeForm startForm(
      WorkflowInvocationContext context, String definitionId, Integer version) {
    return invoke(context, () -> workflow.startForm(definitionId, version));
  }

  @Override
  public org.simplepoint.plugin.workflow.api.model.WorkflowAutomationTopology automationTopology(
      WorkflowInvocationContext context, String definitionId, int version) {
    return invoke(context, () -> workflow.automationTopology(definitionId, version));
  }

  @Override
  public RuntimeForm validateStartForm(
      WorkflowInvocationContext context,
      String definitionId,
      int version,
      Map<String, Object> variables,
      java.util.List<String> ccUserIds) {
    return invoke(
        context, () -> workflow.validateStartForm(definitionId, version, variables, ccUserIds));
  }

  @Override
  @Transactional(readOnly = true)
  public Outcome submissionOutcome(String tenantId, String submissionId, int definitionVersion) {
    requireCaller();
    return submissions == null
        ? null
        : submissions.outcome(tenantId, submissionId, definitionVersion);
  }

  ProcessInstanceSummary startAccepted(
      WorkflowSubmissionJournal.Start start, FormWorkflowStartInput input) {
    var context =
        new WorkflowInvocationContext(
            start.tenant(),
            input.actorId(),
            input.administrator(),
            input.resources(),
            input.roles());
    var command =
        new StartProcessCommand(
            start.version(),
            "app-form:" + start.id(),
            input.title(),
            input.variables(),
            input.ccUserIds(),
            WorkflowSubmissionEvents.operation(start.id()));
    return asActor(
        context,
        () ->
            WorkflowBusinessSubmissionScope.call(
                input.completionWaits(),
                () ->
                    input.previousInstanceId() == null
                        ? workflow.start(input.definitionId(), command)
                        : workflow.resubmit(input.previousInstanceId(), command)));
  }

  @Override
  public org.simplepoint.plugin.workflow.api.model.WorkflowResubmission resubmissionForm(
      WorkflowInvocationContext context, String processInstanceId) {
    return invoke(context, () -> workflow.resubmissionForm(processInstanceId));
  }

  @Override
  public ProcessInstanceSummary instance(
      WorkflowInvocationContext context, String processInstanceId) {
    return invoke(context, () -> workflow.progress(processInstanceId).diagram().instance());
  }

  private <T> T invoke(WorkflowInvocationContext invocation, Supplier<T> action) {
    requireCaller();
    return asActor(invocation, action);
  }

  private <T> T asActor(WorkflowInvocationContext invocation, Supplier<T> action) {
    java.util.Objects.requireNonNull(invocation, "invocation");
    AuthorizationContext previous = AuthorizationContextHolder.getContext();
    String resource = ResourcePolicyContext.get();
    AuthorizationContext current = new AuthorizationContext();
    current.setScopeType(AuthorizationScopeType.TENANT);
    current.setAttributes(Map.of("X-Tenant-Id", invocation.tenantId()));
    current.setUserId(invocation.actorId());
    current.setIsAdministrator(invocation.administrator());
    current.setResources(invocation.resources());
    current.setRoles(invocation.roles());
    try {
      RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, current);
      ResourcePolicyContext.set(null);
      return action.get();
    } finally {
      if (previous == null) {
        RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
      } else {
        RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, previous);
      }
      ResourcePolicyContext.set(resource);
    }
  }

  private void requireCaller() {
    if (!org.simplepoint.core.security.ServiceClientIdentity.allowed(
        SecurityContextHolder.getContext().getAuthentication(), allowedCallers)) {
      throw new WorkflowException(
          WorkflowException.Code.FORBIDDEN, "Caller cannot invoke the workflow business contract");
    }
  }
}
