package org.simplepoint.scheduler.rest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.rbac.tenant.api.vo.WorkCalendarSnapshot;
import org.simplepoint.plugin.scheduler.api.model.SchedulePreviewResult;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobCommand;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobExecutionView;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobView;
import org.simplepoint.plugin.scheduler.service.SchedulerJobService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST facade for managing platform and tenant scheduled jobs and viewing execution history. */
@RestController
@RequestMapping("/jobs")
public class SchedulerJobController {

  private final SchedulerJobService jobs;
  private final AnnotatedTableSchemaProvider schemas;

  /** Creates the scheduler REST controller bound to the domain service. */
  public SchedulerJobController(final SchedulerJobService jobs) {
    this(jobs, null);
  }

  /** Creates the scheduler REST controller with platform table schema support. */
  @Autowired
  public SchedulerJobController(
      final SchedulerJobService jobs,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.jobs = jobs;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Returns the platform table schema, query capabilities, and authorized actions for jobs. */
  @GetMapping("/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('scheduler.jobs.view')")
  public Response<Map<String, Object>> schema() {
    jobs.resolveWorkspaceScope();
    return Response.okay(
        schemas.schema(ScheduledJobView.class, AuthorizationContextHolder.getContext()));
  }

  /** Returns the platform table schema and query capabilities for job execution history. */
  @GetMapping("/executions/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('scheduler.jobs.view',"
          + " 'scheduler.executions.view')")
  public Response<Map<String, Object>> executionsSchema() {
    jobs.resolveWorkspaceScope();
    return Response.okay(
        schemas.schema(ScheduledJobExecutionView.class, AuthorizationContextHolder.getContext()));
  }

  /** Returns server-derived action capabilities and workspace scope metadata. */
  @GetMapping("/capabilities")
  @PreAuthorize("isAuthenticated()")
  public Response<Map<String, Object>> capabilities() {
    var ws = jobs.resolveWorkspaceScope();
    var ctx = AuthorizationContextHolder.getContext();
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("scope", ws.scope().name());
    result.put("tenantId", ws.tenantId());
    result.put(
        "canView", AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "scheduler.jobs.view"));
    result.put(
        "canCreate", AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "scheduler.jobs.create"));
    result.put(
        "canEdit", AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "scheduler.jobs.edit"));
    result.put(
        "canDelete", AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "scheduler.jobs.delete"));
    result.put(
        "canControl",
        AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "scheduler.jobs.control"));
    result.put(
        "canViewExecutions",
        AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "scheduler.executions.view")
            || AuthorizationScopeGuards.hasEffectiveAuthority(ctx, "scheduler.jobs.view"));
    return Response.okay(result);
  }

  /** Lists scheduled jobs visible to the active platform or organization workspace. */
  @GetMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('scheduler.jobs.view')")
  public Response<Page<ScheduledJobView>> list(
      @RequestParam(required = false) final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.okay(jobs.list(filters, pageable));
  }

  /** Gets one scheduled job by ID within the active workspace boundary. */
  @GetMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('scheduler.jobs.view')")
  public Response<ScheduledJobView> get(@PathVariable("id") final String id) {
    return Response.okay(jobs.get(id));
  }

  /** Creates a new scheduled job in the active workspace. */
  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('scheduler.jobs.create')")
  public Response<ScheduledJobView> create(@RequestBody final ScheduledJobCommand command) {
    return Response.okay(jobs.create(command));
  }

  /** Updates an existing scheduled job and reschedules its pending timer. */
  @PutMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('scheduler.jobs.edit')")
  public Response<ScheduledJobView> update(
      @PathVariable("id") final String id, @RequestBody final ScheduledJobCommand command) {
    return Response.okay(jobs.update(id, command));
  }

  /** Soft-deletes a scheduled job and cancels any pending timer. */
  @DeleteMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('scheduler.jobs.delete')")
  public Response<Map<String, Object>> delete(@PathVariable("id") final String id) {
    jobs.delete(id);
    return Response.okay(Map.of("deleted", true, "id", id));
  }

  /** Pauses an active scheduled job. */
  @PostMapping("/{id}/pause")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('scheduler.jobs.control')")
  public Response<ScheduledJobView> pause(@PathVariable("id") final String id) {
    return Response.okay(jobs.pause(id));
  }

  /** Resumes a paused or circuit-open scheduled job. */
  @PostMapping("/{id}/resume")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('scheduler.jobs.control')")
  public Response<ScheduledJobView> resume(@PathVariable("id") final String id) {
    return Response.okay(jobs.resume(id));
  }

  /** Triggers one immediate manual execution of the scheduled job. */
  @PostMapping("/{id}/trigger")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('scheduler.jobs.control')")
  public Response<ScheduledJobView> triggerNow(@PathVariable("id") final String id) {
    return Response.okay(jobs.triggerNow(id));
  }

  /** Lists durable execution history entries for one scheduled job. */
  @GetMapping("/{id}/executions")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('scheduler.jobs.view',"
          + " 'scheduler.executions.view')")
  public Response<Page<ScheduledJobExecutionView>> executions(
      @PathVariable("id") final String id,
      @RequestParam(required = false) final Map<String, String> filters,
      @PageableDefault(size = TablePagination.DEFAULT_PAGE_SIZE) final Pageable pageable) {
    return Response.okay(jobs.executions(id, filters, pageable));
  }

  /** Preview request DTO carrying a schedule rule and desired preview count. */
  public record PreviewRequest(ScheduleRuleSpec schedule, Integer count) {}

  /** Previews the next N scheduled fire instants honoring timezone and WorkCalendar rules. */
  @PostMapping("/preview")
  @PreAuthorize("isAuthenticated()")
  public Response<SchedulePreviewResult> preview(@RequestBody final PreviewRequest request) {
    int count = request == null || request.count() == null ? 5 : request.count();
    return Response.okay(
        jobs.previewForCurrentWorkspace(request == null ? null : request.schedule(), count));
  }

  /** Lists active platform and tenant WorkCalendars available to schedule rules. */
  @GetMapping("/calendars")
  @PreAuthorize("isAuthenticated()")
  public Response<List<WorkCalendarSnapshot>> calendars() {
    return Response.okay(jobs.listWorkspaceCalendars());
  }
}
