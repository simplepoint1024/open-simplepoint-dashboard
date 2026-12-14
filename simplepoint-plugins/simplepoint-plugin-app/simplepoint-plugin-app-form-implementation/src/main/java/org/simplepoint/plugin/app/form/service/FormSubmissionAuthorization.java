package org.simplepoint.plugin.app.form.service;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.ResourceDataScope;
import org.simplepoint.core.ResourcePolicyContext;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.workflow.api.model.WorkflowInvocationContext;
import org.simplepoint.security.context.AuthorizationContextRejection;
import org.simplepoint.security.context.AuthorizationContextService;

/**
 * An accepted intent carries bounded authority, never an access token or arbitrary serialized
 * context.
 */
final class FormSubmissionAuthorization implements AutoCloseable {
  private final AuthorizationContext previous = AuthorizationContextHolder.getContext();
  private final String resource = ResourcePolicyContext.get();

  FormSubmissionAuthorization(AuthorizationContext current, String resourceCode) {
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, current);
    ResourcePolicyContext.set(resourceCode);
  }

  FormSubmissionAuthorization(AcceptedFormSubmission submission) {
    DnaInvocationContext data = submission.dataAuthority();
    var workflow = submission.workflowAuthority();
    if (!data.tenantId().equals(submission.form().tenantId())
        || !data.tenantId().equals(workflow.tenantId())
        || !data.actorId().equals(workflow.actorId())
        || !data.resourceCode().equals(submission.form().resourceCode())) {
      throw new IllegalStateException("Submission authority does not match its accepted form");
    }
    var context = new AuthorizationContext();
    context.setUserId(data.actorId());
    context.setScopeType(AuthorizationScopeType.TENANT);
    context.setIsAdministrator(data.administrator());
    context.setResources(data.resources());
    context.setRoles(workflow.roles());
    Map<String, String> attributes = new HashMap<>();
    attributes.put("X-Tenant-Id", data.tenantId());
    if (data.organizationId() != null) {
      attributes.put("X-Org-Dept-Id", data.organizationId());
    }
    context.setAttributes(attributes);
    context.setDataScopeType(data.dataScopeType());
    context.setDeptIds(data.departmentIds());
    context.setDataScopeIncludeSelf(data.dataScopeIncludeSelf());
    Map<String, Map<String, String>> fields = new HashMap<>();
    Map<String, ResourceDataScope> scopes = new HashMap<>();
    data.additionalResourcePolicies()
        .forEach(
            (resource, policy) -> {
              fields.put(resource, policy.fieldPermissions());
              scopes.put(
                  resource,
                  new ResourceDataScope(
                      policy.dataScopeType(),
                      policy.departmentIds(),
                      policy.dataScopeIncludeSelf(),
                      policy.dataScopeExpressions()));
            });
    fields.put(data.resourceCode(), data.fieldPermissions());
    if (data.dataScopeType() != null) {
      scopes.put(
          data.resourceCode(),
          new ResourceDataScope(
              data.dataScopeType(),
              data.departmentIds(),
              data.dataScopeIncludeSelf(),
              data.dataScopeExpressions()));
    }
    context.setResourceFieldPermissions(fields);
    context.setResourceDataScopes(scopes);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, context);
    ResourcePolicyContext.set(data.resourceCode());
  }

  static AuthorizationContext current(
      AuthorizationContextService authorization, AcceptedFormSubmission accepted) {
    return current(
        authorization,
        accepted.form().tenantId(),
        accepted.dataAuthority().actorId(),
        accepted.roleId());
  }

  static AuthorizationContext current(
      AuthorizationContextService authorization, String tenant, String actor, String role) {
    var attributes = new HashMap<>(Map.of("X-Tenant-Id", tenant, "X-User-Id", actor));
    if (role != null) {
      attributes.put("X-Role-Id", role);
    }
    final AuthorizationContext current;
    try {
      current = authorization.checkedCalculate(tenant, actor, null, attributes);
    } catch (AuthorizationContextRejection denied) {
      throw accessDenied();
    }
    if (current == null
        || current.getScopeType() != AuthorizationScopeType.TENANT
        || !tenant.equals(current.getAttribute("X-Tenant-Id"))
        || !actor.equals(current.getUserId())) {
      throw accessDenied();
    }
    return current;
  }

  private static ApplicationFormException accessDenied() {
    return new ApplicationFormException(
        ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
        "Current authorization is unavailable for the submission actor");
  }

  static WorkflowInvocationContext workflowContext() {
    var current = AuthorizationContextHolder.getContext();
    if (current == null || current.getScopeType() != AuthorizationScopeType.TENANT) {
      throw new org.simplepoint.plugin.app.form.api.error.ApplicationFormException(
          org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode
              .TENANT_CONTEXT_REQUIRED,
          "An active organization workspace is required");
    }
    String activeResource = ResourcePolicyContext.get();
    Set<String> scopedResources;
    if (current.getResources() == null || current.getResources().isEmpty()) {
      scopedResources = Set.of();
    } else if (activeResource != null && !activeResource.isBlank()) {
      java.util.LinkedHashSet<String> kept = new java.util.LinkedHashSet<>();
      for (String code : current.getResources()) {
        if (code == null || code.isBlank()) {
          continue;
        }
        if (code.startsWith("workflow.")
            || code.equals(activeResource)
            || code.startsWith(activeResource + ".")) {
          kept.add(code);
        }
      }
      scopedResources = Set.copyOf(kept);
    } else {
      scopedResources = Set.copyOf(current.getResources());
    }
    return new WorkflowInvocationContext(
        current.getAttribute("X-Tenant-Id"),
        current.getUserId(),
        org.simplepoint.core.AuthorizationScopeGuards.isPlatformAdministrator(current),
        scopedResources,
        current.getRoles() == null ? Set.of() : Set.copyOf(current.getRoles()));
  }

  @Override
  public void close() {
    if (previous == null) {
      RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    } else {
      RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, previous);
    }
    ResourcePolicyContext.set(resource);
  }
}
