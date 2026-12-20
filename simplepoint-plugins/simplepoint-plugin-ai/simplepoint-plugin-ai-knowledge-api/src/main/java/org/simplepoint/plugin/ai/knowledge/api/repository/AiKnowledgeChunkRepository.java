package org.simplepoint.plugin.ai.knowledge.api.repository;

import java.util.List;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeChunkRecord;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeChunkView;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSearchHit;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSearchSpec;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * pgvector-backed chunk persistence and retrieval contract.
 */
public interface AiKnowledgeChunkRepository {

  /** Atomically replaces all chunks for a document. */
  void replaceDocumentChunks(String documentId, List<AiKnowledgeChunkRecord> chunks);

  /** Deletes all chunks for a document. */
  void deleteByDocumentId(String documentId);

  /** Deletes all chunks for a knowledge base. */
  void deleteByKnowledgeBaseId(String knowledgeBaseId);

  /** Counts chunks in a knowledge base. */
  long countByKnowledgeBaseId(String knowledgeBaseId);

  /** Pages indexed chunks belonging to one document ordered by chunk index. */
  Page<AiKnowledgeChunkView> findByDocumentId(String documentId, Pageable pageable);

  /** Searches and ranks chunks. */
  List<AiKnowledgeSearchHit> search(AiKnowledgeSearchSpec spec);
}
