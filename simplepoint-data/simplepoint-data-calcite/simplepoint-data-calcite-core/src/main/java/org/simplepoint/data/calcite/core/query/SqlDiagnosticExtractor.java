package org.simplepoint.data.calcite.core.query;

import java.lang.reflect.Method;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.calcite.runtime.CalciteContextException;
import org.apache.calcite.sql.parser.SqlParseException;
import org.apache.calcite.sql.parser.SqlParserPos;
import org.simplepoint.data.calcite.core.query.SqlDiagnostic.Stage;

/**
 * Extracts structured {@link SqlDiagnostic} payloads from Calcite parser/validator errors and
 * physical JDBC {@link SQLException} chains.
 */
public final class SqlDiagnosticExtractor {

  private static final Pattern CALCITE_POS_PATTERN =
      Pattern.compile(
          "(?:From|At) line (\\d+), column (\\d+)(?: to line (\\d+), column (\\d+))?",
          Pattern.CASE_INSENSITIVE);

  private static final Pattern PG_POSITION_PATTERN =
      Pattern.compile("Position:\\s*(\\d+)", Pattern.CASE_INSENSITIVE);

  private static final Pattern MYSQL_LINE_PATTERN =
      Pattern.compile("at line (\\d+)", Pattern.CASE_INSENSITIVE);

  private static final Pattern NATIVE_DIALECT_SYNTAX =
      Pattern.compile(
          "(?i)(::\\s*[a-z_]|\\bILIKE\\b|->>|->|\\bSHOW\\s+(?:TABLES|DATABASES|SCHEMAS|CREATE|COLUMNS|INDEX|PROCESSLIST|VARIABLES|STATUS)\\b|"
              + "\\bDESCRIBE\\b|\\bDESC\\s+[`\"\\w]|\\bEXPLAIN\\s+ANALYZE\\b|\\bLIMIT\\s+\\d+\\s*,\\s*\\d+|"
              + "\\bGROUP_CONCAT\\b|\\bDATE_FORMAT\\b|\\bRETURNING\\b|\\bON\\s+CONFLICT\\b|\\bTOP\\s+\\d+)");

  private SqlDiagnosticExtractor() {}

  /** Extracts structured diagnostics for a Calcite {@link SqlParseException}. */
  public static SqlDiagnostic fromParseException(
      final SqlParseException ex, final String sql, final boolean federationMode) {
    SqlParserPos pos = ex == null ? null : ex.getPos();
    Integer line = pos != null && pos.getLineNum() > 0 ? pos.getLineNum() : null;
    Integer column = pos != null && pos.getColumnNum() > 0 ? pos.getColumnNum() : null;
    Integer endLine = pos != null && pos.getEndLineNum() > 0 ? pos.getEndLineNum() : null;
    Integer endColumn = pos != null && pos.getEndColumnNum() > 0 ? pos.getEndColumnNum() : null;
    String detail = cleanDetail(rootMessage(ex));
    String hint = buildParseHint(sql, detail, federationMode);
    return new SqlDiagnostic(
        Stage.PARSE,
        "SQL_PARSE_ERROR",
        "dna.sql.error.parse",
        detail,
        line,
        column,
        endLine,
        endColumn,
        "42000",
        null,
        List.of(),
        hint);
  }

