package org.simplepoint.plugin.dna.federation.service.impl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Resolves named SQL placeholders ({@code :name} and {@code ${name}}) into positional JDBC
 * {@code ?} placeholders while skipping quoted strings, dollar-quoted blocks, comments, and
 * PostgreSQL type casts ({@code ::type}).
 */
public final class FederationSqlParameterResolver {

  private FederationSqlParameterResolver() {}

  /**
   * Rewrites named parameters to positional {@code ?} bindings when {@code namedParameters} is
   * provided; otherwise returns the original SQL and positional parameter list untouched.
   */
  public static ResolvedSql resolve(
      final String sql,
      final List<Object> positionalParameters,
      final Map<String, Object> namedParameters) {
    if (sql == null || namedParameters == null || namedParameters.isEmpty()) {
      return new ResolvedSql(sql, positionalParameters);
    }
    StringBuilder rewritten = new StringBuilder(sql.length());
    List<Object> bound = new ArrayList<>();
    int length = sql.length();
    char quote = 0;
    String dollarTag = null;
    int blockDepth = 0;
    boolean lineComment = false;
    int positionalIndex = 0;

    for (int i = 0; i < length; i++) {
      char c = sql.charAt(i);
      char next = i + 1 < length ? sql.charAt(i + 1) : 0;

      if (lineComment) {
        rewritten.append(c);
        if (c == '\n') {
          lineComment = false;
        }
        continue;
      }
      if (blockDepth > 0) {
        rewritten.append(c);
        if (c == '/' && next == '*') {
          rewritten.append(next);
          blockDepth++;
          i++;
        } else if (c == '*' && next == '/') {
          rewritten.append(next);
          blockDepth--;
          i++;
        }
        continue;
      }
      if (dollarTag != null) {
        if (sql.startsWith(dollarTag, i)) {
          rewritten.append(dollarTag);
          i += dollarTag.length() - 1;
          dollarTag = null;
        } else {
          rewritten.append(c);
        }
        continue;
      }
      if (quote != 0) {
        rewritten.append(c);
        if (c == '\\' && quote == '\'' && next != 0) {
          rewritten.append(next);
          i++;
        } else if (c == quote) {
          if (next == quote) {
            rewritten.append(next);
            i++;
          } else {
            quote = 0;
          }
        }
        continue;
      }

      if (c == '-' && next == '-') {
        rewritten.append(c).append(next);
        lineComment = true;
        i++;
        continue;
      }
      if (c == '/' && next == '*') {
        rewritten.append(c).append(next);
        blockDepth = 1;
        i++;
        continue;
      }
      if (c == '\'' || c == '"' || c == '`') {
        quote = c;
        rewritten.append(c);
        continue;
      }
      if (c == '$' && next == '{') {
        int close = sql.indexOf('}', i + 2);
        if (close > i + 2) {
          String candidate = sql.substring(i + 2, close).trim();
          if (isIdentifier(candidate)) {
            if (!namedParameters.containsKey(candidate)) {
              throw new IllegalArgumentException("缺少命名参数: " + candidate);
            }
            rewritten.append('?');
            bound.add(namedParameters.get(candidate));
            i = close;
            continue;
          }
        }
      }
      if (c == '$') {
        String tag = matchDollarTag(sql, i);
        if (tag != null) {
          dollarTag = tag;
          rewritten.append(tag);
          i += tag.length() - 1;
          continue;
        }
      }
      if (c == ':' && next != ':' && (i == 0 || sql.charAt(i - 1) != ':') && isIdentStart(next)) {
        int end = i + 2;
        while (end < length && isIdentPart(sql.charAt(end))) {
          end++;
        }
        String name = sql.substring(i + 1, end);
        if (!namedParameters.containsKey(name)) {
          throw new IllegalArgumentException("缺少命名参数: " + name);
        }
        rewritten.append('?');
        bound.add(namedParameters.get(name));
        i = end - 1;
        continue;
      }
      if (c == '?') {
        rewritten.append('?');
        if (positionalParameters != null && positionalIndex < positionalParameters.size()) {
          bound.add(positionalParameters.get(positionalIndex++));
        } else {
          bound.add(null);
        }
        continue;
      }
      rewritten.append(c);
    }

    return new ResolvedSql(
        rewritten.toString(),
        bound.isEmpty() ? positionalParameters : Collections.unmodifiableList(bound));
  }

  private static String matchDollarTag(final String sql, final int start) {
    int end = start + 1;
    while (end < sql.length()) {
      char c = sql.charAt(end);
      if (c == '$') {
        return sql.substring(start, end + 1);
      }
      if (end == start + 1 ? !isIdentStart(c) : !isIdentPart(c)) {
        return null;
      }
      end++;
    }
    return null;
  }

  private static boolean isIdentifier(final String value) {
    if (value == null || value.isEmpty() || !isIdentStart(value.charAt(0))) {
      return false;
    }
    for (int i = 1; i < value.length(); i++) {
      if (!isIdentPart(value.charAt(i))) {
        return false;
      }
    }
    return true;
  }

  private static boolean isIdentStart(final char c) {
    return Character.isLetter(c) || c == '_';
  }

  private static boolean isIdentPart(final char c) {
    return Character.isLetterOrDigit(c) || c == '_';
  }

  /** Rewritten SQL with ordered positional parameters. */
  public record ResolvedSql(String sql, List<Object> parameters) {}
}
