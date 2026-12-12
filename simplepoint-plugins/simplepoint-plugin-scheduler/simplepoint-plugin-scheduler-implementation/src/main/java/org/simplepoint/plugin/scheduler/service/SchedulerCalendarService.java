package org.simplepoint.plugin.scheduler.service;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Resolves platform and tenant work calendars cleanly via {@link WorkCalendarDirectory}. */
@Service
public class SchedulerCalendarService {

  private static final Logger LOG = LoggerFactory.getLogger(SchedulerCalendarService.class);
  private final @Nullable WorkCalendarDirectory directory;

  /** Creates the calendar resolver bound to the optional remote work-calendar directory. */
  @Autowired
  public SchedulerCalendarService(
      @Autowired(required = false) @Nullable final WorkCalendarDirectory directory) {
    this.directory = directory;
  }

  /** Lists active calendars visible to {@code tenantId} (or platform templates when null). */
  public List<WorkCalendarSnapshot> listCalendars(final @Nullable String tenantId) {
    if (directory == null) {
      return List.of();
    }
    try {
      var list = directory.listActiveCalendars(tenantId);
      return list == null ? List.of() : List.copyOf(list);
    } catch (RuntimeException failure) {
      LOG.warn("Work calendar directory unavailable ({})", failure.getClass().getSimpleName());
      return List.of();
    }
  }

  /** Finds a specific active calendar by code (case-insensitive) within tenant/platform scope. */
  public @Nullable WorkCalendarSnapshot resolve(
      final @Nullable String tenantId, final @Nullable String calendarCode) {
    if (calendarCode == null || calendarCode.isBlank()) {
      return null;
    }
    String target = calendarCode.trim();
    for (WorkCalendarSnapshot item : listCalendars(tenantId)) {
      if (target.equalsIgnoreCase(item.code())) {
        return item;
      }
    }
    return null;
  }
}
