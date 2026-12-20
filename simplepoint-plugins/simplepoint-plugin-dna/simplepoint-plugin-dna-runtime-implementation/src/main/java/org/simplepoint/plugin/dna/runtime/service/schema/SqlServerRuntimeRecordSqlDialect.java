package org.simplepoint.plugin.dna.runtime.service.schema;

import org.apache.calcite.rel.type.RelDataType;
import org.apache.calcite.sql.SqlAlienSystemTypeNameSpec;
import org.apache.calcite.sql.SqlBasicTypeNameSpec;
import org.apache.calcite.sql.SqlCall;
import org.apache.calcite.sql.SqlDataTypeSpec;
import org.apache.calcite.sql.SqlKind;
import org.apache.calcite.sql.SqlLiteral;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.SqlWriter;
import org.apache.calcite.sql.dialect.MssqlSqlDialect;
import org.apache.calcite.sql.parser.SqlParserPos;
import org.apache.calcite.sql.type.SqlTypeName;

/** Renders Calcite Record SQL for SQL Server 2019+ using bracket identifiers and OFFSET/FETCH. */
final class SqlServerRuntimeRecordSqlDialect extends MssqlSqlDialect {

  private static final int DEFAULT_SQLSERVER_MAJOR_VERSION = 15;
  private static final int MAX_NVARCHAR_LENGTH = 4_000;

  SqlServerRuntimeRecordSqlDialect(final Context context) {
    super(normalizeContext(context));
  }

  private static Context normalizeContext(final Context context) {
    Context normalized = RuntimeJsonSql.context(context).withIdentifierQuoteString("[");
    if (normalized.databaseMajorVersion() <= 0) {
      normalized = normalized.withDatabaseMajorVersion(DEFAULT_SQLSERVER_MAJOR_VERSION);
    }
    return normalized;
  }

  @Override
  public SqlNode getCastSpec(final RelDataType type) {
    if (type.getSqlTypeName() == SqlTypeName.ANY) {
      return null;
    }
    if (type.getSqlTypeName() == SqlTypeName.BOOLEAN) {
      return new SqlDataTypeSpec(
          new SqlAlienSystemTypeNameSpec("BIT", SqlTypeName.BOOLEAN, SqlParserPos.ZERO),
          SqlParserPos.ZERO);
    }
    if (type.getSqlTypeName() == SqlTypeName.VARCHAR || type.getSqlTypeName() == SqlTypeName.CHAR) {
      int precision = type.getPrecision();
      String typeName = precision <= 0 || precision > MAX_NVARCHAR_LENGTH
          ? "NVARCHAR(MAX)" : "NVARCHAR(" + precision + ")";
      return new SqlDataTypeSpec(
          new SqlAlienSystemTypeNameSpec(typeName, type.getSqlTypeName(), SqlParserPos.ZERO),
          SqlParserPos.ZERO);
    }
    if (type.getSqlTypeName() == SqlTypeName.TIMESTAMP && type.getPrecision() >= 0) {
      return new SqlDataTypeSpec(
          new SqlAlienSystemTypeNameSpec(
              "DATETIME2(" + type.getPrecision() + ")", SqlTypeName.TIMESTAMP, SqlParserPos.ZERO),
          SqlParserPos.ZERO);
    }
    if (type.getSqlTypeName() == SqlTypeName.TIMESTAMP_WITH_LOCAL_TIME_ZONE
        && type.getPrecision() >= 0) {
      return new SqlDataTypeSpec(
          new SqlAlienSystemTypeNameSpec(
              "DATETIMEOFFSET(" + type.getPrecision() + ")",
              SqlTypeName.TIMESTAMP_WITH_LOCAL_TIME_ZONE,
              SqlParserPos.ZERO),
          SqlParserPos.ZERO);
    }
    if (type.getSqlTypeName() == SqlTypeName.TIME && type.getPrecision() >= 0) {
      return new SqlDataTypeSpec(
          new SqlBasicTypeNameSpec(SqlTypeName.TIME, type.getPrecision(), SqlParserPos.ZERO),
          SqlParserPos.ZERO);
    }
    return super.getCastSpec(type);
  }

