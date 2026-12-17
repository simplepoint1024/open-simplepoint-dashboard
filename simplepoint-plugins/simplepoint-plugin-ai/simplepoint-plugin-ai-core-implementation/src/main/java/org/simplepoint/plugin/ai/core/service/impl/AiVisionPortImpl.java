package org.simplepoint.plugin.ai.core.service.impl;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.ai.core.api.entity.AiModelDefinition;
import org.simplepoint.plugin.ai.core.api.entity.AiProviderDefinition;
import org.simplepoint.plugin.ai.core.api.model.AiModelType;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.repository.AiModelDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.repository.AiProviderDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.service.AiGenerationService;
import org.simplepoint.plugin.ai.core.api.service.AiVisionPort;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.ContentBlock;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.ContentType;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationRequest;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationResult;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.Message;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.MessageRole;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.TokenUsage;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationCommand;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationResult;
import org.simplepoint.plugin.ai.core.api.vo.VisionModelSummary;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.stereotype.Service;

/**
 * Trusted internal RPC provider implementing tenant-isolated vision model discovery and
 * synchronous multimodal generation backed by {@link AiGenerationService}.
 */
@Service
@RemoteProvider
public class AiVisionPortImpl implements AiVisionPort {

  private static final int DEFAULT_MAX_OUTPUT_TOKENS = 2048;

  private static final double DEFAULT_TEMPERATURE = 0.0D;

  private static final Comparator<VisionModelSummary> VISION_MODEL_ORDER =
      Comparator.comparing((VisionModelSummary m) -> !m.multimodal())
          .thenComparing(m -> !AiResourceScope.TENANT.name().equals(m.scopeType()))
          .thenComparing(m -> safe(m.displayName()), String.CASE_INSENSITIVE_ORDER)
          .thenComparing(m -> safe(m.modelId()), String.CASE_INSENSITIVE_ORDER)
          .thenComparing(m -> safe(m.modelDefinitionId()));

  private final AiModelDefinitionRepository modelRepository;

  private final AiProviderDefinitionRepository providerRepository;

  private final AiScopeAccessPolicy scopeAccessPolicy;

  private final AiGenerationService generationService;

  /** Creates the vision remote contract implementation. */
  public AiVisionPortImpl(
      final AiModelDefinitionRepository modelRepository,
      final AiProviderDefinitionRepository providerRepository,
      final AiScopeAccessPolicy scopeAccessPolicy,
      final AiGenerationService generationService
  ) {
    this.modelRepository = modelRepository;
    this.providerRepository = providerRepository;
    this.scopeAccessPolicy = scopeAccessPolicy;
    this.generationService = generationService;
  }

  @Override
  public List<VisionModelSummary> listVisionModels(final @Nullable String tenantId) {
    String normalizedTenantId = trimToNull(tenantId);
    AiResourceScope invocationScope =
        normalizedTenantId == null ? AiResourceScope.SYSTEM : AiResourceScope.TENANT;
    List<AiModelDefinition> candidates =
        normalizedTenantId == null
            ? modelRepository.findAllAvailableSystemModels()
            : modelRepository.findAllAvailableForTenant(normalizedTenantId);
    if (candidates == null || candidates.isEmpty()) {
      return List.of();
    }

    Map<String, Optional<AiProviderDefinition>> providerCache = new HashMap<>();
    List<VisionModelSummary> result = new ArrayList<>();
    for (AiModelDefinition model : candidates) {
      if (!isEligibleVisionModel(model, invocationScope, normalizedTenantId)) {
        continue;
      }
      Optional<AiProviderDefinition> providerOpt =
          resolveAuthorizedProvider(
              model.getProviderId(), invocationScope, normalizedTenantId, providerCache);
      if (providerOpt.isEmpty()) {
        continue;
      }
      AiProviderDefinition provider = providerOpt.get();
      AiResourceScope effectiveScope = AiScopeAccessPolicy.effectiveScope(model.getScopeType());
      String displayName =
          notBlank(model.getDisplayName()) ? model.getDisplayName().trim() : model.getModelId();
      result.add(
          new VisionModelSummary(
              model.getId(),
              model.getModelId(),
              displayName,
              model.getProviderId(),
              provider.getName(),
              model.getModelType().name(),
              effectiveScope.name(),
              model.getModelType() == AiModelType.MULTIMODAL));
    }
    result.sort(VISION_MODEL_ORDER);
    return List.copyOf(result);
  }

  @Override
  public VisionGenerationResult generateVision(final VisionGenerationCommand command) {
    if (command == null) {
      throw new IllegalArgumentException("视觉识别请求不能为空");
    }
    String userPrompt = trimToNull(command.userPrompt());
    if (userPrompt == null) {
      throw new IllegalArgumentException("视觉识别提示词不能为空");
    }
    String imageDataUrl = trimToNull(command.imageDataUrl());
    if (imageDataUrl == null) {
      throw new IllegalArgumentException("视觉识别图片数据不能为空");
    }

    String normalizedTenantId = trimToNull(command.tenantId());
    AiResourceScope invocationScope =
        normalizedTenantId == null ? AiResourceScope.SYSTEM : AiResourceScope.TENANT;
    String resolvedModelDefId =
        resolveModelDefinitionId(command.modelDefinitionId(), invocationScope, normalizedTenantId);

    List<ContentBlock> userContent =
        List.of(
            new ContentBlock(ContentType.TEXT, userPrompt, null, null, null, null, null),
            new ContentBlock(
                ContentType.IMAGE_URL,
                null,
                imageDataUrl,
                trimToNull(command.imageMimeType()),
                null,
                null,
                null));
    int maxTokens =
        command.maxOutputTokens() != null && command.maxOutputTokens() > 0
            ? command.maxOutputTokens()
            : DEFAULT_MAX_OUTPUT_TOKENS;
    double temperature =
        command.temperature() != null ? command.temperature() : DEFAULT_TEMPERATURE;

    GenerationRequest request =
        new GenerationRequest(
            resolvedModelDefId,
            trimToNull(command.systemPrompt()),
            List.of(new Message(MessageRole.USER, userContent)),
            maxTokens,
            temperature,
            null,
            List.of(),
            null);

    GenerationResult raw =
        generationService.generateForScope(invocationScope, normalizedTenantId, request);
    String content = extractTextContent(raw);
    TokenUsage usage = raw.usage();
    return new VisionGenerationResult(
        raw.invocationId(),
        raw.modelDefinitionId(),
        raw.modelId(),
        content,
        raw.stopReason(),
        usage == null ? null : usage.inputTokens(),
        usage == null ? null : usage.outputTokens(),
        usage == null ? null : usage.totalTokens(),
        raw.durationMillis(),
        raw.completedAt() == null ? Instant.now() : raw.completedAt());
  }

