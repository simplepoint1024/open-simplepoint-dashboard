package org.simplepoint.data.calcite.core.query;

/** Implemented by exceptions that carry structured {@link SqlDiagnostic} details. */
public interface SqlDiagnosticCarrier {

  /** Returns the structured SQL diagnostic. */
  SqlDiagnostic diagnostic();
}
