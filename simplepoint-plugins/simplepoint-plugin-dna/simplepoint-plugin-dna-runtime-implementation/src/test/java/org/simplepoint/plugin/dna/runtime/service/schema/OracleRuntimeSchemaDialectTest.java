package org.simplepoint.plugin.dna.runtime.service.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Types;
import java.util.List;
import org.apache.calcite.rel.type.RelDataTypeFactory;
import org.apache.calcite.sql.SqlDialect;
import org.apache.calcite.sql.type.SqlTypeName;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.dna.core.api.spi.JdbcDatabaseDialect;
import org.simplepoint.plugin.dna.core.service.dialect.OracleJdbcDatabaseDialect;
import org.simplepoint.plugin.dna.runtime.api.DnaRuntimeApiVersion;
import org.simplepoint.plugin.dna.runtime.api.dialect.CapabilitySupportLevel;
import org.simplepoint.plugin.dna.runtime.api.dialect.DatabaseIdentity;
import org.simplepoint.plugin.dna.runtime.api.dialect.DialectOperation;
import org.simplepoint.plugin.dna.runtime.api.dialect.DialectSupportTier;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeErrorCode;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalFieldDefinition;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalFieldType;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalValue;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalValueKind;
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalColumnSnapshot;
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalIndexSnapshot;
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalSchemaDefinition;
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalStorageType;
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalTableSnapshot;

class OracleRuntimeSchemaDialectTest {

  private final OracleRuntimeSchemaDialect dialect =
      new OracleRuntimeSchemaDialect(RuntimeDialectTestSupport.snapshotCodec());
  private final OracleJdbcDatabaseDialect coreDialect = new OracleJdbcDatabaseDialect();
  private final JdbcDatabaseDialect.SupportContext context =
      RuntimeDialectTestSupport.supportContext("oracle", "Oracle", "19.21.0.0.0", "APP_OWNER", "\"");

  @Test
  void resolvesOracleUniquelyAndEnforcesMinimumVersion19() {
    RuntimeSchemaDialectResolver resolver = RuntimeDialectTestSupport.resolver();

    assertThat(resolver.resolve(RuntimeDialectTestSupport.ORACLE_19C).dialectId())
        .isEqualTo("oracle");
    assertThat(resolver.resolve(RuntimeDialectTestSupport.ORACLE_21C).dialectId())
        .isEqualTo("oracle");

    assertThat(dialect.supports(RuntimeDialectTestSupport.DM8)).isFalse();
    assertThat(dialect.supports(RuntimeDialectTestSupport.KINGBASE)).isFalse();
    assertThat(dialect.supports(RuntimeDialectTestSupport.POSTGRESQL)).isFalse();
    assertThat(dialect.supports(RuntimeDialectTestSupport.MYSQL)).isFalse();
    assertThat(dialect.supports(RuntimeDialectTestSupport.SQLSERVER_2019)).isFalse();

    var descriptor = dialect.describe(RuntimeDialectTestSupport.ORACLE_19C);
    assertThat(descriptor.supportTier()).isEqualTo(DialectSupportTier.SUPPORTED);
    assertThat(descriptor.capabilities().get(DialectOperation.CREATE_NAMESPACE).supportLevel())
        .isEqualTo(CapabilitySupportLevel.UNSUPPORTED);
    assertThat(descriptor.capabilities().get(DialectOperation.TRANSACTIONAL_DDL).supportLevel())
        .isEqualTo(CapabilitySupportLevel.SUPPORTED_WITH_LIMITS);
    descriptor.requireSupported(DialectOperation.CREATE_TABLE);
    descriptor.requireSupported(DialectOperation.DROP_TABLE);
    descriptor.requireSupported(DialectOperation.DML_RETURNING);

    assertThatThrownBy(() -> dialect.describe(new DatabaseIdentity("Oracle", "12.2", 12, 2)))
        .isInstanceOfSatisfying(
            DnaRuntimeException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(DnaRuntimeErrorCode.DIALECT_OPERATION_UNSUPPORTED));
  }

