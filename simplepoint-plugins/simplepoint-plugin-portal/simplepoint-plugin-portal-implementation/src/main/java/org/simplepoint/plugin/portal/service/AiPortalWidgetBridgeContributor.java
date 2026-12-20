package org.simplepoint.plugin.portal.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.plugin.ai.agent.api.widget.AiPortalWidgets;
import org.simplepoint.plugin.portal.api.declarative.AnnotatedPortalWidgetContributor;
import org.simplepoint.plugin.portal.api.declarative.ModulePortalWidgets;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Ensures declarative AI Agent portal widgets defined in {@link AiPortalWidgets} are always
 * discoverable in Portal Designer in both distributed microservice mode ({@code portal} on {@code
 * common}, {@code ai-agent} on {@code ai}) and co-located standalone mode.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@ModulePortalWidgets({AiPortalWidgets.AgentChatWidget.class})
public class AiPortalWidgetBridgeContributor extends AnnotatedPortalWidgetContributor {

  /** Creates a standalone contributor (used in unit tests without Spring). */
  public AiPortalWidgetBridgeContributor() {
    super();
  }

  /** Creates the Spring-managed contributor wired to the global {@link JsonSchemaGenerator}. */
  @Autowired
  public AiPortalWidgetBridgeContributor(
      final ObjectProvider<JsonSchemaGenerator> schemaGeneratorProvider,
      final ObjectProvider<ObjectMapper> objectMapperProvider) {
    super(
        schemaGeneratorProvider == null ? null : schemaGeneratorProvider.getIfAvailable(),
        objectMapperProvider == null ? null : objectMapperProvider.getIfAvailable());
  }
}
