package org.simplepoint.plugin.app.form.api.model;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** A bounded graph of local business operations bound to one published approval rule. */
public record FormExecutionPlan(List<Step> steps) {
  /** Validates step uniqueness, dependency graph acyclicity, and external receipt ordering. */
  public FormExecutionPlan {
    steps = List.copyOf(steps);
    if (steps.isEmpty() || steps.size() > 24) {
      throw new IllegalArgumentException("An execution plan requires one to twenty-four steps");
    }
    Map<String, Step> byKey = new HashMap<>();
    for (Step step : steps) {
      if (byKey.putIfAbsent(step.key(), step) != null) {
        throw new IllegalArgumentException("Execution step keys must be unique");
      }
    }
    Set<String> completionNodes = new HashSet<>();
    for (Step step : steps) {
      Step root = root(step, byKey);
      if (step.resumeNode() != null
          && (root.trigger().kind() != TriggerKind.APPROVAL_NODE
              || root.trigger().reference().equals(step.resumeNode())
              || !completionNodes.add(step.resumeNode()))) {
        throw new IllegalArgumentException(
            "A workflow wait requires one signal from an earlier approval node");
      }
      if (step.writeback() != null
          && step.writeback().assignments().stream()
              .anyMatch(item -> item.value().receipt() == ReceiptField.OUTPUT)) {
        var prior = byKey.get(step.trigger().reference());
        if (prior == null
            || prior.action() == null
            || prior.action().action() != FormExecutionRule.Action.REQUEST_EXTERNAL_RESULT) {
          throw new IllegalArgumentException(
              "Named receipt outputs require an external action as the preceding step");
        }
      }
    }
  }

  private static Step root(Step step, Map<String, Step> byKey) {
    Set<String> seen = new HashSet<>();
    while (step.trigger().receipt()) {
      if (!seen.add(step.key())) {
        throw new IllegalArgumentException("Execution steps form a cycle");
      }
      step = byKey.get(step.trigger().reference());
      if (step == null) {
        throw new IllegalArgumentException("An execution dependency does not exist");
      }
    }
    return step;
  }

  /** Event or step outcome that triggers an execution plan step. */
  public enum TriggerKind {
    APPROVED,
    REJECTED,
    WITHDRAWN,
    APPROVAL_NODE,
    STEP_SUCCEEDED,
    STEP_FAILED
  }

  /** A root business fact or the confirmed result of a preceding step. */
  public record Trigger(TriggerKind kind, String reference) {
    /** Validates the trigger kind and its corresponding reference format. */
    public Trigger {
      Objects.requireNonNull(kind, "kind");
      switch (kind) {
        case APPROVAL_NODE -> node(reference);
        case STEP_SUCCEEDED, STEP_FAILED -> identity(reference);
        case APPROVED, REJECTED, WITHDRAWN -> {
          if (reference != null) {
            throw new IllegalArgumentException("Unexpected trigger reference");
          }
        }
        default -> throw new IllegalStateException("Unexpected trigger kind: " + kind);
      }
    }

    /** Returns whether this trigger depends on the receipt of a preceding step. */
    public boolean receipt() {
      return kind == TriggerKind.STEP_SUCCEEDED || kind == TriggerKind.STEP_FAILED;
    }
  }

  /** Each step owns one existing domain action or one aggregate field update. */
  public record Step(
      String key,
      String label,
      Trigger trigger,
      FormExecutionRule.Spec action,
      Writeback writeback,
      String resumeNode) {
    /** Validates the step key, label, operation exclusivity, and receipt dependencies. */
    public Step {
      identity(key);
      Objects.requireNonNull(trigger, "trigger");
      if (label == null
          || label.isBlank()
          || label.length() > 120
          || (action == null) == (writeback == null)
          || action != null
              && (action.plan() != null || action.action() == FormExecutionRule.Action.NONE)) {
        throw new IllegalArgumentException("An execution step requires a label and one operation");
      }
      if (resumeNode != null) {
        node(resumeNode);
      }
      if (writeback != null
          && !trigger.receipt()
          && writeback.assignments().stream()
              .anyMatch(item -> item.value().source() == Source.RECEIPT)) {
        throw new IllegalArgumentException(
            "Receipt mappings require a preceding business operation");
      }
    }
  }

  /** Strategy for handling concurrent edits during an automated writeback. */
  public enum ConflictPolicy {
    PROTECT_FIELDS,
    REQUIRE_VERSION
  }

  /** All assignments update one original record and its owned detail rows atomically. */
  public record Writeback(
      FormCondition condition, ConflictPolicy conflict, List<Assignment> assignments) {
    /** Validates conflict policy and enforces unique, bounded writeback assignments. */
    public Writeback {
      Objects.requireNonNull(conflict, "conflict");
      assignments = List.copyOf(assignments);
      if (assignments.isEmpty()
          || assignments.size() > 64
          || assignments.stream().map(Assignment::target).distinct().count()
              != assignments.size()) {
        throw new IllegalArgumentException(
            "Writeback requires unique targets and at most sixty-four assignments");
      }
    }
  }

  /** Target field on the main form or an owned detail table. */
  public record Target(String detailId, String fieldId) {
    /** Validates optional detail identifier and required field identifier. */
    public Target {
      if (detailId != null) {
        identity(detailId);
      }
      identity(fieldId);
    }
  }

  /** Pairing of a writeback target field with its computed value source. */
  public record Assignment(Target target, Value value) {
    /** Requires both target and value source to be non-null. */
    public Assignment {
      Objects.requireNonNull(target, "target");
      Objects.requireNonNull(value, "value");
    }
  }

  /** Origin from which a writeback assignment derives its value. */
  public enum Source {
    CONSTANT,
    SNAPSHOT,
    DECISION,
    DECIDED_AT,
    CALCULATION,
    RECEIPT
  }

  /** Field extracted from a preceding step receipt. */
  public enum ReceiptField {
    OPERATION_ID,
    RECORD_ID,
    RESULT,
    REASON,
    COMPLETED_AT,
    OUTPUT
  }

  /** A structured value source with exactly the parameters used by its declared kind. */
  public record Value(
      Source source,
      FormValue constant,
      Target snapshot,
      FormCalculation calculation,
      ReceiptField receipt,
      String output) {
    /** Creates a value source without a named external receipt output key. */
    public Value(
        Source source,
        FormValue constant,
        Target snapshot,
        FormCalculation calculation,
        ReceiptField receipt) {
      this(source, constant, snapshot, calculation, receipt, null);
    }

    /** Validates that exactly the parameters required by the declared source are present. */
    public Value {
      Objects.requireNonNull(source, "source");
      if ((source == Source.CONSTANT) != (constant != null)
          || (source == Source.SNAPSHOT) != (snapshot != null)
          || (source == Source.CALCULATION) != (calculation != null)
          || (source == Source.RECEIPT) != (receipt != null)
          || (receipt == ReceiptField.OUTPUT) != (output != null)) {
        throw new IllegalArgumentException("Invalid writeback value source");
      }
      if (output != null) {
        identity(output);
      }
    }
  }

  private static void identity(String value) {
    if (value == null || !value.matches("[A-Za-z0-9_-]{1,64}")) {
      throw new IllegalArgumentException("Invalid execution or form identity");
    }
  }

  private static void node(String value) {
    if (value == null || !value.matches("[A-Za-z0-9_.:-]{1,128}")) {
      throw new IllegalArgumentException("Invalid workflow node identity");
    }
  }
}
