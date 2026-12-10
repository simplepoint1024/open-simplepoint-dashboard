package org.simplepoint.plugin.app.form.api.model;

import java.time.Instant;
import java.util.List;

/** Authorized execution progress and field-level evidence for one submission. */
public final class FormExecutionHistory {
  private FormExecutionHistory() {}

  /** Paged list of execution history steps for a submission. */
  public record Page(List<Step> content, long totalElements, int number, int size) {}

  /** Summary of a single recorded execution step. */
  public record Step(
      String id,
      String key,
      String label,
      String kind,
      String state,
      String reason,
      Instant triggeredAt,
      Instant completedAt,
      boolean retry,
      boolean hasChanges) {}

  /** Field-level before-and-after change recorded by a writeback step. */
  public record Change(
      FormExecutionPlan.Target target,
      String rowId,
      String field,
      FormFieldType type,
      org.simplepoint.api.locale.LocalizedText fieldLocalization,
      Object before,
      Object after) {}
}
