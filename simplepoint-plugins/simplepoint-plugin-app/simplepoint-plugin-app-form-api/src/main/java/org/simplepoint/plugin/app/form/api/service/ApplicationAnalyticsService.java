package org.simplepoint.plugin.app.form.api.service;

import java.util.List;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics;

/** Tenant-scoped cross-application analytics dashboards with server-authorized evaluation. */
public interface ApplicationAnalyticsService {

  /** Returns server-derived granular capabilities for the active caller. */
  ApplicationAnalytics.AnalyticsCapabilitiesView capabilities();

  /** Lists dashboards visible in the active tenant ordered by sortOrder and updatedAt. */
  List<ApplicationAnalytics.DashboardView> listDashboards();

  /** Returns a single authorized dashboard definition. */
  ApplicationAnalytics.DashboardView getDashboard(String dashboardId);

  /** Creates a new tenant analytics dashboard. */
  ApplicationAnalytics.DashboardView createDashboard(
      ApplicationAnalytics.SaveDashboardCommand command);

  /** Updates an existing tenant analytics dashboard. */
  ApplicationAnalytics.DashboardView updateDashboard(
      String dashboardId, ApplicationAnalytics.SaveDashboardCommand command);

  /** Publishes the dashboard as a managed tenant resource with DataScope discovery descriptor. */
  ApplicationAnalytics.DashboardView publishDashboard(String dashboardId);

  /** Takes the dashboard offline and revokes ordinary role grants under generation fencing. */
  ApplicationAnalytics.DashboardView archiveDashboard(String dashboardId);

  /** Deletes an existing tenant analytics dashboard (offlining any managed resource first). */
  void deleteDashboard(String dashboardId);

  /** Evaluates every widget of the dashboard under the caller's live authorization scope. */
  default ApplicationAnalytics.DashboardEvaluationView evaluateDashboard(String dashboardId) {
    return evaluateDashboard(dashboardId, ApplicationAnalytics.DateRangePreset.ALL);
  }

  /** Evaluates every widget of the dashboard with an optional quick date range preset. */
  ApplicationAnalytics.DashboardEvaluationView evaluateDashboard(
      String dashboardId, ApplicationAnalytics.DateRangePreset dateRange);

  /** Evaluates a single unsaved draft widget specification under the caller's live permissions. */
  ApplicationAnalytics.WidgetResult previewWidget(ApplicationAnalytics.WidgetSpec spec);

  /** Evaluates an unsaved draft dashboard definition under the caller's live permissions. */
  ApplicationAnalytics.DashboardEvaluationView previewDashboard(
      ApplicationAnalytics.DashboardDefinition definition,
      ApplicationAnalytics.DateRangePreset dateRange);

  /** Lists published pages and readable fields authorized for the caller. */
  List<ApplicationAnalytics.AnalyticsTargetPage> listTargets();

  /** Returns custom navigation directory configuration for published dashboards. */
  ApplicationAnalytics.AnalyticsNavigationView getNavigation();

  /** Saves and synchronizes custom navigation directories and placements for published dashboards. */
  ApplicationAnalytics.AnalyticsNavigationView saveNavigation(
      ApplicationAnalytics.SaveAnalyticsNavigationCommand command);

  /** Searches available tenant parent directories for mounting the analytics root menu. */
  List<ApplicationAnalytics.AnalyticsParentDirectoryOptionView> searchParentDirectories(
      String keyword);
}
