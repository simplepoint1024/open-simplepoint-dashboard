package org.simplepoint.plugin.app.form.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormDynamicDefault;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;

/** Resolves declarative dynamic defaults from the authenticated request context on the server. */
final class FormDynamicDefaults {
  private static final String ORGANIZATION_ATTRIBUTE = "X-Org-Dept-Id";
  private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Shanghai");

  private FormDynamicDefaults() {}

  /** Resolves one field's dynamic default for runtime projection, falling back to static default. */
  static FormValue runtimeDefault(final FormFieldDefinition field) {
    if (field == null) {
      return null;
    }
    if (field.dynamicDefault() == null) {
      return field.defaultValue();
    }
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    String userId = context == null ? null : trimToNull(context.getUserId());
    String deptId = context == null ? null : trimToNull(context.getAttribute(ORGANIZATION_ATTRIBUTE));
    return resolve(field.dynamicDefault(), userId, deptId, DEFAULT_ZONE, Clock.systemUTC());
  }

  /** Outcome of server-side create auto-fill, separating trusted server-filled fields from client input. */
  record FillResult(Map<String, Object> values, Set<String> serverFilled) {
    FillResult {
      serverFilled = serverFilled == null ? Set.of() : Set.copyOf(serverFilled);
    }
  }

  /**
   * Populates omitted or blank create inputs for fields declaring a dynamic contextual default.
   *
   * <p>Writable fields keep explicit client values; read-only fields ({@code !allowsWrite(null)})
   * are authoritatively populated by the server only when omitted or blank so spoofed client writes
   * are still rejected by {@link FormRecordPayloadCompiler}.
   */
  static FillResult fillForCreate(
      final ApplicationFormDocument document,
      final Map<String, Object> requested,
      final String userId,
      final String deptId) {
    return fillForCreate(document, requested, userId, deptId, DEFAULT_ZONE, Clock.systemUTC(), false);
  }

  static FillResult fillForCreate(
      final ApplicationFormDocument document,
      final Map<String, Object> requested,
      final String userId,
      final String deptId,
      final boolean trustedAcceptedSnapshot) {
    return fillForCreate(
        document,
        requested,
        userId,
        deptId,
        DEFAULT_ZONE,
        Clock.systemUTC(),
        trustedAcceptedSnapshot);
  }

  static FillResult fillForCreate(
      final ApplicationFormDocument document,
      final Map<String, Object> requested,
      final String userId,
      final String deptId,
      final ZoneId zone,
      final Clock clock) {
    return fillForCreate(document, requested, userId, deptId, zone, clock, false);
  }

  static FillResult fillForCreate(
      final ApplicationFormDocument document,
      final Map<String, Object> requested,
      final String userId,
      final String deptId,
      final ZoneId zone,
      final Clock clock,
      final boolean trustedAcceptedSnapshot) {
    if (document == null || document.fields().stream().noneMatch(f -> f.dynamicDefault() != null)) {
      return new FillResult(requested, Set.of());
    }
    Map<String, Object> result =
        requested == null ? new LinkedHashMap<>() : new LinkedHashMap<>(requested);
    Set<String> serverFilled = new LinkedHashSet<>();
    for (FormFieldDefinition field : document.fields()) {
      if (field.dynamicDefault() == null || field.storageMode() != FormStorageMode.STORED) {
        continue;
      }
      boolean writable = field.allowsWrite(null);
      Object current = result.get(field.fieldId());
      boolean hasExplicitValue =
          current != null && (!(current instanceof String text) || !text.isBlank());
      if (hasExplicitValue) {
        if (!writable && trustedAcceptedSnapshot) {
          serverFilled.add(field.fieldId());
        }
        continue;
      }
      FormValue resolved =
          resolve(field.dynamicDefault(), trimToNull(userId), trimToNull(deptId), zone, clock);
      if (resolved != null && resolved.value() != null) {
        result.put(field.fieldId(), resolved.value());
        if (!writable) {
          serverFilled.add(field.fieldId());
        }
      } else if (!writable && result.containsKey(field.fieldId())) {
        // Remove explicit blank/null placeholder on a read-only dynamic field so validation checks
        // requiredness rather than failing on an empty client write.
        result.remove(field.fieldId());
      }
    }
    return new FillResult(result, serverFilled);
  }

  /**
   * Populates omitted or blank create inputs for fields declaring a dynamic contextual default.
   * Explicit client-supplied values take precedence when the field is writable on creation.
   */
  static Map<String, Object> fillMissingForCreate(
      final ApplicationFormDocument document,
      final Map<String, Object> requested,
      final String userId,
      final String deptId) {
    return fillForCreate(document, requested, userId, deptId, DEFAULT_ZONE, Clock.systemUTC(), false)
        .values();
  }

  static Map<String, Object> fillMissingForCreate(
      final ApplicationFormDocument document,
      final Map<String, Object> requested,
      final String userId,
      final String deptId,
      final ZoneId zone,
      final Clock clock) {
    return fillForCreate(document, requested, userId, deptId, zone, clock, false).values();
  }

  static FormValue resolve(
      final FormDynamicDefault mode,
      final String userId,
      final String deptId,
      final ZoneId zone,
      final Clock clock) {
    if (mode == null) {
      return null;
    }
    ZoneId effectiveZone = zone == null ? DEFAULT_ZONE : zone;
    Clock effectiveClock = clock == null ? Clock.systemUTC() : clock;
    return switch (mode) {
      case CURRENT_USER ->
          userId == null ? null : new FormValue(FormValueKind.STRING, userId);
      case CURRENT_DEPT ->
          deptId == null ? null : new FormValue(FormValueKind.STRING, deptId);
      case TODAY ->
          new FormValue(FormValueKind.DATE, LocalDate.now(effectiveClock.withZone(effectiveZone)).toString());
      case NOW ->
          new FormValue(FormValueKind.DATETIME, Instant.now(effectiveClock).toString());
    };
  }

  private static String trimToNull(final String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }
}
