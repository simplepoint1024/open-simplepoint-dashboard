package org.simplepoint.plugin.settings.module;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.plugin.settings.api.service.SystemSettingContract;

class SettingsModuleMetadataTest {

  @Test
  void declaresExpectedPlatformModuleAndMigrationAssets() throws IOException {
    PlatformModule module = SettingsModule.class.getAnnotation(PlatformModule.class);
    assertNotNull(module);
    assertEquals("settings", module.id());
    assertArrayEquals(
        new String[] {
          "org.simplepoint.plugin.settings.api",
          "org.simplepoint.plugin.settings.service",
          "org.simplepoint.plugin.settings.repository",
          "org.simplepoint.plugin.settings.module"
        },
        module.packages());
    assertArrayEquals(new Class<?>[] {SystemSettingContract.class}, module.provides());

    ModuleMigrations migrations = SettingsModule.class.getAnnotation(ModuleMigrations.class);
    assertNotNull(migrations);
    assertTrue(migrations.ownsSchema());

    String imports = readResource("META-INF/simplepoint/modules.imports").trim();
    assertEquals(SettingsModule.class.getName(), imports);

    Properties manifest = new Properties();
    try (InputStream in =
        getClass()
            .getClassLoader()
            .getResourceAsStream("META-INF/simplepoint/modules/settings/db/manifest.properties")) {
      assertNotNull(in);
      manifest.load(in);
    }
    assertEquals("simpoint_system_settings", manifest.getProperty("tables"));
    assertEquals("postgresql", manifest.getProperty("dialects"));
    assertEquals("V1__system_settings_foundation.sql", manifest.getProperty("migrations"));

    String sql =
        readResource(
            "META-INF/simplepoint/modules/settings/db/postgresql/V1__system_settings_foundation.sql");
    assertTrue(sql.contains("create table simpoint_system_settings"));
    assertTrue(sql.contains("constraint uk_system_settings_key unique (setting_key)"));
    assertTrue(sql.contains("updated_by_name varchar(128)"));
  }

  private String readResource(final String path) throws IOException {
    try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
      assertNotNull(in, "Missing classpath resource: " + path);
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
