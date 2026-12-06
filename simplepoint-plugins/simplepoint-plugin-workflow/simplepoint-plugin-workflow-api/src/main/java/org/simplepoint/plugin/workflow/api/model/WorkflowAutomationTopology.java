package org.simplepoint.plugin.workflow.api.model;

import java.util.List;

/** Published BPMN decision nodes and supported business receipt waits. */
public record WorkflowAutomationTopology(List<Node> approvals, List<Wait> waits) {
  public static final String RECEIPT_MESSAGE = "simplepoint.form-action-completed";

  public WorkflowAutomationTopology {
    approvals = List.copyOf(approvals);
    waits = List.copyOf(waits);
  }

  public record Node(String id, String label) {}

  public record Wait(String id, String label, String approvalNode) {}
}
