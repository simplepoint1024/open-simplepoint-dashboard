package org.simplepoint.plugin.dna.runtime.service.schema;

import java.sql.Types;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import org.apache.calcite.sql.SqlDialectFactory;
import org.apache.calcite.sql.SqlDialects;
import org.simplepoint.plugin.dna.core.api.spi.JdbcDatabaseDialect;
import org.simplepoint.plugin.dna.runtime.api.dialect.CapabilityConstraintOperator;
import org.simplepoint.plugin.dna.runtime.api.dialect.CapabilityConstraintType;
import org.simplepoint.plugin.dna.runtime.api.dialect.DatabaseIdentity;
import org.simplepoint.plugin.dna.runtime.api.dialect.DialectCapability;
import org.simplepoint.plugin.dna.runtime.api.dialect.DialectOperation;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeErrorCode;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalFieldDefinition;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalFieldType;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalValueKind;
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalColumnSnapshot;
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalStorageType;
import org.springframework.stereotype.Component;

/** Dameng DM8 executable schema dialect with DM8 DDL, type mapping, and Record SQL rendering. */
@Component
public class DmRuntimeSchemaDialect extends AbstractRuntimeSchemaDialect {

  /** Creates the Dameng DM8 schema dialect. */
  public DmRuntimeSchemaDialect(final PhysicalSchemaSnapshotCodec snapshotCodec) {
    super(snapshotCodec);
  }

  @Override
  public SqlDialectFactory recordSqlDialectFactory() {
    return metadata -> new DmRuntimeRecordSqlDialect(SqlDialects.createContext(metadata));
  }

  @Override
  public String dialectId() {
    return "dm";
  }

