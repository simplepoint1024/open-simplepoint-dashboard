package org.simplepoint.plugin.rbac.tenant.api.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.simplepoint.api.base.BaseRepository;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarDayEntity;

/** Repository for holiday and make-up workday override entries belonging to a work calendar. */
public interface WorkCalendarDayRepository extends BaseRepository<WorkCalendarDayEntity, String> {

  /** Returns all active day overrides for one calendar ordered by date ascending. */
  List<WorkCalendarDayEntity> findActiveByCalendarId(String calendarId);

  /** Returns all active day overrides for a batch of calendar IDs ordered by date ascending. */
  List<WorkCalendarDayEntity> findActiveByCalendarIds(Collection<String> calendarIds);

  /** Finds an active day override for a specific calendar and date. */
  Optional<WorkCalendarDayEntity> findActiveByCalendarIdAndDate(
      String calendarId, LocalDate calendarDate);

  /** Returns active day overrides for a calendar within an inclusive date range. */
  List<WorkCalendarDayEntity> findActiveByCalendarIdAndDateBetween(
      String calendarId, LocalDate startDate, LocalDate endDate);

  /** Soft-deletes all active day overrides belonging to the given calendar IDs. */
  void softDeleteByCalendarIds(Collection<String> calendarIds, Instant deletedAt);
}
