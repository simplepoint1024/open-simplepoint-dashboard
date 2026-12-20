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
import org.simplepoint.plugin.dna.core.service.dialect.KingbaseJdbcDatabaseDialect;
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

class KingbaseRuntimeSchemaDialectTest {

  private final KingbaseRuntimeSchemaDialect dialect =
      new KingbaseRuntimeSchemaDialect(RuntimeDialectTestSupport.snapshotCodec());
  private final KingbaseJdbcDatabaseDialect coreDialect = new KingbaseJdbcDatabaseDialect();
  private final JdbcDatabaseDialect.SupportContext context =
      RuntimeDialectTestSupport.supportContext(
          "kingbase", "KingbaseES", "V008R006C008", "app_schema", "\"");

  @Test
  void resolvesUniquelyWithoutCollidingWithPostgresqlOrOtherDialects() {
    RuntimeSchemaDialectResolver resolver = RuntimeDialectTestSupport.resolver();

    assertThat(resolver.resolve(RuntimeDialectTestSupport.KINGBASE).dialectId())
        .isEqualTo("kingbase");
    assertThat(resolver.resolve(RuntimeDialectTestSupport.KINGBASE_PG_COMPAT).dialectId())
        .isEqualTo("kingbase");
    assertThat(resolver.resolve(RuntimeDialectTestSupport.POSTGRESQL).dialectId())
        .isEqualTo("postgresql");
    assertThat(resolver.resolve(RuntimeDialectTestSupport.MYSQL).dialectId())
        .isEqualTo("mysql");
    assertThat(resolver.resolve(RuntimeDialectTestSupport.DM8).dialectId())
        .isEqualTo("dm");
    assertThat(resolver.resolve(RuntimeDialectTestSupport.ORACLE_19C).dialectId())
        .isEqualTo("oracle");
    assertThat(resolver.resolve(RuntimeDialectTestSupport.SQLSERVER_2019).dialectId())
        .isEqualTo("sqlserver");
    assertThatThrownBy(() -> resolver.resolve(RuntimeDialectTestSupport.UNKNOWN_H2))
        .isInstanceOfSatisfying(
            DnaRuntimeException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(DnaRuntimeErrorCode.DIALECT_CAPABILITY_UNKNOWN));
  }

  @Test
  void advertisesCapabilitiesAndRejectsUnsupportedMajorVersion() {
    var descriptor = dialect.describe(RuntimeDialectTestSupport.KINGBASE);
    assertThat(descriptor.dialectId()).isEqualTo("kingbase");
    assertThat(descriptor.supportTier()).isEqualTo(DialectSupportTier.SUPPORTED);
    descriptor.requireSupported(DialectOperation.CREATE_NAMESPACE);
    descriptor.requireSupported(DialectOperation.CREATE_TABLE);
    descriptor.requireSupported(DialectOperation.DROP_TABLE);
    descriptor.requireSupported(DialectOperation.TRANSACTIONAL_DDL);
    descriptor.requireSupported(DialectOperation.DML_RETURNING);

    DatabaseIdentity oldKingbase = new DatabaseIdentity("KingbaseES", "V7", 7, 0);
    assertThatThrownBy(() -> dialect.describe(oldKingbase))
        .isInstanceOfSatisfying(
            DnaRuntimeException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(DnaRuntimeErrorCode.DIALECT_OPERATION_UNSUPPORTED));
  }

