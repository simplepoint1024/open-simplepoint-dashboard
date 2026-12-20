package org.simplepoint.plugin.infra.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.plugin.infra.api.widget.InfraPortalWidgets;
import org.simplepoint.plugin.portal.api.declarative.AnnotatedPortalWidgetContributor;
import org.simplepoint.plugin.portal.api.declarative.ModulePortalWidgets;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Automatically registers the 4 {@code SYSTEM}-scope infrastructure monitoring portal widgets using
 * the declarative {@code @PortalWidget} + global JSON Schema framework.
 */
@Component("infraPortalWidgetContributor")
@ModulePortalWidgets({
  InfraPortalWidgets.ServiceHealthWidget.class,
  InfraPortalWidgets.ServiceRoutesWidget.class,
  InfraPortalWidgets.MqOverviewWidget.class,
  InfraPortalWidgets.ConfigChangesWidget.class
})
public class InfraPortalWidgetContributor extends AnnotatedPortalWidgetContributor {

  /** Creates a standalone contributor (used in unit tests without Spring). */
  public InfraPortalWidgetContributor() {
    super();
  }

  /** Creates the Spring-managed contributor wired to the global {@link JsonSchemaGenerator}. */
  @Autowired
  public InfraPortalWidgetContributor(
      final ObjectProvider<JsonSchemaGenerator> schemaGeneratorProvider,
      final ObjectProvider<ObjectMapper> objectMapperProvider) {
    super(
        schemaGeneratorProvider == null ? null : schemaGeneratorProvider.getIfAvailable(),
        objectMapperProvider == null ? null : objectMapperProvider.getIfAvailable());
  }
}
