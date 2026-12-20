package org.simplepoint.plugin.dna.runtime.service.schema;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.apache.calcite.jdbc.JavaTypeFactoryImpl;
import org.apache.calcite.rel.type.RelDataTypeFactory;
import org.apache.calcite.sql.SqlDialect;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.parser.SqlParser;
import org.simplepoint.plugin.dna.core.api.spi.JdbcDatabaseDialect;
import org.simplepoint.plugin.dna.runtime.api.DnaRuntimeApiVersion;
import org.simplepoint.plugin.dna.runtime.api.dialect.DatabaseIdentity;
import org.simplepoint.plugin.dna.runtime.api.model.RuntimeMetadataTarget;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalFieldDefinition;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalFieldType;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalValue;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalValueKind;
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalSchemaDefinition;
import org.simplepoint.plugin.dna.runtime.service.record.RuntimeRecordTypeSystem;

/** Shared test fixtures for all six executable DNA Runtime schema and record SQL dialects. */
final class RuntimeDialectTestSupport {

  static final DatabaseIdentity POSTGRESQL = new DatabaseIdentity("PostgreSQL", "15.4", 15, 4);
  static final DatabaseIdentity MYSQL = new DatabaseIdentity("MySQL", "8.0.36", 8, 0);
  static final DatabaseIdentity KINGBASE = new DatabaseIdentity("KingbaseES", "V008R006C008", 8, 6);
  static final DatabaseIdentity KINGBASE_PG_COMPAT =
      new DatabaseIdentity("KingbaseES (PostgreSQL compatible)", "V009R001C001", 9, 1);
  static final DatabaseIdentity DM8 = new DatabaseIdentity("DM DBMS", "8.1.3.140", 8, 1);
  static final DatabaseIdentity DAMENG = new DatabaseIdentity("Dameng Database", "8.1.2", 8, 1);
  static final DatabaseIdentity ORACLE_19C = new DatabaseIdentity("Oracle", "19.21.0.0.0", 19, 21);
  static final DatabaseIdentity ORACLE_21C =
      new DatabaseIdentity("Oracle Database 21c Enterprise Edition", "21.3.0.0.0", 21, 3);
  static final DatabaseIdentity SQLSERVER_2019 =
      new DatabaseIdentity("Microsoft SQL Server", "15.00.4360", 15, 0);
  static final DatabaseIdentity SQLSERVER_2022 =
      new DatabaseIdentity("Microsoft SQL Server", "16.00.4120", 16, 0);
  static final DatabaseIdentity UNKNOWN_H2 = new DatabaseIdentity("H2", "2.2.224", 2, 2);

  static final String PAGE_SELECT_SQL =
      "SELECT \"id\", \"record_version\", \"title\", \"amount\" "
          + "FROM \"runtime\".\"orders\" "
          + "WHERE \"tenant_id\" = ? AND \"deleted_at\" IS NULL AND \"amount\" > ? "
          + "ORDER BY \"title\" DESC, \"id\" ASC "
          + "OFFSET 40 ROWS FETCH NEXT 20 ROWS ONLY";

  static final String INSERT_SQL =
      "INSERT INTO \"runtime\".\"orders\" "
          + "(\"id\", \"tenant_id\", \"record_version\", \"title\", \"amount\", \"created_at\") "
          + "VALUES (?, ?, ?, ?, ?, CAST(? AS TIMESTAMP(6)))";

  static final String UPDATE_SQL =
      "UPDATE \"runtime\".\"orders\" "
          + "SET \"title\" = ?, \"updated_by\" = ?, \"updated_at\" = CAST(? AS TIMESTAMP(6)), "
          + "\"record_version\" = ? "
          + "WHERE \"tenant_id\" = ? AND \"id\" = ? AND \"deleted_at\" IS NULL "
          + "AND \"record_version\" = ?";

  static final String SOFT_DELETE_SQL =
      "UPDATE \"runtime\".\"orders\" "
          + "SET \"deleted_at\" = CAST(? AS TIMESTAMP(6)), \"updated_by\" = ?, "
          + "\"updated_at\" = CAST(? AS TIMESTAMP(6)), \"record_version\" = ? "
          + "WHERE \"tenant_id\" = ? AND \"id\" = ? AND \"deleted_at\" IS NULL "
          + "AND \"record_version\" = ?";

  private RuntimeDialectTestSupport() {}

  static PhysicalSchemaSnapshotCodec snapshotCodec() {
    return new PhysicalSchemaSnapshotCodec(new ObjectMapper().findAndRegisterModules());
  }

