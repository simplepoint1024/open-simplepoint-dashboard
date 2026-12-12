package org.simplepoint.plugin.rbac.tenant.repository;

import java.util.List;
import org.simplepoint.data.jpa.base.BaseRepository;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarEntity;
import org.simplepoint.plugin.rbac.tenant.api.repository.WorkCalendarRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** JPA repository for work calendars. */
@Repository
public interface JpaWorkCalendarRepository
    extends BaseRepository<WorkCalendarEntity, String>, WorkCalendarRepository {

  @Override
  @Query("""
      select c.id
      from WorkCalendarEntity c
      where c.deletedAt is null
        and (c.tenantId is null or c.tenantId = :tenantId)
      """)
  List<String> findVisibleIdsForTenant(@Param("tenantId") String tenantId);

  @Override
  @Query("""
      select c
      from WorkCalendarEntity c
      where c.deletedAt is null
        and coalesce(c.enabled, true) = true
        and (c.tenantId is null or c.tenantId = :tenantId)
      order by case when c.tenantId is null then 0 else 1 end,
        coalesce(c.sort, 2147483647),
        c.code
      """)
  List<WorkCalendarEntity> findActiveEnabledForTenant(@Param("tenantId") String tenantId);

  @Override
  @Query("""
      select c
      from WorkCalendarEntity c
      where c.deletedAt is null
        and coalesce(c.enabled, true) = true
        and c.tenantId is null
      order by coalesce(c.sort, 2147483647), c.code
      """)
  List<WorkCalendarEntity> findActiveEnabledPlatform();

  @Override
  @Query("""
      select case when count(c) > 0 then true else false end
      from WorkCalendarEntity c
      where c.deletedAt is null
        and c.tenantId is null
        and upper(c.code) = :upperCode
        and (:excludeId is null or c.id <> :excludeId)
      """)
  boolean existsPlatformCode(
      @Param("upperCode") String upperCode, @Param("excludeId") String excludeId);

  @Override
  @Query("""
      select case when count(c) > 0 then true else false end
      from WorkCalendarEntity c
      where c.deletedAt is null
        and c.tenantId = :tenantId
        and upper(c.code) = :upperCode
        and (:excludeId is null or c.id <> :excludeId)
      """)
  boolean existsTenantCode(
      @Param("tenantId") String tenantId,
      @Param("upperCode") String upperCode,
      @Param("excludeId") String excludeId);
}
