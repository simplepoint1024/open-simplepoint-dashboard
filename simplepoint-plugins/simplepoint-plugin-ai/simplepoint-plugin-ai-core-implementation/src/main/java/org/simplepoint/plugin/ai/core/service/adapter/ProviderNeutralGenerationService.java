package org.simplepoint.plugin.ai.core.service.adapter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.plugin.ai.core.api.entity.AiModelDefinition;
import org.simplepoint.plugin.ai.core.api.entity.AiProviderDefinition;
import org.simplepoint.plugin.ai.core.api.exception.AiProviderRequestException;
import org.simplepoint.plugin.ai.core.api.model.AiInvocationOperation;
import org.simplepoint.plugin.ai.core.api.model.AiModelType;
import org.simplepoint.plugin.ai.core.api.model.AiProviderType;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.properties.AiProperties;
import org.simplepoint.plugin.ai.core.api.repository.AiModelDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.repository.AiProviderDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.service.AiGenerationService;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.ContentBlock;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.ContentType;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.EventType;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationEvent;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationRequest;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationResult;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.Message;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.ToolDefinition;
import org.simplepoint.plugin.ai.core.service.security.AiCredentialCipher;
import org.simplepoint.plugin.ai.core.service.support.AiModelCircuitBreaker;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Resolves accessible primary and fallback models and delegates generation to provider protocol
 * adapters with circuit-breaker protection.
 */
@Slf4j
@Service
public class ProviderNeutralGenerationService implements AiGenerationService {

  private final AiModelDefinitionRepository modelRepository;

  private final AiProviderDefinitionRepository providerRepository;

  private final AiCredentialCipher credentialCipher;

  private final AiScopeAccessPolicy scopeAccessPolicy;

  private final AiGenerationAdapterRegistry adapterRegistry;

  private final AiProperties properties;

  private final AiInvocationLedger invocationLedger;

  private final AiModelCircuitBreaker circuitBreaker;

  /** Creates the provider-neutral generation service with a default circuit breaker. */
  public ProviderNeutralGenerationService(
      final AiModelDefinitionRepository modelRepository,
      final AiProviderDefinitionRepository providerRepository,
      final AiCredentialCipher credentialCipher,
      final AiScopeAccessPolicy scopeAccessPolicy,
      final AiGenerationAdapterRegistry adapterRegistry,
      final AiProperties properties,
      final AiInvocationLedger invocationLedger
  ) {
    this(
        modelRepository,
        providerRepository,
        credentialCipher,
        scopeAccessPolicy,
        adapterRegistry,
        properties,
        invocationLedger,
        new AiModelCircuitBreaker());
  }

  /** Creates the provider-neutral generation service with circuit-breaker fallback routing. */
  @Autowired
  public ProviderNeutralGenerationService(
      final AiModelDefinitionRepository modelRepository,
      final AiProviderDefinitionRepository providerRepository,
      final AiCredentialCipher credentialCipher,
      final AiScopeAccessPolicy scopeAccessPolicy,
      final AiGenerationAdapterRegistry adapterRegistry,
      final AiProperties properties,
      final AiInvocationLedger invocationLedger,
      final AiModelCircuitBreaker circuitBreaker
  ) {
    this.modelRepository = modelRepository;
    this.providerRepository = providerRepository;
    this.credentialCipher = credentialCipher;
    this.scopeAccessPolicy = scopeAccessPolicy;
    this.adapterRegistry = adapterRegistry;
    this.properties = properties;
    this.invocationLedger = invocationLedger;
    this.circuitBreaker = circuitBreaker == null ? new AiModelCircuitBreaker() : circuitBreaker;
  }

  @Override
  public GenerationResult generate(final GenerationRequest request) {
    return executeGeneration(prepareCandidates(request, null, null));
  }

  @Override
  public GenerationResult generateForScope(
      final AiResourceScope invocationScope,
      final @Nullable String tenantId,
      final GenerationRequest request
  ) {
    if (invocationScope == null) {
      throw new IllegalArgumentException("AI 生成调用作用域不能为空");
    }
    String normalizedTenantId = notBlank(tenantId) ? tenantId.trim() : null;
    if (invocationScope == AiResourceScope.TENANT && normalizedTenantId == null) {
      throw new IllegalArgumentException("租户作用域 AI 生成调用缺少租户 ID");
    }
    if (invocationScope == AiResourceScope.SYSTEM && normalizedTenantId != null) {
      throw new IllegalArgumentException("系统作用域 AI 生成调用不能指定租户 ID");
    }
    return executeGeneration(prepareCandidates(request, invocationScope, normalizedTenantId));
  }

