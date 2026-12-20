package org.simplepoint.plugin.workflow.api.constants;

/** Stable resource codes used by the workflow service and its frontend. */
public final class WorkflowResourceCodes {

  public static final String DEFINITIONS_VIEW = "workflow.definitions.view";
  public static final String DEFINITIONS_CREATE = "workflow.definitions.create";
  public static final String DEFINITIONS_EDIT = "workflow.definitions.edit";
  public static final String DEFINITIONS_PUBLISH = "workflow.definitions.publish";
  public static final String DEFINITIONS_DELETE = "workflow.definitions.delete";
  public static final String DEFINITIONS_OFFLINE = "workflow.definitions.offline";
  public static final String DEFINITIONS_COPY_VERSION = "workflow.definitions.copy-version";
  public static final String TASKS_HANDLE = "workflow.tasks.handle";
  public static final String TASKS_CLAIM = "workflow.tasks.claim";
  public static final String TASKS_COMPLETE = "workflow.tasks.complete";
  public static final String INSTANCES_PARTICIPATE = "workflow.instances.participate";
  public static final String INSTANCES_VIEW = "workflow.instances.view";
  public static final String INSTANCES_START = "workflow.instances.start";
  public static final String INSTANCES_CANCEL = "workflow.instances.cancel";
  public static final String INSTANCES_DELETE = "workflow.instances.delete";

  public static final String CAN_VIEW_INSTANCES = "hasAuthority('" + INSTANCES_VIEW + "')";
  public static final String CAN_DELETE_INSTANCES =
      CAN_VIEW_INSTANCES + " and hasAuthority('" + INSTANCES_DELETE + "')";

  private WorkflowResourceCodes() {
  }
}
