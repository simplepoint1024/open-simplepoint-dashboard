package org.simplepoint.data.calcite.core.query;

import java.util.Objects;

/**
 * {@link IllegalStateException} subtype carrying structured {@link SqlDiagnostic} metadata for
 * SQL planning, policy, connection, timeout, cancellation, and execution failures.
 */
public final class SqlExecutionDiagnosticException extends IllegalStateException
    implements SqlDiagnosticCarrier {

  private final SqlDiagnostic diagnostic;

  /** Creates an execution diagnostic exception. */
  public SqlExecutionDiagnosticException(
      final String message, final SqlDiagnostic diagnostic, final Throwable cause) {
    super(message, cause);
    this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
  }

  /** Creates an execution diagnostic exception without a cause. */
  public SqlExecutionDiagnosticException(final String message, final SqlDiagnostic diagnostic) {
    this(message, diagnostic, null);
  }

  @Override
  public SqlDiagnostic diagnostic() {
    return diagnostic;
  }
}
