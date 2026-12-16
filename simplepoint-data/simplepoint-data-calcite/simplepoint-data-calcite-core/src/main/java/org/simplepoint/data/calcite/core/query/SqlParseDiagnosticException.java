package org.simplepoint.data.calcite.core.query;

import java.util.Objects;

/**
 * {@link IllegalArgumentException} subtype carrying structured {@link SqlDiagnostic} metadata for
 * SQL parsing and request-validation failures.
 */
public final class SqlParseDiagnosticException extends IllegalArgumentException
    implements SqlDiagnosticCarrier {

  private final SqlDiagnostic diagnostic;

  /** Creates a parse/validation diagnostic exception. */
  public SqlParseDiagnosticException(
      final String message, final SqlDiagnostic diagnostic, final Throwable cause) {
    super(message, cause);
    this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
  }

  /** Creates a parse/validation diagnostic exception without a cause. */
  public SqlParseDiagnosticException(final String message, final SqlDiagnostic diagnostic) {
    this(message, diagnostic, null);
  }

  @Override
  public SqlDiagnostic diagnostic() {
    return diagnostic;
  }
}
