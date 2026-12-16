package org.simplepoint.plugin.mail.module;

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
import org.simplepoint.plugin.mail.api.service.MailDispatchContract;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;

class MailModuleMetadataTest {

  @Test
  void platformModuleDeclarationMatchesOwnershipAndContracts() {
    PlatformModule module = MailModule.class.getAnnotation(PlatformModule.class);
    assertNotNull(module);
    assertEquals("mail", module.id());
    assertTrue(Arrays.asList(module.packages()).contains("org.simplepoint.plugin.mail.api"));
    assertTrue(Arrays.asList(module.packages()).contains("org.simplepoint.plugin.mail.service"));
    assertTrue(Arrays.asList(module.packages()).contains("org.simplepoint.plugin.mail.repository"));
    assertTrue(Arrays.asList(module.packages()).contains("org.simplepoint.plugin.mail.module"));
    assertTrue(Arrays.asList(module.provides()).contains(MailDispatchContract.class));
    assertTrue(Arrays.asList(module.consumes()).contains(ObjectStorageSourceService.class));

    ModuleMigrations migrations = MailModule.class.getAnnotation(ModuleMigrations.class);
    assertNotNull(migrations);
    assertTrue(migrations.ownsSchema());
  }

  @Test
  void moduleImportsAndMigrationManifestAssetsArePackaged() throws Exception {
    ClassLoader loader = MailModule.class.getClassLoader();
    try (InputStream importsStream =
        loader.getResourceAsStream("META-INF/simplepoint/modules.imports")) {
      assertNotNull(importsStream);
      String content = new String(importsStream.readAllBytes(), StandardCharsets.UTF_8).trim();
      assertEquals(MailModule.class.getName(), content);
    }

    Properties manifest = new Properties();
    try (InputStream manifestStream =
        loader.getResourceAsStream("META-INF/simplepoint/modules/mail/db/manifest.properties")) {
      assertNotNull(manifestStream);
      manifest.load(manifestStream);
    }
    assertEquals(
        "simpoint_mail_accounts,simpoint_mail_messages,simpoint_mail_templates",
        manifest.getProperty("tables"));
    assertEquals("postgresql", manifest.getProperty("dialects"));
    assertEquals("V1__mail_foundation.sql", manifest.getProperty("migrations"));

    try (InputStream sqlStream =
        loader.getResourceAsStream(
            "META-INF/simplepoint/modules/mail/db/postgresql/V1__mail_foundation.sql")) {
      assertNotNull(sqlStream);
      String sql = new String(sqlStream.readAllBytes(), StandardCharsets.UTF_8);
      assertTrue(sql.contains("create table simpoint_mail_accounts"));
      assertTrue(sql.contains("create table simpoint_mail_templates"));
      assertTrue(sql.contains("create table simpoint_mail_messages"));
    }
  }
}
