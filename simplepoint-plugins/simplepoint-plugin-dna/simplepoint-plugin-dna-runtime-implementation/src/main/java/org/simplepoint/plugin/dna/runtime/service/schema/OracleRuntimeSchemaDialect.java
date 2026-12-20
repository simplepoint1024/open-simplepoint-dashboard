package org.simplepoint.plugin.dna.runtime.service.schema;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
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
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalForeignKeySnapshot;
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalIndexSnapshot;
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalSchemaDefinition;
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalStorageType;
import org.springframework.stereotype.Component;

/** Oracle 19c/21c+ executable schema dialect with ALL_* catalog probes and Oracle DDL/Record SQL. */
@Component
public class OracleRuntimeSchemaDialect extends AbstractRuntimeSchemaDialect {

  private static final int MAX_VARCHAR2_CHARS = 4_000;
  private static final int PORTABLE_TIME_LENGTH = 15;

  private static final String TABLE_PROBE_BY_OWNER_SQL =
      "SELECT t.OWNER, t.TABLE_NAME, c.COMMENTS "
          + "FROM ALL_TABLES t "
          + "LEFT JOIN ALL_TAB_COMMENTS c "
          + "ON c.OWNER = t.OWNER AND c.TABLE_NAME = t.TABLE_NAME AND c.TABLE_TYPE = 'TABLE' "
          + "WHERE t.OWNER = ? AND t.TABLE_NAME = ?";

  private static final String TABLE_PROBE_CURRENT_SCHEMA_SQL =
      "SELECT t.OWNER, t.TABLE_NAME, c.COMMENTS "
          + "FROM ALL_TABLES t "
          + "LEFT JOIN ALL_TAB_COMMENTS c "
          + "ON c.OWNER = t.OWNER AND c.TABLE_NAME = t.TABLE_NAME AND c.TABLE_TYPE = 'TABLE' "
          + "WHERE t.OWNER = SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') AND t.TABLE_NAME = ?";

  private static final String COLUMNS_PROBE_SQL =
      "SELECT c.COLUMN_NAME, c.DATA_TYPE, c.CHAR_LENGTH, c.DATA_LENGTH, "
          + "c.DATA_PRECISION, c.DATA_SCALE, c.NULLABLE, c.DATA_DEFAULT, cc.COMMENTS "
          + "FROM ALL_TAB_COLUMNS c "
          + "LEFT JOIN ALL_COL_COMMENTS cc "
          + "ON cc.OWNER = c.OWNER AND cc.TABLE_NAME = c.TABLE_NAME AND cc.COLUMN_NAME = c.COLUMN_NAME "
          + "WHERE c.OWNER = ? AND c.TABLE_NAME = ? "
          + "ORDER BY c.COLUMN_ID";

  private static final String INDEXES_PROBE_SQL =
      "SELECT i.INDEX_NAME, i.UNIQUENESS, ic.COLUMN_NAME, ic.COLUMN_POSITION, c.CONSTRAINT_TYPE "
          + "FROM ALL_INDEXES i "
          + "JOIN ALL_IND_COLUMNS ic "
          + "ON ic.INDEX_OWNER = i.OWNER AND ic.INDEX_NAME = i.INDEX_NAME "
          + "LEFT JOIN ALL_CONSTRAINTS c "
          + "ON c.OWNER = i.TABLE_OWNER AND c.TABLE_NAME = i.TABLE_NAME "
          + "AND c.INDEX_NAME = i.INDEX_NAME AND c.CONSTRAINT_TYPE = 'P' "
          + "WHERE i.TABLE_OWNER = ? AND i.TABLE_NAME = ? "
          + "ORDER BY i.INDEX_NAME, ic.COLUMN_POSITION";

  /** Creates the Oracle 19c/21c+ schema dialect. */
  public OracleRuntimeSchemaDialect(final PhysicalSchemaSnapshotCodec snapshotCodec) {
    super(snapshotCodec);
  }

  @Override
  public SqlDialectFactory recordSqlDialectFactory() {
    return metadata -> new OracleRuntimeRecordSqlDialect(SqlDialects.createContext(metadata));
  }

  @Override
  public String dialectId() {
    return "oracle";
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
    return product.contains("oracle")
        && !product.contains("dameng")
        && !product.contains("dm dbms")
        && !product.contains("kingbase");
  }

