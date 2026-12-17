package org.simplepoint.plugin.attendance.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DailyStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.DayType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchResultStatus;
import org.simplepoint.plugin.attendance.api.AttendanceModels.PunchType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftType;
import org.simplepoint.plugin.attendance.api.AttendanceModels.ShiftView;
import org.simplepoint.plugin.attendance.api.entity.AttendanceAdjustmentEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendancePunchEntity;
import org.simplepoint.plugin.attendance.api.entity.AttendanceRosterEntity;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;

/** Exhaustive deterministic tests for the pure daily attendance settlement engine. */
class AttendanceLedgerCalculatorTest {

  private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

  private static final ShiftView STD_SHIFT =
      new ShiftView(
          "s-std",
          "STD",
          "标准白班",
          ShiftType.FIXED,
          "09:00",
          "18:00",
          false,
          "12:00",
          "13:00",
          60,
          480,
          5,
          5,
          0,
          "#1677ff",
          true);

  private static final ShiftView FLEX_SHIFT =
      new ShiftView(
          "s-flex",
          "FLEX",
          "研发弹性班",
          ShiftType.FLEXIBLE,
          "09:30",
          "18:30",
          false,
          "12:00",
          "13:00",
          60,
          480,
          5,
          5,
          60,
          "#52c41a",
          true);

  private static final ShiftView NIGHT_SHIFT =
      new ShiftView(
          "s-night",
          "NIGHT",
          "夜班",
          ShiftType.OVERNIGHT,
          "22:00",
          "06:00",
          true,
          null,
          null,
          0,
          480,
          10,
          0,
          0,
          "#722ed1",
          true);

  @Test
  void classifyCalendarDayAndResolveDayTypeCoverNullCalendarCustomWeekendsAndRosterOverrides() {
    // Null calendar uses ISO Saturday/Sunday as weekend
    assertThat(AttendanceLedgerCalculator.classifyCalendarDay(LocalDate.of(2026, 5, 11), null))
        .isEqualTo(DayType.WORKDAY);
    assertThat(AttendanceLedgerCalculator.classifyCalendarDay(LocalDate.of(2026, 5, 16), null))
        .isEqualTo(DayType.WEEKEND);
    assertThat(AttendanceLedgerCalculator.classifyCalendarDay(LocalDate.of(2026, 5, 17), null))
        .isEqualTo(DayType.WEEKEND);

    // Custom Friday/Saturday weekend with makeup workday overriding holiday/weekend
    var customCal =
        new WorkCalendarSnapshot(
            "ME_CAL",
            "中东工作日历",
            Set.of("FRIDAY", "SATURDAY"),
            List.of("2026-05-15", "2026-05-18"),
            List.of("2026-05-15"));
    // Makeup workday takes precedence over holiday & weekend when date is in both lists
    assertThat(AttendanceLedgerCalculator.classifyCalendarDay(LocalDate.of(2026, 5, 15), customCal))
        .isEqualTo(DayType.MAKEUP_WORKDAY);
    assertThat(AttendanceLedgerCalculator.classifyCalendarDay(LocalDate.of(2026, 5, 18), customCal))
        .isEqualTo(DayType.HOLIDAY);
    assertThat(AttendanceLedgerCalculator.classifyCalendarDay(LocalDate.of(2026, 5, 16), customCal))
        .isEqualTo(DayType.WEEKEND);
    assertThat(AttendanceLedgerCalculator.classifyCalendarDay(LocalDate.of(2026, 5, 17), customCal))
        .isEqualTo(DayType.WORKDAY);

    // Roster with explicit shiftId on makeup workday preserves MAKEUP_WORKDAY
    AttendanceRosterEntity shiftRoster = new AttendanceRosterEntity();
    shiftRoster.setRestDay(false);
    shiftRoster.setShiftId("s-std");
    assertThat(
            AttendanceLedgerCalculator.resolveDayType(
                LocalDate.of(2026, 5, 15), customCal, shiftRoster))
        .isEqualTo(DayType.MAKEUP_WORKDAY);
    // Roster with explicit shiftId on holiday overrides to WORKDAY
    assertThat(
            AttendanceLedgerCalculator.resolveDayType(
                LocalDate.of(2026, 5, 18), customCal, shiftRoster))
        .isEqualTo(DayType.WORKDAY);
    // Roster with blank shiftId and restDay=false falls back to calendar
    AttendanceRosterEntity blankRoster = new AttendanceRosterEntity();
    blankRoster.setRestDay(false);
    blankRoster.setShiftId("   ");
    assertThat(
            AttendanceLedgerCalculator.resolveDayType(
                LocalDate.of(2026, 5, 18), customCal, blankRoster))
        .isEqualTo(DayType.HOLIDAY);
  }

