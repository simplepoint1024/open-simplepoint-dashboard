package com.simplepoint.service.router.tracing;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.util.StringUtils;

/**
 * W3C Trace Context ({@code traceparent}/{@code tracestate}) and fallback correlation header
 * ({@code X-Trace-Id}/{@code X-Request-Id}) propagation helper for Service Router calls.
 */
public final class TraceContext {

  /** W3C Trace Context traceparent HTTP header name. */
  public static final String TRACEPARENT_HEADER = "traceparent";

  /** W3C Trace Context tracestate HTTP header name. */
  public static final String TRACESTATE_HEADER = "tracestate";

  /** Fallback trace id HTTP header name. */
  public static final String TRACE_ID_HEADER = "X-Trace-Id";

  /** Correlation request id HTTP header name. */
  public static final String REQUEST_ID_HEADER = "X-Request-Id";

  /** Standard SLF4J MDC key for trace id (aligned with Micrometer Tracing). */
  public static final String MDC_TRACE_ID = "traceId";

  /** Standard SLF4J MDC key for span id (aligned with Micrometer Tracing). */
  public static final String MDC_SPAN_ID = "spanId";

  /** SLF4J MDC key for W3C traceparent. */
  public static final String MDC_TRACEPARENT = "traceparent";

  /** SLF4J MDC key for W3C tracestate. */
  public static final String MDC_TRACESTATE = "tracestate";

  /** SLF4J MDC key for request correlation id. */
  public static final String MDC_REQUEST_ID = "requestId";

  private static final String ZERO_TRACE_ID = "00000000000000000000000000000000";
  private static final String ZERO_SPAN_ID = "0000000000000000";
  private static final Pattern W3C_TRACEPARENT =
      Pattern.compile("^00-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})$");
  private static final Pattern HEX_32 = Pattern.compile("^[0-9a-f]{32}$");
  private static final Pattern HEX_16 = Pattern.compile("^[0-9a-f]{16}$");
  private static final int MAX_ID_LENGTH = 128;
  private static final int MAX_TRACESTATE_LENGTH = 512;

  private static final ThreadLocal<Snapshot> CURRENT = new ThreadLocal<>();

  private TraceContext() {
  }

  /**
   * Creates a new 32-hex-character W3C-compatible trace id.
   *
   * @return non-zero 32-character lowercase hex trace id
   */
  public static String newTraceId() {
    String candidate = UUID.randomUUID().toString().replace("-", "").toLowerCase(Locale.ROOT);
    while (ZERO_TRACE_ID.equals(candidate)) {
      candidate = UUID.randomUUID().toString().replace("-", "").toLowerCase(Locale.ROOT);
    }
    return candidate;
  }

  /**
   * Creates a new 16-hex-character W3C-compatible span id.
   *
   * @return non-zero 16-character lowercase hex span id
   */
  public static String newSpanId() {
    long bits = UUID.randomUUID().getLeastSignificantBits();
    while (bits == 0L) {
      bits = UUID.randomUUID().getLeastSignificantBits();
    }
    return String.format(Locale.ROOT, "%016x", bits);
  }

  /**
   * Returns the current thread-bound trace context snapshot, or {@code null} if none is bound.
   *
   * @return current snapshot or {@code null}
   */
  public static Snapshot current() {
    return CURRENT.get();
  }

  /**
   * Returns the active trace id from the thread context or SLF4J MDC, or generates a new one.
   *
   * @return active or newly generated trace id
   */
  public static String currentOrNewTraceId() {
    final Snapshot bound = CURRENT.get();
    if (bound != null && StringUtils.hasText(bound.traceId())) {
      return bound.traceId();
    }
    final String mdcTraceId = sanitizeHeaderValue(MDC.get(MDC_TRACE_ID), MAX_ID_LENGTH);
    if (mdcTraceId != null) {
      return mdcTraceId;
    }
    final String mdcTraceparent = parseValidTraceparent(MDC.get(MDC_TRACEPARENT));
    if (mdcTraceparent != null) {
      return extractTraceId(mdcTraceparent);
    }
    return newTraceId();
  }

