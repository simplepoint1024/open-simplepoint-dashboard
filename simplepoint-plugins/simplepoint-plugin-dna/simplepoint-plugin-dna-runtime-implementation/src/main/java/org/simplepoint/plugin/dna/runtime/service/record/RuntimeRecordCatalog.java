package org.simplepoint.plugin.dna.runtime.service.record;

import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.sql.DataSource;
import org.apache.calcite.adapter.jdbc.JdbcConvention;
import org.apache.calcite.adapter.jdbc.JdbcSchema;
import org.apache.calcite.adapter.jdbc.JdbcTable;
import org.apache.calcite.linq4j.tree.Expression;
import org.apache.calcite.rel.type.RelDataTypeSystem;
import org.apache.calcite.rel.type.RelProtoDataType;
import org.apache.calcite.schema.SchemaPlus;
import org.apache.calcite.schema.Schemas;
import org.apache.calcite.schema.Table;
import org.apache.calcite.schema.lookup.IgnoreCaseLookup;
import org.apache.calcite.schema.lookup.LikePattern;
import org.apache.calcite.schema.lookup.Lookup;
import org.apache.calcite.sql.SqlDialect;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.simplepoint.data.calcite.core.query.CalciteSchemaConfigurer;
import org.simplepoint.plugin.dna.runtime.service.schema.RuntimeSchemaDialect;

/**
 * One trusted catalog contract for business and infrastructure SQL, preserving UTC and
 * microseconds while lazily resolving only allowlisted tables and caching schema-versioned JDBC
 * metadata per underlying datasource pool.
 */
final class RuntimeRecordCatalog implements CalciteSchemaConfigurer {

  private static final Map<DataSource, PoolMetadataCache> POOL_CACHES =
      Collections.synchronizedMap(new WeakHashMap<>());

  private final DataSource dataSource;
  private final DataSource cacheKeyDataSource;
  private final RuntimeSchemaDialect dialect;
  private final String catalogName;
  private final String schemaName;
  private final Map<String, String> tableVersions;

  RuntimeRecordCatalog(
      final DataSource dataSource,
      final RuntimeSchemaDialect dialect,
      final String catalogName,
      final String schemaName,
      final Set<String> tables) {
    this(
        dataSource,
        null,
        dialect,
        catalogName,
        schemaName,
        defaultVersions(tables));
  }

  RuntimeRecordCatalog(
      final DataSource dataSource,
      final DataSource cacheKeyDataSource,
      final RuntimeSchemaDialect dialect,
      final String catalogName,
      final String schemaName,
      final Map<String, String> tableVersions) {
    this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    this.cacheKeyDataSource = cacheKeyDataSource;
    this.dialect = Objects.requireNonNull(dialect, "dialect");
    this.catalogName = catalogName;
    this.schemaName = schemaName;
    Map<String, String> normalized = new HashMap<>();
    for (var entry : tableVersions.entrySet()) {
      normalized.put(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue());
    }
    this.tableVersions = Map.copyOf(normalized);
  }

  private static Map<String, String> defaultVersions(final Set<String> tables) {
    Map<String, String> map = new HashMap<>();
    for (String table : tables) {
      map.put(table.toLowerCase(Locale.ROOT), "ephemeral");
    }
    return map;
  }

  @Override
  public void configure(final SchemaPlus root) {
    PoolMetadataCache poolCache =
        cacheKeyDataSource == null
            ? null
            : POOL_CACHES.computeIfAbsent(cacheKeyDataSource, ignored -> new PoolMetadataCache());
    String dialectKey = dialect.dialectId();
    SqlDialect sqlDialect =
        poolCache == null || dialectKey == null
            ? JdbcSchema.createDialect(dialect.recordSqlDialectFactory(), dataSource)
            : poolCache.sqlDialects.computeIfAbsent(
                dialectKey,
                ignored -> JdbcSchema.createDialect(dialect.recordSqlDialectFactory(), dataSource));
    Expression expression = Schemas.subSchemaExpression(root, "runtime", JdbcSchema.class);
    JdbcConvention convention = JdbcConvention.of(sqlDialect, expression, "runtime");
    RuntimeRecordJdbcSchema schema =
        new RuntimeRecordJdbcSchema(
            dataSource,
            sqlDialect,
            convention,
            catalogName,
            schemaName,
            tableVersions,
            poolCache);
    root.add("runtime", schema);
  }

  @Override
  public Class<? extends RelDataTypeSystem> typeSystem() {
    return RuntimeRecordTypeSystem.class;
  }

