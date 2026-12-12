package org.simplepoint.plugin.dna.runtime.service.record;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.simplepoint.calculation.WorkCalendar;
import org.simplepoint.calculation.WorkCalendarLookup;
import org.simplepoint.plugin.dna.runtime.api.context.DnaWorkCalendar;

/** Request-scoped work-calendar lookup bound only during a synchronous trusted DNA invocation. */
public final class RuntimeWorkCalendarContext {

  private static final ThreadLocal<WorkCalendarLookup> CURRENT = new ThreadLocal<>();

  private RuntimeWorkCalendarContext() {}

  /** Returns the currently bound lookup, or {@link WorkCalendarLookup#DEFAULT} if none is set. */
  public static WorkCalendarLookup current() {
    WorkCalendarLookup lookup = CURRENT.get();
    return lookup == null ? WorkCalendarLookup.DEFAULT : lookup;
  }

  /** Returns the raw thread-local value so callers can restore nested scopes cleanly. */
  public static WorkCalendarLookup raw() {
    return CURRENT.get();
  }

  /** Binds or clears the active lookup for the current thread. */
  public static void set(WorkCalendarLookup lookup) {
    if (lookup == null) {
      CURRENT.remove();
    } else {
      CURRENT.set(lookup);
    }
  }

  /** Converts bounded transportable calendar snapshots into a pure {@link WorkCalendarLookup}. */
  public static WorkCalendarLookup fromSnapshots(List<DnaWorkCalendar> snapshots) {
    if (snapshots == null || snapshots.isEmpty()) {
      return WorkCalendarLookup.DEFAULT;
    }
    Map<String, WorkCalendar> byCode = new LinkedHashMap<>();
    for (DnaWorkCalendar snapshot : snapshots) {
      if (snapshot == null || snapshot.code() == null || snapshot.code().isBlank()) {
        continue;
      }
      EnumSet<DayOfWeek> weekends = EnumSet.noneOf(DayOfWeek.class);
      for (String dayName : snapshot.weekendDays()) {
        if (dayName != null && !dayName.isBlank()) {
          weekends.add(DayOfWeek.valueOf(dayName.trim().toUpperCase(Locale.ROOT)));
        }
      }
      Set<LocalDate> holidays = new LinkedHashSet<>();
      for (String iso : snapshot.holidays()) {
        if (iso != null && !iso.isBlank()) {
          holidays.add(LocalDate.parse(iso.trim()));
        }
      }
      Set<LocalDate> workdays = new LinkedHashSet<>();
      for (String iso : snapshot.workdays()) {
        if (iso != null && !iso.isBlank()) {
          workdays.add(LocalDate.parse(iso.trim()));
        }
      }
      String key = snapshot.code().trim().toUpperCase(Locale.ROOT);
      byCode.put(key, new WorkCalendar(key, weekends, holidays, workdays));
    }
    if (byCode.isEmpty()) {
      return WorkCalendarLookup.DEFAULT;
    }
    return WorkCalendarLookup.of(byCode.values());
  }
}
