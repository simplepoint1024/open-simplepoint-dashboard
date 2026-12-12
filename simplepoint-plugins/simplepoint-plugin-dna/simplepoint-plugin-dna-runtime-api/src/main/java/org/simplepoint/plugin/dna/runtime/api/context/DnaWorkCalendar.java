package org.simplepoint.plugin.dna.runtime.api.context;

import java.util.List;
import java.util.Set;

/** Bounded immutable work-calendar snapshot propagated from a trusted domain service to DNA. */
public record DnaWorkCalendar(
    String code, Set<String> weekendDays, List<String> holidays, List<String> workdays) {

  /** Maximum number of active calendars carried on one DNA invocation context. */
  public static final int MAX_CALENDARS = 32;

  /** Maximum holiday or make-up workday override entries per calendar snapshot. */
  public static final int MAX_DATES = 5_000;

  /** Validates bounds and defensively copies collections. */
  public DnaWorkCalendar {
    if (code == null || code.isBlank() || code.length() > 64) {
      throw new IllegalArgumentException("Work calendar code is invalid");
    }
    code = code.trim();
    weekendDays = weekendDays == null ? Set.of("SATURDAY", "SUNDAY") : Set.copyOf(weekendDays);
    if (weekendDays.size() >= 7) {
      throw new IllegalArgumentException("Work calendar weekendDays must leave at least 1 workday");
    }
    holidays = holidays == null ? List.of() : List.copyOf(holidays);
    workdays = workdays == null ? List.of() : List.copyOf(workdays);
    if (holidays.size() > MAX_DATES || workdays.size() > MAX_DATES) {
      throw new IllegalArgumentException("Work calendar date snapshot budget exceeded");
    }
  }
}
