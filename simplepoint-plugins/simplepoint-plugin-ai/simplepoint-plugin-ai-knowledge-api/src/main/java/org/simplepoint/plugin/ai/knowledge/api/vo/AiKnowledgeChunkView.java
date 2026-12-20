package org.simplepoint.plugin.ai.knowledge.api.vo;

/** Read-only chunk slice returned for document chunk inspection. */
public record AiKnowledgeChunkView(
    String id,
    String documentId,
    int chunkIndex,
    String content,
    int characterCount,
    Integer embeddingDimensions,
    String metadataJson
) {
}
