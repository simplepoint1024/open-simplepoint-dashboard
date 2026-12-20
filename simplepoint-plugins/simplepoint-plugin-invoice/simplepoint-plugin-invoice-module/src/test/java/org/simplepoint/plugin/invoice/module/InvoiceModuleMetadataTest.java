package org.simplepoint.plugin.invoice.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.plugin.ai.core.api.service.AiVisionPort;
import org.simplepoint.plugin.invoice.api.service.InvoiceAllocationPort;
import org.simplepoint.plugin.invoice.api.service.InvoiceAnalyticsPort;
import org.simplepoint.plugin.invoice.api.service.InvoicePatrolCallbackPort;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;

class InvoiceModuleMetadataTest {

  @Test
  void platformModuleDeclarationMatchesOwnershipAndContracts() {
    PlatformModule module = InvoiceModule.class.getAnnotation(PlatformModule.class);
    assertNotNull(module);
    assertEquals("invoice", module.id());
    assertTrue(Arrays.asList(module.packages()).contains("org.simplepoint.plugin.invoice.api"));
    assertTrue(Arrays.asList(module.packages()).contains("org.simplepoint.plugin.invoice.service"));
    assertTrue(
        Arrays.asList(module.packages()).contains("org.simplepoint.plugin.invoice.repository"));
    assertTrue(Arrays.asList(module.packages()).contains("org.simplepoint.plugin.invoice.module"));
    assertTrue(Arrays.asList(module.provides()).contains(InvoiceAllocationPort.class));
    assertTrue(Arrays.asList(module.provides()).contains(InvoiceAnalyticsPort.class));
    assertTrue(Arrays.asList(module.provides()).contains(InvoicePatrolCallbackPort.class));
    assertTrue(Arrays.asList(module.consumes()).contains(ObjectStorageSourceService.class));
    assertTrue(Arrays.asList(module.consumes()).contains(AiVisionPort.class));
    assertTrue(Arrays.asList(module.consumes()).contains(SchedulerControlPort.class));

    ModuleMigrations migrations = InvoiceModule.class.getAnnotation(ModuleMigrations.class);
    assertNotNull(migrations);
    assertTrue(migrations.ownsSchema());
  }

  @Test
  void moduleImportsAndMigrationManifestAssetsArePackaged() throws Exception {
    ClassLoader loader = InvoiceModule.class.getClassLoader();
    try (InputStream importsStream =
        loader.getResourceAsStream("META-INF/simplepoint/modules.imports")) {
      assertNotNull(importsStream);
      String content = new String(importsStream.readAllBytes(), StandardCharsets.UTF_8).trim();
      assertEquals(InvoiceModule.class.getName(), content);
    }

    Properties manifest = new Properties();
    try (InputStream manifestStream =
        loader.getResourceAsStream("META-INF/simplepoint/modules/invoice/db/manifest.properties")) {
      assertNotNull(manifestStream);
      manifest.load(manifestStream);
    }
    List<String> expectedTables =
        List.of(
            "simpoint_inv_allocation_events",
            "simpoint_inv_allocations",
            "simpoint_inv_compliance_rules",
            "simpoint_inv_entities",
            "simpoint_inv_files",
            "simpoint_inv_invoice_lines",
            "simpoint_inv_invoices",
            "simpoint_inv_providers",
            "simpoint_inv_risk_alerts",
            "simpoint_inv_share_grants",
            "simpoint_inv_verifications");
    assertEquals(String.join(",", expectedTables), manifest.getProperty("tables"));
    assertEquals("postgresql", manifest.getProperty("dialects"));
    assertEquals(
        "V1__invoice_foundation.sql,V2__invoice_traceability_enrichment.sql",
        manifest.getProperty("migrations"));

    StringBuilder combinedSql = new StringBuilder();
    for (String file :
        List.of("V1__invoice_foundation.sql", "V2__invoice_traceability_enrichment.sql")) {
      try (InputStream sqlStream =
          loader.getResourceAsStream(
              "META-INF/simplepoint/modules/invoice/db/postgresql/" + file)) {
        assertNotNull(sqlStream, () -> "Missing migration script " + file);
        combinedSql.append(new String(sqlStream.readAllBytes(), StandardCharsets.UTF_8));
      }
    }
    String sql = combinedSql.toString();
    for (String table : expectedTables) {
      assertTrue(
          sql.contains("create table " + table)
              || sql.contains("create table if not exists " + table),
          () -> "Missing DDL for " + table);
    }
  }

  @Test
  void portalWidgetContributorExposesWalletAndRiskWidgets() {
    InvoicePortalWidgetContributor contributor = new InvoicePortalWidgetContributor();
    List<PortalWidgetDefinition> widgets = contributor.widgets();
    assertEquals(2, widgets.size());

    PortalWidgetDefinition wallet = widgets.get(0);
    assertEquals("invoice.my_wallet@1", wallet.widgetType());
    assertEquals(WidgetCategory.EXTENSION, wallet.category());
    assertEquals(List.of("TENANT"), wallet.supportedScopes());
    assertEquals(List.of(ClientType.WEB, ClientType.MOBILE), wallet.supportedClients());
    assertEquals(List.of("invoice.wallet.view"), wallet.requiredAuthorities());

    PortalWidgetDefinition risks = widgets.get(1);
    assertEquals("invoice.risk_alerts@1", risks.widgetType());
    assertEquals(WidgetCategory.EXTENSION, risks.category());
    assertEquals(List.of("TENANT"), risks.supportedScopes());
    assertEquals(List.of(ClientType.WEB, ClientType.MOBILE), risks.supportedClients());
    assertEquals(List.of("invoice.risks.view"), risks.requiredAuthorities());
  }
}
