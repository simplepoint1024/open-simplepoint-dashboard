package org.simplepoint.plugin.dna.federation.api.vo;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Request and response models used by the federation SQL console.
 */
public final class FederationQueryModels {

  private FederationQueryModels() {
  }

  /**
   * Execution routing mode for SQL console queries.
   */
  public enum SqlExecutionMode {
    /** Execute through Apache Calcite federation engine (supports cross-source JOIN and views). */
    FEDERATION,
    /** Execute directly against a single physical datasource using its native SQL dialect. */
    NATIVE
  }

  /**
   * SQL console request payload.
   *
   * @param catalogCode target federation catalog code
   * @param sql SQL text
   * @param defaultSchema optional default schema for unqualified identifiers
   * @param parameters optional positional bind parameters for server-side prepared execution
   * @param maxRows optional per-request max-row limit (capped by query policy)
   * @param executionMode optional execution mode ({@link SqlExecutionMode#FEDERATION} by default)
   * @param executionId optional client-supplied execution ID for cancellation tracking
   * @param namedParameters optional named bind parameters ({@code :name} or {@code ${name}})
   */
  public record SqlConsoleRequest(
      String catalogCode,
      String sql,
      String defaultSchema,
      List<Object> parameters,
      Integer maxRows,
      SqlExecutionMode executionMode,
      String executionId,
      Map<String, Object> namedParameters
  ) {

    /**
     * Sql Console Request.
     */
    public SqlConsoleRequest(final String catalogCode, final String sql) {
      this(catalogCode, sql, null, null, null, null, null, null);
    }

    /**
     * Sql Console Request.
     */
    public SqlConsoleRequest(final String catalogCode, final String sql, final String defaultSchema) {
      this(catalogCode, sql, defaultSchema, null, null, null, null, null);
    }

    /**
     * Sql Console Request.
     */
    public SqlConsoleRequest(final String catalogCode, final String sql, final String defaultSchema, final List<Object> parameters) {
      this(catalogCode, sql, defaultSchema, parameters, null, null, null, null);
    }

    /**
     * Sql Console Request with row limit.
     */
    public SqlConsoleRequest(
        final String catalogCode,
        final String sql,
        final String defaultSchema,
        final List<Object> parameters,
        final Integer maxRows
    ) {
      this(catalogCode, sql, defaultSchema, parameters, maxRows, null, null, null);
    }

    /** Returns the resolved execution mode, defaulting to {@link SqlExecutionMode#FEDERATION}. */
    public SqlExecutionMode resolvedMode() {
      return executionMode == null ? SqlExecutionMode.FEDERATION : executionMode;
    }
  }

  /**
   * Snapshot of an in-flight SQL console or JDBC query.
   */
  public record ActiveSqlExecution(
      String executionId,
      String catalogCode,
      String executionMode,
      String sqlPreview,
      String executedBy,
      Instant startedAt,
      long elapsedMs,
      boolean cancelled
  ) {}

  /**
   * Compact personal query-history entry shown in the SQL console drawer.
   */
  public record SqlHistoryItem(
      String id,
      String catalogCode,
      String status,
      Long executionTimeMs,
      Long resultRows,
      Instant executedAt,
      String queryText,
      String pushdownSummary,
      String errorMessage
  ) {}

  /**
   * Result-set column metadata.
   *
   * @param name     column label
   * @param typeName JDBC type name
   * @param jdbcType JDBC type code
   */
  public record SqlColumn(
      String name,
      String typeName,
      Integer jdbcType
  ) {

    /**
     * Sql Column.
     */
    public SqlColumn(final String name, final String typeName) {
      this(name, typeName, null);
    }
  }

