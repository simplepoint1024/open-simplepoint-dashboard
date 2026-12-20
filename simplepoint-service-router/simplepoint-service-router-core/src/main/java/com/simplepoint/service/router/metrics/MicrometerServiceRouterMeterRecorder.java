package com.simplepoint.service.router.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.concurrent.TimeUnit;

/**
 * Optional Micrometer bridge recording Prometheus-ready Service Router RPC duration timers and
 * invocation counters.
 */
public class MicrometerServiceRouterMeterRecorder
    implements ServiceRouterMetricsRegistry.MeterRecorder {

  /** Micrometer timer metric name for routed RPC latency. */
  public static final String RPC_DURATION_METRIC = "simplepoint.service.router.rpc.duration";

  /** Micrometer counter metric name for routed RPC call counts. */
  public static final String RPC_CALLS_METRIC = "simplepoint.service.router.rpc.calls";

  private final MeterRegistry meterRegistry;

  /**
   * Creates a Micrometer recorder backed by the given registry.
   *
   * @param meterRegistry Micrometer meter registry
   */
  public MicrometerServiceRouterMeterRecorder(final MeterRegistry meterRegistry) {
    this.meterRegistry = meterRegistry;
  }

  @Override
  public void record(
      final String capability,
      final String methodId,
      final String targetServiceId,
      final boolean localCall,
      final boolean success,
      final long durationNanos,
      final String errorCode) {
    if (meterRegistry == null) {
      return;
    }
    final String callType = localCall ? "local" : "remote";
    final String outcome = success ? "success" : "error";
    final String normalizedError = success || errorCode == null || errorCode.isBlank()
        ? "none"
        : errorCode;
    Timer.builder(RPC_DURATION_METRIC)
        .description("SimplePoint Service Router RPC invocation latency")
        .publishPercentileHistogram()
        .tag("capability", capability)
        .tag("method", methodId)
        .tag("target", targetServiceId)
        .tag("call_type", callType)
        .tag("outcome", outcome)
        .register(meterRegistry)
        .record(durationNanos, TimeUnit.NANOSECONDS);
    Counter.builder(RPC_CALLS_METRIC)
        .description("SimplePoint Service Router RPC invocation total count")
        .tag("capability", capability)
        .tag("method", methodId)
        .tag("target", targetServiceId)
        .tag("call_type", callType)
        .tag("outcome", outcome)
        .tag("error", normalizedError)
        .register(meterRegistry)
        .increment();
  }
}
