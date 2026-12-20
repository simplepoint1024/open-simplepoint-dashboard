package org.simplepoint.plugin.ai.knowledge.api.vo;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.ai.knowledge.api.model.AiKnowledgeRetrievalMode;

/** Contracts for RAG batch recall/MRR evaluation and embedding model dimension probing. */
public final class AiKnowledgeEvalModels {

  private AiKnowledgeEvalModels() {}

  /** One labeled evaluation case specifying a query and expected document IDs or keywords. */
  public record RagEvalCase(
      String query,
      @Nullable List<String> expectedDocumentIds,
      @Nullable List<String> expectedKeywords,
      @Nullable Integer topK) {}

  /** Batch RAG evaluation request supporting up to 25 cases across retrieval modes. */
  public record RagEvalRequest(
      List<RagEvalCase> cases,
      @Nullable List<AiKnowledgeRetrievalMode> modes,
      @Nullable Integer defaultTopK,
      @Nullable Double scoreThreshold) {}

  /** Per-case evaluation outcome including hit rank, reciprocal rank, and latency. */
  public record RagEvalCaseResult(
      int caseIndex,
      String query,
      int topK,
      boolean passed,
      int firstHitRank,
      double reciprocalRank,
      long latencyMs,
      int retrievedCount,
      List<String> matchedDocumentIds,
      List<String> matchedKeywords,
      @Nullable String errorMessage) {}

  /** Aggregated Recall@K, MRR, and latency metrics for one retrieval mode. */
  public record RagEvalModeSummary(
      AiKnowledgeRetrievalMode mode,
      double recallAtK,
      double mrr,
      double avgLatencyMs,
      int passedCount,
      int totalCount,
      List<RagEvalCaseResult> cases) {}

  /** Complete batch evaluation result across all requested retrieval modes. */
  public record RagEvalResult(
      String knowledgeBaseId,
      String knowledgeBaseName,
      int totalCases,
      List<RagEvalModeSummary> modes) {}

  /** Request payload for probing an embedding model's live vector dimensionality and latency. */
  public record EmbeddingProbeRequest(String embeddingModelId) {}

  /** Live embedding dimension probe outcome. */
  public record EmbeddingProbeResult(
      String modelId,
      @Nullable Integer dimensions,
      long latencyMs,
      String status,
      @Nullable String errorMessage) {}
}
