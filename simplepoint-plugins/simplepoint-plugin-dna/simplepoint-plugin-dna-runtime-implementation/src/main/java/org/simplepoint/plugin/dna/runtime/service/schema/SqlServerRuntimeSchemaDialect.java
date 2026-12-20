package org.simplepoint.plugin.dna.runtime.service.schema;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

/** Microsoft SQL Server 2019+ executable schema dialect with INFORMATION_SCHEMA and sys.indexes probes. */
@Component
public class SqlServerRuntimeSchemaDialect extends AbstractRuntimeSchemaDialect {

  private static final int MAX_NVARCHAR_LENGTH = 4_000;
  private static final String DEFAULT_SCHEMA = "dbo";

  private static final String TABLE_PROBE_SQL =
      "SELECT t.TABLE_CATALOG, t.TABLE_SCHEMA, t.TABLE_NAME, "
          + "CAST(ep.value AS NVARCHAR(4000)) AS TABLE_COMMENT "
          + "FROM INFORMATION_SCHEMA.TABLES t "
          + "LEFT JOIN sys.schemas s ON s.name = t.TABLE_SCHEMA "
          + "LEFT JOIN sys.tables st ON st.schema_id = s.schema_id AND st.name = t.TABLE_NAME "
          + "LEFT JOIN sys.extended_properties ep "
          + "ON ep.major_id = st.object_id AND ep.minor_id = 0 AND ep.class = 1 "
          + "AND ep.name = N'MS_Description' "
          + "WHERE t.TABLE_TYPE = 'BASE TABLE' AND t.TABLE_SCHEMA = ? AND t.TABLE_NAME = ?";

  private static final String COLUMNS_PROBE_SQL =
      "SELECT c.COLUMN_NAME, c.DATA_TYPE, c.CHARACTER_MAXIMUM_LENGTH, "
          + "c.NUMERIC_PRECISION, c.NUMERIC_SCALE, c.IS_NULLABLE, c.COLUMN_DEFAULT, "
          + "CAST(ep.value AS NVARCHAR(4000)) AS COLUMN_COMMENT "
          + "FROM INFORMATION_SCHEMA.COLUMNS c "
          + "LEFT JOIN sys.schemas s ON s.name = c.TABLE_SCHEMA "
          + "LEFT JOIN sys.tables st ON st.schema_id = s.schema_id AND st.name = c.TABLE_NAME "
          + "LEFT JOIN sys.columns sc ON sc.object_id = st.object_id AND sc.name = c.COLUMN_NAME "
          + "LEFT JOIN sys.extended_properties ep "
          + "ON ep.major_id = st.object_id AND ep.minor_id = sc.column_id AND ep.class = 1 "
          + "AND ep.name = N'MS_Description' "
          + "WHERE c.TABLE_SCHEMA = ? AND c.TABLE_NAME = ? "
          + "ORDER BY c.ORDINAL_POSITION";

  private static final String INDEXES_PROBE_SQL =
      "SELECT i.name AS INDEX_NAME, i.is_unique AS IS_UNIQUE, i.is_primary_key AS IS_PRIMARY_KEY, "
          + "col.name AS COLUMN_NAME, ic.key_ordinal AS KEY_ORDINAL "
          + "FROM sys.indexes i "
          + "JOIN sys.tables t ON t.object_id = i.object_id "
          + "JOIN sys.schemas s ON s.schema_id = t.schema_id "
          + "JOIN sys.index_columns ic "
          + "ON ic.object_id = i.object_id AND ic.index_id = i.index_id AND ic.is_included_column = 0 "
          + "JOIN sys.columns col ON col.object_id = ic.object_id AND col.column_id = ic.column_id "
          + "WHERE i.name IS NOT NULL AND i.type > 0 AND s.name = ? AND t.name = ? "
          + "ORDER BY i.name, ic.key_ordinal";

  /** Creates the SQL Server 2019+ schema dialect. */
  public SqlServerRuntimeSchemaDialect(final PhysicalSchemaSnapshotCodec snapshotCodec) {
    super(snapshotCodec);
  }

  @Override
  public SqlDialectFactory recordSqlDialectFactory() {
    return metadata -> new SqlServerRuntimeRecordSqlDialect(SqlDialects.createContext(metadata));
  }

  @Override
  public String dialectId() {
    return "sqlserver";
  }

