package org.simplepoint.plugin.ai.knowledge.api.service;

import java.util.Collection;
import java.util.Map;
import org.simplepoint.plugin.ai.knowledge.api.entity.AiKnowledgeDocument;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeChunkView;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeDocumentDetail;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeTextDocumentRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

/** Knowledge document ingestion service. */
public interface AiKnowledgeDocumentService {

  /** Public ingestion limits from the same configuration used by server validation. */
  Map<String, Long> ingestionLimits();

  /** Read-only, permission-filtered table query contract for an accessible knowledge base. */
  Map<String, Object> querySchema(String knowledgeBaseId);

  /** Pages active documents inside an owned knowledge base. */
  Page<AiKnowledgeDocument> limit(
      String knowledgeBaseId, Map<String, String> attributes, Pageable pageable);

  /** Uploads and parses a document before enqueueing durable indexing. */
  AiKnowledgeDocument upload(String knowledgeBaseId, MultipartFile file, String metadataJson);

  /** Adds a plain-text document and enqueues durable indexing. */
  AiKnowledgeDocument addText(String knowledgeBaseId, AiKnowledgeTextDocumentRequest request);

  /** Reads full detail (including extracted text) of one owned document. */
  AiKnowledgeDocumentDetail detail(String knowledgeBaseId, String documentId);

  /** Pages indexed chunks for one owned document. */
  Page<AiKnowledgeChunkView> listChunks(
      String knowledgeBaseId, String documentId, Pageable pageable);

  /** Updates a text/markdown document's title/content and enqueues reindexing. */
  AiKnowledgeDocument updateText(
      String knowledgeBaseId, String documentId, AiKnowledgeTextDocumentRequest request);

  /** Enqueues a new index generation for a document. */
  AiKnowledgeDocument reindex(String knowledgeBaseId, String documentId);

  /** Enqueues reindexing for all failed documents in an enabled knowledge base. */
  Map<String, Object> reindexFailed(String knowledgeBaseId);

  /** Deletes documents and their chunks. */
  void remove(String knowledgeBaseId, Collection<String> documentIds);
}
