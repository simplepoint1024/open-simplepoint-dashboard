package org.simplepoint.plugin.rbac.tenant.service.impl;

import java.time.DayOfWeek;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarEntity;
import org.simplepoint.plugin.rbac.tenant.api.error.WorkCalendarException;
import org.simplepoint.plugin.rbac.tenant.api.error.WorkCalendarException.Code;

/** Scope resolution and normalization helpers shared by work-calendar services. */
final class WorkCalendarRules {

  static final String DAY_TYPE_HOLIDAY = "HOLIDAY";
  static final String DAY_TYPE_WORKDAY = "WORKDAY";
  static final String DEFAULT_WEEKEND_DAYS = "SATURDAY,SUNDAY";
  static final int MAX_IMPORT_BATCH = 500;

  private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Za-z0-9_.-]{1,64}$");

  private WorkCalendarRules() {}

  record Scope(boolean platform, String tenantId, boolean platformAdmin) {}

  static Scope resolveScope() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null) {
      throw new WorkCalendarException(Code.ACCESS_DENIED);
    }
    boolean platformAdmin = AuthorizationScopeGuards.isPlatformAdministrator(context);
    if (context.getScopeType() == AuthorizationScopeType.PLATFORM) {
      return new Scope(true, null, platformAdmin);
    }
    String rawTenantId = context.getAttribute("X-Tenant-Id");
    String tenantId = trimToNull(rawTenantId);
    if (tenantId == null) {
      if (platformAdmin) {
        return new Scope(true, null, true);
      }
      throw new WorkCalendarException(Code.ACCESS_DENIED);
    }
    return new Scope(false, tenantId, platformAdmin);
  }

  static void requireVisible(WorkCalendarEntity calendar, Scope scope) {
    if (calendar == null || calendar.getDeletedAt() != null) {
      throw new WorkCalendarException(Code.NOT_FOUND);
    }
    if (scope.platform()) {
      if (calendar.getTenantId() != null) {
        throw new WorkCalendarException(Code.ACCESS_DENIED);
      }
      return;
    }
    if (calendar.getTenantId() != null && !Objects.equals(calendar.getTenantId(), scope.tenantId())) {
      throw new WorkCalendarException(Code.ACCESS_DENIED);
    }
  }

  static void requireWritable(WorkCalendarEntity calendar, Scope scope) {
    requireVisible(calendar, scope);
    if (scope.platform()) {
      if (!scope.platformAdmin()) {
        throw new WorkCalendarException(Code.ACCESS_DENIED);
      }
      return;
    }
    if (calendar.getTenantId() == null) {
      throw new WorkCalendarException(Code.PLATFORM_TEMPLATE_READONLY);
    }
    if (!Objects.equals(calendar.getTenantId(), scope.tenantId())) {
      throw new WorkCalendarException(Code.ACCESS_DENIED);
    }
  }

  static String normalizeCode(String code) {
    String trimmed = trimToNull(code);
    if (trimmed == null) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    String normalized = trimmed.toUpperCase(Locale.ROOT);
    if (!CODE_PATTERN.matcher(normalized).matches()) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    return normalized;
  }

  static String normalizeWeekendDays(String raw) {
    if (raw == null) {
      return DEFAULT_WEEKEND_DAYS;
    }
    String trimmed = raw.trim();
    if (trimmed.isEmpty() || "NONE".equalsIgnoreCase(trimmed)) {
      return "";
    }
    EnumSet<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
    for (String part : trimmed.split("[,;\\s]+")) {
      if (part.isEmpty()) {
        continue;
      }
      try {
        days.add(DayOfWeek.valueOf(part.trim().toUpperCase(Locale.ROOT)));
      } catch (IllegalArgumentException ex) {
        throw new WorkCalendarException(Code.INVALID_REQUEST);
      }
    }
    if (days.size() >= DayOfWeek.values().length) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    return days.stream().map(DayOfWeek::name).collect(Collectors.joining(","));
  }

  static Set<String> parseWeekendDaySet(String raw) {
    if (raw == null || raw.isBlank()) {
      return Set.of();
    }
    EnumSet<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
    for (String part : raw.split("[,;\\s]+")) {
      if (!part.isBlank()) {
        days.add(DayOfWeek.valueOf(part.trim().toUpperCase(Locale.ROOT)));
      }
    }
    return days.stream().map(DayOfWeek::name).collect(Collectors.toUnmodifiableSet());
  }

  static String normalizeDayType(String dayType) {
    String trimmed = trimToNull(dayType);
    if (trimmed == null) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    String normalized = trimmed.toUpperCase(Locale.ROOT);
    if (!DAY_TYPE_HOLIDAY.equals(normalized) && !DAY_TYPE_WORKDAY.equals(normalized)) {
      throw new WorkCalendarException(Code.INVALID_REQUEST);
    }
    return normalized;
  }

  static String trimToNull(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }
}
