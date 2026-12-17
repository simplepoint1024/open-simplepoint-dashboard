package org.simplepoint.data.calcite.core.query;

import java.lang.reflect.Array;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Time;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import org.apache.calcite.config.CalciteConnectionProperty;
import org.apache.calcite.jdbc.CalciteConnection;
import org.apache.calcite.runtime.Hook;
import org.apache.calcite.schema.SchemaPlus;
import org.apache.calcite.sql.SqlInsert;
import org.apache.calcite.sql.SqlKind;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.SqlNodeList;
import org.apache.calcite.sql.parser.SqlParseException;
import org.apache.calcite.sql.parser.SqlParser;

/** Default Calcite execution engine backed by a transient {@code jdbc:calcite:} session. */
public class DefaultCalciteQueryEngine implements CalciteQueryEngine {

  private static final String CALCITE_JDBC_URL = "jdbc:calcite:";

  private static final int LOB_PREVIEW_LENGTH = 4096;

  private static final List<PushdownOperator> PUSH_DOWN_OPERATORS =
      List.of(
          new PushdownOperator("JdbcProject", "Project"),
          new PushdownOperator("JdbcFilter", "Filter"),
          new PushdownOperator("JdbcAggregate", "Aggregate"),
          new PushdownOperator("JdbcSort", "Sort"),
          new PushdownOperator("JdbcJoin", "Join"),
          new PushdownOperator("JdbcUnion", "Union"),
          new PushdownOperator("JdbcCalc", "Calc"));

  private static final List<String> PLATFORM_JOIN_OPERATORS =
      List.of(
          "EnumerableHashJoin",
          "EnumerableMergeJoin",
          "EnumerableNestedLoopJoin",
          "EnumerableCorrelate");

  /** {@inheritDoc} */
  @Override
  public CalciteQuerySession openSession(
      final String defaultSchema, final CalciteSchemaConfigurer schemaConfigurer) {
    if (schemaConfigurer == null) {
      throw new IllegalArgumentException("schemaConfigurer 不能为空");
    }
    String normalizedDefaultSchema = trimToNull(defaultSchema);
    CalciteSession session = createSession(normalizedDefaultSchema, schemaConfigurer);
    String initialDefaultSchema = normalizedDefaultSchema;
    if (initialDefaultSchema == null) {
      try {
        initialDefaultSchema = session.calciteConnection().getSchema();
      } catch (SQLException ignored) {
        initialDefaultSchema = null;
      }
    }
    return new DefaultCalciteQuerySession(session, schemaConfigurer, initialDefaultSchema);
  }

  /** {@inheritDoc} */
  @Override
  public CalciteUpdateResult executeUpdate(
      final CalciteUpdateRequest request, final CalciteSchemaConfigurer schemaConfigurer) {
    try (CalciteQuerySession session = openSession(request == null ? null : request.defaultSchema(), schemaConfigurer)) {
      return session.executeUpdate(request);
    }
  }

