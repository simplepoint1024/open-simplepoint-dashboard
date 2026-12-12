package org.simplepoint.plugin.rbac.tenant.api.vo;

import java.util.List;
import java.util.Set;

/** Bounded, transportable immutable snapshot of an active work calendar for pure formula engines. */
public record WorkCalendarSnapshot(
    String code,
    String name,
    Set<String> weekendDays,
    List<String> holidays,
    List<String> workdays) {

  /** Maximum number of active calendars returned for one tenant. */
  public static final int MAX_CALENDARS = 32;

  /** Maximum holiday or workday override dates carried in one calendar snapshot. */
  public static final int MAX_DATES = 5_000;

  /** Validates and defensively copies snapshot fields. */
  public WorkCalendarSnapshot {
    if (code == null || code.isBlank() || code.length() > 64) {
      throw new IllegalArgumentException("Work calendar code is invalid");
    }
    code = code.trim();
    name = name == null ? code : name.trim();
    weekendDays = weekendDays == null ? Set.of("SATURDAY", "SUNDAY") : Set.copyOf(weekendDays);
    holidays = holidays == null ? List.of() : List.copyOf(holidays);
    workdays = workdays == null ? List.of() : List.copyOf(workdays);
    if (holidays.size() > MAX_DATES || workdays.size() > MAX_DATES) {
      throw new IllegalArgumentException("Work calendar date snapshot budget exceeded");
    }
  }
}