  /** Extracts structured diagnostics for any SQL/Calcite/JDBC throwable. */
  public static SqlDiagnostic fromThrowable(
      final Throwable throwable,
      final String sql,
      final Stage defaultStage,
      final List<String> pushedSqls,
      final boolean federationMode,
      final boolean cancelled) {
    if (throwable instanceof SqlDiagnosticCarrier carrier) {
      SqlDiagnostic existing = carrier.diagnostic();
      return pushedSqls == null || pushedSqls.isEmpty()
          ? existing
          : existing.withPushedSqls(pushedSqls);
    }

    SqlParseException parseEx = findCause(throwable, SqlParseException.class);
    if (parseEx != null) {
      return fromParseException(parseEx, sql, federationMode).withPushedSqls(pushedSqls);
    }

    CalciteContextException contextEx = findCause(throwable, CalciteContextException.class);
    SQLException sqlEx = findDeepestSqlException(throwable);
    String sqlState = sqlEx == null ? null : trimToNull(sqlEx.getSQLState());
    Integer vendorCode =
        sqlEx != null && sqlEx.getErrorCode() != 0 ? sqlEx.getErrorCode() : null;

    String detail = buildDetailedMessage(throwable, contextEx, sqlEx);
    Position pos = extractPosition(contextEx, sqlEx, detail, sql);
    Stage stage =
        classifyStage(throwable, contextEx, sqlEx, sqlState, detail, defaultStage, cancelled);

    String errorCode =
        switch (stage) {
          case PARSE -> "SQL_PARSE_ERROR";
          case VALIDATE -> "SQL_VALIDATION_ERROR";
          case POLICY -> "SQL_POLICY_VIOLATION";
          case CONNECTION -> "SQL_CONNECTION_ERROR";
          case TIMEOUT -> "SQL_TIMEOUT";
          case CANCELLED -> "SQL_CANCELLED";
          case EXECUTION -> "SQL_EXECUTION_ERROR";
        };
    String messageKey =
        switch (stage) {
          case PARSE -> "dna.sql.error.parse";
          case VALIDATE -> "dna.sql.error.validate";
          case POLICY -> "dna.sql.error.policy";
          case CONNECTION -> "dna.sql.error.connection";
          case TIMEOUT -> "dna.sql.error.timeout";
          case CANCELLED -> "dna.sql.error.cancelled";
          case EXECUTION -> "dna.sql.error.execution";
        };
    String hint = buildExecutionHint(stage, sql, detail, sqlEx, sqlState, federationMode);
    return new SqlDiagnostic(
        stage,
        errorCode,
        messageKey,
        detail,
        pos.line(),
        pos.column(),
        pos.endLine(),
        pos.endColumn(),
        sqlState,
        vendorCode,
        pushedSqls == null ? List.of() : pushedSqls,
        hint);
  }

  /** Converts a 1-based character offset in {@code sql} into 1-based (line, column). */
  public static int[] offsetToLineColumn(final String sql, final int oneBasedOffset) {
    if (sql == null || sql.isEmpty() || oneBasedOffset <= 0) {
      return null;
    }
    int target = Math.min(oneBasedOffset - 1, sql.length());
    int line = 1;
    int col = 1;
    for (int i = 0; i < target; i++) {
      if (sql.charAt(i) == '\n') {
        line++;
        col = 1;
      } else {
        col++;
      }
    }
    return new int[] {line, col};
  }

  private static Stage classifyStage(
      final Throwable throwable,
      final CalciteContextException contextEx,
      final SQLException sqlEx,
      final String sqlState,
      final String detail,
      final Stage defaultStage,
      final boolean cancelled) {
    if (cancelled) {
      return Stage.CANCELLED;
    }
    String lower = detail == null ? "" : detail.toLowerCase(Locale.ROOT);
    if (findCause(throwable, SQLTimeoutException.class) != null
        || findCause(throwable, SocketTimeoutException.class) != null
        || "HYT00".equalsIgnoreCase(sqlState)
        || "HYT01".equalsIgnoreCase(sqlState)
        || lower.contains("statement timeout")
        || lower.contains("query timeout")
        || lower.contains("canceling statement due to statement timeout")) {
      return Stage.TIMEOUT;
    }
    if ("57014".equals(sqlState)) {
      if (lower.contains("timeout")) {
        return Stage.TIMEOUT;
      }
      return Stage.CANCELLED;
    }
    if (findCause(throwable, ConnectException.class) != null
        || (sqlState != null && (sqlState.startsWith("08") || sqlState.startsWith("28")))
        || lower.contains("connection refused")
        || lower.contains("connection is not available")
        || lower.contains("authentication failed")
        || lower.contains("access denied for user")) {
      return Stage.CONNECTION;
    }
    if (contextEx != null) {
      if (lower.contains("parse failed") || lower.contains("encountered ")) {
        return Stage.PARSE;
      }
      return Stage.VALIDATE;
    }
    if (sqlState != null) {
      if ("42601".equals(sqlState)) {
        return Stage.PARSE;
      }
      if ("42P01".equals(sqlState)
          || "42703".equals(sqlState)
          || "42S02".equals(sqlState)
          || "42S22".equals(sqlState)
          || "42883".equals(sqlState)) {
        return Stage.VALIDATE;
      }
    }
    if (sqlEx != null && lower.contains("syntax error")) {
      return Stage.PARSE;
    }
    return defaultStage == null ? Stage.EXECUTION : defaultStage;
  }

