package org.simplepoint.plugin.workflow.api.service;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.workflow.api.WorkflowErrorDecoder;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Trusted cross-module RPC contract enabling AI agents and business modules (such as Enterprise
 * Content Center) to discover startable workflows, inspect pending tasks, start Flowable processes
 * by definition key, and query process instance status under strict tenant isolation.
 */
@RemoteContract(
    name = "workflow.ai-tools",
    version = "1",
    errorDecoder = WorkflowErrorDecoder.class)
public interface WorkflowAiToolPort {

  /** Lists published startable process definitions in the target tenant matching an optional keyword. */
  @RemoteOperation(idempotent = true)
  List<Map<String, Object>> listStartableDefinitions(
      @Nullable String tenantId, @Nullable String userId, @Nullable String keyword, int limit);

  /** Lists active pending Flowable user tasks assigned or offered to the specified user. */
  @RemoteOperation(idempotent = true)
  List<Map<String, Object>> listMyPendingTasks(
      @Nullable String tenantId, @Nullable String userId, int limit);

  /** Starts a new Flowable process instance by definition key under the target tenant and starter. */
  @RemoteOperation(idempotent = false)
  Map<String, Object> startProcessByKey(
      @Nullable String tenantId,
      @Nullable String userId,
      String definitionKey,
      @Nullable String businessKey,
      @Nullable String title,
      @Nullable Map<String, Object> variables);

  /** Returns current execution status and active tasks for a tenant-scoped process instance. */
  @RemoteOperation(idempotent = true)
  Map<String, Object> getProcessInstanceStatus(
      @Nullable String tenantId, @Nullable String userId, String processInstanceId);
}
