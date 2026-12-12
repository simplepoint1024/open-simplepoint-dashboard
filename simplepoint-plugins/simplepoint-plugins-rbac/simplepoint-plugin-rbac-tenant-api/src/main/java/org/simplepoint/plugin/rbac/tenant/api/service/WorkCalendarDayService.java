package org.simplepoint.plugin.rbac.tenant.api.service;

import java.util.Map;
import org.simplepoint.api.base.BaseService;
import org.simplepoint.plugin.rbac.tenant.api.entity.WorkCalendarDayEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Service for managing holiday and make-up workday override entries of a work calendar. */
public interface WorkCalendarDayService extends BaseService<WorkCalendarDayEntity, String> {

  /** Pages day overrides inside a visible work calendar, defaulting to chronological date order. */
  Page<WorkCalendarDayEntity> limitInCalendar(
      String calendarId, Map<String, String> filters, Pageable pageable);
}