  private static Position extractPosition(
      final CalciteContextException contextEx,
      final SQLException sqlEx,
      final String detail,
      final String sql) {
    if (contextEx != null && contextEx.getPosLine() > 0) {
      return new Position(
          contextEx.getPosLine(),
          contextEx.getPosColumn() > 0 ? contextEx.getPosColumn() : 1,
          contextEx.getEndPosLine() > 0 ? contextEx.getEndPosLine() : null,
          contextEx.getEndPosColumn() > 0 ? contextEx.getEndPosColumn() : null);
    }
    if (sqlEx != null) {
      Integer pgOffset = extractPgServerPosition(sqlEx);
      if (pgOffset != null && pgOffset > 0) {
        int[] lc = offsetToLineColumn(sql, pgOffset);
        if (lc != null) {
          return new Position(lc[0], lc[1], lc[0], lc[1] + 1);
        }
      }
    }
    if (detail != null) {
      Matcher calciteMatcher = CALCITE_POS_PATTERN.matcher(detail);
      if (calciteMatcher.find()) {
        Integer line = parseInt(calciteMatcher.group(1));
        Integer col = parseInt(calciteMatcher.group(2));
        Integer endLine = parseInt(calciteMatcher.group(3));
        Integer endCol = parseInt(calciteMatcher.group(4));
        return new Position(line, col, endLine, endCol);
      }
      Matcher pgMatcher = PG_POSITION_PATTERN.matcher(detail);
      if (pgMatcher.find()) {
        Integer offset = parseInt(pgMatcher.group(1));
        if (offset != null) {
          int[] lc = offsetToLineColumn(sql, offset);
          if (lc != null) {
            return new Position(lc[0], lc[1], lc[0], lc[1] + 1);
          }
        }
      }
      Matcher mysqlMatcher = MYSQL_LINE_PATTERN.matcher(detail);
      if (mysqlMatcher.find()) {
        Integer line = parseInt(mysqlMatcher.group(1));
        if (line != null && line > 0) {
          return new Position(line, 1, line, null);
        }
      }
    }
    return Position.NONE;
  }

  private static Integer extractPgServerPosition(final SQLException sqlEx) {
    Throwable current = sqlEx;
    while (current != null) {
      try {
        Method method = current.getClass().getMethod("getServerErrorMessage");
        Object serverError = method.invoke(current);
        if (serverError != null) {
          Method posMethod = serverError.getClass().getMethod("getPosition");
          Object pos = posMethod.invoke(serverError);
          if (pos instanceof Number number && number.intValue() > 0) {
            return number.intValue();
          }
        }
      } catch (ReflectiveOperationException ignored) {
        // Not a PostgreSQL PSQLException.
      }
      current = current.getCause();
    }
    return null;
  }

  private static String extractPgServerHint(final SQLException sqlEx) {
    Throwable current = sqlEx;
    while (current != null) {
      try {
        Method method = current.getClass().getMethod("getServerErrorMessage");
        Object serverError = method.invoke(current);
        if (serverError != null) {
          Method hintMethod = serverError.getClass().getMethod("getHint");
          Object hint = hintMethod.invoke(serverError);
          if (hint instanceof String text && !text.isBlank()) {
            return text.trim();
          }
        }
      } catch (ReflectiveOperationException ignored) {
        // Not a PostgreSQL PSQLException.
      }
      current = current.getCause();
    }
    return null;
  }

  private static String buildDetailedMessage(
      final Throwable throwable,
      final CalciteContextException contextEx,
      final SQLException sqlEx) {
    if (sqlEx != null) {
      String sqlMsg = trimToNull(sqlEx.getMessage());
      if (sqlMsg != null) {
        return cleanDetail(sqlMsg);
      }
    }
    if (contextEx != null) {
      String ctxMsg = trimToNull(contextEx.getMessage());
      String causeMsg =
          contextEx.getCause() == null ? null : trimToNull(contextEx.getCause().getMessage());
      if (ctxMsg != null && causeMsg != null && !ctxMsg.contains(causeMsg)) {
        return cleanDetail(ctxMsg + ": " + causeMsg);
      }
      if (ctxMsg != null) {
        return cleanDetail(ctxMsg);
      }
    }
    return cleanDetail(rootMessage(throwable));
  }

  private static String buildParseHint(
      final String sql, final String detail, final boolean federationMode) {
    if (federationMode && sql != null && NATIVE_DIALECT_SYNTAX.matcher(sql).find()) {
      return "检测到疑似数据库原生方言语法（如 ::、ILIKE、JSON 操作符、SHOW/DESCRIBE、LIMIT offset,count 等）；单数据源查询可切换至「原生直通」模式，或改写为标准 SQL。";
    }
    String lower = detail == null ? "" : detail.toLowerCase(Locale.ROOT);
    if (lower.contains("encountered \"`\"") || (sql != null && sql.contains("`"))) {
      return "联邦模式默认使用双引号 \"identifier\" 引用标识符；如使用 MySQL 反引号语法，可切换至「原生直通」模式或改用双引号。";
    }
    return "请检查标注行列附近的 SQL 关键字、括号、引号或逗号是否匹配。";
  }

