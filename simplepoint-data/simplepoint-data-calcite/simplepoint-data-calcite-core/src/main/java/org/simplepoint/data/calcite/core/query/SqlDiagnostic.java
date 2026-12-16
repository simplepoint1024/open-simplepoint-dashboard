package org.simplepoint.data.calcite.core.query;

import java.util.List;

/**
 * Structured diagnostic metadata attached to SQL parse, validation, policy, or execution errors.
 *
 * @param stage       failure stage
 * @param errorCode   stable machine-readable error code
 * @param messageKey  namespaced i18n message key
 * @param detail      full technical diagnostic detail (never truncated to a generic message)
 * @param line        1-based start line in SQL, when known
 * @param column      1-based start column in SQL, when known
 * @param endLine     1-based end line in SQL, when known
 * @param endColumn   1-based end column in SQL, when known
 * @param sqlState    5-character JDBC SQLState, when available
 * @param vendorCode  database vendor error code, when available
 * @param pushedSqls  physical JDBC SQL statements captured before failure
 * @param hint        actionable remediation hint
 */
public record SqlDiagnostic(
    Stage stage,
    String errorCode,
    String messageKey,
    String detail,
    Integer line,
    Integer column,
    Integer endLine,
    Integer endColumn,
    String sqlState,
    Integer vendorCode,
    List<String> pushedSqls,
    String hint
) {

  /** Normalizes the failure stage and copies pushed SQL statements defensively. */
  public SqlDiagnostic {
    stage = stage == null ? Stage.EXECUTION : stage;
    pushedSqls = pushedSqls == null ? List.of() : List.copyOf(pushedSqls);
  }

  /** Creates a copy enriched with captured pushed SQL statements. */
  public SqlDiagnostic withPushedSqls(final List<String> capturedSqls) {
    if (capturedSqls == null || capturedSqls.isEmpty()) {
      return this;
    }
    return new SqlDiagnostic(
        stage,
        errorCode,
        messageKey,
        detail,
        line,
        column,
        endLine,
        endColumn,
        sqlState,
        vendorCode,
        capturedSqls,
        hint);
  }

  /** Creates a copy with an additional or overridden remediation hint. */
  public SqlDiagnostic withHint(final String nextHint) {
    return new SqlDiagnostic(
        stage,
        errorCode,
        messageKey,
        detail,
        line,
        column,
        endLine,
        endColumn,
        sqlState,
        vendorCode,
        pushedSqls,
        nextHint);
  }

  /** Execution lifecycle stage where the SQL failure occurred. */
  public enum Stage {
    PARSE,
    VALIDATE,
    POLICY,
    EXECUTION,
    CONNECTION,
    TIMEOUT,
    CANCELLED
  }
}
