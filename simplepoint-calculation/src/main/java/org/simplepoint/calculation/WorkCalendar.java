package org.simplepoint.calculation;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable, deterministic work-calendar definition used by pure formula evaluation without I/O.
 */
public record WorkCalendar(
    String code,
    Set<DayOfWeek> weekendDays,
    Set<LocalDate> holidays,
    Set<LocalDate> workdays) {

  /** Standard Monday-to-Friday work calendar with Saturday and Sunday weekends. */
  public static final WorkCalendar STANDARD =
      new WorkCalendar(
          "STANDARD", EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), Set.of(), Set.of());

  /** Maximum calendar day span accepted by workday range calculations. */
  public static final int MAX_SPAN_DAYS = 36_600;

  /** Maximum explicit holiday or make-up workday entries permitted in one calendar snapshot. */
  public static final int MAX_OVERRIDE_DATES = 5_000;

  /** Validates bounds and defensively copies calendar day sets. */
  public WorkCalendar {
    if (code == null || code.isBlank() || code.trim().length() > 64) {
      throw new IllegalArgumentException("Work calendar code is invalid");
    }
    code = code.trim();
    EnumSet<DayOfWeek> weekends = EnumSet.noneOf(DayOfWeek.class);
    if (weekendDays != null) {
      for (DayOfWeek day : weekendDays) {
        weekends.add(Objects.requireNonNull(day, "weekendDay"));
      }
    }
    if (weekends.size() >= DayOfWeek.values().length) {
      throw new IllegalArgumentException("Work calendar must allow at least one working day");
    }
    weekendDays = Collections.unmodifiableSet(weekends);
    holidays = copyDates(holidays, "holidays");
    workdays = copyDates(workdays, "workdays");
  }

  private static Set<LocalDate> copyDates(Set<LocalDate> dates, String name) {
    if (dates == null || dates.isEmpty()) {
      return Set.of();
    }
    if (dates.size() > MAX_OVERRIDE_DATES) {
      throw new IllegalArgumentException("Work calendar " + name + " exceeds maximum budget");
    }
    for (LocalDate date : dates) {
      Objects.requireNonNull(date, name + " element");
    }
    return Set.copyOf(dates);
  }

  /**
   * Returns whether {@code date} is a working day. Explicit make-up workdays override weekends and
   * holidays; explicit holidays override regular weekdays.
   */
  public boolean isWorkday(LocalDate date) {
    Objects.requireNonNull(date, "date");
    if (workdays.contains(date)) {
      return true;
    }
    if (holidays.contains(date)) {
      return false;
    }
    return !weekendDays.contains(date.getDayOfWeek());
  }

  /**
   * Counts inclusive working days between {@code start} and {@code end}. Returns a negative count
   * when {@code end} precedes {@code start}, matching spreadsheet {@code NETWORKDAYS} semantics.
   */
  public long networkdays(LocalDate start, LocalDate end) {
    Objects.requireNonNull(start, "start");
    Objects.requireNonNull(end, "end");
    long span = Math.abs(ChronoUnit.DAYS.between(start, end));
    if (span > MAX_SPAN_DAYS) {
      throw new FormulaException("NUMBER_RANGE");
    }
    boolean reversed = end.isBefore(start);
    LocalDate from = reversed ? end : start;
    LocalDate to = reversed ? start : end;
    long count = 0;
    for (LocalDate cursor = from; !cursor.isAfter(to); cursor = cursor.plusDays(1)) {
      if (isWorkday(cursor)) {
        count++;
      }
    }
    return reversed ? -count : count;
  }

  /** Moves {@code start} forward or backward by {@code offsetDays} working days. */
  public LocalDate workday(LocalDate start, int offsetDays) {
    Objects.requireNonNull(start, "start");
    if (Math.abs((long) offsetDays) > MAX_SPAN_DAYS) {
      throw new FormulaException("NUMBER_RANGE");
    }
    if (offsetDays == 0) {
      return start;
    }
    int step = offsetDays > 0 ? 1 : -1;
    int remaining = Math.abs(offsetDays);
    LocalDate cursor = start;
    while (remaining > 0) {
      cursor = cursor.plusDays(step);
      if (cursor.getYear() < 1 || cursor.getYear() > 9999) {
        throw new FormulaException("DATE");
      }
      if (isWorkday(cursor)) {
        remaining--;
      }
    }
    return cursor;
  }
}
