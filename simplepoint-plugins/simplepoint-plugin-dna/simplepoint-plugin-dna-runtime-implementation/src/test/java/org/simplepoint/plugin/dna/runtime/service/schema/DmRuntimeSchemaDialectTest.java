package org.simplepoint.plugin.dna.runtime.service.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Types;
import java.util.List;
import org.apache.calcite.rel.type.RelDataTypeFactory;
import org.apache.calcite.sql.SqlDialect;
import org.apache.calcite.sql.type.SqlTypeName;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.dna.core.api.spi.JdbcDatabaseDialect;
import org.simplepoint.plugin.dna.core.service.dialect.DamengJdbcDatabaseDialect;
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
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalStorageType;

class DmRuntimeSchemaDialectTest {

  private final DmRuntimeSchemaDialect dialect =
      new DmRuntimeSchemaDialect(RuntimeDialectTestSupport.snapshotCodec());
  private final DamengJdbcDatabaseDialect coreDialect = new DamengJdbcDatabaseDialect();
  private final JdbcDatabaseDialect.SupportContext context =
      RuntimeDialectTestSupport.supportContext("dm", "DM DBMS", "8.1.3.140", "APP_SCHEMA", "\"");

  @Test
  void resolvesDmProductVariantsUniquelyWithoutCollidingWithOtherDialects() {
    RuntimeSchemaDialectResolver resolver = RuntimeDialectTestSupport.resolver();

    assertThat(resolver.resolve(RuntimeDialectTestSupport.DM8).dialectId()).isEqualTo("dm");
    assertThat(resolver.resolve(RuntimeDialectTestSupport.DAMENG).dialectId()).isEqualTo("dm");
    assertThat(resolver.resolve(new DatabaseIdentity("DM", "8.1", 8, 1)).dialectId())
        .isEqualTo("dm");
    assertThat(resolver.resolve(new DatabaseIdentity("DM8", "8.1.3", 8, 1)).dialectId())
        .isEqualTo("dm");

    assertThat(dialect.supports(RuntimeDialectTestSupport.POSTGRESQL)).isFalse();
    assertThat(dialect.supports(RuntimeDialectTestSupport.MYSQL)).isFalse();
    assertThat(dialect.supports(RuntimeDialectTestSupport.KINGBASE)).isFalse();
    assertThat(dialect.supports(RuntimeDialectTestSupport.ORACLE_19C)).isFalse();
    assertThat(dialect.supports(RuntimeDialectTestSupport.SQLSERVER_2019)).isFalse();
    assertThat(dialect.supports(new DatabaseIdentity("AdminDB", "8.0", 8, 0))).isFalse();
  }

  @Test
  void advertisesDm8CapabilitiesAndRejectsLobDefaultsAndOldVersions() {
    var descriptor = dialect.describe(RuntimeDialectTestSupport.DM8);
    assertThat(descriptor.dialectId()).isEqualTo("dm");
    assertThat(descriptor.supportTier()).isEqualTo(DialectSupportTier.SUPPORTED);
    assertThat(descriptor.capabilities().get(DialectOperation.TRANSACTIONAL_DDL).supportLevel())
        .isEqualTo(CapabilitySupportLevel.SUPPORTED_WITH_LIMITS);
    descriptor.requireSupported(DialectOperation.CREATE_TABLE);
    descriptor.requireSupported(DialectOperation.DROP_TABLE);
    descriptor.requireSupported(DialectOperation.ADD_COLUMN);
    descriptor.requireSupported(DialectOperation.ALTER_COLUMN_TYPE);
    descriptor.requireSupported(DialectOperation.DROP_COLUMN);

    assertThatThrownBy(() -> dialect.describe(new DatabaseIdentity("DM DBMS", "7.6", 7, 6)))
        .isInstanceOfSatisfying(
            DnaRuntimeException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(DnaRuntimeErrorCode.DIALECT_OPERATION_UNSUPPORTED));

    LogicalFieldDefinition clobWithDefault = new LogicalFieldDefinition(
        "f-notes",
        "notes",
        "Notes",
        LogicalFieldType.TEXT,
        true,
        null,
        null,
        null,
        new LogicalValue(LogicalValueKind.STRING, "default text"));
    assertThatThrownBy(() -> dialect.validateDefaultSupport(clobWithDefault))
        .isInstanceOfSatisfying(
            DnaRuntimeException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(DnaRuntimeErrorCode.DIALECT_OPERATION_UNSUPPORTED));
  }

