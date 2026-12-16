package org.simplepoint.plugin.dna.federation.rest.controller;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.simplepoint.data.calcite.core.query.SqlDiagnostic;
import org.simplepoint.data.calcite.core.query.SqlExecutionDiagnosticException;
import org.simplepoint.data.calcite.core.query.SqlParseDiagnosticException;
import org.simplepoint.plugin.dna.federation.api.service.FederationSqlConsoleService;
import org.simplepoint.plugin.dna.federation.api.vo.FederationQueryModels;
import org.springframework.http.ResponseEntity;

class FederationSqlConsoleControllerTest {

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  @Test
  void exportShouldForwardSqlConsoleRequestFields() {
    final RecordingSqlConsoleService service = new RecordingSqlConsoleService();
    final FederationSqlConsoleController controller = controller(service);

    final ResponseEntity<byte[]> response =
        controller.export(
            new FederationSqlConsoleController.ExportRequest(
                "cat1", "select * from t where id = ?", "public", List.of(7), 25, "CSV"));

    assertNotNull(service.lastRequest);
    assertEquals("cat1", service.lastRequest.catalogCode());
    assertEquals("select * from t where id = ?", service.lastRequest.sql());
    assertEquals("public", service.lastRequest.defaultSchema());
    assertArrayEquals(List.of(7).toArray(), service.lastRequest.parameters().toArray());
    assertEquals(25, service.lastRequest.maxRows());
    assertEquals(
        "attachment; filename=export.csv", response.getHeaders().getFirst("Content-Disposition"));
    assertTrue(new String(response.getBody(), StandardCharsets.UTF_8).contains("id,name"));
  }

  @Test
  void exportShouldSerializeJsonWithStandardEscapingAndFallbackColumnNames() throws Exception {
    final RecordingSqlConsoleService service = new RecordingSqlConsoleService();
    service.columns =
        List.of(
            new FederationQueryModels.SqlColumn("name", "VARCHAR"),
            new FederationQueryModels.SqlColumn(null, "VARCHAR"));
    service.rows = List.of(Arrays.asList("Alice\b\n\"Bob", null));
    final FederationSqlConsoleController controller = controller(service);

    final ResponseEntity<byte[]> response =
        controller.export(
            new FederationSqlConsoleController.ExportRequest(
                "cat1", "select name, null", null, null, null, "JSON"));

    JsonNode json = OBJECT_MAPPER.readTree(response.getBody());
    assertEquals("Alice\b\n\"Bob", json.get(0).get("name").asText());
    assertTrue(json.get(0).has("column_2"));
    assertTrue(json.get(0).get("column_2").isNull());
  }

  @Test
  void exportShouldReturnPlainTextBadRequestWhenServiceRejectsQuery() {
    final RecordingSqlConsoleService service = new RecordingSqlConsoleService();
    service.failure = new IllegalArgumentException("仅支持只读查询 SQL");
    final FederationSqlConsoleController controller = controller(service);

    final ResponseEntity<byte[]> response =
        controller.export(
            new FederationSqlConsoleController.ExportRequest(
                "cat1", "delete from t", null, null, null, "CSV"));

    assertEquals(400, response.getStatusCode().value());
    assertEquals("text/plain", response.getHeaders().getContentType().toString());
    assertEquals("仅支持只读查询 SQL", new String(response.getBody(), StandardCharsets.UTF_8));
  }

  @Test
  void queryShouldReturnStructuredJsonBadRequestWhenServiceRejectsQuery() {
    final RecordingSqlConsoleService service = new RecordingSqlConsoleService();
    service.failure = new IllegalArgumentException("仅支持只读查询 SQL");
    final FederationSqlConsoleController controller = controller(service);

    final var response =
        controller.query(
            new FederationQueryModels.SqlConsoleRequest("cat1", "delete from t", null, null, null));

    assertEquals(400, response.getStatusCode().value());
    assertEquals("application/json", response.getHeaders().getContentType().toString());
    @SuppressWarnings("unchecked")
    var body = (java.util.Map<String, String>) response.getBody();
    assertEquals("DNA_INVALID_REQUEST", body.get("code"));
    assertEquals("dna.error.invalidRequest", body.get("messageKey"));
    assertEquals("仅支持只读查询 SQL", body.get("message"));
  }