  /**
   * Explain-plan response payload.
   *
   * @param catalogCode           target federation catalog code
   * @param policyCode            applied query policy code
   * @param maxRows               effective max rows
   * @param timeoutMs             effective timeout in milliseconds
   * @param allowCrossSourceJoin  whether the effective policy allows cross-source joins
   * @param crossSourceJoin       whether the analyzed query spans multiple physical sources
   * @param dataSources           physical datasource codes used by the analyzed plan
   * @param planText              explain-plan text
   * @param pushedSqls            JDBC SQL statements captured during execution planning/implementation
   * @param pushdownSummary       pushdown summary text
   * @param schemaCacheHit        whether Calcite schema assembly was served from cache
   * @param schemaAssemblyTimeMs  Calcite schema assembly/cache lookup time in milliseconds
   * @param mountedDataSourceCount number of physical datasources mounted into Calcite
   * @param pushedDownOperators   relational operators pushed down to physical datasources
   * @param platformJoin          whether Calcite keeps a join on the federation platform
   */
  public record SqlExplainResult(
      String catalogCode,
      String policyCode,
      int maxRows,
      int timeoutMs,
      boolean allowCrossSourceJoin,
      boolean crossSourceJoin,
      List<String> dataSources,
      String planText,
      List<String> pushedSqls,
      String pushdownSummary,
      boolean schemaCacheHit,
      long schemaAssemblyTimeMs,
      int mountedDataSourceCount,
      List<String> pushedDownOperators,
      boolean platformJoin
  ) {

    /**
     * Creates an explain response payload without schema-cache metrics.
     */
    public SqlExplainResult(
        final String catalogCode,
        final String policyCode,
        final int maxRows,
        final int timeoutMs,
        final boolean allowCrossSourceJoin,
        final boolean crossSourceJoin,
        final List<String> dataSources,
        final String planText,
        final List<String> pushedSqls,
        final String pushdownSummary
    ) {
      this(
          catalogCode,
          policyCode,
          maxRows,
          timeoutMs,
          allowCrossSourceJoin,
          crossSourceJoin,
          dataSources,
          planText,
          pushedSqls,
          pushdownSummary,
          false,
          0L,
          dataSources == null ? 0 : dataSources.size(),
          List.of(),
          false
      );
    }

    /**
     * Creates an explain response payload with schema-cache metrics.
     */
    public SqlExplainResult(
        final String catalogCode,
        final String policyCode,
        final int maxRows,
        final int timeoutMs,
        final boolean allowCrossSourceJoin,
        final boolean crossSourceJoin,
        final List<String> dataSources,
        final String planText,
        final List<String> pushedSqls,
        final String pushdownSummary,
        final boolean schemaCacheHit,
        final long schemaAssemblyTimeMs,
        final int mountedDataSourceCount
    ) {
      this(
          catalogCode,
          policyCode,
          maxRows,
          timeoutMs,
          allowCrossSourceJoin,
          crossSourceJoin,
          dataSources,
          planText,
          pushedSqls,
          pushdownSummary,
          schemaCacheHit,
          schemaAssemblyTimeMs,
          mountedDataSourceCount,
          List.of(),
          false
      );
    }

    /**
     * Creates an immutable explain response payload.
     *
     * @param catalogCode          target federation catalog code
     * @param policyCode           applied query policy code
     * @param maxRows              effective max rows
     * @param timeoutMs            effective timeout in milliseconds
     * @param allowCrossSourceJoin whether the effective policy allows cross-source joins
     * @param crossSourceJoin      whether the analyzed query spans multiple physical sources
     * @param dataSources          physical datasource codes used by the analyzed plan
     * @param planText             explain-plan text
     * @param pushedSqls           JDBC SQL statements captured during execution planning/implementation
     * @param pushdownSummary      pushdown summary text
     * @param schemaCacheHit       whether Calcite schema assembly was served from cache
     * @param schemaAssemblyTimeMs Calcite schema assembly/cache lookup time in milliseconds
     * @param mountedDataSourceCount number of physical datasources mounted into Calcite
     * @param pushedDownOperators  relational operators pushed down to physical datasources
     * @param platformJoin         whether Calcite keeps a join on the federation platform
     */
    public SqlExplainResult {
      dataSources = dataSources == null ? List.of() : List.copyOf(dataSources);
      planText = planText == null ? "" : planText;
      pushedSqls = pushedSqls == null ? List.of() : List.copyOf(pushedSqls);
      schemaAssemblyTimeMs = Math.max(0L, schemaAssemblyTimeMs);
      mountedDataSourceCount = Math.max(0, mountedDataSourceCount);
      pushedDownOperators = pushedDownOperators == null ? List.of() : List.copyOf(pushedDownOperators);
    }
  }