  private CalciteUpdateResult executeUpdateOnSession(
      final CalciteSession session,
      final CalciteUpdateRequest request,
      final CalciteSchemaConfigurer schemaConfigurer) {
    if (request == null) {
      throw new IllegalArgumentException("更新请求不能为空");
    }
    String sql = trimToNull(request.sql());
    if (sql == null) {
      throw new IllegalArgumentException("SQL 不能为空");
    }
    sql = trimTrailingSemicolon(sql);
    validateDml(sql);
    if (request.timeoutMs() < 1) {
      throw new IllegalArgumentException("timeoutMs 必须大于 0");
    }
    String normalizedSql = sql;
    CapturedValue<CalciteUpdateResult> captured =
        captureBackendQueries(
            () -> {
              long startedAt = System.nanoTime();
              List<Object> params = request.parameters();
              try {
                int affectedRows;
                CalciteWriteAdmission admission = schemaConfigurer.writeAdmission();
                if (admission != null) {
                  affectedRows =
                      executeAdmittedUpdate(
                          session.connection(),
                          normalizedSql,
                          params,
                          request.timeoutMs(),
                          request.executionId(),
                          admission);
                } else if (params != null && !params.isEmpty()) {
                  try (PreparedStatement statement =
                      session.connection().prepareStatement(normalizedSql);
                      AutoCloseable ignored =
                          ActiveSqlStatementRegistry.attach(
                              request.executionId(), statement)) {
                    statement.setQueryTimeout(toQueryTimeoutSeconds(request.timeoutMs()));
                    bindParameters(statement, params);
                    affectedRows = statement.executeUpdate();
                  }
                } else {
                  try (Statement statement = session.connection().createStatement();
                      AutoCloseable ignored =
                          ActiveSqlStatementRegistry.attach(
                              request.executionId(), statement)) {
                    statement.setQueryTimeout(toQueryTimeoutSeconds(request.timeoutMs()));
                    affectedRows = statement.executeUpdate(normalizedSql);
                  }
                }
                return new CalciteUpdateResult(
                    affectedRows, toElapsedMs(startedAt), List.of());
              } catch (SQLException ex) {
                boolean cancelled =
                    ActiveSqlStatementRegistry.isCancelled(request.executionId());
                SqlDiagnostic diagnostic =
                    SqlDiagnosticExtractor.fromThrowable(
                        ex,
                        normalizedSql,
                        SqlDiagnostic.Stage.EXECUTION,
                        List.of(),
                        true,
                        cancelled);
                throw new SqlExecutionDiagnosticException(
                    "Calcite 更新执行失败: " + diagnostic.detail(), diagnostic, ex);
              }
            });
    CalciteUpdateResult result = captured.value();
    return new CalciteUpdateResult(
        result.affectedRows(), result.executionTimeMs(), captured.capturedQueries());
  }

  private static int executeAdmittedUpdate(
      Connection connection,
      String sql,
      List<Object> parameters,
      int timeoutMs,
      String executionId,
      CalciteWriteAdmission admission)
      throws SQLException {
    try (var verification = new PreparedWriteAdmission(admission)) {
      try (var statement = connection.prepareStatement(sql);
          AutoCloseable ignored = ActiveSqlStatementRegistry.attach(executionId, statement)) {
        verification.requireVerified();
        statement.setQueryTimeout(toQueryTimeoutSeconds(timeoutMs));
        if (parameters != null && !parameters.isEmpty()) {
          bindParameters(statement, parameters);
        }
        admission.beforeExecution();
        return statement.executeUpdate();
      } catch (SQLException | RuntimeException failure) {
        // Calcite may wrap a policy rejection in SQLException during preparation. Preserve the
        // owner's fixed domain diagnosis instead of replacing it with a SQL/parser error.
        verification.rethrowRejection();
        throw failure;
      } catch (Exception ignored) {
        throw new SQLException("清理语句追踪失败", ignored);
      }
    }
  }

  /** {@inheritDoc} */
  @Override
  public CalciteQueryAnalysis explain(
      final CalciteQueryRequest request, final CalciteSchemaConfigurer schemaConfigurer) {
    CalciteQueryRequest normalizedRequest = normalizeRequest(request);
    validateReadOnlyQuery(normalizedRequest.sql());
    return withSession(
        normalizedRequest.defaultSchema(),
        schemaConfigurer,
        session -> {
          CapturedValue<CalciteQueryAnalysis> captured =
              captureBackendQueries(() -> explainInternal(session.connection(), normalizedRequest));
          return enrichAnalysis(captured.value(), captured.capturedQueries());
        });
  }

  /** {@inheritDoc} */
  @Override
  public CalciteQueryResult execute(
      final CalciteQueryRequest request, final CalciteSchemaConfigurer schemaConfigurer) {
    return executeInternal(request, schemaConfigurer, null);
  }

  /** {@inheritDoc} */
  @Override
  public CalciteQueryResult execute(
      final CalciteQueryRequest request,
      final CalciteSchemaConfigurer schemaConfigurer,
      final CalciteQueryAnalysis preComputedAnalysis) {
    return executeInternal(request, schemaConfigurer, preComputedAnalysis);
  }

