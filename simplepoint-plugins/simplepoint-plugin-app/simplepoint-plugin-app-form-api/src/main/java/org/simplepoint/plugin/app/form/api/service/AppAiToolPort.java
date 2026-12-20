package org.simplepoint.plugin.app.form.api.service;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Cross-service AI tool contract exposing RBAC-governed APP runtime queries, record drafting/
 * submission, aggregations, and Form Designer inspection to the AI Orchestration module.
 *
 * <p>Every operation re-authorizes the caller's exact {@code AuthorizationContext} on the APP
 * side, enforces dynamic data scopes, and strips {@code HIDDEN}/{@code MASKED} fields before
 * returning payloads to LLMs.
 */
@RemoteContract(name = "app.ai-tools", version = "1")
public interface AppAiToolPort {

  /** Lists published applications and form pages visible to the caller inside the tenant. */
  @RemoteOperation(idempotent = true)
  List<Map<String, Object>> listAuthorizedPages(
      String tenantId,
      String userId,
      @Nullable String contextId,
      @Nullable String keyword,
      int limit);

  /** Reads the authorized field schema of a published form page (excluding hidden fields). */
  @RemoteOperation(idempotent = true)
  Map<String, Object> getPageFormSchema(
      String tenantId,
      String userId,
      @Nullable String contextId,
      String applicationId,
      String pageId);

  /** Queries authorized records for a published form page with server data scope & field masking. */
  @RemoteOperation(idempotent = true)
  Map<String, Object> queryRecords(
      String tenantId,
      String userId,
      @Nullable String contextId,
      String applicationId,
      String pageId,
      @Nullable String keyword,
      int limit);

  /** Aggregates authorized records by group field and optional numeric metric field. */
  @RemoteOperation(idempotent = true)
  Map<String, Object> aggregateRecords(
      String tenantId,
      String userId,
      @Nullable String contextId,
      String applicationId,
      String pageId,
      @Nullable String groupByFieldId,
      @Nullable String metricFieldId);

  /** Creates a draft or submitted form record under the caller's exact write policies. */
  @RemoteOperation(idempotent = false)
  Map<String, Object> submitRecord(
      String tenantId,
      String userId,
      @Nullable String contextId,
      String applicationId,
      String pageId,
      Map<String, Object> values,
      boolean asDraft);

  /** Reads a form draft summary for AI Form Architect design assistance. */
  @RemoteOperation(idempotent = true)
  Map<String, Object> getFormDesignerSummary(
      String tenantId,
      String userId,
      @Nullable String contextId,
      String applicationId,
      String formId);

  /** Lists published external form actions visible and executable by the caller in the tenant. */
  @RemoteOperation(idempotent = true)
  List<Map<String, Object>> listExternalActions(
      String tenantId,
      String userId,
      @Nullable String contextId,
      @Nullable String keyword,
      int limit);

  /** Invokes an authorized published external form action respecting user RBAC and tenant scope. */
  @RemoteOperation(idempotent = false)
  Map<String, Object> invokeExternalAction(
      String tenantId,
      String userId,
      @Nullable String contextId,
      String actionKey,
      Map<String, Object> payload);
}
