package org.simplepoint.plugin.rbac.tenant.api.vo;

import java.time.LocalDate;

/** Single day entry for bulk holiday/workday schedule import. */
public record WorkCalendarDayImportItem(
    LocalDate calendarDate, String dayType, String name, String remark) {}
