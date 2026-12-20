package org.simplepoint.plugin.dna.federation.api.service;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Cross-service AI tool contract exposing RBAC-governed DNA catalog discovery, federation views,
 * data assets, data quality rules, and strictly read-only SQL preview/explain to the AI module.
 */
@RemoteContract(name = "dna.ai-tools", version = "1")
public interface DnaAiToolPort {

  /** Lists authorized enabled federation catalogs. */
  @RemoteOperation(idempotent = true)
  List<Map<String, Object>> listCatalogs(
      @Nullable String tenantId, String userId, @Nullable String contextId, @Nullable String keyword);

  /** Lists authorized federation views and their SQL definitions. */
  @RemoteOperation(idempotent = true)
  List<Map<String, Object>> listViews(
      @Nullable String tenantId,
      String userId,
      @Nullable String contextId,
      @Nullable String keyword,
      int limit);

  /** Searches governed data assets and metadata descriptions. */
  @RemoteOperation(idempotent = true)
  List<Map<String, Object>> searchDataAssets(
      @Nullable String tenantId,
      String userId,
      @Nullable String contextId,
      @Nullable String keyword,
      int limit);

  /** Lists data quality rules and their latest execution status/diagnostics. */
  @RemoteOperation(idempotent = true)
  List<Map<String, Object>> listQualityRules(
      @Nullable String tenantId,
      String userId,
      @Nullable String contextId,
      @Nullable String keyword,
      int limit);

  /** Executes a strictly read-only SELECT/WITH/EXPLAIN SQL preview with bounded rows. */
  @RemoteOperation(idempotent = true)
  Map<String, Object> previewReadonlySql(
      @Nullable String tenantId,
      String userId,
      @Nullable String contextId,
      String catalogCode,
      String sql,
      @Nullable String defaultSchema,
      int maxRows);

  /** Creates a disabled data quality rule draft (write tool; HITL confirmed by default). */
  @RemoteOperation(idempotent = false)
  Map<String, Object> createQualityRuleDraft(
      @Nullable String tenantId,
      String userId,
      @Nullable String contextId,
      Map<String, Object> payload);
}