  /**
   * Resolves outbound trace headers from the active thread context, SLF4J MDC, and optional
   * fallback trace id.
   *
   * @param fallbackTraceId fallback trace id from the RPC envelope
   * @return outbound snapshot containing valid W3C and fallback identifiers
   */
  public static Snapshot resolveForOutbound(final String fallbackTraceId) {
    final Snapshot bound = CURRENT.get();

    String traceparent = parseValidTraceparent(bound != null ? bound.traceparent() : null);
    if (traceparent == null) {
      traceparent = parseValidTraceparent(MDC.get(MDC_TRACEPARENT));
    }

    String tracestate =
        sanitizeHeaderValue(bound != null ? bound.tracestate() : null, MAX_TRACESTATE_LENGTH);
    if (tracestate == null) {
      tracestate = sanitizeHeaderValue(MDC.get(MDC_TRACESTATE), MAX_TRACESTATE_LENGTH);
    }

    String traceId = sanitizeHeaderValue(bound != null ? bound.traceId() : null, MAX_ID_LENGTH);
    if (traceId == null) {
      traceId = sanitizeHeaderValue(MDC.get(MDC_TRACE_ID), MAX_ID_LENGTH);
    }
    if (traceId == null && traceparent != null) {
      traceId = extractTraceId(traceparent);
    }
    if (traceId == null) {
      traceId = sanitizeHeaderValue(fallbackTraceId, MAX_ID_LENGTH);
    }
    if (traceId == null) {
      traceId = newTraceId();
    }

    String spanId = parseValidSpanId(bound != null ? bound.spanId() : null);
    if (spanId == null) {
      spanId = parseValidSpanId(MDC.get(MDC_SPAN_ID));
    }
    if (spanId == null && traceparent != null) {
      spanId = extractSpanId(traceparent);
    }
    if (spanId == null) {
      spanId = newSpanId();
    }

    if (traceparent == null) {
      final String w3cTraceId = toW3cTraceId(traceId);
      traceparent = formatTraceparent(w3cTraceId, spanId, "01");
    }

    String requestId = sanitizeHeaderValue(bound != null ? bound.requestId() : null, MAX_ID_LENGTH);
    if (requestId == null) {
      requestId =
          firstNonNull(
              sanitizeHeaderValue(MDC.get(MDC_REQUEST_ID), MAX_ID_LENGTH),
              sanitizeHeaderValue(MDC.get(REQUEST_ID_HEADER), MAX_ID_LENGTH),
              sanitizeHeaderValue(MDC.get("correlationId"), MAX_ID_LENGTH));
    }
    if (requestId == null) {
      requestId = traceId;
    }

    return new Snapshot(traceparent, tracestate, traceId, spanId, requestId);
  }

  /**
   * Builds a sanitized trace snapshot from incoming HTTP headers.
   *
   * @param rawTraceparent incoming {@code traceparent} header
   * @param rawTracestate incoming {@code tracestate} header
   * @param rawTraceId incoming {@code X-Trace-Id} header
   * @param rawRequestId incoming {@code X-Request-Id} header
   * @return sanitized snapshot ready for thread and MDC binding
   */
  public static Snapshot fromInboundHeaders(
      final String rawTraceparent,
      final String rawTracestate,
      final String rawTraceId,
      final String rawRequestId) {
    final String traceparent = parseValidTraceparent(rawTraceparent);
    final String tracestate = sanitizeHeaderValue(rawTracestate, MAX_TRACESTATE_LENGTH);
    final String sanitizedTraceId = sanitizeHeaderValue(rawTraceId, MAX_ID_LENGTH);
    final String sanitizedRequestId = sanitizeHeaderValue(rawRequestId, MAX_ID_LENGTH);

    final String traceId;
    final String spanId;
    final String effectiveTraceparent;
    if (traceparent != null) {
      traceId = extractTraceId(traceparent);
      spanId = extractSpanId(traceparent);
      effectiveTraceparent = traceparent;
    } else {
      traceId = firstNonNull(sanitizedTraceId, sanitizedRequestId, newTraceId());
      spanId = newSpanId();
      effectiveTraceparent = formatTraceparent(toW3cTraceId(traceId), spanId, "01");
    }

    final String requestId = sanitizedRequestId != null ? sanitizedRequestId : traceId;
    return new Snapshot(effectiveTraceparent, tracestate, traceId, spanId, requestId);
  }

  /**
   * Binds the given trace snapshot to both the current thread and SLF4J MDC, returning a scope
   * that restores the previous state when closed.
   *
   * @param snapshot snapshot to bind
   * @return closeable scope restoring previous thread and MDC state
   */
  public static Scope openScope(final Snapshot snapshot) {
    final Snapshot previousSnapshot = CURRENT.get();
    final String prevTraceId = MDC.get(MDC_TRACE_ID);
    final String prevSpanId = MDC.get(MDC_SPAN_ID);
    final String prevTraceparent = MDC.get(MDC_TRACEPARENT);
    final String prevTracestate = MDC.get(MDC_TRACESTATE);
    final String prevRequestId = MDC.get(MDC_REQUEST_ID);

    if (snapshot == null) {
      CURRENT.remove();
    } else {
      CURRENT.set(snapshot);
      putOrRemoveMdc(MDC_TRACE_ID, snapshot.traceId());
      putOrRemoveMdc(MDC_SPAN_ID, snapshot.spanId());
      putOrRemoveMdc(MDC_TRACEPARENT, snapshot.traceparent());
      putOrRemoveMdc(MDC_TRACESTATE, snapshot.tracestate());
      putOrRemoveMdc(MDC_REQUEST_ID, snapshot.requestId());
    }

    return () -> {
      if (previousSnapshot == null) {
        CURRENT.remove();
      } else {
        CURRENT.set(previousSnapshot);
      }
      putOrRemoveMdc(MDC_TRACE_ID, prevTraceId);
      putOrRemoveMdc(MDC_SPAN_ID, prevSpanId);
      putOrRemoveMdc(MDC_TRACEPARENT, prevTraceparent);
      putOrRemoveMdc(MDC_TRACESTATE, prevTracestate);
      putOrRemoveMdc(MDC_REQUEST_ID, prevRequestId);
    };
  }

