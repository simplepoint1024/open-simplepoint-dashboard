package org.simplepoint.plugin.workflow.api.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Administrative batch selection and progress. */
public final class WorkflowHistoryRemoval {
  private WorkflowHistoryRemoval() {}

  /** Completed process instance identifier paired with its terminal timestamp. */
  public record Member(String id, Instant endedAt) {}

  /** Batch history removal request containing the batch identifier and target instances. */
  public record Request(UUID id, List<Member> instances) {}

  /** Current completion counts for an administrative history removal batch. */
  public record Progress(UUID id, int total, int completed) {}
}
