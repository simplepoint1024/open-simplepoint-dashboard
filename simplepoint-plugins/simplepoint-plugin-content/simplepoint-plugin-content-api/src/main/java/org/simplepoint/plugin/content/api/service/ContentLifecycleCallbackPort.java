package org.simplepoint.plugin.content.api.service;

import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Cross-module callback contract invoked by the unified scheduler and workflow engine to drive
 * scheduled publishing, auto-expiry, unread acknowledgement reminders, and approval outcomes.
 */
@RemoteContract(name = "content.lifecycle-callback", version = "1")
public interface ContentLifecycleCallbackPort {

  /**
   * Executes a scheduled content lifecycle action ({@code PUBLISH}, {@code EXPIRE}, or
   * {@code REMIND_UNREAD}) idempotently for the target announcement, policy, or news item.
   */
  @RemoteOperation(idempotent = true)
  Map<String, Object> executeScheduledLifecycle(
      @Nullable String tenantId, String contentType, String contentId, String action);

  /**
   * Applies a terminal workflow approval decision ({@code APPROVED}, {@code REJECTED}, or
   * {@code CANCELLED}) to an announcement or policy awaiting approval.
   */
  @RemoteOperation(idempotent = true)
  Map<String, Object> onWorkflowDecision(
      @Nullable String tenantId,
      String contentType,
      String contentId,
      String processInstanceId,
      String decision,
      @Nullable String comment);
}
