package org.simplepoint.plugin.app.form.api.model;

/** Effective page action capabilities derived from platform authorization and active workflow bindings. */
public record ApplicationFormRuntimeCapabilities(
    boolean canCreate,
    boolean canEdit,
    boolean canDelete,
    boolean canStartProcess,
    boolean workflowBound,
    boolean canViewProcessHistory
) {
  /** Legacy 4-argument constructor for callers that only specify authorization flags. */
  public ApplicationFormRuntimeCapabilities(
      boolean canCreate,
      boolean canEdit,
      boolean canDelete,
      boolean canStartProcess
  ) {
    this(canCreate, canEdit, canDelete, canStartProcess, canStartProcess, canStartProcess);
  }
}
