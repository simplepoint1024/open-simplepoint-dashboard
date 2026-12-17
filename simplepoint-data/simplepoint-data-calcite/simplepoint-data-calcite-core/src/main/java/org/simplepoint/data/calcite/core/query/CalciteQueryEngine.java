package org.simplepoint.data.calcite.core.query;

/**
 * Calcite SQL execution engine for read-only queries and standard JDBC-backed DML.
 */
public interface CalciteQueryEngine {

  /** Executes one standard INSERT, UPDATE or DELETE through Calcite. */
  CalciteUpdateResult executeUpdate(CalciteUpdateRequest request, CalciteSchemaConfigurer schemaConfigurer);

  /**
   * Produces an explain-plan analysis for the supplied read-only SQL.
   *
   * @param request          query request
   * @param schemaConfigurer schema registration callback
   * @return explain analysis
   */
  CalciteQueryAnalysis explain(CalciteQueryRequest request, CalciteSchemaConfigurer schemaConfigurer);

  /**
   * Executes the supplied read-only SQL and returns a paged in-memory snapshot.
   * This variant also produces an explain analysis as part of execution.
   *
   * @param request          query request
   * @param schemaConfigurer schema registration callback
   * @return query result (includes fresh analysis)
   */
  CalciteQueryResult execute(CalciteQueryRequest request, CalciteSchemaConfigurer schemaConfigurer);

  /**
   * Executes the supplied read-only SQL and returns a paged in-memory snapshot,
   * reusing a pre-computed explain analysis to skip the redundant explain phase.
   *
   * @param request          query request
   * @param schemaConfigurer schema registration callback
   * @param preComputedAnalysis analysis from a previous {@link #explain} call
   * @return query result (carries the supplied analysis)
   */
  default CalciteQueryResult execute(
      CalciteQueryRequest request,
      CalciteSchemaConfigurer schemaConfigurer,
      CalciteQueryAnalysis preComputedAnalysis
  ) {
    return execute(request, schemaConfigurer);
  }

  /**
   * Opens a reusable Calcite session configured once with {@code schemaConfigurer}.
   * Default implementations delegate back to per-call methods for test doubles.
   *
   * @param defaultSchema    optional default schema name
   * @param schemaConfigurer schema registration callback
   * @return open Calcite query session
   */
  default CalciteQuerySession openSession(
      String defaultSchema, CalciteSchemaConfigurer schemaConfigurer) {
    CalciteQueryEngine self = this;
    return new CalciteQuerySession() {
      @Override
      public CalciteQueryResult execute(final CalciteQueryRequest request) {
        return self.execute(request, schemaConfigurer);
      }

      @Override
      public CalciteQueryResult executeWithoutExplain(final CalciteQueryRequest request) {
        return self.execute(request, schemaConfigurer);
      }

      @Override
      public CalciteUpdateResult executeUpdate(final CalciteUpdateRequest request) {
        return self.executeUpdate(request, schemaConfigurer);
      }

      @Override
      public void close() {
        // Stateless fallback has nothing to release.
      }
    };
  }
}
