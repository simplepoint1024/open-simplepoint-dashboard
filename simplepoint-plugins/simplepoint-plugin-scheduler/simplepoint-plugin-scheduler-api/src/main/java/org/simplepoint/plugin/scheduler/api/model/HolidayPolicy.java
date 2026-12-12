package org.simplepoint.plugin.scheduler.api.model;

/** Holiday/non-workday execution behavior when bound to a platform or tenant WorkCalendar. */
public enum HolidayPolicy {
  /** Execute on schedule regardless of holidays or weekends. */
  RUN,
  /** Skip this firing when it falls on a holiday/non-workday and advance to the next cycle. */
  SKIP,
  /** Defer this firing to the next workday at the same local wall-clock time. */
  NEXT_WORKDAY
}