  private GenerationResult executeGeneration(final PreparedChain chain) {
    RuntimeException lastFailure = null;
    boolean skippedByCircuit = false;
    List<PreparedInvocation> candidates = chain.candidates();
    for (int index = 0; index < candidates.size(); index++) {
      PreparedInvocation candidate = candidates.get(index);
      AiModelDefinition model = candidate.invocation().model();
      if (!circuitBreaker.isCallPermitted(model)) {
        skippedByCircuit = true;
        log.warn(
            "Skipping AI model {} ({}) because circuit breaker is OPEN",
            model.getId(),
            model.getModelId());
        continue;
      }
      boolean fallbackUsed = !model.getId().equals(chain.requestedModelDefinitionId());
      var record = invocationLedger.start(
          candidate.actor(),
          candidate.invocation().invocationId(),
          candidate.invocation().provider(),
          model,
          AiInvocationOperation.GENERATION,
          false,
          fallbackUsed,
          chain.requestedModelDefinitionId());
      long started = System.nanoTime();
      try {
        GenerationResult result = candidate.adapter().generate(candidate.invocation());
        long latency = result.durationMillis() > 0
            ? result.durationMillis()
            : Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
        circuitBreaker.recordSuccess(model, latency);
        invocationLedger.success(record, result);
        return result;
      } catch (RuntimeException ex) {
        invocationLedger.failure(record, ex);
        boolean fallbackEligible = circuitBreaker.isFallbackEligible(ex);
        if (fallbackEligible) {
          circuitBreaker.recordFailure(model, ex);
          lastFailure = ex;
          if (index + 1 < candidates.size()) {
            log.warn(
                "AI model {} failed with retriable error ({}), attempting fallback",
                model.getId(),
                ex.getClass().getSimpleName());
            continue;
          }
        }
        throw ex;
      }
    }
    if (lastFailure != null) {
      throw lastFailure;
    }
    if (skippedByCircuit) {
      throw new AiProviderRequestException(503, "AI 模型熔断保护已开启且无可用降级模型");
    }
    throw new IllegalStateException("没有可用的 AI 生成模型候选");
  }

  @Override
  public GenerationStream prepareStream(final GenerationRequest request) {
    PreparedChain chain = prepareCandidates(request, null, null);
    AtomicBoolean consumed = new AtomicBoolean();
    AiStreamCancellation cancellation = new AiStreamCancellation();
    return new GenerationStream() {
      @Override
      public void consume(final Consumer<GenerationEvent> consumer) {
        if (!consumed.compareAndSet(false, true)) {
          throw new IllegalStateException("同一个 AI 流式调用只能消费一次");
        }
        cancellation.throwIfCancelled();
        consumeStream(chain, consumer, cancellation);
      }

      @Override
      public void cancel() {
        cancellation.cancel();
      }
    };
  }