  @Test
  void queryShouldReturnStructuredDiagnosticErrorWithPositionAndHint() {
    final RecordingSqlConsoleService service = new RecordingSqlConsoleService();
    SqlDiagnostic diagnostic =
        new SqlDiagnostic(
            SqlDiagnostic.Stage.PARSE,
            "SQL_SYNTAX_ERROR",
            "dna.sql.error.syntax",
            "Encountered \"FORM\" at line 2, column 8",
            2,
            8,
            2,
            12,
            null,
            null,
            List.of(),
            "检查关键字拼写，例如 FROM");
    service.failure = new SqlParseDiagnosticException("语法解析失败", diagnostic, null);
    final FederationSqlConsoleController controller = controller(service);

    final var response =
        controller.query(
            new FederationQueryModels.SqlConsoleRequest("cat1", "select *\nform t", null, null, null));

    assertEquals(400, response.getStatusCode().value());
    @SuppressWarnings("unchecked")
    Map<String, Object> body = (Map<String, Object>) response.getBody();
    assertEquals("SQL_SYNTAX_ERROR", body.get("code"));
    assertEquals("dna.sql.error.syntax", body.get("messageKey"));
    @SuppressWarnings("unchecked")
    Map<String, Object> diag = (Map<String, Object>) body.get("diagnostic");
    assertNotNull(diag);
    assertEquals("PARSE", diag.get("stage"));
    assertEquals(2, diag.get("line"));
    assertEquals(8, diag.get("column"));
    assertEquals("检查关键字拼写，例如 FROM", diag.get("hint"));
  }

  @Test
  void queryShouldMapTimeoutDiagnosticTo408AndConnectionTo502() {
    final RecordingSqlConsoleService service = new RecordingSqlConsoleService();
    final FederationSqlConsoleController controller = controller(service);

    service.failure =
        new SqlExecutionDiagnosticException(
            "查询超时",
            new SqlDiagnostic(
                SqlDiagnostic.Stage.TIMEOUT,
                "SQL_TIMEOUT",
                "dna.sql.error.timeout",
                "canceling statement due to statement timeout",
                null,
                null,
                null,
                null,
                "57014",
                null,
                List.of("SELECT pg_sleep(10)"),
                "请缩小查询范围"),
            null);
    assertEquals(
        408,
        controller
            .query(new FederationQueryModels.SqlConsoleRequest("cat1", "select 1", null, null, null))
            .getStatusCode()
            .value());

    service.failure =
        new SqlExecutionDiagnosticException(
            "连接失败",
            new SqlDiagnostic(
                SqlDiagnostic.Stage.CONNECTION,
                "SQL_CONNECTION_ERROR",
                "dna.sql.error.connection",
                "Connection refused",
                null,
                null,
                null,
                null,
                "08001",
                null,
                List.of(),
                "请检查数据源连接"),
            null);
    assertEquals(
        502,
        controller
            .query(new FederationQueryModels.SqlConsoleRequest("cat1", "select 1", null, null, null))
            .getStatusCode()
            .value());
  }

