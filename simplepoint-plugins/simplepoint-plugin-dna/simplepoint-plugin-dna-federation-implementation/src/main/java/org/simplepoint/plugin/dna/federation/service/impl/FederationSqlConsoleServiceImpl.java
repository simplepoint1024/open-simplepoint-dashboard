package org.simplepoint.plugin.dna.federation.service.impl;

import static org.simplepoint.plugin.dna.federation.service.support.FederationServiceSupport.requireValue;
import static org.simplepoint.plugin.dna.federation.service.support.FederationServiceSupport.trimToNull;

import java.lang.reflect.Array;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.simplepoint.data.calcite.core.query.ActiveSqlStatementRegistry;
import org.simplepoint.data.calcite.core.query.CalciteQueryAnalysis;
import org.simplepoint.data.calcite.core.query.CalciteQueryEngine;
import org.simplepoint.data.calcite.core.query.CalciteQueryRequest;
import org.simplepoint.data.calcite.core.query.CalciteQueryResult;
import org.simplepoint.data.calcite.core.query.CalciteUpdateRequest;
import org.simplepoint.data.calcite.core.query.CalciteUpdateResult;
import org.simplepoint.data.calcite.core.query.SqlDiagnostic;
import org.simplepoint.data.calcite.core.query.SqlDiagnosticCarrier;
import org.simplepoint.data.calcite.core.query.SqlDiagnosticExtractor;
import org.simplepoint.data.calcite.core.query.SqlExecutionDiagnosticException;
import org.simplepoint.data.calcite.core.query.SqlParseDiagnosticException;
import org.simplepoint.data.datasource.jdbc.SimpleDataSource;
import org.simplepoint.plugin.dna.core.api.entity.JdbcDataSourceDefinition;
import org.simplepoint.plugin.dna.core.api.service.JdbcDataSourceDefinitionService;
import org.simplepoint.plugin.dna.federation.api.entity.FederationQueryAudit;
import org.simplepoint.plugin.dna.federation.api.entity.FederationQueryPolicy;
import org.simplepoint.plugin.dna.federation.api.error.FederationSqlWriteException;
import org.simplepoint.plugin.dna.federation.api.repository.FederationQueryPolicyRepository;
import org.simplepoint.plugin.dna.federation.api.service.FederationQueryAuditService;
import org.simplepoint.plugin.dna.federation.api.service.FederationSqlConsoleService;
import org.simplepoint.plugin.dna.federation.api.vo.FederationQueryModels;
import org.simplepoint.plugin.dna.federation.service.impl.FederationDdlStatementProcessor.DdlTarget;
import org.simplepoint.plugin.dna.federation.service.impl.FederationDmlStatementProcessor.DmlTarget;
import org.simplepoint.plugin.dna.federation.service.impl.FederationSqlAnalysisUtils.TableReferenceSummary;
import org.simplepoint.plugin.dna.federation.service.support.FederationCalciteCatalogAssembler;
import org.simplepoint.plugin.dna.federation.service.support.FederationMetadataCacheService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/** Federation SQL console service implementation. */
@Service
public class FederationSqlConsoleServiceImpl implements FederationSqlConsoleService {

  private static final Logger LOGGER =
      LoggerFactory.getLogger(FederationSqlConsoleServiceImpl.class);

  /**
   * Default statement timeout (in seconds) for DDL and DML execution to prevent indefinite hangs.
   */
  private static final int DDL_DML_STATEMENT_TIMEOUT_SECONDS = 60;

  private static final Pattern SMART_DML_PATTERN =
      Pattern.compile("\\s*(INSERT|UPDATE|DELETE|MERGE|UPSERT)\\b", Pattern.CASE_INSENSITIVE);

  private static final Pattern SMART_FLUSH_CACHE_PATTERN =
      Pattern.compile("\\s*FLUSH\\s+CACHE\\s*;?\\s*", Pattern.CASE_INSENSITIVE);

  private static final Pattern NATIVE_FORBIDDEN_WRITE_PATTERN =
      Pattern.compile(
          "^\\s*(INSERT|UPDATE|DELETE|MERGE|UPSERT|CREATE|ALTER|DROP|TRUNCATE|RENAME"
              + "|COMMENT\\s+ON|GRANT|REVOKE|CALL|DO|COPY|VACUUM|REINDEX|CLUSTER|LOCK)\\b",
          Pattern.CASE_INSENSITIVE);

  private static final int NATIVE_LOB_PREVIEW_LENGTH = 8192;

  private final JdbcDataSourceDefinitionService dataSourceService;

  private final FederationQueryPolicyRepository policyRepository;

  private final FederationQueryAuditService auditService;

  private final FederationCalciteCatalogAssembler catalogAssembler;

  private final CalciteQueryEngine queryEngine;

  private final FederationMetadataCacheService metadataCacheService;

  private final FederationDmlStatementProcessor dmlProcessor;

  private final FederationDdlStatementProcessor ddlProcessor;

  private final FederationSqlAuditor sqlAuditor;

  private final FederationSqlWriteOwnership writeOwnership;

  private final FederationActiveQueryRegistry activeQueryRegistry;

  /**
   * Creates a SQL console service implementation with an isolated active-query registry.
   */
  public FederationSqlConsoleServiceImpl(
      final JdbcDataSourceDefinitionService dataSourceService,
      final FederationQueryPolicyRepository policyRepository,
      final FederationQueryAuditService auditService,
      final FederationCalciteCatalogAssembler catalogAssembler,
      final CalciteQueryEngine queryEngine,
      final FederationMetadataCacheService metadataCacheService,
      final FederationSqlWriteOwnership writeOwnership) {
    this(
        dataSourceService,
        policyRepository,
        auditService,
        catalogAssembler,
        queryEngine,
        metadataCacheService,
        writeOwnership,
        new FederationActiveQueryRegistry());
  }

  /**
   * Creates a SQL console service implementation.
   */
  @Autowired
  public FederationSqlConsoleServiceImpl(
      final JdbcDataSourceDefinitionService dataSourceService,
      final FederationQueryPolicyRepository policyRepository,
      final FederationQueryAuditService auditService,
      final FederationCalciteCatalogAssembler catalogAssembler,
      final CalciteQueryEngine queryEngine,
      final FederationMetadataCacheService metadataCacheService,
      final FederationSqlWriteOwnership writeOwnership,
      final FederationActiveQueryRegistry activeQueryRegistry) {
    this.dataSourceService = dataSourceService;
    this.policyRepository = policyRepository;
    this.auditService = auditService;
    this.catalogAssembler = catalogAssembler;
    this.queryEngine = queryEngine;
    this.metadataCacheService = metadataCacheService;
    this.dmlProcessor = new FederationDmlStatementProcessor(dataSourceService);
    this.ddlProcessor = new FederationDdlStatementProcessor(dataSourceService);
    this.sqlAuditor = new FederationSqlAuditor(auditService);
    this.writeOwnership = Objects.requireNonNull(writeOwnership, "writeOwnership");
    this.activeQueryRegistry =
        activeQueryRegistry == null ? new FederationActiveQueryRegistry() : activeQueryRegistry;
  }

