package org.simplepoint.plugin.app.form.component;

import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.plugin.app.form.api.ApplicationFormApiVersion;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormComponentDescriptor;
import org.simplepoint.plugin.app.form.api.model.FormComponentPropertyDescriptor;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.api.service.FormComponentContributor;

/**
 * Standard APP form component {@code field.schedule-rule@1} storing a structured schedule rule JSON
 * payload compatible with the unified scheduler center.
 */
public final class ScheduleRuleComponentContributor implements FormComponentContributor {

  public static final String SCHEDULE_RULE_TYPE = "field.schedule-rule";
  public static final String DEFAULT_MODES = "ONCE,CRON,INTERVAL";
  public static final String DEFAULT_TIME_ZONE = "Asia/Shanghai";
  private static final Set<String> VALID_MODES = Set.of("ONCE", "CRON", "INTERVAL");

  @Override
  public Collection<FormComponentDescriptor> descriptors() {
    return List.of(
        new FormComponentDescriptor(
            SCHEDULE_RULE_TYPE,
            ApplicationFormApiVersion.RENDERER_V1,
            false,
            true,
            Set.of(FormFieldType.JSON),
            Map.of(
                "allowedModes", optionalString("allowedModes", DEFAULT_MODES),
                "defaultTimeZone", optionalString("defaultTimeZone", DEFAULT_TIME_ZONE),
                "allowHolidayPolicy", optionalBoolean("allowHolidayPolicy", true)),
            Set.of(),
            Set.of()));
  }

  @Override
  public void validate(final FormComponentDefinition node) {
    if (!SCHEDULE_RULE_TYPE.equals(node.componentType())) {
      return;
    }
    Set<String> modes = allowedModes(node);
    if (modes.isEmpty()) {
      throw invalid("Schedule rule component requires at least one allowed mode");
    }
    String tz = defaultTimeZone(node);
    try {
      ZoneId.of(tz);
    } catch (RuntimeException error) {
      throw invalid("Invalid schedule rule defaultTimeZone: " + tz);
    }
    allowHolidayPolicy(node);
  }

  /** Returns the configured allowed schedule modes (subset of ONCE/CRON/INTERVAL). */
  public static Set<String> allowedModes(final FormComponentDefinition node) {
    String raw = stringValue(node, "allowedModes");
    if (raw == null || raw.isBlank()) {
      return VALID_MODES;
    }
    var result = new java.util.LinkedHashSet<String>();
    for (String part : Arrays.asList(raw.split(","))) {
      String token = part.trim().toUpperCase();
      if (token.isEmpty()) {
        continue;
      }
      if (!VALID_MODES.contains(token)) {
        throw invalid("Unsupported schedule mode in allowedModes: " + token);
      }
      result.add(token);
    }
    return Set.copyOf(result);
  }

  /** Returns the default IANA time zone configured for this schedule rule component. */
  public static String defaultTimeZone(final FormComponentDefinition node) {
    String raw = stringValue(node, "defaultTimeZone");
    return raw == null || raw.isBlank() ? DEFAULT_TIME_ZONE : raw.trim();
  }

  /** Returns whether users may bind WorkCalendar holiday deferral policies on this field. */
  public static boolean allowHolidayPolicy(final FormComponentDefinition node) {
    String raw = stringValue(node, "allowHolidayPolicy");
    if (raw == null || raw.isBlank()) {
      return true;
    }
    if ("true".equalsIgnoreCase(raw.trim())) {
      return true;
    }
    if ("false".equalsIgnoreCase(raw.trim())) {
      return false;
    }
    throw invalid("Invalid boolean value for allowHolidayPolicy");
  }

  private static String stringValue(final FormComponentDefinition node, final String key) {
    var prop = node.properties() == null ? null : node.properties().get(key);
    return prop == null || prop.kind() == FormValueKind.NULL ? null : prop.value();
  }

  private static FormComponentPropertyDescriptor optionalString(
      final String name, final String defaultValue) {
    return new FormComponentPropertyDescriptor(
        name, Set.of(FormValueKind.STRING), false, new FormValue(FormValueKind.STRING, defaultValue));
  }

  private static FormComponentPropertyDescriptor optionalBoolean(
      final String name, final boolean defaultValue) {
    return new FormComponentPropertyDescriptor(
        name,
        Set.of(FormValueKind.BOOLEAN),
        false,
        new FormValue(FormValueKind.BOOLEAN, Boolean.toString(defaultValue)));
  }

  private static ApplicationFormException invalid(final String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.DOCUMENT_INVALID, message);
  }
}