  @Override
  int minimumMajorVersion() {
    return 19;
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
  PhysicalForeignKeySnapshot.Action foreignKeyAction() {
    return PhysicalForeignKeySnapshot.Action.NO_ACTION;
  }

  @Override
  String foreignKeyReferentialClause() {
    return "";
  }

  @Override
  String buildSingleRowProbeSql(final String selectSql) {
    return selectSql + " FETCH FIRST 1 ROWS ONLY";
  }

  @Override
  void declareAdditionalCapabilities(
      final EnumMap<DialectOperation, DialectCapability> capabilities) {
    capabilities.put(DialectOperation.DROP_TABLE, DialectCapability.supported());
    capabilities.put(DialectOperation.ATOMIC_DDL, DialectCapability.supported());
    capabilities.put(
        DialectOperation.TRANSACTIONAL_DDL,
        limited(
            CapabilityConstraintType.DDL_TRANSACTION_MODE,
            CapabilityConstraintOperator.EQUALS,
            "IMPLICIT_COMMIT"));
    capabilities.put(DialectOperation.DML_RETURNING, DialectCapability.supported());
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
  void validateSchema(final PhysicalSchemaDefinition schema) {
    boolean exceeds = schema.fields().stream()
        .filter(field -> field.type() == LogicalFieldType.STRING)
        .anyMatch(field -> field.length() != null && field.length() > MAX_VARCHAR2_CHARS);
    if (exceeds) {
      throw new DnaRuntimeException(
          DnaRuntimeErrorCode.SCHEMA_INVALID,
          "Oracle portable VARCHAR2 length cannot exceed 4000 characters");
    }
  }

  @Override
  void validateDefaultSupport(final LogicalFieldDefinition field) {
    if (field.defaultValue() != null
        && field.defaultValue().kind() != LogicalValueKind.NULL
        && Set.of(LogicalFieldType.TEXT, LogicalFieldType.JSON, LogicalFieldType.BINARY)
            .contains(field.type())) {
      throw new DnaRuntimeException(
          DnaRuntimeErrorCode.DIALECT_OPERATION_UNSUPPORTED,
          "Oracle portable publication does not support defaults for " + field.type());
    }
  }

  @Override
  PhysicalStorageType expectedStorageType(final LogicalFieldDefinition field) {
    if (field.type() == LogicalFieldType.UUID || field.type() == LogicalFieldType.TIME) {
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
    if (field.type() == LogicalFieldType.UUID) {
      return Integer.valueOf(36);
    }
    if (field.type() == LogicalFieldType.TIME) {
      return Integer.valueOf(PORTABLE_TIME_LENGTH);
    }
    return super.expectedLength(field, storageType);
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
      case STRING -> "VARCHAR2(" + column.length() + " CHAR)";
      case TEXT -> "CLOB";
      case BOOLEAN -> "NUMBER(1)";
      case INT32 -> "NUMBER(10)";
      case INT64 -> "NUMBER(19)";
      case DECIMAL -> "NUMBER(" + column.precision() + ',' + column.scale() + ')';
      case DATE -> "DATE";
      case TIME -> "VARCHAR2(" + PORTABLE_TIME_LENGTH + " CHAR)";
      case DATETIME -> "TIMESTAMP(6) WITH TIME ZONE";
      case UUID -> "VARCHAR2(36 CHAR)";
      case JSON -> "CLOB";
      case BINARY -> "BLOB";
    };
  }

  @Override
  String renderDefault(final LogicalFieldDefinition field) {
    if (field.defaultValue() == null || field.defaultValue().kind() == LogicalValueKind.NULL) {
      return null;
    }
    String canonical = field.defaultValue().canonicalValue();
    return switch (field.defaultValue().kind()) {
      case BOOLEAN -> "true".equalsIgnoreCase(canonical) ? "1" : "0";
      case DATE -> "DATE " + quoteLiteral(canonical);
      case DATETIME -> "TIMESTAMP " + quoteLiteral(canonical.replace('T', ' ').replace("Z", " +00:00"));
      default -> super.renderDefault(field);
    };
  }

  @Override
  String canonicalActualDefault(final PhysicalStorageType storageType, final String rawDefault) {
    String value = normalize(rawDefault);
    if (value == null) {
      return null;
    }
    String upper = value.toUpperCase(Locale.ROOT);
    if (upper.startsWith("DATE '") && value.endsWith("'")) {
      value = value.substring(5).trim();
    } else if (upper.startsWith("TIMESTAMP '") && value.endsWith("'")) {
      value = value.substring(10).trim();
    }
    return super.canonicalActualDefault(storageType, value);
  }

  @Override
  PhysicalStorageType normalizeStorageType(final String rawTypeName, final int jdbcType) {
    return normalizeStorageType(rawTypeName, jdbcType, null, null);
  }

  PhysicalStorageType normalizeStorageType(
      final String rawTypeName,
      final int jdbcType,
      final Integer precision,
      final Integer scale) {
    String typeName = rawTypeName == null ? "" : rawTypeName.toLowerCase(Locale.ROOT).trim();
    if (typeName.equals("json")) {
      return PhysicalStorageType.JSON;
    }
    if (typeName.equals("clob") || typeName.equals("nclob") || typeName.equals("long")
        || jdbcType == Types.CLOB || jdbcType == Types.NCLOB) {
      return PhysicalStorageType.TEXT;
    }
    if (typeName.equals("blob") || typeName.equals("raw") || typeName.equals("long raw")
        || jdbcType == Types.BLOB || jdbcType == Types.BINARY || jdbcType == Types.VARBINARY) {
      return PhysicalStorageType.BINARY;
    }
    if (typeName.startsWith("timestamp")) {
      return PhysicalStorageType.DATETIME;
    }
    if (typeName.equals("date")) {
      return PhysicalStorageType.DATE;
    }
    if (typeName.equals("number(1)") || typeName.equals("boolean") || jdbcType == Types.BOOLEAN) {
      return PhysicalStorageType.BOOLEAN;
    }
    if (typeName.equals("number(10)") || typeName.equals("integer") || typeName.equals("int")) {
      return PhysicalStorageType.INT32;
    }
    if (typeName.equals("number(19)")) {
      return PhysicalStorageType.INT64;
    }
    if (typeName.startsWith("number") || typeName.startsWith("numeric")
        || typeName.startsWith("decimal")) {
      if (scale != null && scale == 0 && precision != null) {
        if (precision == 1) {
          return PhysicalStorageType.BOOLEAN;
        }
        if (precision == 10) {
          return PhysicalStorageType.INT32;
        }
        if (precision == 19) {
          return PhysicalStorageType.INT64;
        }
      }
      return PhysicalStorageType.DECIMAL;
    }
    if (typeName.contains("char") || jdbcType == Types.VARCHAR || jdbcType == Types.CHAR
        || jdbcType == Types.NVARCHAR) {
      return PhysicalStorageType.STRING;
    }
    throw new DnaRuntimeException(
        DnaRuntimeErrorCode.SCHEMA_DRIFT_DETECTED,
        "Unsupported Oracle physical column type: " + rawTypeName);
  }

  /** Returns the parameterized Oracle ALL_TABLES existence probe query. */
  String tableProbeSql(final boolean hasOwner) {
    return hasOwner ? TABLE_PROBE_BY_OWNER_SQL : TABLE_PROBE_CURRENT_SCHEMA_SQL;
  }

  /** Returns the parameterized Oracle ALL_TAB_COLUMNS inspection probe query. */
  String columnProbeSql() {
    return COLUMNS_PROBE_SQL;
  }

  /** Returns the parameterized Oracle ALL_INDEXES inspection probe query. */
  String indexProbeSql() {
    return INDEXES_PROBE_SQL;
  }

  @Override
  TableIdentity findTable(
      final Connection connection,
      final DatabaseMetaData metadata,
      final String catalog,
      final String schema,
      final String table)
      throws SQLException {
    String owner = normalize(schema);
    if (owner != null) {
      try (PreparedStatement statement = connection.prepareStatement(TABLE_PROBE_BY_OWNER_SQL)) {
        statement.setString(1, owner);
        statement.setString(2, table);
        try (ResultSet rows = statement.executeQuery()) {
          if (rows.next()) {
            return new TableIdentity(
                null,
                rows.getString("OWNER"),
                rows.getString("TABLE_NAME"),
                rows.getString("COMMENTS"));
          }
        }
      }
      return null;
    }
    try (PreparedStatement statement = connection.prepareStatement(TABLE_PROBE_CURRENT_SCHEMA_SQL)) {
      statement.setString(1, table);
      try (ResultSet rows = statement.executeQuery()) {
        if (rows.next()) {
          return new TableIdentity(
              null,
              rows.getString("OWNER"),
              rows.getString("TABLE_NAME"),
              rows.getString("COMMENTS"));
        }
      }
    }
    return null;
  }

  @Override
  List<PhysicalColumnSnapshot> loadColumns(
      final Connection connection,
      final DatabaseMetaData metadata,
      final String catalog,
      final String schema,
      final String table)
      throws SQLException {
    List<PhysicalColumnSnapshot> columns = new ArrayList<>();
    try (PreparedStatement statement = connection.prepareStatement(COLUMNS_PROBE_SQL)) {
      statement.setString(1, schema);
      statement.setString(2, table);
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          String typeName = rows.getString("DATA_TYPE");
          Integer charLength = nullableIntValue(rows, "CHAR_LENGTH");
          Integer dataLength = nullableIntValue(rows, "DATA_LENGTH");
          Integer precision = nullableIntValue(rows, "DATA_PRECISION");
          Integer scale = nullableIntValue(rows, "DATA_SCALE");
          PhysicalStorageType storageType =
              normalizeStorageType(typeName, Types.OTHER, precision, scale);
          Integer stringLength = charLength != null && charLength > 0 ? charLength : dataLength;
          boolean nullable = !"N".equalsIgnoreCase(rows.getString("NULLABLE"));
          columns.add(
              new PhysicalColumnSnapshot(
                  rows.getString("COLUMN_NAME"),
                  storageType,
                  storageType == PhysicalStorageType.STRING ? stringLength : null,
                  storageType == PhysicalStorageType.DECIMAL ? precision : null,
                  storageType == PhysicalStorageType.DECIMAL ? scale : null,
                  nullable,
                  canonicalActualDefault(storageType, rows.getString("DATA_DEFAULT")),
                  rows.getString("COMMENTS")));
        }
      }
    }
    return columns;
  }

