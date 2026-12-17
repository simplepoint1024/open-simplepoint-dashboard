package org.simplepoint.data.calcite.core.query;

/**
 * Reusable {@code jdbc:calcite:} session bound to one configured schema catalog so multiple
 * queries or updates within a single physical transaction share one Calcite connection and catalog
 * without repeated JDBC metadata introspection.
 */
public interface CalciteQuerySession extends AutoCloseable {

  /** Executes a read-only query including its fresh explain-plan analysis. */
  CalciteQueryResult execute(CalciteQueryRequest request);

  /**
   * Executes a read-only query without running a separate {@code EXPLAIN PLAN FOR} pass.
   * Callers that never inspect {@link CalciteQueryResult#analysis()} use this fast path to avoid
   * double SQL parsing and planning.
   */
  CalciteQueryResult executeWithoutExplain(CalciteQueryRequest request);

  /** Executes one standard INSERT, UPDATE or DELETE through the open Calcite session. */
  CalciteUpdateResult executeUpdate(CalciteUpdateRequest request);

  /** Closes the underlying Calcite session without throwing checked exceptions. */
  @Override
  void close();
}
