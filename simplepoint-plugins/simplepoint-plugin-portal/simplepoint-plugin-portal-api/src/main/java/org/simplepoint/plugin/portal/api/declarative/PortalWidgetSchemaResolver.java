package org.simplepoint.plugin.portal.api.declarative;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.api.schema.LocalizedField;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.springframework.core.annotation.Order;

/**
 * Compiles strongly typed {@link PortalWidget} configuration DTO classes into standard JSON Schema
 * objects (using the platform's global {@link JsonSchemaGenerator} when available, with a
 * deterministic annotation-based fallback) and extracts default configuration values.
 */
public final class PortalWidgetSchemaResolver {

  private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

  private final @Nullable JsonSchemaGenerator jsonSchemaGenerator;
  private final ObjectMapper objectMapper;

  /**
   * Creates a schema resolver backed by an optional global {@link JsonSchemaGenerator} and
   * {@link ObjectMapper}.
   *
   * @param jsonSchemaGenerator optional platform global JSON Schema generator
   * @param objectMapper optional Jackson mapper (defaults to standard {@link JsonMapper})
   */
  public PortalWidgetSchemaResolver(
      final @Nullable JsonSchemaGenerator jsonSchemaGenerator,
      final @Nullable ObjectMapper objectMapper) {
    this.jsonSchemaGenerator = jsonSchemaGenerator;
    this.objectMapper =
        objectMapper == null ? JsonMapper.builder().findAndAddModules().build() : objectMapper;
  }

  /**
   * Generates a standard JSON Schema {@code Map} for the given widget configuration DTO class.
   *
   * @param configClass configuration DTO class (or {@code null} / {@link Void})
   * @return immutable JSON Schema map, or empty map when no config class is declared
   */
  public Map<String, Object> generateConfigSchema(final @Nullable Class<?> configClass) {
    if (configClass == null || configClass == Void.class || configClass == void.class) {
      return Map.of();
    }
    if (jsonSchemaGenerator != null) {
      ObjectNode node = jsonSchemaGenerator.generateSchema(configClass);
      if (node != null && !node.isEmpty()) {
        Map<String, Object> generated = objectMapper.convertValue(node, MAP_TYPE);
        return Collections.unmodifiableMap(new LinkedHashMap<>(generated));
      }
    }
    return buildFallbackSchema(configClass);
  }

  /**
   * Extracts default configuration values by instantiating a no-arg config DTO (when available)
   * and merging any explicit overrides supplied by a {@link PortalWidgetSpec}.
   *
   * @param configClass configuration DTO class
   * @param override optional explicit override map
   * @return immutable default configuration map
   */
  public Map<String, Object> resolveDefaultConfig(
      final @Nullable Class<?> configClass, final @Nullable Map<String, Object> override) {
    Map<String, Object> result = new LinkedHashMap<>();
    if (configClass != null
        && configClass != Void.class
        && configClass != void.class
        && !configClass.isInterface()
        && !Modifier.isAbstract(configClass.getModifiers())) {
      Object instance = tryInstantiateDefault(configClass);
      if (instance != null) {
        Map<String, Object> serialized = objectMapper.convertValue(instance, MAP_TYPE);
        if (serialized != null) {
          serialized.forEach(
              (key, value) -> {
                if (key != null && value != null) {
                  result.put(key, value);
                }
              });
        }
      }
    }
    if (override != null && !override.isEmpty()) {
      override.forEach(
          (key, value) -> {
            if (key != null && value != null) {
              result.put(key, value);
            }
          });
    }
    return result.isEmpty() ? Map.of() : Collections.unmodifiableMap(result);
  }

  /**
   * Converts a raw configuration map into the declared strongly typed DTO class.
   *
   * @param rawConfig raw configuration map
   * @param configClass target DTO class
   * @param <C> DTO type
   * @return deserialized DTO instance, or {@code null} when {@code configClass} is {@link Void}
   */
  public <C> @Nullable C bindConfig(
      final @Nullable Map<String, Object> rawConfig, final @Nullable Class<C> configClass) {
    if (configClass == null || configClass == Void.class || configClass == void.class) {
      return null;
    }
    Map<String, Object> safe = rawConfig == null ? Map.of() : rawConfig;
    try {
      return objectMapper.convertValue(safe, configClass);
    } catch (IllegalArgumentException ex) {
      return null;
    }
  }

  /**
   * Resolves the configuration DTO type declared either explicitly on {@link PortalWidget#configClass()}
   * or implicitly via the generic argument of {@link PortalWidgetSpec}.
   *
   * @param specClass widget specification class
   * @param annotation {@link PortalWidget} annotation on {@code specClass}
   * @return resolved config class, or {@code Void.class} when none declared
   */
  public static Class<?> resolveConfigClass(
      final Class<?> specClass, final PortalWidget annotation) {
    if (annotation.configClass() != Void.class) {
      return annotation.configClass();
    }
    Class<?> generic = resolveSpecGenericType(specClass);
    if (generic != null && generic != Void.class) {
      return generic;
    }
    if (!PortalWidgetSpec.class.isAssignableFrom(specClass)
        && hasSchemaFields(specClass)) {
      return specClass;
    }
    return Void.class;
  }

