package org.simplepoint.app.form.controller;

import java.util.List;
import java.util.Map;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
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

  /** Returns server-derived management capabilities for the analytics cockpit. */
  @GetMapping("/capabilities")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_VIEW_ANALYTICS)
  public Response<Map<String, Boolean>> capabilities() {
    var authorization = AuthorizationContextHolder.getContext();
    boolean admin = AuthorizationScopeGuards.isPlatformAdministrator(authorization);
    boolean canManage =
        admin
            || (authorization != null
                && authorization.getResources() != null
                && authorization
                    .getResources()
                    .contains(ApplicationWorkbenchResources.ANALYTICS_MANAGE));
    return Response.okay(Map.of("canManage", canManage));
  }

  /** Lists dashboards in the active tenant. */
  @GetMapping("/dashboards")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_VIEW_ANALYTICS)
  public Response<List<ApplicationAnalytics.DashboardView>> listDashboards() {
    return Response.okay(analytics.listDashboards());
  }

  /** Creates a new tenant analytics dashboard. */
  @PostMapping("/dashboards")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_MANAGE_ANALYTICS)
  public Response<ApplicationAnalytics.DashboardView> createDashboard(
      @RequestBody ApplicationAnalytics.SaveDashboardCommand command) {
    return Response.okay(analytics.createDashboard(command));
  }

  /** Updates an existing tenant analytics dashboard. */
  @PutMapping("/dashboards/{dashboardId}")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_MANAGE_ANALYTICS)
  public Response<ApplicationAnalytics.DashboardView> updateDashboard(
      @PathVariable("dashboardId") String dashboardId,
      @RequestBody ApplicationAnalytics.SaveDashboardCommand command) {
    return Response.okay(analytics.updateDashboard(dashboardId, command));
  }

  /** Deletes an existing tenant analytics dashboard. */
  @DeleteMapping("/dashboards/{dashboardId}")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_MANAGE_ANALYTICS)
  public Response<Void> deleteDashboard(@PathVariable("dashboardId") String dashboardId) {
    analytics.deleteDashboard(dashboardId);
    return Response.okay();
  }

  /** Evaluates every widget of one dashboard under the caller's live permissions. */
  @PostMapping("/dashboards/{dashboardId}/evaluate")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_VIEW_ANALYTICS)
  public Response<ApplicationAnalytics.DashboardEvaluationView> evaluateDashboard(
      @PathVariable("dashboardId") String dashboardId) {
    return Response.okay(analytics.evaluateDashboard(dashboardId));
  }

  /** Lists published pages and readable fields authorized for the caller. */
  @GetMapping("/targets")
  @PreAuthorize(ApplicationWorkbenchResources.CAN_VIEW_ANALYTICS)
  public Response<List<ApplicationAnalytics.AnalyticsTargetPage>> listTargets() {
    return Response.okay(analytics.listTargets());
  }
}
