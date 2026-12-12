package org.simplepoint.plugin.scheduler.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Objects;

/** Structured, declarative schedule rule shared by Scheduler Center and APP form components. */
public record ScheduleRuleSpec(
    ScheduleMode mode,
    @JsonInclude(JsonInclude.Include.NON_NULL) Instant fireAt,
    @JsonInclude(JsonInclude.Include.NON_NULL) String cronExpression,
    @JsonInclude(JsonInclude.Include.NON_NULL) Integer intervalSeconds,
    @JsonInclude(JsonInclude.Include.NON_NULL) String timeZone,
    @JsonInclude(JsonInclude.Include.NON_NULL) String calendarCode,
    @JsonInclude(JsonInclude.Include.NON_NULL) HolidayPolicy holidayPolicy,
    @JsonInclude(JsonInclude.Include.NON_NULL) Instant startAt,
    @JsonInclude(JsonInclude.Include.NON_NULL) Instant endAt) {

  public static final String DEFAULT_TIME_ZONE = "Asia/Shanghai";

  /** Validates structural schedule parameters and defaults timezone and holiday policy. */
  public ScheduleRuleSpec {
    Objects.requireNonNull(mode, "mode");
    cronExpression = trimToNull(cronExpression);
    timeZone = trimToNull(timeZone);
    if (timeZone == null) {
      timeZone = DEFAULT_TIME_ZONE;
    }
    calendarCode = trimToNull(calendarCode);
    if (holidayPolicy == null) {
      holidayPolicy = HolidayPolicy.RUN;
    }
    switch (mode) {
      case ONCE -> {
        if (fireAt == null) {
          throw new IllegalArgumentException("ONCE schedule requires fireAt");
        }
      }
      case CRON -> {
        if (cronExpression == null || cronExpression.length() > 128) {
          throw new IllegalArgumentException("CRON schedule requires a bounded cronExpression");
        }
      }
      case INTERVAL -> {
        if (intervalSeconds == null || intervalSeconds < 10 || intervalSeconds > 31_536_000) {
          throw new IllegalArgumentException(
              "INTERVAL schedule requires intervalSeconds between 10 and 31536000");
        }
      }
      default -> throw new IllegalStateException("Unexpected schedule mode: " + mode);
    }
    if (startAt != null && endAt != null && !endAt.isAfter(startAt)) {
      throw new IllegalArgumentException("Schedule endAt must be after startAt");
    }
  }

  private static String trimToNull(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }
}
