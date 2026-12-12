package org.simplepoint.plugin.ai.knowledge.api.error;

/**
 * Bounded domain validation error for AI knowledge base operations.
 *
 * <p>Carries a stable public {@code errorCode} and localized {@code messageKey} so HTTP adapters
 * can give actionable guidance without ever exposing raw internal exception strings or submitted
 * values.
 */
public class AiKnowledgeValidationException extends IllegalArgumentException {

  private final String errorCode;

  private final String messageKey;

  private final boolean conflict;

  /** Creates a validation failure mapped to HTTP 400 or 409. */
  public AiKnowledgeValidationException(
      final String errorCode,
      final String messageKey,
      final boolean conflict,
      final String message) {
    super(message);
    this.errorCode = errorCode;
    this.messageKey = messageKey;
    this.conflict = conflict;
  }

  public String getErrorCode() {
    return errorCode;
  }

  public String getMessageKey() {
    return messageKey;
  }

  public boolean isConflict() {
    return conflict;
  }

  /** Vector or hybrid retrieval requires an embedding model selection. */
  public static AiKnowledgeValidationException embeddingModelRequired() {
    return new AiKnowledgeValidationException(
        "AI_KNOWLEDGE_EMBEDDING_MODEL_REQUIRED",
        "ai.knowledge.error.embeddingModelRequired",
        false,
        "向量或混合检索必须配置 Embedding 模型");
  }

  /** Selected embedding model is missing, disabled, unavailable, or outside scope. */
  public static AiKnowledgeValidationException embeddingModelUnavailable() {
    return new AiKnowledgeValidationException(
        "AI_KNOWLEDGE_EMBEDDING_MODEL_UNAVAILABLE",
        "ai.knowledge.error.embeddingModelUnavailable",
        false,
        "所选模型不是当前作用域可用的 Embedding 模型");
  }

  /** Knowledge base code already exists in the active scope. */
  public static AiKnowledgeValidationException duplicateCode() {
    return new AiKnowledgeValidationException(
        "AI_KNOWLEDGE_DUPLICATE_CODE",
        "ai.knowledge.error.duplicateCode",
        false,
        "当前作用域已存在相同的知识库编码");
  }

  /** Chunk overlap must be strictly smaller than chunk size. */
  public static AiKnowledgeValidationException chunkOverlapInvalid() {
    return new AiKnowledgeValidationException(
        "AI_KNOWLEDGE_CHUNK_OVERLAP_INVALID",
        "ai.knowledge.error.chunkOverlapInvalid",
        false,
        "分块重叠必须小于分块大小");
  }

  /** Vector and keyword weights cannot both be zero. */
  public static AiKnowledgeValidationException weightsInvalid() {
    return new AiKnowledgeValidationException(
        "AI_KNOWLEDGE_WEIGHTS_INVALID",
        "ai.knowledge.error.weightsInvalid",
        false,
        "向量权重和关键词权重不能同时为 0");
  }

  /** Embedding configuration cannot change while indexed documents still exist. */
  public static AiKnowledgeValidationException embeddingChangeBlocked() {
    return new AiKnowledgeValidationException(
        "AI_KNOWLEDGE_EMBEDDING_CHANGE_BLOCKED",
        "ai.knowledge.error.embeddingChangeBlocked",
        true,
        "知识库已有文档，修改 Embedding 配置前请先清空文档");
  }

  /** Output vector dimensions exceed configured pgvector storage limit. */
  public static AiKnowledgeValidationException embeddingDimensionsExceeded() {
    return new AiKnowledgeValidationException(
        "AI_KNOWLEDGE_EMBEDDING_DIMENSIONS_EXCEEDED",
        "ai.knowledge.error.embeddingDimensionsExceeded",
        false,
        "模型输出向量维度超过当前存储上限，请配置较小的输出维度");
  }

  /** Actual model dimensions do not match the configured knowledge base dimensions. */
  public static AiKnowledgeValidationException embeddingDimensionsMismatch() {
    return new AiKnowledgeValidationException(
        "AI_KNOWLEDGE_EMBEDDING_DIMENSIONS_MISMATCH",
        "ai.knowledge.error.embeddingDimensionsMismatch",
        true,
        "模型实际返回维度与知识库配置不一致");
  }

  /** Knowledge base does not exist in the current scope. */
  public static AiKnowledgeValidationException notFound() {
    return new AiKnowledgeValidationException(
        "AI_KNOWLEDGE_NOT_FOUND",
        "ai.knowledge.error.notFound",
        false,
        "知识库不存在");
  }

  /** Knowledge base is disabled and cannot serve retrieval requests. */
  public static AiKnowledgeValidationException disabled() {
    return new AiKnowledgeValidationException(
        "AI_KNOWLEDGE_DISABLED",
        "ai.knowledge.error.disabled",
        true,
        "知识库未启用");
  }
}