  private static @Nullable Class<?> resolveSpecGenericType(final Class<?> specClass) {
    for (Type iface : specClass.getGenericInterfaces()) {
      if (iface instanceof ParameterizedType pt
          && pt.getRawType() instanceof Class<?> raw
          && PortalWidgetSpec.class.isAssignableFrom(raw)
          && pt.getActualTypeArguments().length == 1
          && pt.getActualTypeArguments()[0] instanceof Class<?> argClass) {
        return argClass;
      }
    }
    Type superType = specClass.getGenericSuperclass();
    if (superType instanceof ParameterizedType pt
        && pt.getActualTypeArguments().length == 1
        && pt.getActualTypeArguments()[0] instanceof Class<?> argClass) {
      return argClass;
    }
    return null;
  }

  private static boolean hasSchemaFields(final Class<?> type) {
    if (type.isRecord()) {
      return type.getRecordComponents().length > 0;
    }
    for (Field field : type.getDeclaredFields()) {
      if (!Modifier.isStatic(field.getModifiers()) && !field.isSynthetic()) {
        return true;
      }
    }
    return false;
  }

  private static @Nullable Object tryInstantiateDefault(final Class<?> type) {
    try {
      Constructor<?> ctor = type.getDeclaredConstructor();
      ctor.setAccessible(true);
      return ctor.newInstance();
    } catch (ReflectiveOperationException ignored) {
      return null;
    }
  }

  private Map<String, Object> buildFallbackSchema(final Class<?> configClass) {
    Map<String, Object> root = new LinkedHashMap<>();
    root.put("type", "object");
    Schema classSchema = configClass.getAnnotation(Schema.class);
    if (classSchema != null) {
      if (!classSchema.title().isBlank()) {
        root.put("title", classSchema.title().trim());
      }
      if (!classSchema.description().isBlank()) {
        root.put("description", classSchema.description().trim());
      }
    }

    List<PropertyDescriptor> descriptors = collectProperties(configClass);
    Map<String, Object> properties = new LinkedHashMap<>();
    List<String> required = new ArrayList<>();
    for (PropertyDescriptor desc : descriptors) {
      properties.put(desc.name(), desc.schema());
      if (desc.required()) {
        required.add(desc.name());
      }
    }
    root.put("properties", Collections.unmodifiableMap(properties));
    if (!required.isEmpty()) {
      root.put("required", List.copyOf(required));
    }
    return Collections.unmodifiableMap(root);
  }

  private List<PropertyDescriptor> collectProperties(final Class<?> configClass) {
    List<PropertyDescriptor> list = new ArrayList<>();
    if (configClass.isRecord()) {
      RecordComponent[] components = configClass.getRecordComponents();
      for (int i = 0; i < components.length; i++) {
        RecordComponent comp = components[i];
        Schema schemaAnn = comp.getAnnotation(Schema.class);
        if (schemaAnn != null && schemaAnn.hidden()) {
          continue;
        }
        Order orderAnn = comp.getAnnotation(Order.class);
        int order = orderAnn != null ? orderAnn.value() : i;
        DictionaryField dictAnn = comp.getAnnotation(DictionaryField.class);
        LocalizedField locAnn = comp.getAnnotation(LocalizedField.class);
        Map<String, Object> prop =
            buildPropertySchema(
                comp.getType(), comp.getGenericType(), schemaAnn, dictAnn, locAnn, order);
        boolean required =
            schemaAnn != null
                && schemaAnn.requiredMode() == Schema.RequiredMode.REQUIRED;
        list.add(new PropertyDescriptor(comp.getName(), order, required, prop));
      }
    } else {
      Field[] fields = configClass.getDeclaredFields();
      for (int i = 0; i < fields.length; i++) {
        Field field = fields[i];
        if (Modifier.isStatic(field.getModifiers())
            || Modifier.isTransient(field.getModifiers())
            || field.isSynthetic()) {
          continue;
        }
        Schema schemaAnn = field.getAnnotation(Schema.class);
        if (schemaAnn != null && schemaAnn.hidden()) {
          continue;
        }
        Order orderAnn = field.getAnnotation(Order.class);
        int order = orderAnn != null ? orderAnn.value() : i;
        DictionaryField dictAnn = field.getAnnotation(DictionaryField.class);
        LocalizedField locAnn = field.getAnnotation(LocalizedField.class);
        Map<String, Object> prop =
            buildPropertySchema(
                field.getType(), field.getGenericType(), schemaAnn, dictAnn, locAnn, order);
        boolean required =
            schemaAnn != null
                && schemaAnn.requiredMode() == Schema.RequiredMode.REQUIRED;
        list.add(new PropertyDescriptor(field.getName(), order, required, prop));
      }
    }
    list.sort(Comparator.comparingInt(PropertyDescriptor::order));
    return list;
  }

