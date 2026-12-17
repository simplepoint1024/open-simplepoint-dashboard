package org.simplepoint.plugin.dna.federation.rest.controller;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.permission.DomainDataAuthorization;
import org.simplepoint.dna.http.DnaHttpErrors;
import org.simplepoint.plugin.dna.federation.api.constants.DnaFederationPaths;
import org.simplepoint.plugin.dna.federation.api.service.FederationSqlConsoleService;
import org.simplepoint.plugin.dna.federation.api.vo.FederationQueryModels;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Federation SQL console endpoints. */
@RestController
@RequestMapping({DnaFederationPaths.SQL_CONSOLE, DnaFederationPaths.PLATFORM_SQL_CONSOLE})
@DomainDataAuthorization
@Tag(name = "联邦 SQL 控制台", description = "用于执行和分析联邦/原生 SQL（支持 SELECT / DML / DDL / FLUSH CACHE / 取消 / 导出）")
public class FederationSqlConsoleController {

  private static final MediaType XLSX_MEDIA_TYPE =
      MediaType.parseMediaType(
          "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

  private final FederationSqlConsoleService service;

  private final ObjectMapper objectMapper;

  /**
   * Creates a federation SQL console controller.
   *
   * @param service SQL console service
   * @param objectMapper JSON serializer
   */
  public FederationSqlConsoleController(
      final FederationSqlConsoleService service, final ObjectMapper objectMapper) {
    this.service = service;
    this.objectMapper = objectMapper;
  }

  /** Independent capabilities mirror the authorities checked by the operation endpoints. */
  @GetMapping("/workbench-permissions")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('dna.federation.sql-console.view', "
          + "'dna.federation.sql-console.execute', 'dna.federation.sql-console.explain', "
          + "'dna.health.view')")
  @Operation(summary = "查询 SQL 工作台权限")
  public Response<?> workbenchPermissions(final Authentication authentication) {
    return Response.okay(
        Map.of(
            "canExecute", permitted(authentication, "dna.federation.sql-console.execute"),
            "canExplain", permitted(authentication, "dna.federation.sql-console.explain"),
            "canManageTemplates",
                permitted(authentication, "dna.federation.query-templates.create"),
            "canViewTemplates", permitted(authentication, "dna.federation.query-templates.view"),
            "canManageViews", permitted(authentication, "dna.federation.views.create")));
  }

  private boolean permitted(final Authentication authentication, final String authority) {
    return authentication != null
        && authentication.isAuthenticated()
        && authentication.getAuthorities().stream()
            .anyMatch(
                granted ->
                    "ROLE_Administrator".equals(granted.getAuthority())
                        || authority.equals(granted.getAuthority()));
  }

  /**
   * Explains a federation or native SQL query.
   *
   * @param request SQL console request
   * @return explain response
   */
  @PostMapping("/explain")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.sql-console.explain')")
  @Operation(summary = "查看执行计划", description = "生成联邦或原生只读 SQL 的执行计划和下推摘要")
  public Response<?> explain(@RequestBody final FederationQueryModels.SqlConsoleRequest request) {
    try {
      return Response.okay(service.explain(request));
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return DnaHttpErrors.sqlError(ex);
    }
  }

  /**
   * Executes a read-only federation or native SQL query.
   *
   * @param request SQL console request
   * @return query response
   */
  @PostMapping("/query")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.sql-console.execute')")
  @Operation(summary = "执行只读 SQL", description = "执行联邦或原生只读 SQL 并返回结果、执行计划和下推摘要")
  public Response<?> query(@RequestBody final FederationQueryModels.SqlConsoleRequest request) {
    try {
      return Response.okay(service.execute(request));
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return DnaHttpErrors.sqlError(ex);
    }
  }

  /**
   * Unified smart-execute endpoint. Automatically detects the SQL statement type (SELECT / DML /
   * DDL / FLUSH CACHE) and dispatches to the appropriate service method.
   *
   * @param request SQL console request
   * @return unified execution result with a type discriminator
   */
  @PostMapping("/execute")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.sql-console.execute')")
  @Operation(
      summary = "智能执行 SQL",
      description =
          "自动识别 SQL 类型并执行: SELECT → 联邦/原生查询, DML → Calcite/物理库下推, DDL → 物理库执行,"
              + " FLUSH CACHE → 清理缓存")
  public Response<?> execute(@RequestBody final FederationQueryModels.SqlConsoleRequest request) {
    try {
      return Response.okay(service.smartExecute(request));
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return DnaHttpErrors.sqlError(ex);
    }
  }

  /** Cancels an active SQL execution by its executionId. */
  @PostMapping({"/cancel/{executionId}", "/active-queries/{executionId}/kill"})
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.sql-console.execute')")
  @Operation(summary = "取消正在执行的 SQL", description = "根据 executionId 终止正在运行的数据库查询")
  public Response<?> cancel(@PathVariable("executionId") final String executionId) {
    try {
      boolean cancelled = service.cancel(executionId);
      return Response.okay(Map.of("executionId", executionId, "cancelled", cancelled));
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return DnaHttpErrors.badRequest(ex.getMessage());
    }
  }

  /** Lists currently active SQL executions visible to the caller. */
  @GetMapping("/active-queries")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('dna.federation.sql-console.view', "
          + "'dna.federation.sql-console.execute', 'dna.health.view')")
  @Operation(summary = "查询活跃执行任务", description = "返回当前用户（或管理员视角下的全部）运行中的 SQL 任务")
  public Response<?> activeQueries() {
    return Response.okay(service.listActiveQueries());
  }

  /** Returns the caller's recent SQL console execution history. */
  @GetMapping("/history")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('dna.federation.sql-console.view', "
          + "'dna.federation.sql-console.execute')")
  @Operation(summary = "查询个人最近 SQL 执行历史", description = "返回当前用户最近的 SQL 控制台执行记录")
  public Response<?> history(
      @RequestParam(value = "limit", defaultValue = "50") final int limit) {
    return Response.okay(service.recentHistory(limit));
  }

  /**
   * Exports query results in the requested format (CSV / JSON / SQL / XLSX).
   *
   * @param request export request with SQL console request fields and format
   * @return byte array download
   */
  @PostMapping("/export")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.sql-console.execute')")
  @Operation(summary = "导出查询结果", description = "执行查询并以 CSV / JSON / SQL / XLSX 格式导出结果")
  public ResponseEntity<byte[]> export(@RequestBody final ExportRequest request) {
    try {
      FederationQueryModels.SqlQueryResult result =
          service.execute(
              new FederationQueryModels.SqlConsoleRequest(
                  request.catalogCode(),
                  request.sql(),
                  request.defaultSchema(),
                  request.parameters(),
                  request.maxRows(),
                  request.executionMode(),
                  null,
                  request.namedParameters()));
      String format = request.format() == null ? "CSV" : request.format().trim().toUpperCase();
      return switch (format) {
        case "JSON" -> buildJsonExport(result);
        case "SQL" -> buildSqlInsertExport(result, request.tableName());
        case "XLSX" -> buildXlsxExport(result);
        default -> buildCsvExport(result);
      };
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return badRequestBytes(ex.getMessage());
    } catch (IOException ex) {
      throw new IllegalStateException("导出失败: " + ex.getMessage(), ex);
    }
  }

  private ResponseEntity<byte[]> buildCsvExport(final FederationQueryModels.SqlQueryResult result)
      throws IOException {
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    try (Writer writer = new OutputStreamWriter(baos, StandardCharsets.UTF_8)) {
      writer.write('\uFEFF');
      List<FederationQueryModels.SqlColumn> columns = result.columns();
      for (int i = 0; i < columns.size(); i++) {
        if (i > 0) {
          writer.write(',');
        }
        writeCsvField(writer, exportColumnName(columns, i));
      }
      writer.write('\n');
      for (List<Object> row : result.rows()) {
        for (int i = 0; i < row.size(); i++) {
          if (i > 0) {
            writer.write(',');
          }
          writeCsvField(writer, row.get(i) == null ? "" : String.valueOf(row.get(i)));
        }
        writer.write('\n');
      }
      writer.flush();
    }
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=export.csv")
        .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
        .body(baos.toByteArray());
  }

  private ResponseEntity<byte[]> buildJsonExport(final FederationQueryModels.SqlQueryResult result)
      throws IOException {
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    try (JsonGenerator generator = objectMapper.getFactory().createGenerator(baos)) {
      List<FederationQueryModels.SqlColumn> columns = result.columns();
      generator.writeStartArray();
      for (List<Object> row : result.rows()) {
        generator.writeStartObject();
        for (int i = 0; i < columns.size() && i < row.size(); i++) {
          generator.writeFieldName(exportColumnName(columns, i));
          generator.writeObject(row.get(i));
        }
        generator.writeEndObject();
      }
      generator.writeEndArray();
    }
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=export.json")
        .contentType(MediaType.APPLICATION_JSON)
        .body(baos.toByteArray());
  }

  private ResponseEntity<byte[]> buildSqlInsertExport(
      final FederationQueryModels.SqlQueryResult result, final String requestedTable)
      throws IOException {
    String table = trimToNull(requestedTable);
    String targetTable = table == null ? "export_table" : table;
    List<FederationQueryModels.SqlColumn> columns = result.columns();
    StringBuilder colClause = new StringBuilder();
    for (int i = 0; i < columns.size(); i++) {
      if (i > 0) {
        colClause.append(", ");
      }
      colClause.append('"').append(exportColumnName(columns, i).replace("\"", "\"\"")).append('"');
    }
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    try (Writer writer = new OutputStreamWriter(baos, StandardCharsets.UTF_8)) {
      for (List<Object> row : result.rows()) {
        writer.write("INSERT INTO ");
        writer.write(targetTable);
        writer.write(" (");
        writer.write(colClause.toString());
        writer.write(") VALUES (");
        for (int i = 0; i < columns.size(); i++) {
          if (i > 0) {
            writer.write(", ");
          }
          Object value = i < row.size() ? row.get(i) : null;
          writer.write(toSqlLiteral(value));
        }
        writer.write(");\n");
      }
      writer.flush();
    }
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=export.sql")
        .contentType(MediaType.parseMediaType("text/sql; charset=UTF-8"))
        .body(baos.toByteArray());
  }

  private ResponseEntity<byte[]> buildXlsxExport(final FederationQueryModels.SqlQueryResult result)
      throws IOException {
    List<FederationQueryModels.SqlColumn> columns = result.columns();
    List<String> headers = new ArrayList<>(columns.size());
    for (int i = 0; i < columns.size(); i++) {
      headers.add(exportColumnName(columns, i));
    }
    byte[] bytes = SimpleXlsxWriter.write(headers, result.rows());
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=export.xlsx")
        .contentType(XLSX_MEDIA_TYPE)
        .body(bytes);
  }

  private static String toSqlLiteral(final Object value) {
    if (value == null) {
      return "NULL";
    }
    if (value instanceof Number || value instanceof Boolean) {
      return String.valueOf(value);
    }
    return "'" + String.valueOf(value).replace("'", "''") + "'";
  }

  private static String exportColumnName(
      final List<FederationQueryModels.SqlColumn> columns, final int index) {
    if (columns == null || index < 0 || index >= columns.size()) {
      return "column_" + (index + 1);
    }
    String name = trimToNull(columns.get(index).name());
    return name == null ? "column_" + (index + 1) : name;
  }

  private static void writeCsvField(final Writer writer, final String value) throws IOException {
    String normalized = value == null ? "" : value;
    if (normalized.indexOf(',') >= 0
        || normalized.indexOf('"') >= 0
        || normalized.indexOf('\n') >= 0
        || normalized.indexOf('\r') >= 0) {
      writer.write('"');
      writer.write(normalized.replace("\"", "\"\""));
      writer.write('"');
    } else {
      writer.write(normalized);
    }
  }

  /**
   * Export request body.
   */
  public record ExportRequest(
      String catalogCode,
      String sql,
      String defaultSchema,
      List<Object> parameters,
      Integer maxRows,
      String format,
      FederationQueryModels.SqlExecutionMode executionMode,
      Map<String, Object> namedParameters,
      String tableName) {

    /** Backward-compatible 6-arg constructor. */
    public ExportRequest(
        final String catalogCode,
        final String sql,
        final String defaultSchema,
        final List<Object> parameters,
        final Integer maxRows,
        final String format) {
      this(catalogCode, sql, defaultSchema, parameters, maxRows, format, null, null, null);
    }
  }

  private static ResponseEntity<byte[]> badRequestBytes(final String message) {
    return ResponseEntity.badRequest()
        .contentType(MediaType.TEXT_PLAIN)
        .body((trimToNull(message) == null ? "请求参数错误" : message).getBytes(StandardCharsets.UTF_8));
  }

  private static String trimToNull(final String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }
}