  private CalciteQueryResult executeInternal(
      final CalciteQueryRequest request,
      final CalciteSchemaConfigurer schemaConfigurer,
      final CalciteQueryAnalysis preComputedAnalysis) {
    CalciteQueryRequest normalizedRequest = normalizeRequest(request);
    validateReadOnlyQuery(normalizedRequest.sql());
    return withSession(
        normalizedRequest.defaultSchema(),
        schemaConfigurer,
        session -> executeQueryOnSession(session, normalizedRequest, preComputedAnalysis, true));
  }

  private CalciteQueryResult executeQueryOnSession(
      final CalciteSession session,
      final CalciteQueryRequest normalizedRequest,
      final CalciteQueryAnalysis preComputedAnalysis,
      final boolean includeAnalysis) {
    if (!includeAnalysis) {
      ExecutionPayload payload = runStatement(session.connection(), normalizedRequest, null);
      return new CalciteQueryResult(
          payload.extractedRows().columns(),
          payload.extractedRows().rows(),
          payload.extractedRows().truncated(),
          payload.extractedRows().returnedRows(),
          payload.executionTimeMs(),
          null);
    }
    CapturedValue<ExecutionPayload> captured =
        captureBackendQueries(
            () -> {
              CalciteQueryAnalysis analysis =
                  preComputedAnalysis != null
                      ? preComputedAnalysis
                      : explainInternal(session.connection(), normalizedRequest);
              return runStatement(session.connection(), normalizedRequest, analysis);
            });
    CalciteQueryAnalysis analysis =
        enrichAnalysis(captured.value().analysis(), captured.capturedQueries());
    return new CalciteQueryResult(
        captured.value().extractedRows().columns(),
        captured.value().extractedRows().rows(),
        captured.value().extractedRows().truncated(),
        captured.value().extractedRows().returnedRows(),
        captured.value().executionTimeMs(),
        analysis);
  }

  private static ExecutionPayload runStatement(
      final Connection connection,
      final CalciteQueryRequest normalizedRequest,
      final CalciteQueryAnalysis analysis) {
    long startedAt = System.nanoTime();
    List<Object> params = normalizedRequest.parameters();
    boolean hasParams = params != null && !params.isEmpty();
    try {
      if (hasParams) {
        try (PreparedStatement ps = connection.prepareStatement(normalizedRequest.sql());
            AutoCloseable ignored =
                ActiveSqlStatementRegistry.attach(normalizedRequest.executionId(), ps)) {
          ps.setQueryTimeout(toQueryTimeoutSeconds(normalizedRequest.timeoutMs()));
          ps.setMaxRows(toStatementMaxRows(normalizedRequest.maxRows()));
          bindParameters(ps, params);
          try (ResultSet resultSet = ps.executeQuery()) {
            ExtractedRows extracted = extractRows(resultSet, normalizedRequest.maxRows());
            return new ExecutionPayload(extracted, toElapsedMs(startedAt), analysis);
          }
        } catch (Exception ex) {
          if (ex instanceof SQLException sqlEx) {
            throw sqlEx;
          }
          if (ex instanceof RuntimeException runtimeEx) {
            throw runtimeEx;
          }
          throw new SQLException(ex.getMessage(), ex);
        }
      } else {
        try (Statement st = connection.createStatement();
            AutoCloseable ignored =
                ActiveSqlStatementRegistry.attach(normalizedRequest.executionId(), st)) {
          st.setQueryTimeout(toQueryTimeoutSeconds(normalizedRequest.timeoutMs()));
          st.setMaxRows(toStatementMaxRows(normalizedRequest.maxRows()));
          try (ResultSet resultSet = st.executeQuery(normalizedRequest.sql())) {
            ExtractedRows extracted = extractRows(resultSet, normalizedRequest.maxRows());
            return new ExecutionPayload(extracted, toElapsedMs(startedAt), analysis);
          }
        } catch (Exception ex) {
          if (ex instanceof SQLException sqlEx) {
            throw sqlEx;
          }
          if (ex instanceof RuntimeException runtimeEx) {
            throw runtimeEx;
          }
          throw new SQLException(ex.getMessage(), ex);
        }
      }
    } catch (SQLException ex) {
      boolean cancelled = ActiveSqlStatementRegistry.isCancelled(normalizedRequest.executionId());
      SqlDiagnostic diagnostic =
          SqlDiagnosticExtractor.fromThrowable(
              ex,
              normalizedRequest.sql(),
              SqlDiagnostic.Stage.EXECUTION,
              List.of(),
              true,
              cancelled);
      throw new SqlExecutionDiagnosticException(
          "Calcite 查询执行失败: " + diagnostic.detail(), diagnostic, ex);
    }
  }

