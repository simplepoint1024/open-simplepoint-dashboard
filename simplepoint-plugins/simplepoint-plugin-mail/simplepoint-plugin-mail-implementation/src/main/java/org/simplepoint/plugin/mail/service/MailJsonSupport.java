package org.simplepoint.plugin.mail.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.mail.api.MailException;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAttachmentSpec;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateVariableSpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** JSON serialization helpers for mail entity text columns. */
@Component
class MailJsonSupport {

  private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

  private static final TypeReference<Map<String, String>> STRING_MAP_TYPE =
      new TypeReference<>() {};

  private static final TypeReference<List<MailTemplateVariableSpec>> VARIABLE_LIST_TYPE =
      new TypeReference<>() {};

  private static final TypeReference<List<MailAttachmentSpec>> ATTACHMENT_LIST_TYPE =
      new TypeReference<>() {};

  private final ObjectMapper objectMapper;

  @Autowired
  MailJsonSupport() {
    this(JsonMapper.builder().findAndAddModules().build());
  }

  MailJsonSupport(final ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  String toJson(final Object value) {
    if (value == null) {
      return null;
    }
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException ex) {
      throw new MailException(
          500,
          "MAIL_JSON_SERIALIZE_FAILED",
          "mail.error.jsonSerializeFailed",
          "邮件数据序列化失败",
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

  Map<String, String> parseStringMap(final String json) {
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

  List<MailTemplateVariableSpec> parseVariableSpecs(final String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      List<MailTemplateVariableSpec> parsed = objectMapper.readValue(json, VARIABLE_LIST_TYPE);
      return parsed == null ? List.of() : List.copyOf(parsed);
    } catch (JsonProcessingException ex) {
      return List.of();
    }
  }

  List<MailAttachmentSpec> parseAttachments(final String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      List<MailAttachmentSpec> parsed = objectMapper.readValue(json, ATTACHMENT_LIST_TYPE);
      return parsed == null ? List.of() : List.copyOf(parsed);
    } catch (JsonProcessingException ex) {
      return List.of();
    }
  }
}