  /** {@inheritDoc} */
  @Override
  public FederationQueryModels.SqlExplainResult explain(
      final FederationQueryModels.SqlConsoleRequest request) {
    FederationQueryModels.SqlConsoleRequest resolved = resolveNamedParameters(request);
    if (resolved != null
        && resolved.resolvedMode() == FederationQueryModels.SqlExecutionMode.NATIVE) {
      return explainNative(resolved);
    }
    try (FederationActiveQueryRegistry.TrackedExecution tracked =
            activeQueryRegistry.start(
                resolved == null ? null : resolved.executionId(),
                resolved == null ? null : resolved.catalogCode(),
                FederationQueryModels.SqlExecutionMode.FEDERATION,
                resolved == null ? null : resolved.sql());
        PreparedExecution prepared = prepare(null, resolved, tracked.executionId())) {
      return new FederationQueryModels.SqlExplainResult(
          prepared.catalogCode(),
          prepared.policy().code(),
          prepared.queryRequest().maxRows(),
          prepared.policy().timeoutMs(),
          prepared.policy().allowCrossSourceJoin(),
          prepared.crossSourceJoin(),
          prepared.dataSources(),
          prepared.analysis().planText(),
          prepared.analysis().pushedSqls(),
          prepared.pushdownSummary(),
          prepared.schemaCacheHit(),
          prepared.schemaAssemblyTimeMs(),
          prepared.mountedDataSourceCount(),
          prepared.analysis().pushedDownOperators(),
          prepared.analysis().platformJoin());
    }
  }

  /** {@inheritDoc} */
  @Override
  public FederationQueryModels.SqlQueryResult execute(
      final FederationQueryModels.SqlConsoleRequest request) {
    return execute((String) null, request);
  }

  /** {@inheritDoc} */
  @Override
  public FederationQueryModels.SqlQueryResult execute(
      final String dataSourceId, final FederationQueryModels.SqlConsoleRequest request) {
    FederationQueryModels.SqlConsoleRequest resolved = resolveNamedParameters(request);
    if (resolved != null
        && resolved.resolvedMode() == FederationQueryModels.SqlExecutionMode.NATIVE) {
      return executeNative(dataSourceId, resolved);
    }
    PreparedExecution prepared = null;
    long startedAt = System.nanoTime();
    try (FederationActiveQueryRegistry.TrackedExecution tracked =
        activeQueryRegistry.start(
            resolved == null ? null : resolved.executionId(),
            resolved == null ? null : resolved.catalogCode(),
            FederationQueryModels.SqlExecutionMode.FEDERATION,
            resolved == null ? null : resolved.sql())) {
      prepared = prepare(dataSourceId, resolved, tracked.executionId());
      CalciteQueryResult result =
          queryEngine.execute(
              prepared.queryRequest(), prepared.assembly().schemaConfigurer(), prepared.analysis());
      List<String> resultSources =
          FederationSqlAnalysisUtils.resolveResponseDataSources(
              result.analysis().planText(),
              prepared.assembly().physicalDataSourceCodes(),
              prepared.dataSources());
      String pushdownSummary =
          FederationSqlAnalysisUtils.buildPushdownSummary(result.analysis(), resultSources);
      FederationQueryModels.SqlQueryResult response =
          new FederationQueryModels.SqlQueryResult(
              prepared.catalogCode(),
              prepared.policy().code(),
              prepared.queryRequest().maxRows(),
              prepared.policy().timeoutMs(),
              prepared.policy().allowCrossSourceJoin(),
              resultSources.size() > 1,
              resultSources,
              result.columns().stream()
                  .map(
                      column ->
                          new FederationQueryModels.SqlColumn(
                              column.name(), column.typeName(), column.jdbcType()))
                  .toList(),
              result.rows(),
              result.truncated(),
              result.returnedRows(),
              result.executionTimeMs(),
              result.analysis().planText(),
              result.analysis().pushedSqls(),
              pushdownSummary,
              prepared.schemaCacheHit(),
              prepared.schemaAssemblyTimeMs(),
              prepared.mountedDataSourceCount(),
              result.analysis().pushedDownOperators(),
              result.analysis().platformJoin());
      sqlAuditor.persist(
          prepared.catalogCode(),
          prepared.queryRequest().sql(),
          "SUCCESS",
          result.executionTimeMs(),
          result.returnedRows(),
          pushdownSummary,
          null);
      return response;
    } catch (IllegalArgumentException ex) {
      throw auditFailureAndReturn(ex, resolved, prepared, startedAt, "REJECTED");
    } catch (PolicyViolationException ex) {
      throw auditFailureAndReturn(ex, resolved, prepared, startedAt, "REJECTED");
    } catch (IllegalStateException ex) {
      String status =
          ex instanceof SqlDiagnosticCarrier carrier
                  && carrier.diagnostic().stage() == SqlDiagnostic.Stage.CANCELLED
              ? "CANCELLED"
              : "FAILED";
      throw auditFailureAndReturn(ex, resolved, prepared, startedAt, status);
    } catch (RuntimeException ex) {
      SqlDiagnostic diagnostic =
          SqlDiagnosticExtractor.fromThrowable(
              ex,
              resolved == null ? null : resolved.sql(),
              SqlDiagnostic.Stage.EXECUTION,
              List.of(),
              true,
              false);
      SqlExecutionDiagnosticException wrapped =
          new SqlExecutionDiagnosticException("SQL 执行失败: " + diagnostic.detail(), diagnostic, ex);
      throw auditFailureAndReturn(wrapped, resolved, prepared, startedAt, "FAILED");
    } finally {
      closePreparedExecution(prepared);
    }
  }

  /** {@inheritDoc} */
  @Override
  public FederationQueryModels.SqlUpdateResult executeUpdate(
      final FederationQueryModels.SqlConsoleRequest request) {
    return executeUpdate((String) null, request);
  }