  /**
   * Formats a W3C traceparent header value.
   *
   * @param traceId32Hex 32-char lowercase hex trace id
   * @param spanId16Hex 16-char lowercase hex span id
   * @param traceFlags 2-char lowercase hex trace flags (for example {@code "01"})
   * @return formatted W3C traceparent header value
   */
  public static String formatTraceparent(
      final String traceId32Hex, final String spanId16Hex, final String traceFlags) {
    return "00-" + traceId32Hex + "-" + spanId16Hex + "-" + traceFlags;
  }

  /**
   * Validates a W3C {@code traceparent} header value (version {@code 00}).
   *
   * @param raw raw header string
   * @return normalized lowercase traceparent, or {@code null} if invalid
   */
  public static String parseValidTraceparent(final String raw) {
    final String sanitized = sanitizeHeaderValue(raw, 64);
    if (sanitized == null) {
      return null;
    }
    final String lower = sanitized.toLowerCase(Locale.ROOT);
    final Matcher matcher = W3C_TRACEPARENT.matcher(lower);
    if (!matcher.matches()) {
      return null;
    }
    if (ZERO_TRACE_ID.equals(matcher.group(1)) || ZERO_SPAN_ID.equals(matcher.group(2))) {
      return null;
    }
    return lower;
  }

  /**
   * Extracts the 32-hex trace id from a validated W3C traceparent value.
   *
   * @param validTraceparent validated traceparent value
   * @return 32-char hex trace id
   */
  public static String extractTraceId(final String validTraceparent) {
    return validTraceparent.substring(3, 35);
  }

  /**
   * Extracts the 16-hex parent span id from a validated W3C traceparent value.
   *
   * @param validTraceparent validated traceparent value
   * @return 16-char hex span id
   */
  public static String extractSpanId(final String validTraceparent) {
    return validTraceparent.substring(36, 52);
  }

  private static String parseValidSpanId(final String raw) {
    final String sanitized = sanitizeHeaderValue(raw, 32);
    if (sanitized == null) {
      return null;
    }
    final String lower = sanitized.toLowerCase(Locale.ROOT);
    if (!HEX_16.matcher(lower).matches() || ZERO_SPAN_ID.equals(lower)) {
      return null;
    }
    return lower;
  }

  private static String toW3cTraceId(final String candidate) {
    if (StringUtils.hasText(candidate)) {
      final String normalized = candidate.trim().replace("-", "").toLowerCase(Locale.ROOT);
      if (HEX_32.matcher(normalized).matches() && !ZERO_TRACE_ID.equals(normalized)) {
        return normalized;
      }
    }
    return newTraceId();
  }

  private static String sanitizeHeaderValue(final String raw, final int maxLength) {
    if (!StringUtils.hasText(raw)) {
      return null;
    }
    final String trimmed = raw.trim();
    if (trimmed.length() > maxLength) {
      return null;
    }
    for (int i = 0; i < trimmed.length(); i++) {
      final char ch = trimmed.charAt(i);
      if (ch == '\r' || ch == '\n' || ch < 0x20 || ch == 0x7f) {
        return null;
      }
    }
    return trimmed;
  }

  private static void putOrRemoveMdc(final String key, final String value) {
    if (value == null) {
      MDC.remove(key);
    } else {
      MDC.put(key, value);
    }
  }

  private static String firstNonNull(final String... values) {
    for (String value : values) {
      if (value != null) {
        return value;
      }
    }
    return null;
  }

  /**
   * Immutable snapshot of distributed trace and correlation headers.
   *
   * @param traceparent W3C {@code traceparent} header value
   * @param tracestate optional W3C {@code tracestate} header value
   * @param traceId trace identifier
   * @param spanId span identifier
   * @param requestId request correlation identifier
   */
  public record Snapshot(
      String traceparent,
      String tracestate,
      String traceId,
      String spanId,
      String requestId) {
  }

  /**
   * Restores the previous {@link TraceContext} and SLF4J {@link MDC} state upon closing.
   */
  @FunctionalInterface
  public interface Scope extends AutoCloseable {

    @Override
    void close();
  }
}
