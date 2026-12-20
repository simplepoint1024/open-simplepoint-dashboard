package com.simplepoint.service.router.web;

import com.simplepoint.service.router.tracing.TraceContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Servlet filter that extracts W3C {@code traceparent}/{@code tracestate} and fallback
 * {@code X-Trace-Id}/{@code X-Request-Id} headers on inbound Service Router provider calls and
 * binds them to {@link TraceContext} and SLF4J MDC for the duration of the request.
 */
public class ServiceRouterTraceFilter extends OncePerRequestFilter {

  private static final String DEFAULT_EXPOSE_PATH = "/_simplepoint/service-router/invoke";

  private final String exposePath;

  /**
   * Creates a filter bound to the configured Service Router provider endpoint path.
   *
   * @param exposePath provider endpoint path (defaults to {@code /_simplepoint/service-router/invoke})
   */
  public ServiceRouterTraceFilter(final String exposePath) {
    this.exposePath = normalizePath(exposePath);
  }

  @Override
  protected boolean shouldNotFilter(final HttpServletRequest request) {
    return !matchesExposePath(request);
  }

  @Override
  protected void doFilterInternal(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final FilterChain filterChain)
      throws ServletException, IOException {
    final TraceContext.Snapshot snapshot =
        TraceContext.fromInboundHeaders(
            request.getHeader(TraceContext.TRACEPARENT_HEADER),
            request.getHeader(TraceContext.TRACESTATE_HEADER),
            request.getHeader(TraceContext.TRACE_ID_HEADER),
            request.getHeader(TraceContext.REQUEST_ID_HEADER));
    try (TraceContext.Scope ignored = TraceContext.openScope(snapshot)) {
      if (StringUtils.hasText(snapshot.traceId())
          && !StringUtils.hasText(response.getHeader(TraceContext.TRACE_ID_HEADER))) {
        response.setHeader(TraceContext.TRACE_ID_HEADER, snapshot.traceId());
      }
      if (StringUtils.hasText(snapshot.requestId())
          && !StringUtils.hasText(response.getHeader(TraceContext.REQUEST_ID_HEADER))) {
        response.setHeader(TraceContext.REQUEST_ID_HEADER, snapshot.requestId());
      }
      filterChain.doFilter(request, response);
    }
  }

  private boolean matchesExposePath(final HttpServletRequest request) {
    final String servletPath = request.getServletPath();
    if (StringUtils.hasText(servletPath) && exposePath.equals(servletPath)) {
      return true;
    }
    final String requestUri = request.getRequestURI();
    if (!StringUtils.hasText(requestUri)) {
      return false;
    }
    final String contextPath = request.getContextPath();
    final String relativePath =
        StringUtils.hasText(contextPath) && requestUri.startsWith(contextPath)
            ? requestUri.substring(contextPath.length())
            : requestUri;
    return exposePath.equals(relativePath);
  }

  private static String normalizePath(final String path) {
    if (!StringUtils.hasText(path)) {
      return DEFAULT_EXPOSE_PATH;
    }
    final String trimmed = path.trim();
    return trimmed.startsWith("/") ? trimmed : "/" + trimmed;
  }
}
