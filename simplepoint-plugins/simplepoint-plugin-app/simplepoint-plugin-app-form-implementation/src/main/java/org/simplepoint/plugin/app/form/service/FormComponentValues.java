package org.simplepoint.plugin.app.form.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.component.IdentityComponentsContributor;
import org.simplepoint.plugin.app.form.component.InvoiceComponentContributor;
import org.simplepoint.plugin.app.form.component.LocationComponentContributor;
import org.simplepoint.plugin.app.form.component.PhoneComponentContributor;
import org.simplepoint.plugin.app.form.component.ScheduleRuleComponentContributor;
import org.simplepoint.plugin.app.form.component.StandardComponentsContributor;
import org.simplepoint.plugin.scheduler.api.model.HolidayPolicy;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;

/** Enforces declarative component domains on the server, including direct API writes. */
final class FormComponentValues {
  private static final ObjectMapper JSON = new ObjectMapper();

  private FormComponentValues() {}

  static void validateDefinition(ApplicationFormDocument document) {
    Map<String, FormFieldDefinition> fieldsById = new LinkedHashMap<>();
    document.fields().forEach(field -> fieldsById.put(field.fieldId(), field));
    Map<String, Object> domains = new java.util.HashMap<>();
    document.scenes().forEach(scene -> domain(scene.root(), domains, fieldsById));
    Map<String, Object> defaults = new java.util.HashMap<>();
    document.fields().stream()
        .filter(field -> field.defaultValue() != null)
        .forEach(
            field ->
                defaults.put(
                    field.fieldId(), FormRecordPayloadCompiler.value(field.defaultValue())));
    try {
      validate(document, defaults);
    } catch (ApplicationFormException error) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.DOCUMENT_INVALID, "Default value is outside component options");
    }
  }

  private static void domain(
      FormComponentDefinition node,
      Map<String, Object> domains,
      Map<String, FormFieldDefinition> fieldsById) {
    Object value =
        switch (node.componentType()) {
          case "field.rating" ->
              List.of(
                  node.componentType(), Integer.parseInt(node.properties().get("count").value()));
          case "field.transfer", "field.cascader" ->
              List.of(node.componentType(), StandardComponentsContributor.options(node));
          case IdentityComponentsContributor.USER_TYPE ->
              List.of(node.componentType(), IdentityComponentsContributor.userDirectory(node));
          case IdentityComponentsContributor.ROLE_TYPE -> {
            boolean multiple = IdentityComponentsContributor.roleMultiple(node);
            var field = node.fieldId() == null ? null : fieldsById.get(node.fieldId());
            if (field != null) {
              if (multiple && field.type() != FormFieldType.JSON) {
                throw new ApplicationFormException(
                    ApplicationFormErrorCode.DOCUMENT_INVALID,
                    "Multi-select role component requires a JSON field: " + node.fieldId());
              }
              if (!multiple && field.type() != FormFieldType.STRING) {
                throw new ApplicationFormException(
                    ApplicationFormErrorCode.DOCUMENT_INVALID,
                    "Single-select role component requires a STRING field: " + node.fieldId());
              }
            }
            yield List.of(
                node.componentType(),
                multiple,
                IdentityComponentsContributor.roleDirectory(node),
                IdentityComponentsContributor.roleExcludeAdmin(node),
                IdentityComponentsContributor.roleMaxCount(node));
          }
          case ScheduleRuleComponentContributor.SCHEDULE_RULE_TYPE -> {
            var field = node.fieldId() == null ? null : fieldsById.get(node.fieldId());
            if (field != null && field.type() != FormFieldType.JSON) {
              throw new ApplicationFormException(
                  ApplicationFormErrorCode.DOCUMENT_INVALID,
                  "Schedule rule component requires a JSON field: " + node.fieldId());
            }
            yield List.of(
                node.componentType(),
                ScheduleRuleComponentContributor.allowedModes(node),
                ScheduleRuleComponentContributor.defaultTimeZone(node),
                ScheduleRuleComponentContributor.allowHolidayPolicy(node));
          }
          case LocationComponentContributor.LOCATION_TYPE ->
              List.of(
                  node.componentType(),
                  LocationComponentContributor.allowManualAdjust(node),
                  LocationComponentContributor.maxAdjustRadiusMeters(node),
                  LocationComponentContributor.requireAccuracyMeters(node),
                  LocationComponentContributor.rejectMockLocation(node));
          case PhoneComponentContributor.PHONE_TYPE ->
              List.of(
                  node.componentType(),
                  PhoneComponentContributor.defaultRegion(node),
                  PhoneComponentContributor.allowedRegions(node),
                  PhoneComponentContributor.allowInternational(node),
                  PhoneComponentContributor.requireMobile(node));
          case InvoiceComponentContributor.INVOICE_TYPE ->
              List.of(
                  node.componentType(),
                  InvoiceComponentContributor.allowPartialSplit(node),
                  InvoiceComponentContributor.allowMultiple(node),
                  InvoiceComponentContributor.allowCrossUserShared(node),
                  InvoiceComponentContributor.budgetBasisOverride(node),
                  InvoiceComponentContributor.requireVerifiedOverride(node));
          default -> null;
        };
    if (value != null) {
      Object previous = domains.putIfAbsent(node.fieldId(), value);
      if (previous != null && !previous.equals(value)) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.DOCUMENT_INVALID,
            "Reused fields must share component options and limits");
      }
    }
    node.children().forEach(child -> domain(child, domains, fieldsById));
  }

  static void validate(ApplicationFormDocument document, Map<String, Object> values) {
    document.scenes().forEach(scene -> validate(scene.root(), values));
  }

  private static void validate(FormComponentDefinition node, Map<String, Object> values) {
    Object value = node.fieldId() == null ? null : values.get(node.fieldId());
    if (value != null && !"".equals(value)) {
      switch (node.componentType()) {
        case "field.rating" -> {
          try {
            int number = new BigDecimal(value.toString()).intValueExact();
            int max = Integer.parseInt(node.properties().get("count").value());
            if (number < 0 || number > max) {
              fail(node);
            }
          } catch (NumberFormatException | ArithmeticException error) {
            fail(node);
          }
        }
        case "field.transfer", "field.cascader" -> selection(node, value);
        case IdentityComponentsContributor.ROLE_TYPE -> validateRoleShape(node, value);
        case ScheduleRuleComponentContributor.SCHEDULE_RULE_TYPE ->
            validateScheduleRuleValue(node, value);
        case LocationComponentContributor.LOCATION_TYPE -> validateLocationValue(node, value);
        case PhoneComponentContributor.PHONE_TYPE -> validatePhoneValue(node, value);
        case InvoiceComponentContributor.INVOICE_TYPE -> validateInvoiceValue(node, value);
        default -> {}
      }
    }
    node.children().forEach(child -> validate(child, values));
  }

  private static void validateLocationValue(FormComponentDefinition node, Object value) {
    try {
      JsonNode tree = value instanceof String text ? JSON.readTree(text) : JSON.valueToTree(value);
      LocationComponentContributor.validatePayload(tree, node);
    } catch (Exception error) {
      fail(node);
    }
  }

  private static void validateInvoiceValue(FormComponentDefinition node, Object value) {
    try {
      JsonNode tree = value instanceof String text ? JSON.readTree(text) : JSON.valueToTree(value);
      InvoiceComponentContributor.validatePayload(tree, node);
    } catch (Exception error) {
      fail(node);
    }
  }

  private static void validatePhoneValue(FormComponentDefinition node, Object value) {
    if (!(value instanceof String text)) {
      fail(node);
      return;
    }
    try {
      PhoneComponentContributor.validateValue(text, node);
    } catch (ApplicationFormException error) {
      fail(node);
    }
  }

  private static void validateRoleShape(FormComponentDefinition node, Object value) {
    boolean multiple = IdentityComponentsContributor.roleMultiple(node);
    int maxCount = IdentityComponentsContributor.roleMaxCount(node);
    int maxIdLength =
        IdentityComponentsContributor.DIR_ROLE_IDS.equals(
                IdentityComponentsContributor.roleDirectory(node))
            ? 64
            : 100;
    if (!multiple) {
      if (!(value instanceof String text)
          || text.isBlank()
          || !text.equals(text.strip())
          || text.length() > maxIdLength) {
        fail(node);
      }
      return;
    }
    List<String> parsed = parseRoleValuesStrict(value, maxCount, maxIdLength);
    if (parsed == null) {
      fail(node);
    }
  }

  private static void validateScheduleRuleValue(FormComponentDefinition node, Object value) {
    ScheduleRuleSpec spec = parseScheduleRule(value);
    if (spec == null) {
      fail(node);
      return;
    }
    var allowed = ScheduleRuleComponentContributor.allowedModes(node);
    if (!allowed.contains(spec.mode().name())) {
      fail(node);
    }
    if (!ScheduleRuleComponentContributor.allowHolidayPolicy(node)
        && (spec.calendarCode() != null || spec.holidayPolicy() != HolidayPolicy.RUN)) {
      fail(node);
    }
    if (spec.mode() == ScheduleMode.INTERVAL
        && (spec.intervalSeconds() == null || spec.intervalSeconds() < 60)) {
      fail(node);
    }
  }

  /** Parses and validates a structured {@code field.schedule-rule} JSON object or string value. */
  static ScheduleRuleSpec parseScheduleRule(Object value) {
    if (value == null) {
      return null;
    }
    JsonNode tree;
    try {
      if (value instanceof String text) {
        if (text.isBlank() || text.length() > 4096) {
          return null;
        }
        tree = JSON.readTree(text);
      } else if (value instanceof Map<?, ?>) {
        tree = JSON.valueToTree(value);
      } else {
        return null;
      }
    } catch (Exception error) {
      return null;
    }
    if (tree == null || !tree.isObject()) {
      return null;
    }
    try {
      String modeRaw = textOrNull(tree.get("mode"));
      if (modeRaw == null) {
        return null;
      }
      ScheduleMode mode = ScheduleMode.valueOf(modeRaw.toUpperCase());
      Instant fireAt = parseInstantOrNull(textOrNull(tree.get("fireAt")));
      String cron = textOrNull(tree.get("cronExpression"));
      Integer intervalSeconds =
          tree.hasNonNull("intervalSeconds") && tree.get("intervalSeconds").isNumber()
              ? tree.get("intervalSeconds").asInt()
              : null;
      String timeZone = textOrNull(tree.get("timeZone"));
      if (timeZone == null) {
        timeZone = ScheduleRuleComponentContributor.DEFAULT_TIME_ZONE;
      }
      ZoneId.of(timeZone);
      String calendarCode = textOrNull(tree.get("calendarCode"));
      String holidayRaw = textOrNull(tree.get("holidayPolicy"));
      HolidayPolicy holidayPolicy =
          holidayRaw == null ? HolidayPolicy.RUN : HolidayPolicy.valueOf(holidayRaw.toUpperCase());
      Instant startAt = parseInstantOrNull(textOrNull(tree.get("startAt")));
      Instant endAt = parseInstantOrNull(textOrNull(tree.get("endAt")));
      return new ScheduleRuleSpec(
          mode, fireAt, cron, intervalSeconds, timeZone, calendarCode, holidayPolicy, startAt,
          endAt);
    } catch (RuntimeException error) {
      return null;
    }
  }

  private static String textOrNull(JsonNode node) {
    if (node == null || node.isNull() || !node.isTextual()) {
      return null;
    }
    String text = node.asText().trim();
    return text.isEmpty() ? null : text;
  }

  private static Instant parseInstantOrNull(String text) {
    if (text == null || text.isBlank()) {
      return null;
    }
    return Instant.parse(text);
  }

  /** Extracts distinct non-blank role identifiers from a single-select or JSON-array field value. */
  static List<String> extractRoleValues(Object value, boolean multiple) {
    if (value == null) {
      return List.of();
    }
    if (!multiple) {
      if (value instanceof String text) {
        String trimmed = text.trim();
        if (!trimmed.isEmpty() && !"***".equals(trimmed) && trimmed.length() <= 100) {
          return List.of(trimmed);
        }
      }
      return List.of();
    }
    if (value instanceof List<?> list) {
      var unique = new LinkedHashSet<String>();
      for (Object item : list) {
        if (item instanceof String text) {
          String trimmed = text.trim();
          if (!trimmed.isEmpty() && !"***".equals(trimmed) && trimmed.length() <= 100) {
            unique.add(trimmed);
          }
        }
      }
      return List.copyOf(unique);
    }
    if (value instanceof String raw) {
      String trimmed = raw.trim();
      if (trimmed.isEmpty() || "***".equals(trimmed)) {
        return List.of();
      }
      if (trimmed.startsWith("[")) {
        try {
          JsonNode array = JSON.readTree(trimmed);
          if (!array.isArray()) {
            return List.of();
          }
          var unique = new LinkedHashSet<String>();
          for (JsonNode item : array) {
            if (item.isTextual()) {
              String id = item.asText().trim();
              if (!id.isEmpty() && !"***".equals(id) && id.length() <= 100) {
                unique.add(id);
              }
            }
          }
          return List.copyOf(unique);
        } catch (java.io.IOException ignored) {
          return List.of();
        }
      }
      if (trimmed.length() <= 100) {
        return List.of(trimmed);
      }
    }
    return List.of();
  }

  private static List<String> parseRoleValuesStrict(Object value, int maxCount, int maxIdLength) {
    if (!(value instanceof String raw)) {
      return null;
    }
    try {
      JsonNode selected = JSON.readTree(raw);
      if (!selected.isArray() || selected.size() > maxCount) {
        return null;
      }
      var seen = new LinkedHashSet<String>();
      var result = new ArrayList<String>(selected.size());
      for (JsonNode item : selected) {
        if (!item.isTextual()) {
          return null;
        }
        String text = item.asText();
        if (text.isBlank()
            || !text.equals(text.strip())
            || text.length() > maxIdLength
            || !seen.add(text)) {
          return null;
        }
        result.add(text);
      }
      return result;
    } catch (java.io.IOException error) {
      return null;
    }
  }

  private static void selection(FormComponentDefinition node, Object value) {
    try {
      if (!(value instanceof String)) {
        fail(node);
      }
      JsonNode selected = JSON.readTree(value.toString());
      if (!selected.isArray() || selected.size() > 200) {
        fail(node);
      }
      JsonNode options = StandardComponentsContributor.options(node);
      var seen = new HashSet<String>();
      for (JsonNode key : selected) {
        if (!key.isTextual()) {
          fail(node);
        }
        JsonNode match = null;
        for (JsonNode candidate : options) {
          if (candidate.path("value").asText().equals(key.asText())) {
            match = candidate;
            break;
          }
        }
        if (match == null) {
          fail(node);
        }
        if (node.componentType().equals("field.cascader")) {
          options = match.path("children");
        } else if (!seen.add(key.asText())) {
          fail(node);
        }
      }
      if (node.componentType().equals("field.cascader")
          && !selected.isEmpty()
          && !options.isEmpty()
          && !options.isMissingNode()) {
        fail(node);
      }
    } catch (java.io.IOException error) {
      fail(node);
    }
  }

  private static void fail(FormComponentDefinition node) {
    throw new ApplicationFormException(
        ApplicationFormErrorCode.RECORD_INVALID,
        "Field value is outside component options: " + node.fieldId());
  }
}
