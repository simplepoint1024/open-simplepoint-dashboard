package org.simplepoint.plugin.scheduler.api.model;

import java.time.Instant;
import java.util.List;

/** Next scheduled execution instants computed with timezone and work-calendar holiday rules. */
public record SchedulePreviewResult(
    String timeZone,
    String calendarCode,
    HolidayPolicy holidayPolicy,
    List<Instant> nextFireTimes) {

  /** Copies instants into an immutable list. */
  public SchedulePreviewResult {
    nextFireTimes = nextFireTimes == null ? List.of() : List.copyOf(nextFireTimes);
  }
}
