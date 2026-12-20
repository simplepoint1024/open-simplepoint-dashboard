package org.simplepoint.plugin.ai.knowledge.api.vo;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import java.time.Instant;
import org.simplepoint.plugin.ai.knowledge.api.model.AiKnowledgeDocumentSourceType;
import org.simplepoint.plugin.ai.knowledge.api.model.AiKnowledgeDocumentStatus;
import org.simplepoint.plugin.ai.knowledge.api.model.AiKnowledgeErrorCodeSerializer;

/** Full read view of one knowledge document including extracted text content. */
public record AiKnowledgeDocumentDetail(
    String id,
    String knowledgeBaseId,
    String name,
    String fileName,
    String mimeType,
    Long fileSize,
    AiKnowledgeDocumentSourceType sourceType,
    AiKnowledgeDocumentStatus status,
    Integer chunkCount,
    Instant processedAt,
    @JsonSerialize(using = AiKnowledgeErrorCodeSerializer.class) String errorMessage,
    String metadataJson,
    String extractedText,
    Instant createdAt,
    Instant updatedAt
) {
}