  @Test
  void generatesOracleDdlWithVarchar2CharNumberAndParenthesizedAlterSyntax() {
    PhysicalSchemaTarget target = RuntimeDialectTestSupport.target("APP_OWNER", "orders");
    String qualifiedTable = dialect.qualifiedTable(coreDialect, context, target);
    assertThat(qualifiedTable).isEqualTo("\"APP_OWNER\".\"orders\"");

    AbstractRuntimeSchemaDialect.ColumnSpec idCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot("id", PhysicalStorageType.STRING, 36, null, null, false, null, "ID"),
            null);
    AbstractRuntimeSchemaDialect.ColumnSpec titleCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot(
                "title", PhysicalStorageType.STRING, 128, null, null, false, "STRING:draft", "Title"),
            "'draft'");
    AbstractRuntimeSchemaDialect.ColumnSpec notesCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot("notes", PhysicalStorageType.TEXT, null, null, null, true, null, "Notes"),
            null);
    AbstractRuntimeSchemaDialect.ColumnSpec amountCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot("amount", PhysicalStorageType.DECIMAL, null, 18, 2, true, null, "Amount"),
            null);
    AbstractRuntimeSchemaDialect.ColumnSpec seqCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot("seq_no", PhysicalStorageType.INT64, null, null, null, false, null, "Seq"),
            "0");
    AbstractRuntimeSchemaDialect.ColumnSpec activeCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot("active", PhysicalStorageType.BOOLEAN, null, null, null, false, null, "Active"),
            dialect.renderDefault(
                new LogicalFieldDefinition(
                    "f-active",
                    "active",
                    "Active",
                    LogicalFieldType.BOOLEAN,
                    false,
                    null,
                    null,
                    null,
                    new LogicalValue(LogicalValueKind.BOOLEAN, "true"))));
    AbstractRuntimeSchemaDialect.ColumnSpec occurredCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot(
                "occurred_at", PhysicalStorageType.DATETIME, null, null, null, true, null, "Occurred"),
            null);

    String createTable = dialect.buildCreateTableSql(
        coreDialect, context, qualifiedTable,
        List.of(idCol, titleCol, notesCol, amountCol, seqCol, activeCol, occurredCol));
    assertThat(createTable)
        .startsWith("CREATE TABLE \"APP_OWNER\".\"orders\" (")
        .contains("\"id\" VARCHAR2(36 CHAR) NOT NULL")
        .contains("\"title\" VARCHAR2(128 CHAR) DEFAULT 'draft' NOT NULL")
        .contains("\"notes\" CLOB")
        .contains("\"amount\" NUMBER(18,2)")
        .contains("\"seq_no\" NUMBER(19) DEFAULT 0 NOT NULL")
        .contains("\"active\" NUMBER(1) DEFAULT 1 NOT NULL")
        .contains("\"occurred_at\" TIMESTAMP(6) WITH TIME ZONE")
        .contains("PRIMARY KEY (\"id\")");

    assertThat(dialect.buildAddColumnSql(coreDialect, context, qualifiedTable, amountCol))
        .isEqualTo("ALTER TABLE \"APP_OWNER\".\"orders\" ADD (\"amount\" NUMBER(18,2))");

    assertThat(dialect.buildAlterColumnSql(coreDialect, context, qualifiedTable, titleCol))
        .isEqualTo(
            "ALTER TABLE \"APP_OWNER\".\"orders\" MODIFY (\"title\" VARCHAR2(128 CHAR) DEFAULT 'draft' NOT NULL)");

    assertThat(dialect.buildDropColumnSql(coreDialect, context, qualifiedTable, "amount"))
        .isEqualTo("ALTER TABLE \"APP_OWNER\".\"orders\" DROP COLUMN \"amount\"");

    PhysicalIndexSnapshot regularIndex =
        new PhysicalIndexSnapshot("idx_orders_title", List.of("title"), false, false);
    PhysicalIndexSnapshot uniqueIndex =
        new PhysicalIndexSnapshot("uq_orders_title", List.of("title", "seq_no"), true, false);
    assertThat(dialect.buildCreateIndexSql(coreDialect, context, qualifiedTable, regularIndex))
        .isEqualTo("CREATE INDEX \"idx_orders_title\" ON \"APP_OWNER\".\"orders\" (\"title\")");
    assertThat(dialect.buildCreateIndexSql(coreDialect, context, qualifiedTable, uniqueIndex))
        .isEqualTo(
            "CREATE UNIQUE INDEX \"uq_orders_title\" ON \"APP_OWNER\".\"orders\" (\"title\", \"seq_no\")");
    assertThat(dialect.buildDropIndexSql(coreDialect, context, target, qualifiedTable, "idx_orders_title"))
        .isEqualTo("DROP INDEX \"APP_OWNER\".\"idx_orders_title\"");
    assertThat(dialect.buildDropTableSql(coreDialect, context, qualifiedTable))
        .isEqualTo("DROP TABLE \"APP_OWNER\".\"orders\"");

    // Escaping double quotes prevents identifier injection.
    String malicious = "col\" ; DROP TABLE users --";
    assertThat(dialect.buildDropColumnSql(coreDialect, context, qualifiedTable, malicious))
        .isEqualTo(
            "ALTER TABLE \"APP_OWNER\".\"orders\" DROP COLUMN \"col\"\" ; DROP TABLE users --\"");

    // Enforces Oracle VARCHAR2 4000-char ceiling.
    PhysicalSchemaDefinition tooWide = new PhysicalSchemaDefinition(
        DnaRuntimeApiVersion.CURRENT,
        List.of(new LogicalFieldDefinition(
            "f-wide", "wide", "Wide", LogicalFieldType.STRING, true, 4001, null, null, null)),
        List.of());
    assertThatThrownBy(() -> dialect.validateSchema(tooWide))
        .isInstanceOfSatisfying(
            DnaRuntimeException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(DnaRuntimeErrorCode.SCHEMA_INVALID));
  }

  @Test
  void probesAllTablesAllTabColumnsAndAllIndexesWithParameterizedQueries() throws Exception {
    assertThat(dialect.tableProbeSql(true))
        .contains("FROM ALL_TABLES")
        .contains("WHERE t.OWNER = ? AND t.TABLE_NAME = ?");
    assertThat(dialect.tableProbeSql(false))
        .contains("FROM ALL_TABLES")
        .contains("SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA')");
    assertThat(dialect.columnProbeSql())
        .contains("FROM ALL_TAB_COLUMNS")
        .contains("WHERE c.OWNER = ? AND c.TABLE_NAME = ?");
    assertThat(dialect.indexProbeSql())
        .contains("FROM ALL_INDEXES")
        .contains("JOIN ALL_IND_COLUMNS")
        .contains("WHERE i.TABLE_OWNER = ? AND i.TABLE_NAME = ?");

    Connection connection = mock(Connection.class);
    DatabaseMetaData metadata = mock(DatabaseMetaData.class);
    when(connection.getMetaData()).thenReturn(metadata);

    PreparedStatement tableStmt = mock(PreparedStatement.class);
    ResultSet tableRows = mock(ResultSet.class);
    when(connection.prepareStatement(dialect.tableProbeSql(true))).thenReturn(tableStmt);
    when(tableStmt.executeQuery()).thenReturn(tableRows);
    when(tableRows.next()).thenReturn(true, false);
    when(tableRows.getString("OWNER")).thenReturn("APP_OWNER");
    when(tableRows.getString("TABLE_NAME")).thenReturn("orders");
    when(tableRows.getString("COMMENTS")).thenReturn("Orders table");

    PreparedStatement colStmt = mock(PreparedStatement.class);
    ResultSet colRows = mock(ResultSet.class);
    when(connection.prepareStatement(dialect.columnProbeSql())).thenReturn(colStmt);
    when(colStmt.executeQuery()).thenReturn(colRows);
    when(colRows.next()).thenReturn(true, true, true, false);
    when(colRows.getString("COLUMN_NAME")).thenReturn("id", "active", "seq_no");
    when(colRows.getString("DATA_TYPE")).thenReturn("VARCHAR2", "NUMBER", "NUMBER");
    when(colRows.getInt("CHAR_LENGTH")).thenReturn(36, 0, 0);
    when(colRows.getInt("DATA_LENGTH")).thenReturn(36, 22, 22);
    when(colRows.getInt("DATA_PRECISION")).thenReturn(0, 1, 19);
    when(colRows.getInt("DATA_SCALE")).thenReturn(0, 0, 0);
    when(colRows.wasNull()).thenReturn(
        false, false, true, true, false, false, false, false, false, false, false, false);
    when(colRows.getString("NULLABLE")).thenReturn("N", "N", "Y");
    when(colRows.getString("DATA_DEFAULT")).thenReturn(null, "1", null);
    when(colRows.getString("COMMENTS")).thenReturn("ID", "Active", "Seq");

    PreparedStatement idxStmt = mock(PreparedStatement.class);
    ResultSet idxRows = mock(ResultSet.class);
    when(connection.prepareStatement(dialect.indexProbeSql())).thenReturn(idxStmt);
    when(idxStmt.executeQuery()).thenReturn(idxRows);
    when(idxRows.next()).thenReturn(true, true, false);
    when(idxRows.getString("INDEX_NAME")).thenReturn("PK_ORDERS", "IDX_ACTIVE");
    when(idxRows.getString("COLUMN_NAME")).thenReturn("id", "active");
    when(idxRows.getString("UNIQUENESS")).thenReturn("UNIQUE", "NONUNIQUE");
    when(idxRows.getString("CONSTRAINT_TYPE")).thenReturn("P", (String) null);
    when(idxRows.getInt("COLUMN_POSITION")).thenReturn(1, 1);

    ResultSet fkRows = mock(ResultSet.class);
    when(metadata.getImportedKeys(null, "APP_OWNER", "orders")).thenReturn(fkRows);
    when(fkRows.next()).thenReturn(false);

    PhysicalTableSnapshot snapshot = dialect.inspect(
        connection, coreDialect, context, RuntimeDialectTestSupport.target("APP_OWNER", "orders"));
    assertThat(snapshot.exists()).isTrue();
    assertThat(snapshot.tableComment()).isEqualTo("Orders table");
    assertThat(snapshot.columns()).hasSize(3);
    // PhysicalSchemaSnapshotCodec orders columns deterministically by name: active, id, seq_no.
    assertThat(snapshot.columns().get(0).name()).isEqualTo("active");
    assertThat(snapshot.columns().get(0).storageType()).isEqualTo(PhysicalStorageType.BOOLEAN);
    assertThat(snapshot.columns().get(0).defaultValue()).isEqualTo("BOOLEAN:true");
    assertThat(snapshot.columns().get(1).name()).isEqualTo("id");
    assertThat(snapshot.columns().get(1).storageType()).isEqualTo(PhysicalStorageType.STRING);
    assertThat(snapshot.columns().get(2).name()).isEqualTo("seq_no");
    assertThat(snapshot.columns().get(2).storageType()).isEqualTo(PhysicalStorageType.INT64);
    assertThat(snapshot.indexes()).extracting(PhysicalIndexSnapshot::name)
        .containsExactlyInAnyOrder("primary", "idx_active");
    verify(tableStmt).setString(1, "APP_OWNER");
    verify(tableStmt).setString(2, "orders");
    verify(colStmt).setString(1, "APP_OWNER");
    verify(idxStmt).setString(1, "APP_OWNER");
  }

  @Test
  void rendersOracleRecordSqlWithOffsetFetchLengthAndOracleTypeCasts() throws Exception {
    SqlDialect sqlDialect = RuntimeDialectTestSupport.createRecordSqlDialect(
        dialect, "Oracle", "19.21.0.0.0", 19, "\"");

    String pageSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, RuntimeDialectTestSupport.PAGE_SELECT_SQL);
    assertThat(pageSql)
        .contains("SELECT \"id\", \"record_version\", \"title\", \"amount\"")
        .contains("FROM \"runtime\".\"orders\"")
        .contains("WHERE \"tenant_id\" = ? AND \"deleted_at\" IS NULL AND \"amount\" > ?")
        .contains("ORDER BY \"title\" DESC, \"id\"")
        .contains("OFFSET 40 ROWS")
        .contains("FETCH NEXT 20 ROWS ONLY");

    String insertSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, RuntimeDialectTestSupport.INSERT_SQL);
    assertThat(insertSql)
        .contains("INSERT INTO \"runtime\".\"orders\"")
        .contains("\"id\", \"tenant_id\", \"record_version\", \"title\", \"amount\", \"created_at\"");

    String updateSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, RuntimeDialectTestSupport.UPDATE_SQL);
    assertThat(updateSql)
        .contains("UPDATE \"runtime\".\"orders\"")
        .contains("SET \"title\" = ?");

    String softDeleteSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, RuntimeDialectTestSupport.SOFT_DELETE_SQL);
    assertThat(softDeleteSql)
        .contains("UPDATE \"runtime\".\"orders\"")
        .contains("SET \"deleted_at\" = CAST(? AS TIMESTAMP(6))");

    String lengthSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, "SELECT CHAR_LENGTH(\"title\") FROM \"runtime\".\"orders\"");
    assertThat(lengthSql).contains("LENGTH(\"title\")");

    RelDataTypeFactory typeFactory = RuntimeDialectTestSupport.typeFactory();
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.BOOLEAN))
        .toSqlString(sqlDialect).getSql()).isEqualTo("NUMBER(1)");
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.BIGINT))
        .toSqlString(sqlDialect).getSql()).isEqualTo("NUMBER(19)");
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.VARCHAR, 120))
        .toSqlString(sqlDialect).getSql()).isEqualTo("VARCHAR2(120 CHAR)");
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.VARCHAR, 5000))
        .toSqlString(sqlDialect).getSql()).isEqualTo("CLOB");
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.ANY))).isNull();

    RecordWriteFenceSql fence = dialect.recordWriteFenceSql(
        coreDialect, context, RuntimeDialectTestSupport.target("APP_OWNER", "orders"));
    assertThat(fence.initialize())
        .contains("MERGE INTO \"APP_OWNER\".\"simpoint_dna_record_write_fences_v1\"")
        .contains("FROM DUAL");
    assertThat(fence.lockShared()).endsWith("FOR UPDATE");

    RecordReferenceSql reference = dialect.recordReferenceSql(
        coreDialect, context, RuntimeDialectTestSupport.target("APP_OWNER", "orders"), "customer_id");
    assertThat(reference.incoming()).endsWith("FETCH FIRST 1 ROWS ONLY");
    assertThat(dialect.normalizeStorageType("CLOB", Types.CLOB))
        .isEqualTo(PhysicalStorageType.TEXT);
  }
}
