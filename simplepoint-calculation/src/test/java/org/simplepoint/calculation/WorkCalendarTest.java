package org.simplepoint.calculation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumSet;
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
}