  /**
   * DML (INSERT / UPDATE / DELETE / UPSERT) execution response payload.
   *
   * @param catalogCode     target federation catalog code
   * @param dataSourceCode  physical datasource code that executed the statement
   * @param affectedRows    number of rows affected by the statement
   * @param executionTimeMs execution time in milliseconds
   * @param pushedSql       actual SQL pushed to the physical database
   */
  public record SqlUpdateResult(
      String catalogCode,
      String dataSourceCode,
      long affectedRows,
      long executionTimeMs,
      String pushedSql
  ) {
  }

  /**
   * Unified execution response returned by the smart {@code /execute} endpoint.
   * Wraps one of the concrete result types and exposes a {@code type} discriminator
   * so the frontend can render the appropriate view.
   *
   * @param type         one of {@code QUERY}, {@code DML}, {@code DDL}, {@code FLUSH_CACHE}, {@code EXPLAIN}
   * @param queryResult  present when type is QUERY
   * @param updateResult present when type is DML or DDL
   * @param message      present when type is FLUSH_CACHE (success message)
   */
  public record SqlExecuteResult(
      String type,
      SqlQueryResult queryResult,
      SqlUpdateResult updateResult,
      String message
  ) {

    /** Creates a QUERY result. */
    public static SqlExecuteResult query(final SqlQueryResult result) {
      return new SqlExecuteResult("QUERY", result, null, null);
    }

    /** Creates a DML result. */
    public static SqlExecuteResult dml(final SqlUpdateResult result) {
      return new SqlExecuteResult("DML", null, result, null);
    }

    /** Creates a DDL result. */
    public static SqlExecuteResult ddl(final SqlUpdateResult result) {
      return new SqlExecuteResult("DDL", null, result, null);
    }

    /** Creates a FLUSH_CACHE result. */
    public static SqlExecuteResult flushCache(final String successMessage) {
      return new SqlExecuteResult("FLUSH_CACHE", null, null, successMessage);
    }
  }

