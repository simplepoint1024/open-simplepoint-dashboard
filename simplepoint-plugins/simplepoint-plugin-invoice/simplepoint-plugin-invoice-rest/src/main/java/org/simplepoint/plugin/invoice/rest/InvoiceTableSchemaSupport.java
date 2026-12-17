package org.simplepoint.plugin.invoice.rest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoicePageView;
import org.springframework.data.domain.Page;

/** Builds platform table schemas with invoice capability-filtered button declarations. */
final class InvoiceTableSchemaSupport {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private InvoiceTableSchemaSupport() {}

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

  static <T> InvoicePageView<T> toPageView(final Page<T> page) {
    return new InvoicePageView<>(
        page.getContent(),
        page.getNumber(),
        page.getSize(),
        page.getTotalElements(),
        page.getTotalPages());
  }
}