  @Test
  void exportShouldGenerateValidSqlInsertAndXlsxWorkbook() throws Exception {
    final RecordingSqlConsoleService service = new RecordingSqlConsoleService();
    final FederationSqlConsoleController controller = controller(service);

    ResponseEntity<byte[]> sqlRes =
        controller.export(
            new FederationSqlConsoleController.ExportRequest(
                "cat1",
                "select * from users",
                null,
                null,
                50,
                "SQL",
                null,
                null,
                "users"));
    assertEquals(200, sqlRes.getStatusCode().value());
    String sqlText = new String(sqlRes.getBody(), StandardCharsets.UTF_8);
    assertTrue(sqlText.contains("INSERT INTO users (\"id\", \"name\") VALUES (7, 'Alice');"));

    ResponseEntity<byte[]> xlsxRes =
        controller.export(
            new FederationSqlConsoleController.ExportRequest(
                "cat1",
                "select * from users",
                null,
                null,
                50,
                "XLSX",
                null,
                null,
                "users"));
    assertEquals(200, xlsxRes.getStatusCode().value());
    assertTrue(
        xlsxRes.getHeaders().getFirst("Content-Disposition").contains("export.xlsx"));
    boolean foundSheet = false;
    try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(xlsxRes.getBody()))) {
      ZipEntry entry;
      while ((entry = zis.getNextEntry()) != null) {
        if ("xl/worksheets/sheet1.xml".equals(entry.getName())) {
          foundSheet = true;
          String xml = new String(zis.readAllBytes(), StandardCharsets.UTF_8);
          assertTrue(xml.contains("Alice"));
        }
      }
    }
    assertTrue(foundSheet);
  }

  @Test
  void cancelAndActiveQueriesEndpointsShouldDelegateToService() {
    final RecordingSqlConsoleService service = new RecordingSqlConsoleService();
    final FederationSqlConsoleController controller = controller(service);

    var cancelRes = controller.cancel("exec-42");
    assertEquals(200, cancelRes.getStatusCode().value());
    assertEquals("exec-42", service.cancelledId);

    var activeRes = controller.activeQueries();
    assertEquals(200, activeRes.getStatusCode().value());

    var historyRes = controller.history(10);
    assertEquals(200, historyRes.getStatusCode().value());
  }

  private static FederationSqlConsoleController controller(
      final RecordingSqlConsoleService service) {
    return new FederationSqlConsoleController(service, OBJECT_MAPPER);
  }

  private static final class RecordingSqlConsoleService implements FederationSqlConsoleService {

    private FederationQueryModels.SqlConsoleRequest lastRequest;

    private List<FederationQueryModels.SqlColumn> columns =
        List.of(
            new FederationQueryModels.SqlColumn("id", "INTEGER"),
            new FederationQueryModels.SqlColumn("name", "VARCHAR"));

    private List<List<Object>> rows = List.of(List.of(7, "Alice"));

    private RuntimeException failure;

    private String cancelledId;

    @Override
    public boolean cancel(final String executionId) {
      this.cancelledId = executionId;
      return true;
    }

    @Override
    public FederationQueryModels.SqlExplainResult explain(
        final FederationQueryModels.SqlConsoleRequest request) {
      throw new UnsupportedOperationException();
    }

    @Override
    public FederationQueryModels.SqlQueryResult execute(
        final FederationQueryModels.SqlConsoleRequest request) {
      if (failure != null) {
        throw failure;
      }
      lastRequest = request;
      return new FederationQueryModels.SqlQueryResult(
          "cat1",
          "policy1",
          25,
          5_000,
          true,
          false,
          List.of("cat1"),
          columns,
          rows,
          false,
          rows.size(),
          3L,
          "plan",
          List.of("select id, name from t where id = ?"),
          "summary");
    }

    @Override
    public FederationQueryModels.SqlUpdateResult executeUpdate(
        final FederationQueryModels.SqlConsoleRequest request) {
      throw new UnsupportedOperationException();
    }

    @Override
    public FederationQueryModels.SqlUpdateResult executeDdl(
        final FederationQueryModels.SqlConsoleRequest request) {
      throw new UnsupportedOperationException();
    }

    @Override
    public FederationQueryModels.SqlExecuteResult smartExecute(
        final FederationQueryModels.SqlConsoleRequest request) {
      throw new UnsupportedOperationException();
    }
  }
}
