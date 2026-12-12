package org.simplepoint.plugin.scheduler.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.simplepoint.plugin.scheduler.api.error.SchedulerErrorCode;
import org.simplepoint.plugin.scheduler.api.error.SchedulerException;
import org.simplepoint.plugin.scheduler.api.model.HolidayPolicy;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.SchedulerScope;
import org.springframework.scheduling.support.CronExpression;

/** Pure deterministic schedule validator, Cron normalizer, and WorkCalendar-aware time solver. */
public final class ScheduleCalculator {

  public static final int TENANT_MIN_INTERVAL_SECONDS = 60;
  public static final int PLATFORM_MIN_INTERVAL_SECONDS = 10;
  private static final int MAX_WORKDAY_LOOKAHEAD_DAYS = 366;
  private static final int MAX_SKIP_ITERATIONS = 500;

  private ScheduleCalculator() {}

  /** Normalizes a 5-field standard Cron expression to Spring's 6-field Cron syntax. */
  public static String normalizeCron(final String raw) {
    if (raw == null || raw.isBlank()) {
      throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "Cron 表达式不能为空");
    }
    String trimmed = raw.trim().replaceAll("\\s+", " ");
    String[] parts = trimmed.split(" ");
    if (parts.length == 5) {
      return "0 " + trimmed;
    }
    if (parts.length == 6) {
      return trimmed;
    }
    throw new SchedulerException(
        SchedulerErrorCode.JOB_INVALID, "Cron 表达式必须为 5 段（分 时 日 月 周）或 6 段（秒 分 时 日 月 周）");
  }

  /** Parses and validates a Cron expression and enforces scope minimum-cadence guardrails. */
  public static CronExpression parseCron(final String raw, final SchedulerScope scope) {
    String normalized = normalizeCron(raw);
    final CronExpression expr;
    try {
      expr = CronExpression.parse(normalized);
    } catch (IllegalArgumentException error) {
      throw new SchedulerException(
          SchedulerErrorCode.JOB_INVALID, "Cron 表达式语法无效: " + error.getMessage(), error);
    }
    int minSeconds = minIntervalSeconds(scope);
    ZonedDateTime anchor = ZonedDateTime.of(2026, 1, 5, 0, 0, 0, 0, ZoneId.of("UTC"));
    ZonedDateTime first = expr.next(anchor);
    if (first == null) {
      throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "Cron 表达式永远不会触发");
    }
    ZonedDateTime second = expr.next(first);
    if (second != null && Duration.between(first, second).getSeconds() < minSeconds) {
      throw new SchedulerException(
          SchedulerErrorCode.INTERVAL_TOO_FREQUENT,
          "当前作用域定时任务触发频率不能高于每 " + minSeconds + " 秒一次");
    }
    return expr;
  }

  /** Validates timezone, cadence floor, and schedule rule fields for the given scope. */
  public static ZoneId validateRule(final ScheduleRuleSpec rule, final SchedulerScope scope) {
    if (rule == null) {
      throw new SchedulerException(SchedulerErrorCode.JOB_INVALID, "调度规则不能为空");
    }
    ZoneId zone;
    try {
      zone = ZoneId.of(rule.timeZone());
    } catch (RuntimeException error) {
      throw new SchedulerException(
          SchedulerErrorCode.JOB_INVALID, "无效的时区标识: " + rule.timeZone(), error);
    }
    int minSeconds = minIntervalSeconds(scope);
    if (rule.mode() == ScheduleMode.CRON) {
      parseCron(rule.cronExpression(), scope);
    } else if (rule.mode() == ScheduleMode.INTERVAL) {
      if (rule.intervalSeconds() == null || rule.intervalSeconds() < minSeconds) {
        throw new SchedulerException(
            SchedulerErrorCode.INTERVAL_TOO_FREQUENT,
            "当前作用域间隔任务周期不能低于 " + minSeconds + " 秒");
      }
    }
    return zone;
  }

  /** Returns the minimum allowed execution interval in seconds for the given scope. */
  public static int minIntervalSeconds(final SchedulerScope scope) {
    return scope == SchedulerScope.PLATFORM
        ? PLATFORM_MIN_INTERVAL_SECONDS
        : TENANT_MIN_INTERVAL_SECONDS;
  }

  /** Computes the next effective fire instant strictly after {@code after} honoring holiday rules. */
  public static Optional<Instant> nextFireTime(
      final ScheduleRuleSpec rule,
      final Instant after,
      final @Nullable WorkCalendarSnapshot calendar,
      final SchedulerScope scope) {
    ZoneId zone = validateRule(rule, scope);
    Instant floor = rule.startAt() != null && rule.startAt().isAfter(after) ? rule.startAt() : after;
    if (rule.endAt() != null && !floor.isBefore(rule.endAt())) {
      return Optional.empty();
    }
    HolidayPolicy policy = rule.holidayPolicy() == null ? HolidayPolicy.RUN : rule.holidayPolicy();
    if (rule.mode() == ScheduleMode.ONCE) {
      Instant candidate = rule.fireAt();
      if (candidate == null) {
        return Optional.empty();
      }
      if (calendar != null && policy != HolidayPolicy.RUN) {
        ZonedDateTime zoned = candidate.atZone(zone);
        if (!isWorkday(zoned.toLocalDate(), calendar)) {
          if (policy == HolidayPolicy.SKIP) {
            return Optional.empty();
          }
          candidate = deferToNextWorkday(zoned, calendar).toInstant();
        }
      }
      if (rule.endAt() != null && candidate.isAfter(rule.endAt())) {
        return Optional.empty();
      }
      return Optional.of(candidate);
    }

    CronExpression cron =
        rule.mode() == ScheduleMode.CRON ? parseCron(rule.cronExpression(), scope) : null;
    Instant cursor = floor;
    for (int i = 0; i < MAX_SKIP_ITERATIONS; i++) {
      Instant rawNext = rawNext(rule, cron, zone, cursor);
      if (rawNext == null) {
        return Optional.empty();
      }
      if (rule.endAt() != null && rawNext.isAfter(rule.endAt())) {
        return Optional.empty();
      }
      if (calendar == null || policy == HolidayPolicy.RUN) {
        return Optional.of(rawNext);
      }
      ZonedDateTime zoned = rawNext.atZone(zone);
      if (isWorkday(zoned.toLocalDate(), calendar)) {
        return Optional.of(rawNext);
      }
      if (policy == HolidayPolicy.SKIP) {
        cursor = rawNext;
        continue;
      }
      // NEXT_WORKDAY: defer to next workday at the same local wall-clock time.
      Instant deferred = deferToNextWorkday(zoned, calendar).toInstant();
      if (rule.endAt() != null && deferred.isAfter(rule.endAt())) {
        return Optional.empty();
      }
      return Optional.of(deferred);
    }
    return Optional.empty();
  }

  /** Computes up to {@code count} upcoming effective execution instants for UI preview. */
  public static List<Instant> preview(
      final ScheduleRuleSpec rule,
      final Instant now,
      final @Nullable WorkCalendarSnapshot calendar,
      final SchedulerScope scope,
      final int count) {
    int bounded = Math.max(1, Math.min(20, count));
    List<Instant> result = new ArrayList<>(bounded);
    Instant cursor = now;
    for (int i = 0; i < bounded; i++) {
      var next = nextFireTime(rule, cursor, calendar, scope);
      if (next.isEmpty()) {
        break;
      }
      result.add(next.get());
      if (rule.mode() == ScheduleMode.ONCE) {
        break;
      }
      cursor = next.get();
    }
    return List.copyOf(result);
  }

  /** Evaluates whether {@code date} is a workday under the given work-calendar snapshot. */
  public static boolean isWorkday(final LocalDate date, final WorkCalendarSnapshot calendar) {
    if (calendar == null) {
      return true;
    }
    String iso = date.toString();
    Set<String> workdays = new HashSet<>(calendar.workdays());
    if (workdays.contains(iso)) {
      return true;
    }
    Set<String> holidays = new HashSet<>(calendar.holidays());
    if (holidays.contains(iso)) {
      return false;
    }
    return !calendar.weekendDays().contains(date.getDayOfWeek().name());
  }

  /** Moves a non-workday zoned timestamp to the next workday preserving local wall-clock time. */
  public static ZonedDateTime deferToNextWorkday(
      final ZonedDateTime zoned, final WorkCalendarSnapshot calendar) {
    LocalDate date = zoned.toLocalDate();
    for (int i = 1; i <= MAX_WORKDAY_LOOKAHEAD_DAYS; i++) {
      LocalDate nextDate = date.plusDays(i);
      if (isWorkday(nextDate, calendar)) {
        return ZonedDateTime.of(nextDate, zoned.toLocalTime(), zoned.getZone());
      }
    }
    throw new SchedulerException(
        SchedulerErrorCode.JOB_INVALID, "工作日历在未来一年内未找到可用工作日");
  }

  private static Instant rawNext(
      final ScheduleRuleSpec rule,
      final @Nullable CronExpression cron,
      final ZoneId zone,
      final Instant after) {
    if (rule.mode() == ScheduleMode.CRON && cron != null) {
      ZonedDateTime next = cron.next(after.atZone(zone));
      return next == null ? null : next.toInstant();
    }
    if (rule.mode() == ScheduleMode.INTERVAL && rule.intervalSeconds() != null) {
      return after.plusSeconds(rule.intervalSeconds());
    }
    return null;
  }
}
