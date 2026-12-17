package org.simplepoint.plugin.ai.core.api.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.jspecify.annotations.Nullable;

/**
 * Transportable command requesting a single vision generation against a tenant-authorized model.
 *
 * @param tenantId calling tenant id (nullable for platform/system-only model access)
 * @param modelDefinitionId optional explicit model definition id; auto-selected when blank
 * @param systemPrompt optional system instructions
 * @param userPrompt user extraction prompt
 * @param imageDataUrl image data URL ({@code data:<mime>;base64,<data>}) or remote HTTPS image URL
 * @param imageMimeType optional explicit image MIME type (for example {@code image/png})
 * @param maxOutputTokens optional output token limit
 * @param temperature optional sampling temperature
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record VisionGenerationCommand(
    @Nullable String tenantId,
    @Nullable String modelDefinitionId,
    @Nullable String systemPrompt,
    String userPrompt,
    String imageDataUrl,
    @Nullable String imageMimeType,
    @Nullable Integer maxOutputTokens,
    @Nullable Double temperature
) {
}
