package org.simplepoint.plugin.rbac.tenant.api.repository;

import java.util.List;
import org.simplepoint.api.base.BaseRepository;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarEntity;

/** Repository for platform and tenant work calendars. */
public interface WorkCalendarRepository extends BaseRepository<WorkCalendarEntity, String> {

  /** Returns IDs of active calendars visible to {@code tenantId} (platform templates plus tenant). */
  List<String> findVisibleIdsForTenant(String tenantId);

  /** Returns enabled active calendars visible to {@code tenantId}, platform templates first. */
  List<WorkCalendarEntity> findActiveEnabledForTenant(String tenantId);

  /** Returns enabled active platform calendars ({@code tenantId IS NULL}). */
  List<WorkCalendarEntity> findActiveEnabledPlatform();

  /** Checks whether a non-deleted platform calendar already uses {@code upperCode}. */
  boolean existsPlatformCode(String upperCode, String excludeId);

  /** Checks whether a non-deleted tenant calendar already uses {@code upperCode}. */
  boolean existsTenantCode(String tenantId, String upperCode, String excludeId);
}
