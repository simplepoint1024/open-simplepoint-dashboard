package org.simplepoint.plugin.dna.federation.api.vo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Request and response models used by the external DNA JDBC driver gateway. */
public final class FederationJdbcDriverModels {

  private FederationJdbcDriverModels() {}

  /**
   * Driver authentication and routing request.
   *
   * @param loginSubject login subject, usually email or phone number
   * @param password user password
   * @param catalogCode optional default datasource catalog code
   * @param tenantId optional tenant id
   * @param contextId optional permission context id
   * @param oneTimeCode optional configured second factor
   */
  public record DriverRequest(
      String loginSubject,
      String password,
      String catalogCode,
      String tenantId,
      String contextId,
      String oneTimeCode,
      String accessToken) {
    /** Preserves source compatibility for clients without a configured second factor. */
    public DriverRequest(
        String loginSubject,
        String password,
        String catalogCode,
        String tenantId,
        String contextId) {
      this(loginSubject, password, catalogCode, tenantId, contextId, null, null);
    }

    /** Preserves source compatibility for 6-arg password+MFA callers. */
    public DriverRequest(
        String loginSubject,
        String password,
        String catalogCode,
        String tenantId,
        String contextId,
        String oneTimeCode) {
      this(loginSubject, password, catalogCode, tenantId, contextId, oneTimeCode, null);
    }

    @Override
    public String toString() {
      return "DriverRequest[credentials=REDACTED]";
    }
  }

  /**
   * Driver query request payload.
   */
  public record QueryRequest(
      String sql,
      String defaultSchema,
      String catalogCode,
      List<Object> parameters,
      Integer maxRows,
      FederationQueryModels.SqlExecutionMode executionMode,
      String executionId) {
    /** Query Request. */
    public QueryRequest(final String sql, final String defaultSchema) {
      this(sql, defaultSchema, null, null, null, null, null);
    }

    /** Query Request. */
    public QueryRequest(final String sql, final String defaultSchema, final String catalogCode) {
      this(sql, defaultSchema, catalogCode, null, null, null, null);
    }

    /** Query Request. */
    public QueryRequest(
        final String sql,
        final String defaultSchema,
        final String catalogCode,
        final List<Object> parameters) {
      this(sql, defaultSchema, catalogCode, parameters, null, null, null);
    }

    /** Query Request with maxRows. */
    public QueryRequest(
        final String sql,
        final String defaultSchema,
        final String catalogCode,
        final List<Object> parameters,
        final Integer maxRows) {
      this(sql, defaultSchema, catalogCode, parameters, maxRows, null, null);
    }
  }

  /**
   * Result-set column metadata.
   *
   * @param name column label
   * @param typeName JDBC type name
   * @param jdbcType JDBC type code
   */
  public record JdbcColumn(String name, String typeName, int jdbcType) {}

  /**
   * Generic tabular result for JDBC metadata queries.
   *
   * @param columns columns
   * @param rows rows
   */
  public record TabularResult(List<JdbcColumn> columns, List<List<Object>> rows) {

    /**
     * Creates an immutable tabular result.
     *
     * @param columns columns
     * @param rows rows
     */
    public TabularResult {
      columns = columns == null ? List.of() : List.copyOf(columns);
      rows =
          rows == null
              ? List.of()
              : rows.stream()
                  .map(
                      row ->
                          row == null
                              ? List.<Object>of()
                              : Collections.unmodifiableList(new ArrayList<>(row)))
                  .toList();
    }
  }

  /**
   * Connection ping result.
   *
   * @param catalogCode current default datasource catalog code
   * @param tenantId resolved tenant id
   * @param contextId resolved permission context id
   * @param userId authenticated user id
   * @param loginSubject authenticated login subject
   * @param databaseProductName logical database product name
   * @param databaseProductVersion logical database product version
   * @param currentSchema current default schema
   */
  public record PingResult(
      String catalogCode,
      String tenantId,
      String contextId,
      String userId,
      String loginSubject,
      String databaseProductName,
      String databaseProductVersion,
      String currentSchema) {}
}
