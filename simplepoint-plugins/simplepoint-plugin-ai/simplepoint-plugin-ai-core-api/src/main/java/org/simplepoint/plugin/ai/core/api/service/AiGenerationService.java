package org.simplepoint.plugin.ai.core.api.service;

import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationEvent;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationRequest;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationResult;

/**
 * Provider-neutral text and tool generation contract exposed to AI feature modules.
 */
public interface AiGenerationService {

  /**
   * Performs a synchronous generation.
   *
   * @param request normalized request
   * @return normalized result
   */
  GenerationResult generate(GenerationRequest request);

  /**
   * Performs a synchronous generation under an explicit trusted scope (for cross-module RPC or
   * durable background work without an interactive HTTP request context).
   *
   * @param invocationScope scope that owns the invocation
   * @param tenantId tenant id when {@code invocationScope} is {@code TENANT}; null for {@code SYSTEM}
   * @param request normalized generation request
   * @return normalized generation result
   */
  default GenerationResult generateForScope(
      final AiResourceScope invocationScope,
      final @Nullable String tenantId,
      final GenerationRequest request
  ) {
    throw new UnsupportedOperationException("当前生成服务实现不支持显式作用域调用");
  }

  /**
   * Resolves access and credentials in the request thread, returning a prepared stream operation.
   *
   * @param request normalized request
   * @return prepared one-shot stream
   */
  GenerationStream prepareStream(GenerationRequest request);

  /** A prepared one-shot stream that no longer reads the request authorization context. */
  interface GenerationStream {

    /**
     * Consumes normalized stream events until completion or failure.
     *
     * @param consumer event consumer
     */
    void consume(Consumer<GenerationEvent> consumer);

    /** Cancels the provider request and closes any active response body. */
    void cancel();
  }
}
