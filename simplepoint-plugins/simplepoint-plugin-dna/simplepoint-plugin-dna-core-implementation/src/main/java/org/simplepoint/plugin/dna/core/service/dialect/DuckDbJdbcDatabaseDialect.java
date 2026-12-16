package org.simplepoint.plugin.dna.core.service.dialect;

import java.util.Locale;
import org.simplepoint.plugin.dna.core.api.spi.JdbcTypeMapping;
import org.simplepoint.plugin.dna.core.service.dialect.type.PostgresqlJdbcTypeMapping;

/**
 * JDBC dialect for DuckDB in-process analytical database.
 */
public class DuckDbJdbcDatabaseDialect extends AbstractJdbcDatabaseDialect {

  @Override
  public String code() {
    return "duckdb";
  }

  @Override
  public String name() {
    return "DuckDB";
  }

  @Override
  public String description() {
    return "DuckDB analytical database dialect";
  }

  @Override
  public int order() {
    return 27;
  }

  @Override
  public JdbcTypeMapping typeMapping() {
    return PostgresqlJdbcTypeMapping.INSTANCE;
  }

  @Override
  public boolean supports(final SupportContext context) {
    String databaseType = norm(context.databaseType());
    String driverClassName = norm(context.driverClassName());
    String productName = norm(context.productName());
    return databaseType.contains("duckdb")
        || driverClassName.contains("duckdb")
        || productName.contains("duckdb");
  }

  private static String norm(final String value) {
    return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
  }
}
