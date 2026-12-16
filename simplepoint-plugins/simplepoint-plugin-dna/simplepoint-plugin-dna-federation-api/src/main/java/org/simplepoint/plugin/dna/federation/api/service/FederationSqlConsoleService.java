package org.simplepoint.plugin.dna.federation.api.service;

import java.util.List;
import org.simplepoint.plugin.dna.federation.api.vo.FederationQueryModels;

/**
 * Service contract for the federation SQL console.
 */
public interface FederationSqlConsoleService {

  /**
   * Produces an explain-plan analysis for a read-only federation SQL query.
   *
   * @param request SQL console request
   * @return explain-plan response
   */
  FederationQueryModels.SqlExplainResult explain(FederationQueryModels.SqlConsoleRequest request);

  /**
   * Executes a read-only federation SQL query.
   *
   * @param request SQL console request
   * @return execution response
   */
  FederationQueryModels.SqlQueryResult execute(FederationQueryModels.SqlConsoleRequest request);

  /**
   * Executes a read-only federation SQL query with an already resolved datasource id.
   *
   * @param dataSourceId resolved datasource id
   * @param request SQL console request
   * @return execution response
   */
  default FederationQueryModels.SqlQueryResult execute(
      final String dataSourceId,
      final FederationQueryModels.SqlConsoleRequest request
  ) {
    return execute(request);
  }

  /**
   * Executes DML against a single physical datasource. Standard INSERT, UPDATE and DELETE
   * use Calcite's JDBC adapter; MERGE, UPSERT and DML outside Calcite's supported grammar
   * keep the native path.
   *
   * @param request SQL console request containing the DML statement
   * @return update result with affected row count
   */
  FederationQueryModels.SqlUpdateResult executeUpdate(FederationQueryModels.SqlConsoleRequest request);

  /**
   * Executes a DML statement with an already resolved datasource id.
   *
   * @param dataSourceId resolved datasource id
   * @param request SQL console request containing the DML statement
   * @return update result with affected row count
   */
  default FederationQueryModels.SqlUpdateResult executeUpdate(
      final String dataSourceId,
      final FederationQueryModels.SqlConsoleRequest request
  ) {
    return executeUpdate(request);
  }

  /**
   * Executes a DDL statement (CREATE / ALTER / DROP / TRUNCATE / RENAME / COMMENT)
   * against a single physical datasource. The statement is pushed directly to
   * the target database without Calcite optimization.
   *
   * @param request SQL console request containing the DDL statement
   * @return update result (affectedRows is typically 0 for DDL)
   */
  FederationQueryModels.SqlUpdateResult executeDdl(FederationQueryModels.SqlConsoleRequest request);

  /**
   * Executes a DDL statement with an already resolved datasource id.
   *
   * @param dataSourceId resolved datasource id
   * @param request SQL console request containing the DDL statement
   * @return update result
   */
  default FederationQueryModels.SqlUpdateResult executeDdl(
      final String dataSourceId,
      final FederationQueryModels.SqlConsoleRequest request
  ) {
    return executeDdl(request);
  }

  /**.
   * Detects the SQL statement type and delegates to the appropriate execution method:
   * <ul>
   *   <li>SELECT / WITH → {@link #execute(FederationQueryModels.SqlConsoleRequest)}</li>
   *   <li>INSERT / UPDATE / DELETE / MERGE / UPSERT → {@link #executeUpdate(FederationQueryModels.SqlConsoleRequest)}</li>
   *   <li>CREATE / ALTER / DROP / TRUNCATE / RENAME / COMMENT ON → {@link #executeDdl(FederationQueryModels.SqlConsoleRequest)}</li>
   *   <li>FLUSH CACHE → cache flush</li>
   * </ul>
   *
   * @param request SQL console request
   * @return a unified result wrapping the appropriate concrete type
   */
  FederationQueryModels.SqlExecuteResult smartExecute(FederationQueryModels.SqlConsoleRequest request);

  /**
   * Cancels a running SQL execution owned by the current user (or any execution for Administrator).
   *
   * @param executionId tracked execution identifier
   * @return {@code true} if an active execution was found and signalled to cancel
   */
  default boolean cancel(final String executionId) {
    return false;
  }

  /**
   * Lists currently active SQL executions visible to the caller.
   *
   * @return active executions
   */
  default List<FederationQueryModels.ActiveSqlExecution> listActiveQueries() {
    return List.of();
  }

  /**
   * Returns the current user's recent SQL console executions.
   *
   * @param limit maximum number of history items
   * @return recent query history entries
   */
  default List<FederationQueryModels.SqlHistoryItem> recentHistory(final int limit) {
    return List.of();
  }
}
