package org.simplepoint.plugin.dna.runtime.service.schema;

import java.util.List;
import org.apache.calcite.rel.type.RelDataType;
import org.apache.calcite.sql.SqlAlienSystemTypeNameSpec;
import org.apache.calcite.sql.SqlBasicTypeNameSpec;
import org.apache.calcite.sql.SqlCall;
import org.apache.calcite.sql.SqlDataTypeSpec;
import org.apache.calcite.sql.SqlKind;
import org.apache.calcite.sql.SqlLiteral;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.SqlWriter;
import org.apache.calcite.sql.dialect.AnsiSqlDialect;
import org.apache.calcite.sql.parser.SqlParserPos;
import org.apache.calcite.sql.type.SqlTypeName;

/** Renders Calcite Record SQL for Dameng DM8 with ANSI OFFSET/FETCH pagination and DM8 type casts. */
final class DmRuntimeRecordSqlDialect extends AnsiSqlDialect {

  DmRuntimeRecordSqlDialect(final Context context) {
    super(normalizeContext(context));
  }

  private static Context normalizeContext(final Context context) {
    Context normalized = RuntimeJsonSql.context(context);
    if (normalized.identifierQuoteString() == null || normalized.identifierQuoteString().isBlank()) {
      normalized = normalized.withIdentifierQuoteString("\"");
    }
    return normalized;
  }

  @Override
  public boolean supportsCharSet() {
    return false;
  }

  @Override
  public List<String> getSingleRowTableName() {
    return List.of("DUAL");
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
    if (type.getSqlTypeName() == SqlTypeName.TIMESTAMP && type.getPrecision() >= 0) {
      return new SqlDataTypeSpec(
          new SqlBasicTypeNameSpec(SqlTypeName.TIMESTAMP, type.getPrecision(), SqlParserPos.ZERO),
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
  public void unparseBoolLiteral(
      final SqlWriter writer, final SqlLiteral literal, final int leftPrec, final int rightPrec) {
    writer.literal(literal.booleanValue() ? "1" : "0");
  }

  @Override
  public void unparseOffsetFetch(
      final SqlWriter writer, final SqlNode offset, final SqlNode fetch) {
    unparseFetchUsingAnsi(writer, offset, fetch);
  }

  @Override
  public void unparseCall(
      final SqlWriter writer, final SqlCall call, final int leftPrec, final int rightPrec) {
    if (call.getKind() == SqlKind.JSON_VALUE_EXPRESSION) {
      RuntimeJsonSql.cast(writer, call.operand(0), "CLOB");
    } else if ("JSON_VALUE".equals(call.getOperator().getName())) {
      RuntimeJsonSql.requireRootPath(call);
      final SqlWriter.Frame frame = writer.startFunCall("JSON_VALUE");
      call.operand(0).unparse(writer, 0, 0);
      writer.sep(",");
      call.operand(1).unparse(writer, 0, 0);
      writer.endFunCall(frame);
    } else if ("JSON_TYPE".equals(call.getOperator().getName())) {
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
    writeLowerTrim(writer, operand);
    writer.keyword("IN");
    final SqlWriter.Frame booleans = writer.startList("(", ")");
    writer.literal("'true'");
    writer.sep(",");
    writer.literal("'false'");
    writer.endList(booleans);
    writer.keyword("THEN");
    writer.literal("'BOOLEAN'");
    writer.keyword("WHEN");
    writeLowerTrim(writer, operand);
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
    operand.unparse(writer, 0, 0);
    writer.endFunCall(ltrim);
    writer.keyword("LIKE");
    writer.literal(pattern);
    writer.keyword("THEN");
    writer.literal(result);
  }

  private static void writeLowerTrim(final SqlWriter writer, final SqlNode operand) {
    SqlWriter.Frame lower = writer.startFunCall("LOWER");
    SqlWriter.Frame trim = writer.startFunCall("TRIM");
    operand.unparse(writer, 0, 0);
    writer.endFunCall(trim);
    writer.endFunCall(lower);
  }
}
