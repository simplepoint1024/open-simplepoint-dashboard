package org.simplepoint.plugin.rbac.tenant.service.impl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.simplepoint.core.security.ServiceClientIdentity;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarDayEntity;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarEntity;
import org.simplepoint.plugin.rbac.tenant.api.repository.WorkCalendarDayRepository;
import org.simplepoint.plugin.rbac.tenant.api.repository.WorkCalendarRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Trusted RPC provider exposing merged platform + tenant work-calendar snapshots. */
@Service
@RemoteProvider
public class WorkCalendarDirectoryImpl implements WorkCalendarDirectory {

  private final WorkCalendarRepository calendarRepository;
  private final WorkCalendarDayRepository dayRepository;

  /** Binds identity-owned work-calendar repositories. */
  public WorkCalendarDirectoryImpl(
      WorkCalendarRepository calendarRepository, WorkCalendarDayRepository dayRepository) {
    this.calendarRepository = calendarRepository;
    this.dayRepository = dayRepository;
  }

  @Override
  @Transactional(readOnly = true)
  public List<WorkCalendarSnapshot> listActiveCalendars(String tenantId) {
    if (ServiceClientIdentity.authenticatedClientId(
            SecurityContextHolder.getContext().getAuthentication())
        .isEmpty()) {
      throw new AccessDeniedException(
          "Work calendar snapshot directory requires an authenticated service client");
    }
    String normalizedTenantId = WorkCalendarRules.trimToNull(tenantId);
    if (normalizedTenantId != null
        && normalizedTenantId.codePointCount(0, normalizedTenantId.length()) > 64) {
      throw new IllegalArgumentException("Invalid tenant identifier for work calendar lookup");
    }

    // Platform templates are returned first; tenant overrides with the same code replace them.
    List<WorkCalendarEntity> rows =
        normalizedTenantId == null
            ? calendarRepository.findActiveEnabledPlatform()
            : calendarRepository.findActiveEnabledForTenant(normalizedTenantId);
    if (rows.isEmpty()) {
      return List.of();
    }

    Map<String, WorkCalendarEntity> effectiveByCode = new LinkedHashMap<>();
    for (WorkCalendarEntity row : rows) {
      if (row.getCode() == null || row.getCode().isBlank()) {
        continue;
      }
      String key = row.getCode().trim().toUpperCase(Locale.ROOT);
      if (!effectiveByCode.containsKey(key)
          && effectiveByCode.size() >= WorkCalendarSnapshot.MAX_CALENDARS) {
        continue;
      }
      effectiveByCode.put(key, row);
    }
    if (effectiveByCode.isEmpty()) {
      return List.of();
    }

    List<String> selectedIds =
        effectiveByCode.values().stream().map(WorkCalendarEntity::getId).toList();
    Map<String, List<String>> holidaysByCalendar = new LinkedHashMap<>();
    Map<String, List<String>> workdaysByCalendar = new LinkedHashMap<>();
    for (WorkCalendarDayEntity day : dayRepository.findActiveByCalendarIds(selectedIds)) {
      if (day.getCalendarDate() == null || day.getDayType() == null) {
        continue;
      }
      String isoDate = day.getCalendarDate().toString();
      if (WorkCalendarRules.DAY_TYPE_HOLIDAY.equalsIgnoreCase(day.getDayType())) {
        List<String> list =
            holidaysByCalendar.computeIfAbsent(day.getCalendarId(), ignored -> new ArrayList<>());
        if (list.size() < WorkCalendarSnapshot.MAX_DATES) {
          list.add(isoDate);
        }
      } else if (WorkCalendarRules.DAY_TYPE_WORKDAY.equalsIgnoreCase(day.getDayType())) {
        List<String> list =
            workdaysByCalendar.computeIfAbsent(day.getCalendarId(), ignored -> new ArrayList<>());
        if (list.size() < WorkCalendarSnapshot.MAX_DATES) {
          list.add(isoDate);
        }
      }
    }

    List<WorkCalendarSnapshot> snapshots = new ArrayList<>(effectiveByCode.size());
    for (WorkCalendarEntity calendar : effectiveByCode.values()) {
      snapshots.add(
          new WorkCalendarSnapshot(
              calendar.getCode().trim().toUpperCase(Locale.ROOT),
              calendar.getName(),
              WorkCalendarRules.parseWeekendDaySet(calendar.getWeekendDays()),
              holidaysByCalendar.getOrDefault(calendar.getId(), List.of()),
              workdaysByCalendar.getOrDefault(calendar.getId(), List.of())));
    }
    return List.copyOf(snapshots);
  }
}