  /** {@inheritDoc} */
  @Override
  public FederationQueryModels.SqlUpdateResult executeUpdate(
      final String dataSourceId, final FederationQueryModels.SqlConsoleRequest rawRequest) {
    FederationQueryModels.SqlConsoleRequest request = resolveNamedParameters(rawRequest);
    if (request == null) {
      throw new IllegalArgumentException("数据源编码不能为空");
    }
    String catalogCode = requireValue(request.catalogCode(), "数据源编码不能为空");
    String sql = requireValue(request.sql(), "SQL 不能为空");
    if (sql.length() > FederationSqlAuditor.SQL_TEXT_MAX_LENGTH) {
      throw new IllegalArgumentException(
          "SQL 长度不能超过 " + FederationSqlAuditor.SQL_TEXT_MAX_LENGTH + " 个字符");
    }
    long admissionStartedAt = System.nanoTime();
    String normalizedSql;
    FederationDmlPlan plan;
    DmlTarget dmlTarget;
    try {
      // Analyze the original before normalization or comment removal can discard executable text.
      plan = FederationDmlPlan.parse(sql);
      // Native SQL retains the driver's identifier and alias casing; Calcite uses its own catalog.
      normalizedSql =
          plan.calcite() ? FederationSqlAnalysisUtils.normalizeQualifiedIdentifiers(sql) : sql;
      JdbcDataSourceDefinition resolvedDataSource = resolveDataSource(dataSourceId, catalogCode);
      requireWritableDataSource(resolvedDataSource);
      dmlTarget = dmlProcessor.resolve(resolvedDataSource, plan.references());
      requireWritableDataSource(dmlTarget.dataSource());
    } catch (FederationSqlWriteException failure) {
      auditWriteRejection(catalogCode, sql, admissionStartedAt, failure);
      throw failure;
    }
    if (plan.calcite()) {
      return executeCalciteUpdate(catalogCode, normalizedSql, request, dmlTarget, plan);
    }
    SimpleDataSource simpleDataSource =
        dataSourceService.requireSimpleDataSource(
            requireValue(dmlTarget.dataSource().getId(), "数据源ID不能为空"));
    String defaultSchema = resolveDefaultSchema(request.defaultSchema(),
        dmlTarget.dataSource().getCode(), List.of(dmlTarget.dataSource()));
    FederationDmlPlan nativePlan = FederationDmlPlan.parse(plan.qualifiedSql(defaultSchema));
    String pushedSql = null;
    long startedAt = System.nanoTime();
    int affectedRows;
    try (FederationActiveQueryRegistry.TrackedExecution tracked =
            activeQueryRegistry.start(
                request.executionId(),
                catalogCode,
                FederationQueryModels.SqlExecutionMode.NATIVE,
                normalizedSql);
        Connection connection = simpleDataSource.getConnection();
        var ownership =
            Objects.requireNonNull(
                writeOwnership.openNative(connection, nativePlan, dmlTarget.dataSource().getCode()))) {
      pushedSql = nativePlan.nativeSql(dmlTarget.dataSource().getCode(),
          connection.getMetaData().getIdentifierQuoteString());
      LOGGER.debug("DML 下推到物理数据源 [{}]: {}", dmlTarget.dataSource().getCode(), pushedSql);
      try (PreparedStatement statement = connection.prepareStatement(pushedSql);
          AutoCloseable ignored =
              ActiveSqlStatementRegistry.attach(tracked.executionId(), statement)) {
        statement.setQueryTimeout(DDL_DML_STATEMENT_TIMEOUT_SECONDS);
        bindParameters(statement, request.parameters());
        ownership.beforeExecution();
        affectedRows = statement.executeUpdate();
        ownership.completed();
      } catch (Exception ex) {
        if (ex instanceof SQLException sqlEx) {
          throw sqlEx;
        }
        if (ex instanceof RuntimeException runtimeEx) {
          throw runtimeEx;
        }
        throw new SQLException(ex.getMessage(), ex);
      }
    } catch (FederationSqlWriteException failure) {
      auditWriteRejection(catalogCode, normalizedSql, startedAt, failure);
      throw failure;
    } catch (SQLException ex) {
      long elapsed = FederationSqlAuditor.toElapsedMs(startedAt);
      SqlDiagnostic diagnostic =
          SqlDiagnosticExtractor.fromThrowable(
              ex,
              normalizedSql,
              SqlDiagnostic.Stage.EXECUTION,
              pushedSql == null ? List.of() : List.of(pushedSql),
              false,
              ActiveSqlStatementRegistry.isCancelled(request.executionId()));
      sqlAuditor.persist(
          catalogCode,
          normalizedSql,
          diagnostic.stage() == SqlDiagnostic.Stage.CANCELLED ? "CANCELLED" : "FAILED",
          elapsed,
          null,
          "DML 执行失败 - 目标数据源: " + dmlTarget.dataSource().getCode(),
          diagnostic.detail());
      throw new SqlExecutionDiagnosticException("DML 执行失败: " + diagnostic.detail(), diagnostic, ex);
    }
    long elapsed = FederationSqlAuditor.toElapsedMs(startedAt);
    sqlAuditor.persist(
        catalogCode,
        normalizedSql,
        "SUCCESS",
        elapsed,
        (long) affectedRows,
        "DML 直接下推到物理数据源: " + dmlTarget.dataSource().getCode(),
        null);
    return new FederationQueryModels.SqlUpdateResult(
        catalogCode, dmlTarget.dataSource().getCode(), affectedRows, elapsed, pushedSql);
  }

  private void auditWriteRejection(
      String catalogCode, String sql, long startedAt, FederationSqlWriteException failure) {
    try {
      sqlAuditor.persist(
          catalogCode,
          sql,
          "FAILED",
          FederationSqlAuditor.toElapsedMs(startedAt),
          null,
          "SQL write admission rejected",
          failure.errorCode().name());
    } catch (RuntimeException auditFailure) {
      // Preserve the safe public rejection; internal audit diagnostics may contain SQL values.
      failure.addSuppressed(auditFailure);
      LOGGER.error("SQL write rejection audit could not be persisted", auditFailure);
    }
  }

  private FederationQueryModels.SqlUpdateResult executeCalciteUpdate(
      final String catalogCode,
      final String auditSql,
      final FederationQueryModels.SqlConsoleRequest request,
      final DmlTarget target,
      final FederationDmlPlan original) {
    JdbcDataSourceDefinition dataSource = target.dataSource();
    String targetCode = requireValue(dataSource.getCode(), "数据源编码不能为空");
    long startedAt = System.nanoTime();
    String defaultSchema =
        resolveDefaultSchema(request.defaultSchema(), targetCode, List.of(dataSource));
    String preparedSql;
    try {
      preparedSql =
          FederationSqlAnalysisUtils.stripLeadingComments(original.calciteSql(defaultSchema));
    } catch (FederationSqlWriteException failure) {
      auditWriteRejection(catalogCode, auditSql, startedAt, failure);
      throw failure;
    }
    CalciteUpdateResult result;
    Map<String, Set<String>> requestedCatalogs =
        FederationSqlAnalysisUtils.requestedCatalogs(
            preparedSql,
            request.defaultSchema(),
            targetCode,
            List.of(targetCode));
    try (FederationActiveQueryRegistry.TrackedExecution tracked =
            activeQueryRegistry.start(
                request.executionId(),
                catalogCode,
                FederationQueryModels.SqlExecutionMode.FEDERATION,
                auditSql);
        var assembly =
            catalogAssembler.assembleForWrite(targetCode, List.of(dataSource), requestedCatalogs);
        var ownership =
            Objects.requireNonNull(writeOwnership.openCalcite(assembly, original, targetCode))) {
      result =
          queryEngine.executeUpdate(
              new CalciteUpdateRequest(
                  preparedSql,
                  defaultSchema,
                  DDL_DML_STATEMENT_TIMEOUT_SECONDS * 1_000,
                  request.parameters(),
                  tracked.executionId()),
              ownership);
      ownership.requireVerified();
    } catch (FederationSqlWriteException failure) {
      auditWriteRejection(catalogCode, auditSql, startedAt, failure);
      throw failure;
    } catch (IllegalArgumentException | IllegalStateException ex) {
      sqlAuditor.persist(
          catalogCode,
          auditSql,
          "FAILED",
          FederationSqlAuditor.toElapsedMs(startedAt),
          null,
          "Calcite DML 执行失败 - 目标数据源: " + targetCode,
          FederationSqlAuditor.resolveMessage(ex));
      throw ex;
    }
    String pushedSql = result.pushedSqls().isEmpty() ? preparedSql : result.pushedSqls().get(0);
    sqlAuditor.persist(
        catalogCode,
        auditSql,
        "SUCCESS",
        result.executionTimeMs(),
        (long) result.affectedRows(),
        "DML 经 Calcite 下推到物理数据源: " + targetCode,
        null);
    return new FederationQueryModels.SqlUpdateResult(
        catalogCode, targetCode, result.affectedRows(), result.executionTimeMs(), pushedSql);
  }