  @Test
  void generatesDm8DdlStatementsAndEscapesIdentifiersSafely() {
    PhysicalSchemaTarget target = RuntimeDialectTestSupport.target("APP_SCHEMA", "orders");
    String qualifiedTable = dialect.qualifiedTable(coreDialect, context, target);
    assertThat(qualifiedTable).isEqualTo("\"APP_SCHEMA\".\"orders\"");
    assertThat(dialect.buildCreateNamespaceSql(coreDialect, context, "APP_SCHEMA"))
        .isEqualTo("CREATE SCHEMA \"APP_SCHEMA\"");

    AbstractRuntimeSchemaDialect.ColumnSpec idCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot("id", PhysicalStorageType.STRING, 36, null, null, false, null, "ID"),
            null);
    AbstractRuntimeSchemaDialect.ColumnSpec titleCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot(
                "title", PhysicalStorageType.STRING, 128, null, null, false, "STRING:draft", "Order title"),
            "'draft'");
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
        List.of(idCol, titleCol, notesCol, amountCol, countCol, activeCol, occurredCol));
    assertThat(createTable)
        .startsWith("CREATE TABLE \"APP_SCHEMA\".\"orders\" (")
        .contains("\"title\" VARCHAR(128) DEFAULT 'draft' NOT NULL")
        .contains("\"notes\" CLOB")
        .contains("\"amount\" NUMBER(18,2)")
        .contains("\"total_count\" BIGINT DEFAULT 0 NOT NULL")
        .contains("\"active\" BIT DEFAULT 1 NOT NULL")
        .contains("\"occurred_at\" TIMESTAMP(6) WITH TIME ZONE")
        .contains("PRIMARY KEY (\"id\")");

    assertThat(dialect.buildAddColumnSql(coreDialect, context, qualifiedTable, amountCol))
        .isEqualTo("ALTER TABLE \"APP_SCHEMA\".\"orders\" ADD COLUMN \"amount\" NUMBER(18,2)");

    assertThat(dialect.buildAlterColumnSql(coreDialect, context, qualifiedTable, titleCol))
        .isEqualTo(
            "ALTER TABLE \"APP_SCHEMA\".\"orders\" MODIFY \"title\" VARCHAR(128) DEFAULT 'draft' NOT NULL");

    assertThat(dialect.buildAlterColumnSql(coreDialect, context, qualifiedTable, notesCol))
        .isEqualTo(
            "ALTER TABLE \"APP_SCHEMA\".\"orders\" MODIFY \"notes\" CLOB DEFAULT NULL NULL");

    assertThat(dialect.buildDropColumnSql(coreDialect, context, qualifiedTable, "amount"))
        .isEqualTo("ALTER TABLE \"APP_SCHEMA\".\"orders\" DROP COLUMN \"amount\"");

    PhysicalIndexSnapshot regularIndex =
        new PhysicalIndexSnapshot("idx_orders_title", List.of("title"), false, false);
    PhysicalIndexSnapshot uniqueIndex =
        new PhysicalIndexSnapshot("uq_orders_title", List.of("title", "active"), true, false);
    assertThat(dialect.buildCreateIndexSql(coreDialect, context, qualifiedTable, regularIndex))
        .isEqualTo("CREATE INDEX \"idx_orders_title\" ON \"APP_SCHEMA\".\"orders\" (\"title\")");
    assertThat(dialect.buildCreateIndexSql(coreDialect, context, qualifiedTable, uniqueIndex))
        .isEqualTo(
            "CREATE UNIQUE INDEX \"uq_orders_title\" ON \"APP_SCHEMA\".\"orders\" (\"title\", \"active\")");
    assertThat(dialect.buildDropIndexSql(coreDialect, context, target, qualifiedTable, "idx_orders_title"))
        .isEqualTo("DROP INDEX \"APP_SCHEMA\".\"idx_orders_title\"");
    assertThat(dialect.buildDropTableSql(coreDialect, context, qualifiedTable))
        .isEqualTo("DROP TABLE \"APP_SCHEMA\".\"orders\"");

    String malicious = "bad\"name; DROP TABLE dual; --";
    assertThat(dialect.buildDropColumnSql(coreDialect, context, qualifiedTable, malicious))
        .isEqualTo(
            "ALTER TABLE \"APP_SCHEMA\".\"orders\" DROP COLUMN \"bad\"\"name; DROP TABLE dual; --\"");

    assertThat(dialect.normalizeStorageType("DEC", Types.DECIMAL))
        .isEqualTo(PhysicalStorageType.DECIMAL);
    assertThat(dialect.normalizeStorageType("TINYINT", Types.TINYINT))
        .isEqualTo(PhysicalStorageType.BOOLEAN);
    assertThat(dialect.normalizeStorageType("CLOB", Types.CLOB))
        .isEqualTo(PhysicalStorageType.TEXT);
  }

  @Test
  void rendersDm8RecordSqlWithAnsiPaginationFilteringSortingAndMutations() throws Exception {
    SqlDialect sqlDialect = RuntimeDialectTestSupport.createRecordSqlDialect(
        dialect, "DM DBMS", "8.1.3.140", 8, "\"");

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
        .contains("SET \"title\" = ?")
        .contains("WHERE \"tenant_id\" = ? AND \"id\" = ?");

    String softDeleteSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, RuntimeDialectTestSupport.SOFT_DELETE_SQL);
    assertThat(softDeleteSql)
        .contains("UPDATE \"runtime\".\"orders\"")
        .contains("SET \"deleted_at\" = CAST(? AS TIMESTAMP(6))");

    RelDataTypeFactory typeFactory = RuntimeDialectTestSupport.typeFactory();
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.BOOLEAN))
        .toSqlString(sqlDialect).getSql()).isEqualTo("BIT");
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.TIMESTAMP, 6))
        .toSqlString(sqlDialect).getSql()).isEqualTo("TIMESTAMP(6)");
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.ANY))).isNull();

    RecordWriteFenceSql fence = dialect.recordWriteFenceSql(
        coreDialect, context, RuntimeDialectTestSupport.target("APP_SCHEMA", "orders"));
    assertThat(fence.initialize())
        .contains("MERGE INTO \"APP_SCHEMA\".\"simpoint_dna_record_write_fences_v1\"")
        .contains("FROM DUAL");
    assertThat(fence.lockShared()).endsWith("FOR UPDATE");
    assertThat(fence.lockExclusive()).endsWith("FOR UPDATE");

    RecordReferenceSql reference = dialect.recordReferenceSql(
        coreDialect, context, RuntimeDialectTestSupport.target("APP_SCHEMA", "orders"), "customer_id");
    assertThat(reference.lockTarget()).endsWith("FOR UPDATE");
    assertThat(reference.incoming()).endsWith("LIMIT 1");
  }
}
