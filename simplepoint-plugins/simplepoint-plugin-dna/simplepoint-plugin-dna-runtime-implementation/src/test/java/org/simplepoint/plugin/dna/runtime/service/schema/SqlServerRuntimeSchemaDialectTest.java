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
import org.simplepoint.plugin.dna.core.service.dialect.SqlServerJdbcDatabaseDialect;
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

class SqlServerRuntimeSchemaDialectTest {

  private final SqlServerRuntimeSchemaDialect dialect =
      new SqlServerRuntimeSchemaDialect(RuntimeDialectTestSupport.snapshotCodec());
  private final SqlServerJdbcDatabaseDialect coreDialect = new SqlServerJdbcDatabaseDialect();
  private final JdbcDatabaseDialect.SupportContext context =
      RuntimeDialectTestSupport.supportContext(
          "sqlserver", "Microsoft SQL Server", "15.00.4360", "dbo", "\"");

  @Test
  void resolvesSqlServerVariantsUniquelyAndEnforcesMinimumVersion15() {
    RuntimeSchemaDialectResolver resolver = RuntimeDialectTestSupport.resolver();

    assertThat(resolver.resolve(RuntimeDialectTestSupport.SQLSERVER_2019).dialectId())
        .isEqualTo("sqlserver");
    assertThat(resolver.resolve(RuntimeDialectTestSupport.SQLSERVER_2022).dialectId())
        .isEqualTo("sqlserver");
    assertThat(resolver.resolve(new DatabaseIdentity("SQLServer", "15.0", 15, 0)).dialectId())
        .isEqualTo("sqlserver");
    assertThat(resolver.resolve(new DatabaseIdentity("MSSQL", "15.0", 15, 0)).dialectId())
        .isEqualTo("sqlserver");

    assertThat(dialect.supports(RuntimeDialectTestSupport.POSTGRESQL)).isFalse();
    assertThat(dialect.supports(RuntimeDialectTestSupport.MYSQL)).isFalse();
    assertThat(dialect.supports(RuntimeDialectTestSupport.KINGBASE)).isFalse();
    assertThat(dialect.supports(RuntimeDialectTestSupport.DM8)).isFalse();
    assertThat(dialect.supports(RuntimeDialectTestSupport.ORACLE_19C)).isFalse();

    var descriptor = dialect.describe(RuntimeDialectTestSupport.SQLSERVER_2019);
    assertThat(descriptor.supportTier()).isEqualTo(DialectSupportTier.SUPPORTED);
    descriptor.requireSupported(DialectOperation.CREATE_NAMESPACE);
    descriptor.requireSupported(DialectOperation.CREATE_TABLE);
    descriptor.requireSupported(DialectOperation.DROP_TABLE);
    descriptor.requireSupported(DialectOperation.TRANSACTIONAL_DDL);
    assertThat(descriptor.capabilities().get(DialectOperation.DML_RETURNING).supportLevel())
        .isEqualTo(CapabilitySupportLevel.SUPPORTED_WITH_LIMITS);
    assertThat(descriptor.capabilities().get(DialectOperation.DML_BATCH).constraints())
        .anySatisfy(constraint -> assertThat(constraint.value()).isEqualTo("2100"));

    assertThatThrownBy(() -> dialect.describe(new DatabaseIdentity("Microsoft SQL Server", "14.0", 14, 0)))
        .isInstanceOfSatisfying(
            DnaRuntimeException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(DnaRuntimeErrorCode.DIALECT_OPERATION_UNSUPPORTED));
  }

