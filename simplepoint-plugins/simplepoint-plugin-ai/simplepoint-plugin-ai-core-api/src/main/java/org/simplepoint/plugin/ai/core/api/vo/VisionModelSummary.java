package org.simplepoint.plugin.ai.core.api.vo;

import org.jspecify.annotations.Nullable;

/**
 * Transportable summary of an enabled, available AI model suitable for vision or multimodal tasks.
 *
 * @param modelDefinitionId logical model definition identifier
 * @param modelId remote vendor model identifier
 * @param displayName human-readable model display name
 * @param providerId owning provider definition identifier
 * @param providerName owning provider display name
 * @param modelType normalized model type name ({@code MULTIMODAL} or {@code LLM})
 * @param scopeType ownership scope name ({@code SYSTEM} or {@code TENANT})
 * @param multimodal whether the model is explicitly classified as multimodal
 */
public record VisionModelSummary(
    String modelDefinitionId,
    String modelId,
    String displayName,
    String providerId,
    @Nullable String providerName,
    String modelType,
    String scopeType,
    boolean multimodal
) {
}