  @Test
  void shiftWindowHandlesMalformedTimesAndImplicitOvernight() {
    ShiftView badTimeShift =
        new ShiftView(
            "s-bad", "BAD", "异常时间班", ShiftType.FIXED, "not-a-time", "", false, null, null, 60, 480,
            5, 0, 0, "#000", true);
    LocalDate day = LocalDate.of(2026, 5, 11);
    var fallbackWindow = AttendanceLedgerCalculator.shiftWindow(day, badTimeShift, SHANGHAI);
    assertThat(fallbackWindow.crossDay()).isFalse();
    assertThat(fallbackWindow.startAt()).isEqualTo(shanghaiInstant(day, 9, 0));
    assertThat(fallbackWindow.endAt()).isEqualTo(shanghaiInstant(day, 18, 0));

    // Equal start/end implies cross-day 24h shift
    ShiftView equalTimeShift =
        new ShiftView(
            "s-24", "ALL", "值班", ShiftType.FIXED, "08:00", "08:00", false, null, null, 0, 480, 0,
            0, 0, "#000", true);
    var overnightWindow = AttendanceLedgerCalculator.shiftWindow(day, equalTimeShift, SHANGHAI);
    assertThat(overnightWindow.crossDay()).isTrue();
    assertThat(overnightWindow.endAt()).isEqualTo(shanghaiInstant(day.plusDays(1), 8, 0));
  }