  @Override
  public RecordWriteFenceSql recordWriteFenceSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final PhysicalSchemaTarget model) {
    String table = qualifiedTable(coreDialect, context, RecordWriteFenceSchema.target(model));
    Function<String, String> quote = field -> quoteIdentifier(coreDialect, context, field);
    String identity = RecordWriteFenceSql.identityClause(quote);
    String shared = "SELECT " + quote.apply("write_revision") + ", "
        + quote.apply("publication_fingerprint") + ", " + quote.apply("previous_revision")
        + " FROM " + table + " WITH (HOLDLOCK, ROWLOCK) WHERE " + identity;
    String exclusive = "SELECT " + quote.apply("write_revision") + ", "
        + quote.apply("publication_fingerprint") + ", " + quote.apply("previous_revision")
        + " FROM " + table + " WITH (UPDLOCK, HOLDLOCK, ROWLOCK) WHERE " + identity;
    return RecordWriteFenceSql.compileMerge(
        table, quote, false, " WITH (HOLDLOCK)", shared, exclusive, ";");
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
    String lockTarget = "SELECT " + quote.apply("deleted_at") + " FROM " + table
        + " WITH (HOLDLOCK, ROWLOCK) WHERE " + identity;
    String incoming = buildSingleRowProbeSql(
        "SELECT 1 FROM " + table + " WHERE " + quote.apply("tenant_id") + " = ? AND "
            + quote.apply(column) + " = ?");
    String lockMutation = "SELECT " + quote.apply("deleted_at") + " FROM " + table
        + " WITH (UPDLOCK, HOLDLOCK, ROWLOCK) WHERE " + identity;
    return RecordReferenceSql.compile(table, column, quote, lockTarget, incoming, lockMutation);
  }

  @Override
  public boolean supports(final DatabaseIdentity database) {
    String product = database.productName().toLowerCase(Locale.ROOT);
    return (product.contains("microsoft sql server")
            || product.contains("sql server")
            || product.contains("sqlserver")
            || product.contains("mssql"))
        && !product.contains("postgresql")
        && !product.contains("mysql")
        && !product.contains("oracle")
        && !product.contains("kingbase")
        && !product.contains("dameng");
  }

  @Override
  int minimumMajorVersion() {
    return 15;
  }

  @Override
  int maxIdentifierLength() {
    return 128;
  }

  @Override
  int maxParameterCount() {
    return 2_100;
  }

  @Override
  String quoteIdentifier(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final String identifier) {
    return bracketQuote(identifier);
  }

  @Override
  PhysicalForeignKeySnapshot.Action foreignKeyAction() {
    return PhysicalForeignKeySnapshot.Action.NO_ACTION;
  }

  @Override
  String foreignKeyReferentialClause() {
    return " ON UPDATE NO ACTION ON DELETE NO ACTION";
  }

  @Override
  String buildSingleRowProbeSql(final String selectSql) {
    if (selectSql.regionMatches(true, 0, "SELECT ", 0, 7)) {
      return "SELECT TOP (1) " + selectSql.substring(7);
    }
    return selectSql;
  }

  @Override
  void declareAdditionalCapabilities(
      final EnumMap<DialectOperation, DialectCapability> capabilities) {
    capabilities.put(DialectOperation.CREATE_NAMESPACE, DialectCapability.supported());
    capabilities.put(DialectOperation.DROP_TABLE, DialectCapability.supported());
    capabilities.put(DialectOperation.TRANSACTIONAL_DDL, DialectCapability.supported());
    capabilities.put(DialectOperation.ATOMIC_DDL, DialectCapability.supported());
    capabilities.put(
        DialectOperation.DML_RETURNING,
        limited(
            CapabilityConstraintType.RETURNING_MODE,
            CapabilityConstraintOperator.EQUALS,
            "OUTPUT"));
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
        .anyMatch(field -> field.length() != null && field.length() > MAX_NVARCHAR_LENGTH);
    if (exceeds) {
      throw new DnaRuntimeException(
          DnaRuntimeErrorCode.SCHEMA_INVALID,
          "SQL Server portable NVARCHAR length cannot exceed 4000 characters");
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
    String schema = normalize(target.metadataTarget().schemaName());
    String table = target.metadataTarget().tableName();
    if (schema != null) {
      return bracketQuote(schema) + '.' + bracketQuote(table);
    }
    return bracketQuote(table);
  }

  @Override
  String nativeType(final PhysicalColumnSnapshot column) {
    return switch (column.storageType()) {
      case STRING -> "NVARCHAR(" + column.length() + ")";
      case TEXT -> "NVARCHAR(MAX)";
      case BOOLEAN -> "BIT";
      case INT32 -> "INT";
      case INT64 -> "BIGINT";
      case DECIMAL -> "DECIMAL(" + column.precision() + ',' + column.scale() + ')';
      case DATE -> "DATE";
      case TIME -> "TIME(6)";
      case DATETIME -> "DATETIMEOFFSET(6)";
      case UUID -> "NVARCHAR(36)";
      case JSON -> "NVARCHAR(MAX)";
      case BINARY -> "VARBINARY(MAX)";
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
      case STRING, JSON -> "N" + quoteLiteral(canonical);
      case BINARY -> "0x" + HexFormat.of().formatHex(Base64.getDecoder().decode(canonical));
      default -> super.renderDefault(field);
    };
  }

  @Override
  String canonicalActualDefault(final PhysicalStorageType storageType, final String rawDefault) {
    String value = normalize(rawDefault);
    if (value == null) {
      return null;
    }
    while (value.length() >= 2 && value.startsWith("(") && value.endsWith(")")) {
      value = value.substring(1, value.length() - 1).trim();
    }
    if (value.length() >= 3 && (value.startsWith("N'") || value.startsWith("n'")) && value.endsWith("'")) {
      value = value.substring(1);
    }
    return super.canonicalActualDefault(storageType, value);
  }

  @Override
  PhysicalStorageType normalizeStorageType(final String rawTypeName, final int jdbcType) {
    return normalizeStorageType(rawTypeName, jdbcType, null);
  }

  PhysicalStorageType normalizeStorageType(
      final String rawTypeName, final int jdbcType, final Integer characterMaxLength) {
    String typeName = rawTypeName == null ? "" : rawTypeName.toLowerCase(Locale.ROOT).trim();
    if (typeName.equals("uniqueidentifier")) {
      return PhysicalStorageType.UUID;
    }
    if (typeName.equals("nvarchar(max)") || typeName.equals("varchar(max)")
        || typeName.equals("ntext") || typeName.equals("text")
        || ((typeName.equals("nvarchar") || typeName.equals("varchar"))
            && characterMaxLength != null && characterMaxLength < 0)) {
      return PhysicalStorageType.TEXT;
    }
    if (typeName.contains("binary") || typeName.equals("image")
        || jdbcType == Types.BINARY || jdbcType == Types.VARBINARY || jdbcType == Types.LONGVARBINARY) {
      return PhysicalStorageType.BINARY;
    }
    if (typeName.startsWith("datetimeoffset") || typeName.startsWith("datetime2")
        || typeName.equals("datetime") || typeName.equals("smalldatetime")) {
      return PhysicalStorageType.DATETIME;
    }
    if (typeName.equals("date")) {
      return PhysicalStorageType.DATE;
    }
    if (typeName.startsWith("time")) {
      return PhysicalStorageType.TIME;
    }
    if (typeName.equals("bit") || jdbcType == Types.BIT || jdbcType == Types.BOOLEAN) {
      return PhysicalStorageType.BOOLEAN;
    }
    if (typeName.equals("bigint") || jdbcType == Types.BIGINT) {
      return PhysicalStorageType.INT64;
    }
    if (typeName.equals("int") || typeName.equals("integer") || jdbcType == Types.INTEGER) {
      return PhysicalStorageType.INT32;
    }
    if (typeName.startsWith("decimal") || typeName.startsWith("numeric")) {
      return PhysicalStorageType.DECIMAL;
    }
    if (typeName.contains("char") || jdbcType == Types.VARCHAR || jdbcType == Types.NVARCHAR
        || jdbcType == Types.CHAR || jdbcType == Types.NCHAR) {
      return PhysicalStorageType.STRING;
    }
    throw new DnaRuntimeException(
        DnaRuntimeErrorCode.SCHEMA_DRIFT_DETECTED,
        "Unsupported SQL Server physical column type: " + rawTypeName);
  }

  /** Returns the parameterized SQL Server INFORMATION_SCHEMA.TABLES probe query. */
  String tableProbeSql() {
    return TABLE_PROBE_SQL;
  }

  /** Returns the parameterized SQL Server INFORMATION_SCHEMA.COLUMNS probe query. */
  String columnProbeSql() {
    return COLUMNS_PROBE_SQL;
  }

  /** Returns the parameterized SQL Server sys.indexes probe query. */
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
    String effectiveSchema = normalize(schema) == null ? DEFAULT_SCHEMA : normalize(schema);
    try (PreparedStatement statement = connection.prepareStatement(TABLE_PROBE_SQL)) {
      statement.setString(1, effectiveSchema);
      statement.setString(2, table);
      try (ResultSet rows = statement.executeQuery()) {
        if (rows.next()) {
          return new TableIdentity(
              rows.getString("TABLE_CATALOG"),
              rows.getString("TABLE_SCHEMA"),
              rows.getString("TABLE_NAME"),
              rows.getString("TABLE_COMMENT"));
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
    String effectiveSchema = normalize(schema) == null ? DEFAULT_SCHEMA : normalize(schema);
    List<PhysicalColumnSnapshot> columns = new ArrayList<>();
    try (PreparedStatement statement = connection.prepareStatement(COLUMNS_PROBE_SQL)) {
      statement.setString(1, effectiveSchema);
      statement.setString(2, table);
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          String typeName = rows.getString("DATA_TYPE");
          Integer charLength = nullableIntValue(rows, "CHARACTER_MAXIMUM_LENGTH");
          Integer precision = nullableIntValue(rows, "NUMERIC_PRECISION");
          Integer scale = nullableIntValue(rows, "NUMERIC_SCALE");
          PhysicalStorageType storageType =
              normalizeStorageType(typeName, Types.OTHER, charLength);
          boolean nullable = !"NO".equalsIgnoreCase(rows.getString("IS_NULLABLE"));
          columns.add(
              new PhysicalColumnSnapshot(
                  rows.getString("COLUMN_NAME"),
                  storageType,
                  storageType == PhysicalStorageType.STRING ? charLength : null,
                  storageType == PhysicalStorageType.DECIMAL ? precision : null,
                  storageType == PhysicalStorageType.DECIMAL ? scale : null,
                  nullable,
                  canonicalActualDefault(storageType, rows.getString("COLUMN_DEFAULT")),
                  rows.getString("COLUMN_COMMENT")));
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
    String effectiveSchema = normalize(schema) == null ? DEFAULT_SCHEMA : normalize(schema);
    Map<String, SqlServerIndexAccumulator> entries = new LinkedHashMap<>();
    try (PreparedStatement statement = connection.prepareStatement(INDEXES_PROBE_SQL)) {
      statement.setString(1, effectiveSchema);
      statement.setString(2, table);
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          String indexName = normalize(rows.getString("INDEX_NAME"));
          String columnName = normalize(rows.getString("COLUMN_NAME"));
          if (indexName == null || columnName == null) {
            continue;
          }
          boolean unique = rows.getBoolean("IS_UNIQUE");
          boolean primary = rows.getBoolean("IS_PRIMARY_KEY");
          SqlServerIndexAccumulator accumulator =
              entries.computeIfAbsent(
                  indexName.toLowerCase(Locale.ROOT),
                  ignored -> new SqlServerIndexAccumulator(unique, primary));
          accumulator.columns().put(rows.getInt("KEY_ORDINAL"), columnName);
        }
      }
    }
    List<PhysicalIndexSnapshot> indexes = new ArrayList<>();
    for (Map.Entry<String, SqlServerIndexAccumulator> entry : entries.entrySet()) {
      SqlServerIndexAccumulator value = entry.getValue();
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
  String buildCreateNamespaceSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final String namespace) {
    return "CREATE SCHEMA " + quoteIdentifier(coreDialect, context, namespace);
  }

  @Override
  String buildTableCommentSql(final String qualifiedTable, final String comment) {
    String[] parts = splitQualifiedName(qualifiedTable);
    String schemaLiteral = "N" + quoteLiteral(parts[0]);
    String tableLiteral = "N" + quoteLiteral(parts[1]);
    String valueLiteral = "N" + quoteLiteral(comment);
    return "IF EXISTS (SELECT 1 FROM sys.extended_properties ep "
        + "JOIN sys.tables t ON ep.major_id = t.object_id "
        + "JOIN sys.schemas s ON t.schema_id = s.schema_id "
        + "WHERE ep.minor_id = 0 AND ep.class = 1 AND ep.name = N'MS_Description' "
        + "AND s.name = " + schemaLiteral + " AND t.name = " + tableLiteral + ") "
        + "EXEC sys.sp_updateextendedproperty @name = N'MS_Description', @value = " + valueLiteral
        + ", @level0type = N'SCHEMA', @level0name = " + schemaLiteral
        + ", @level1type = N'TABLE', @level1name = " + tableLiteral
        + " ELSE EXEC sys.sp_addextendedproperty @name = N'MS_Description', @value = " + valueLiteral
        + ", @level0type = N'SCHEMA', @level0name = " + schemaLiteral
        + ", @level1type = N'TABLE', @level1name = " + tableLiteral;
  }

  @Override
  String buildColumnCommentSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final String qualifiedTable,
      final ColumnSpec column) {
    String[] parts = splitQualifiedName(qualifiedTable);
    String schemaLiteral = "N" + quoteLiteral(parts[0]);
    String tableLiteral = "N" + quoteLiteral(parts[1]);
    String columnLiteral = "N" + quoteLiteral(column.snapshot().name());
    String valueLiteral = "N" + quoteLiteral(column.snapshot().comment());
    return "IF EXISTS (SELECT 1 FROM sys.extended_properties ep "
        + "JOIN sys.tables t ON ep.major_id = t.object_id "
        + "JOIN sys.schemas s ON t.schema_id = s.schema_id "
        + "JOIN sys.columns c ON c.object_id = t.object_id AND c.column_id = ep.minor_id "
        + "WHERE ep.class = 1 AND ep.name = N'MS_Description' "
        + "AND s.name = " + schemaLiteral + " AND t.name = " + tableLiteral
        + " AND c.name = " + columnLiteral + ") "
        + "EXEC sys.sp_updateextendedproperty @name = N'MS_Description', @value = " + valueLiteral
        + ", @level0type = N'SCHEMA', @level0name = " + schemaLiteral
        + ", @level1type = N'TABLE', @level1name = " + tableLiteral
        + ", @level2type = N'COLUMN', @level2name = " + columnLiteral
        + " ELSE EXEC sys.sp_addextendedproperty @name = N'MS_Description', @value = " + valueLiteral
        + ", @level0type = N'SCHEMA', @level0name = " + schemaLiteral
        + ", @level1type = N'TABLE', @level1name = " + tableLiteral
        + ", @level2type = N'COLUMN', @level2name = " + columnLiteral;
  }

  @Override
  String buildAddColumnSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final String qualifiedTable,
      final ColumnSpec column) {
    return "ALTER TABLE " + qualifiedTable + " ADD "
        + columnDefinition(coreDialect, context, column);
  }

  @Override
  String buildRenameColumnSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final String qualifiedTable,
      final String oldName,
      final String newName) {
    String qualifiedColumn = qualifiedTable + '.' + quoteIdentifier(coreDialect, context, oldName);
    return "EXEC sys.sp_rename N" + quoteLiteral(qualifiedColumn)
        + ", N" + quoteLiteral(newName) + ", N'COLUMN'";
  }

  @Override
  String buildAlterColumnSql(
      final JdbcDatabaseDialect coreDialect,
      final JdbcDatabaseDialect.SupportContext context,
      final String qualifiedTable,
      final ColumnSpec column) {
    String quotedColumn = quoteIdentifier(coreDialect, context, column.snapshot().name());
    StringBuilder sql = new StringBuilder("ALTER TABLE ")
        .append(qualifiedTable)
        .append(" ALTER COLUMN ")
        .append(quotedColumn)
        .append(' ')
        .append(nativeType(column.snapshot()))
        .append(column.snapshot().nullable() ? " NULL" : " NOT NULL");
    if (column.defaultSql() != null) {
      sql.append("; ALTER TABLE ")
          .append(qualifiedTable)
          .append(" ADD DEFAULT ")
          .append(column.defaultSql())
          .append(" FOR ")
          .append(quotedColumn);
    }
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
    return "DROP INDEX " + quoteIdentifier(coreDialect, context, indexName)
        + " ON " + qualifiedTable;
  }

  private static String bracketQuote(final String identifier) {
    String normalized = identifier == null ? "" : identifier.trim();
    return "[" + normalized.replace("]", "]]") + "]";
  }

  private static String[] splitQualifiedName(final String qualifiedTable) {
    List<String> parts = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    boolean insideBrackets = false;
    for (int index = 0; index < qualifiedTable.length(); index++) {
      char ch = qualifiedTable.charAt(index);
      if (insideBrackets) {
        if (ch == ']') {
          if (index + 1 < qualifiedTable.length() && qualifiedTable.charAt(index + 1) == ']') {
            current.append(']');
            index++;
          } else {
            insideBrackets = false;
          }
        } else {
          current.append(ch);
        }
      } else if (ch == '[') {
        insideBrackets = true;
      } else if (ch == '.') {
        parts.add(current.toString());
        current.setLength(0);
      } else {
        current.append(ch);
      }
    }
    parts.add(current.toString());
    if (parts.size() >= 2) {
      return new String[] {parts.get(parts.size() - 2), parts.get(parts.size() - 1)};
    }
    return new String[] {DEFAULT_SCHEMA, parts.getFirst()};
  }

  private static Integer nullableIntValue(final ResultSet resultSet, final String column)
      throws SQLException {
    int value = resultSet.getInt(column);
    return resultSet.wasNull() ? null : value;
  }

  private record SqlServerIndexAccumulator(
      boolean unique, boolean primary, TreeMap<Integer, String> columns) {
    private SqlServerIndexAccumulator(final boolean unique, final boolean primary) {
      this(unique, primary, new TreeMap<>());
    }
  }
}
