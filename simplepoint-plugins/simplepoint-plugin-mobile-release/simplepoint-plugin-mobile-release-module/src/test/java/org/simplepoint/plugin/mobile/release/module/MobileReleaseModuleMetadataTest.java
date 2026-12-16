package org.simplepoint.plugin.mobile.release.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.simplepoint.platform.composition.ModuleCatalog;
import org.simplepoint.platform.composition.ModuleDescriptor;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.plugin.mobile.release.api.service.MobileReleaseContract;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;

class MobileReleaseModuleMetadataTest {

  @Test
  void discoversModuleWithExpectedProvidesConsumesAndPackages() {
    ModuleCatalog catalog = ModuleCatalog.discover(getClass().getClassLoader());
    ModuleDescriptor descriptor =
        catalog.modules().stream()
            .filter(module -> "mobile-release".equals(module.id()))
            .findFirst()
            .orElseThrow();

    assertEquals(
        Set.of(
            "org.simplepoint.plugin.mobile.release.api",
            "org.simplepoint.plugin.mobile.release.service",
            "org.simplepoint.plugin.mobile.release.repository",
            "org.simplepoint.plugin.mobile.release.module"),
        Set.copyOf(descriptor.packages()));
    assertTrue(descriptor.provides().values().contains(MobileReleaseContract.class));
    assertTrue(descriptor.consumes().values().contains(ObjectStorageSourceService.class));

    ModuleMigrations migrations = MobileReleaseModule.class.getAnnotation(ModuleMigrations.class);
    assertNotNull(migrations);
    assertTrue(migrations.ownsSchema());
  }

  @Test
  void packagesValidMigrationManifestAndFoundationSql() throws Exception {
    ClassLoader loader = getClass().getClassLoader();
    try (InputStream imports = loader.getResourceAsStream("META-INF/simplepoint/modules.imports")) {
      assertNotNull(imports);
      String line = new String(imports.readAllBytes(), StandardCharsets.UTF_8).trim();
      assertEquals(MobileReleaseModule.class.getName(), line);
    }

    Properties manifest = new Properties();
    try (InputStream in =
        loader.getResourceAsStream(
            "META-INF/simplepoint/modules/mobile-release/db/manifest.properties")) {
      assertNotNull(in);
      manifest.load(in);
    }
    assertEquals("simpoint_mobile_app_releases", manifest.getProperty("tables"));
    assertEquals("postgresql", manifest.getProperty("dialects"));
    assertEquals("V1__mobile_release_foundation.sql", manifest.getProperty("migrations"));

    try (InputStream sqlStream =
        loader.getResourceAsStream(
            "META-INF/simplepoint/modules/mobile-release/db/postgresql/"
                + "V1__mobile_release_foundation.sql")) {
      assertNotNull(sqlStream);
      String sql = new String(sqlStream.readAllBytes(), StandardCharsets.UTF_8);
      assertTrue(sql.contains("create table simpoint_mobile_app_releases"));
      assertTrue(sql.contains("storage_tenant_id varchar(64)"));
      assertTrue(sql.contains("min_supported_build_number bigint"));
    }
  }
}
