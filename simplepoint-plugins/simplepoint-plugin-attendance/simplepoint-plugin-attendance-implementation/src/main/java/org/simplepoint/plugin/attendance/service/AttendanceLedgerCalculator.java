package org.simplepoint.plugin.attendance.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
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

/**
 * Pure, deterministic daily attendance settlement engine combining work calendars, per-day
 * multi-shift rosters, fixed/flexible/overnight shift policies, raw punches, and approved
 * leave/makeup/overtime/trip overlays.
 */
final class AttendanceLedgerCalculator {

  private AttendanceLedgerCalculator() {}

  /** Evaluates the calendar day classification before roster override. */
  static DayType classifyCalendarDay(
      final LocalDate date, final WorkCalendarSnapshot calendar) {
    String iso = date.toString();
    if (calendar != null) {
      if (calendar.workdays().contains(iso)) {
        return DayType.MAKEUP_WORKDAY;
      }
      if (calendar.holidays().contains(iso)) {
        return DayType.HOLIDAY;
      }
      if (calendar.weekendDays().contains(date.getDayOfWeek().name())) {
        return DayType.WEEKEND;
      }
      return DayType.WORKDAY;
    }
    return switch (date.getDayOfWeek()) {
      case SATURDAY, SUNDAY -> DayType.WEEKEND;
      default -> DayType.WORKDAY;
    };
  }

  /** Resolves final day classification taking explicit per-day roster overrides into account. */
  static DayType resolveDayType(
      final LocalDate date,
      final WorkCalendarSnapshot calendar,
      final AttendanceRosterEntity roster) {
    if (roster != null) {
      if (roster.isRestDay()) {
        return DayType.REST_DAY;
      }
      if (roster.getShiftId() != null && !roster.getShiftId().isBlank()) {
        DayType cal = classifyCalendarDay(date, calendar);
        return cal == DayType.MAKEUP_WORKDAY ? DayType.MAKEUP_WORKDAY : DayType.WORKDAY;
      }
    }
    return classifyCalendarDay(date, calendar);
  }

  /** Computes shift start/end timestamps for a given workDate and time zone (supporting overnight shifts). */
  static ShiftWindow shiftWindow(
      final LocalDate workDate, final ShiftView shift, final ZoneId zone) {
    LocalTime startLocal = parseTime(shift.startTime(), "09:00");
    LocalTime endLocal = parseTime(shift.endTime(), "18:00");
    boolean crossDay =
        shift.crossDay()
            || shift.shiftType() == ShiftType.OVERNIGHT
            || !endLocal.isAfter(startLocal);
    Instant startAt = LocalDateTime.of(workDate, startLocal).atZone(zone).toInstant();
    LocalDate endDate = crossDay ? workDate.plusDays(1) : workDate;
    Instant endAt = LocalDateTime.of(endDate, endLocal).atZone(zone).toInstant();
    return new ShiftWindow(startAt, endAt, crossDay);
  }

  /** Evaluates a single live punch against the resolved shift (supporting FIXED, FLEXIBLE, OVERNIGHT). */
  static PunchResultStatus evaluatePunchStatus(
      final LocalDate workDate,
      final ShiftView shift,
      final ZoneId zone,
      final PunchType punchType,
      final Instant punchedAt,
      final Instant firstCheckInAt) {
    ShiftWindow window = shiftWindow(workDate, shift, zone);
    int grace = Math.max(0, shift.graceMinutes());
    int earlyGrace = Math.max(0, shift.earlyGraceMinutes());
    int flex = shift.shiftType() == ShiftType.FLEXIBLE ? Math.max(0, shift.flexMinutes()) : 0;

    if (punchType == PunchType.CHECK_IN) {
      Instant latestOnTime = window.startAt().plusSeconds((grace + flex) * 60L);
      return punchedAt.isAfter(latestOnTime) ? PunchResultStatus.LATE : PunchResultStatus.NORMAL;
    }

    Instant earliestLeave = window.endAt().minusSeconds(earlyGrace * 60L);
    if (shift.shiftType() == ShiftType.FLEXIBLE && firstCheckInAt != null) {
      // Flexible shift requires working standardWorkMinutes + breakMinutes from effective arrival
      // (clamped to [start - flex, start + flex]).
      Instant clampedIn = firstCheckInAt;
      Instant earliestFlex = window.startAt().minusSeconds(flex * 60L);
      Instant latestFlex = window.startAt().plusSeconds(flex * 60L);
      if (clampedIn.isBefore(earliestFlex)) {
        clampedIn = earliestFlex;
      } else if (clampedIn.isAfter(latestFlex)) {
        clampedIn = latestFlex;
      }
      int requiredSpanMinutes = Math.max(60, shift.standardWorkMinutes() + shift.breakMinutes());
      earliestLeave = clampedIn.plusSeconds(Math.max(0, requiredSpanMinutes - earlyGrace) * 60L);
    }
    return punchedAt.isBefore(earliestLeave)
        ? PunchResultStatus.EARLY_LEAVE
        : PunchResultStatus.NORMAL;
  }

