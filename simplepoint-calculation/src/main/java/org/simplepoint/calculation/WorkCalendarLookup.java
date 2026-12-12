package org.simplepoint.calculation;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Read-only resolver supplying host-managed work calendars to pure formula evaluation. */
@FunctionalInterface
public interface WorkCalendarLookup {

  /** Fallback lookup that supports only the built-in {@link WorkCalendar#STANDARD} calendar. */
  WorkCalendarLookup DEFAULT = code -> null;

  /** Looks up an active work calendar by its stable code, or {@code null} when absent. */
  WorkCalendar find(String code);

  /**
   * Resolves an optional calendar code. Blank or omitted codes resolve to {@link
   * WorkCalendar#STANDARD}; unknown explicit codes fail loudly with {@code NOT_FOUND}.
   */
  default WorkCalendar resolve(String code) {
    if (code == null || code.isBlank()) {
      return WorkCalendar.STANDARD;
    }
    String normalized = code.trim();
    WorkCalendar found = find(normalized);
    if (found != null) {
      return found;
    }
    if (WorkCalendar.STANDARD.code().equalsIgnoreCase(normalized)) {
      return WorkCalendar.STANDARD;
    }
    throw new FormulaException("NOT_FOUND");
  }

  /** Creates an immutable case-insensitive lookup over the given calendar snapshots. */
  static WorkCalendarLookup of(Collection<WorkCalendar> calendars) {
    if (calendars == null || calendars.isEmpty()) {
      return DEFAULT;
    }
    Map<String, WorkCalendar> byCode = new LinkedHashMap<>();
    for (WorkCalendar calendar : calendars) {
      if (calendar != null) {
        byCode.put(calendar.code().toUpperCase(Locale.ROOT), calendar);
      }
    }
    Map<String, WorkCalendar> immutable = Collections.unmodifiableMap(byCode);
    return code ->
        code == null || code.isBlank()
            ? null
            : immutable.get(code.trim().toUpperCase(Locale.ROOT));
  }
}
