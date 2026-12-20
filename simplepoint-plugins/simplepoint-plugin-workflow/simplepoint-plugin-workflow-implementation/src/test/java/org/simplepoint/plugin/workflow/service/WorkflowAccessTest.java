package org.simplepoint.plugin.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes;

/** Verifies workflow access checks follow tenant package entitlement boundaries. */
class WorkflowAccessTest {

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void tenantScopeAdministratorWithoutWorkflowEntitlementIsDenied() {
    var context = new AuthorizationContext();
    context.setUserId("admin-1");
    context.setScopeType(AuthorizationScopeType.TENANT);
    context.setIsAdministrator(true);
    context.setAttributes(Map.of("X-Tenant-Id", "tenant-1"));
    context.setResources(List.of());
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, context);

    assertThat(WorkflowAccess.allowed(WorkflowResourceCodes.TASKS_HANDLE)).isFalse();
    assertThat(WorkflowAccess.canViewPersonalMatters()).isFalse();
  }

  @Test
  void tenantScopeWithExplicitEntitlementIsAllowed() {
    var context = new AuthorizationContext();
    context.setUserId("admin-1");
    context.setScopeType(AuthorizationScopeType.TENANT);
    context.setIsAdministrator(true);
    context.setAttributes(Map.of("X-Tenant-Id", "tenant-1"));
    context.setResources(List.of(WorkflowResourceCodes.TASKS_HANDLE));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, context);

    assertThat(WorkflowAccess.allowed(WorkflowResourceCodes.TASKS_HANDLE)).isTrue();
    assertThat(WorkflowAccess.canViewPersonalMatters()).isFalse();
  }
}
