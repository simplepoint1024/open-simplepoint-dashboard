package org.simplepoint.plugin.ai.knowledge.api.vo;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Transport-neutral commands and views for cross-module knowledge synchronization (such as
 * enterprise policies synced into tenant/platform knowledge bases) and scoped retrieval.
 */
public final class AiKnowledgeSyncModels {

  private AiKnowledgeSyncModels() {}

  /**
   * Upserts a plain-text/Markdown source document into a managed knowledge base owned by the target
   * tenant (or shared system scope when {@code tenantId} is null/blank).
   */
  public record UpsertDocumentCommand(
      @Nullable String tenantId,
      String knowledgeBaseCode,
      String knowledgeBaseName,
      String knowledgeBaseDescription,
      @Nullable String previousDocumentId,
      String documentName,
      String content,
      @Nullable String metadataJson) {}

  /** Result of upserting an external document into a managed knowledge base. */
  public record UpsertDocumentResult(
      String knowledgeBaseId, String documentId, String status) {}

  /** Removes a previously synced external document and all of its chunks/jobs. */
  public record RemoveDocumentCommand(
      @Nullable String tenantId,
      String knowledgeBaseId,
      String documentId) {}

  /** Scoped search command across one or more knowledge bases (or by managed code). */
  public record ScopedSearchCommand(
      @Nullable String tenantId,
      @Nullable List<String> knowledgeBaseIds,
      @Nullable String knowledgeBaseCode,
      String query,
      @Nullable Integer topK) {}

  /** One grounded retrieval snippet returned across module boundaries. */
  public record ScopedSearchHit(
      String knowledgeBaseId,
      String knowledgeBaseName,
      String documentId,
      String documentName,
      int chunkIndex,
      String content,
      double score,
      @Nullable String metadataJson) {}

  /** Aggregated grounded search response across one or more knowledge bases. */
  public record ScopedSearchResult(String query, List<ScopedSearchHit> hits) {}
}