  @Override
  public ZoneId timeZone() {
    return ZoneId.of("UTC");
  }

  private static final class PoolMetadataCache {
    private final Map<String, SqlDialect> sqlDialects = new ConcurrentHashMap<>();
    private final Map<String, String> exactTableNames = new ConcurrentHashMap<>();
    private final Map<String, RelProtoDataType> rowTypes = new ConcurrentHashMap<>();
  }

  /**
   * Lazy allowlisted {@link JdbcSchema} avoiding full-schema {@code getTables("%")} scans and
   * repeated {@code getColumns()} roundtrips across queries sharing a datasource pool.
   */
  private static final class RuntimeRecordJdbcSchema extends JdbcSchema {
    private final Map<String, String> allowedTableVersions;
    private final @Nullable PoolMetadataCache poolCache;
    private final String namespacePrefix;
    private final Map<String, Table> sessionTables = new HashMap<>();
    private final Lookup<Table> lazyLookup;

    private RuntimeRecordJdbcSchema(
        final DataSource dataSource,
        final SqlDialect dialect,
        final JdbcConvention convention,
        final @Nullable String catalog,
        final @Nullable String schema,
        final Map<String, String> allowedTableVersions,
        final @Nullable PoolMetadataCache poolCache) {
      super(dataSource, dialect, convention, catalog, schema);
      this.allowedTableVersions = allowedTableVersions;
      this.poolCache = poolCache;
      this.namespacePrefix = (catalog == null ? "" : catalog) + "|" + (schema == null ? "" : schema) + "|";
      this.lazyLookup = new IgnoreCaseLookup<>() {
        @Override
        public @Nullable Table get(final String name) {
          return resolveTable(name);
        }

        @Override
        public Set<String> getNames(final LikePattern pattern) {
          Set<String> matched = new LinkedHashSet<>();
          for (String lowerName : allowedTableVersions.keySet()) {
            String cachedExact = exactName(lowerName);
            if (cachedExact != null) {
              if (pattern.matcher().apply(cachedExact)) {
                matched.add(cachedExact);
              }
            } else {
              Table resolved = resolveTable(lowerName);
              if (resolved != null) {
                String exact = exactName(lowerName);
                String candidate = exact != null ? exact : lowerName;
                if (pattern.matcher().apply(candidate)) {
                  matched.add(candidate);
                }
              }
            }
          }
          return matched;
        }
      };
    }

    @Override
    public Lookup<Table> tables() {
      return lazyLookup;
    }

    private @Nullable Table resolveTable(final String name) {
      if (name == null) {
        return null;
      }
      String lower = name.toLowerCase(Locale.ROOT);
      String versionToken = allowedTableVersions.get(lower);
      if (versionToken == null) {
        return null;
      }
      Table cachedInSession = sessionTables.get(lower);
      if (cachedInSession != null) {
        return cachedInSession;
      }
      Lookup<Table> rawLookup = super.tables();
      String cachedExact = exactName(lower);
      Table raw = null;
      if (cachedExact != null) {
        raw = rawLookup.get(cachedExact);
      }
      if (raw == null) {
        raw = rawLookup.get(name);
      }
      if (raw == null) {
        String upper = name.toUpperCase(Locale.ROOT);
        if (!upper.equals(name)) {
          raw = rawLookup.get(upper);
        }
      }
      if (raw == null && !lower.equals(name)) {
        raw = rawLookup.get(lower);
      }
      if (raw == null) {
        for (String physicalName : rawLookup.getNames(LikePattern.any())) {
          if (physicalName != null && physicalName.equalsIgnoreCase(lower)) {
            raw = rawLookup.get(physicalName);
            break;
          }
        }
      }
      if (raw == null) {
        return null;
      }
      if (raw instanceof JdbcTable jdbcTable) {
        if (poolCache != null) {
          poolCache.exactTableNames.put(namespacePrefix + lower, jdbcTable.jdbcTableName);
        }
        String rowTypeKey =
            poolCache == null
                ? null
                : namespacePrefix + jdbcTable.jdbcTableName + "|" + versionToken;
        Table wrapped =
            new RuntimeRecordJdbcTable(
                jdbcTable, poolCache == null ? null : poolCache.rowTypes, rowTypeKey);
        sessionTables.put(lower, wrapped);
        return wrapped;
      }
      sessionTables.put(lower, raw);
      return raw;
    }

    private @Nullable String exactName(final String lower) {
      return poolCache == null ? null : poolCache.exactTableNames.get(namespacePrefix + lower);
    }
  }
}
