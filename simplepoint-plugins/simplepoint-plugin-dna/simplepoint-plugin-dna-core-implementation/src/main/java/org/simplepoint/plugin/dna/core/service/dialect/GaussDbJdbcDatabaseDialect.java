package org.simplepoint.plugin.dna.core.service.dialect;

import java.util.Locale;

/**
 * JDBC dialect for Huawei GaussDB and openGauss databases.
 */
public class GaussDbJdbcDatabaseDialect extends PostgresqlJdbcDatabaseDialect {

  @Override
  public String code() {
    return "gaussdb";
  }

  @Override
  public String name() {
    return "GaussDB / openGauss";
  }

  @Override
  public String description() {
    return "Huawei GaussDB and openGauss compatible dialect";
  }

  @Override
  public int order() {
    return 13;
  }

  @Override
  public boolean supports(final SupportContext context) {
    String databaseType = norm(context.databaseType());
    String driverClassName = norm(context.driverClassName());
    String productName = norm(context.productName());
    return databaseType.contains("gauss")
        || driverClassName.contains("gauss")
        || productName.contains("gauss")
        || productName.contains("opengauss");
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
    String prefix = base.startsWith("jdbc:opengauss:") ? "jdbc:opengauss:" : "jdbc:gaussdb:";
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
