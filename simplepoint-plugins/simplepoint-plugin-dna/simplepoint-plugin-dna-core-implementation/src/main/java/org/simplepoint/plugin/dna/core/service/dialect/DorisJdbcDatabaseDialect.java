package org.simplepoint.plugin.dna.core.service.dialect;

import java.util.Locale;

/**
 * JDBC dialect for Apache Doris and StarRocks real-time analytical databases (MySQL wire protocol).
 */
public class DorisJdbcDatabaseDialect extends MysqlJdbcDatabaseDialect {

  @Override
  public String code() {
    return "doris";
  }

  @Override
  public String name() {
    return "Apache Doris / StarRocks";
  }

  @Override
  public String description() {
    return "Apache Doris and StarRocks OLAP dialect (MySQL protocol compatible)";
  }

  @Override
  public int order() {
    return 15;
  }

  @Override
  public boolean supports(final SupportContext context) {
    String databaseType = norm(context.databaseType());
    String productName = norm(context.productName());
    return databaseType.contains("doris")
        || databaseType.contains("starrocks")
        || productName.contains("doris")
        || productName.contains("starrocks");
  }

  @Override
  public boolean supportsConstraintManagement() {
    return false;
  }

  private static String norm(final String value) {
    return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
  }
}
