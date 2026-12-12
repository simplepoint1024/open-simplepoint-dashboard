package org.simplepoint.plugin.rbac.tenant.api.vo;

import java.util.List;

/** Request body for bulk importing holiday and make-up workday overrides into a calendar. */
public record WorkCalendarDayImportRequest(
    List<WorkCalendarDayImportItem> items, boolean replaceYear) {}
