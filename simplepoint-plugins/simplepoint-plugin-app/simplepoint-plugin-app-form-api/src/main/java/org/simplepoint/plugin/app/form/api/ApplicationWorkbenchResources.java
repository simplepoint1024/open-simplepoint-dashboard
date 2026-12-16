package org.simplepoint.plugin.app.form.api;

/** Stable resource codes shared by workbench capabilities and the HTTP authorization boundary. */
public final class ApplicationWorkbenchResources {
  public static final String VIEW = "app.workbench.view";
  public static final String CREATE_APPLICATION = "app.workbench.apps.create";
  public static final String CREATE_PAGE = "app.workbench.pages.create";
  public static final String CREATE_FORM = "app.workbench.forms.create";
  public static final String EDIT_FORM = "app.workbench.forms.edit";
  public static final String PUBLISH_FORM = "app.workbench.forms.publish";
  public static final String DELETE_APPLICATION = "app.workbench.apps.delete";
  public static final String DELETE_PAGE = "app.workbench.pages.delete";
  public static final String DELETE_FORM = "app.workbench.forms.delete";
  public static final String ANALYTICS_VIEW = "app.analytics.view";
  public static final String ANALYTICS_MANAGE = "app.analytics.manage";
  public static final String ANALYTICS_CREATE = "app.analytics.create";
  public static final String ANALYTICS_EDIT = "app.analytics.edit";
  public static final String ANALYTICS_DELETE = "app.analytics.delete";
  public static final String ANALYTICS_PUBLISH = "app.analytics.publish";
  public static final String ANALYTICS_NAVIGATION = "app.analytics.navigation";
  public static final String ANALYTICS_HOST = "app.analytics.host";

  public static final String CAN_VIEW = "hasAuthority('" + VIEW + "')";
  public static final String CAN_VIEW_ANALYTICS =
      "hasRole('Administrator') or hasAuthority('"
          + ANALYTICS_VIEW
          + "') or hasAuthority('"
          + ANALYTICS_MANAGE
          + "')";
  public static final String CAN_MANAGE_ANALYTICS =
      "hasRole('Administrator') or hasAuthority('" + ANALYTICS_MANAGE + "')";
  public static final String CAN_CREATE_ANALYTICS =
      "hasRole('Administrator') or hasAuthority('"
          + ANALYTICS_MANAGE
          + "') or hasAuthority('"
          + ANALYTICS_CREATE
          + "')";
  public static final String CAN_EDIT_ANALYTICS =
      "hasRole('Administrator') or hasAuthority('"
          + ANALYTICS_MANAGE
          + "') or hasAuthority('"
          + ANALYTICS_EDIT
          + "')";
  public static final String CAN_DELETE_ANALYTICS =
      "hasRole('Administrator') or hasAuthority('"
          + ANALYTICS_MANAGE
          + "') or hasAuthority('"
          + ANALYTICS_DELETE
          + "')";
  public static final String CAN_PUBLISH_ANALYTICS =
      "hasRole('Administrator') or hasAuthority('"
          + ANALYTICS_MANAGE
          + "') or hasAuthority('"
          + ANALYTICS_PUBLISH
          + "')";
  public static final String CAN_NAVIGATE_ANALYTICS =
      "hasRole('Administrator') or hasAuthority('"
          + ANALYTICS_MANAGE
          + "') or hasAuthority('"
          + ANALYTICS_NAVIGATION
          + "')";
  public static final String CAN_PREVIEW_ANALYTICS =
      "hasRole('Administrator') or hasAuthority('"
          + ANALYTICS_MANAGE
          + "') or hasAuthority('"
          + ANALYTICS_CREATE
          + "') or hasAuthority('"
          + ANALYTICS_EDIT
          + "')";
  public static final String CAN_CREATE_APPLICATION = "hasAuthority('" + CREATE_APPLICATION + "')";
  public static final String CAN_CREATE_PAGE = "hasAuthority('" + CREATE_PAGE + "')";
  public static final String CAN_CREATE_FORM = "hasAuthority('" + CREATE_FORM + "')";
  public static final String CAN_EDIT_FORM = "hasAuthority('" + EDIT_FORM + "')";
  public static final String CAN_PUBLISH_FORM = "hasAuthority('" + PUBLISH_FORM + "')";
  public static final String CAN_DELETE_APPLICATION =
      CAN_VIEW + " and hasAuthority('" + DELETE_APPLICATION + "')";
  public static final String CAN_DELETE_PAGE =
      CAN_VIEW + " and hasAuthority('" + DELETE_PAGE + "')";
  public static final String CAN_DELETE_FORM =
      CAN_VIEW + " and hasAuthority('" + DELETE_FORM + "')";
  public static final String CAN_IMPORT_APPLICATION =
      CAN_VIEW
          + " and "
          + CAN_CREATE_APPLICATION
          + " and "
          + CAN_CREATE_PAGE
          + " and "
          + CAN_CREATE_FORM
          + " and "
          + CAN_EDIT_FORM;

  private ApplicationWorkbenchResources() {}
}
