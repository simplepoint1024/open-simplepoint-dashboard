package org.simplepoint.plugin.dna.core.service.dialect;

import java.util.List;
import java.util.Locale;
import org.simplepoint.plugin.dna.core.api.vo.JdbcMetadataModels;

/**
 * JDBC dialect for SQLite embedded databases.
 */
public class SqliteJdbcDatabaseDialect extends AbstractJdbcDatabaseDialect {

  @Override
  public String code() {
    return "sqlite";
  }

  @Override
  public String name() {
    return "SQLite";
  }

  @Override
  public String description() {
    return "SQLite embedded relational database dialect";
  }

  @Override
  public int order() {
    return 26;
  }

  @Override
  public boolean supports(final SupportContext context) {
    String databaseType = norm(context.databaseType());
    String driverClassName = norm(context.driverClassName());
    String productName = norm(context.productName());
    return databaseType.contains("sqlite")
        || driverClassName.contains("sqlite")
        || productName.contains("sqlite");
  }

  @Override
  public List<String> visibleCatalogs(final List<String> catalogs, final SupportContext context) {
    return List.of();
  }

  @Override
  public List<String> visibleSchemas(
      final List<String> schemas, final String catalog, final SupportContext context) {
    return List.of();
  }

  @Override
  public boolean supportsNamespaceCreate(final JdbcMetadataModels.NodeType type) {
    return false;
  }

  @Override
  public boolean supportsNamespaceDrop(final JdbcMetadataModels.NodeType type) {
    return false;
  }

  @Override
  public boolean supportsConstraintManagement() {
    return false;
  }

  @Override
  public String buildDropTableSql(final String qualifiedName, final boolean cascade) {
    return "DROP TABLE " + qualifiedName;
  }

  @Override
  public String buildDropViewSql(final String qualifiedName, final boolean cascade) {
    return "DROP VIEW " + qualifiedName;
  }

  private static String norm(final String value) {
    return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
  }
}
