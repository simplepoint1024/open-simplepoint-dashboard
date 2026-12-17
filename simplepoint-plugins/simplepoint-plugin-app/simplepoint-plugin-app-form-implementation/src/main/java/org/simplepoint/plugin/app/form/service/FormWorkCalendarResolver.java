package org.simplepoint.plugin.app.form.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.simplepoint.calculation.WorkCalendar;
import org.simplepoint.calculation.WorkCalendarLookup;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.plugin.dna.runtime.api.context.DnaWorkCalendar;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.springframework.stereotype.Component;

/** Resolves active platform and tenant work calendars through the identity RPC contract. */
@Component
public class FormWorkCalendarResolver {

  private static final long CACHE_TTL_NANOS = 15_000_000_000L;
  private static final int MAX_CACHED_TENANTS = 256;
  private static final String GLOBAL_TENANT_KEY = "__GLOBAL__";

  private final WorkCalendarDirectory directory;
  private final ConcurrentHashMap<String, CachedCalendars> snapshotCache = new ConcurrentHashMap<>();

  /** Uses the narrow identity RPC contract declared by the app-form module. */
  public FormWorkCalendarResolver(final WorkCalendarDirectory directory) {
    this.directory = directory;
  }

  /** Test-only resolver when no work-calendar RPC provider is wired. */
  static FormWorkCalendarResolver noop() {
    return new FormWorkCalendarResolver(null);
  }

  /** Returns bounded work-calendar snapshots to propagate on a trusted DNA invocation. */
  public List<DnaWorkCalendar> dnaSnapshots(final String tenantId) {
    if (directory == null) {
      return List.of();
    }
    return cached(tenantId).dnaSnapshots();
  }

  /** Builds a pure calculation lookup for the specified tenant. */
  public WorkCalendarLookup lookup(final String tenantId) {
    if (directory == null) {
      return WorkCalendarLookup.DEFAULT;
    }
    return cached(tenantId).lookup();
  }

  private CachedCalendars cached(final String tenantId) {
    String key = tenantId == null || tenantId.isBlank() ? GLOBAL_TENANT_KEY : tenantId.trim();
    long now = System.nanoTime();
    CachedCalendars existing = snapshotCache.get(key);
    if (existing != null && now - existing.loadedAtNanos() < CACHE_TTL_NANOS) {
      return existing;
    }
    List<WorkCalendarSnapshot> snapshots = directory.listActiveCalendars(tenantId);
    List<DnaWorkCalendar> dna =
        snapshots == null || snapshots.isEmpty()
            ? List.of()
            : snapshots.stream()
                .map(
                    item ->
                        new DnaWorkCalendar(
                            item.code(), item.weekendDays(), item.holidays(), item.workdays()))
                .toList();
    WorkCalendarLookup lookup = toLookup(snapshots);
    CachedCalendars loaded = new CachedCalendars(now, dna, lookup);
    if (snapshotCache.size() >= MAX_CACHED_TENANTS) {
      snapshotCache.clear();
    }
    snapshotCache.put(key, loaded);
    return loaded;
  }

  private record CachedCalendars(
      long loadedAtNanos, List<DnaWorkCalendar> dnaSnapshots, WorkCalendarLookup lookup) {}

  /** Builds a pure calculation lookup for the active request's tenant context. */
  public WorkCalendarLookup lookupForCurrentTenant() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    String tenantId = context == null ? null : context.getAttribute("X-Tenant-Id");
    if (tenantId != null) {
      tenantId = tenantId.trim();
      if (tenantId.isEmpty()) {
        tenantId = null;
      }
    }
    return lookup(tenantId);
  }

  static WorkCalendarLookup toLookup(final List<WorkCalendarSnapshot> snapshots) {
    if (snapshots == null || snapshots.isEmpty()) {
      return WorkCalendarLookup.DEFAULT;
    }
    Map<String, WorkCalendar> byCode = new LinkedHashMap<>();
    for (WorkCalendarSnapshot snapshot : snapshots) {
      if (snapshot == null || snapshot.code() == null || snapshot.code().isBlank()) {
        continue;
      }
      EnumSet<DayOfWeek> weekends = EnumSet.noneOf(DayOfWeek.class);
      for (String dayName : snapshot.weekendDays()) {
        if (dayName != null && !dayName.isBlank()) {
          weekends.add(DayOfWeek.valueOf(dayName.trim().toUpperCase(Locale.ROOT)));
        }
      }
      Set<LocalDate> holidays = new LinkedHashSet<>();
      for (String iso : snapshot.holidays()) {
        if (iso != null && !iso.isBlank()) {
          holidays.add(LocalDate.parse(iso.trim()));
        }
      }
      Set<LocalDate> workdays = new LinkedHashSet<>();
      for (String iso : snapshot.workdays()) {
        if (iso != null && !iso.isBlank()) {
          workdays.add(LocalDate.parse(iso.trim()));
        }
      }
      String key = snapshot.code().trim().toUpperCase(Locale.ROOT);
      byCode.put(key, new WorkCalendar(key, weekends, holidays, workdays));
    }
    return byCode.isEmpty() ? WorkCalendarLookup.DEFAULT : WorkCalendarLookup.of(byCode.values());
  }
}