  private void consumeStream(
      final PreparedChain chain,
      final Consumer<GenerationEvent> consumer,
      final AiStreamCancellation cancellation
  ) {
    if (consumer == null) {
      throw new IllegalArgumentException("流式事件消费者不能为空");
    }
    RuntimeException lastFailure = null;
    boolean skippedByCircuit = false;
    AtomicLong lastSequence = new AtomicLong();
    List<PreparedInvocation> candidates = chain.candidates();

    for (int index = 0; index < candidates.size(); index++) {
      PreparedInvocation candidate = candidates.get(index);
      AiModelDefinition model = candidate.invocation().model();
      if (!circuitBreaker.isCallPermitted(model)) {
        skippedByCircuit = true;
        log.warn(
            "Skipping streaming AI model {} ({}) because circuit breaker is OPEN",
            model.getId(),
            model.getModelId());
        continue;
      }
      boolean fallbackUsed = !model.getId().equals(chain.requestedModelDefinitionId());
      var record = invocationLedger.start(
          candidate.actor(),
          candidate.invocation().invocationId(),
          candidate.invocation().provider(),
          model,
          AiInvocationOperation.GENERATION,
          true,
          fallbackUsed,
          chain.requestedModelDefinitionId());
      AtomicBoolean emittedOutput = new AtomicBoolean();
      AtomicBoolean completed = new AtomicBoolean();
      long started = System.nanoTime();
      try {
        candidate.adapter().stream(candidate.invocation(), event -> {
          lastSequence.accumulateAndGet(event.sequence(), Math::max);
          if (event.type() != EventType.STARTED) {
            emittedOutput.set(true);
          }
          consumer.accept(event);
          if (event.type() == EventType.COMPLETED && event.result() != null) {
            completed.set(true);
            long latency = event.result().durationMillis() > 0
                ? event.result().durationMillis()
                : Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
            circuitBreaker.recordSuccess(model, latency);
            invocationLedger.success(record, event.result());
          }
        }, cancellation);
        if (!completed.get()) {
          throw new IllegalStateException("供应商流式响应未正常完成");
        }
        return;
      } catch (CancellationException ex) {
        invocationLedger.cancelled(record);
        throw ex;
      } catch (RuntimeException ex) {
        invocationLedger.failure(record, ex);
        boolean fallbackEligible = circuitBreaker.isFallbackEligible(ex);
        if (fallbackEligible) {
          circuitBreaker.recordFailure(model, ex);
        }
        if (fallbackEligible && !emittedOutput.get() && index + 1 < candidates.size()) {
          lastFailure = ex;
          log.warn(
              "Streaming AI model {} failed before output ({}), attempting fallback",
              model.getId(),
              ex.getClass().getSimpleName());
          continue;
        }
        consumer.accept(new GenerationEvent(
            candidate.invocation().invocationId(),
            lastSequence.incrementAndGet(),
            EventType.ERROR,
            null,
            null,
            null,
            null,
            null,
            null,
            "GENERATION_FAILED",
            safeMessage(ex)));
        throw ex;
      }
    }

    RuntimeException terminal = lastFailure != null
        ? lastFailure
        : (skippedByCircuit
            ? new AiProviderRequestException(503, "AI 模型熔断保护已开启且无可用降级模型")
            : new IllegalStateException("没有可用的 AI 生成模型候选"));
    consumer.accept(new GenerationEvent(
        chain.candidates().getFirst().invocation().invocationId(),
        lastSequence.incrementAndGet(),
        EventType.ERROR,
        null,
        null,
        null,
        null,
        null,
        null,
        "GENERATION_FAILED",
        safeMessage(terminal)));
    throw terminal;
  }

  private PreparedChain prepareCandidates(
      final GenerationRequest request,
      final @Nullable AiResourceScope invocationScope,
      final @Nullable String tenantId
  ) {
    validate(request);
    PreparedInvocation primary =
        prepareSingle(request.modelDefinitionId().trim(), request, invocationScope, tenantId, true);
    List<PreparedInvocation> candidates = new ArrayList<>();
    candidates.add(primary);

    Set<String> seenIds = new LinkedHashSet<>();
    seenIds.add(primary.invocation().model().getId());
    List<String> fallbackIds =
        AiModelCircuitBreaker.parseFallbackModelIds(
            primary.invocation().model().getFallbackModelIdsJson());
    for (String fallbackId : fallbackIds) {
      if (!seenIds.add(fallbackId)) {
        continue;
      }
      GenerationRequest fallbackRequest =
          new GenerationRequest(
              fallbackId,
              request.instructions(),
              request.messages(),
              request.maxOutputTokens(),
              request.temperature(),
              request.topP(),
              request.tools(),
              request.responseFormat(),
              request.thinkingEffort());
      try {
        PreparedInvocation fallback =
            prepareSingle(fallbackId, fallbackRequest, invocationScope, tenantId, false);
        if (fallback != null) {
          candidates.add(fallback);
        }
      } catch (RuntimeException ex) {
        log.debug("Skipping ineligible fallback model {}: {}", fallbackId, ex.getMessage());
      }
    }
    return new PreparedChain(primary.invocation().model().getId(), List.copyOf(candidates));
  }