  private static String buildExecutionHint(
      final Stage stage,
      final String sql,
      final String detail,
      final SQLException sqlEx,
      final String sqlState,
      final boolean federationMode) {
    String pgHint = sqlEx == null ? null : extractPgServerHint(sqlEx);
    if (pgHint != null) {
      return pgHint;
    }
    String lower = detail == null ? "" : detail.toLowerCase(Locale.ROOT);
    return switch (stage) {
      case PARSE -> buildParseHint(sql, detail, federationMode);
      case VALIDATE -> {
        if (lower.contains("object") && lower.contains("not found")
            || "42P01".equals(sqlState)
            || "42S02".equals(sqlState)) {
          yield federationMode
              ? "未找到目标表或视图：请确认已选择正确的默认 Schema，或使用完整路径 \"数据源编码\".\"schema\".\"表名\"；若表刚创建，可执行 FLUSH CACHE 刷新元数据缓存。"
              : "未找到目标表或视图：请确认默认 Schema 与表名大小写/引号是否正确。";
        }
        if (lower.contains("column") && lower.contains("not found")
            || "42703".equals(sqlState)
            || "42S22".equals(sqlState)) {
          yield "未找到指定字段：请核对列名拼写、表别名及大小写引号（可在左侧元数据树展开表查看准确字段名）。";
        }
        if (lower.contains("no match found for function signature") || "42883".equals(sqlState)) {
          yield federationMode
              ? "函数签名不匹配或联邦模式未内置该原生函数：请检查参数类型，或切换至「原生直通」模式执行。"
              : "函数或操作符的参数类型不匹配，请使用 CAST 显式转换参数类型。";
        }
        yield "请核对表名、字段名及表达式数据类型是否与目标数据源元数据一致。";
      }
      case TIMEOUT -> "查询超过策略允许的超时时间：建议补充索引过滤条件（WHERE）、缩小时间范围或限制返回行数（LIMIT）。";
      case CANCELLED -> "查询已被用户或管理员主动终止。";
      case CONNECTION -> "无法连接目标数据源：请前往「数据源管理」测试连接状态，检查网络、端口、凭据与连接池配置。";
      case POLICY -> "当前 SQL 触发了查询策略限制：请检查该数据源的「查询策略」配置（是否开放控制台、跨源 Join、行数/超时上限）。";
      case EXECUTION -> {
        if ("22P02".equals(sqlState) || lower.contains("invalid input syntax")) {
          yield "输入值与目标列数据类型不兼容，请检查过滤条件或绑定参数的类型。";
        }
        if ("23505".equals(sqlState) || lower.contains("duplicate key")) {
          yield "违反唯一约束或主键冲突，请检查写入数据的唯一键值。";
        }
        if ("42501".equals(sqlState) || lower.contains("permission denied")) {
          yield "目标数据库账号权限不足，请联系管理员检查该数据源的数据库账号授权。";
        }
        yield federationMode
            ? "可展开「JDBC 下推 SQL」核对实际发送到物理库的语句；如涉及特定数据库特性，可尝试切换至「原生直通」模式。"
            : null;
      }
    };
  }

  private static <T extends Throwable> T findCause(
      final Throwable throwable, final Class<T> targetType) {
    Throwable current = throwable;
    int depth = 0;
    while (current != null && depth < 32) {
      if (targetType.isInstance(current)) {
        return targetType.cast(current);
      }
      current = current.getCause();
      depth++;
    }
    return null;
  }

  private static SQLException findDeepestSqlException(final Throwable throwable) {
    SQLException deepest = null;
    Throwable current = throwable;
    int depth = 0;
    while (current != null && depth < 32) {
      if (current instanceof SQLException sqlEx) {
        deepest = sqlEx;
      }
      current = current.getCause();
      depth++;
    }
    return deepest;
  }

  private static String rootMessage(final Throwable throwable) {
    if (throwable == null) {
      return "未知 SQL 错误";
    }
    Throwable current = throwable;
    String lastNonBlank = trimToNull(current.getMessage());
    int depth = 0;
    while (current.getCause() != null && depth < 32) {
      current = current.getCause();
      String msg = trimToNull(current.getMessage());
      if (msg != null) {
        lastNonBlank = msg;
      }
      depth++;
    }
    return lastNonBlank == null ? current.getClass().getSimpleName() : lastNonBlank;
  }

  private static String cleanDetail(final String value) {
    if (value == null) {
      return "未知 SQL 错误";
    }
    return value.replace("\r\n", "\n").trim();
  }

  private static Integer parseInt(final String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return Integer.parseInt(value.trim());
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static String trimToNull(final String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private record Position(Integer line, Integer column, Integer endLine, Integer endColumn) {
    private static final Position NONE = new Position(null, null, null, null);
  }
}
