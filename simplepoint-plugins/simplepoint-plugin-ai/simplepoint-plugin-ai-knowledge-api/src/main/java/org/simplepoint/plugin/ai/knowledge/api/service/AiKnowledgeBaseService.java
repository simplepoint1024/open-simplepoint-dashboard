package org.simplepoint.plugin.ai.knowledge.api.service;

import org.simplepoint.api.base.BaseService;
import org.simplepoint.plugin.ai.knowledge.api.entity.AiKnowledgeBase;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.EmbeddingProbeRequest;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.EmbeddingProbeResult;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.RagEvalRequest;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.RagEvalResult;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeRetrievalRequest;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeRetrievalResult;

/**
 * Knowledge base configuration and retrieval service.
 */
public interface AiKnowledgeBaseService extends BaseService<AiKnowledgeBase, String> {

  /** Retrieves ranked chunks from one owned knowledge base. */
  AiKnowledgeRetrievalResult retrieve(String knowledgeBaseId, AiKnowledgeRetrievalRequest request);

  /** Executes a bounded batch RAG recall and MRR evaluation across retrieval modes. */
  RagEvalResult evaluate(String knowledgeBaseId, RagEvalRequest request);

  /** Probes an accessible embedding model to detect its live output dimensions and latency. */
  EmbeddingProbeResult probeEmbedding(EmbeddingProbeRequest request);
}