  /** {@inheritDoc} */
  @Override
  public FederationQueryModels.SqlUpdateResult executeDdl(
      final FederationQueryModels.SqlConsoleRequest request) {
    return executeDdl((String) null, request);
  }

  /** {@inheritDoc} */
  @Override
  public FederationQueryModels.SqlUpdateResult executeDdl(
      final String dataSourceId, final FederationQueryModels.SqlConsoleRequest rawRequest) {
    FederationQueryModels.SqlConsoleRequest request = resolveNamedParameters(rawRequest);
    if (request == null) {
      throw new IllegalArgumentException("数据源编码不能为空");
    }
    String catalogCode = requireValue(request.catalogCode(), "数据源编码不能为空");
    String sql = requireValue(request.sql(), "SQL 不能为空");
    if (sql.length() > FederationSqlAuditor.SQL_TEXT_MAX_LENGTH) {
      throw new IllegalArgumentException(
          "SQL 长度不能超过 " + FederationSqlAuditor.SQL_TEXT_MAX_LENGTH + " 个字符");
    }
    long admissionStartedAt = System.nanoTime();
    final FederationDdlPlan ddlPlan;
    final DdlTarget ddlTarget;
    final String pushedSql;
    try {
      ddlPlan = FederationDdlPlan.parse(sql);
      JdbcDataSourceDefinition resolvedDataSource = resolveDataSource(dataSourceId, catalogCode);
      requireWritableDataSource(resolvedDataSource);
      ddlTarget = ddlProcessor.resolve(resolvedDataSource, ddlPlan);
      requireWritableDataSource(ddlTarget.dataSource());
      pushedSql = ddlPlan.nativeSql(ddlTarget.dataSource().getCode());
    } catch (FederationSqlWriteException failure) {
      auditWriteRejection(catalogCode, sql, admissionStartedAt, failure);
      throw failure;
    }
    SimpleDataSource simpleDataSource =
        dataSourceService.requireSimpleDataSource(
            requireValue(ddlTarget.dataSource().getId(), "数据源ID不能为空"));
    LOGGER.debug("DDL 下推到物理数据源 [{}]: {}", ddlTarget.dataSource().getCode(), pushedSql);
    long startedAt = System.nanoTime();
    List<Object> params = request.parameters();
    boolean hasParams = params != null && !params.isEmpty();
    int result;
    try (FederationActiveQueryRegistry.TrackedExecution tracked =
            activeQueryRegistry.start(
                request.executionId(),
                catalogCode,
                FederationQueryModels.SqlExecutionMode.NATIVE,
                sql);
        Connection connection = simpleDataSource.getConnection();
        var ownership =
            Objects.requireNonNull(
                writeOwnership.openNative(connection, ddlPlan, ddlTarget.dataSource().getCode()))) {
      if (hasParams) {
        try (PreparedStatement ps = connection.prepareStatement(pushedSql);
            AutoCloseable ignored =
                ActiveSqlStatementRegistry.attach(tracked.executionId(), ps)) {
          ps.setQueryTimeout(DDL_DML_STATEMENT_TIMEOUT_SECONDS);
          bindParameters(ps, params);
          ownership.beforeExecution();
          result = ps.executeUpdate();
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
        try (Statement statement = connection.createStatement();
            AutoCloseable ignored =
                ActiveSqlStatementRegistry.attach(tracked.executionId(), statement)) {
          statement.setQueryTimeout(DDL_DML_STATEMENT_TIMEOUT_SECONDS);
          ownership.beforeExecution();
          result = statement.executeUpdate(pushedSql);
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
      ownership.completed();
    } catch (FederationSqlWriteException failure) {
      auditWriteRejection(catalogCode, sql, startedAt, failure);
      throw failure;
    } catch (SQLException ex) {
      long elapsed = FederationSqlAuditor.toElapsedMs(startedAt);
      SqlDiagnostic diagnostic =
          SqlDiagnosticExtractor.fromThrowable(
              ex,
              sql,
              SqlDiagnostic.Stage.EXECUTION,
              List.of(pushedSql),
              false,
              ActiveSqlStatementRegistry.isCancelled(request.executionId()));
      sqlAuditor.persist(
          catalogCode,
          sql,
          diagnostic.stage() == SqlDiagnostic.Stage.CANCELLED ? "CANCELLED" : "FAILED",
          elapsed,
          null,
          "DDL 执行失败 - 目标数据源: " + ddlTarget.dataSource().getCode(),
          diagnostic.detail());
      throw new SqlExecutionDiagnosticException("DDL 执行失败: " + diagnostic.detail(), diagnostic, ex);
    }
    long elapsed = FederationSqlAuditor.toElapsedMs(startedAt);
    sqlAuditor.persist(
        catalogCode,
        sql,
        "SUCCESS",
        elapsed,
        (long) result,
        "DDL 直接下推到物理数据源: " + ddlTarget.dataSource().getCode(),
        null);
    return new FederationQueryModels.SqlUpdateResult(
        catalogCode, ddlTarget.dataSource().getCode(), result, elapsed, pushedSql);
  }

  // ------------------------------------------------------------------
  // Smart execute — auto-detect SQL type and dispatch
  // ------------------------------------------------------------------

  /** {@inheritDoc} */
  @Override
  public FederationQueryModels.SqlExecuteResult smartExecute(
      final FederationQueryModels.SqlConsoleRequest request) {
    String sql = requireValue(request == null ? null : request.sql(), "SQL 不能为空");
    String trimmed = sql.strip();
    String classificationSql = FederationSqlAnalysisUtils.stripLeadingComments(trimmed);

    if (SMART_FLUSH_CACHE_PATTERN.matcher(classificationSql).matches()) {
      long metadataEntries = metadataCacheService.flushAll();
      long schemaEntries = catalogAssembler.flushSchemaCache();
      return FederationQueryModels.SqlExecuteResult.flushCache(
          "缓存已刷新，元数据缓存清除 " + metadataEntries + " 条，Calcite Schema 缓存清除 " + schemaEntries + " 条");
    }
    if (FederationDdlStatementProcessor.DDL_PREFIX_PATTERN.matcher(classificationSql).lookingAt()) {
      return FederationQueryModels.SqlExecuteResult.ddl(executeDdl(request));
    }
    if (SMART_DML_PATTERN.matcher(classificationSql).lookingAt()) {
      return FederationQueryModels.SqlExecuteResult.dml(executeUpdate(request));
    }
    return FederationQueryModels.SqlExecuteResult.query(execute(request));
  }

  /** {@inheritDoc} */
  @Override
  public boolean cancel(final String executionId) {
    return activeQueryRegistry.cancel(executionId);
  }

  /** {@inheritDoc} */
  @Override
  public List<FederationQueryModels.ActiveSqlExecution> listActiveQueries() {
    return activeQueryRegistry.listActive();
  }

  /** {@inheritDoc} */
  @Override
  public List<FederationQueryModels.SqlHistoryItem> recentHistory(final int limit) {
    int bounded = Math.max(1, Math.min(limit <= 0 ? 50 : limit, 200));
    Map<String, String> filters = new LinkedHashMap<>();
    String principal = currentPrincipal();
    if (!isAdministrator() && principal != null) {
      filters.put("executedBy", "equals:" + principal);
    }
    var page =
        auditService.limit(
            filters, PageRequest.of(0, bounded, Sort.by(Sort.Direction.DESC, "executedAt")));
    return page.getContent().stream()
        .map(
            item ->
                new FederationQueryModels.SqlHistoryItem(
                    item.getId(),
                    item.getCatalogCode(),
                    item.getStatus(),
                    item.getExecutionTimeMs(),
                    item.getResultRows(),
                    item.getExecutedAt(),
                    item.getQueryText(),
                    item.getPushdownSummary(),
                    item.getErrorMessage()))
        .toList();
  }

  // ------------------------------------------------------------------
  // Native passthrough execution (single physical datasource)
  // ------------------------------------------------------------------

  private FederationQueryModels.SqlExplainResult explainNative(
      final FederationQueryModels.SqlConsoleRequest request) {
    String catalogCode = requireValue(request == null ? null : request.catalogCode(), "数据源编码不能为空");
    String sql = requireValue(request == null ? null : request.sql(), "SQL 不能为空");
    if (sql.length() > FederationSqlAuditor.SQL_TEXT_MAX_LENGTH) {
      throw new IllegalArgumentException(
          "SQL 长度不能超过 " + FederationSqlAuditor.SQL_TEXT_MAX_LENGTH + " 个字符");
    }
    String cleanSql = trimTrailingSemicolons(sql);
    validateNativeReadOnlySql(cleanSql);
    JdbcDataSourceDefinition dataSource = resolveDataSource(catalogCode);
    ResolvedPolicy policy = resolvePolicy(dataSource);
    int effectiveMaxRows = resolveEffectiveMaxRows(policy, request);
    String explainSql =
        cleanSql.toUpperCase(Locale.ROOT).startsWith("EXPLAIN ")
            ? cleanSql
            : "EXPLAIN " + cleanSql;
    SimpleDataSource simpleDataSource =
        dataSourceService.requireSimpleDataSource(requireValue(dataSource.getId(), "数据源ID不能为空"));
    try (FederationActiveQueryRegistry.TrackedExecution tracked =
            activeQueryRegistry.start(
                request.executionId(),
                catalogCode,
                FederationQueryModels.SqlExecutionMode.NATIVE,
                cleanSql);
        Connection connection = simpleDataSource.getConnection()) {
      boolean previousReadOnly = applyConnectionReadOnly(connection);
      try {
        applyNativeDefaultSchema(connection, request.defaultSchema());
        String planText =
            executeNativePlanQuery(
                connection,
                explainSql,
                request.parameters(),
                policy.timeoutMs(),
                tracked.executionId());
        return new FederationQueryModels.SqlExplainResult(
            dataSource.getCode(),
            policy.code(),
            effectiveMaxRows,
            policy.timeoutMs(),
            policy.allowCrossSourceJoin(),
            false,
            List.of(dataSource.getCode()),
            planText,
            List.of(cleanSql),
            "原生直通执行计划 - 目标数据源: " + dataSource.getCode(),
            false,
            0L,
            1,
            List.of("NativePassthrough"),
            false);
      } finally {
        restoreConnectionReadOnly(connection, previousReadOnly);
      }
    } catch (SQLException ex) {
      SqlDiagnostic diagnostic =
          SqlDiagnosticExtractor.fromThrowable(
              ex,
              cleanSql,
              SqlDiagnostic.Stage.VALIDATE,
              List.of(explainSql),
              false,
              ActiveSqlStatementRegistry.isCancelled(request.executionId()));
      throw new SqlExecutionDiagnosticException(
          "原生执行计划生成失败: " + diagnostic.detail(), diagnostic, ex);
    }
  }

  private FederationQueryModels.SqlQueryResult executeNative(
      final String dataSourceId, final FederationQueryModels.SqlConsoleRequest request) {
    long startedAt = System.nanoTime();
    String catalogCode = trimToNull(request == null ? null : request.catalogCode());
    String rawSql = trimToNull(request == null ? null : request.sql());
    JdbcDataSourceDefinition dataSource = null;
    String cleanSql = rawSql == null ? null : trimTrailingSemicolons(rawSql);
    try (FederationActiveQueryRegistry.TrackedExecution tracked =
        activeQueryRegistry.start(
            request == null ? null : request.executionId(),
            catalogCode,
            FederationQueryModels.SqlExecutionMode.NATIVE,
            rawSql)) {
      catalogCode = requireValue(catalogCode, "数据源编码不能为空");
      cleanSql = trimTrailingSemicolons(requireValue(rawSql, "SQL 不能为空"));
      if (cleanSql.length() > FederationSqlAuditor.SQL_TEXT_MAX_LENGTH) {
        throw new IllegalArgumentException(
            "SQL 长度不能超过 " + FederationSqlAuditor.SQL_TEXT_MAX_LENGTH + " 个字符");
      }
      validateNativeReadOnlySql(cleanSql);
      dataSource = resolveDataSource(dataSourceId, catalogCode);
      ResolvedPolicy policy = resolvePolicy(dataSource);
      int effectiveMaxRows = resolveEffectiveMaxRows(policy, request);
      SimpleDataSource simpleDataSource =
          dataSourceService.requireSimpleDataSource(requireValue(dataSource.getId(), "数据源ID不能为空"));
      try (Connection connection = simpleDataSource.getConnection()) {
        boolean previousReadOnly = applyConnectionReadOnly(connection);
        try {
          applyNativeDefaultSchema(connection, request.defaultSchema());
          long execStart = System.nanoTime();
          List<Object> params = request.parameters();
          boolean hasParams = params != null && !params.isEmpty();
          NativeExtractedRows extracted;
          if (hasParams) {
            try (PreparedStatement ps = connection.prepareStatement(cleanSql);
                AutoCloseable ignored =
                    ActiveSqlStatementRegistry.attach(tracked.executionId(), ps)) {
              ps.setQueryTimeout(toTimeoutSeconds(policy.timeoutMs()));
              ps.setMaxRows(effectiveMaxRows == Integer.MAX_VALUE ? Integer.MAX_VALUE : effectiveMaxRows + 1);
              bindParameters(ps, params);
              try (ResultSet rs = ps.executeQuery()) {
                extracted = extractNativeRows(rs, effectiveMaxRows);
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
                    ActiveSqlStatementRegistry.attach(tracked.executionId(), st)) {
              st.setQueryTimeout(toTimeoutSeconds(policy.timeoutMs()));
              st.setMaxRows(effectiveMaxRows == Integer.MAX_VALUE ? Integer.MAX_VALUE : effectiveMaxRows + 1);
              try (ResultSet rs = st.executeQuery(cleanSql)) {
                extracted = extractNativeRows(rs, effectiveMaxRows);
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
          long elapsed = FederationSqlAuditor.toElapsedMs(execStart);
          String pushdownSummary = "原生直通执行 - 目标数据源: " + dataSource.getCode();
          FederationQueryModels.SqlQueryResult response =
              new FederationQueryModels.SqlQueryResult(
                  dataSource.getCode(),
                  policy.code(),
                  effectiveMaxRows,
                  policy.timeoutMs(),
                  policy.allowCrossSourceJoin(),
                  false,
                  List.of(dataSource.getCode()),
                  extracted.columns(),
                  extracted.rows(),
                  extracted.truncated(),
                  extracted.returnedRows(),
                  elapsed,
                  "Native Passthrough (" + dataSource.getCode() + ")",
                  List.of(cleanSql),
                  pushdownSummary,
                  false,
                  0L,
                  1,
                  List.of("NativePassthrough"),
                  false);
          sqlAuditor.persist(
              dataSource.getCode(),
              cleanSql,
              "SUCCESS",
              elapsed,
              extracted.returnedRows(),
              pushdownSummary,
              null);
          return response;
        } finally {
          restoreConnectionReadOnly(connection, previousReadOnly);
        }
      } catch (SQLException ex) {
        SqlDiagnostic diagnostic =
            SqlDiagnosticExtractor.fromThrowable(
                ex,
                cleanSql,
                SqlDiagnostic.Stage.EXECUTION,
                List.of(cleanSql),
                false,
                tracked.isCancelled());
        SqlExecutionDiagnosticException wrapped =
            new SqlExecutionDiagnosticException(
                "原生 SQL 执行失败: " + diagnostic.detail(), diagnostic, ex);
        String status =
            diagnostic.stage() == SqlDiagnostic.Stage.CANCELLED ? "CANCELLED" : "FAILED";
        throw sqlAuditor.recordFailure(
            wrapped,
            dataSource.getCode(),
            cleanSql,
            startedAt,
            status,
            "原生直通执行失败 - 目标数据源: " + dataSource.getCode());
      }
    } catch (IllegalArgumentException | PolicyViolationException ex) {
      throw sqlAuditor.recordFailure(ex, catalogCode, cleanSql, startedAt, "REJECTED", null);
    } catch (SqlExecutionDiagnosticException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      SqlDiagnostic diagnostic =
          SqlDiagnosticExtractor.fromThrowable(
              ex, cleanSql, SqlDiagnostic.Stage.EXECUTION, List.of(), false, false);
      SqlExecutionDiagnosticException wrapped =
          new SqlExecutionDiagnosticException("原生 SQL 执行失败: " + diagnostic.detail(), diagnostic, ex);
      throw sqlAuditor.recordFailure(wrapped, catalogCode, cleanSql, startedAt, "FAILED", null);
    }
  }

  private static void validateNativeReadOnlySql(final String sql) {
    String stripped = FederationSqlAnalysisUtils.stripLeadingComments(sql).strip();
    if (NATIVE_FORBIDDEN_WRITE_PATTERN.matcher(stripped).lookingAt()) {
      SqlDiagnostic diagnostic =
          new SqlDiagnostic(
              SqlDiagnostic.Stage.PARSE,
              "SQL_READ_ONLY_REQUIRED",
              "dna.sql.error.parse",
              "仅支持只读查询 SQL",
              1,
              1,
              1,
              Math.min(stripped.length(), 20),
              "42000",
              null,
              List.of(),
              "只读查询通道不接受写操作或管理语句；写操作请通过智能执行并确保已满足写权限和所有权边界。");
      throw new SqlParseDiagnosticException("仅支持只读查询 SQL", diagnostic);
    }
  }

  private static String executeNativePlanQuery(
      final Connection connection,
      final String explainSql,
      final List<Object> parameters,
      final int timeoutMs,
      final String executionId)
      throws SQLException {
    boolean hasParams = parameters != null && !parameters.isEmpty();
    if (hasParams) {
      try (PreparedStatement ps = connection.prepareStatement(explainSql);
          AutoCloseable ignored = ActiveSqlStatementRegistry.attach(executionId, ps)) {
        ps.setQueryTimeout(toTimeoutSeconds(timeoutMs));
        bindParameters(ps, parameters);
        try (ResultSet rs = ps.executeQuery()) {
          return readPlanText(rs);
        }
      } catch (Exception ex) {
        if (ex instanceof SQLException sqlEx) {
          throw sqlEx;
        }
        throw new SQLException(ex.getMessage(), ex);
      }
    }
    try (Statement st = connection.createStatement();
        AutoCloseable ignored = ActiveSqlStatementRegistry.attach(executionId, st)) {
      st.setQueryTimeout(toTimeoutSeconds(timeoutMs));
      try (ResultSet rs = st.executeQuery(explainSql)) {
        return readPlanText(rs);
      }
    } catch (Exception ex) {
      if (ex instanceof SQLException sqlEx) {
        throw sqlEx;
      }
      throw new SQLException(ex.getMessage(), ex);
    }
  }

  private static String readPlanText(final ResultSet rs) throws SQLException {
    ResultSetMetaData meta = rs.getMetaData();
    int cols = meta.getColumnCount();
    StringBuilder out = new StringBuilder();
    boolean first = true;
    while (rs.next()) {
      if (!first) {
        out.append('\n');
      }
      first = false;
      for (int i = 1; i <= cols; i++) {
        if (i > 1) {
          out.append('\t');
        }
        Object val = rs.getObject(i);
        if (val != null) {
          out.append(val);
        }
      }
    }
    return out.toString().trim();
  }

  private static NativeExtractedRows extractNativeRows(final ResultSet rs, final int maxRows)
      throws SQLException {
    ResultSetMetaData meta = rs.getMetaData();
    int count = meta.getColumnCount();
    List<FederationQueryModels.SqlColumn> columns = new ArrayList<>(count);
    for (int i = 1; i <= count; i++) {
      String label = trimToNull(meta.getColumnLabel(i));
      columns.add(
          new FederationQueryModels.SqlColumn(
              label == null ? meta.getColumnName(i) : label,
              trimToNull(meta.getColumnTypeName(i)),
              meta.getColumnType(i)));
    }
    List<List<Object>> rows = new ArrayList<>();
    long returned = 0;
    boolean truncated = false;
    while (rs.next()) {
      if (returned == maxRows) {
        truncated = true;
        break;
      }
      List<Object> row = new ArrayList<>(count);
      for (int i = 1; i <= count; i++) {
        row.add(normalizeNativeCell(rs.getObject(i)));
      }
      rows.add(Collections.unmodifiableList(row));
      returned++;
    }
    return new NativeExtractedRows(List.copyOf(columns), rows, truncated, returned);
  }

  private static Object normalizeNativeCell(final Object value) throws SQLException {
    if (value == null) {
      return null;
    }
    if (value instanceof Timestamp
        || value instanceof java.sql.Date
        || value instanceof Time
        || value instanceof java.util.Date
        || value instanceof LocalDate
        || value instanceof LocalTime
        || value instanceof LocalDateTime
        || value instanceof OffsetDateTime
        || value instanceof Instant) {
      return value.toString();
    }
    if (value instanceof Clob clob) {
      long len = Math.min(clob.length(), NATIVE_LOB_PREVIEW_LENGTH);
      return clob.getSubString(1, (int) len);
    }
    if (value instanceof Blob blob) {
      long len = Math.min(blob.length(), NATIVE_LOB_PREVIEW_LENGTH);
      return Base64.getEncoder().encodeToString(blob.getBytes(1, (int) len));
    }
    if (value instanceof java.sql.Array sqlArray) {
      Object arr = sqlArray.getArray();
      if (arr == null) {
        return null;
      }
      int len = Array.getLength(arr);
      List<Object> list = new ArrayList<>(len);
      for (int i = 0; i < len; i++) {
        list.add(normalizeNativeCell(Array.get(arr, i)));
      }
      return Collections.unmodifiableList(list);
    }
    if (value instanceof byte[] bytes) {
      return Base64.getEncoder().encodeToString(bytes);
    }
    if (value instanceof String || value instanceof Number || value instanceof Boolean) {
      return value;
    }
    return value.toString();
  }

  private static boolean applyConnectionReadOnly(final Connection connection) {
    try {
      boolean previous = connection.isReadOnly();
      if (!previous) {
        connection.setReadOnly(true);
      }
      return previous;
    } catch (SQLException | RuntimeException ignored) {
      return false;
    }
  }

  private static void restoreConnectionReadOnly(
      final Connection connection, final boolean previous) {
    try {
      if (connection.isReadOnly() != previous) {
        connection.setReadOnly(previous);
      }
    } catch (SQLException | RuntimeException ignored) {
      // Ignore drivers that disallow toggling readOnly on close.
    }
  }

  private static void applyNativeDefaultSchema(
      final Connection connection, final String requestedSchema) {
    String schema = trimToNull(requestedSchema);
    if (schema == null) {
      return;
    }
    try {
      connection.setSchema(schema);
    } catch (SQLException | AbstractMethodError | RuntimeException ignored) {
      try {
        connection.setCatalog(schema);
      } catch (SQLException | AbstractMethodError | RuntimeException alsoIgnored) {
        // Best-effort schema switch; some drivers ignore setSchema/setCatalog.
      }
    }
  }

  private static FederationQueryModels.SqlConsoleRequest resolveNamedParameters(
      final FederationQueryModels.SqlConsoleRequest request) {
    if (request == null || request.namedParameters() == null || request.namedParameters().isEmpty()) {
      return request;
    }
    FederationSqlParameterResolver.ResolvedSql resolved =
        FederationSqlParameterResolver.resolve(
            request.sql(), request.parameters(), request.namedParameters());
    return new FederationQueryModels.SqlConsoleRequest(
        request.catalogCode(),
        resolved.sql(),
        request.defaultSchema(),
        resolved.parameters(),
        request.maxRows(),
        request.executionMode(),
        request.executionId(),
        null);
  }

  private static int resolveEffectiveMaxRows(
      final ResolvedPolicy policy, final FederationQueryModels.SqlConsoleRequest request) {
    int effective = policy.maxRows();
    if (request != null && request.maxRows() != null && request.maxRows() > 0) {
      effective = Math.min(effective, request.maxRows());
    }
    return effective;
  }

  private static int toTimeoutSeconds(final int timeoutMs) {
    return Math.max(1, (int) Math.ceil(timeoutMs / 1000.0d));
  }

  private static String trimTrailingSemicolons(final String sql) {
    String result = sql.trim();
    while (result.endsWith(";")) {
      result = result.substring(0, result.length() - 1).trim();
    }
    return result;
  }

  private static String currentPrincipal() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    return auth == null ? null : trimToNull(auth.getName());
  }

  private static boolean isAdministrator() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    return auth != null
        && auth.getAuthorities().stream()
            .anyMatch(granted -> "ROLE_Administrator".equals(granted.getAuthority()));
  }

  private record NativeExtractedRows(
      List<FederationQueryModels.SqlColumn> columns,
      List<List<Object>> rows,
      boolean truncated,
      long returnedRows) {}

  // ------------------------------------------------------------------
  // Internal helpers
  // ------------------------------------------------------------------

  private PreparedExecution prepare(
      final String dataSourceId,
      final FederationQueryModels.SqlConsoleRequest request,
      final String executionId) {
    if (request == null) {
      throw new IllegalArgumentException("数据源编码不能为空");
    }
    String catalogCode = requireValue(request.catalogCode(), "数据源编码不能为空");
    String sql = requireValue(request.sql(), "SQL 不能为空");
    if (sql.length() > FederationSqlAuditor.SQL_TEXT_MAX_LENGTH) {
      throw new IllegalArgumentException(
          "SQL 长度不能超过 " + FederationSqlAuditor.SQL_TEXT_MAX_LENGTH + " 个字符");
    }
    String normalizedSql = FederationSqlAnalysisUtils.normalizeQualifiedIdentifiers(sql);
    JdbcDataSourceDefinition resolvedDataSource = resolveDataSource(dataSourceId, catalogCode);
    ResolvedPolicy policy = resolvePolicy(resolvedDataSource);
    List<JdbcDataSourceDefinition> queryDataSources =
        resolveQueryDataSources(resolvedDataSource, normalizedSql);
    FederationCalciteCatalogAssembler.FederationCalciteCatalogAssembly assembly =
        catalogAssembler.assemble(
            resolvedDataSource.getCode(),
            queryDataSources,
            FederationSqlAnalysisUtils.requestedCatalogs(
                normalizedSql,
                request.defaultSchema(),
                resolvedDataSource.getCode(),
                queryDataSources.stream().map(JdbcDataSourceDefinition::getCode).toList()));
    try {
      int effectiveMaxRows = resolveEffectiveMaxRows(policy, request);
      CalciteQueryRequest queryRequest =
          new CalciteQueryRequest(
              normalizedSql,
              resolveDefaultSchema(
                  request.defaultSchema(),
                  resolvedDataSource.getCode(),
                  queryDataSources),
              effectiveMaxRows,
              policy.timeoutMs(),
              request.parameters(),
              executionId);
      CalciteQueryAnalysis analysis =
          queryEngine.explain(queryRequest, assembly.schemaConfigurer());
      List<String> dataSources =
          FederationSqlAnalysisUtils.extractUsedDataSources(
              analysis.planText(), assembly.physicalDataSourceCodes());
      boolean crossSourceJoin = dataSources.size() > 1;
      if (crossSourceJoin && !policy.allowCrossSourceJoin()) {
        throw new PolicyViolationException("当前查询策略禁止跨数据源 Join");
      }
      return new PreparedExecution(
          resolvedDataSource.getCode(),
          policy,
          assembly,
          queryRequest,
          analysis,
          dataSources,
          crossSourceJoin,
          FederationSqlAnalysisUtils.buildPushdownSummary(analysis, dataSources),
          assembly.schemaCacheHit(),
          assembly.schemaAssemblyTimeMs(),
          assembly.mountedDataSourceCount());
    } catch (RuntimeException ex) {
      assembly.close();
      throw ex;
    }
  }

  private JdbcDataSourceDefinition resolveDataSource(
      final String dataSourceId, final String catalogCode) {
    if (trimToNull(dataSourceId) == null) {
      return resolveDataSource(catalogCode);
    }
    JdbcDataSourceDefinition dataSource =
        dataSourceService
            .findActiveById(dataSourceId)
            .orElseThrow(() -> new PolicyViolationException("数据源不存在: " + dataSourceId));
    if (!Objects.equals(trimToNull(dataSource.getCode()), catalogCode)) {
      throw new IllegalArgumentException("数据源编码与已解析数据源不一致: " + catalogCode);
    }
    if (!Boolean.TRUE.equals(dataSource.getEnabled())) {
      throw new PolicyViolationException("数据源已禁用: " + catalogCode);
    }
    return dataSource;
  }

  private JdbcDataSourceDefinition resolveDataSource(final String catalogCode) {
    JdbcDataSourceDefinition dataSource =
        dataSourceService
            .findActiveByCode(catalogCode)
            .orElseThrow(() -> new PolicyViolationException("数据源不存在: " + catalogCode));
    if (!Boolean.TRUE.equals(dataSource.getEnabled())) {
      throw new PolicyViolationException("数据源已禁用: " + catalogCode);
    }
    return dataSource;
  }

  private static void requireWritableDataSource(final JdbcDataSourceDefinition dataSource) {
    if (dataSource != null && Boolean.TRUE.equals(dataSource.getReadOnly())) {
      throw new PolicyViolationException(
          "数据源已配置为只读保护模式，禁止执行 DML/DDL 写操作: " + dataSource.getCode());
    }
  }

  private ResolvedPolicy resolvePolicy(final JdbcDataSourceDefinition dataSource) {
    FederationQueryPolicy policy =
        policyRepository
            .findAllActiveByCatalogId(
                requireValue(dataSource == null ? null : dataSource.getId(), "数据源ID不能为空"))
            .stream()
            .filter(candidate -> Boolean.TRUE.equals(candidate.getEnabled()))
            .sorted(
                Comparator.comparing(
                        FederationQueryPolicy::getUpdatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(
                        FederationQueryPolicy::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(
                        FederationQueryPolicy::getCode, Comparator.nullsLast(String::compareTo)))
            .findFirst()
            .orElseThrow(
                () -> new PolicyViolationException("数据源未配置已启用的查询策略: " + dataSource.getCode()));
    if (!Boolean.TRUE.equals(policy.getAllowSqlConsole())) {
      throw new PolicyViolationException("当前查询策略未开放 SQL 控制台: " + policy.getCode());
    }
    Integer maxRows = policy.getMaxRows();
    if (maxRows == null || maxRows < 1) {
      throw new PolicyViolationException("查询策略未配置有效的最大返回行数: " + policy.getCode());
    }
    Integer timeoutMs = policy.getTimeoutMs();
    if (timeoutMs == null || timeoutMs < 1) {
      throw new PolicyViolationException("查询策略未配置有效的超时时间: " + policy.getCode());
    }
    return new ResolvedPolicy(
        requireValue(policy.getCode(), "查询策略编码不能为空"),
        maxRows,
        timeoutMs,
        Boolean.TRUE.equals(policy.getAllowCrossSourceJoin()));
  }

  private List<JdbcDataSourceDefinition> resolveQueryDataSources(
      final JdbcDataSourceDefinition selectedDataSource, final String sql) {
    TableReferenceSummary references = FederationSqlAnalysisUtils.collectTableReferences(sql);
    if (!references.hasTableReferences()) {
      return List.of();
    }
    List<JdbcDataSourceDefinition> enabledDataSources = dataSourceService.listEnabledDefinitions();
    LinkedHashMap<String, JdbcDataSourceDefinition> dataSourcesByCode = new LinkedHashMap<>();
    enabledDataSources.forEach(
        definition -> {
          String code = trimToNull(definition == null ? null : definition.getCode());
          if (code != null) {
            dataSourcesByCode.putIfAbsent(code.toLowerCase(Locale.ROOT), definition);
          }
        });
    LinkedHashMap<String, JdbcDataSourceDefinition> resolved = new LinkedHashMap<>();
    boolean includeSelectedDataSource = false;
    for (List<String> identifier : references.identifiers()) {
      if (identifier.size() < 2) {
        includeSelectedDataSource = true;
        continue;
      }
      JdbcDataSourceDefinition explicitDataSource =
          dataSourcesByCode.get(identifier.get(0).toLowerCase(Locale.ROOT));
      if (explicitDataSource != null) {
        resolved.putIfAbsent(explicitDataSource.getId(), explicitDataSource);
      } else {
        includeSelectedDataSource = true;
      }
    }
    if (includeSelectedDataSource) {
      LinkedHashMap<String, JdbcDataSourceDefinition> ordered = new LinkedHashMap<>();
      ordered.put(requireValue(selectedDataSource.getId(), "数据源ID不能为空"), selectedDataSource);
      resolved.values().forEach(definition -> ordered.putIfAbsent(definition.getId(), definition));
      return List.copyOf(ordered.values());
    }
    return List.copyOf(resolved.values());
  }

  private static String resolveDefaultSchema(
      final String requestedDefaultSchema,
      final String selectedCatalogCode,
      final List<JdbcDataSourceDefinition> mountedDataSources) {
    String explicit = trimToNull(requestedDefaultSchema);
    if (explicit != null) {
      return explicit;
    }
    if (mountedDataSources == null || mountedDataSources.isEmpty()) {
      return null;
    }
    return mountedDataSources.stream()
            .map(JdbcDataSourceDefinition::getCode)
            .map(code -> trimToNull(code))
            .filter(Objects::nonNull)
            .anyMatch(code -> code.equals(selectedCatalogCode))
        ? selectedCatalogCode
        : null;
  }

  private RuntimeException auditFailureAndReturn(
      final RuntimeException exception,
      final FederationQueryModels.SqlConsoleRequest request,
      final PreparedExecution prepared,
      final long startedAt,
      final String status) {
    String catalogCode =
        prepared == null
            ? trimToNull(request == null ? null : request.catalogCode())
            : prepared.catalogCode();
    String sql =
        prepared == null
            ? trimToNull(request == null ? null : request.sql())
            : prepared.queryRequest().sql();
    String pushdownSummary = prepared == null ? null : prepared.pushdownSummary();
    return sqlAuditor.recordFailure(
        exception, catalogCode, sql, startedAt, status, pushdownSummary);
  }

  private static void closePreparedExecution(final PreparedExecution prepared) {
    if (prepared == null) {
      return;
    }
    prepared.close();
  }

  private static final class PolicyViolationException extends IllegalStateException
      implements SqlDiagnosticCarrier {

    private final SqlDiagnostic diagnostic;

    private PolicyViolationException(final String message) {
      super(message);
      this.diagnostic =
          new SqlDiagnostic(
              SqlDiagnostic.Stage.POLICY,
              "SQL_POLICY_VIOLATION",
              "dna.sql.error.policy",
              message,
              null,
              null,
              null,
              null,
              "42501",
              null,
              List.of(),
              "请前往「查询策略」页面检查该数据源是否启用了 SQL 控制台、跨源 Join、最大返回行数及超时配置。");
    }

    @Override
    public SqlDiagnostic diagnostic() {
      return diagnostic;
    }
  }

  private record ResolvedPolicy(
      String code, int maxRows, int timeoutMs, boolean allowCrossSourceJoin) {}

  private record PreparedExecution(
      String catalogCode,
      ResolvedPolicy policy,
      FederationCalciteCatalogAssembler.FederationCalciteCatalogAssembly assembly,
      CalciteQueryRequest queryRequest,
      CalciteQueryAnalysis analysis,
      List<String> dataSources,
      boolean crossSourceJoin,
      String pushdownSummary,
      boolean schemaCacheHit,
      long schemaAssemblyTimeMs,
      int mountedDataSourceCount)
      implements AutoCloseable {

    @Override
    public void close() {
      assembly.close();
    }
  }

  /**
   * Binds parameters to a prepared statement using {@code setObject}. If parameters is {@code null}
   * or empty, this is a no-op.
   */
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
}