  private static CalciteQueryRequest normalizeRequest(final CalciteQueryRequest request) {
    if (request == null) {
      throw new IllegalArgumentException("查询请求不能为空");
    }
    String sql = trimToNull(request.sql());
    if (sql == null) {
      throw new IllegalArgumentException("SQL 不能为空");
    }
    sql = trimTrailingSemicolon(sql);
    if (request.maxRows() < 1) {
      throw new IllegalArgumentException("maxRows 必须大于 0");
    }
    if (request.timeoutMs() < 1) {
      throw new IllegalArgumentException("timeoutMs 必须大于 0");
    }
    return new CalciteQueryRequest(
        sql,
        trimToNull(request.defaultSchema()),
        request.maxRows(),
        request.timeoutMs(),
        request.parameters(),
        trimToNull(request.executionId()));
  }

  private static void validateReadOnlyQuery(final String sql) {
    try {
      SqlParser parser = SqlParser.create(sql);
      SqlNodeList statements = parser.parseStmtList();
      if (statements.size() != 1) {
        SqlDiagnostic diagnostic =
            new SqlDiagnostic(
                SqlDiagnostic.Stage.PARSE,
                "SQL_MULTI_STATEMENT",
                "dna.sql.error.parse",
                "只允许执行单条 SQL",
                null,
                null,
                null,
                null,
                "42000",
                null,
                List.of(),
                "请使用「执行脚本」顺序执行多条 SQL，或仅选中单条语句执行。");
        throw new SqlParseDiagnosticException("只允许执行单条 SQL", diagnostic);
      }
      SqlNode statement = statements.get(0);
      if (statement == null || !statement.getKind().belongsTo(SqlKind.QUERY)) {
        SqlDiagnostic diagnostic =
            new SqlDiagnostic(
                SqlDiagnostic.Stage.PARSE,
                "SQL_READ_ONLY_REQUIRED",
                "dna.sql.error.parse",
                "仅支持只读查询 SQL",
                null,
                null,
                null,
                null,
                "42000",
                null,
                List.of(),
                "当前操作仅接受 SELECT/WITH/VALUES 等只读查询语句。");
        throw new SqlParseDiagnosticException("仅支持只读查询 SQL", diagnostic);
      }
    } catch (SqlParseException ex) {
      SqlDiagnostic diagnostic = SqlDiagnosticExtractor.fromParseException(ex, sql, true);
      throw new SqlParseDiagnosticException("SQL 解析失败: " + diagnostic.detail(), diagnostic, ex);
    }
  }

  private static void validateDml(final String sql) {
    try {
      SqlNodeList statements = SqlParser.create(sql).parseStmtList();
      if (statements.size() != 1) {
        SqlDiagnostic diagnostic =
            new SqlDiagnostic(
                SqlDiagnostic.Stage.PARSE,
                "SQL_MULTI_STATEMENT",
                "dna.sql.error.parse",
                "只允许执行单条 SQL",
                null,
                null,
                null,
                null,
                "42000",
                null,
                List.of(),
                "请分条执行写操作语句。");
        throw new SqlParseDiagnosticException("只允许执行单条 SQL", diagnostic);
      }
      SqlNode statement = statements.get(0);
      if (statement instanceof SqlInsert insert && insert.isUpsert()) {
        throw new IllegalArgumentException("UPSERT 请使用目标数据库的原生执行通道");
      }
      SqlKind kind = statement == null ? null : statement.getKind();
      if (kind != SqlKind.INSERT && kind != SqlKind.UPDATE && kind != SqlKind.DELETE) {
        throw new IllegalArgumentException("仅支持 INSERT、UPDATE、DELETE 语句");
      }
    } catch (SqlParseException ex) {
      SqlDiagnostic diagnostic = SqlDiagnosticExtractor.fromParseException(ex, sql, true);
      throw new SqlParseDiagnosticException("SQL 解析失败: " + diagnostic.detail(), diagnostic, ex);
    }
  }

