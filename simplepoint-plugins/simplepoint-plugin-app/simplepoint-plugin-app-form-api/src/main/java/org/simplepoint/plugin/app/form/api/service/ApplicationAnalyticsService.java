package org.simplepoint.plugin.app.form.api.service;

import java.util.List;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics;

/** Tenant-scoped cross-application analytics dashboards with server-authorized evaluation. */
public interface ApplicationAnalyticsService {

  /** Lists dashboards visible in the active tenant ordered by sortOrder and updatedAt. */
  List<ApplicationAnalytics.DashboardView> listDashboards();

  /** Creates a new tenant analytics dashboard. */
  ApplicationAnalytics.DashboardView createDashboard(
      ApplicationAnalytics.SaveDashboardCommand command);

  /** Updates an existing tenant analytics dashboard. */
  ApplicationAnalytics.DashboardView updateDashboard(
      String dashboardId, ApplicationAnalytics.SaveDashboardCommand command);

  /** Deletes an existing tenant analytics dashboard. */
  void deleteDashboard(String dashboardId);

  /** Evaluates every widget of the dashboard under the caller's live authorization scope. */
  ApplicationAnalytics.DashboardEvaluationView evaluateDashboard(String dashboardId);

  /** Lists published pages and readable fields authorized for the caller. */
  List<ApplicationAnalytics.AnalyticsTargetPage> listTargets();
}