  @Override
  public RecordWriteFenceSql recordWriteFenceSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final PhysicalSchemaTarget model) {
    String table = qualifiedTable(coreDialect, context, RecordWriteFenceSchema.target(model));
    Function<String, String> quote = field -> quoteIdentifier(coreDialect, context, field);
    String select = RecordWriteFenceSql.selectClause(table, quote, RecordWriteFenceSql.identityClause(quote));
    return RecordWriteFenceSql.compileMerge(
        table, quote, true, "", select + " FOR UPDATE", select + " FOR UPDATE", "");
  }

  @Override
  public RecordReferenceSql recordReferenceSql(
      final JdbcDatabaseDialect core,
      final JdbcDatabaseDialect.SupportContext context,
      final PhysicalSchemaTarget target,
      final String column) {
    String table = qualifiedTable(core, context, target);
    Function<String, String> quote = field -> quoteIdentifier(core, context, field);
    String identity = quote.apply("tenant_id") + " = ? AND " + quote.apply("id") + " = ?";
    String lock = "SELECT " + quote.apply("deleted_at") + " FROM " + table + " WHERE " + identity + " FOR UPDATE";
    String incoming = buildSingleRowProbeSql(
        "SELECT 1 FROM " + table + " WHERE " + quote.apply("tenant_id") + " = ? AND "
            + quote.apply(column) + " = ?");
    return RecordReferenceSql.compile(table, column, quote, lock, incoming, lock);
  }

  @Override
  public boolean supports(final DatabaseIdentity database) {
    String product = database.productName().toLowerCase(Locale.ROOT);
    return !product.contains("kingbase")
        && (product.equals("dm")
            || product.startsWith("dm ")
            || product.startsWith("dm_")
            || product.startsWith("dm-")
            || product.contains("dm dbms")
            || product.contains("dm8")
            || product.contains("dameng"));
  }

  @Override
  int minimumMajorVersion() {
    return 8;
  }

  @Override
  int maxIdentifierLength() {
    return 128;
  }

  @Override
  int maxParameterCount() {
    return 32_767;
  }

  @Override
  boolean defaultBeforeNullability() {
    return true;
  }

  @Override
  void declareAdditionalCapabilities(
      final EnumMap<DialectOperation, DialectCapability> capabilities) {
    capabilities.put(DialectOperation.CREATE_NAMESPACE, DialectCapability.supported());
    capabilities.put(DialectOperation.DROP_TABLE, DialectCapability.supported());
    capabilities.put(DialectOperation.ATOMIC_DDL, DialectCapability.supported());
    capabilities.put(
        DialectOperation.TRANSACTIONAL_DDL,
        limited(
            CapabilityConstraintType.DDL_TRANSACTION_MODE,
            CapabilityConstraintOperator.EQUALS,
            "IMPLICIT_COMMIT"));
    capabilities.put(DialectOperation.DML_GENERATED_KEYS, DialectCapability.supported());
    capabilities.put(DialectOperation.ADD_FOREIGN_KEY, DialectCapability.supported());
    capabilities.put(DialectOperation.DROP_FOREIGN_KEY, DialectCapability.supported());
    capabilities.put(DialectOperation.ADD_COLUMN, DialectCapability.supported());
    capabilities.put(DialectOperation.DROP_COLUMN, DialectCapability.supported());
    capabilities.put(DialectOperation.RENAME_COLUMN, DialectCapability.supported());
    capabilities.put(DialectOperation.ALTER_COLUMN_TYPE, DialectCapability.supported());
    capabilities.put(DialectOperation.ALTER_COLUMN_LENGTH, DialectCapability.supported());
    capabilities.put(DialectOperation.ALTER_COLUMN_PRECISION, DialectCapability.supported());
    capabilities.put(DialectOperation.ALTER_COLUMN_NULLABILITY, DialectCapability.supported());
    capabilities.put(DialectOperation.ALTER_COLUMN_DEFAULT, DialectCapability.supported());
    capabilities.put(DialectOperation.DROP_INDEX, DialectCapability.supported());
  }

  @Override
  void validateDefaultSupport(final LogicalFieldDefinition field) {
    if (field.defaultValue() != null
        && field.defaultValue().kind() != LogicalValueKind.NULL
        && Set.of(LogicalFieldType.TEXT, LogicalFieldType.JSON, LogicalFieldType.BINARY)
            .contains(field.type())) {
      throw new DnaRuntimeException(
          DnaRuntimeErrorCode.DIALECT_OPERATION_UNSUPPORTED,
          "DM8 portable publication does not support defaults for " + field.type());
    }
  }

  @Override
  PhysicalStorageType expectedStorageType(final LogicalFieldDefinition field) {
    if (field.type() == LogicalFieldType.UUID) {
      return PhysicalStorageType.STRING;
    }
    if (field.type() == LogicalFieldType.JSON) {
      return PhysicalStorageType.TEXT;
    }
    return super.expectedStorageType(field);
  }

  @Override
  Integer expectedLength(
      final LogicalFieldDefinition field,
      final PhysicalStorageType storageType) {
    return field.type() == LogicalFieldType.UUID
        ? Integer.valueOf(36) : super.expectedLength(field, storageType);
  }

  @Override
  ColumnSpec adaptSystemColumn(final ColumnSpec column) {
    if (column.snapshot().storageType() != PhysicalStorageType.UUID) {
      return column;
    }
    return new ColumnSpec(
        new PhysicalColumnSnapshot(
            column.snapshot().name(),
            PhysicalStorageType.STRING,
            36,
            null,
            null,
            column.snapshot().nullable(),
            column.snapshot().defaultValue(),
            column.snapshot().comment()),
        column.defaultSql());
  }

  @Override
  String qualifiedTable(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final PhysicalSchemaTarget target) {
    return coreDialect.qualifyName(
        null,
        normalize(target.metadataTarget().schemaName()),
        target.metadataTarget().tableName(),
        context);
  }

  @Override
  String nativeType(final PhysicalColumnSnapshot column) {
    return switch (column.storageType()) {
      case STRING -> "VARCHAR(" + column.length() + ")";
      case TEXT -> "CLOB";
      case BOOLEAN -> "BIT";
      case INT32 -> "INT";
      case INT64 -> "BIGINT";
      case DECIMAL -> "NUMBER(" + column.precision() + ',' + column.scale() + ')';
      case DATE -> "DATE";
      case TIME -> "TIME(6)";
      case DATETIME -> "TIMESTAMP(6) WITH TIME ZONE";
      case UUID -> "VARCHAR(36)";
      case JSON -> "CLOB";
      case BINARY -> "BLOB";
    };
  }

  @Override
  String renderDefault(final LogicalFieldDefinition field) {
    if (field.defaultValue() == null || field.defaultValue().kind() == LogicalValueKind.NULL) {
      return null;
    }
    if (field.defaultValue().kind() == LogicalValueKind.BOOLEAN) {
      return "true".equalsIgnoreCase(field.defaultValue().canonicalValue()) ? "1" : "0";
    }
    return super.renderDefault(field);
  }

  @Override
  PhysicalStorageType normalizeStorageType(final String rawTypeName, final int jdbcType) {
    String typeName = rawTypeName == null ? "" : rawTypeName.toLowerCase(Locale.ROOT).trim();
    if (typeName.contains("json")) {
      return PhysicalStorageType.JSON;
    }
    if (typeName.equals("clob") || typeName.equals("text") || typeName.equals("longvarchar")
        || jdbcType == Types.CLOB || jdbcType == Types.LONGVARCHAR) {
      return PhysicalStorageType.TEXT;
    }
    if (typeName.contains("blob") || typeName.contains("binary") || typeName.equals("image")
        || typeName.equals("raw") || jdbcType == Types.BLOB || jdbcType == Types.BINARY
        || jdbcType == Types.VARBINARY) {
      return PhysicalStorageType.BINARY;
    }
    if (typeName.startsWith("timestamp")) {
      return PhysicalStorageType.DATETIME;
    }
    if (typeName.startsWith("time")) {
      return PhysicalStorageType.TIME;
    }
    if (typeName.equals("date")) {
      return PhysicalStorageType.DATE;
    }
    if (typeName.equals("bit") || typeName.equals("tinyint") || typeName.equals("bool")
        || typeName.equals("boolean") || jdbcType == Types.BIT || jdbcType == Types.BOOLEAN) {
      return PhysicalStorageType.BOOLEAN;
    }
    if (typeName.equals("bigint") || jdbcType == Types.BIGINT) {
      return PhysicalStorageType.INT64;
    }
    if (typeName.equals("int") || typeName.equals("integer") || typeName.equals("pls_integer")
        || jdbcType == Types.INTEGER) {
      return PhysicalStorageType.INT32;
    }
    if (typeName.startsWith("number") || typeName.startsWith("numeric")
        || typeName.startsWith("dec")) {
      return PhysicalStorageType.DECIMAL;
    }
    if (typeName.contains("char") || jdbcType == Types.VARCHAR || jdbcType == Types.CHAR
        || jdbcType == Types.NVARCHAR) {
      return PhysicalStorageType.STRING;
    }
    throw new DnaRuntimeException(
        DnaRuntimeErrorCode.SCHEMA_DRIFT_DETECTED,
        "Unsupported DM physical column type: " + rawTypeName);
  }

  @Override
  String buildCreateNamespaceSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final String namespace) {
    return "CREATE SCHEMA " + quoteIdentifier(coreDialect, context, namespace);
  }

  @Override
  String buildTableCommentSql(final String qualifiedTable, final String comment) {
    return "COMMENT ON TABLE " + qualifiedTable + " IS " + quoteLiteral(comment);
  }

  @Override
  String buildColumnCommentSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final String qualifiedTable,
      final ColumnSpec column) {
    return "COMMENT ON COLUMN " + qualifiedTable + '.'
        + quoteIdentifier(coreDialect, context, column.snapshot().name())
        + " IS " + quoteLiteral(column.snapshot().comment());
  }

  @Override
  String buildAddColumnSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final String qualifiedTable,
      final ColumnSpec column) {
    return "ALTER TABLE " + qualifiedTable + " ADD COLUMN "
        + columnDefinition(coreDialect, context, column);
  }

  @Override
  String buildRenameColumnSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final String qualifiedTable,
      final String oldName,
      final String newName) {
    return "ALTER TABLE " + qualifiedTable + " RENAME COLUMN "
        + quoteIdentifier(coreDialect, context, oldName) + " TO "
        + quoteIdentifier(coreDialect, context, newName);
  }

  @Override
  String buildAlterColumnSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final String qualifiedTable,
      final ColumnSpec column) {
    StringBuilder sql = new StringBuilder("ALTER TABLE ")
        .append(qualifiedTable)
        .append(" MODIFY ")
        .append(quoteIdentifier(coreDialect, context, column.snapshot().name()))
        .append(' ')
        .append(nativeType(column.snapshot()));
    if (column.defaultSql() != null) {
      sql.append(" DEFAULT ").append(column.defaultSql());
    } else {
      sql.append(" DEFAULT NULL");
    }
    sql.append(column.snapshot().nullable() ? " NULL" : " NOT NULL");
    return sql.toString();
  }

  @Override
  String buildDropColumnSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final String qualifiedTable,
      final String columnName) {
    return "ALTER TABLE " + qualifiedTable + " DROP COLUMN "
        + quoteIdentifier(coreDialect, context, columnName);
  }

  @Override
  String buildDropIndexSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final PhysicalSchemaTarget target,
      final String qualifiedTable,
      final String indexName) {
    String schema = normalize(target.metadataTarget().schemaName());
    return "DROP INDEX " + coreDialect.qualifyName(null, schema, indexName, context);
  }
}
