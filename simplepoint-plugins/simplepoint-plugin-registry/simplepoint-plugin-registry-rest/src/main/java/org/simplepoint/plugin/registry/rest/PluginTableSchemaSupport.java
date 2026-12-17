package org.simplepoint.plugin.registry.rest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;

/** Builds platform table schemas with capability-filtered button declarations for plugin pages. */
final class PluginTableSchemaSupport {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private PluginTableSchemaSupport() {}

  static Map<String, Object> schema(
      final AnnotatedTableSchemaProvider provider,
      final Class<?> modelClass,
      final Predicate<ButtonDeclaration> allowedButton) {
    Map<String, Object> schema =
        MAPPER.convertValue(provider.jsonSchema(modelClass), new TypeReference<>() {});
    Set<Map<String, Object>> buttons = new LinkedHashSet<>();
    ButtonDeclarations declarations = modelClass.getAnnotation(ButtonDeclarations.class);
    if (declarations != null) {
      for (ButtonDeclaration declaration : declarations.value()) {
        if (allowedButton.test(declaration)) {
          buttons.add(provider.annotationAttributes(declaration));
        }
      }
    }
    return Map.of("schema", schema, "buttons", buttons);
  }
}
