package org.simplepoint.data.calcite.core.query;

import java.util.List;

/** A single data modification executed against a Calcite JDBC catalog. */
public record CalciteUpdateRequest(
    String sql,
    String defaultSchema,
    int timeoutMs,
    List<Object> parameters,
    String executionId
) {

  /** Creates an update request without a tracked execution ID. */
  public CalciteUpdateRequest(
      final String sql,
      final String defaultSchema,
      final int timeoutMs,
      final List<Object> parameters
  ) {
    this(sql, defaultSchema, timeoutMs, parameters, null);
  }
}
