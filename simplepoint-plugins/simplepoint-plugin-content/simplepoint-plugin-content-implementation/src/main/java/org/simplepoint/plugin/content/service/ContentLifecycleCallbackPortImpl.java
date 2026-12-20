package org.simplepoint.plugin.content.service;

import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.content.api.ContentErrorCode;
import org.simplepoint.plugin.content.api.ContentException;
import org.simplepoint.plugin.content.api.service.ContentLifecycleCallbackPort;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.stereotype.Service;

/**
 * Trusted RPC callback provider implementing {@link ContentLifecycleCallbackPort} for unified
 * scheduler lifecycle jobs and Flowable approval completion hooks.
 */
@Service
@RemoteProvider
public class ContentLifecycleCallbackPortImpl implements ContentLifecycleCallbackPort {

  private final ContentAnnouncementServiceImpl announcementService;
  private final ContentPolicyServiceImpl policyService;
  private final ContentNewsServiceImpl newsService;

  /** Creates the lifecycle callback router backed by the content domain services. */
  public ContentLifecycleCallbackPortImpl(
      final ContentAnnouncementServiceImpl announcementService,
      final ContentPolicyServiceImpl policyService,
      final ContentNewsServiceImpl newsService) {
    this.announcementService = announcementService;
    this.policyService = policyService;
    this.newsService = newsService;
  }

  @Override
  public Map<String, Object> executeScheduledLifecycle(
      final @Nullable String tenantId,
      final String contentType,
      final String contentId,
      final String action) {
    String type = requireType(contentType);
    String id = ContentSupport.requireText(contentId, "内容 ID", 64);
    String normalizedAction = ContentSupport.requireText(action, "调度动作", 32);
    return switch (type) {
      case "ANNOUNCEMENT" ->
          announcementService.executeScheduledAction(tenantId, id, normalizedAction);
      case "POLICY" -> policyService.executeScheduledAction(tenantId, id, normalizedAction);
      case "NEWS" -> newsService.executeScheduledAction(tenantId, id, normalizedAction);
      default ->
          throw new ContentException(
              ContentErrorCode.CONTENT_INVALID_REQUEST, "不支持的内容类型: " + contentType);
    };
  }

  @Override
  public Map<String, Object> onWorkflowDecision(
      final @Nullable String tenantId,
      final String contentType,
      final String contentId,
      final String processInstanceId,
      final String decision,
      final @Nullable String comment) {
    String type = requireType(contentType);
    String id = ContentSupport.requireText(contentId, "内容 ID", 64);
    String normalizedDecision = ContentSupport.requireText(decision, "审批决策", 32);
    return switch (type) {
      case "ANNOUNCEMENT" ->
          announcementService.applyWorkflowDecision(
              tenantId, id, processInstanceId, normalizedDecision, comment);
      case "POLICY" ->
          policyService.applyWorkflowDecision(
              tenantId, id, processInstanceId, normalizedDecision, comment);
      default ->
          throw new ContentException(
              ContentErrorCode.CONTENT_INVALID_REQUEST, "不支持的审批内容类型: " + contentType);
    };
  }

  private static String requireType(final @Nullable String contentType) {
    String clean = ContentSupport.requireText(contentType, "内容类型", 32);
    return clean.toUpperCase(Locale.ROOT);
  }
}