  private Map<String, Object> buildPropertySchema(
      final Class<?> rawType,
      final Type genericType,
      final @Nullable Schema schemaAnn,
      final @Nullable DictionaryField dictAnn,
      final @Nullable LocalizedField locAnn,
      final int order) {
    Map<String, Object> prop = new LinkedHashMap<>();
    if (locAnn != null || rawType == LocalizedText.class) {
      prop.put("type", "object");
      prop.put("x-localized", true);
    } else if (rawType == boolean.class || rawType == Boolean.class) {
      prop.put("type", "boolean");
    } else if (rawType == int.class
        || rawType == Integer.class
        || rawType == long.class
        || rawType == Long.class) {
      prop.put("type", "integer");
    } else if (rawType == double.class
        || rawType == Double.class
        || rawType == float.class
        || rawType == Float.class
        || rawType == BigDecimal.class) {
      prop.put("type", "number");
    } else if (Collection.class.isAssignableFrom(rawType) || rawType.isArray()) {
      prop.put("type", "array");
      Class<?> itemType = resolveCollectionItemType(rawType, genericType);
      if (itemType != null && itemType != Object.class) {
        prop.put("items", buildSimpleTypeRef(itemType));
      }
    } else if (Map.class.isAssignableFrom(rawType)) {
      prop.put("type", "object");
    } else if (rawType.isEnum()) {
      prop.put("type", "string");
      Object[] constants = rawType.getEnumConstants();
      if (constants != null && constants.length > 0) {
        List<String> values = new ArrayList<>(constants.length);
        for (Object constant : constants) {
          values.add(((Enum<?>) constant).name());
        }
        prop.put("enum", List.copyOf(values));
      }
    } else if (rawType == String.class) {
      prop.put("type", "string");
    } else {
      prop.put("type", "object");
    }

    prop.put("x-order", order);

    if (schemaAnn != null) {
      applySchemaAnnotation(prop, schemaAnn);
    }
    if (dictAnn != null && !dictAnn.value().isBlank()) {
      String code = dictAnn.value().trim();
      prop.put("x-dictionary-code", code);
      Map<String, Object> ui = new LinkedHashMap<>();
      ui.put("dictCode", code);
      prop.put("x-ui", Collections.unmodifiableMap(ui));
    }
    return Collections.unmodifiableMap(prop);
  }

  private static void applySchemaAnnotation(
      final Map<String, Object> prop, final Schema schemaAnn) {
    if (!schemaAnn.title().isBlank()) {
      prop.put("title", schemaAnn.title().trim());
    }
    if (!schemaAnn.description().isBlank()) {
      prop.put("description", schemaAnn.description().trim());
    }
    if (schemaAnn.allowableValues().length > 0) {
      prop.put("enum", List.of(schemaAnn.allowableValues()));
    }
    if (!schemaAnn.minimum().isBlank()) {
      parseNumber(schemaAnn.minimum(), prop, "minimum");
    }
    if (!schemaAnn.maximum().isBlank()) {
      parseNumber(schemaAnn.maximum(), prop, "maximum");
    }
    if (schemaAnn.maxLength() < Integer.MAX_VALUE && schemaAnn.maxLength() > 0) {
      prop.put("maxLength", schemaAnn.maxLength());
    }
    if (schemaAnn.minLength() > 0) {
      prop.put("minLength", schemaAnn.minLength());
    }
    if (!schemaAnn.defaultValue().isBlank()) {
      prop.put("default", schemaAnn.defaultValue());
    }
  }

  private static void parseNumber(
      final String raw, final Map<String, Object> target, final String keyword) {
    try {
      if (raw.contains(".")) {
        target.put(keyword, Double.parseDouble(raw.trim()));
      } else {
        target.put(keyword, Long.parseLong(raw.trim()));
      }
    } catch (NumberFormatException ignored) {
      // Ignore malformed numeric hints on fallback path.
    }
  }

  private static @Nullable Class<?> resolveCollectionItemType(
      final Class<?> rawType, final Type genericType) {
    if (rawType.isArray()) {
      return rawType.getComponentType();
    }
    if (genericType instanceof ParameterizedType pt
        && pt.getActualTypeArguments().length == 1
        && pt.getActualTypeArguments()[0] instanceof Class<?> itemClass) {
      return itemClass;
    }
    return null;
  }

  private static Map<String, Object> buildSimpleTypeRef(final Class<?> itemType) {
    if (itemType == String.class) {
      return Map.of("type", "string");
    }
    if (itemType == Integer.class || itemType == Long.class) {
      return Map.of("type", "integer");
    }
    if (itemType == Boolean.class) {
      return Map.of("type", "boolean");
    }
    return Map.of("type", "object");
  }

  private record PropertyDescriptor(
      String name, int order, boolean required, Map<String, Object> schema) {}
}
