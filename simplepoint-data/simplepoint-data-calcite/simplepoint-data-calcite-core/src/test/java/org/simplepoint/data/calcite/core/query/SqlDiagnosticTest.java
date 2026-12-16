package org.simplepoint.data.calcite.core.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.apache.calcite.adapter.jdbc.JdbcSchema;
import org.apache.calcite.schema.SchemaPlus;
import org.apache.calcite.schema.impl.AbstractSchema;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class SqlDiagnosticTest {

  private final CalciteQueryEngine engine = new DefaultCalciteQueryEngine();

  @Test
  void parseErrorShouldCarryLineColumnAndNativeHint() {
    SqlParseDiagnosticException ex =
        assertThrows(
            SqlParseDiagnosticException.class,
            () ->
                engine.explain(
                    new CalciteQueryRequest("SELECT\n  id::text\nFROM demo", null, 10, 5000),
                    root -> {}));
    SqlDiagnostic diag = ex.diagnostic();
    assertEquals(SqlDiagnostic.Stage.PARSE, diag.stage());
    assertEquals("SQL_PARSE_ERROR", diag.errorCode());
    assertEquals("dna.sql.error.parse", diag.messageKey());
    assertEquals(2, diag.line());
    assertTrue(diag.column() != null && diag.column() > 0);
    assertNotNull(diag.hint());
    assertTrue(diag.hint().contains("原生直通"));
  }

  @Test
  void unknownColumnValidationErrorShouldCarryPositionAndHint() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:diag-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
    ds.setUser("sa");
    ds.setPassword("");
    try (var conn = ds.getConnection();
        var st = conn.createStatement()) {
      st.execute("CREATE TABLE items (id INT PRIMARY KEY, name VARCHAR(32))");
    }

    SqlExecutionDiagnosticException ex =
        assertThrows(
            SqlExecutionDiagnosticException.class,
            () ->
                engine.explain(
                    new CalciteQueryRequest("SELECT\n  missing_col\nFROM ds.items", "demo", 10, 5000),
                    root -> {
                      SchemaPlus catalog = root.add("demo", new AbstractSchema());
                      catalog.add("ds", JdbcSchema.create(catalog, "ds", ds, null, "PUBLIC"));
                    }));
    SqlDiagnostic diag = ex.diagnostic();
    assertEquals(SqlDiagnostic.Stage.VALIDATE, diag.stage());
    assertEquals("SQL_VALIDATION_ERROR", diag.errorCode());
    assertEquals(2, diag.line());
    assertTrue(diag.detail().toLowerCase().contains("missing_col"));
    assertNotNull(diag.hint());
  }

  @Test
  void offsetToLineColumnShouldMapPostgreSqlPosition() {
    String sql = "SELECT id\nFROM users\nWHERE bad_col = 1";
    int offset = sql.indexOf("bad_col") + 1;
    int[] lc = SqlDiagnosticExtractor.offsetToLineColumn(sql, offset);
    assertNotNull(lc);
    assertEquals(3, lc[0]);
    assertEquals(7, lc[1]);
  }

  @Test
  void extractorShouldClassifyTimeoutAndCancelledSqlStates() {
    SqlDiagnostic timeout =
        SqlDiagnosticExtractor.fromThrowable(
            new SQLException("canceling statement due to statement timeout", "57014"),
            "SELECT pg_sleep(10)",
            SqlDiagnostic.Stage.EXECUTION,
            List.of("SELECT pg_sleep(10)"),
            false,
            false);
    assertEquals(SqlDiagnostic.Stage.TIMEOUT, timeout.stage());
    assertEquals("SQL_TIMEOUT", timeout.errorCode());
    assertEquals("57014", timeout.sqlState());
    assertEquals(1, timeout.pushedSqls().size());

    SqlDiagnostic cancelled =
        SqlDiagnosticExtractor.fromThrowable(
            new SQLException("canceling statement due to user request", "57014"),
            "SELECT pg_sleep(10)",
            SqlDiagnostic.Stage.EXECUTION,
            List.of(),
            false,
            true);
    assertEquals(SqlDiagnostic.Stage.CANCELLED, cancelled.stage());
    assertEquals("SQL_CANCELLED", cancelled.errorCode());
  }

  @Test
  void activeRegistryShouldCancelPreCancelledSlotImmediately() throws Exception {
    String execId = "exec-" + UUID.randomUUID();
    try (var handle = ActiveSqlStatementRegistry.open(execId)) {
      assertTrue(ActiveSqlStatementRegistry.cancel(execId));
      assertTrue(handle.isCancelled());
      JdbcDataSource ds = new JdbcDataSource();
      ds.setURL("jdbc:h2:mem:cancel-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
      try (var conn = ds.getConnection();
          var st = conn.createStatement()) {
        SQLException ex =
            assertThrows(SQLException.class, () -> ActiveSqlStatementRegistry.attach(execId, st));
        assertEquals("57014", ex.getSQLState());
      }
    }
    assertFalse(ActiveSqlStatementRegistry.isCancelled(execId));
  }
}
