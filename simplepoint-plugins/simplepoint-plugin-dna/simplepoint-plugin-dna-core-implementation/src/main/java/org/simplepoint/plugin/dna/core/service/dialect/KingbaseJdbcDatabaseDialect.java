package org.simplepoint.plugin.dna.core.service.dialect;

import java.util.Locale;

/**
 * JDBC dialect for KingbaseES (人大金仓) databases (PostgreSQL-compatible core with Kingbase JDBC URLs).
 */
public class KingbaseJdbcDatabaseDialect extends PostgresqlJdbcDatabaseDialect {

  @Override
  public String code() {
    return "kingbase";
  }

  @Override
  public String name() {
    return "KingbaseES";
  }

  @Override
  public String description() {
    return "KingbaseES (人大金仓) V8/V9 compatible dialect";
  }

  @Override
  public int order() {
    return 12;
  }

  @Override
  public boolean supports(final SupportContext context) {
    String databaseType = norm(context.databaseType());
    String driverClassName = norm(context.driverClassName());
    String productName = norm(context.productName());
    return databaseType.contains("kingbase")
        || driverClassName.contains("kingbase")
        || productName.contains("kingbase");
  }

  @Override
  public String remapJdbcUrlCatalog(
      final String jdbcUrl, final String targetCatalog, final SupportContext context) {
    if (jdbcUrl == null || targetCatalog == null || targetCatalog.isBlank()) {
      return jdbcUrl;
    }
    String queryPart = "";
    String base = jdbcUrl.trim();
    int queryIdx = base.indexOf('?');
    if (queryIdx >= 0) {
      queryPart = base.substring(queryIdx);
      base = base.substring(0, queryIdx);
    }
    String prefix = base.startsWith("jdbc:kingbase8:") ? "jdbc:kingbase8:" : "jdbc:kingbase:";
    if (!base.startsWith(prefix)) {
      return jdbcUrl;
    }
    if (base.startsWith(prefix + "//")) {
      int authorityEnd = base.indexOf('/', (prefix + "//").length());
      if (authorityEnd < 0) {
        return base + "/" + targetCatalog.trim() + queryPart;
      }
      return base.substring(0, authorityEnd + 1) + targetCatalog.trim() + queryPart;
    }
    return prefix + targetCatalog.trim() + queryPart;
  }

  private static String norm(final String value) {
    return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
  }
}