  @Test
  void generatesSqlServerBracketQuotedDdlAndEscapesRightBracketsSafely() {
    PhysicalSchemaTarget target = RuntimeDialectTestSupport.target("dbo", "orders");
    String qualifiedTable = dialect.qualifiedTable(coreDialect, context, target);
    assertThat(qualifiedTable).isEqualTo("[dbo].[orders]");

    assertThat(dialect.buildCreateNamespaceSql(coreDialect, context, "sales"))
        .isEqualTo("CREATE SCHEMA [sales]");

    AbstractRuntimeSchemaDialect.ColumnSpec idCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot("id", PhysicalStorageType.STRING, 36, null, null, false, null, "ID"),
            null);
    AbstractRuntimeSchemaDialect.ColumnSpec titleCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot(
                "title", PhysicalStorageType.STRING, 128, null, null, false, "STRING:draft", "Title"),
            dialect.renderDefault(
                new LogicalFieldDefinition(
                    "f-title",
                    "title",
                    "Title",
                    LogicalFieldType.STRING,
                    false,
                    128,
                    null,
                    null,
                    new LogicalValue(LogicalValueKind.STRING, "draft"))));
    AbstractRuntimeSchemaDialect.ColumnSpec notesCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot("notes", PhysicalStorageType.TEXT, null, null, null, true, null, "Notes"),
            null);
    AbstractRuntimeSchemaDialect.ColumnSpec amountCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot("amount", PhysicalStorageType.DECIMAL, null, 18, 2, true, null, "Amount"),
            null);
    AbstractRuntimeSchemaDialect.ColumnSpec countCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot("total_count", PhysicalStorageType.INT64, null, null, null, false, null, "Cnt"),
            "0");
    AbstractRuntimeSchemaDialect.ColumnSpec activeCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot("active", PhysicalStorageType.BOOLEAN, null, null, null, false, null, "Active"),
            "1");
    AbstractRuntimeSchemaDialect.ColumnSpec occurredCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot(
                "occurred_at", PhysicalStorageType.DATETIME, null, null, null, true, null, "Occurred"),
            null);

    String createTable = dialect.buildCreateTableSql(
        coreDialect, context, qualifiedTable,
        List.of(idCol, titleCol, notesCol, amountCol, countCol, activeCol, occurredCol));
    assertThat(createTable)
        .startsWith("CREATE TABLE [dbo].[orders] (")
        .contains("[id] NVARCHAR(36) NOT NULL")
        .contains("[title] NVARCHAR(128) NOT NULL DEFAULT N'draft'")
        .contains("[notes] NVARCHAR(MAX)")
        .contains("[amount] DECIMAL(18,2)")
        .contains("[total_count] BIGINT NOT NULL DEFAULT 0")
        .contains("[active] BIT NOT NULL DEFAULT 1")
        .contains("[occurred_at] DATETIMEOFFSET(6)")
        .contains("PRIMARY KEY ([id])");

    assertThat(dialect.buildAddColumnSql(coreDialect, context, qualifiedTable, amountCol))
        .isEqualTo("ALTER TABLE [dbo].[orders] ADD [amount] DECIMAL(18,2)");

    assertThat(dialect.buildAlterColumnSql(coreDialect, context, qualifiedTable, amountCol))
        .isEqualTo("ALTER TABLE [dbo].[orders] ALTER COLUMN [amount] DECIMAL(18,2) NULL");

    assertThat(dialect.buildAlterColumnSql(coreDialect, context, qualifiedTable, titleCol))
        .isEqualTo(
            "ALTER TABLE [dbo].[orders] ALTER COLUMN [title] NVARCHAR(128) NOT NULL;"
                + " ALTER TABLE [dbo].[orders] ADD DEFAULT N'draft' FOR [title]");

    assertThat(dialect.buildRenameColumnSql(coreDialect, context, qualifiedTable, "title", "subject"))
        .isEqualTo("EXEC sys.sp_rename N'[dbo].[orders].[title]', N'subject', N'COLUMN'");

    assertThat(dialect.buildDropColumnSql(coreDialect, context, qualifiedTable, "amount"))
        .isEqualTo("ALTER TABLE [dbo].[orders] DROP COLUMN [amount]");

    PhysicalIndexSnapshot regularIndex =
        new PhysicalIndexSnapshot("idx_orders_title", List.of("title"), false, false);
    PhysicalIndexSnapshot uniqueIndex =
        new PhysicalIndexSnapshot("uq_orders_title", List.of("title", "active"), true, false);
    assertThat(dialect.buildCreateIndexSql(coreDialect, context, qualifiedTable, regularIndex))
        .isEqualTo("CREATE INDEX [idx_orders_title] ON [dbo].[orders] ([title])");
    assertThat(dialect.buildCreateIndexSql(coreDialect, context, qualifiedTable, uniqueIndex))
        .isEqualTo("CREATE UNIQUE INDEX [uq_orders_title] ON [dbo].[orders] ([title], [active])");
    assertThat(dialect.buildDropIndexSql(coreDialect, context, target, qualifiedTable, "idx_orders_title"))
        .isEqualTo("DROP INDEX [idx_orders_title] ON [dbo].[orders]");
    assertThat(dialect.buildDropTableSql(coreDialect, context, qualifiedTable))
        .isEqualTo("DROP TABLE [dbo].[orders]");

    // Escaping right brackets neutralizes T-SQL identifier injection payloads.
    String malicious = "col]; DROP TABLE users; --";
    assertThat(dialect.buildDropColumnSql(coreDialect, context, qualifiedTable, malicious))
        .isEqualTo(
            "ALTER TABLE [dbo].[orders] DROP COLUMN [col]]; DROP TABLE users; --]");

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
  void probesInformationSchemaAndSysIndexesWithParameterizedQueries() throws Exception {
    assertThat(dialect.tableProbeSql())
        .contains("FROM INFORMATION_SCHEMA.TABLES")
        .contains("WHERE t.TABLE_TYPE = 'BASE TABLE' AND t.TABLE_SCHEMA = ? AND t.TABLE_NAME = ?");
    assertThat(dialect.columnProbeSql())
        .contains("FROM INFORMATION_SCHEMA.COLUMNS")
        .contains("WHERE c.TABLE_SCHEMA = ? AND c.TABLE_NAME = ?");
    assertThat(dialect.indexProbeSql())
        .contains("FROM sys.indexes")
        .contains("JOIN sys.index_columns")
        .contains("s.name = ? AND t.name = ?");

    Connection connection = mock(Connection.class);
    DatabaseMetaData metadata = mock(DatabaseMetaData.class);
    when(connection.getMetaData()).thenReturn(metadata);

    PreparedStatement tableStmt = mock(PreparedStatement.class);
    ResultSet tableRows = mock(ResultSet.class);
    when(connection.prepareStatement(dialect.tableProbeSql())).thenReturn(tableStmt);
    when(tableStmt.executeQuery()).thenReturn(tableRows);
    when(tableRows.next()).thenReturn(true, false);
    when(tableRows.getString("TABLE_CATALOG")).thenReturn("runtime_db");
    when(tableRows.getString("TABLE_SCHEMA")).thenReturn("dbo");
    when(tableRows.getString("TABLE_NAME")).thenReturn("orders");
    when(tableRows.getString("TABLE_COMMENT")).thenReturn("Orders");

    PreparedStatement colStmt = mock(PreparedStatement.class);
    ResultSet colRows = mock(ResultSet.class);
    when(connection.prepareStatement(dialect.columnProbeSql())).thenReturn(colStmt);
    when(colStmt.executeQuery()).thenReturn(colRows);
    when(colRows.next()).thenReturn(true, true, true, false);
    when(colRows.getString("COLUMN_NAME")).thenReturn("id", "notes", "occurred_at");
    when(colRows.getString("DATA_TYPE")).thenReturn("nvarchar", "nvarchar", "datetime2");
    when(colRows.getInt("CHARACTER_MAXIMUM_LENGTH")).thenReturn(36, -1, 0);
    when(colRows.getInt("NUMERIC_PRECISION")).thenReturn(0, 0, 0);
    when(colRows.getInt("NUMERIC_SCALE")).thenReturn(0, 0, 0);
    when(colRows.wasNull()).thenReturn(false, true, true, false, true, true, true, true, true);
    when(colRows.getString("IS_NULLABLE")).thenReturn("NO", "YES", "YES");
    when(colRows.getString("COLUMN_DEFAULT")).thenReturn("(N'init')", null, null);
    when(colRows.getString("COLUMN_COMMENT")).thenReturn("ID", "Notes", "Occurred");

    PreparedStatement idxStmt = mock(PreparedStatement.class);
    ResultSet idxRows = mock(ResultSet.class);
    when(connection.prepareStatement(dialect.indexProbeSql())).thenReturn(idxStmt);
    when(idxStmt.executeQuery()).thenReturn(idxRows);
    when(idxRows.next()).thenReturn(true, true, false);
    when(idxRows.getString("INDEX_NAME")).thenReturn("PK_orders", "idx_orders_occurred");
    when(idxRows.getString("COLUMN_NAME")).thenReturn("id", "occurred_at");
    when(idxRows.getBoolean("IS_UNIQUE")).thenReturn(true, false);
    when(idxRows.getBoolean("IS_PRIMARY_KEY")).thenReturn(true, false);
    when(idxRows.getInt("KEY_ORDINAL")).thenReturn(1, 1);

    ResultSet fkRows = mock(ResultSet.class);
    when(metadata.getImportedKeys("runtime_db", "dbo", "orders")).thenReturn(fkRows);
    when(fkRows.next()).thenReturn(false);

    PhysicalTableSnapshot snapshot = dialect.inspect(
        connection, coreDialect, context, RuntimeDialectTestSupport.target("dbo", "orders"));
    assertThat(snapshot.exists()).isTrue();
    assertThat(snapshot.tableComment()).isEqualTo("Orders");
    assertThat(snapshot.columns()).hasSize(3);
    assertThat(snapshot.columns().get(0).storageType()).isEqualTo(PhysicalStorageType.STRING);
    assertThat(snapshot.columns().get(0).defaultValue()).isEqualTo("STRING:init");
    assertThat(snapshot.columns().get(1).storageType()).isEqualTo(PhysicalStorageType.TEXT);
    assertThat(snapshot.columns().get(2).storageType()).isEqualTo(PhysicalStorageType.DATETIME);
    assertThat(snapshot.indexes()).extracting(PhysicalIndexSnapshot::name)
        .containsExactlyInAnyOrder("primary", "idx_orders_occurred");
    verify(tableStmt).setString(1, "dbo");
    verify(tableStmt).setString(2, "orders");
    verify(colStmt).setString(1, "dbo");
    verify(idxStmt).setString(1, "dbo");
  }

  @Test
  void rendersSqlServerRecordSqlWithBracketsOffsetFetchLenAndTsqlTypeCasts() throws Exception {
    SqlDialect sqlDialect = RuntimeDialectTestSupport.createRecordSqlDialect(
        dialect, "Microsoft SQL Server", "15.00.4360", 15, "\"");

    String pageSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, RuntimeDialectTestSupport.PAGE_SELECT_SQL);
    assertThat(pageSql)
        .contains("SELECT [id], [record_version], [title], [amount]")
        .contains("FROM [runtime].[orders]")
        .contains("WHERE [tenant_id] = ? AND [deleted_at] IS NULL AND [amount] > ?")
        .contains("ORDER BY [title] DESC, [id]")
        .contains("OFFSET 40 ROWS")
        .contains("FETCH NEXT 20 ROWS ONLY");

    String insertSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, RuntimeDialectTestSupport.INSERT_SQL);
    assertThat(insertSql)
        .contains("INSERT INTO [runtime].[orders]")
        .contains("[id], [tenant_id], [record_version], [title], [amount], [created_at]");

    String updateSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, RuntimeDialectTestSupport.UPDATE_SQL);
    assertThat(updateSql)
        .contains("UPDATE [runtime].[orders]")
        .contains("SET [title] = ?")
        .contains("WHERE [tenant_id] = ? AND [id] = ?");

    String softDeleteSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, RuntimeDialectTestSupport.SOFT_DELETE_SQL);
    assertThat(softDeleteSql)
        .contains("UPDATE [runtime].[orders]")
        .contains("SET [deleted_at] = CAST(? AS TIMESTAMP(6))");

    String lenSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, "SELECT CHAR_LENGTH(\"title\") FROM \"runtime\".\"orders\"");
    assertThat(lenSql).contains("LEN([title])");

    RelDataTypeFactory typeFactory = RuntimeDialectTestSupport.typeFactory();
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.BOOLEAN))
        .toSqlString(sqlDialect).getSql()).isEqualTo("BIT");
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.TIMESTAMP, 6))
        .toSqlString(sqlDialect).getSql()).isEqualTo("DATETIME2(6)");
    assertThat(sqlDialect.getCastSpec(
        typeFactory.createSqlType(SqlTypeName.TIMESTAMP_WITH_LOCAL_TIME_ZONE, 6))
        .toSqlString(sqlDialect).getSql()).isEqualTo("DATETIMEOFFSET(6)");
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.VARCHAR, 200))
        .toSqlString(sqlDialect).getSql()).isEqualTo("NVARCHAR(200)");
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.VARCHAR, 5000))
        .toSqlString(sqlDialect).getSql()).isEqualTo("NVARCHAR(MAX)");
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.ANY))).isNull();

    RecordWriteFenceSql fence = dialect.recordWriteFenceSql(
        coreDialect, context, RuntimeDialectTestSupport.target("dbo", "orders"));
    assertThat(fence.initialize())
        .startsWith("MERGE INTO [dbo].[simpoint_dna_record_write_fences_v1] WITH (HOLDLOCK)")
        .endsWith(";");
    assertThat(fence.lockShared()).contains("WITH (HOLDLOCK, ROWLOCK)");
    assertThat(fence.lockExclusive()).contains("WITH (UPDLOCK, HOLDLOCK, ROWLOCK)");

    RecordReferenceSql reference = dialect.recordReferenceSql(
        coreDialect, context, RuntimeDialectTestSupport.target("dbo", "orders"), "customer_id");
    assertThat(reference.incoming()).startsWith("SELECT TOP (1) 1 FROM [dbo].[orders]");
    assertThat(reference.lockTarget()).contains("WITH (HOLDLOCK, ROWLOCK)");
    assertThat(dialect.normalizeStorageType("datetimeoffset", Types.TIMESTAMP_WITH_TIMEZONE))
        .isEqualTo(PhysicalStorageType.DATETIME);
  }
}