  private static CalciteQueryAnalysis explainInternal(
      final Connection connection, final CalciteQueryRequest request) {
    List<Object> params = request.parameters();
    boolean hasParams = params != null && !params.isEmpty();
    try {
      if (hasParams) {
        try (PreparedStatement ps = connection.prepareStatement("EXPLAIN PLAN FOR " + request.sql());
            AutoCloseable ignored = ActiveSqlStatementRegistry.attach(request.executionId(), ps)) {
          ps.setQueryTimeout(toQueryTimeoutSeconds(request.timeoutMs()));
          bindParameters(ps, params);
          try (ResultSet resultSet = ps.executeQuery()) {
            return toAnalysis(readExplainPlan(resultSet));
          }
        } catch (Exception ex) {
          if (ex instanceof SQLException sqlEx) {
            throw sqlEx;
          }
          if (ex instanceof RuntimeException runtimeEx) {
            throw runtimeEx;
          }
          throw new SQLException(ex.getMessage(), ex);
        }
      } else {
        try (Statement st = connection.createStatement();
            AutoCloseable ignored = ActiveSqlStatementRegistry.attach(request.executionId(), st)) {
          st.setQueryTimeout(toQueryTimeoutSeconds(request.timeoutMs()));
          try (ResultSet resultSet = st.executeQuery("EXPLAIN PLAN FOR " + request.sql())) {
            return toAnalysis(readExplainPlan(resultSet));
          }
        } catch (Exception ex) {
          if (ex instanceof SQLException sqlEx) {
            throw sqlEx;
          }
          if (ex instanceof RuntimeException runtimeEx) {
            throw runtimeEx;
          }
          throw new SQLException(ex.getMessage(), ex);
        }
      }
    } catch (SQLException ex) {
      boolean cancelled = ActiveSqlStatementRegistry.isCancelled(request.executionId());
      SqlDiagnostic diagnostic =
          SqlDiagnosticExtractor.fromThrowable(
              ex, request.sql(), SqlDiagnostic.Stage.VALIDATE, List.of(), true, cancelled);
      throw new SqlExecutionDiagnosticException(
          "Calcite 执行计划生成失败: " + diagnostic.detail(), diagnostic, ex);
    }
  }

  private static CalciteQueryAnalysis toAnalysis(final String planText) {
    return new CalciteQueryAnalysis(
        planText, detectPushedDownOperators(planText), detectPlatformJoin(planText));
  }

  private static CalciteQueryAnalysis enrichAnalysis(
      final CalciteQueryAnalysis analysis, final List<String> capturedQueries) {
    if (analysis == null) {
      return null;
    }
    if (capturedQueries == null || capturedQueries.isEmpty()) {
      return analysis;
    }
    return new CalciteQueryAnalysis(
        analysis.planText(),
        analysis.pushedDownOperators(),
        analysis.platformJoin(),
        capturedQueries);
  }

  private static String readExplainPlan(final ResultSet resultSet) throws SQLException {
    ResultSetMetaData metaData = resultSet.getMetaData();
    int columnCount = metaData.getColumnCount();
    StringBuilder builder = new StringBuilder();
    boolean firstRow = true;
    while (resultSet.next()) {
      if (!firstRow) {
        builder.append(System.lineSeparator());
      }
      firstRow = false;
      for (int index = 1; index <= columnCount; index++) {
        if (index > 1) {
          builder.append('\t');
        }
        Object value = resultSet.getObject(index);
        if (value != null) {
          builder.append(value);
        }
      }
    }
    return builder.toString().trim();
  }

