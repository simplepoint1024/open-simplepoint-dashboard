package org.simplepoint.plugin.registry.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.plugin.rbac.tenant.api.service.ManagedTenantResourceService;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;

class PluginRegistryModuleMetadataTest {

  @Test
  void platformModuleDeclarationMatchesOwnershipAndContracts() {
    PlatformModule module = PluginRegistryModule.class.getAnnotation(PlatformModule.class);
    assertNotNull(module);
    assertEquals("plugin-registry", module.id());
    assertTrue(
        Arrays.asList(module.packages()).contains("org.simplepoint.plugin.registry.api"));
    assertTrue(
        Arrays.asList(module.packages()).contains("org.simplepoint.plugin.registry.service"));
    assertTrue(
        Arrays.asList(module.packages()).contains("org.simplepoint.plugin.registry.repository"));
    assertTrue(
        Arrays.asList(module.packages()).contains("org.simplepoint.plugin.registry.module"));
    assertTrue(Arrays.asList(module.provides()).contains(PluginRegistryPort.class));
    assertTrue(Arrays.asList(module.consumes()).contains(ManagedTenantResourceService.class));

    ModuleMigrations migrations = PluginRegistryModule.class.getAnnotation(ModuleMigrations.class);
    assertNotNull(migrations);
    assertTrue(migrations.ownsSchema());
  }

  @Test
  void moduleImportsAndMigrationManifestAssetsArePackaged() throws Exception {
    ClassLoader loader = PluginRegistryModule.class.getClassLoader();
    try (InputStream importsStream =
        loader.getResourceAsStream("META-INF/simplepoint/modules.imports")) {
      assertNotNull(importsStream);
      String content = new String(importsStream.readAllBytes(), StandardCharsets.UTF_8).trim();
      assertEquals(PluginRegistryModule.class.getName(), content);
    }

    Properties manifest = new Properties();
    try (InputStream manifestStream =
        loader.getResourceAsStream(
            "META-INF/simplepoint/modules/plugin-registry/db/manifest.properties")) {
      assertNotNull(manifestStream);
      manifest.load(manifestStream);
    }
    assertEquals(
        "simpoint_plg_catalog,simpoint_plg_extension_index,simpoint_plg_lifecycle_audits,"
            + "simpoint_plg_tenant_activations,simpoint_plg_versions",
        manifest.getProperty("tables"));
    assertEquals("postgresql", manifest.getProperty("dialects"));
    assertEquals(
        "V1__plugin_registry_foundation.sql,V2__plugin_registry_extension_scope.sql,"
            + "V3__plugin_registry_resource_binding.sql",
        manifest.getProperty("migrations"));

    try (InputStream sqlStream =
        loader.getResourceAsStream(
            "META-INF/simplepoint/modules/plugin-registry/db/postgresql/"
                + "V1__plugin_registry_foundation.sql")) {
      assertNotNull(sqlStream);
      String sql = new String(sqlStream.readAllBytes(), StandardCharsets.UTF_8);
      assertTrue(sql.contains("create table simpoint_plg_catalog"));
      assertTrue(sql.contains("create table simpoint_plg_versions"));
      assertTrue(sql.contains("create table simpoint_plg_extension_index"));
      assertTrue(sql.contains("create table simpoint_plg_tenant_activations"));
      assertTrue(sql.contains("create table simpoint_plg_lifecycle_audits"));
    }

    try (InputStream v2Stream =
        loader.getResourceAsStream(
            "META-INF/simplepoint/modules/plugin-registry/db/postgresql/"
                + "V2__plugin_registry_extension_scope.sql")) {
      assertNotNull(v2Stream);
      String v2Sql = new String(v2Stream.readAllBytes(), StandardCharsets.UTF_8);
      assertTrue(v2Sql.contains("scope_owner_key"));
      assertTrue(v2Sql.contains("uk_plg_ext_scope_type_key"));
    }
  }
}
