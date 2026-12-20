package com.simplepoint.service.router.tracing;

import com.simplepoint.service.router.invocation.RemoteRequest;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;

/**
 * Optional Micrometer Tracing bridge that injects the active span's W3C trace headers before
 * falling back to {@link TraceContext} and SLF4J MDC.
 */
public class MicrometerTraceHeaderPropagator implements TraceHeaderPropagator {

  private final Tracer tracer;

  private final Propagator propagator;

  private final TraceHeaderPropagator fallback;

  /**
   * Creates a Micrometer-backed trace header propagator.
   *
   * @param tracer active Micrometer tracer
   * @param propagator W3C header propagator
   */
  public MicrometerTraceHeaderPropagator(final Tracer tracer, final Propagator propagator) {
    this.tracer = tracer;
    this.propagator = propagator;
    this.fallback = TraceHeaderPropagator.defaults();
  }

  @Override
  public void inject(final RemoteRequest request, final HttpHeaders headers) {
    if (tracer != null && propagator != null) {
      final Span span = tracer.currentSpan();
      if (span != null && span.context() != null) {
        propagator.inject(span.context(), headers, HttpHeaders::set);
        if (!StringUtils.hasText(headers.getFirst(TraceContext.TRACE_ID_HEADER))
            && StringUtils.hasText(span.context().traceId())) {
          headers.set(TraceContext.TRACE_ID_HEADER, span.context().traceId());
        }
      }
    }
    fallback.inject(request, headers);
  }
}