  private static List<String> detectPushedDownOperators(final String planText) {
    Set<String> operators = new LinkedHashSet<>();
    String normalized = planText == null ? "" : planText;
    for (PushdownOperator operator : PUSH_DOWN_OPERATORS) {
      if (normalized.contains(operator.planToken())) {
        operators.add(operator.displayName());
      }
    }
    return List.copyOf(operators);
  }

  private static boolean detectPlatformJoin(final String planText) {
    String normalized = planText == null ? "" : planText;
    return PLATFORM_JOIN_OPERATORS.stream().anyMatch(normalized::contains);
  }

  private static ExtractedRows extractRows(final ResultSet resultSet, final int maxRows)
      throws SQLException {
    ResultSetMetaData metaData = resultSet.getMetaData();
    int columnCount = metaData.getColumnCount();
    List<CalciteQueryColumn> columns = new ArrayList<>(columnCount);
    for (int index = 1; index <= columnCount; index++) {
      String label = trimToNull(metaData.getColumnLabel(index));
      columns.add(
          new CalciteQueryColumn(
              label == null ? metaData.getColumnName(index) : label,
              trimToNull(metaData.getColumnTypeName(index)),
              metaData.getColumnType(index)));
    }

    List<List<Object>> rows = new ArrayList<>();
    long returnedRows = 0;
    boolean truncated = false;
    while (resultSet.next()) {
      if (returnedRows == maxRows) {
        truncated = true;
        break;
      }
      List<Object> row = new ArrayList<>(columnCount);
      for (int index = 1; index <= columnCount; index++) {
        row.add(normalizeCellValue(resultSet.getObject(index)));
      }
      rows.add(Collections.unmodifiableList(row));
      returnedRows++;
    }
    return new ExtractedRows(List.copyOf(columns), rows, truncated, returnedRows);
  }

  private static Object normalizeCellValue(final Object value) throws SQLException {
    if (value == null) {
      return null;
    }
    if (value instanceof Timestamp
        || value instanceof java.sql.Date
        || value instanceof Time
        || value instanceof java.util.Date) {
      return value.toString();
    }
    if (value instanceof Clob clob) {
      return readClob(clob);
    }
    if (value instanceof Blob blob) {
      return readBlob(blob);
    }
    if (value instanceof java.sql.Array sqlArray) {
      return normalizeArray(sqlArray.getArray());
    }
    if (value instanceof byte[] bytes) {
      return Base64.getEncoder().encodeToString(bytes);
    }
    if (value.getClass().isArray()) {
      return normalizeArray(value);
    }
    return value;
  }

  private static List<Object> normalizeArray(final Object value) throws SQLException {
    int length = Array.getLength(value);
    List<Object> values = new ArrayList<>(length);
    for (int index = 0; index < length; index++) {
      values.add(normalizeCellValue(Array.get(value, index)));
    }
    return Collections.unmodifiableList(values);
  }

  private static String readClob(final Clob clob) throws SQLException {
    long length = Math.min(clob.length(), LOB_PREVIEW_LENGTH);
    return clob.getSubString(1, (int) length);
  }

  private static String readBlob(final Blob blob) throws SQLException {
    long length = Math.min(blob.length(), LOB_PREVIEW_LENGTH);
    return Base64.getEncoder().encodeToString(blob.getBytes(1, (int) length));
  }

  private static void bindParameters(
      final PreparedStatement statement, final List<Object> parameters) throws SQLException {
    if (parameters == null || parameters.isEmpty()) {
      return;
    }
    for (int i = 0; i < parameters.size(); i++) {
      Object value = parameters.get(i);
      if (value == null) {
        statement.setNull(i + 1, java.sql.Types.NULL);
      } else {
        statement.setObject(i + 1, value);
      }
    }
  }

  private static int toStatementMaxRows(final int maxRows) {
    return maxRows == Integer.MAX_VALUE ? Integer.MAX_VALUE : maxRows + 1;
  }

