package org.simplepoint.plugin.dna.jdbc.driver;

import java.sql.ParameterMetaData;
import java.sql.SQLException;
import java.sql.Types;

/**
 * Lightweight {@link ParameterMetaData} implementation counting top-level JDBC {@code ?}
 * placeholders outside quoted strings and SQL comments.
 */
final class DnaJdbcParameterMetaData implements ParameterMetaData {

  private final int parameterCount;

  DnaJdbcParameterMetaData(final String sql) {
    this.parameterCount = countPlaceholders(sql);
  }

  static int countPlaceholders(final String sql) {
    if (sql == null || sql.isEmpty()) {
      return 0;
    }
    int count = 0;
    char quote = 0;
    int blockDepth = 0;
    boolean lineComment = false;
    int len = sql.length();
    for (int i = 0; i < len; i++) {
      char c = sql.charAt(i);
      char next = i + 1 < len ? sql.charAt(i + 1) : 0;
      if (lineComment) {
        if (c == '\n') {
          lineComment = false;
        }
        continue;
      }
      if (blockDepth > 0) {
        if (c == '/' && next == '*') {
          blockDepth++;
          i++;
        } else if (c == '*' && next == '/') {
          blockDepth--;
          i++;
        }
        continue;
      }
      if (quote != 0) {
        if (c == '\\' && quote == '\'' && next != 0) {
          i++;
        } else if (c == quote) {
          if (next == quote) {
            i++;
          } else {
            quote = 0;
          }
        }
        continue;
      }
      if (c == '-' && next == '-') {
        lineComment = true;
        i++;
        continue;
      }
      if (c == '/' && next == '*') {
        blockDepth = 1;
        i++;
        continue;
      }
      if (c == '\'' || c == '"' || c == '`') {
        quote = c;
        continue;
      }
      if (c == '?') {
        count++;
      }
    }
    return count;
  }

  private void checkIndex(final int param) throws SQLException {
    if (param < 1 || param > parameterCount) {
      throw new SQLException(
          "参数索引越界: " + param + "（有效范围 1.." + parameterCount + "）", "07009");
    }
  }

  @Override
  public int getParameterCount() {
    return parameterCount;
  }

  @Override
  public int isNullable(final int param) throws SQLException {
    checkIndex(param);
    return parameterNullableUnknown;
  }

  @Override
  public boolean isSigned(final int param) throws SQLException {
    checkIndex(param);
    return true;
  }

  @Override
  public int getPrecision(final int param) throws SQLException {
    checkIndex(param);
    return 0;
  }

  @Override
  public int getScale(final int param) throws SQLException {
    checkIndex(param);
    return 0;
  }

  @Override
  public int getParameterType(final int param) throws SQLException {
    checkIndex(param);
    return Types.VARCHAR;
  }

  @Override
  public String getParameterTypeName(final int param) throws SQLException {
    checkIndex(param);
    return "VARCHAR";
  }

  @Override
  public String getParameterClassName(final int param) throws SQLException {
    checkIndex(param);
    return Object.class.getName();
  }

  @Override
  public int getParameterMode(final int param) throws SQLException {
    checkIndex(param);
    return parameterModeIn;
  }

  @Override
  public <T> T unwrap(final Class<T> iface) throws SQLException {
    if (iface.isInstance(this)) {
      return iface.cast(this);
    }
    throw new SQLException("不支持 unwrap 到 " + iface.getName());
  }

  @Override
  public boolean isWrapperFor(final Class<?> iface) {
    return iface.isInstance(this);
  }
}
