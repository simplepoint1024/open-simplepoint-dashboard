package com.simplepoint.service.router.metrics;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;

/**
 * Lightweight, bounded, thread-safe in-JVM registry of Service Router RPC invocation statistics
 * exposed to the system operations route monitor without external telemetry dependencies.
 */
public class ServiceRouterMetricsRegistry {

  private static final int MAX_ENTRIES = 2048;

  private final ConcurrentHashMap<MetricsKey, CounterBucket> buckets = new ConcurrentHashMap<>();

  private final MeterRecorder meterRecorder;

  /** Creates a standalone in-JVM metrics registry without external meter export. */
  public ServiceRouterMetricsRegistry() {
    this(null);
  }

  /**
   * Creates a metrics registry that optionally forwards bounded RPC observations to an external
   * meter recorder (such as Micrometer/Prometheus).
   *
   * @param meterRecorder optional external meter recorder
   */
  public ServiceRouterMetricsRegistry(final MeterRecorder meterRecorder) {
    this.meterRecorder = meterRecorder;
  }

  /** Records a completed routed invocation (either local or remote). */
  public void record(
      final String capability,
      final String methodId,
      final String targetServiceId,
      final boolean localCall,
      final boolean success,
      final long durationNanos,
      final String errorCode) {
    if (capability == null || capability.isBlank()) {
      return;
    }
    final String normalizedMethod = methodId == null ? "" : methodId;
    final String normalizedTarget =
        targetServiceId == null || targetServiceId.isBlank() ? "local" : targetServiceId;
    final long safeDurationNanos = Math.max(0L, durationNanos);
    MetricsKey key =
        new MetricsKey(
            capability,
            normalizedMethod,
            normalizedTarget,
            localCall);
    CounterBucket bucket = buckets.get(key);
    if (bucket == null) {
      if (buckets.size() >= MAX_ENTRIES) {
        return;
      }
      bucket = buckets.computeIfAbsent(key, ignored -> new CounterBucket());
    }
    bucket.record(success, safeDurationNanos, errorCode);
    if (meterRecorder != null) {
      meterRecorder.record(
          capability,
          normalizedMethod,
          normalizedTarget,
          localCall,
          success,
          safeDurationNanos,
          errorCode);
    }
  }

  /** Returns an immutable snapshot of all recorded RPC route metrics sorted by call volume. */
  public List<RouteCallMetrics> snapshot() {
    return buckets.entrySet().stream()
        .map(entry -> entry.getValue().toSnapshot(entry.getKey()))
        .sorted(
            Comparator.comparingLong(RouteCallMetrics::totalCalls)
                .reversed()
                .thenComparing(RouteCallMetrics::capability)
                .thenComparing(RouteCallMetrics::methodId))
        .toList();
  }

  /** Clears all accumulated counters (intended for administrative reset or testing). */
  public void clear() {
    buckets.clear();
  }

  private record MetricsKey(
      String capability, String methodId, String targetServiceId, boolean localCall) {}

  private static final class CounterBucket {
    private final LongAdder totalCalls = new LongAdder();
    private final LongAdder successCalls = new LongAdder();
    private final LongAdder failedCalls = new LongAdder();
    private final LongAdder totalDurationNanos = new LongAdder();
    private final AtomicReference<Instant> lastInvokedAt = new AtomicReference<>();
    private final AtomicReference<String> lastErrorCode = new AtomicReference<>();

    private void record(final boolean success, final long durationNanos, final String errorCode) {
      totalCalls.increment();
      if (success) {
        successCalls.increment();
      } else {
        failedCalls.increment();
        if (errorCode != null && !errorCode.isBlank()) {
          lastErrorCode.set(errorCode);
        }
      }
      totalDurationNanos.add(durationNanos);
      lastInvokedAt.set(Instant.now());
    }

    private RouteCallMetrics toSnapshot(final MetricsKey key) {
      long total = totalCalls.sum();
      long ok = successCalls.sum();
      long fail = failedCalls.sum();
      double avgMs = total <= 0 ? 0.0 : (totalDurationNanos.sum() / 1_000_000.0) / total;
      return new RouteCallMetrics(
          key.capability(),
          key.methodId(),
          key.targetServiceId(),
          key.localCall(),
          total,
          ok,
          fail,
          Math.round(avgMs * 100.0) / 100.0,
          lastInvokedAt.get(),
          lastErrorCode.get());
    }
  }

  /** Immutable point-in-time RPC metrics view for one capability method and target service. */
  public record RouteCallMetrics(
      String capability,
      String methodId,
      String targetServiceId,
      boolean localCall,
      long totalCalls,
      long successCalls,
      long failedCalls,
      double avgLatencyMs,
      Instant lastInvokedAt,
      String lastErrorCode) {}

  /** Optional callback for exporting bounded Service Router RPC observations to external meters. */
  @FunctionalInterface
  public interface MeterRecorder {

    /**
     * Records a single completed RPC invocation.
     *
     * @param capability routed capability identifier ({@code service:version})
     * @param methodId routed method identifier
     * @param targetServiceId target service id or {@code "local"}
     * @param localCall {@code true} if dispatched locally
     * @param success {@code true} if the invocation succeeded
     * @param durationNanos non-negative elapsed duration in nanoseconds
     * @param errorCode optional error code when unsuccessful
     */
    void record(
        String capability,
        String methodId,
        String targetServiceId,
        boolean localCall,
        boolean success,
        long durationNanos,
        String errorCode);
  }
}
