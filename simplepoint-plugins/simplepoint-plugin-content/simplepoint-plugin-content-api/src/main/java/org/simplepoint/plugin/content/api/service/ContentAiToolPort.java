package org.simplepoint.plugin.content.api.service;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Cross-module AI tool contract allowing the Global AI Assistant & Agents to search authorized
 * announcements, effective company policies, and news under the active caller's tenant boundary.
 */
@RemoteContract(name = "content.ai-tools", version = "1")
public interface ContentAiToolPort {

  /** Searches published announcements visible to the current user inside the target tenant/scope. */
  @RemoteOperation(idempotent = true)
  List<Map<String, Object>> searchAnnouncements(
      @Nullable String tenantId, @Nullable String userId, @Nullable String keyword, int limit);

  /** Searches effective policies visible to the current user, returning document number, version, and clause snippets. */
  @RemoteOperation(idempotent = true)
  List<Map<String, Object>> searchEffectivePolicies(
      @Nullable String tenantId,
      @Nullable String userId,
      @Nullable String keyword,
      @Nullable String category,
      int limit);

  /** Lists published news articles visible to the current user. */
  @RemoteOperation(idempotent = true)
  List<Map<String, Object>> searchNews(
      @Nullable String tenantId, @Nullable String keyword, @Nullable String channel, int limit);
}
