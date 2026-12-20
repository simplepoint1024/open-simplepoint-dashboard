package org.simplepoint.plugin.scheduler.service;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.simplepoint.core.security.ServiceClientIdentity;
import org.simplepoint.plugin.scheduler.api.model.SchedulePreviewResult;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobUpsertRequest;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobView;
import org.simplepoint.plugin.scheduler.api.model.SchedulerScope;
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;
import org.simplepoint.plugin.scheduler.config.SchedulerProperties;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/** Trusted internal RPC boundary for APP forms and platform modules managing scheduled jobs. */
@Service
@RemoteProvider
public class SchedulerControlPortImpl implements SchedulerControlPort {

  private static final Pattern DEFAULT_TRUSTED_CALLER =
      Pattern.compile(
          "^(?:app-form|simplepoint-service-app|simplepoint-module-app-form(?:-deployment-[0-9a-f]{32})?"
              + "|invoice|simplepoint-service-common|simplepoint-module-invoice(?:-deployment-[0-9a-f]{32})?"
              + "|content|simplepoint-module-content(?:-deployment-[0-9a-f]{32})?)$");

  private final SchedulerJobService jobs;
  private final SchedulerProperties properties;

  /** Creates the RPC provider backed by the scheduler job service. */
  public SchedulerControlPortImpl(
      final SchedulerJobService jobs, final SchedulerProperties properties) {
    this.jobs = jobs;
    this.properties = properties;
  }

  @Override
  public ScheduledJobView upsertManagedJob(final ScheduledJobUpsertRequest request) {
    requireTrustedCaller();
    return jobs.upsertManagedJob(request);
  }

  @Override
  public boolean cancelManagedJob(
      final String tenantId,
      final String sourceModule,
      final String businessKey,
      final String actorId) {
    requireTrustedCaller();
    return jobs.cancelManagedJob(tenantId, sourceModule, businessKey, actorId);
  }

  @Override
  public int cancelManagedJobsByRecord(
      final String tenantId,
      final String sourceModule,
      final String sourceRecordId,
      final String actorId) {
    requireTrustedCaller();
    return jobs.cancelManagedJobsByRecord(tenantId, sourceModule, sourceRecordId, actorId);
  }

  @Override
  public int cancelManagedJobsByBusinessKeyPrefix(
      final String tenantId,
      final String sourceModule,
      final String businessKeyPrefix,
      final String actorId) {
    requireTrustedCaller();
    return jobs.cancelManagedJobsByBusinessKeyPrefix(
        tenantId, sourceModule, businessKeyPrefix, actorId);
  }

  @Override
  public List<ScheduledJobView> listManagedJobs(
      final String tenantId, final String sourceModule, final String sourceRecordId) {
    requireTrustedCaller();
    return jobs.listManagedJobs(tenantId, sourceModule, sourceRecordId);
  }

  @Override
  public SchedulePreviewResult previewSchedule(
      final String tenantId, final ScheduleRuleSpec rule, final int count) {
    requireTrustedCaller();
    SchedulerScope scope =
        tenantId == null || tenantId.isBlank() ? SchedulerScope.PLATFORM : SchedulerScope.TENANT;
    return jobs.previewForScope(scope, tenantId, rule, count);
  }

  private void requireTrustedCaller() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    Set<String> configured = properties.getAllowedCallers();
    if (!configured.isEmpty()) {
      if (!ServiceClientIdentity.allowed(auth, configured)) {
        throw new AccessDeniedException("Caller is not permitted to invoke scheduler control");
      }
      return;
    }
    String clientId =
        ServiceClientIdentity.authenticatedClientId(auth)
            .orElseThrow(
                () ->
                    new AccessDeniedException(
                        "Scheduler control requires an authenticated service client"));
    if (!DEFAULT_TRUSTED_CALLER.matcher(clientId).matches()) {
      throw new AccessDeniedException(
          "Service client is not permitted to invoke scheduler control: " + clientId);
    }
  }
}