  /** Settles one employee-day into authoritative daily attendance metrics and status. */
  static DailySettlement settle(
      final LocalDate workDate,
      final ZoneId zone,
      final Instant serverNow,
      final DayType dayType,
      final ShiftView shift,
      final List<AttendancePunchEntity> punches,
      final List<AttendanceAdjustmentEntity> activeAdjustments) {
    List<AttendancePunchEntity> sortedPunches =
        punches == null
            ? List.of()
            : punches.stream()
                .sorted(Comparator.comparing(AttendancePunchEntity::getPunchedAt))
                .toList();
    List<AttendanceAdjustmentEntity> adjustments =
        activeAdjustments == null ? List.of() : activeAdjustments;

    Instant checkInAt =
        sortedPunches.stream()
            .filter(p -> PunchType.CHECK_IN.name().equals(p.getPunchType()))
            .map(AttendancePunchEntity::getPunchedAt)
            .findFirst()
            .orElse(null);
    Instant checkOutAt =
        sortedPunches.stream()
            .filter(p -> PunchType.CHECK_OUT.name().equals(p.getPunchType()))
            .map(AttendancePunchEntity::getPunchedAt)
            .reduce((first, second) -> second)
            .orElse(null);

    int fieldWorkCount =
        (int) sortedPunches.stream().filter(AttendancePunchEntity::isFieldWork).count();

    // Fold approved adjustments
    BigDecimal leaveDays = BigDecimal.ZERO;
    BigDecimal tripDays = BigDecimal.ZERO;
    int overtimeMinutes = 0;
    boolean hasFieldWorkAdjustment = false;
    List<String> notes = new ArrayList<>();
    ShiftWindow window = shift == null ? null : shiftWindow(workDate, shift, zone);

    for (AttendanceAdjustmentEntity adj : adjustments) {
      AdjustmentType type = parseAdjustmentType(adj.getAdjustmentType());
      if (type == null) {
        continue;
      }
      switch (type) {
        case LEAVE -> {
          BigDecimal d =
              adj.getDurationDays() != null && adj.getDurationDays().compareTo(BigDecimal.ZERO) > 0
                  ? adj.getDurationDays()
                  : BigDecimal.ONE;
          leaveDays = leaveDays.add(d);
          notes.add("请假(" + (adj.getLeaveType() == null ? "常规" : adj.getLeaveType()) + " " + d + "天)");
        }
        case BUSINESS_TRIP -> {
          BigDecimal d =
              adj.getDurationDays() != null && adj.getDurationDays().compareTo(BigDecimal.ZERO) > 0
                  ? adj.getDurationDays()
                  : BigDecimal.ONE;
          tripDays = tripDays.add(d);
          notes.add("出差(" + d + "天)");
        }
        case FIELD_WORK -> {
          hasFieldWorkAdjustment = true;
          fieldWorkCount++;
          notes.add("外勤审批覆盖");
        }
        case OVERTIME -> {
          BigDecimal hours =
              adj.getDurationHours() != null ? adj.getDurationHours() : BigDecimal.ZERO;
          int mins =
              hours.multiply(BigDecimal.valueOf(60)).setScale(0, RoundingMode.HALF_UP).intValue();
          overtimeMinutes += Math.max(0, mins);
          notes.add("审批加班(" + hours + "h)");
        }
        case MAKEUP_IN -> {
          Instant makeupAt = resolveEffectiveTime(workDate, adj.getEffectiveTime(), zone, window, true);
          if (checkInAt == null || makeupAt.isBefore(checkInAt)) {
            checkInAt = makeupAt;
          }
          notes.add("上班补卡(" + (adj.getEffectiveTime() == null ? "班次开始" : adj.getEffectiveTime()) + ")");
        }
        case MAKEUP_OUT -> {
          Instant makeupAt = resolveEffectiveTime(workDate, adj.getEffectiveTime(), zone, window, false);
          if (checkOutAt == null || makeupAt.isAfter(checkOutAt)) {
            checkOutAt = makeupAt;
          }
          notes.add("下班补卡(" + (adj.getEffectiveTime() == null ? "班次结束" : adj.getEffectiveTime()) + ")");
        }
        default -> {
          // Unsupported adjustment types are ignored defensively
        }
      }
    }

    int workMinutes = 0;
    if (checkInAt != null && checkOutAt != null && checkOutAt.isAfter(checkInAt)) {
      long rawMins = Duration.between(checkInAt, checkOutAt).toMinutes();
      int breakMins = shift != null && rawMins > 300 ? Math.max(0, shift.breakMinutes()) : 0;
      workMinutes = (int) Math.max(0, rawMins - breakMins);
    }

    boolean isRest =
        dayType == DayType.WEEKEND || dayType == DayType.HOLIDAY || dayType == DayType.REST_DAY;
    if (isRest) {
      if (overtimeMinutes > 0 || (checkInAt != null && checkOutAt != null)) {
        if (overtimeMinutes == 0 && workMinutes > 0) {
          overtimeMinutes = workMinutes;
        }
        if (notes.isEmpty()) {
          notes.add("休息日/节假日加班出勤");
        }
        return new DailySettlement(
            DailyStatus.OVERTIME,
            checkInAt,
            checkOutAt,
            0,
            0,
            workMinutes,
            overtimeMinutes,
            leaveDays,
            tripDays,
            fieldWorkCount,
            0,
            false,
            joinNotes(notes));
      }
      return new DailySettlement(
          DailyStatus.REST,
          checkInAt,
          checkOutAt,
          0,
          0,
          workMinutes,
          0,
          BigDecimal.ZERO,
          BigDecimal.ZERO,
          fieldWorkCount,
          0,
          false,
          dayType == DayType.HOLIDAY ? "法定节假日" : "公休/排班休息");
    }

    // Workday covered by full-day approved Leave / Business Trip / Field Work
    if (leaveDays.compareTo(BigDecimal.ONE) >= 0) {
      return new DailySettlement(
          DailyStatus.LEAVE,
          checkInAt,
          checkOutAt,
          0,
          0,
          workMinutes,
          overtimeMinutes,
          leaveDays.min(BigDecimal.ONE),
          tripDays,
          fieldWorkCount,
          0,
          false,
          joinNotes(notes));
    }
    if (tripDays.compareTo(BigDecimal.ONE) >= 0) {
      int std = shift == null ? 480 : shift.standardWorkMinutes();
      return new DailySettlement(
          DailyStatus.BUSINESS_TRIP,
          checkInAt,
          checkOutAt,
          0,
          0,
          Math.max(workMinutes, std),
          overtimeMinutes,
          leaveDays,
          tripDays.min(BigDecimal.ONE),
          fieldWorkCount,
          0,
          false,
          joinNotes(notes));
    }
    if (hasFieldWorkAdjustment && (checkInAt == null || checkOutAt == null)) {
      int std = shift == null ? 480 : shift.standardWorkMinutes();
      return new DailySettlement(
          DailyStatus.FIELD_WORK,
          checkInAt,
          checkOutAt,
          0,
          0,
          Math.max(workMinutes, std),
          overtimeMinutes,
          leaveDays,
          tripDays,
          fieldWorkCount,
          0,
          false,
          joinNotes(notes));
    }

    // Regular workday evaluation
    LocalDate todayLocal = LocalDate.ofInstant(serverNow, zone);
    boolean isFuture = workDate.isAfter(todayLocal);
    if (isFuture && checkInAt == null && checkOutAt == null) {
      return new DailySettlement(
          DailyStatus.NORMAL,
          null,
          null,
          0,
          0,
          0,
          overtimeMinutes,
          leaveDays,
          tripDays,
          fieldWorkCount,
          0,
          false,
          "待出勤");
    }

    boolean shiftNotStartedYet =
        window != null && workDate.equals(todayLocal) && serverNow.isBefore(window.startAt());

    if (checkInAt == null && checkOutAt == null) {
      if (shiftNotStartedYet) {
        return new DailySettlement(
            DailyStatus.NORMAL,
            null,
            null,
            0,
            0,
            0,
            overtimeMinutes,
            leaveDays,
            tripDays,
            fieldWorkCount,
            0,
            false,
            "班次尚未开始");
      }
      // Partial leave (e.g. 0.5 day) with no punch still flags abnormal missing punch
      return new DailySettlement(
          DailyStatus.ABSENT,
          null,
          null,
          0,
          0,
          0,
          overtimeMinutes,
          leaveDays,
          tripDays,
          fieldWorkCount,
          2,
          true,
          notes.isEmpty() ? "全天无打卡记录（旷工）" : joinNotes(notes) + "；其余时段缺卡");
    }

    int lateMinutes = 0;
    int earlyMinutes = 0;
    if (shift != null && window != null) {
      int grace = Math.max(0, shift.graceMinutes());
      int earlyGrace = Math.max(0, shift.earlyGraceMinutes());
      int flex = shift.shiftType() == ShiftType.FLEXIBLE ? Math.max(0, shift.flexMinutes()) : 0;

      if (checkInAt != null) {
        Instant allowedIn = window.startAt().plusSeconds((grace + flex) * 60L);
        if (checkInAt.isAfter(allowedIn)) {
          lateMinutes = (int) Math.max(1, Duration.between(window.startAt().plusSeconds(flex * 60L), checkInAt).toMinutes());
        }
      }
      if (checkOutAt != null) {
        Instant requiredOut = window.endAt().minusSeconds(earlyGrace * 60L);
        if (shift.shiftType() == ShiftType.FLEXIBLE && checkInAt != null) {
          Instant earliestFlex = window.startAt().minusSeconds(flex * 60L);
          Instant latestFlex = window.startAt().plusSeconds(flex * 60L);
          Instant clampedIn =
              checkInAt.isBefore(earliestFlex)
                  ? earliestFlex
                  : (checkInAt.isAfter(latestFlex) ? latestFlex : checkInAt);
          int reqSpan = Math.max(60, shift.standardWorkMinutes() + shift.breakMinutes());
          requiredOut = clampedIn.plusSeconds(Math.max(0, reqSpan - earlyGrace) * 60L);
        }
        if (checkOutAt.isBefore(requiredOut)) {
          earlyMinutes = (int) Math.max(1, Duration.between(checkOutAt, requiredOut).toMinutes());
        }
      }
    }

    // Half-day leave waives corresponding late/early penalty
    if (leaveDays.compareTo(BigDecimal.ZERO) > 0) {
      lateMinutes = 0;
      earlyMinutes = 0;
    }

    if (checkInAt == null) {
      return new DailySettlement(
          DailyStatus.MISSING_IN,
          null,
          checkOutAt,
          0,
          earlyMinutes,
          workMinutes,
          overtimeMinutes,
          leaveDays,
          tripDays,
          fieldWorkCount,
          1,
          true,
          appendNote(notes, "上班缺卡"));
    }
    if (checkOutAt == null) {
      boolean shiftStillRunning =
          window != null && workDate.equals(todayLocal) && serverNow.isBefore(window.endAt());
      if (shiftStillRunning) {
        DailyStatus status = lateMinutes > 0 ? DailyStatus.LATE : DailyStatus.NORMAL;
        return new DailySettlement(
            status,
            checkInAt,
            null,
            lateMinutes,
            0,
            workMinutes,
            overtimeMinutes,
            leaveDays,
            tripDays,
            fieldWorkCount,
            0,
            lateMinutes > 0,
            appendNote(notes, lateMinutes > 0 ? "上班迟到 " + lateMinutes + " 分钟（班次进行中）" : "上班已打卡（班次进行中）"));
      }
      return new DailySettlement(
          DailyStatus.MISSING_OUT,
          checkInAt,
          null,
          lateMinutes,
          0,
          workMinutes,
          overtimeMinutes,
          leaveDays,
          tripDays,
          fieldWorkCount,
          1,
          true,
          appendNote(notes, "下班缺卡"));
    }

    DailyStatus finalStatus;
    boolean abnormal;
    if (lateMinutes > 0 && earlyMinutes > 0) {
      finalStatus = DailyStatus.LATE_AND_EARLY;
      abnormal = true;
      notes.add("迟到 " + lateMinutes + " 分钟且早退 " + earlyMinutes + " 分钟");
    } else if (lateMinutes > 0) {
      finalStatus = DailyStatus.LATE;
      abnormal = true;
      notes.add("迟到 " + lateMinutes + " 分钟");
    } else if (earlyMinutes > 0) {
      finalStatus = DailyStatus.EARLY_LEAVE;
      abnormal = true;
      notes.add("早退 " + earlyMinutes + " 分钟");
    } else if (fieldWorkCount > 0) {
      finalStatus = DailyStatus.FIELD_WORK;
      abnormal = false;
      notes.add("外勤正常出勤");
    } else {
      finalStatus = DailyStatus.NORMAL;
      abnormal = false;
      if (notes.isEmpty()) {
        notes.add("出勤正常");
      }
    }

    return new DailySettlement(
        finalStatus,
        checkInAt,
        checkOutAt,
        lateMinutes,
        earlyMinutes,
        workMinutes,
        overtimeMinutes,
        leaveDays,
        tripDays,
        fieldWorkCount,
        0,
        abnormal,
        joinNotes(notes));
  }