  @Override
  List<PhysicalIndexSnapshot> loadIndexes(
      final Connection connection,
      final DatabaseMetaData metadata,
      final String catalog,
      final String schema,
      final String table)
      throws SQLException {
    Map<String, OracleIndexAccumulator> entries = new LinkedHashMap<>();
    try (PreparedStatement statement = connection.prepareStatement(INDEXES_PROBE_SQL)) {
      statement.setString(1, schema);
      statement.setString(2, table);
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          String indexName = normalize(rows.getString("INDEX_NAME"));
          String columnName = normalize(rows.getString("COLUMN_NAME"));
          if (indexName == null || columnName == null) {
            continue;
          }
          boolean unique = "UNIQUE".equalsIgnoreCase(rows.getString("UNIQUENESS"));
          boolean primary = "P".equalsIgnoreCase(rows.getString("CONSTRAINT_TYPE"));
          OracleIndexAccumulator accumulator =
              entries.computeIfAbsent(
                  indexName.toLowerCase(Locale.ROOT),
                  ignored -> new OracleIndexAccumulator(unique, primary));
          accumulator.columns().put(rows.getInt("COLUMN_POSITION"), columnName);
        }
      }
    }
    List<PhysicalIndexSnapshot> indexes = new ArrayList<>();
    for (Map.Entry<String, OracleIndexAccumulator> entry : entries.entrySet()) {
      OracleIndexAccumulator value = entry.getValue();
      List<String> columns = List.copyOf(value.columns().values());
      if (value.primary()) {
        indexes.add(new PhysicalIndexSnapshot("primary", columns, true, true));
      } else {
        indexes.add(new PhysicalIndexSnapshot(entry.getKey(), columns, value.unique(), false));
      }
    }
    return indexes;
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
    return "ALTER TABLE " + qualifiedTable + " ADD ("
        + columnDefinition(coreDialect, context, column) + ")";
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
        .append(" MODIFY (")
        .append(quoteIdentifier(coreDialect, context, column.snapshot().name()))
        .append(' ')
        .append(nativeType(column.snapshot()));
    if (column.defaultSql() != null) {
      sql.append(" DEFAULT ").append(column.defaultSql());
    } else {
      sql.append(" DEFAULT NULL");
    }
    sql.append(column.snapshot().nullable() ? " NULL" : " NOT NULL");
    sql.append(')');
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

  private static Integer nullableIntValue(final ResultSet resultSet, final String column)
      throws SQLException {
    int value = resultSet.getInt(column);
    return resultSet.wasNull() ? null : value;
  }

  private record OracleIndexAccumulator(
      boolean unique, boolean primary, TreeMap<Integer, String> columns) {
    private OracleIndexAccumulator(final boolean unique, final boolean primary) {
      this(unique, primary, new TreeMap<>());
    }
  }
}