  @Test
  void generatesKingbaseDdlStatementsAndEscapesIdentifiersSafely() {
    PhysicalSchemaTarget target = RuntimeDialectTestSupport.target("app_schema", "orders");
    String qualifiedTable = dialect.qualifiedTable(coreDialect, context, target);
    assertThat(qualifiedTable).isEqualTo("\"app_schema\".\"orders\"");

    assertThat(dialect.buildCreateNamespaceSql(coreDialect, context, "app_schema"))
        .isEqualTo("CREATE SCHEMA IF NOT EXISTS \"app_schema\"");

    AbstractRuntimeSchemaDialect.ColumnSpec idCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot("id", PhysicalStorageType.STRING, 36, null, null, false, null, "ID"),
            null);
    AbstractRuntimeSchemaDialect.ColumnSpec titleCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot(
                "title", PhysicalStorageType.STRING, 128, null, null, false, "STRING:draft", "Order 'title'"),
            "'draft'");
    AbstractRuntimeSchemaDialect.ColumnSpec amountCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot(
                "amount", PhysicalStorageType.DECIMAL, null, 18, 2, true, null, "Amount"),
            null);
    AbstractRuntimeSchemaDialect.ColumnSpec enabledCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot(
                "enabled", PhysicalStorageType.BOOLEAN, null, null, null, false, "BOOLEAN:true", "Enabled"),
            "true");
    AbstractRuntimeSchemaDialect.ColumnSpec occurredCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot(
                "occurred_at", PhysicalStorageType.DATETIME, null, null, null, true, null, "Occurred"),
            null);
    AbstractRuntimeSchemaDialect.ColumnSpec payloadCol =
        new AbstractRuntimeSchemaDialect.ColumnSpec(
            new PhysicalColumnSnapshot(
                "payload", PhysicalStorageType.JSON, null, null, null, true, null, "Payload"),
            dialect.renderDefault(
                new LogicalFieldDefinition(
                    "f-json",
                    "payload",
                    "Payload",
                    LogicalFieldType.JSON,
                    true,
                    null,
                    null,
                    null,
                    new LogicalValue(LogicalValueKind.JSON, "{}"))));

    String createTable = dialect.buildCreateTableSql(
        coreDialect, context, qualifiedTable,
        List.of(idCol, titleCol, amountCol, enabledCol, occurredCol, payloadCol));
    assertThat(createTable)
        .startsWith("CREATE TABLE \"app_schema\".\"orders\" (")
        .contains("\"id\" VARCHAR(36) NOT NULL")
        .contains("\"title\" VARCHAR(128) NOT NULL DEFAULT 'draft'")
        .contains("\"amount\" NUMERIC(18,2)")
        .contains("\"enabled\" BOOLEAN NOT NULL DEFAULT true")
        .contains("\"occurred_at\" TIMESTAMPTZ(6)")
        .contains("\"payload\" JSONB DEFAULT '{}'::jsonb")
        .contains("PRIMARY KEY (\"id\")");

    assertThat(dialect.buildAddColumnSql(coreDialect, context, qualifiedTable, amountCol))
        .isEqualTo("ALTER TABLE \"app_schema\".\"orders\" ADD COLUMN \"amount\" NUMERIC(18,2)");

    assertThat(dialect.buildAlterColumnSql(coreDialect, context, qualifiedTable, titleCol))
        .isEqualTo(
            "ALTER TABLE \"app_schema\".\"orders\" ALTER COLUMN \"title\" TYPE VARCHAR(128)"
                + " USING \"title\"::VARCHAR(128), ALTER COLUMN \"title\" SET NOT NULL,"
                + " ALTER COLUMN \"title\" SET DEFAULT 'draft'");

    assertThat(dialect.buildRenameColumnSql(coreDialect, context, qualifiedTable, "title", "subject"))
        .isEqualTo("ALTER TABLE \"app_schema\".\"orders\" RENAME COLUMN \"title\" TO \"subject\"");

    assertThat(dialect.buildDropColumnSql(coreDialect, context, qualifiedTable, "amount"))
        .isEqualTo("ALTER TABLE \"app_schema\".\"orders\" DROP COLUMN \"amount\"");

    PhysicalIndexSnapshot regularIndex =
        new PhysicalIndexSnapshot("idx_orders_title", List.of("title", "amount"), false, false);
    PhysicalIndexSnapshot uniqueIndex =
        new PhysicalIndexSnapshot("uq_orders_title", List.of("title"), true, false);
    assertThat(dialect.buildCreateIndexSql(coreDialect, context, qualifiedTable, regularIndex))
        .isEqualTo(
            "CREATE INDEX \"idx_orders_title\" ON \"app_schema\".\"orders\" (\"title\", \"amount\")");
    assertThat(dialect.buildCreateIndexSql(coreDialect, context, qualifiedTable, uniqueIndex))
        .isEqualTo("CREATE UNIQUE INDEX \"uq_orders_title\" ON \"app_schema\".\"orders\" (\"title\")");

    assertThat(dialect.buildDropIndexSql(coreDialect, context, target, qualifiedTable, "idx_orders_title"))
        .isEqualTo("DROP INDEX \"app_schema\".\"idx_orders_title\"");
    assertThat(dialect.buildDropTableSql(coreDialect, context, qualifiedTable))
        .isEqualTo("DROP TABLE \"app_schema\".\"orders\"");
    assertThat(dialect.buildColumnCommentSql(coreDialect, context, qualifiedTable, titleCol))
        .isEqualTo("COMMENT ON COLUMN \"app_schema\".\"orders\".\"title\" IS 'Order ''title'''");

    // Identifier quoting must neutralize embedded double quotes / SQL injection payloads.
    String malicious = "col\"; DROP TABLE users; --";
    assertThat(dialect.buildDropColumnSql(coreDialect, context, qualifiedTable, malicious))
        .isEqualTo(
            "ALTER TABLE \"app_schema\".\"orders\" DROP COLUMN \"col\"\"; DROP TABLE users; --\"");

    assertThat(dialect.normalizeStorageType("timestamptz", Types.TIMESTAMP_WITH_TIMEZONE))
        .isEqualTo(PhysicalStorageType.DATETIME);
    assertThat(dialect.normalizeStorageType("jsonb", Types.OTHER))
        .isEqualTo(PhysicalStorageType.JSON);
    assertThat(dialect.normalizeStorageType("bool", Types.BOOLEAN))
        .isEqualTo(PhysicalStorageType.BOOLEAN);
  }

  @Test
  void rendersKingbaseRecordSqlWithLimitOffsetFilteringSortingAndMutations() throws Exception {
    SqlDialect sqlDialect = RuntimeDialectTestSupport.createRecordSqlDialect(
        dialect, "KingbaseES", "V008R006C008", 8, "\"");

    String pageSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, RuntimeDialectTestSupport.PAGE_SELECT_SQL);
    assertThat(pageSql)
        .contains("SELECT \"id\", \"record_version\", \"title\", \"amount\"")
        .contains("FROM \"runtime\".\"orders\"")
        .contains("WHERE \"tenant_id\" = ? AND \"deleted_at\" IS NULL AND \"amount\" > ?")
        .contains("ORDER BY \"title\" DESC, \"id\"")
        .contains("LIMIT 20")
        .contains("OFFSET 40");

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
        .contains("WHERE \"tenant_id\" = ? AND \"id\" = ? AND \"deleted_at\" IS NULL");

    String softDeleteSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, RuntimeDialectTestSupport.SOFT_DELETE_SQL);
    assertThat(softDeleteSql)
        .contains("UPDATE \"runtime\".\"orders\"")
        .contains("SET \"deleted_at\" = CAST(? AS TIMESTAMP(6))");

    String jsonValueSql = RuntimeDialectTestSupport.renderSql(
        sqlDialect, "SELECT JSON_VALUE(\"payload\", '$') FROM \"runtime\".\"orders\"");
    assertThat(jsonValueSql).contains("#>> '{}'");

    RelDataTypeFactory typeFactory = RuntimeDialectTestSupport.typeFactory();
    assertThat(sqlDialect.getCastSpec(typeFactory.createSqlType(SqlTypeName.ANY))).isNull();

    RecordWriteFenceSql fence = dialect.recordWriteFenceSql(
        coreDialect, context, RuntimeDialectTestSupport.target("app_schema", "orders"));
    assertThat(fence.initialize()).contains("ON CONFLICT (\"id\") DO NOTHING");
    assertThat(fence.lockShared()).endsWith("FOR SHARE");
    assertThat(fence.lockExclusive()).endsWith("FOR UPDATE");
  }
}