  private @Nullable PreparedInvocation prepareSingle(
      final String modelDefinitionId,
      final GenerationRequest request,
      final @Nullable AiResourceScope invocationScope,
      final @Nullable String tenantId,
      final boolean required
  ) {
    Optional<AiModelDefinition> modelOpt = modelRepository.findActiveById(modelDefinitionId);
    if (modelOpt.isEmpty()) {
      if (required) {
        throw new IllegalArgumentException("AI 模型不存在");
      }
      return null;
    }
    AiModelDefinition model = modelOpt.get();
    boolean modelVisible = invocationScope == null
        ? scopeAccessPolicy.canUseResource(model.getScopeType(), model.getTenantId())
        : scopeAccessPolicy.canUseResourceFromScope(
            model.getScopeType(), model.getTenantId(), invocationScope, tenantId);
    if (!modelVisible) {
      if (required) {
        throw new IllegalArgumentException("AI 模型不存在或当前作用域不可用");
      }
      return null;
    }
    if ((model.getModelType() != AiModelType.LLM
        && model.getModelType() != AiModelType.MULTIMODAL)
        || !Boolean.TRUE.equals(model.getEnabled())
        || !Boolean.TRUE.equals(model.getAvailable())) {
      if (required) {
        throw new IllegalArgumentException("所选模型不是可用的生成模型");
      }
      return null;
    }
    Optional<AiProviderDefinition> providerOpt =
        providerRepository.findActiveById(model.getProviderId());
    if (providerOpt.isEmpty()) {
      if (required) {
        throw new IllegalArgumentException("AI 模型供应商不存在");
      }
      return null;
    }
    AiProviderDefinition provider = providerOpt.get();
    boolean providerVisible = invocationScope == null
        ? scopeAccessPolicy.canUseResource(provider.getScopeType(), provider.getTenantId())
        : scopeAccessPolicy.canUseResourceFromScope(
            provider.getScopeType(), provider.getTenantId(), invocationScope, tenantId);
    if (!providerVisible || !Boolean.TRUE.equals(provider.getEnabled())) {
      if (required) {
        throw new IllegalArgumentException("AI 模型供应商不可用");
      }
      return null;
    }
    if (provider.getProviderType() == AiProviderType.ANTHROPIC
        && request.temperature() != null && request.temperature() > 1.0D) {
      if (required) {
        throw new IllegalArgumentException("Anthropic temperature 必须在 0 到 1 之间");
      }
      return null;
    }
    String apiKey = credentialCipher.decrypt(provider.getCredentialCiphertext());
    if (!notBlank(apiKey) && provider.getProviderType() != AiProviderType.OPENAI_COMPATIBLE) {
      if (required) {
        throw new IllegalStateException("供应商未配置 API Key");
      }
      return null;
    }
    int timeout = ProviderHttpSupport.positive(properties.getRequestTimeoutSeconds(), 30);
    AiRuntimeInvocation invocation = new AiRuntimeInvocation(
        UUID.randomUUID().toString(), provider, model, request, apiKey, timeout);
    AiInvocationLedger.InvocationActor actor;
    if (invocationScope == null) {
      actor = invocationLedger.captureActor();
    } else {
      AuthorizationContext context = AuthorizationContextHolder.getContext();
      actor = new AiInvocationLedger.InvocationActor(
          invocationScope,
          tenantId,
          context == null ? null : context.getUserId(),
          context == null ? null : context.getContextId());
    }
    return new PreparedInvocation(
        adapterRegistry.require(provider),
        invocation,
        actor);
  }

