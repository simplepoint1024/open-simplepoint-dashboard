package org.simplepoint.plugin.dna.runtime.service.schema;

import org.apache.calcite.rel.type.RelDataType;
import org.apache.calcite.sql.SqlAlienSystemTypeNameSpec;
import org.apache.calcite.sql.SqlBasicTypeNameSpec;
import org.apache.calcite.sql.SqlCall;
import org.apache.calcite.sql.SqlDataTypeSpec;
import org.apache.calcite.sql.SqlKind;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.SqlWriter;
import org.apache.calcite.sql.dialect.OracleSqlDialect;
import org.apache.calcite.sql.parser.SqlParserPos;
import org.apache.calcite.sql.type.SqlTypeName;

/** Renders Calcite Record SQL for Oracle 19c/21c+ with OFFSET/FETCH pagination and Oracle type casts. */
final class OracleRuntimeRecordSqlDialect extends OracleSqlDialect {

  private static final int DEFAULT_ORACLE_MAJOR_VERSION = 19;
  private static final int MAX_VARCHAR2_CHARS = 4_000;

  OracleRuntimeRecordSqlDialect(final Context context) {
    super(normalizeContext(context));
  }

  private static Context normalizeContext(final Context context) {
    Context normalized = RuntimeJsonSql.context(context);
    if (normalized.identifierQuoteString() == null || normalized.identifierQuoteString().isBlank()) {
      normalized = normalized.withIdentifierQuoteString("\"");
    }
    if (normalized.databaseMajorVersion() <= 0) {
      normalized = normalized.withDatabaseMajorVersion(DEFAULT_ORACLE_MAJOR_VERSION);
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
          new SqlAlienSystemTypeNameSpec("NUMBER(1)", SqlTypeName.BOOLEAN, SqlParserPos.ZERO),
          SqlParserPos.ZERO);
    }
    if (type.getSqlTypeName() == SqlTypeName.VARCHAR || type.getSqlTypeName() == SqlTypeName.CHAR) {
      int precision = type.getPrecision();
      if (precision <= 0 || precision > MAX_VARCHAR2_CHARS) {
        return new SqlDataTypeSpec(
            new SqlAlienSystemTypeNameSpec("CLOB", type.getSqlTypeName(), SqlParserPos.ZERO),
            SqlParserPos.ZERO);
      }
      return new SqlDataTypeSpec(
          new SqlAlienSystemTypeNameSpec(
              "VARCHAR2(" + precision + " CHAR)", type.getSqlTypeName(), SqlParserPos.ZERO),
          SqlParserPos.ZERO);
    }
    if (type.getSqlTypeName() == SqlTypeName.TIMESTAMP && type.getPrecision() >= 0) {
      return new SqlDataTypeSpec(
          new SqlBasicTypeNameSpec(SqlTypeName.TIMESTAMP, type.getPrecision(), SqlParserPos.ZERO),
          SqlParserPos.ZERO);
    }
    return super.getCastSpec(type);
  }

  @Override
  public void unparseCall(
      final SqlWriter writer, final SqlCall call, final int leftPrec, final int rightPrec) {
    String operatorName = call.getOperator().getName();
    if (call.getKind() == SqlKind.JSON_VALUE_EXPRESSION) {
      RuntimeJsonSql.cast(writer, call.operand(0), "CLOB");
    } else if ("CHAR_LENGTH".equals(operatorName) || "CHARACTER_LENGTH".equals(operatorName)) {
      SqlWriter.Frame frame = writer.startFunCall("LENGTH");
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
    writeLikeBranch(writer, operand, "'{%'", "'OBJECT'");
    writeLikeBranch(writer, operand, "'[%'", "'ARRAY'");
    writeLikeBranch(writer, operand, "'\"%'", "'STRING'");
    writer.keyword("WHEN");
    writeLowerTrimToChar(writer, operand);
    writer.keyword("IN");
    final SqlWriter.Frame booleans = writer.startList("(", ")");
    writer.literal("'true'");
    writer.sep(",");
    writer.literal("'false'");
    writer.endList(booleans);
    writer.keyword("THEN");
    writer.literal("'BOOLEAN'");
    writer.keyword("WHEN");
    writeLowerTrimToChar(writer, operand);
    writer.keyword("=");
    writer.literal("'null'");
    writer.keyword("THEN");
    writer.literal("'NULL'");
    writer.keyword("ELSE");
    writer.literal("'NUMBER'");
    writer.keyword("END");
    writer.endList(frame);
  }

  private static void writeLikeBranch(
      final SqlWriter writer, final SqlNode operand, final String pattern, final String result) {
    writer.keyword("WHEN");
    SqlWriter.Frame ltrim = writer.startFunCall("LTRIM");
    SqlWriter.Frame toChar = writer.startFunCall("TO_CHAR");
    operand.unparse(writer, 0, 0);
    writer.endFunCall(toChar);
    writer.endFunCall(ltrim);
    writer.keyword("LIKE");
    writer.literal(pattern);
    writer.keyword("THEN");
    writer.literal(result);
  }

  private static void writeLowerTrimToChar(final SqlWriter writer, final SqlNode operand) {
    final SqlWriter.Frame lower = writer.startFunCall("LOWER");
    final SqlWriter.Frame trim = writer.startFunCall("TRIM");
    final SqlWriter.Frame toChar = writer.startFunCall("TO_CHAR");
    operand.unparse(writer, 0, 0);
    writer.endFunCall(toChar);
    writer.endFunCall(trim);
    writer.endFunCall(lower);
  }
}