  @Test
  void evaluatePunchStatusRespectsExactGraceAndFlexibleClampingBoundaries() {
    LocalDate day = LocalDate.of(2026, 5, 11);

    // FIXED shift: 09:00 + 5m grace -> 09:05:00 NORMAL, 09:05:01 LATE
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day, STD_SHIFT, SHANGHAI, PunchType.CHECK_IN, shanghaiInstant(day, 9, 5, 0), null))
        .isEqualTo(PunchResultStatus.NORMAL);
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day, STD_SHIFT, SHANGHAI, PunchType.CHECK_IN, shanghaiInstant(day, 9, 5, 1), null))
        .isEqualTo(PunchResultStatus.LATE);

    // FIXED shift: 18:00 - 5m earlyGrace -> 17:55:00 NORMAL, 17:54:59 EARLY_LEAVE
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day,
                STD_SHIFT,
                SHANGHAI,
                PunchType.CHECK_OUT,
                shanghaiInstant(day, 17, 55, 0),
                shanghaiInstant(day, 9, 0)))
        .isEqualTo(PunchResultStatus.NORMAL);
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day,
                STD_SHIFT,
                SHANGHAI,
                PunchType.CHECK_OUT,
                shanghaiInstant(day, 17, 54, 59),
                shanghaiInstant(day, 9, 0)))
        .isEqualTo(PunchResultStatus.EARLY_LEAVE);

    // FLEXIBLE shift: 09:30 +/- 60m flex, requiredSpan = 480+60=540m (9h), earlyGrace=5m
    // Arriving very early at 07:30 clamps to earliestFlex 08:30 -> earliestLeave = 08:30 + 8h55m = 17:25
    Instant veryEarlyIn = shanghaiInstant(day, 7, 30);
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day,
                FLEX_SHIFT,
                SHANGHAI,
                PunchType.CHECK_OUT,
                shanghaiInstant(day, 17, 24),
                veryEarlyIn))
        .isEqualTo(PunchResultStatus.EARLY_LEAVE);
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day,
                FLEX_SHIFT,
                SHANGHAI,
                PunchType.CHECK_OUT,
                shanghaiInstant(day, 17, 25),
                veryEarlyIn))
        .isEqualTo(PunchResultStatus.NORMAL);

    // Arriving very late at 11:30 clamps to latestFlex 10:30 -> earliestLeave = 10:30 + 8h55m = 19:25
    Instant veryLateIn = shanghaiInstant(day, 11, 30);
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day,
                FLEX_SHIFT,
                SHANGHAI,
                PunchType.CHECK_OUT,
                shanghaiInstant(day, 19, 24),
                veryLateIn))
        .isEqualTo(PunchResultStatus.EARLY_LEAVE);
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day,
                FLEX_SHIFT,
                SHANGHAI,
                PunchType.CHECK_OUT,
                shanghaiInstant(day, 19, 25),
                veryLateIn))
        .isEqualTo(PunchResultStatus.NORMAL);

    // FLEXIBLE shift checkout with null firstCheckInAt falls back to window.endAt - earlyGrace (18:25)
    assertThat(
            AttendanceLedgerCalculator.evaluatePunchStatus(
                day,
                FLEX_SHIFT,
                SHANGHAI,
                PunchType.CHECK_OUT,
                shanghaiInstant(day, 18, 25),
                null))
        .isEqualTo(PunchResultStatus.NORMAL);
  }

  @Test
  void settleHandlesRestDaysHolidayOvertimeAndPartialRestPunches() {
    LocalDate holiday = LocalDate.of(2026, 5, 1);
    LocalDate saturday = LocalDate.of(2026, 5, 16);
    Instant now = shanghaiInstant(LocalDate.of(2026, 5, 20), 10, 0);

    // Pure holiday -> REST with 法定节假日 note
    var restHoliday =
        AttendanceLedgerCalculator.settle(
            holiday, SHANGHAI, now, DayType.HOLIDAY, STD_SHIFT, List.of(), List.of());
    assertThat(restHoliday.status()).isEqualTo(DailyStatus.REST);
    assertThat(restHoliday.abnormal()).isFalse();
    assertThat(restHoliday.summaryNote()).isEqualTo("法定节假日");

    // Pure weekend -> REST with 公休/排班休息 note
    var restWeekend =
        AttendanceLedgerCalculator.settle(
            saturday, SHANGHAI, now, DayType.WEEKEND, STD_SHIFT, List.of(), List.of());
    assertThat(restWeekend.status()).isEqualTo(DailyStatus.REST);
    assertThat(restWeekend.summaryNote()).isEqualTo("公休/排班休息");

    // Weekend with both check-in and check-out punches (no explicit OT adjustment) -> OVERTIME
    // 09:00 to 13:00 = 240m (<= 300m, so break is NOT deducted)
    var weekendWorked =
        AttendanceLedgerCalculator.settle(
            saturday,
            SHANGHAI,
            now,
            DayType.WEEKEND,
            STD_SHIFT,
            List.of(
                punch(PunchType.CHECK_IN, shanghaiInstant(saturday, 9, 0), false),
                punch(PunchType.CHECK_OUT, shanghaiInstant(saturday, 13, 0), false)),
            List.of());
    assertThat(weekendWorked.status()).isEqualTo(DailyStatus.OVERTIME);
    assertThat(weekendWorked.workMinutes()).isEqualTo(240);
    assertThat(weekendWorked.overtimeMinutes()).isEqualTo(240);
    assertThat(weekendWorked.summaryNote()).isEqualTo("休息日/节假日加班出勤");
    assertThat(weekendWorked.abnormal()).isFalse();

    // Weekend with single punch (no checkout, no OT adjustment) remains REST
    var singleWeekendPunch =
        AttendanceLedgerCalculator.settle(
            saturday,
            SHANGHAI,
            now,
            DayType.REST_DAY,
            STD_SHIFT,
            List.of(punch(PunchType.CHECK_IN, shanghaiInstant(saturday, 10, 0), false)),
            List.of());
    assertThat(singleWeekendPunch.status()).isEqualTo(DailyStatus.REST);
    assertThat(singleWeekendPunch.overtimeMinutes()).isEqualTo(0);
  }

  @Test
  void settleCoversFullDayOverlaysFutureBeforeShiftAbsentAndMissingPunches() {
    LocalDate today = LocalDate.of(2026, 5, 11);
    LocalDate tomorrow = LocalDate.of(2026, 5, 12);

    // 1. Business trip (>=1 day) caps tripDays at 1 and floors workMinutes to standardWorkMinutes
    AttendanceAdjustmentEntity trip = adj(AdjustmentType.BUSINESS_TRIP, null, new BigDecimal("2"), null, null);
    var tripSettled =
        AttendanceLedgerCalculator.settle(
            today, SHANGHAI, shanghaiInstant(today, 20, 0), DayType.WORKDAY, STD_SHIFT, List.of(), List.of(trip));
    assertThat(tripSettled.status()).isEqualTo(DailyStatus.BUSINESS_TRIP);
    assertThat(tripSettled.tripDays()).isEqualByComparingTo("1");
    assertThat(tripSettled.workMinutes()).isEqualTo(480);
    assertThat(tripSettled.abnormal()).isFalse();

    // 2. FIELD_WORK adjustment with missing punches settles as FIELD_WORK with standard work minutes
    AttendanceAdjustmentEntity fieldAdj = adj(AdjustmentType.FIELD_WORK, null, null, null, null);
    var fieldSettled =
        AttendanceLedgerCalculator.settle(
            today, SHANGHAI, shanghaiInstant(today, 20, 0), DayType.WORKDAY, STD_SHIFT, List.of(), List.of(fieldAdj));
    assertThat(fieldSettled.status()).isEqualTo(DailyStatus.FIELD_WORK);
    assertThat(fieldSettled.workMinutes()).isEqualTo(480);
    assertThat(fieldSettled.fieldWorkCount()).isEqualTo(1);
    assertThat(fieldSettled.abnormal()).isFalse();

    // 3. Future workday with no punches -> NORMAL ("待出勤")
    var futureSettled =
        AttendanceLedgerCalculator.settle(
            tomorrow, SHANGHAI, shanghaiInstant(today, 10, 0), DayType.WORKDAY, STD_SHIFT, List.of(), List.of());
    assertThat(futureSettled.status()).isEqualTo(DailyStatus.NORMAL);
    assertThat(futureSettled.abnormal()).isFalse();
    assertThat(futureSettled.summaryNote()).isEqualTo("待出勤");

    // 4. Today before shift start (08:30 < 09:00) -> NORMAL ("班次尚未开始")
    var beforeStart =
        AttendanceLedgerCalculator.settle(
            today, SHANGHAI, shanghaiInstant(today, 8, 30), DayType.WORKDAY, STD_SHIFT, List.of(), List.of());
    assertThat(beforeStart.status()).isEqualTo(DailyStatus.NORMAL);
    assertThat(beforeStart.summaryNote()).isEqualTo("班次尚未开始");

    // 5. Workday after shift start with no punches -> ABSENT (missingPunchCount=2)
    var absent =
        AttendanceLedgerCalculator.settle(
            today, SHANGHAI, shanghaiInstant(today, 14, 0), DayType.WORKDAY, STD_SHIFT, List.of(), List.of());
    assertThat(absent.status()).isEqualTo(DailyStatus.ABSENT);
    assertThat(absent.missingPunchCount()).isEqualTo(2);
    assertThat(absent.abnormal()).isTrue();
    assertThat(absent.summaryNote()).contains("旷工");

    // 6. Half-day leave with zero punches still marks ABSENT with combined note
    AttendanceAdjustmentEntity halfLeave = adj(AdjustmentType.LEAVE, "SICK", new BigDecimal("0.5"), null, null);
    var halfLeaveNoPunch =
        AttendanceLedgerCalculator.settle(
            today, SHANGHAI, shanghaiInstant(today, 20, 0), DayType.WORKDAY, STD_SHIFT, List.of(), List.of(halfLeave));
    assertThat(halfLeaveNoPunch.status()).isEqualTo(DailyStatus.ABSENT);
    assertThat(halfLeaveNoPunch.leaveDays()).isEqualByComparingTo("0.5");
    assertThat(halfLeaveNoPunch.summaryNote()).contains("请假(SICK 0.5天)").contains("其余时段缺卡");

    // 7. Checked in (late) while shift is still running -> LATE (班次进行中), missingPunchCount=0
    var inProgressLate =
        AttendanceLedgerCalculator.settle(
            today,
            SHANGHAI,
            shanghaiInstant(today, 14, 0),
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(punch(PunchType.CHECK_IN, shanghaiInstant(today, 9, 25), false)),
            List.of());
    assertThat(inProgressLate.status()).isEqualTo(DailyStatus.LATE);
    assertThat(inProgressLate.lateMinutes()).isEqualTo(25);
    assertThat(inProgressLate.missingPunchCount()).isEqualTo(0);
    assertThat(inProgressLate.abnormal()).isTrue();
    assertThat(inProgressLate.summaryNote()).contains("班次进行中");

    // 8. Checked in (on time) while shift is still running -> NORMAL, not abnormal
    var inProgressNormal =
        AttendanceLedgerCalculator.settle(
            today,
            SHANGHAI,
            shanghaiInstant(today, 14, 0),
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(punch(PunchType.CHECK_IN, shanghaiInstant(today, 8, 55), false)),
            List.of());
    assertThat(inProgressNormal.status()).isEqualTo(DailyStatus.NORMAL);
    assertThat(inProgressNormal.abnormal()).isFalse();
    assertThat(inProgressNormal.summaryNote()).contains("上班已打卡");

    // 9. Missing checkout after shift ended -> MISSING_OUT, abnormal=true, missingPunchCount=1
    var missingOut =
        AttendanceLedgerCalculator.settle(
            today,
            SHANGHAI,
            shanghaiInstant(today, 21, 0),
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(punch(PunchType.CHECK_IN, shanghaiInstant(today, 8, 58), false)),
            List.of());
    assertThat(missingOut.status()).isEqualTo(DailyStatus.MISSING_OUT);
    assertThat(missingOut.missingPunchCount()).isEqualTo(1);
    assertThat(missingOut.abnormal()).isTrue();
  }

  @Test
  void settleCoversLateAndEarlyHalfDayLeaveWaiverFieldWorkPunchesAndOvernightMakeup() {
    LocalDate day = LocalDate.of(2026, 5, 11);
    Instant afterDay = shanghaiInstant(LocalDate.of(2026, 5, 13), 10, 0);

    // 1. Both late (09:20) and early leave (17:30 vs 17:55 required) -> LATE_AND_EARLY
    // Unsorted punches test chronological sorting (picks earliest IN, latest OUT)
    var lateAndEarly =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(
                punch(PunchType.CHECK_OUT, shanghaiInstant(day, 17, 30), false),
                punch(PunchType.CHECK_IN, shanghaiInstant(day, 9, 40), false),
                punch(PunchType.CHECK_IN, shanghaiInstant(day, 9, 20), false),
                punch(PunchType.CHECK_OUT, shanghaiInstant(day, 17, 0), false)),
            List.of());
    assertThat(lateAndEarly.status()).isEqualTo(DailyStatus.LATE_AND_EARLY);
    assertThat(lateAndEarly.lateMinutes()).isEqualTo(20);
    assertThat(lateAndEarly.earlyLeaveMinutes()).isEqualTo(25);
    assertThat(lateAndEarly.abnormal()).isTrue();
    // 09:20 -> 17:30 = 490m > 300m, minus 60m break = 430m
    assertThat(lateAndEarly.workMinutes()).isEqualTo(430);

    // 2. Half-day leave waives late and early penalties -> NORMAL
    AttendanceAdjustmentEntity halfLeave = adj(AdjustmentType.LEAVE, null, new BigDecimal("0.5"), null, null);
    var waived =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(
                punch(PunchType.CHECK_IN, shanghaiInstant(day, 13, 0), false),
                punch(PunchType.CHECK_OUT, shanghaiInstant(day, 17, 0), false)),
            List.of(halfLeave));
    assertThat(waived.status()).isEqualTo(DailyStatus.NORMAL);
    assertThat(waived.lateMinutes()).isEqualTo(0);
    assertThat(waived.earlyLeaveMinutes()).isEqualTo(0);
    assertThat(waived.abnormal()).isFalse();
    // 4h = 240m <= 300m so break not deducted
    assertThat(waived.workMinutes()).isEqualTo(240);

    // 3. On-time punches with fieldWork flag -> FIELD_WORK, not abnormal
    var fieldWorkDay =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(
                punch(PunchType.CHECK_IN, shanghaiInstant(day, 8, 55), true),
                punch(PunchType.CHECK_OUT, shanghaiInstant(day, 18, 5), false)),
            List.of());
    assertThat(fieldWorkDay.status()).isEqualTo(DailyStatus.FIELD_WORK);
    assertThat(fieldWorkDay.fieldWorkCount()).isEqualTo(1);
    assertThat(fieldWorkDay.abnormal()).isFalse();

    // 4. Overnight MAKEUP_OUT at "06:00" resolves to next calendar day (workDate + 1)
    AttendanceAdjustmentEntity nightMakeupOut = adj(AdjustmentType.MAKEUP_OUT, null, null, null, "06:00");
    AttendanceAdjustmentEntity unknownAdj = new AttendanceAdjustmentEntity();
    unknownAdj.setAdjustmentType("UNKNOWN_TYPE");
    var overnightSettled =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            NIGHT_SHIFT,
            List.of(punch(PunchType.CHECK_IN, shanghaiInstant(day, 22, 0), false)),
            List.of(nightMakeupOut, unknownAdj));
    assertThat(overnightSettled.status()).isEqualTo(DailyStatus.NORMAL);
    assertThat(overnightSettled.checkOutAt()).isEqualTo(shanghaiInstant(day.plusDays(1), 6, 0));
    assertThat(overnightSettled.workMinutes()).isEqualTo(480);
    assertThat(overnightSettled.abnormal()).isFalse();

    // 5. MAKEUP_IN with malformed effectiveTime falls back to shift window start and does not worsen earlier punch
    AttendanceAdjustmentEntity badMakeupIn = adj(AdjustmentType.MAKEUP_IN, null, null, null, "bad");
    var keepEarlier =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(
                punch(PunchType.CHECK_IN, shanghaiInstant(day, 8, 30), false),
                punch(PunchType.CHECK_OUT, shanghaiInstant(day, 18, 10), false)),
            List.of(badMakeupIn));
    assertThat(keepEarlier.checkInAt()).isEqualTo(shanghaiInstant(day, 8, 30));
    assertThat(keepEarlier.status()).isEqualTo(DailyStatus.NORMAL);

    // 6. Flexible shift settlement with late arrival and early departure
    var flexLateEarly =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            FLEX_SHIFT,
            List.of(
                punch(PunchType.CHECK_IN, shanghaiInstant(day, 10, 45), false),
                punch(PunchType.CHECK_OUT, shanghaiInstant(day, 18, 0), false)),
            List.of());
    assertThat(flexLateEarly.status()).isEqualTo(DailyStatus.LATE_AND_EARLY);
    // 10:45 vs 10:30 (start + 60m flex) = 15m late
    assertThat(flexLateEarly.lateMinutes()).isEqualTo(15);
    // clampedIn=10:30, requiredOut=10:30 + 8h55m = 19:25; 18:00 -> 85m early
    assertThat(flexLateEarly.earlyLeaveMinutes()).isEqualTo(85);
  }

  @Test
  void settleCoversNullInputsNullShiftAdjustmentFallbacksAndBoundaryBranches() {
    final LocalDate day = LocalDate.of(2026, 5, 11);
    final LocalDate saturday = LocalDate.of(2026, 5, 16);
    final Instant afterDay = shanghaiInstant(LocalDate.of(2026, 5, 13), 10, 0);

    // 1. Roster with null shiftId falls back to calendar; OVERNIGHT shift with crossDay=false + null startTime
    AttendanceRosterEntity nullShiftRoster = new AttendanceRosterEntity();
    nullShiftRoster.setRestDay(false);
    nullShiftRoster.setShiftId(null);
    assertThat(AttendanceLedgerCalculator.resolveDayType(saturday, null, nullShiftRoster))
        .isEqualTo(DayType.WEEKEND);

    ShiftView implicitOvernight =
        new ShiftView(
            "s-on", "ON", "夜班未标跨天", ShiftType.OVERNIGHT, null, "23:00", false, null, null, 0,
            480, 0, 0, 0, "#000", true);
    var onWin = AttendanceLedgerCalculator.shiftWindow(day, implicitOvernight, SHANGHAI);
    assertThat(onWin.crossDay()).isTrue();
    assertThat(onWin.startAt()).isEqualTo(shanghaiInstant(day, 9, 0));

    // 2. Null punches & null adjustments & null shift -> ABSENT
    var allNull =
        AttendanceLedgerCalculator.settle(day, SHANGHAI, afterDay, DayType.WORKDAY, null, null, null);
    assertThat(allNull.status()).isEqualTo(DailyStatus.ABSENT);

    // 3. Null shift with BUSINESS_TRIP (zero/null durationDays -> defaults to 1) & FIELD_WORK (checkIn only)
    var tripNullShift =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            null,
            List.of(),
            List.of(adj(AdjustmentType.BUSINESS_TRIP, null, BigDecimal.ZERO, null, null)));
    assertThat(tripNullShift.status()).isEqualTo(DailyStatus.BUSINESS_TRIP);
    assertThat(tripNullShift.tripDays()).isEqualByComparingTo("1");
    assertThat(tripNullShift.workMinutes()).isEqualTo(480);

    var tripNullDur =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(),
            List.of(adj(AdjustmentType.BUSINESS_TRIP, null, null, null, null)));
    assertThat(tripNullDur.tripDays()).isEqualByComparingTo("1");

    var fieldNullShiftCheckInOnly =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            null,
            List.of(punch(PunchType.CHECK_IN, shanghaiInstant(day, 9, 0), false)),
            List.of(adj(AdjustmentType.FIELD_WORK, null, null, null, null)));
    assertThat(fieldNullShiftCheckInOnly.status()).isEqualTo(DailyStatus.FIELD_WORK);
    assertThat(fieldNullShiftCheckInOnly.workMinutes()).isEqualTo(480);

    // FIELD_WORK adjustment with BOTH checkIn and checkOut continues into regular evaluation -> FIELD_WORK
    var fieldBothPunches =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(
                punch(PunchType.CHECK_IN, shanghaiInstant(day, 9, 0), false),
                punch(PunchType.CHECK_OUT, shanghaiInstant(day, 18, 0), false)),
            List.of(adj(AdjustmentType.FIELD_WORK, null, null, null, null)));
    assertThat(fieldBothPunches.status()).isEqualTo(DailyStatus.FIELD_WORK);
    assertThat(fieldBothPunches.workMinutes()).isEqualTo(480);

    // 4. Null shift with MAKEUP_IN (blank effectiveTime -> 09:00) & MAKEUP_OUT (null -> 18:00) + explicit time
    var nullShiftMakeups =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            null,
            List.of(),
            List.of(
                adj(AdjustmentType.MAKEUP_IN, null, null, null, "   "),
                adj(AdjustmentType.MAKEUP_OUT, null, null, null, null),
                adj(AdjustmentType.MAKEUP_OUT, null, null, null, "18:30")));
    assertThat(nullShiftMakeups.status()).isEqualTo(DailyStatus.NORMAL);
    assertThat(nullShiftMakeups.checkInAt()).isEqualTo(shanghaiInstant(day, 9, 0));
    assertThat(nullShiftMakeups.checkOutAt()).isEqualTo(shanghaiInstant(day, 18, 30));
    assertThat(nullShiftMakeups.workMinutes()).isEqualTo(570);

    // 5. MAKEUP_IN/OUT with window != null: null effectiveTime uses window start/end, earlier checkOut ignored,
    //    cross-day evening makeup stays on workDate, non-cross-day morning makeup stays on workDate
    var makeupEdgeCases =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            NIGHT_SHIFT,
            List.of(
                punch(PunchType.CHECK_IN, shanghaiInstant(day, 22, 30), false),
                punch(PunchType.CHECK_OUT, shanghaiInstant(day.plusDays(1), 6, 30), false)),
            List.of(
                adj(AdjustmentType.MAKEUP_IN, null, null, null, null),
                adj(AdjustmentType.MAKEUP_OUT, null, null, null, null),
                adj(AdjustmentType.MAKEUP_OUT, null, null, null, "23:30"),
                adj(AdjustmentType.MAKEUP_IN, null, null, null, "08:30")));
    assertThat(makeupEdgeCases.checkInAt()).isEqualTo(shanghaiInstant(day, 8, 30));
    assertThat(makeupEdgeCases.checkOutAt()).isEqualTo(shanghaiInstant(day.plusDays(1), 6, 30));

    var stdEarlyMakeupOut =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(
                punch(PunchType.CHECK_IN, shanghaiInstant(day, 9, 0), false),
                punch(PunchType.CHECK_OUT, shanghaiInstant(day, 18, 0), false)),
            List.of(adj(AdjustmentType.MAKEUP_OUT, null, null, null, "11:00")));
    assertThat(stdEarlyMakeupOut.checkOutAt()).isEqualTo(shanghaiInstant(day, 18, 0));

    // 6. LEAVE with null/zero durationDays, OVERTIME with null durationHours, null/blank adjustmentType
    AttendanceAdjustmentEntity nullTypeAdj = new AttendanceAdjustmentEntity();
    nullTypeAdj.setAdjustmentType(null);
    AttendanceAdjustmentEntity blankTypeAdj = new AttendanceAdjustmentEntity();
    blankTypeAdj.setAdjustmentType("  ");
    var leaveFallback =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(),
            List.of(
                nullTypeAdj,
                blankTypeAdj,
                adj(AdjustmentType.LEAVE, null, null, null, null),
                adj(AdjustmentType.LEAVE, "ANNUAL", BigDecimal.ZERO, null, null),
                adj(AdjustmentType.OVERTIME, null, null, null, null)));
    assertThat(leaveFallback.status()).isEqualTo(DailyStatus.LEAVE);
    assertThat(leaveFallback.leaveDays()).isEqualByComparingTo("1");
    assertThat(leaveFallback.overtimeMinutes()).isEqualTo(0);

    // 7. Weekend with checkOut <= checkIn -> workMinutes=0, overtimeMinutes=0
    var zeroDurationWeekend =
        AttendanceLedgerCalculator.settle(
            saturday,
            SHANGHAI,
            afterDay,
            DayType.WEEKEND,
            STD_SHIFT,
            List.of(
                punch(PunchType.CHECK_IN, shanghaiInstant(saturday, 12, 0), false),
                punch(PunchType.CHECK_OUT, shanghaiInstant(saturday, 11, 0), false)),
            List.of());
    assertThat(zeroDurationWeekend.status()).isEqualTo(DailyStatus.OVERTIME);
    assertThat(zeroDurationWeekend.workMinutes()).isEqualTo(0);
    assertThat(zeroDurationWeekend.overtimeMinutes()).isEqualTo(0);

    // 8. Future workday with punches present is NOT skipped as "待出勤"
    LocalDate futureDay = LocalDate.of(2026, 5, 25);
    var futureWithCheckIn =
        AttendanceLedgerCalculator.settle(
            futureDay,
            SHANGHAI,
            shanghaiInstant(day, 10, 0),
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(punch(PunchType.CHECK_IN, shanghaiInstant(futureDay, 9, 0), false)),
            List.of());
    assertThat(futureWithCheckIn.status()).isEqualTo(DailyStatus.MISSING_OUT);

    var futureWithCheckOutOnly =
        AttendanceLedgerCalculator.settle(
            futureDay,
            SHANGHAI,
            shanghaiInstant(day, 10, 0),
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(punch(PunchType.CHECK_OUT, shanghaiInstant(futureDay, 18, 0), false)),
            List.of());
    assertThat(futureWithCheckOutOnly.status()).isEqualTo(DailyStatus.MISSING_IN);

    // 9. Flexible shift check-in before earliestFlex (08:00 -> clamped 08:30) and within window (09:45)
    var flexEarlyIn =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            FLEX_SHIFT,
            List.of(
                punch(PunchType.CHECK_IN, shanghaiInstant(day, 8, 0), false),
                punch(PunchType.CHECK_OUT, shanghaiInstant(day, 17, 0), false)),
            List.of());
    assertThat(flexEarlyIn.status()).isEqualTo(DailyStatus.EARLY_LEAVE);
    assertThat(flexEarlyIn.lateMinutes()).isEqualTo(0);
    assertThat(flexEarlyIn.earlyLeaveMinutes()).isGreaterThan(0);

    var flexMidInLateOnly =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            FLEX_SHIFT,
            List.of(
                punch(PunchType.CHECK_IN, shanghaiInstant(day, 9, 45), false),
                punch(PunchType.CHECK_OUT, shanghaiInstant(day, 18, 45), false)),
            List.of());
    assertThat(flexMidInLateOnly.status()).isEqualTo(DailyStatus.NORMAL);

    // 10. Late-only workday, appendNote with pre-existing notes, and >500 char note truncation
    var lateOnly =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(
                punch(PunchType.CHECK_IN, shanghaiInstant(day, 9, 20), false),
                punch(PunchType.CHECK_OUT, shanghaiInstant(day, 18, 10), false)),
            List.of());
    assertThat(lateOnly.status()).isEqualTo(DailyStatus.LATE);

    var missingOutWithExistingNotes =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            null,
            List.of(punch(PunchType.CHECK_IN, shanghaiInstant(day, 9, 0), false)),
            List.of(adj(AdjustmentType.OVERTIME, null, null, new BigDecimal("2"), null)));
    assertThat(missingOutWithExistingNotes.status()).isEqualTo(DailyStatus.MISSING_OUT);
    assertThat(missingOutWithExistingNotes.summaryNote()).contains("审批加班").contains("下班缺卡");

    List<AttendanceAdjustmentEntity> manyOvertimeAdjs =
        java.util.stream.IntStream.range(0, 60)
            .mapToObj(i -> adj(AdjustmentType.OVERTIME, null, null, BigDecimal.ONE, null))
            .toList();
    var longNotes =
        AttendanceLedgerCalculator.settle(
            day,
            SHANGHAI,
            afterDay,
            DayType.WORKDAY,
            STD_SHIFT,
            List.of(
                punch(PunchType.CHECK_IN, shanghaiInstant(day, 9, 0), false),
                punch(PunchType.CHECK_OUT, shanghaiInstant(day, 18, 0), false)),
            manyOvertimeAdjs);
    assertThat(longNotes.summaryNote()).hasSize(500);
  }

  private static Instant shanghaiInstant(final LocalDate date, final int hour, final int minute) {
    return shanghaiInstant(date, hour, minute, 0);
  }

  private static Instant shanghaiInstant(
      final LocalDate date, final int hour, final int minute, final int second) {
    return LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), hour, minute, second)
        .atZone(SHANGHAI)
        .toInstant();
  }

  private static AttendancePunchEntity punch(
      final PunchType type, final Instant punchedAt, final boolean fieldWork) {
    AttendancePunchEntity entity = new AttendancePunchEntity();
    entity.setPunchType(type.name());
    entity.setPunchedAt(punchedAt);
    entity.setFieldWork(fieldWork);
    return entity;
  }

  private static AttendanceAdjustmentEntity adj(
      final AdjustmentType type,
      final String leaveType,
      final BigDecimal durationDays,
      final BigDecimal durationHours,
      final String effectiveTime) {
    AttendanceAdjustmentEntity entity = new AttendanceAdjustmentEntity();
    entity.setAdjustmentType(type.name());
    entity.setLeaveType(leaveType);
    entity.setDurationDays(durationDays);
    entity.setDurationHours(durationHours);
    entity.setEffectiveTime(effectiveTime);
    return entity;
  }
}