  private String resolveModelDefinitionId(
      final @Nullable String requestedModelDefId,
      final AiResourceScope invocationScope,
      final @Nullable String normalizedTenantId
  ) {
    String explicitId = trimToNull(requestedModelDefId);
    if (explicitId != null) {
      Optional<AiModelDefinition> byId = modelRepository.findActiveById(explicitId);
      if (byId.isPresent()) {
        AiModelDefinition model = byId.get();
        if (!scopeAccessPolicy.canUseResourceFromScope(
            model.getScopeType(), model.getTenantId(), invocationScope, normalizedTenantId)) {
          throw new IllegalArgumentException("AI 视觉模型不存在或当前租户无权访问");
        }
        if (!isVisionCandidateType(model.getModelType())
            || !Boolean.TRUE.equals(model.getEnabled())
            || !Boolean.TRUE.equals(model.getAvailable())) {
          throw new IllegalArgumentException("所选 AI 模型当前不可用于视觉识别");
        }
        AiProviderDefinition provider =
            providerRepository
                .findActiveById(model.getProviderId())
                .orElseThrow(() -> new IllegalArgumentException("AI 视觉模型所属供应商不存在"));
        if (!Boolean.TRUE.equals(provider.getEnabled())
            || !scopeAccessPolicy.canUseResourceFromScope(
                provider.getScopeType(),
                provider.getTenantId(),
                invocationScope,
                normalizedTenantId)) {
          throw new IllegalArgumentException("AI 视觉模型所属供应商当前不可用");
        }
        return model.getId();
      }
      // Align with AiVisionOcrProvider.testConnection: also allow selecting by remote modelId
      // strictly within the caller's authorized vision model catalog.
      List<VisionModelSummary> authorizedModels = listVisionModels(normalizedTenantId);
      Optional<VisionModelSummary> matchedByModelId =
          authorizedModels.stream()
              .filter(m -> explicitId.equals(m.modelId()))
              .findFirst();
      if (matchedByModelId.isPresent()) {
        return matchedByModelId.get().modelDefinitionId();
      }
      throw new IllegalArgumentException("指定的 AI 视觉模型不存在或当前租户无权访问");
    }

    List<VisionModelSummary> models = listVisionModels(normalizedTenantId);
    if (models.isEmpty()) {
      throw new IllegalStateException("当前租户与平台均未配置可用的视觉或多模态 AI 模型");
    }
    return models.getFirst().modelDefinitionId();
  }

  private boolean isEligibleVisionModel(
      final @Nullable AiModelDefinition model,
      final AiResourceScope invocationScope,
      final @Nullable String normalizedTenantId
  ) {
    if (model == null
        || model.getId() == null
        || model.getProviderId() == null
        || !Boolean.TRUE.equals(model.getEnabled())
        || !Boolean.TRUE.equals(model.getAvailable())
        || !isVisionCandidateType(model.getModelType())) {
      return false;
    }
    return scopeAccessPolicy.canUseResourceFromScope(
        model.getScopeType(), model.getTenantId(), invocationScope, normalizedTenantId);
  }

  private Optional<AiProviderDefinition> resolveAuthorizedProvider(
      final String providerId,
      final AiResourceScope invocationScope,
      final @Nullable String normalizedTenantId,
      final Map<String, Optional<AiProviderDefinition>> cache
  ) {
    return cache.computeIfAbsent(
        providerId,
        id ->
            providerRepository
                .findActiveById(id)
                .filter(p -> Boolean.TRUE.equals(p.getEnabled()))
                .filter(
                    p ->
                        scopeAccessPolicy.canUseResourceFromScope(
                            p.getScopeType(),
                            p.getTenantId(),
                            invocationScope,
                            normalizedTenantId)));
  }

  private static boolean isVisionCandidateType(final @Nullable AiModelType type) {
    return type == AiModelType.MULTIMODAL || type == AiModelType.LLM;
  }

  private static String extractTextContent(final GenerationResult result) {
    if (result == null || result.output() == null || result.output().isEmpty()) {
      return "";
    }
    return result.output().stream()
        .filter(block -> block != null && block.type() == ContentType.TEXT && block.text() != null)
        .map(ContentBlock::text)
        .collect(Collectors.joining("\n"))
        .trim();
  }

  private static @Nullable String trimToNull(final @Nullable String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static boolean notBlank(final @Nullable String value) {
    return value != null && !value.isBlank();
  }

  private static String safe(final @Nullable String value) {
    return value == null ? "" : value;
  }
}
