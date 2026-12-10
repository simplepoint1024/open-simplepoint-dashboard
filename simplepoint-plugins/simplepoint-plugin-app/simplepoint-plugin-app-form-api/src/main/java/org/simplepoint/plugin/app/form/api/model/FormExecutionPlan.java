package org.simplepoint.plugin.app.form.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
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
    Boolean recordLifecycleMode = null;
    for (Step step : steps) {
      Step root = root(step, byKey);
      boolean isRecordRoot = root.trigger().recordLifecycle();
      if (recordLifecycleMode == null) {
        recordLifecycleMode = isRecordRoot;
      } else if (recordLifecycleMode != isRecordRoot) {
        throw new IllegalArgumentException(
            "An execution plan cannot mix workflow triggers and record lifecycle triggers");
      }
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

  /** Returns whether this execution plan is triggered by record lifecycle events. */
  public boolean recordLifecyclePlan() {
    Map<String, Step> byKey = new HashMap<>();
    for (Step step : steps) {
      byKey.put(step.key(), step);
    }
    return root(steps.getFirst(), byKey).trigger().recordLifecycle();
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
    RECORD_CREATED,
    RECORD_UPDATED,
    RECORD_SUBMITTED,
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
        case APPROVED, REJECTED, WITHDRAWN, RECORD_CREATED, RECORD_UPDATED, RECORD_SUBMITTED -> {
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

    /** Returns whether this trigger fires directly on a record lifecycle event. */
    public boolean recordLifecycle() {
      return kind == TriggerKind.RECORD_CREATED
          || kind == TriggerKind.RECORD_UPDATED
          || kind == TriggerKind.RECORD_SUBMITTED;
    }
  }

  /** Recipient resolution strategy for a built-in in-app notification step. */
  public enum NotificationRecipientMode {
    SUBMITTER,
    USER_FIELD,
    STATIC_USERS
  }

  /** Configuration for delivering a tenant-scoped in-app notification to target users. */
  public record NotificationSpec(
      FormCondition condition,
      NotificationRecipientMode recipientMode,
      @JsonInclude(JsonInclude.Include.NON_NULL) String userFieldId,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> userIds,
      String titleTemplate,
      String contentTemplate,
      @JsonInclude(JsonInclude.Include.NON_NULL) String priority) {
    private static final Set<String> PRIORITIES = Set.of("LOW", "NORMAL", "HIGH", "URGENT");

    /** Validates recipient targeting, templates, and priority bounds. */
    public NotificationSpec {
      Objects.requireNonNull(recipientMode, "recipientMode");
      userIds = userIds == null ? List.of() : List.copyOf(userIds);
      switch (recipientMode) {
        case SUBMITTER -> {
          if (userFieldId != null || !userIds.isEmpty()) {
            throw new IllegalArgumentException(
                "Submitter notifications cannot declare extra recipient fields or users");
          }
        }
        case USER_FIELD -> {
          identity(userFieldId);
          if (!userIds.isEmpty()) {
            throw new IllegalArgumentException(
                "Field-based notifications cannot combine static user identifiers");
          }
        }
        case STATIC_USERS -> {
          if (userFieldId != null || userIds.isEmpty() || userIds.size() > 20) {
            throw new IllegalArgumentException(
                "Static notifications require one to twenty recipient user identifiers");
          }
          var unique = new HashSet<String>();
          for (String userId : userIds) {
            if (userId == null
                || userId.isBlank()
                || userId.length() > 64
                || !unique.add(userId.trim())) {
              throw new IllegalArgumentException("Invalid notification recipient user identifier");
            }
          }
          userIds = userIds.stream().map(String::trim).toList();
        }
        default -> throw new IllegalStateException("Unexpected recipient mode: " + recipientMode);
      }
      if (titleTemplate == null
          || titleTemplate.isBlank()
          || titleTemplate.length() > 200
          || contentTemplate == null
          || contentTemplate.isBlank()
          || contentTemplate.length() > 2000) {
        throw new IllegalArgumentException(
            "Notification title and content templates must be non-blank and bounded");
      }
      if (priority != null && !PRIORITIES.contains(priority)) {
        throw new IllegalArgumentException("Unsupported notification priority");
      }
    }

    /** Returns the effective priority name, defaulting to NORMAL. */
    public String effectivePriority() {
      return priority == null ? "NORMAL" : priority;
    }
  }

  /** Each step owns one domain action, one field writeback, or one in-app notification. */
  public record Step(
      String key,
      String label,
      Trigger trigger,
      FormExecutionRule.Spec action,
      Writeback writeback,
      String resumeNode,
      @JsonInclude(JsonInclude.Include.NON_NULL) NotificationSpec notification) {
    /** Creates an execution step without a notification operation. */
    public Step(
        String key,
        String label,
        Trigger trigger,
        FormExecutionRule.Spec action,
        Writeback writeback,
        String resumeNode) {
      this(key, label, trigger, action, writeback, resumeNode, null);
    }

    /** Validates the step key, label, operation exclusivity, and receipt dependencies. */
    public Step {
      identity(key);
      Objects.requireNonNull(trigger, "trigger");
      int operations =
          (action != null ? 1 : 0) + (writeback != null ? 1 : 0) + (notification != null ? 1 : 0);
      if (label == null
          || label.isBlank()
          || label.length() > 120
          || operations != 1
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

  /** Mode describing how a computed value is applied to a target writeback field. */
  public enum WriteMode {
    SET,
    ADD,
    SUBTRACT
  }

  /** Linked target form page resolved from an active root reference relation on the source form. */
  public record RelatedTarget(
      String relationId,
      String sourceFieldId,
      String targetApplicationId,
      String targetPageId,
      String targetFormId,
      int targetFormVersion) {
    /** Validates relation, source field, and target page/form version identities. */
    public RelatedTarget {
      identity(relationId);
      identity(sourceFieldId);
      resourceIdentity(targetApplicationId);
      resourceIdentity(targetPageId);
      resourceIdentity(targetFormId);
      if (targetFormVersion < 1) {
        throw new IllegalArgumentException("Related writeback target requires a published version");
      }
    }
  }

  /**
   * All assignments update either the original record (and its owned detail rows) or one linked
   * target record referenced by an active root relation atomically.
   */
  public record Writeback(
      FormCondition condition,
      ConflictPolicy conflict,
      List<Assignment> assignments,
      @JsonInclude(JsonInclude.Include.NON_NULL) RelatedTarget relatedTarget) {
    /** Creates a self-record writeback targeting the original submitted record. */
    public Writeback(
        FormCondition condition, ConflictPolicy conflict, List<Assignment> assignments) {
      this(condition, conflict, assignments, null);
    }

    /** Validates conflict policy, target scoping, and unique bounded writeback assignments. */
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
      if (relatedTarget != null) {
        for (Assignment assignment : assignments) {
          if (assignment.target().detailId() != null) {
            throw new IllegalArgumentException(
                "Cross-form related writeback supports main target fields only");
          }
          if (assignment.value().receipt() == ReceiptField.OUTPUT) {
            throw new IllegalArgumentException(
                "Named external outputs cannot target a cross-form related writeback");
          }
        }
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

  /** Pairing of a writeback target field with its computed value source and write mode. */
  public record Assignment(
      Target target, Value value, @JsonInclude(JsonInclude.Include.NON_NULL) WriteMode mode) {
    /** Creates an assignment using the default overwrite mode. */
    public Assignment(Target target, Value value) {
      this(target, value, null);
    }

    /** Requires both target and value source to be non-null. */
    public Assignment {
      Objects.requireNonNull(target, "target");
      Objects.requireNonNull(value, "value");
    }

    /** Returns the effective write mode, defaulting legacy assignments to overwrite. */
    public WriteMode effectiveMode() {
      return mode == null ? WriteMode.SET : mode;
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

  private static void resourceIdentity(String value) {
    if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}")) {
      throw new IllegalArgumentException("Invalid execution resource identity");
    }
  }
}