  static List<RuntimeSchemaDialect> allRuntimeDialects() {
    PhysicalSchemaSnapshotCodec codec = snapshotCodec();
    return List.of(
        new PostgresqlRuntimeSchemaDialect(codec),
        new MysqlRuntimeSchemaDialect(codec),
        new KingbaseRuntimeSchemaDialect(codec),
        new DmRuntimeSchemaDialect(codec),
        new OracleRuntimeSchemaDialect(codec),
        new SqlServerRuntimeSchemaDialect(codec));
  }

  static RuntimeSchemaDialectResolver resolver() {
    return new RuntimeSchemaDialectResolver(allRuntimeDialects());
  }

  static RelDataTypeFactory typeFactory() {
    return new JavaTypeFactoryImpl(new RuntimeRecordTypeSystem());
  }

  static SqlDialect createRecordSqlDialect(
      final RuntimeSchemaDialect dialect,
      final String productName,
      final String productVersion,
      final int majorVersion,
      final String quoteString)
      throws SQLException {
    DatabaseMetaData metadata = mock(DatabaseMetaData.class);
    when(metadata.getDatabaseProductName()).thenReturn(productName);
    when(metadata.getDatabaseProductVersion()).thenReturn(productVersion);
    when(metadata.getDatabaseMajorVersion()).thenReturn(majorVersion);
    when(metadata.getDatabaseMinorVersion()).thenReturn(0);
    when(metadata.getIdentifierQuoteString()).thenReturn(quoteString);
    when(metadata.storesLowerCaseIdentifiers()).thenReturn(false);
    when(metadata.storesUpperCaseIdentifiers()).thenReturn(false);
    when(metadata.storesMixedCaseIdentifiers()).thenReturn(true);
    when(metadata.supportsMixedCaseIdentifiers()).thenReturn(true);
    when(metadata.supportsMixedCaseQuotedIdentifiers()).thenReturn(true);
    boolean nullsLow = productName.toLowerCase(java.util.Locale.ROOT).contains("sql server")
        || productName.toLowerCase(java.util.Locale.ROOT).contains("mysql");
    when(metadata.nullsAreSortedLow()).thenReturn(nullsLow);
    when(metadata.nullsAreSortedHigh()).thenReturn(!nullsLow);
    return dialect.recordSqlDialectFactory().create(metadata);
  }

  static String renderSql(final SqlDialect sqlDialect, final String calciteSql) throws Exception {
    SqlNode parsed = SqlParser.create(calciteSql).parseStmt();
    return parsed.toSqlString(sqlDialect).getSql();
  }

  static JdbcDatabaseDialect.SupportContext supportContext(
      final String databaseType,
      final String productName,
      final String productVersion,
      final String schema,
      final String quoteString) {
    return new JdbcDatabaseDialect.SupportContext(
        databaseType,
        databaseType + ".Driver",
        productName,
        productVersion,
        "runtime_db",
        schema,
        quoteString,
        Map.of());
  }

  static PhysicalSchemaTarget target(final String schema, final String table) {
    return new PhysicalSchemaTarget(
        "model-1",
        new RuntimeMetadataTarget("ds-1", "runtime_db", schema, table));
  }

  static PhysicalSchemaDefinition sampleSchema() {
    return new PhysicalSchemaDefinition(
        DnaRuntimeApiVersion.CURRENT,
        List.of(
            new LogicalFieldDefinition(
                "f-title",
                "title",
                "Title",
                LogicalFieldType.STRING,
                false,
                128,
                null,
                null,
                new LogicalValue(LogicalValueKind.STRING, "draft")),
            new LogicalFieldDefinition(
                "f-amount",
                "amount",
                "Amount",
                LogicalFieldType.DECIMAL,
                true,
                null,
                18,
                2,
                new LogicalValue(LogicalValueKind.DECIMAL, "10.50")),
            new LogicalFieldDefinition(
                "f-active",
                "active",
                "Active",
                LogicalFieldType.BOOLEAN,
                false,
                null,
                null,
                null,
                new LogicalValue(LogicalValueKind.BOOLEAN, "true")),
            new LogicalFieldDefinition(
                "f-notes", "notes", "Notes", LogicalFieldType.TEXT, true, null, null, null, null),
            new LogicalFieldDefinition(
                "f-payload", "payload", "Payload", LogicalFieldType.JSON, true, null, null, null, null)),
        List.of());
  }
}
