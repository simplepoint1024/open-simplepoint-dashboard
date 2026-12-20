package com.simplepoint.service.router.tracing;

import com.simplepoint.service.router.invocation.RemoteRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;

/**
 * Strategy for injecting distributed trace and correlation headers into outbound Service Router
 * HTTP requests.
 */
@FunctionalInterface
public interface TraceHeaderPropagator {

  /**
   * Injects trace headers into the outgoing HTTP headers.
   *
   * @param request outbound RPC request envelope
   * @param headers outgoing HTTP headers to enrich
   */
  void inject(RemoteRequest request, HttpHeaders headers);

  /**
   * Returns the default propagator backed by {@link TraceContext} and SLF4J MDC.
   *
   * @return default trace header propagator
   */
  static TraceHeaderPropagator defaults() {
    return (request, headers) -> {
      final String fallbackTraceId = request == null ? null : request.traceId();
      final TraceContext.Snapshot snapshot = TraceContext.resolveForOutbound(fallbackTraceId);
      if (StringUtils.hasText(snapshot.traceparent())
          && !StringUtils.hasText(headers.getFirst(TraceContext.TRACEPARENT_HEADER))) {
        headers.set(TraceContext.TRACEPARENT_HEADER, snapshot.traceparent());
      }
      if (StringUtils.hasText(snapshot.tracestate())
          && !StringUtils.hasText(headers.getFirst(TraceContext.TRACESTATE_HEADER))) {
        headers.set(TraceContext.TRACESTATE_HEADER, snapshot.tracestate());
      }
      if (StringUtils.hasText(snapshot.traceId())
          && !StringUtils.hasText(headers.getFirst(TraceContext.TRACE_ID_HEADER))) {
        headers.set(TraceContext.TRACE_ID_HEADER, snapshot.traceId());
      }
      if (StringUtils.hasText(snapshot.requestId())
          && !StringUtils.hasText(headers.getFirst(TraceContext.REQUEST_ID_HEADER))) {
        headers.set(TraceContext.REQUEST_ID_HEADER, snapshot.requestId());
      }
    };
  }
}
