package org.simplepoint.plugin.rbac.tenant.api.service;

import java.util.List;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.simplepoint.remoting.RemoteContract;

/** Read-only work-calendar snapshot directory consumed by trusted platform services. */
@RemoteContract(name = "saas.work-calendar", version = "1")
public interface WorkCalendarDirectory {

  /**
   * Returns active work calendars visible to {@code tenantId}, merging platform built-in templates
   * with tenant-scoped overrides (same code overrides platform template).
   */
  List<WorkCalendarSnapshot> listActiveCalendars(String tenantId);
}