  @Override
  public void unparseOffsetFetch(
      final SqlWriter writer, final SqlNode offset, final SqlNode fetch) {
    if (offset == null && fetch == null) {
      return;
    }
    SqlNode effectiveOffset = offset != null
        ? offset : SqlLiteral.createExactNumeric("0", SqlParserPos.ZERO);
    unparseFetchUsingAnsi(writer, effectiveOffset, fetch);
  }

  @Override
  public void unparseTopN(final SqlWriter writer, final SqlNode offset, final SqlNode fetch) {
    // SQL Server 2019+ uses ANSI OFFSET ... ROWS FETCH NEXT ... ROWS ONLY via unparseOffsetFetch.
  }

  @Override
  public void unparseCall(
      final SqlWriter writer, final SqlCall call, final int leftPrec, final int rightPrec) {
    String operatorName = call.getOperator().getName();
    if (call.getKind() == SqlKind.JSON_VALUE_EXPRESSION) {
      RuntimeJsonSql.cast(writer, call.operand(0), "NVARCHAR(MAX)");
    } else if ("CHAR_LENGTH".equals(operatorName) || "CHARACTER_LENGTH".equals(operatorName)) {
      SqlWriter.Frame frame = writer.startFunCall("LEN");
      call.operand(0).unparse(writer, 0, 0);
      writer.endFunCall(frame);
    } else if ("JSON_VALUE".equals(operatorName)) {
      RuntimeJsonSql.requireRootPath(call);
      final SqlWriter.Frame frame = writer.startFunCall("JSON_VALUE");
      call.operand(0).unparse(writer, 0, 0);
      writer.sep(",");
      call.operand(1).unparse(writer, 0, 0);
      writer.endFunCall(frame);
    } else if ("JSON_TYPE".equals(operatorName)) {
      unparseJsonType(writer, call.operand(0));
    } else {
      super.unparseCall(writer, call, leftPrec, rightPrec);
    }
  }

  private static void unparseJsonType(final SqlWriter writer, final SqlNode operand) {
    final SqlWriter.Frame frame = writer.startList("(", ")");
    writer.keyword("CASE");
    writeLikeBranch(writer, operand, "N'{%'", "N'OBJECT'");
    writeLikeBranch(writer, operand, "N'[%'", "N'ARRAY'");
    writeLikeBranch(writer, operand, "N'\"%'", "N'STRING'");
    writer.keyword("WHEN");
    writeLowerTrim(writer, operand);
    writer.keyword("IN");
    final SqlWriter.Frame booleans = writer.startList("(", ")");
    writer.literal("N'true'");
    writer.sep(",");
    writer.literal("N'false'");
    writer.endList(booleans);
    writer.keyword("THEN");
    writer.literal("N'BOOLEAN'");
    writer.keyword("WHEN");
    writeLowerTrim(writer, operand);
    writer.keyword("=");
    writer.literal("N'null'");
    writer.keyword("THEN");
    writer.literal("N'NULL'");
    writer.keyword("ELSE");
    writer.literal("N'NUMBER'");
    writer.keyword("END");
    writer.endList(frame);
  }

  private static void writeLikeBranch(
      final SqlWriter writer, final SqlNode operand, final String pattern, final String result) {
    writer.keyword("WHEN");
    SqlWriter.Frame ltrim = writer.startFunCall("LTRIM");
    operand.unparse(writer, 0, 0);
    writer.endFunCall(ltrim);
    writer.keyword("LIKE");
    writer.literal(pattern);
    writer.keyword("THEN");
    writer.literal(result);
  }

  private static void writeLowerTrim(final SqlWriter writer, final SqlNode operand) {
    final SqlWriter.Frame lower = writer.startFunCall("LOWER");
    final SqlWriter.Frame ltrim = writer.startFunCall("LTRIM");
    final SqlWriter.Frame rtrim = writer.startFunCall("RTRIM");
    operand.unparse(writer, 0, 0);
    writer.endFunCall(rtrim);
    writer.endFunCall(ltrim);
    writer.endFunCall(lower);
  }
}
