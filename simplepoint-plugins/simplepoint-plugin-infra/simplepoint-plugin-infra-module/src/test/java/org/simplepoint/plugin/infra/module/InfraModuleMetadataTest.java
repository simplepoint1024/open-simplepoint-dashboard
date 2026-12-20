package org.simplepoint.plugin.infra.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.simplepoint.platform.composition.ModuleCatalog;
import org.simplepoint.platform.composition.ModuleDescriptor;
import org.simplepoint.platform.composition.ModuleDictionaryPlan;

/** Verifies module metadata, dictionaries, and PostgreSQL/H2 DDL migration integrity for {@code infra}. */
class InfraModuleMetadataTest {

  @Test
  void discoversInfraModuleDictionariesAndExecutesMigrationDdlCleanly() throws Exception {
    ClassLoader loader = getClass().getClassLoader();
    ModuleCatalog catalog = ModuleCatalog.discover(loader);
    var plan = catalog.plan(List.of("infra"));
    ModuleDescriptor infra =
        plan.modules().stream().filter(m -> "infra".equals(m.id())).findFirst().orElseThrow();
    assertTrue(infra.provides().containsKey("infra.monitoring:1"));

    var dicts = ModuleDictionaryPlan.declarations(plan);
    assertTrue(dicts.containsKey("infra"));
    assertEquals(9, dicts.get("infra").dictionaries().size());
    assertEquals(
        34, dicts.get("infra").dictionaries().stream().mapToInt(d -> d.items().size()).sum());

    String manifest =
        new String(
            loader
                .getResourceAsStream("META-INF/simplepoint/modules/infra/db/manifest.properties")
                .readAllBytes(),
            StandardCharsets.UTF_8);
    assertTrue(manifest.contains("V1__infra_foundation.sql"));
    assertTrue(manifest.contains("V2__infra_metrics_and_alerts.sql"));

    String ddlV1 =
        new String(
            loader
                .getResourceAsStream(
                    "META-INF/simplepoint/modules/infra/db/postgresql/V1__infra_foundation.sql")
                .readAllBytes(),
            StandardCharsets.UTF_8);
    String ddlV2 =
        new String(
            loader
                .getResourceAsStream(
                    "META-INF/simplepoint/modules/infra/db/postgresql/V2__infra_metrics_and_alerts.sql")
                .readAllBytes(),
            StandardCharsets.UTF_8);
    String jdbcUrl =
        "jdbc:h2:mem:infra_ddl_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
    try (Connection conn = DriverManager.getConnection(jdbcUrl, "sa", "");
        Statement stmt = conn.createStatement()) {
      for (String ddl : List.of(ddlV1, ddlV2)) {
        for (String raw : ddl.split(";")) {
          String sql = raw.trim();
          if (!sql.isEmpty()) {
            stmt.execute(sql);
          }
        }
      }
      for (String table :
          List.of(
              "simpoint_infra_provider_configs",
              "simpoint_infra_config_revisions",
              "simpoint_infra_operation_audits",
              "simpoint_infra_metric_snapshots",
              "simpoint_infra_alert_rules",
              "simpoint_infra_alert_events")) {
        var rs = stmt.executeQuery("select count(*) from " + table);
        assertTrue(rs.next());
        assertEquals(0, rs.getInt(1));
      }
    }
  }
}
