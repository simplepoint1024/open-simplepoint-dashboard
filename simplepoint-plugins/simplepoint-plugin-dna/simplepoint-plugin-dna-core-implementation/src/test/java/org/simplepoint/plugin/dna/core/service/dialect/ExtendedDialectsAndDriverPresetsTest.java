package org.simplepoint.plugin.dna.core.service.dialect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.dna.core.api.entity.JdbcDriverDefinition;
import org.simplepoint.plugin.dna.core.api.properties.DnaProperties;
import org.simplepoint.plugin.dna.core.api.spi.JdbcDatabaseDialect;
import org.simplepoint.plugin.dna.core.service.support.JdbcDriverPresetCatalog;
import org.simplepoint.plugin.dna.core.service.support.MavenJdbcDriverArtifactDownloader;

class ExtendedDialectsAndDriverPresetsTest {

  @Test
  void shouldResolveAllSixNewDatabaseDialects() {
    var kingbase = new KingbaseJdbcDatabaseDialect();
    assertTrue(kingbase.supports(ctx("kingbase", "com.kingbase8.Driver", "KingbaseES")));
    assertEquals(
        "jdbc:kingbase8://localhost:54321/appdb?ssl=false",
        kingbase.remapJdbcUrlCatalog("jdbc:kingbase8://localhost:54321/demo?ssl=false", "appdb", null));

    var gauss = new GaussDbJdbcDatabaseDialect();
    assertTrue(gauss.supports(ctx("gaussdb", "org.opengauss.Driver", "openGauss")));
    assertEquals(
        "jdbc:opengauss://localhost:5432/prod",
        gauss.remapJdbcUrlCatalog("jdbc:opengauss://localhost:5432/postgres", "prod", null));

    var oceanbase = new OceanBaseJdbcDatabaseDialect();
    assertTrue(oceanbase.supports(ctx("oceanbase", "com.oceanbase.jdbc.Driver", "OceanBase")));

    var doris = new DorisJdbcDatabaseDialect();
    assertTrue(doris.supports(ctx("doris", "com.mysql.cj.jdbc.Driver", "Apache Doris")));
    assertFalse(doris.supportsConstraintManagement());

    var sqlite = new SqliteJdbcDatabaseDialect();
    assertTrue(sqlite.supports(ctx("sqlite", "org.sqlite.JDBC", "SQLite")));

    var duckdb = new DuckDbJdbcDatabaseDialect();
    assertTrue(duckdb.supports(ctx("duckdb", "org.duckdb.DuckDBDriver", "DuckDB")));
  }

  @Test
  void mavenDownloaderShouldBuildStandardAndClassifierUris() {
    DnaProperties props = new DnaProperties();
    props.setMavenRepositoryUrl("https://maven.aliyun.com/repository/public/");
    var downloader = new MavenJdbcDriverArtifactDownloader(props);
    JdbcDriverDefinition driver = new JdbcDriverDefinition();

    URI pg = downloader.resolveArtifactUri(driver, "org.postgresql:postgresql:42.7.5");
    assertEquals(
        "https://maven.aliyun.com/repository/public/org/postgresql/postgresql/42.7.5/postgresql-42.7.5.jar",
        pg.toString());

    driver.setMavenRepositoryUrl("https://nexus.internal/maven2");
    URI ch = downloader.resolveArtifactUri(driver, "com.clickhouse:clickhouse-jdbc:0.7.2:all");
    assertEquals(
        "https://nexus.internal/maven2/com/clickhouse/clickhouse-jdbc/0.7.2/clickhouse-jdbc-0.7.2-all.jar",
        ch.toString());
  }

  @Test
  void presetCatalogShouldProvideCoreDomesticAndOlapPresets() {
    var presets = JdbcDriverPresetCatalog.list();
    assertTrue(presets.size() >= 14);
    assertTrue(presets.stream().anyMatch(p -> "postgresql".equals(p.code())));
    assertTrue(presets.stream().anyMatch(p -> "kingbase".equals(p.code())));
    assertTrue(presets.stream().anyMatch(p -> "doris".equals(p.code())));
    assertTrue(presets.stream().anyMatch(p -> "duckdb".equals(p.code())));
  }

  private static JdbcDatabaseDialect.SupportContext ctx(
      final String dbType, final String driverClass, final String product) {
    return new JdbcDatabaseDialect.SupportContext(
        dbType, driverClass, product, "1.0", null, null, "\"", java.util.Map.of());
  }
}
