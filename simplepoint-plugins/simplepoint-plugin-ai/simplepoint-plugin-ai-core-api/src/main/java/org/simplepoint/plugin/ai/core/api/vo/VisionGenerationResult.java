package org.simplepoint.plugin.ai.core.api.vo;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Transportable completion result returned by {@code AiVisionPort.generateVision}.
 *
 * @param invocationId platform AI invocation ledger id
 * @param modelDefinitionId resolved model definition id
 * @param modelId resolved vendor model identifier
 * @param content extracted text response content
 * @param stopReason provider completion stop reason
 * @param inputTokens optional input token count
 * @param outputTokens optional output token count
 * @param totalTokens optional total token count
 * @param durationMillis elapsed generation latency in milliseconds
 * @param completedAt completion timestamp
 */
public record VisionGenerationResult(
    String invocationId,
    String modelDefinitionId,
    String modelId,
    String content,
    @Nullable String stopReason,
    @Nullable Integer inputTokens,
    @Nullable Integer outputTokens,
    @Nullable Integer totalTokens,
    long durationMillis,
    Instant completedAt
) {
}
