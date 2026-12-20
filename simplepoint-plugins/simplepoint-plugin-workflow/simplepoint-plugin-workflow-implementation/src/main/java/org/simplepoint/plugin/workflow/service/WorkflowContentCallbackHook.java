package org.simplepoint.plugin.workflow.service;

import java.util.Locale;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.content.api.service.ContentLifecycleCallbackPort;
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceEntity;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Post-commit completion hook bridging terminal Flowable process decisions back to Enterprise
 * Content Center via {@link ContentLifecycleCallbackPort} strictly outside database transactions.
 */
@Slf4j
@Component
public class WorkflowContentCallbackHook {

  private static final String ANNOUNCEMENT_PREFIX = "content:ANNOUNCEMENT:";
  private static final String POLICY_PREFIX = "content:POLICY:";
  private static final Executor VIRTUAL_EXECUTOR =
      task -> Thread.ofVirtual().name("workflow-content-callback").start(task);

  private final @Nullable ObjectProvider<ContentLifecycleCallbackPort> callbackProvider;
  private final @Nullable ContentLifecycleCallbackPort directCallback;
  private final Executor postCommitExecutor;

  /** Creates the completion hook backed by an optional Spring provider. */
  @Autowired
  public WorkflowContentCallbackHook(
      final ObjectProvider<ContentLifecycleCallbackPort> callbackProvider) {
    this.callbackProvider = callbackProvider;
    this.directCallback = null;
    this.postCommitExecutor = VIRTUAL_EXECUTOR;
  }

  /** Creates the completion hook backed by a direct callback reference (primarily for tests). */
  public WorkflowContentCallbackHook(final @Nullable ContentLifecycleCallbackPort directCallback) {
    this(directCallback, VIRTUAL_EXECUTOR);
  }

  /** Creates the completion hook with an explicit post-commit executor (primarily for tests). */
  public WorkflowContentCallbackHook(
      final @Nullable ContentLifecycleCallbackPort directCallback,
      final Executor postCommitExecutor) {
    this.callbackProvider = null;
    this.directCallback = directCallback;
    this.postCommitExecutor = postCommitExecutor == null ? VIRTUAL_EXECUTOR : postCommitExecutor;
  }

  /** Dispatches a terminal workflow decision for a content-triggered instance after commit. */
  public void notifyTerminal(final @Nullable WorkflowInstanceEntity instance) {
    if (instance == null) {
      return;
    }
    notifyTerminal(
        instance.getTenantId(),
        instance.getBusinessKey(),
        instance.getProcessInstanceId(),
        instance.getStatus(),
        instance.getCancelReason());
  }

  /** Dispatches a terminal workflow decision after transaction commit when matching a content key. */
  public void notifyTerminal(
      final @Nullable String tenantId,
      final @Nullable String businessKey,
      final @Nullable String processInstanceId,
      final @Nullable String workflowStatus,
      final @Nullable String comment) {
    ContentRef ref = parseContentBusinessKey(businessKey);
    String decision = mapDecision(workflowStatus);
    if (ref == null || decision == null || processInstanceId == null || processInstanceId.isBlank()) {
      return;
    }
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCompletion(final int status) {
              if (status == TransactionSynchronization.STATUS_COMMITTED) {
                // Execute on a clean virtual thread so the committing thread immediately unbinds
                // its DB connection and the callback runs with zero active transaction context.
                postCommitExecutor.execute(
                    () ->
                        dispatch(
                            tenantId,
                            ref.contentType(),
                            ref.contentId(),
                            processInstanceId,
                            decision,
                            comment));
              }
            }
          });
    } else {
      dispatch(tenantId, ref.contentType(), ref.contentId(), processInstanceId, decision, comment);
    }
  }

  private void dispatch(
      final @Nullable String tenantId,
      final String contentType,
      final String contentId,
      final String processInstanceId,
      final String decision,
      final @Nullable String comment) {
    ContentLifecycleCallbackPort port = resolveCallback();
    if (port == null) {
      return;
    }
    try {
      port.onWorkflowDecision(
          tenantId, contentType, contentId, processInstanceId, decision, comment);
    } catch (RuntimeException ex) {
      log.warn(
          "Failed to notify content lifecycle callback for {}:{} (instance={}, decision={}): {}",
          contentType,
          contentId,
          processInstanceId,
          decision,
          ex.getMessage());
    }
  }

  private @Nullable ContentLifecycleCallbackPort resolveCallback() {
    if (directCallback != null) {
      return directCallback;
    }
    return callbackProvider == null ? null : callbackProvider.getIfAvailable();
  }

  static @Nullable ContentRef parseContentBusinessKey(final @Nullable String businessKey) {
    if (businessKey == null || businessKey.isBlank()) {
      return null;
    }
    String trimmed = businessKey.trim();
    if (trimmed.startsWith(ANNOUNCEMENT_PREFIX)) {
      String id = trimmed.substring(ANNOUNCEMENT_PREFIX.length()).trim();
      return id.isEmpty() ? null : new ContentRef("ANNOUNCEMENT", id);
    }
    if (trimmed.startsWith(POLICY_PREFIX)) {
      String id = trimmed.substring(POLICY_PREFIX.length()).trim();
      return id.isEmpty() ? null : new ContentRef("POLICY", id);
    }
    return null;
  }

  static @Nullable String mapDecision(final @Nullable String workflowStatus) {
    if (workflowStatus == null || workflowStatus.isBlank()) {
      return null;
    }
    return switch (workflowStatus.trim().toUpperCase(Locale.ROOT)) {
      case "COMPLETED", "APPROVED" -> "APPROVED";
      case "REJECTED" -> "REJECTED";
      case "CANCELED", "CANCELLED", "WITHDRAWN" -> "CANCELLED";
      default -> null;
    };
  }

  record ContentRef(String contentType, String contentId) {}
}
