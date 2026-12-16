package org.simplepoint.dna.http;

import java.util.LinkedHashMap;
import java.util.Map;
import org.simplepoint.core.http.Response;
import org.simplepoint.data.calcite.core.query.SqlDiagnostic;
import org.simplepoint.data.calcite.core.query.SqlDiagnosticCarrier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Shared structured JSON error envelope factory for DNA HTTP controllers. */
public final class DnaHttpErrors {

  private static final String DEFAULT_BAD_REQUEST_MESSAGE = "请求参数无效";

  private DnaHttpErrors() {}

  /** Builds a standard HTTP 400 JSON error response with code, messageKey, and message. */
  public static Response<Map<String, String>> badRequest(final String message) {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("code", "DNA_INVALID_REQUEST");
    body.put("messageKey", "dna.error.invalidRequest");
    body.put(
        "message",
        message == null || message.isBlank() ? DEFAULT_BAD_REQUEST_MESSAGE : message);
    return Response.of(
        ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON).body(body));
  }

  /**
   * Builds a rich structured JSON error response when {@code ex} implements
   * {@link SqlDiagnosticCarrier}, preserving stage, line/column, SQLState, pushed SQLs and hint.
   * Falls back to {@link #badRequest(String)} for plain validation exceptions.
   */
  public static Response<?> sqlError(final RuntimeException ex) {
    if (!(ex instanceof SqlDiagnosticCarrier carrier)) {
      return badRequest(ex == null ? null : ex.getMessage());
    }
    SqlDiagnostic diag = carrier.diagnostic();
    Map<String, Object> diagnostic = new LinkedHashMap<>();
    diagnostic.put("stage", diag.stage().name());
    diagnostic.put("errorCode", diag.errorCode());
    diagnostic.put("messageKey", diag.messageKey());
    diagnostic.put("detail", diag.detail());
    if (diag.line() != null) {
      diagnostic.put("line", diag.line());
    }
    if (diag.column() != null) {
      diagnostic.put("column", diag.column());
    }
    if (diag.endLine() != null) {
      diagnostic.put("endLine", diag.endLine());
    }
    if (diag.endColumn() != null) {
      diagnostic.put("endColumn", diag.endColumn());
    }
    if (diag.sqlState() != null) {
      diagnostic.put("sqlState", diag.sqlState());
    }
    if (diag.vendorCode() != null) {
      diagnostic.put("vendorCode", diag.vendorCode());
    }
    if (!diag.pushedSqls().isEmpty()) {
      diagnostic.put("pushedSqls", diag.pushedSqls());
    }
    if (diag.hint() != null && !diag.hint().isBlank()) {
      diagnostic.put("hint", diag.hint());
    }

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", diag.errorCode());
    body.put("messageKey", diag.messageKey());
    body.put("message", diag.detail() == null || diag.detail().isBlank() ? ex.getMessage() : diag.detail());
    body.put("diagnostic", diagnostic);

    HttpStatus status =
        switch (diag.stage()) {
          case TIMEOUT -> HttpStatus.REQUEST_TIMEOUT;
          case CONNECTION -> HttpStatus.BAD_GATEWAY;
          default -> HttpStatus.BAD_REQUEST;
        };
    return Response.of(
        ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body));
  }
}
