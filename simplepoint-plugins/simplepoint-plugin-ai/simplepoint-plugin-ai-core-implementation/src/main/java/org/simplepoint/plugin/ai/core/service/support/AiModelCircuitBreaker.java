package org.simplepoint.plugin.ai.core.service.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.ai.core.api.entity.AiModelDefinition;
import org.simplepoint.plugin.ai.core.api.exception.AiProviderRequestException;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.ModelCircuitHealthView;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.ModelCircuitState;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * Per-model latency and failure circuit breaker supporting multi-provider fallback routing.
 *
 * <p>Tracks consecutive retriable failures, open-until deadline, slow-call counts, and health
 * telemetry in memory with half-open probe recovery.
 */
@Component
public class AiModelCircuitBreaker {

  public static final int DEFAULT_ERROR_THRESHOLD = 3;
  public static final int DEFAULT_OPEN_SECONDS = 60;
  public static final int DEFAULT_LATENCY_THRESHOLD_MS = 15_000;

  private static final int MIN_ERROR_THRESHOLD = 1;
  private static final int MAX_ERROR_THRESHOLD = 100;
  private static final int MIN_OPEN_SECONDS = 5;
  private static final int MAX_OPEN_SECONDS = 3600;
  private static final int MIN_LATENCY_THRESHOLD_MS = 100;
  private static final int MAX_LATENCY_THRESHOLD_MS = 300_000;
  private static final int MAX_FALLBACK_MODELS = 10;

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};

  private final Clock clock;
  private final Map<String, CircuitState> states = new ConcurrentHashMap<>();

  /** Creates a circuit breaker backed by the system UTC clock. */
  @Autowired
  public AiModelCircuitBreaker() {
    this(Clock.systemUTC());
  }

  /** Creates a circuit breaker with an explicit clock for deterministic testing. */
  public AiModelCircuitBreaker(final Clock clock) {
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  /** Returns whether a call to the model is currently permitted (CLOSED or HALF_OPEN probe). */
  public boolean isCallPermitted(final AiModelDefinition model) {
    if (model == null || model.getId() == null) {
      return true;
    }
    CircuitState state = states.get(model.getId());
    if (state == null) {
      return true;
    }
    Instant now = clock.instant();
    synchronized (state) {
      if (state.state == ModelCircuitState.OPEN) {
        if (state.openUntil != null && now.isBefore(state.openUntil)) {
          return false;
        }
        state.state = ModelCircuitState.HALF_OPEN;
        state.openUntil = null;
        return true;
      }
      return true;
    }
  }

  /** Records a successful invocation, resetting consecutive failures and tracking slow calls. */
  public void recordSuccess(final AiModelDefinition model, final long durationMillis) {
    if (model == null || model.getId() == null) {
      return;
    }
    CircuitState state = states.computeIfAbsent(model.getId(), ignored -> new CircuitState());
    long clampedDuration = Math.max(0L, durationMillis);
    int latencyThreshold = effectiveLatencyThresholdMs(model);
    synchronized (state) {
      state.state = ModelCircuitState.CLOSED;
      state.consecutiveFailures = 0;
      state.openUntil = null;
      state.totalSuccesses++;
      state.lastLatencyMs = clampedDuration;
      if (clampedDuration > latencyThreshold) {
        state.slowCallCount++;
      }
    }
  }

  /** Records a retriable failure and trips the circuit to OPEN once the threshold is reached. */
  public void recordFailure(final AiModelDefinition model, final @Nullable RuntimeException error) {
    if (model == null || model.getId() == null) {
      return;
    }
    CircuitState state = states.computeIfAbsent(model.getId(), ignored -> new CircuitState());
    int errorThreshold = effectiveErrorThreshold(model);
    int openSeconds = effectiveOpenSeconds(model);
    Instant now = clock.instant();
    synchronized (state) {
      state.consecutiveFailures++;
      state.totalFailures++;
      state.lastFailureAt = now;
      state.lastErrorSummary = summarizeError(error);
      if (state.state == ModelCircuitState.HALF_OPEN
          || state.consecutiveFailures >= errorThreshold) {
        state.state = ModelCircuitState.OPEN;
        state.openUntil = now.plusSeconds(openSeconds);
      }
    }
  }

  /** Resets the circuit state for one model definition back to CLOSED. */
  public void reset(final String modelDefinitionId) {
    if (modelDefinitionId == null || modelDefinitionId.isBlank()) {
      return;
    }
    CircuitState state = states.get(modelDefinitionId.trim());
    if (state == null) {
      return;
    }
    synchronized (state) {
      state.state = ModelCircuitState.CLOSED;
      state.consecutiveFailures = 0;
      state.openUntil = null;
      state.slowCallCount = 0;
      state.lastErrorSummary = null;
    }
  }

  /** Returns whether an upstream failure is eligible to trip the circuit and trigger fallback. */
  public boolean isFallbackEligible(final @Nullable Throwable error) {
    if (error == null) {
      return false;
    }
    if (error instanceof CancellationException
        || error instanceof IllegalArgumentException
        || error instanceof AccessDeniedException) {
      return false;
    }
    Throwable current = error;
    int depth = 0;
    while (current != null && depth < 8) {
      if (current instanceof AiProviderRequestException providerEx) {
        int status = providerEx.getProviderStatus();
        return status == 429 || status >= 500;
      }
      if (current instanceof HttpTimeoutException
          || current instanceof SocketTimeoutException
          || current instanceof ConnectException
          || current instanceof IOException) {
        return true;
      }
      if (current instanceof IllegalStateException) {
        String msg = current.getMessage() == null ? "" : current.getMessage().toLowerCase(Locale.ROOT);
        if (msg.contains("timeout")
            || msg.contains("timed out")
            || msg.contains("无法连接")
            || msg.contains("connection")
            || msg.contains("提前结束")
            || msg.contains("未正常完成")) {
          return true;
        }
      }
      current = current.getCause();
      depth++;
    }
    return false;
  }

  /** Builds a live health snapshot for one model definition. */
  public ModelCircuitHealthView snapshot(
      final AiModelDefinition model, final @Nullable String providerName) {
    CircuitState state = states.get(model.getId());
    int errorThreshold = effectiveErrorThreshold(model);
    int openSeconds = effectiveOpenSeconds(model);
    int latencyThreshold = effectiveLatencyThresholdMs(model);
    List<String> fallbacks = parseFallbackModelIds(model.getFallbackModelIdsJson());
    String effectiveDisplayName =
        model.getDisplayName() != null && !model.getDisplayName().isBlank()
            ? model.getDisplayName()
            : model.getModelId();
    String effectiveProviderName =
        providerName != null && !providerName.isBlank() ? providerName : model.getProviderId();

    ModelCircuitState currentState = ModelCircuitState.CLOSED;
    int consecutiveFailures = 0;
    long totalFailures = 0;
    long totalSuccesses = 0;
    long slowCalls = 0;
    Long lastLatencyMs = null;
    Instant openUntil = null;
    Instant lastFailureAt = null;
    String lastErrorSummary = null;

    if (state != null) {
      Instant now = clock.instant();
      synchronized (state) {
        if (state.state == ModelCircuitState.OPEN
            && state.openUntil != null
            && !now.isBefore(state.openUntil)) {
          currentState = ModelCircuitState.HALF_OPEN;
          openUntil = null;
        } else {
          currentState = state.state;
          openUntil = state.openUntil;
        }
        consecutiveFailures = state.consecutiveFailures;
        totalFailures = state.totalFailures;
        totalSuccesses = state.totalSuccesses;
        slowCalls = state.slowCallCount;
        lastLatencyMs = state.lastLatencyMs;
        lastFailureAt = state.lastFailureAt;
        lastErrorSummary = state.lastErrorSummary;
      }
    }

    String healthStatus;
    if (currentState == ModelCircuitState.OPEN) {
      healthStatus = "OPEN";
    } else if (currentState == ModelCircuitState.HALF_OPEN
        || consecutiveFailures > 0
        || slowCalls > 0) {
      healthStatus = "DEGRADED";
    } else {
      healthStatus = "HEALTHY";
    }

    return new ModelCircuitHealthView(
        model.getId(),
        model.getModelId(),
        effectiveDisplayName,
        model.getProviderId(),
        effectiveProviderName,
        model.getModelType() == null ? "LLM" : model.getModelType().name(),
        Boolean.TRUE.equals(model.getEnabled()),
        Boolean.TRUE.equals(model.getAvailable()),
        currentState,
        healthStatus,
        consecutiveFailures,
        totalFailures,
        totalSuccesses,
        slowCalls,
        lastLatencyMs,
        openUntil,
        lastFailureAt,
        lastErrorSummary,
        fallbacks,
        errorThreshold,
        openSeconds,
        latencyThreshold);
  }

  /** Returns the effective consecutive failure threshold for a model. */
  public static int effectiveErrorThreshold(final @Nullable AiModelDefinition model) {
    Integer configured = model == null ? null : model.getCircuitErrorThreshold();
    return configured != null && configured >= MIN_ERROR_THRESHOLD
        ? Math.min(MAX_ERROR_THRESHOLD, configured)
        : DEFAULT_ERROR_THRESHOLD;
  }

  /** Returns the effective open duration in seconds for a model. */
  public static int effectiveOpenSeconds(final @Nullable AiModelDefinition model) {
    Integer configured = model == null ? null : model.getCircuitOpenSeconds();
    return configured != null && configured >= MIN_OPEN_SECONDS
        ? Math.min(MAX_OPEN_SECONDS, configured)
        : DEFAULT_OPEN_SECONDS;
  }

  /** Returns the effective slow-call latency threshold in milliseconds for a model. */
  public static int effectiveLatencyThresholdMs(final @Nullable AiModelDefinition model) {
    Integer configured = model == null ? null : model.getLatencyThresholdMs();
    return configured != null && configured >= MIN_LATENCY_THRESHOLD_MS
        ? Math.min(MAX_LATENCY_THRESHOLD_MS, configured)
        : DEFAULT_LATENCY_THRESHOLD_MS;
  }

  /** Parses configured fallback model definition IDs from JSON, preserving unique order. */
  public static List<String> parseFallbackModelIds(final @Nullable String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      List<String> raw = MAPPER.readValue(json, STRING_LIST);
      if (raw == null || raw.isEmpty()) {
        return List.of();
      }
      Set<String> deduped = new LinkedHashSet<>();
      for (String entry : raw) {
        if (entry != null && !entry.isBlank()) {
          deduped.add(entry.trim());
          if (deduped.size() >= MAX_FALLBACK_MODELS) {
            break;
          }
        }
      }
      return List.copyOf(deduped);
    } catch (Exception ignored) {
      return List.of();
    }
  }

  /** Validates and normalizes fallback model IDs and circuit thresholds for persistence. */
  public static @Nullable String normalizeFallbackModelIdsJson(
      final @Nullable String rawJson, final @Nullable String selfModelId) {
    if (rawJson == null || rawJson.isBlank()) {
      return null;
    }
    final List<String> parsed;
    try {
      parsed = MAPPER.readValue(rawJson, STRING_LIST);
    } catch (Exception ex) {
      throw new IllegalArgumentException("降级模型列表必须是合法的 JSON 字符串数组", ex);
    }
    return serializeFallbackModelIds(parsed, selfModelId);
  }

  /** Validates and serializes a list of fallback model IDs to compact JSON. */
  public static @Nullable String serializeFallbackModelIds(
      final @Nullable List<String> ids, final @Nullable String selfModelId) {
    if (ids == null || ids.isEmpty()) {
      return null;
    }
    List<String> cleaned = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    for (String id : ids) {
      if (id == null || id.isBlank()) {
        continue;
      }
      String trimmed = id.trim();
      if (trimmed.equals(selfModelId)) {
        throw new IllegalArgumentException("模型不能将自身配置为降级模型");
      }
      if (seen.add(trimmed)) {
        cleaned.add(trimmed);
      }
    }
    if (cleaned.size() > MAX_FALLBACK_MODELS) {
      throw new IllegalArgumentException("单个模型最多配置 " + MAX_FALLBACK_MODELS + " 个降级模型");
    }
    if (cleaned.isEmpty()) {
      return null;
    }
    try {
      return MAPPER.writeValueAsString(cleaned);
    } catch (Exception ex) {
      throw new IllegalArgumentException("降级模型列表序列化失败", ex);
    }
  }

  /** Validates optional resilience numeric bounds. */
  public static void validateThresholds(
      final @Nullable Integer errorThreshold,
      final @Nullable Integer openSeconds,
      final @Nullable Integer latencyThresholdMs) {
    if (errorThreshold != null
        && (errorThreshold < MIN_ERROR_THRESHOLD || errorThreshold > MAX_ERROR_THRESHOLD)) {
      throw new IllegalArgumentException(
          "熔断失败次数阈值必须在 " + MIN_ERROR_THRESHOLD + " 到 " + MAX_ERROR_THRESHOLD + " 之间");
    }
    if (openSeconds != null && (openSeconds < MIN_OPEN_SECONDS || openSeconds > MAX_OPEN_SECONDS)) {
      throw new IllegalArgumentException(
          "熔断打开时长必须在 " + MIN_OPEN_SECONDS + " 到 " + MAX_OPEN_SECONDS + " 秒之间");
    }
    if (latencyThresholdMs != null
        && (latencyThresholdMs < MIN_LATENCY_THRESHOLD_MS
            || latencyThresholdMs > MAX_LATENCY_THRESHOLD_MS)) {
      throw new IllegalArgumentException(
          "慢调用阈值必须在 " + MIN_LATENCY_THRESHOLD_MS + " 到 " + MAX_LATENCY_THRESHOLD_MS + " 毫秒之间");
    }
  }

  private static String summarizeError(final @Nullable RuntimeException error) {
    if (error == null) {
      return "UNKNOWN_ERROR";
    }
    if (error instanceof AiProviderRequestException providerEx) {
      return "HTTP_" + providerEx.getProviderStatus();
    }
    return error.getClass().getSimpleName();
  }

  private static final class CircuitState {
    private ModelCircuitState state = ModelCircuitState.CLOSED;
    private int consecutiveFailures;
    private long totalFailures;
    private long totalSuccesses;
    private long slowCallCount;
    private @Nullable Long lastLatencyMs;
    private @Nullable Instant openUntil;
    private @Nullable Instant lastFailureAt;
    private @Nullable String lastErrorSummary;
  }
}
