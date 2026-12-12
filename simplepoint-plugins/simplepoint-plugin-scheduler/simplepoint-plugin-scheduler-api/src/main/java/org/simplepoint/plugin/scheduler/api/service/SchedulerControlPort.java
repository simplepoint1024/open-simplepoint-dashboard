package org.simplepoint.plugin.scheduler.api.service;

import java.util.List;
import org.simplepoint.plugin.scheduler.api.model.SchedulePreviewResult;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobUpsertRequest;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobView;
import org.simplepoint.remoting.RemoteContract;

/**
 * Trusted internal contract enabling platform domains (such as APP forms) to upsert, cancel,
 * inspect, and preview managed scheduled jobs inside the unified scheduler center.
 */
@RemoteContract(name = "scheduler.control", version = "1")
public interface SchedulerControlPort {

  /** Creates or updates a managed job idempotently by (tenantId, sourceModule, businessKey). */
  ScheduledJobView upsertManagedJob(ScheduledJobUpsertRequest request);

  /** Cancels an active managed job idempotently by (tenantId, sourceModule, businessKey). */
  boolean cancelManagedJob(
      String tenantId, String sourceModule, String businessKey, String actorId);

  /** Cancels all active/paused managed jobs linked to a deleted business record. */
  int cancelManagedJobsByRecord(
      String tenantId, String sourceModule, String sourceRecordId, String actorId);

  /** Cancels all active/paused managed jobs whose businessKey starts with the given prefix. */
  int cancelManagedJobsByBusinessKeyPrefix(
      String tenantId, String sourceModule, String businessKeyPrefix, String actorId);

  /** Lists managed jobs linked to a specific business record for record-detail status views. */
  List<ScheduledJobView> listManagedJobs(
      String tenantId, String sourceModule, String sourceRecordId);

  /** Computes the next N scheduled instants honoring timezone and WorkCalendar holiday rules. */
  SchedulePreviewResult previewSchedule(String tenantId, ScheduleRuleSpec rule, int count);
}