  private static Instant resolveEffectiveTime(
      final LocalDate workDate,
      final String effectiveTime,
      final ZoneId zone,
      final ShiftWindow window,
      final boolean checkIn) {
    if (effectiveTime != null && !effectiveTime.isBlank()) {
      try {
        LocalTime t = LocalTime.parse(effectiveTime.trim());
        LocalDate d =
            !checkIn && window != null && window.crossDay() && t.isBefore(LocalTime.NOON)
                ? workDate.plusDays(1)
                : workDate;
        return LocalDateTime.of(d, t).atZone(zone).toInstant();
      } catch (RuntimeException ignored) {
        // fall back to shift window
      }
    }
    if (window != null) {
      return checkIn ? window.startAt() : window.endAt();
    }
    return LocalDateTime.of(workDate, checkIn ? LocalTime.of(9, 0) : LocalTime.of(18, 0))
        .atZone(zone)
        .toInstant();
  }

  private static LocalTime parseTime(final String raw, final String fallback) {
    try {
      return LocalTime.parse(raw == null || raw.isBlank() ? fallback : raw.trim());
    } catch (RuntimeException ex) {
      return LocalTime.parse(fallback);
    }
  }

  private static AdjustmentType parseAdjustmentType(final String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return AdjustmentType.valueOf(raw.trim());
    } catch (IllegalArgumentException ex) {
      return null;
    }
  }

  private static String appendNote(final List<String> notes, final String extra) {
    if (notes.isEmpty()) {
      return extra;
    }
    return joinNotes(notes) + "；" + extra;
  }

  private static String joinNotes(final List<String> notes) {
    String joined = String.join("；", notes);
    return joined.length() <= 500 ? joined : joined.substring(0, 500);
  }

  record ShiftWindow(Instant startAt, Instant endAt, boolean crossDay) {}

  record DailySettlement(
      DailyStatus status,
      Instant checkInAt,
      Instant checkOutAt,
      int lateMinutes,
      int earlyLeaveMinutes,
      int workMinutes,
      int overtimeMinutes,
      BigDecimal leaveDays,
      BigDecimal tripDays,
      int fieldWorkCount,
      int missingPunchCount,
      boolean abnormal,
      String summaryNote) {}
}
