package org.simplepoint.plugin.registry.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginManifestSpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** JSON serialization and validation helpers for plugin registry entity text columns. */
@Component
class PluginJsonSupport {

  private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

  private static final TypeReference<Map<String, Object>> OBJECT_MAP_TYPE =
      new TypeReference<>() {};

  private final ObjectMapper objectMapper;
  private final ObjectWriter canonicalPrettyWriter;

  @Autowired
  PluginJsonSupport() {
    this(JsonMapper.builder().findAndAddModules().build());
  }

  PluginJsonSupport(final ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
    ObjectMapper canonicalMapper =
        objectMapper.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    DefaultPrettyPrinter printer = new DefaultPrettyPrinter();
    DefaultIndenter lfIndenter = new DefaultIndenter("  ", "\n");
    printer.indentObjectsWith(lfIndenter);
    printer.indentArraysWith(lfIndenter);
    this.canonicalPrettyWriter = canonicalMapper.writer(printer);
  }

  ObjectMapper mapper() {
    return objectMapper;
  }

  String toJson(final @Nullable Object value) {
    if (value == null) {
      return null;
    }
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new PluginRegistryException(
          500,
          "PLUGIN_JSON_SERIALIZE_FAILED",
          "plugin.error.jsonSerializeFailed",
          "插件元数据序列化失败",
          ex);
    }
  }

  String toPrettyCanonicalJson(final Object value) {
    try {
      return canonicalPrettyWriter.writeValueAsString(value) + "\n";
    } catch (JsonProcessingException ex) {
      throw new PluginRegistryException(
          500,
          "PLUGIN_JSON_SERIALIZE_FAILED",
          "plugin.error.jsonSerializeFailed",
          "插件规范清单序列化失败",
          ex);
    }
  }

  /**
   * Serializes a {@link PluginManifestSpec} into canonical version storage JSON, embedding the
   * structured {@code runtime.frontendRemote} block alongside flat fields so both structured
   * readers and {@link PluginManifestSpec} deserializers agree.
   */
  String toCanonicalManifestJson(final @Nullable PluginManifestSpec manifest) {
    if (manifest == null) {
      return null;
    }
    ObjectNode root = objectMapper.valueToTree(manifest);
    ObjectNode runtime = buildRuntimeNode(manifest);
    if (runtime != null) {
      root.set("runtime", runtime);
    }
    return toJson(root);
  }

  private @Nullable ObjectNode buildRuntimeNode(final PluginManifestSpec manifest) {
    ObjectNode runtime = objectMapper.createObjectNode();
    if (PluginActorAccess.trimToNull(manifest.moduleId()) != null) {
      runtime.put("moduleId", manifest.moduleId().trim());
    }
    if (PluginActorAccess.trimToNull(manifest.httpNamespace()) != null) {
      runtime.put("httpNamespace", manifest.httpNamespace().trim());
    }
    if (PluginActorAccess.trimToNull(manifest.remoteEndpoint()) != null) {
      runtime.put("remoteEndpoint", manifest.remoteEndpoint().trim());
    }
    String remoteName = PluginActorAccess.trimToNull(manifest.frontendRemoteName());
    String remoteEntry = PluginActorAccess.trimToNull(manifest.frontendRemoteEntry());
    if (remoteName != null && remoteEntry != null) {
      ObjectNode frontendRemote = objectMapper.createObjectNode();
      frontendRemote.put("name", remoteName);
      frontendRemote.put("entry", remoteEntry);
      String mfVersion = PluginActorAccess.trimToNull(manifest.frontendMfVersion());
      frontendRemote.put(
          "mfVersion", mfVersion == null ? PluginRegistryModels.DEFAULT_MF_VERSION : mfVersion);
      if (PluginActorAccess.trimToNull(manifest.frontendRemoteVersion()) != null) {
        frontendRemote.put("version", manifest.frontendRemoteVersion().trim());
      }
      if (PluginActorAccess.trimToNull(manifest.frontendRemoteIntegrity()) != null) {
        frontendRemote.put("integrity", manifest.frontendRemoteIntegrity().trim());
      }
      runtime.set("frontendRemote", frontendRemote);
    }
    return runtime.isEmpty() ? null : runtime;
  }

  JsonNode parseTree(final String json, final String errorCode, final String messageKey) {
    try {
      return objectMapper.readTree(json);
    } catch (JsonProcessingException ex) {
      throw new PluginRegistryException(
          400, errorCode, messageKey, "JSON 格式无效，请检查语法结构", ex);
    }
  }

  String validateOptionalJson(final String json, final String fieldLabel) {
    if (json == null || json.isBlank()) {
      return null;
    }
    String trimmed = json.trim();
    try {
      objectMapper.readTree(trimmed);
      return trimmed;
    } catch (JsonProcessingException ex) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_INVALID_JSON_PAYLOAD",
          "plugin.error.invalidJsonPayload",
          fieldLabel + " 必须是合法的 JSON 内容",
          ex);
    }
  }

  List<String> parseStringList(final String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      List<String> parsed = objectMapper.readValue(json, STRING_LIST_TYPE);
      return parsed == null ? List.of() : List.copyOf(parsed);
    } catch (JsonProcessingException ex) {
      return List.of();
    }
  }

  Map<String, Object> parseObjectMap(final String json) {
    if (json == null || json.isBlank()) {
      return Map.of();
    }
    try {
      Map<String, Object> parsed = objectMapper.readValue(json, OBJECT_MAP_TYPE);
      return parsed == null ? Map.of() : parsed;
    } catch (JsonProcessingException ex) {
      return Map.of();
    }
  }

  LocalizedText parseLocalizedText(final String json) {
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return objectMapper.readValue(json, LocalizedText.class);
    } catch (JsonProcessingException ex) {
      return null;
    }
  }

  PluginManifestSpec parseManifest(final String json) {
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return objectMapper.readValue(json, PluginManifestSpec.class);
    } catch (JsonProcessingException ex) {
      return null;
    }
  }
}