  /**
   * Query execution response payload.
   *
   * @param catalogCode           target federation catalog code
   * @param policyCode            applied query policy code
   * @param maxRows               effective max rows
   * @param timeoutMs             effective timeout in milliseconds
   * @param allowCrossSourceJoin  whether the effective policy allows cross-source joins
   * @param crossSourceJoin       whether the executed query spans multiple physical sources
   * @param dataSources           physical datasource codes used by the execution plan
   * @param columns               result-set columns
   * @param rows                  result rows
   * @param truncated             whether the result was truncated by the effective max-rows policy
   * @param returnedRows          returned row count
   * @param executionTimeMs       execution time in milliseconds
   * @param planText              explain-plan text
   * @param pushedSqls            JDBC SQL statements captured during execution planning/implementation
   * @param pushdownSummary       pushdown summary text
   * @param schemaCacheHit        whether Calcite schema assembly was served from cache
   * @param schemaAssemblyTimeMs  Calcite schema assembly/cache lookup time in milliseconds
   * @param mountedDataSourceCount number of physical datasources mounted into Calcite
   * @param pushedDownOperators   relational operators pushed down to physical datasources
   * @param platformJoin          whether Calcite keeps a join on the federation platform
   */
  public record SqlQueryResult(
      String catalogCode,
      String policyCode,
      int maxRows,
      int timeoutMs,
      boolean allowCrossSourceJoin,
      boolean crossSourceJoin,
      List<String> dataSources,
      List<SqlColumn> columns,
      List<List<Object>> rows,
      boolean truncated,
      long returnedRows,
      long executionTimeMs,
      String planText,
      List<String> pushedSqls,
      String pushdownSummary,
      boolean schemaCacheHit,
      long schemaAssemblyTimeMs,
      int mountedDataSourceCount,
      List<String> pushedDownOperators,
      boolean platformJoin
  ) {

    /**
     * Creates a query response payload without schema-cache metrics.
     */
    public SqlQueryResult(
        final String catalogCode,
        final String policyCode,
        final int maxRows,
        final int timeoutMs,
        final boolean allowCrossSourceJoin,
        final boolean crossSourceJoin,
        final List<String> dataSources,
        final List<SqlColumn> columns,
        final List<List<Object>> rows,
        final boolean truncated,
        final long returnedRows,
        final long executionTimeMs,
        final String planText,
        final List<String> pushedSqls,
        final String pushdownSummary
    ) {
      this(
          catalogCode,
          policyCode,
          maxRows,
          timeoutMs,
          allowCrossSourceJoin,
          crossSourceJoin,
          dataSources,
          columns,
          rows,
          truncated,
          returnedRows,
          executionTimeMs,
          planText,
          pushedSqls,
          pushdownSummary,
          false,
          0L,
          dataSources == null ? 0 : dataSources.size(),
          List.of(),
          false
      );
    }

    /**
     * Creates a query response payload with schema-cache metrics.
     */
    public SqlQueryResult(
        final String catalogCode,
        final String policyCode,
        final int maxRows,
        final int timeoutMs,
        final boolean allowCrossSourceJoin,
        final boolean crossSourceJoin,
        final List<String> dataSources,
        final List<SqlColumn> columns,
        final List<List<Object>> rows,
        final boolean truncated,
        final long returnedRows,
        final long executionTimeMs,
        final String planText,
        final List<String> pushedSqls,
        final String pushdownSummary,
        final boolean schemaCacheHit,
        final long schemaAssemblyTimeMs,
        final int mountedDataSourceCount
    ) {
      this(
          catalogCode,
          policyCode,
          maxRows,
          timeoutMs,
          allowCrossSourceJoin,
          crossSourceJoin,
          dataSources,
          columns,
          rows,
          truncated,
          returnedRows,
          executionTimeMs,
          planText,
          pushedSqls,
          pushdownSummary,
          schemaCacheHit,
          schemaAssemblyTimeMs,
          mountedDataSourceCount,
          List.of(),
          false
      );
    }

    /**
     * Creates an immutable query response payload while preserving nullable result cells.
     *
     * @param catalogCode          target federation catalog code
     * @param policyCode           applied query policy code
     * @param maxRows              effective max rows
     * @param timeoutMs            effective timeout in milliseconds
     * @param allowCrossSourceJoin whether the effective policy allows cross-source joins
     * @param crossSourceJoin      whether the executed query spans multiple physical sources
     * @param dataSources          physical datasource codes used by the execution plan
     * @param columns              result-set columns
     * @param rows                 result rows
     * @param truncated            whether the result was truncated by the effective max-rows policy
     * @param returnedRows         returned row count
     * @param executionTimeMs      execution time in milliseconds
     * @param planText             explain-plan text
     * @param pushedSqls           JDBC SQL statements captured during execution planning/implementation
     * @param pushdownSummary      pushdown summary text
     * @param schemaCacheHit       whether Calcite schema assembly was served from cache
     * @param schemaAssemblyTimeMs Calcite schema assembly/cache lookup time in milliseconds
     * @param mountedDataSourceCount number of physical datasources mounted into Calcite
     * @param pushedDownOperators  relational operators pushed down to physical datasources
     * @param platformJoin         whether Calcite keeps a join on the federation platform
     */
    public SqlQueryResult {
      dataSources = dataSources == null ? List.of() : List.copyOf(dataSources);
      columns = columns == null ? List.of() : List.copyOf(columns);
      rows = rows == null ? List.of() : rows.stream()
          .map(row -> row == null ? List.<Object>of() : Collections.unmodifiableList(new ArrayList<>(row)))
          .toList();
      planText = planText == null ? "" : planText;
      pushedSqls = pushedSqls == null ? List.of() : List.copyOf(pushedSqls);
      schemaAssemblyTimeMs = Math.max(0L, schemaAssemblyTimeMs);
      mountedDataSourceCount = Math.max(0, mountedDataSourceCount);
      pushedDownOperators = pushedDownOperators == null ? List.of() : List.copyOf(pushedDownOperators);
    }
  }
}
