package org.simplepoint.plugin.portal.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.plugin.infra.api.widget.InfraPortalWidgets;
import org.simplepoint.plugin.portal.api.declarative.AnnotatedPortalWidgetContributor;
import org.simplepoint.plugin.portal.api.declarative.ModulePortalWidgets;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Ensures the 4 declarative {@code SYSTEM}-scope infrastructure monitoring widgets defined in
 * {@link InfraPortalWidgets} are always discoverable in Portal Designer even in distributed
 * microservice mode where {@code portal} runs on {@code common} while {@code infra} runs on {@code
 * auditing}. When co-located in standalone mode, {@code PortalDocumentSupport} deduplicates by
 * widget type seamlessly.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@ModulePortalWidgets({
  InfraPortalWidgets.ServiceHealthWidget.class,
  InfraPortalWidgets.ServiceRoutesWidget.class,
  InfraPortalWidgets.MqOverviewWidget.class,
  InfraPortalWidgets.ConfigChangesWidget.class
})
public class InfraPortalWidgetBridgeContributor extends AnnotatedPortalWidgetContributor {

  /** Creates a standalone contributor (used in unit tests without Spring). */
  public InfraPortalWidgetBridgeContributor() {
    super();
  }

  /** Creates the Spring-managed contributor wired to the global {@link JsonSchemaGenerator}. */
  @Autowired
  public InfraPortalWidgetBridgeContributor(
      final ObjectProvider<JsonSchemaGenerator> schemaGeneratorProvider,
      final ObjectProvider<ObjectMapper> objectMapperProvider) {
    super(
        schemaGeneratorProvider == null ? null : schemaGeneratorProvider.getIfAvailable(),
        objectMapperProvider == null ? null : objectMapperProvider.getIfAvailable());
  }
}
