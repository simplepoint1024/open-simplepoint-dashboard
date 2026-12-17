package org.simplepoint.plugin.invoice.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** JSON serialization and safe parsing helpers for invoice entity text columns. */
@Component
public class InvoiceJsonSupport {

  private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};
  private static final TypeReference<Map<String, String>> STRING_MAP_TYPE =
      new TypeReference<>() {};
  private static final TypeReference<Map<String, Object>> OBJECT_MAP_TYPE =
      new TypeReference<>() {};

  private final ObjectMapper objectMapper;

  /** Creates a JSON support helper with a default Jackson {@link JsonMapper}. */
  @Autowired
  public InvoiceJsonSupport() {
    this(JsonMapper.builder().findAndAddModules().build());
  }

  /**
   * Creates a JSON support helper backed by the supplied object mapper.
   *
   * @param objectMapper Jackson object mapper
   */
  public InvoiceJsonSupport(final ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  /** Serializes a value to JSON string, returning {@code null} when input is null. */
  public String toJson(final Object value) {
    if (value == null) {
      return null;
    }
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new InvoiceException(InvoiceErrorCode.INVOICE_JSON_ERROR, "发票数据 JSON 序列化失败", ex);
    }
  }

  /** Parses a JSON string list, returning an empty list on blank or invalid JSON. */
  public List<String> parseStringList(final String json) {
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

  /** Parses a JSON string map, returning an empty map on blank or invalid JSON. */
  public Map<String, String> parseStringMap(final String json) {
    if (json == null || json.isBlank()) {
      return Map.of();
    }
    try {
      Map<String, String> parsed = objectMapper.readValue(json, STRING_MAP_TYPE);
      return parsed == null ? Map.of() : Map.copyOf(parsed);
    } catch (JsonProcessingException ex) {
      return Map.of();
    }
  }

  /** Parses an arbitrary JSON object map, returning an empty map on blank or invalid JSON. */
  public Map<String, Object> parseObjectMap(final String json) {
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

  /** Exposes the underlying configured {@link ObjectMapper} for webhook response parsing. */
  public ObjectMapper objectMapper() {
    return objectMapper;
  }
}
