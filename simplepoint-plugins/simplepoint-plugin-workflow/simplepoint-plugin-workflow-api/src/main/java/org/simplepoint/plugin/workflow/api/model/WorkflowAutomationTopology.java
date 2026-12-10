package org.simplepoint.plugin.workflow.api.model;

import java.util.List;

/** Published BPMN decision nodes and supported business receipt waits. */
public record WorkflowAutomationTopology(List<Node> approvals, List<Wait> waits) {
  public static final String RECEIPT_MESSAGE = "simplepoint.form-action-completed";

  /** Defensively copies approval and wait lists into immutable collections. */
  public WorkflowAutomationTopology {
    approvals = List.copyOf(approvals);
    waits = List.copyOf(waits);
  }

  /** Published approval node identifier and display label. */
  public record Node(String id, String label) {}

  /** Supported business receipt wait node linked to its triggering approval node. */
  public record Wait(String id, String label, String approvalNode) {}
}
