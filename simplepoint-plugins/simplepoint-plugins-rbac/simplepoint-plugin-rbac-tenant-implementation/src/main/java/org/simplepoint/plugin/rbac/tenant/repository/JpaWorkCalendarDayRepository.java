package org.simplepoint.plugin.rbac.tenant.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.simplepoint.data.jpa.base.BaseRepository;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarDayEntity;
import org.simplepoint.plugin.rbac.tenant.api.repository.WorkCalendarDayRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** JPA repository for work-calendar day overrides. */
@Repository
public interface JpaWorkCalendarDayRepository
    extends BaseRepository<WorkCalendarDayEntity, String>, WorkCalendarDayRepository {

  @Override
  @Query("""
      select d
      from WorkCalendarDayEntity d
      where d.deletedAt is null
        and d.calendarId = :calendarId
      order by d.calendarDate asc, d.id asc
      """)
  List<WorkCalendarDayEntity> findActiveByCalendarId(@Param("calendarId") String calendarId);

  @Override
  @Query("""
      select d
      from WorkCalendarDayEntity d
      where d.deletedAt is null
        and d.calendarId in :calendarIds
      order by d.calendarDate asc, d.id asc
      """)
  List<WorkCalendarDayEntity> findActiveByCalendarIds(
      @Param("calendarIds") Collection<String> calendarIds);

  @Override
  @Query("""
      select d
      from WorkCalendarDayEntity d
      where d.deletedAt is null
        and d.calendarId = :calendarId
        and d.calendarDate = :calendarDate
      """)
  Optional<WorkCalendarDayEntity> findActiveByCalendarIdAndDate(
      @Param("calendarId") String calendarId, @Param("calendarDate") LocalDate calendarDate);

  @Override
  @Query("""
      select d
      from WorkCalendarDayEntity d
      where d.deletedAt is null
        and d.calendarId = :calendarId
        and d.calendarDate >= :startDate
        and d.calendarDate <= :endDate
      order by d.calendarDate asc, d.id asc
      """)
  List<WorkCalendarDayEntity> findActiveByCalendarIdAndDateBetween(
      @Param("calendarId") String calendarId,
      @Param("startDate") LocalDate startDate,
      @Param("endDate") LocalDate endDate);

  @Override
  @Modifying
  @Query("""
      update WorkCalendarDayEntity d
      set d.deletedAt = :deletedAt
      where d.deletedAt is null
        and d.calendarId in :calendarIds
      """)
  void softDeleteByCalendarIds(
      @Param("calendarIds") Collection<String> calendarIds,
      @Param("deletedAt") Instant deletedAt);
}
