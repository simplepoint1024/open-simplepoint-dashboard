package org.simplepoint.plugin.ai.knowledge.api.service;

import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.RemoveDocumentCommand;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchCommand;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchResult;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.UpsertDocumentCommand;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.UpsertDocumentResult;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Trusted cross-module RPC contract enabling domain modules (such as Enterprise Policies in {@code
 * content}) to synchronize authoritative text documents into managed {@code ai-knowledge} bases and
 * execute tenant-isolated RAG retrieval without database coupling.
 */
@RemoteContract(name = "ai.knowledge.sync", version = "1")
public interface AiKnowledgeSyncPort {

  /**
   * Ensures the target managed knowledge base exists inside the caller's scope and upserts the
   * document for durable chunking/indexing.
   */
  @RemoteOperation(idempotent = true)
  UpsertDocumentResult upsertExternalDocument(UpsertDocumentCommand command);

  /** Removes a previously synchronized external document and its indexed chunks. */
  @RemoteOperation(idempotent = true)
  void removeExternalDocument(RemoveDocumentCommand command);

  /** Retrieves ranked chunks from accessible knowledge bases inside the supplied scope. */
  @RemoteOperation(idempotent = true)
  ScopedSearchResult searchScoped(ScopedSearchCommand command);
}