  private void validate(final GenerationRequest request) {
    if (request == null || !notBlank(request.modelDefinitionId())) {
      throw new IllegalArgumentException("生成模型不能为空");
    }
    if (!notBlank(request.instructions())
        && (request.messages() == null || request.messages().isEmpty())) {
      throw new IllegalArgumentException("生成消息不能为空");
    }
    List<Message> messages = request.messages() == null ? List.of() : request.messages();
    int maxMessages = positive(properties.getGenerationMaxMessages(), 1000);
    if (messages.size() > maxMessages) {
      throw new IllegalArgumentException("单次生成最多支持 " + maxMessages + " 条消息");
    }
    List<ToolDefinition> tools = request.tools() == null ? List.of() : request.tools();
    int maxTools = positive(properties.getGenerationMaxTools(), 64);
    if (tools.size() > maxTools) {
      throw new IllegalArgumentException("单次生成最多支持 " + maxTools + " 个工具");
    }
    Set<String> toolNames = new HashSet<>();
    tools.forEach(tool -> {
      if (tool == null || !notBlank(tool.name()) || !notBlank(tool.inputSchemaJson())) {
        throw new IllegalArgumentException("工具名称和输入 Schema 不能为空");
      }
      if (!tool.name().matches("[A-Za-z0-9_-]{1,64}")) {
        throw new IllegalArgumentException("工具名称仅支持字母、数字、下划线和连字符，最长 64 个字符");
      }
      if (!toolNames.add(tool.name())) {
        throw new IllegalArgumentException("工具名称不能重复: " + tool.name());
      }
    });
    int maxCharacters = positive(properties.getGenerationMaxInputCharacters(), 1_000_000);
    long characters = length(request.instructions());
    int contentBlocks = 0;
    for (Message message : messages) {
      if (message == null || message.role() == null || message.content() == null) {
        throw new IllegalArgumentException("消息角色和内容不能为空");
      }
      for (ContentBlock block : message.content()) {
        if (block == null || block.type() == null) {
          throw new IllegalArgumentException("消息内容类型不能为空");
        }
        contentBlocks++;
        if ((block.type() == ContentType.TEXT || block.type() == ContentType.REFUSAL)
            && !notBlank(block.text())) {
          throw new IllegalArgumentException("文本消息内容不能为空");
        }
        if (block.type() == ContentType.IMAGE_URL
            && !notBlank(block.url())) {
          throw new IllegalArgumentException("图片 URL 不能为空");
        }
        if (block.type() == ContentType.TOOL_CALL
            && (!notBlank(block.toolCallId()) || !notBlank(block.toolName()))) {
          throw new IllegalArgumentException("工具调用 ID 和名称不能为空");
        }
        if (block.type() == ContentType.TOOL_RESULT
            && (!notBlank(block.toolCallId()) || block.text() == null)) {
          throw new IllegalArgumentException("工具结果必须包含调用 ID 和结果内容");
        }
        characters += length(block.text()) + length(block.url()) + length(block.argumentsJson());
      }
    }
    if (!notBlank(request.instructions()) && contentBlocks == 0) {
      throw new IllegalArgumentException("生成消息不能为空");
    }
    if (characters > maxCharacters) {
      throw new IllegalArgumentException("单次生成输入内容过长，最多 " + maxCharacters + " 字符");
    }
    if (request.maxOutputTokens() != null) {
      int maxOutput = positive(properties.getGenerationMaxOutputTokens(), 32_768);
      if (request.maxOutputTokens() <= 0 || request.maxOutputTokens() > maxOutput) {
        throw new IllegalArgumentException("输出 Token 数必须在 1 到 " + maxOutput + " 之间");
      }
    }
    validateProbability(request.temperature(), "temperature", 0, 2);
    validateProbability(request.topP(), "topP", 0, 1);
  }

  private static void validateProbability(
      final Double value,
      final String field,
      final double minimum,
      final double maximum
  ) {
    if (value != null && (!Double.isFinite(value) || value < minimum || value > maximum)) {
      throw new IllegalArgumentException(field + " 必须在 " + minimum + " 到 " + maximum + " 之间");
    }
  }

  private static int positive(final Integer value, final int fallback) {
    return value != null && value > 0 ? value : fallback;
  }

  private static int length(final String value) {
    return value == null ? 0 : value.length();
  }

  private static boolean notBlank(final String value) {
    return value != null && !value.isBlank();
  }

  private static String safeMessage(final RuntimeException ex) {
    return notBlank(ex.getMessage()) ? ex.getMessage() : "AI 生成失败";
  }

  private record PreparedChain(
      String requestedModelDefinitionId,
      List<PreparedInvocation> candidates
  ) {}

  private record PreparedInvocation(
      AiGenerationAdapter adapter,
      AiRuntimeInvocation invocation,
      AiInvocationLedger.InvocationActor actor
  ) {}
}
