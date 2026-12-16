package org.simplepoint.calculation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class WorkCalendarTest {

  private static WorkCalendar cn2026NationalDay() {
    return new WorkCalendar(
        "CN_LEGAL",
        EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
        Set.of(
            LocalDate.of(2026, 10, 1),
            LocalDate.of(2026, 10, 2),
            LocalDate.of(2026, 10, 3),
            LocalDate.of(2026, 10, 4),
            LocalDate.of(2026, 10, 5),
            LocalDate.of(2026, 10, 6),
            LocalDate.of(2026, 10, 7)),
        Set.of(LocalDate.of(2026, 9, 20), LocalDate.of(2026, 10, 10)));
  }

  @Test
  void evaluatesHolidaysMakeUpWorkdaysAndHalfDayLeaveFormulas() {
    var engine =
        new FormulaEngine(
            StandardFunctions.all(WorkCalendarLookup.of(List.of(cn2026NationalDay()))),
            Clock.fixed(Instant.parse("2026-10-01T00:00:00Z"), ZoneOffset.UTC));

    // 2026-10-01..10-07 are National Day holidays; 10-08/09 are Thu/Fri; 10-10 is Saturday make-up!
    assertEquals(
        Boolean.FALSE,
        engine.compile("ISWORKDAY(\"2026-10-01\",\"CN_LEGAL\")").evaluate(Map.of()));
    assertEquals(
        Boolean.TRUE,
        engine.compile("ISWORKDAY(\"2026-10-10\",\"CN_LEGAL\")").evaluate(Map.of()));
    assertEquals(
        Boolean.FALSE,
        engine.compile("ISWORKDAY(\"2026-10-10\",\"STANDARD\")").evaluate(Map.of()));

    assertEquals(
        0,
        new BigDecimal("3")
            .compareTo(
                (BigDecimal)
                    engine
                        .compile("NETWORKDAYS(\"2026-10-01\",\"2026-10-10\",\"CN_LEGAL\")")
                        .evaluate(Map.of())));
    assertEquals(
        0,
        new BigDecimal("-3")
            .compareTo(
                (BigDecimal)
                    engine
                        .compile("NETWORKDAYS(\"2026-10-10\",\"2026-10-01\",\"CN_LEGAL\")")
                        .evaluate(Map.of())));

    // 2026-09-30 (Wed) + 3 workdays -> skips 10/1..10/7 -> 10/8 (1), 10/9 (2), 10/10 Sat make-up (3)
    assertEquals(
        LocalDate.of(2026, 10, 10),
        engine.compile("WORKDAY(\"2026-09-30\",3,\"CN_LEGAL\")").evaluate(Map.of()));
    assertEquals(
        LocalDate.of(2026, 9, 30),
        engine.compile("WORKDAY(\"2026-10-10\",-3,\"CN_LEGAL\")").evaluate(Map.of()));

    // Half-day leave across weekend: Fri PM (12-18) to Mon AM (12-21) = 1.0 workday
    var halfDay =
        engine.compile(
            "IF(OR(ISBLANK([startDate]),ISBLANK([endDate])),0,"
                + "MAX(0,NETWORKDAYS([startDate],[endDate],\"CN_LEGAL\")"
                + "-IF(AND(ISWORKDAY([startDate],\"CN_LEGAL\"),[startPeriod]=\"PM\"),0.5,0)"
                + "-IF(AND(ISWORKDAY([endDate],\"CN_LEGAL\"),[endPeriod]=\"AM\"),0.5,0)))");
    assertEquals(
        0,
        new BigDecimal("1.0")
            .compareTo(
                (BigDecimal)
                    halfDay.evaluate(
                        Map.of(
                            "startDate", LocalDate.of(2026, 12, 18),
                            "endDate", LocalDate.of(2026, 12, 21),
                            "startPeriod", "PM",
                            "endPeriod", "AM"))));
    assertEquals(
        0,
        new BigDecimal("0.5")
            .compareTo(
                (BigDecimal)
                    halfDay.evaluate(
                        Map.of(
                            "startDate", LocalDate.of(2026, 12, 21),
                            "endDate", LocalDate.of(2026, 12, 21),
                            "startPeriod", "AM",
                            "endPeriod", "AM"))));
  }

  @Test
  void supportsWeekdayReturnTypesAndRejectsUnknownCalendarOrUnboundedSpan() {
    var engine = new FormulaEngine();
    // 2026-10-18 is Sunday
    assertEquals(
        0,
        new BigDecimal("1")
            .compareTo((BigDecimal) engine.compile("WEEKDAY(\"2026-10-18\",1)").evaluate(Map.of())));
    assertEquals(
        0,
        new BigDecimal("7")
            .compareTo((BigDecimal) engine.compile("WEEKDAY(\"2026-10-18\",2)").evaluate(Map.of())));
    assertEquals(
        0,
        new BigDecimal("6")
            .compareTo((BigDecimal) engine.compile("WEEKDAY(\"2026-10-18\",3)").evaluate(Map.of())));

    var unknown =
        assertThrows(
            FormulaException.class,
            () ->
                engine
                    .compile("NETWORKDAYS(\"2026-10-01\",\"2026-10-05\",\"MISSING\")")
                    .evaluate(Map.of()));
    assertEquals("NOT_FOUND", unknown.code());

    var tooWide =
        assertThrows(
            FormulaException.class,
            () -> engine.compile("NETWORKDAYS(\"1900-01-01\",\"2100-01-01\")").evaluate(Map.of()));
    assertEquals("NUMBER_RANGE", tooWide.code());

    assertTrue(WorkCalendar.STANDARD.isWorkday(LocalDate.of(2026, 12, 11)));
    assertFalse(WorkCalendar.STANDARD.isWorkday(LocalDate.of(2026, 12, 12)));
  }

  @Test
  void validatesCalendarConstructionBoundsAndNullDefaults() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new WorkCalendar(null, EnumSet.of(DayOfWeek.SUNDAY), Set.of(), Set.of()));
    assertThrows(
        IllegalArgumentException.class,
        () -> new WorkCalendar("   ", EnumSet.of(DayOfWeek.SUNDAY), Set.of(), Set.of()));
    assertThrows(
        IllegalArgumentException.class,
        () -> new WorkCalendar("A".repeat(65), EnumSet.of(DayOfWeek.SUNDAY), Set.of(), Set.of()));
    assertThrows(
        IllegalArgumentException.class,
        () -> new WorkCalendar("ALL_OFF", EnumSet.allOf(DayOfWeek.class), Set.of(), Set.of()));

    var tooManyOverrides = new HashSet<LocalDate>();
    LocalDate cursor = LocalDate.of(2020, 1, 1);
    for (int i = 0; i <= WorkCalendar.MAX_OVERRIDE_DATES; i++) {
      tooManyOverrides.add(cursor.plusDays(i));
    }
    assertThrows(
        IllegalArgumentException.class,
        () -> new WorkCalendar("OVERSIZED", Set.of(), tooManyOverrides, Set.of()));

    var sevenDay = new WorkCalendar("  SEVEN_DAY  ", null, null, null);
    assertEquals("SEVEN_DAY", sevenDay.code());
    assertTrue(sevenDay.weekendDays().isEmpty());
    assertTrue(sevenDay.holidays().isEmpty());
    assertTrue(sevenDay.workdays().isEmpty());
    assertTrue(sevenDay.isWorkday(LocalDate.of(2026, 10, 18)));
  }

  @Test
  void enforcesWorkdaySpanAndYearBoundariesAndHandlesZeroOffset() {
    assertEquals(
        LocalDate.of(2026, 10, 16), WorkCalendar.STANDARD.workday(LocalDate.of(2026, 10, 16), 0));

    assertEquals(
        "NUMBER_RANGE",
        assertThrows(
                FormulaException.class,
                () ->
                    WorkCalendar.STANDARD.workday(
                        LocalDate.of(2026, 1, 1), WorkCalendar.MAX_SPAN_DAYS + 1))
            .code());
    assertEquals(
        "NUMBER_RANGE",
        assertThrows(
                FormulaException.class,
                () ->
                    WorkCalendar.STANDARD.workday(
                        LocalDate.of(2026, 1, 1), -(WorkCalendar.MAX_SPAN_DAYS + 1)))
            .code());

    assertEquals(
        "DATE",
        assertThrows(
                FormulaException.class,
                () -> WorkCalendar.STANDARD.workday(LocalDate.of(9999, 12, 31), 1))
            .code());
    assertEquals(
        "DATE",
        assertThrows(
                FormulaException.class,
                () -> WorkCalendar.STANDARD.workday(LocalDate.of(1, 1, 1), -1))
            .code());
  }

  @Test
  void lookupHandlesEmptyNullAndBlankCalendarCodesSafely() {
    assertSame(WorkCalendarLookup.DEFAULT, WorkCalendarLookup.of(null));
    assertSame(WorkCalendarLookup.DEFAULT, WorkCalendarLookup.of(List.of()));

    var custom = cn2026NationalDay();
    var lookup = WorkCalendarLookup.of(Arrays.asList(null, custom));
    assertNull(lookup.find(null));
    assertNull(lookup.find("   "));
    assertSame(custom, lookup.find(" cn_legal "));
    assertSame(WorkCalendar.STANDARD, lookup.resolve(null));
    assertSame(WorkCalendar.STANDARD, lookup.resolve("   "));
    assertSame(WorkCalendar.STANDARD, lookup.resolve("standard"));
    assertSame(custom, lookup.resolve("CN_LEGAL"));
  }
}
