package org.simplepoint.plugin.infra.rest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;

/** Builds platform table schemas and capability-filtered action descriptors for infra pages. */
final class InfraTableSchemaSupport {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private InfraTableSchemaSupport() {}

  static Map<String, Object> schema(
      final AnnotatedTableSchemaProvider provider,
      final Class<?> modelClass,
      final List<Map<String, Object>> buttons) {
    Map<String, Object> schema =
        MAPPER.convertValue(provider.jsonSchema(modelClass), new TypeReference<>() {});
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("schema", schema);
    result.put("buttons", buttons == null ? List.of() : List.copyOf(buttons));
    return result;
  }

  static Map<String, Object> button(
      final String key,
      final String title,
      final String icon,
      final String type,
      final String authority,
      final int sort) {
    Map<String, Object> button = new LinkedHashMap<>();
    button.put("key", key);
    button.put("title", title);
    button.put("icon", icon);
    button.put("type", type);
    button.put("authority", authority);
    button.put("sort", sort);
    return button;
  }
}
