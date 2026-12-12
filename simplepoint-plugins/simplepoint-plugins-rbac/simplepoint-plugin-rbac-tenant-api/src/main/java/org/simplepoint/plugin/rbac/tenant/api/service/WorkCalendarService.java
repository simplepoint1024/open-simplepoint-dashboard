package org.simplepoint.plugin.rbac.tenant.api.service;

import java.util.List;
import org.simplepoint.api.base.BaseService;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarEntity;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarDayImportItem;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarOptionVo;

/** Service for managing platform templates and tenant-scoped work calendars. */
public interface WorkCalendarService extends BaseService<WorkCalendarEntity, String> {

  /** Lists effective enabled work calendars visible to the active context (tenant overrides platform). */
  List<WorkCalendarOptionVo> options();

  /**
   * Clones a visible platform template into the active tenant keeping the same calendar code so
   * existing formulas automatically pick up tenant-specific overrides.
   */
  WorkCalendarEntity copyToTenant(String calendarId);

  /**
   * Bulk imports holiday and make-up workday entries into an editable calendar.
   *
   * @return number of upserted entries
   */
  int importDays(String calendarId, List<WorkCalendarDayImportItem> items, boolean replaceYear);
}
