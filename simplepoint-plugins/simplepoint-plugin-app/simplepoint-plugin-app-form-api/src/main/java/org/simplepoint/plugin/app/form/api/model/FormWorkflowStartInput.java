package org.simplepoint.plugin.app.form.api.model;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Prepared input read by the authenticated workflow module for one durable submission. */
public record FormWorkflowStartInput(
    String definitionId,
    String previousInstanceId,
    String actorId,
    String title,
    Map<String, Object> variables,
    List<String> ccUserIds,
    boolean administrator,
    Set<String> resources,
    Set<String> roles,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
        List<String> automationNodes,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
        List<String> completionWaits) {

  /** Creates workflow start input without automation or completion-wait nodes. */
  public FormWorkflowStartInput(
      String definitionId,
      String previousInstanceId,
      String actorId,
      String title,
      Map<String, Object> variables,
      List<String> ccUserIds,
      boolean administrator,
      Set<String> resources,
      Set<String> roles) {
    this(
        definitionId,
        previousInstanceId,
        actorId,
        title,
        variables,
        ccUserIds,
        administrator,
        resources,
        roles,
        List.of(),
        List.of());
  }

  /** Normalizes and validates automation and completion-wait node lists. */
  public FormWorkflowStartInput {
    automationNodes = automationNodes == null ? List.of() : List.copyOf(automationNodes);
    completionWaits = completionWaits == null ? List.of() : List.copyOf(completionWaits);
    if (!nodes(automationNodes) || !nodes(completionWaits)) {
      throw new IllegalArgumentException("Invalid approval automation nodes");
    }
  }

  private static boolean nodes(List<String> values) {
    return values.size() <= 24
        && values.stream().distinct().count() == values.size()
        && values.stream().allMatch(node -> node.matches("[A-Za-z0-9_.:-]{1,128}"));
  }
}