  private static int toQueryTimeoutSeconds(final int timeoutMs) {
    return Math.max(1, (int) Math.ceil(timeoutMs / 1000.0d));
  }

  private static long toElapsedMs(final long startedAt) {
    return Math.max(0L, (System.nanoTime() - startedAt) / 1_000_000L);
  }

  private static String trimTrailingSemicolon(final String value) {
    String normalized = value;
    while (normalized.endsWith(";")) {
      normalized = normalized.substring(0, normalized.length() - 1).trim();
    }
    return normalized;
  }

  private static String trimToNull(final String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static String rootMessage(final Throwable throwable) {
    Throwable current = throwable;
    while (current.getCause() != null) {
      current = current.getCause();
    }
    String message = trimToNull(current.getMessage());
    return message == null ? current.getClass().getSimpleName() : message;
  }

  private static <T> CapturedValue<T> captureBackendQueries(final QueryCallback<T> callback) {
    if (callback == null) {
      throw new IllegalArgumentException("callback 不能为空");
    }
    List<String> capturedQueries = new ArrayList<>();
    try (Hook.Closeable closeable =
        Hook.QUERY_PLAN.addThread(
            query -> {
              if (query instanceof String sql) {
                String normalized = trimToNull(sql);
                if (normalized != null) {
                  capturedQueries.add(normalized);
                }
              }
            })) {
      return new CapturedValue<>(callback.execute(), deduplicateQueries(capturedQueries));
    } catch (SqlExecutionDiagnosticException ex) {
      List<String> captured = deduplicateQueries(capturedQueries);
      if (!captured.isEmpty() && ex.diagnostic().pushedSqls().isEmpty()) {
        throw new SqlExecutionDiagnosticException(
            ex.getMessage(), ex.diagnostic().withPushedSqls(captured), ex.getCause());
      }
      throw ex;
    } catch (RuntimeException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new IllegalStateException("采集 JDBC 下推 SQL 失败: " + rootMessage(ex), ex);
    }
  }

  private static List<String> deduplicateQueries(final List<String> queries) {
    if (queries == null || queries.isEmpty()) {
      return List.of();
    }
    return List.copyOf(new LinkedHashSet<>(queries));
  }

  private static <T> T withSession(
      final String defaultSchema,
      final CalciteSchemaConfigurer schemaConfigurer,
      final SessionCallback<T> callback) {
    CalciteSession session = createSession(defaultSchema, schemaConfigurer);
    try {
      return callback.execute(session);
    } finally {
      closeQuietly(session.connection());
    }
  }

  private static CalciteSession createSession(
      final String defaultSchema, final CalciteSchemaConfigurer schemaConfigurer) {
    if (schemaConfigurer == null) {
      throw new IllegalArgumentException("schemaConfigurer 不能为空");
    }
    Properties properties = new Properties();
    if (schemaConfigurer.typeSystem() != null) {
      properties.setProperty(
          CalciteConnectionProperty.TYPE_SYSTEM.camelName(),
          schemaConfigurer.typeSystem().getName());
    }
    if (schemaConfigurer.timeZone() != null) {
      properties.setProperty(
          CalciteConnectionProperty.TIME_ZONE.camelName(), schemaConfigurer.timeZone().getId());
    }
    properties.setProperty(CalciteConnectionProperty.CASE_SENSITIVE.camelName(), "false");
    properties.setProperty(
        CalciteConnectionProperty.FUN.camelName(), "standard,postgresql,mysql,oracle,mssql");
    Connection connection = null;
    try {
      connection = DriverManager.getConnection(CALCITE_JDBC_URL, properties);
      CalciteConnection calciteConnection = connection.unwrap(CalciteConnection.class);
      SchemaPlus rootSchema = calciteConnection.getRootSchema();
      schemaConfigurer.configure(rootSchema);
      if (defaultSchema != null) {
        calciteConnection.setSchema(defaultSchema);
      }
      return new CalciteSession(connection, calciteConnection);
    } catch (SQLException ex) {
      closeQuietly(connection);
      SqlDiagnostic diagnostic =
          SqlDiagnosticExtractor.fromThrowable(
              ex, null, SqlDiagnostic.Stage.CONNECTION, List.of(), true, false);
      throw new SqlExecutionDiagnosticException(
          "创建 Calcite 会话失败: " + diagnostic.detail(), diagnostic, ex);
    } catch (RuntimeException ex) {
      closeQuietly(connection);
      throw ex;
    }
  }

  private static void closeQuietly(final Connection connection) {
    if (connection == null) {
      return;
    }
    try {
      connection.close();
    } catch (SQLException ignored) {
      // Best-effort cleanup of transient Calcite session.
    }
  }

  private final class DefaultCalciteQuerySession implements CalciteQuerySession {
    private final CalciteSession session;
    private final CalciteSchemaConfigurer schemaConfigurer;
    private final String initialDefaultSchema;
    private boolean closed;

    private DefaultCalciteQuerySession(
        final CalciteSession session,
        final CalciteSchemaConfigurer schemaConfigurer,
        final String initialDefaultSchema) {
      this.session = session;
      this.schemaConfigurer = schemaConfigurer;
      this.initialDefaultSchema = initialDefaultSchema;
    }

    @Override
    public CalciteQueryResult execute(final CalciteQueryRequest request) {
      ensureOpen();
      CalciteQueryRequest normalizedRequest = normalizeRequest(request);
      validateReadOnlyQuery(normalizedRequest.sql());
      applyDefaultSchema(normalizedRequest.defaultSchema());
      return executeQueryOnSession(session, normalizedRequest, null, true);
    }

    @Override
    public CalciteQueryResult executeWithoutExplain(final CalciteQueryRequest request) {
      ensureOpen();
      CalciteQueryRequest normalizedRequest = normalizeRequest(request);
      validateReadOnlyQuery(normalizedRequest.sql());
      applyDefaultSchema(normalizedRequest.defaultSchema());
      return executeQueryOnSession(session, normalizedRequest, null, false);
    }

    @Override
    public CalciteUpdateResult executeUpdate(final CalciteUpdateRequest request) {
      ensureOpen();
      if (request != null) {
        applyDefaultSchema(trimToNull(request.defaultSchema()));
      }
      return executeUpdateOnSession(session, request, schemaConfigurer);
    }

    @Override
    public void close() {
      if (!closed) {
        closed = true;
        closeQuietly(session.connection());
      }
    }

    private void ensureOpen() {
      if (closed) {
        throw new IllegalStateException("Calcite 会话已关闭");
      }
    }

    private void applyDefaultSchema(final String defaultSchema) {
      String targetSchema = defaultSchema != null ? defaultSchema : initialDefaultSchema;
      try {
        session.calciteConnection().setSchema(targetSchema == null ? "" : targetSchema);
      } catch (SQLException ex) {
        SqlDiagnostic diagnostic =
            SqlDiagnosticExtractor.fromThrowable(
                ex, null, SqlDiagnostic.Stage.CONNECTION, List.of(), true, false);
        throw new SqlExecutionDiagnosticException(
            "切换 Calcite 默认 Schema 失败: " + diagnostic.detail(), diagnostic, ex);
      }
    }
  }

  @FunctionalInterface
  private interface SessionCallback<T> {
    T execute(CalciteSession session);
  }

  @FunctionalInterface
  private interface QueryCallback<T> {
    T execute() throws Exception;
  }

  private record CalciteSession(Connection connection, CalciteConnection calciteConnection) {}

  private record ExtractedRows(
      List<CalciteQueryColumn> columns,
      List<List<Object>> rows,
      boolean truncated,
      long returnedRows) {}

  private record ExecutionPayload(
      ExtractedRows extractedRows, long executionTimeMs, CalciteQueryAnalysis analysis) {}

  private record CapturedValue<T>(T value, List<String> capturedQueries) {}

  private record PushdownOperator(String planToken, String displayName) {}
}
