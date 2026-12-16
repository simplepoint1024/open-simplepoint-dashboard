package org.simplepoint.app.form.controller;

import java.util.List;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics;
import org.simplepoint.plugin.app.form.api.service.ApplicationAnalyticsService;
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

/** Cross-application analytics dashboard endpoints; mounted under /app/analytics. */
@RestController
@RequestMapping("/analytics")
public class ApplicationAnalyticsController {
  private final ApplicationAnalyticsService analytics;

  /** Creates the analytics HTTP controller. */
  public ApplicationAnalyticsController(ApplicationAnalyticsService analytics) {
    this.analytics = analytics;
  }

  /** Returns server-derived fine-grained capabilities for the analytics cockpit. */
  @GetMapping("/capabilities")
  @PreAuthorize("isAuthenticated()")
  public Response<ApplicationAnalytics.AnalyticsCapabilitiesView> capabilities() {
    return Response.okay(analytics.capabilities());
  }

  /** Lists authorized dashboards in the active tenant. */
  @GetMapping("/dashboards")
  @PreAuthorize("isAuthenticated()")
  public Response<List<ApplicationAnalytics.DashboardView>> listDashboards() {
    return Response.okay(analytics.listDashboards());
  }

  /** Loads one authorized dashboard definition (supports standalone /app/analytics/view/:id). */
  @GetMapping("/dashboards/{dashboardId}")
  @PreAuthorize("isAuthenticated()")
  public Response<ApplicationAnalytics.DashboardView> getDashboard(
      @PathVariable("dashboardId") String dashboardId) {
    return Response.okay(analytics.getDashboard(dashboardId));
  }

  /** Creates a new tenant analytics dashboard. */
  @PostMapping("/dashboards")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_CREATE_ANALYTICS)
  public Response<ApplicationAnalytics.DashboardView> createDashboard(
      @RequestBody ApplicationAnalytics.SaveDashboardCommand command) {
    return Response.okay(analytics.createDashboard(command));
  }

  /** Updates an existing tenant analytics dashboard. */
  @PutMapping("/dashboards/{dashboardId}")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_EDIT_ANALYTICS)
  public Response<ApplicationAnalytics.DashboardView> updateDashboard(
      @PathVariable("dashboardId") String dashboardId,
      @RequestBody ApplicationAnalytics.SaveDashboardCommand command) {
    return Response.okay(analytics.updateDashboard(dashboardId, command));
  }

  /** Publishes an analytics dashboard as a managed resource with DataScope discovery metadata. */
  @PostMapping("/dashboards/{dashboardId}/publish")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_PUBLISH_ANALYTICS)
  public Response<ApplicationAnalytics.DashboardView> publishDashboard(
      @PathVariable("dashboardId") String dashboardId) {
    return Response.okay(analytics.publishDashboard(dashboardId));
  }

  /** Archives/offlines a published analytics dashboard and revokes ordinary role grants. */
  @PostMapping("/dashboards/{dashboardId}/archive")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_PUBLISH_ANALYTICS)
  public Response<ApplicationAnalytics.DashboardView> archiveDashboard(
      @PathVariable("dashboardId") String dashboardId) {
    return Response.okay(analytics.archiveDashboard(dashboardId));
  }

  /** Deletes an existing tenant analytics dashboard. */
  @DeleteMapping("/dashboards/{dashboardId}")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_DELETE_ANALYTICS)
  public Response<Void> deleteDashboard(@PathVariable("dashboardId") String dashboardId) {
    analytics.deleteDashboard(dashboardId);
    return Response.okay();
  }

  /** Evaluates every widget of one dashboard under the caller's live permissions and DataScope. */
  @PostMapping("/dashboards/{dashboardId}/evaluate")
  @PreAuthorize("isAuthenticated()")
  public Response<ApplicationAnalytics.DashboardEvaluationView> evaluateDashboard(
      @PathVariable("dashboardId") String dashboardId,
      @RequestBody(required = false) ApplicationAnalytics.EvaluateDashboardRequest request) {
    ApplicationAnalytics.DateRangePreset range =
        request == null ? ApplicationAnalytics.DateRangePreset.ALL : request.dateRange();
    return Response.okay(analytics.evaluateDashboard(dashboardId, range));
  }

  /** Evaluates a single unsaved draft widget under the caller's live permissions. */
  @PostMapping("/widgets/preview")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_PREVIEW_ANALYTICS)
  public Response<ApplicationAnalytics.WidgetResult> previewWidget(
      @RequestBody ApplicationAnalytics.WidgetSpec spec) {
    return Response.okay(analytics.previewWidget(spec));
  }

  /** Evaluates an unsaved draft dashboard definition under the caller's live permissions. */
  @PostMapping("/dashboards/preview")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_PREVIEW_ANALYTICS)
  public Response<ApplicationAnalytics.DashboardEvaluationView> previewDashboard(
      @RequestBody ApplicationAnalytics.DashboardDefinition definition) {
    return Response.okay(
        analytics.previewDashboard(definition, ApplicationAnalytics.DateRangePreset.ALL));
  }

  /** Lists published pages and readable fields authorized for the caller. */
  @GetMapping("/targets")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_VIEW_ANALYTICS)
  public Response<List<ApplicationAnalytics.AnalyticsTargetPage>> listTargets() {
    return Response.okay(analytics.listTargets());
  }

  /** Returns custom navigation directory configuration for analytics dashboards. */
  @GetMapping("/navigation")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_NAVIGATE_ANALYTICS)
  public Response<ApplicationAnalytics.AnalyticsNavigationView> getNavigation() {
    return Response.okay(analytics.getNavigation());
  }

  /** Saves custom navigation directories and synchronizes managed dashboard menu placements. */
  @PutMapping("/navigation")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_NAVIGATE_ANALYTICS)
  public Response<ApplicationAnalytics.AnalyticsNavigationView> saveNavigation(
      @RequestBody ApplicationAnalytics.SaveAnalyticsNavigationCommand command) {
    return Response.okay(analytics.saveNavigation(command));
  }

  /** Searches available parent directories in tenant navigation for mounting analytics root. */
  @GetMapping("/navigation/directories")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_NAVIGATE_ANALYTICS)
  public Response<List<ApplicationAnalytics.AnalyticsParentDirectoryOptionView>>
      searchParentDirectories(@RequestParam(name = "keyword", required = false) String keyword) {
    return Response.okay(analytics.searchParentDirectories(keyword));
  }
}
