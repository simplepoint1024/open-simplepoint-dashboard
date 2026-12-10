package org.simplepoint.plugin.app.form.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Invocation;

final class FormExternalInvocationInput {
  private FormExternalInvocationInput() {}

  static Map<String, Object> map(Invocation invocation, JsonNode input, FormSubmissionCodec codec) {
    var result = new LinkedHashMap<String, Object>();
    input
        .properties()
        .forEach(
            entry -> {
              String name = entry.getKey();
              var detail = invocation.details().get(name);
              if (detail != null) {
                var value = entry.getValue();
                if (!value.isArray() || value.size() > 40) {
                  throw invalid();
                }
                var rows = new ArrayList<Map<String, Object>>();
                for (var row : value) {
                  rows.add(Map.of("values", mapped(detail.fields(), row, codec)));
                }
                result.put(detail.detailId(), List.copyOf(rows));
              } else {
                put(result, invocation.fields(), name, entry.getValue(), codec);
              }
            });
    return result;
  }

  static void requireScope(
      org.simplepoint.plugin.app.form.api.model.FormCondition condition,
      PublishedApplicationFormResolver.PublishedApplicationForm form,
      Map<String, Object> values,
      Map<String, String> policy) {
    if (!FormExecutionRules.matches(condition, form, values, policy)) {
      throw FormEventSubscriptionStore.denied();
    }
  }

  private static Map<String, Object> mapped(
      Map<String, String> aliases, JsonNode row, FormSubmissionCodec codec) {
    if (!row.isObject()) {
      throw invalid();
    }
    var result = new LinkedHashMap<String, Object>();
    row.properties()
        .forEach(entry -> put(result, aliases, entry.getKey(), entry.getValue(), codec));
    return result;
  }

  private static void put(
      Map<String, Object> result,
      Map<String, String> aliases,
      String name,
      JsonNode value,
      FormSubmissionCodec codec) {
    var id = aliases.get(name);
    if (id == null || !value.isValueNode()) {
      throw invalid();
    }
    result.put(id, codec.read(value.toString(), Object.class));
  }

  private static IllegalArgumentException invalid() {
    return new IllegalArgumentException("Input is outside the external form mapping");
  }
}
