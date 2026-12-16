package org.simplepoint.plugin.dna.core.service.dialect;

import java.util.Locale;

/**
 * JDBC dialect for OceanBase (supports both MySQL and Oracle tenant modes).
 */
public class OceanBaseJdbcDatabaseDialect extends MysqlJdbcDatabaseDialect {

  @Override
  public String code() {
    return "oceanbase";
  }

  @Override
  public String name() {
    return "OceanBase";
  }

  @Override
  public String description() {
    return "OceanBase distributed database dialect";
  }

  @Override
  public int order() {
    return 14;
  }

  @Override
  public boolean supports(final SupportContext context) {
    String databaseType = norm(context.databaseType());
    String driverClassName = norm(context.driverClassName());
    String productName = norm(context.productName());
    return databaseType.contains("oceanbase")
        || driverClassName.contains("oceanbase")
        || productName.contains("oceanbase");
  }

  private static String norm(final String value) {
    return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
  }
}
