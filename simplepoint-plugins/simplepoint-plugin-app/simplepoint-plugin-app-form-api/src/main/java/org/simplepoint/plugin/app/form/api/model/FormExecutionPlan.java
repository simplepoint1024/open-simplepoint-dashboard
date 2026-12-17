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
  /** Maximum number of bounded steps permitted within a single published execution plan. */
  public static final int MAX_STEPS = 48;

  /** Validates step uniqueness, dependency graph acyclicity, and external receipt ordering. */
  public FormExecutionPlan {
    steps = List.copyOf(steps);
    if (steps.isEmpty() || steps.size() > MAX_STEPS) {
      throw new IllegalArgumentException(
          "An execution plan requires one to " + MAX_STEPS + " steps");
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
      if (!root.trigger().scheduleTriggered()) {
        boolean isRecordRoot = root.trigger().recordLifecycle();
        if (recordLifecycleMode == null) {
          recordLifecycleMode = isRecordRoot;
        } else if (recordLifecycleMode != isRecordRoot) {
          throw new IllegalArgumentException(
              "An execution plan cannot mix workflow triggers and record lifecycle triggers");
        }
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
    return hasRecordLifecycleRoot();
  }

  /** Returns whether any root step in this plan fires on a record lifecycle event. */
  public boolean hasRecordLifecycleRoot() {
    Map<String, Step> byKey = new HashMap<>();
    for (Step step : steps) {
      byKey.put(step.key(), step);
    }
    return steps.stream().anyMatch(step -> root(step, byKey).trigger().recordLifecycle());
  }

  /** Returns whether any root step in this plan fires on a workflow approval event. */
  public boolean hasWorkflowRoot() {
    Map<String, Step> byKey = new HashMap<>();
    for (Step step : steps) {
      byKey.put(step.key(), step);
    }
    return steps.stream()
        .anyMatch(
            step -> {
              var trigger = root(step, byKey).trigger();
              return !trigger.recordLifecycle() && !trigger.scheduleTriggered();
            });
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
    SUBMITTED,
    APPROVED,
    REJECTED,
    WITHDRAWN,
    APPROVAL_NODE,
    RECORD_CREATED,
    RECORD_UPDATED,
    RECORD_SUBMITTED,
    SCHEDULE_TRIGGERED,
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
        case STEP_SUCCEEDED, STEP_FAILED, SCHEDULE_TRIGGERED -> identity(reference);
        case SUBMITTED, APPROVED, REJECTED, WITHDRAWN, RECORD_CREATED, RECORD_UPDATED,
            RECORD_SUBMITTED -> {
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

    /** Returns whether this trigger fires when a managed scheduler job invokes callback. */
    public boolean scheduleTriggered() {
      return kind == TriggerKind.SCHEDULE_TRIGGERED;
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
      @JsonInclude(JsonInclude.Include.NON_NULL) String priority,
      @JsonInclude(JsonInclude.Include.NON_NULL) Boolean onTransitionOnly) {
    private static final Set<String> PRIORITIES = Set.of("LOW", "NORMAL", "HIGH", "URGENT");

    /** Preserves legacy 7-argument callers without transition-only edge gating. */
    public NotificationSpec(
        FormCondition condition,
        NotificationRecipientMode recipientMode,
        String userFieldId,
        List<String> userIds,
        String titleTemplate,
        String contentTemplate,
        String priority) {
      this(
          condition,
          recipientMode,
          userFieldId,
          userIds,
          titleTemplate,
          contentTemplate,
          priority,
          null);
    }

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

    /** Returns whether RECORD_UPDATED alerts fire only on false-to-true condition transitions. */
    public boolean effectiveOnTransitionOnly() {
      return Boolean.TRUE.equals(onTransitionOnly);
    }
  }

  /** Operation kind for a tenant-scoped RBAC permission automation step. */
  public enum PermissionOperation {
    GRANT_ROLES,
    REVOKE_ROLES,
    REPLACE_ROLES,
    REVOKE_ALL_NON_ADMIN_ROLES,
    OFFBOARD_TENANT_MEMBER,
    SYNC_MEMBER_ORG
  }

  /** Target user resolution strategy for a permission automation step. */
  public enum PermissionUserMode {
    SUBMITTER,
    USER_FIELD,
    STATIC_USER
  }

  /** Source from which role IDs are resolved for a permission automation step. */
  public enum PermissionRoleSource {
    NONE,
    DIRECT_ROLE_FIELD,
    RELATED_FORM_ROLE_FIELD,
    STATIC_ROLES
  }

  /** Role resolution binding supporting direct role fields, live related form lookups, or static IDs. */
  public record PermissionRoleBinding(
      PermissionRoleSource source,
      @JsonInclude(JsonInclude.Include.NON_NULL) String roleFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) RelatedTarget relatedTarget,
      @JsonInclude(JsonInclude.Include.NON_NULL) String relatedRoleFieldId,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> staticRoleIds) {
    /** Validates that exactly the parameters required by the declared role source are provided. */
    public PermissionRoleBinding {
      Objects.requireNonNull(source, "source");
      staticRoleIds = staticRoleIds == null ? List.of() : List.copyOf(staticRoleIds);
      switch (source) {
        case NONE -> {
          if (roleFieldId != null
              || relatedTarget != null
              || relatedRoleFieldId != null
              || !staticRoleIds.isEmpty()) {
            throw new IllegalArgumentException("Empty role binding cannot carry extra targets");
          }
        }
        case DIRECT_ROLE_FIELD -> {
          identity(roleFieldId);
          if (relatedTarget != null || relatedRoleFieldId != null || !staticRoleIds.isEmpty()) {
            throw new IllegalArgumentException("Direct role field binding cannot combine other sources");
          }
        }
        case RELATED_FORM_ROLE_FIELD -> {
          if (roleFieldId != null
              || relatedTarget == null
              || relatedTarget.sourceDetailId() != null
              || relatedRoleFieldId == null
              || !staticRoleIds.isEmpty()) {
            throw new IllegalArgumentException(
                "Related form role binding requires relatedTarget and relatedRoleFieldId");
          }
          identity(relatedRoleFieldId);
        }
        case STATIC_ROLES -> {
          if (roleFieldId != null
              || relatedTarget != null
              || relatedRoleFieldId != null
              || staticRoleIds.isEmpty()
              || staticRoleIds.size() > 50) {
            throw new IllegalArgumentException(
                "Static role binding requires one to fifty tenant role IDs");
          }
          var unique = new HashSet<String>();
          for (String roleId : staticRoleIds) {
            if (roleId == null
                || roleId.isBlank()
                || roleId.trim().length() > 64
                || !unique.add(roleId.trim())) {
              throw new IllegalArgumentException("Invalid static role identifier");
            }
          }
          staticRoleIds = staticRoleIds.stream().map(String::trim).toList();
        }
        default -> throw new IllegalStateException("Unexpected permission role source: " + source);
      }
    }
  }

  /** Configuration for automated tenant membership, organization and role changes. */
  public record PermissionChangeSpec(
      FormCondition condition,
      PermissionOperation operation,
      PermissionUserMode userMode,
      @JsonInclude(JsonInclude.Include.NON_NULL) String userFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String staticUserId,
      boolean ensureTenantMembership,
      @JsonInclude(JsonInclude.Include.NON_NULL) String organizationFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) PermissionRoleBinding grantRoles,
      @JsonInclude(JsonInclude.Include.NON_NULL) PermissionRoleBinding revokeRoles) {
    /** Validates operation requirements, user targeting, and role bindings. */
    public PermissionChangeSpec {
      Objects.requireNonNull(operation, "operation");
      Objects.requireNonNull(userMode, "userMode");
      switch (userMode) {
        case SUBMITTER -> {
          if (userFieldId != null || staticUserId != null) {
            throw new IllegalArgumentException(
                "Submitter permission target cannot declare extra user fields or IDs");
          }
        }
        case USER_FIELD -> {
          identity(userFieldId);
          if (staticUserId != null) {
            throw new IllegalArgumentException(
                "User-field permission target cannot combine a static user ID");
          }
        }
        case STATIC_USER -> {
          if (userFieldId != null
              || staticUserId == null
              || staticUserId.isBlank()
              || staticUserId.trim().length() > 64) {
            throw new IllegalArgumentException("Static permission target requires a valid user ID");
          }
          staticUserId = staticUserId.trim();
        }
        default -> throw new IllegalStateException("Unexpected permission user mode: " + userMode);
      }
      if (organizationFieldId != null) {
        identity(organizationFieldId);
      }
      switch (operation) {
        case GRANT_ROLES -> {
          if (grantRoles == null
              || grantRoles.source() == PermissionRoleSource.NONE
              || revokeRoles != null) {
            throw new IllegalArgumentException(
                "GRANT_ROLES requires a grant role source and cannot specify revoke roles");
          }
        }
        case REVOKE_ROLES -> {
          if (revokeRoles == null
              || revokeRoles.source() == PermissionRoleSource.NONE
              || grantRoles != null) {
            throw new IllegalArgumentException(
                "REVOKE_ROLES requires a revoke role source and cannot specify grant roles");
          }
        }
        case REPLACE_ROLES -> {
          if (grantRoles == null
              || grantRoles.source() == PermissionRoleSource.NONE
              || revokeRoles == null
              || revokeRoles.source() == PermissionRoleSource.NONE) {
            throw new IllegalArgumentException(
                "REPLACE_ROLES requires both grant role and revoke role sources");
          }
        }
        case REVOKE_ALL_NON_ADMIN_ROLES, OFFBOARD_TENANT_MEMBER -> {
          if (grantRoles != null || revokeRoles != null) {
            throw new IllegalArgumentException(
                operation + " does not accept explicit grant or revoke role bindings");
          }
        }
        case SYNC_MEMBER_ORG -> {
          if (organizationFieldId == null || grantRoles != null || revokeRoles != null) {
            throw new IllegalArgumentException(
                "SYNC_MEMBER_ORG requires an organizationFieldId and no role bindings");
          }
        }
        default -> throw new IllegalStateException("Unexpected permission operation: " + operation);
      }
    }
  }

  /** Action performed by a scheduler orchestration step in an execution plan. */
  public enum ScheduleAction {
    UPSERT,
    CANCEL
  }

  /** Source from which a scheduled job's fire rule is derived. */
  public enum ScheduleSource {
    DATETIME_FIELD,
    SCHEDULE_RULE_FIELD,
    RELATIVE_DELAY,
    STATIC_CRON
  }

  /** Configuration for creating, updating, or cancelling a managed scheduled job. */
  public record ScheduleSpec(
      FormCondition condition,
      ScheduleAction action,
      String triggerKey,
      @JsonInclude(JsonInclude.Include.NON_NULL) ScheduleSource scheduleSource,
      @JsonInclude(JsonInclude.Include.NON_NULL) String dateTimeFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String scheduleRuleFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer delaySeconds,
      @JsonInclude(JsonInclude.Include.NON_NULL) String cronExpression,
      @JsonInclude(JsonInclude.Include.NON_NULL) String timeZone,
      @JsonInclude(JsonInclude.Include.NON_NULL) String calendarCode,
      @JsonInclude(JsonInclude.Include.NON_NULL) String holidayPolicy,
      @JsonInclude(JsonInclude.Include.NON_NULL) String jobNameTemplate) {
    private static final Set<String> HOLIDAY_POLICIES = Set.of("RUN", "SKIP", "NEXT_WORKDAY");

    /** Validates schedule action, trigger key, source bindings, and bounded metadata. */
    public ScheduleSpec {
      Objects.requireNonNull(action, "action");
      identity(triggerKey);
      if (action == ScheduleAction.UPSERT) {
        Objects.requireNonNull(scheduleSource, "scheduleSource");
        switch (scheduleSource) {
          case DATETIME_FIELD -> identity(dateTimeFieldId);
          case SCHEDULE_RULE_FIELD -> identity(scheduleRuleFieldId);
          case RELATIVE_DELAY -> {
            if (delaySeconds == null || delaySeconds < 5 || delaySeconds > 31_536_000) {
              throw new IllegalArgumentException(
                  "Relative delay schedule requires delaySeconds between 5 and 31536000");
            }
          }
          case STATIC_CRON -> {
            if (cronExpression == null
                || cronExpression.isBlank()
                || cronExpression.length() > 128) {
              throw new IllegalArgumentException(
                  "Static cron schedule requires a bounded cronExpression");
            }
          }
          default -> throw new IllegalStateException("Unexpected scheduleSource: " + scheduleSource);
        }
      }
      if (timeZone != null && timeZone.length() > 64) {
        throw new IllegalArgumentException("Schedule timeZone exceeds 64 characters");
      }
      if (calendarCode != null && calendarCode.length() > 64) {
        throw new IllegalArgumentException("Schedule calendarCode exceeds 64 characters");
      }
      if (holidayPolicy != null && !HOLIDAY_POLICIES.contains(holidayPolicy)) {
        throw new IllegalArgumentException("Unsupported schedule holidayPolicy: " + holidayPolicy);
      }
      if (jobNameTemplate != null && jobNameTemplate.length() > 160) {
        throw new IllegalArgumentException("Schedule jobNameTemplate exceeds 160 characters");
      }
    }
  }

  /** Operation kind for a tenant-scoped attendance automation step. */
  public enum AttendanceOperation {
    UPSERT_ADJUSTMENT,
    CANCEL_ADJUSTMENT,
    SYNC_MEMBER,
    LOCK_PERIOD
  }

  /** Tenant-scoped attendance ledger, roster enrollment, or period-lock automation step. */
  public record AttendanceActionSpec(
      @JsonInclude(JsonInclude.Include.NON_NULL) FormCondition condition,
      AttendanceOperation operation,
      @JsonInclude(JsonInclude.Include.NON_NULL) PermissionUserMode userMode,
      @JsonInclude(JsonInclude.Include.NON_NULL) String userFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String adjustmentType,
      @JsonInclude(JsonInclude.Include.NON_NULL) String startDateFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String endDateFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String effectiveTimeFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String durationDaysFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String durationHoursFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String leaveTypeFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String remarkFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String cancelSourceFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String memberAction,
      @JsonInclude(JsonInclude.Include.NON_NULL) String groupIdFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String effectiveDateFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String yearMonthFieldId) {
    private static final Set<String> ADJUSTMENT_TYPES =
        Set.of("LEAVE", "MAKEUP_IN", "MAKEUP_OUT", "OVERTIME", "BUSINESS_TRIP", "FIELD_WORK");
    private static final Set<String> MEMBER_ACTIONS =
        Set.of("JOIN_DEFAULT_OR_GROUP", "REMOVE_FROM_ALL");

    /** Validates operation-specific required fields and identity syntax. */
    public AttendanceActionSpec {
      Objects.requireNonNull(operation, "operation");
      if (userFieldId != null) {
        identity(userFieldId);
      }
      if (startDateFieldId != null) {
        identity(startDateFieldId);
      }
      if (endDateFieldId != null) {
        identity(endDateFieldId);
      }
      if (effectiveTimeFieldId != null) {
        identity(effectiveTimeFieldId);
      }
      if (durationDaysFieldId != null) {
        identity(durationDaysFieldId);
      }
      if (durationHoursFieldId != null) {
        identity(durationHoursFieldId);
      }
      if (leaveTypeFieldId != null) {
        identity(leaveTypeFieldId);
      }
      if (remarkFieldId != null) {
        identity(remarkFieldId);
      }
      if (cancelSourceFieldId != null) {
        identity(cancelSourceFieldId);
      }
      if (groupIdFieldId != null) {
        identity(groupIdFieldId);
      }
      if (effectiveDateFieldId != null) {
        identity(effectiveDateFieldId);
      }
      if (yearMonthFieldId != null) {
        identity(yearMonthFieldId);
      }
      switch (operation) {
        case UPSERT_ADJUSTMENT -> {
          if (adjustmentType == null || !ADJUSTMENT_TYPES.contains(adjustmentType)) {
            throw new IllegalArgumentException("Unsupported attendance adjustmentType");
          }
          if (startDateFieldId == null) {
            throw new IllegalArgumentException(
                "Attendance adjustment requires a startDateFieldId");
          }
        }
        case CANCEL_ADJUSTMENT -> {
          if (cancelSourceFieldId == null) {
            throw new IllegalArgumentException(
                "Attendance adjustment cancellation requires a cancelSourceFieldId");
          }
        }
        case SYNC_MEMBER -> {
          if (memberAction == null || !MEMBER_ACTIONS.contains(memberAction)) {
            throw new IllegalArgumentException("Unsupported attendance memberAction");
          }
        }
        case LOCK_PERIOD -> {
          if (yearMonthFieldId == null) {
            throw new IllegalArgumentException("Attendance period lock requires yearMonthFieldId");
          }
        }
        default -> throw new IllegalArgumentException(
            "Unsupported attendance operation: " + operation);
      }
    }

    /** Returns effective user targeting mode. */
    public PermissionUserMode effectiveUserMode() {
      if (userMode != null) {
        return userMode;
      }
      return userFieldId != null ? PermissionUserMode.USER_FIELD : PermissionUserMode.SUBMITTER;
    }
  }

  /** Operation kind for synchronizing HR employee fields into enterprise contacts directory. */
  public enum ContactsSyncOperation {
    UPSERT_PROFILE,
    CLEAR_PROFILE
  }

  /** Tenant-scoped enterprise directory member card synchronization step. */
  public record ContactsSyncSpec(
      @JsonInclude(JsonInclude.Include.NON_NULL) FormCondition condition,
      ContactsSyncOperation operation,
      @JsonInclude(JsonInclude.Include.NON_NULL) PermissionUserMode userMode,
      @JsonInclude(JsonInclude.Include.NON_NULL) String userFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String employeeNoFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String jobTitleFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String workPhoneFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String workEmailFieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String workLocationFieldId) {
    /** Validates operation and optional field identities. */
    public ContactsSyncSpec {
      Objects.requireNonNull(operation, "operation");
      if (userFieldId != null) {
        identity(userFieldId);
      }
      if (employeeNoFieldId != null) {
        identity(employeeNoFieldId);
      }
      if (jobTitleFieldId != null) {
        identity(jobTitleFieldId);
      }
      if (workPhoneFieldId != null) {
        identity(workPhoneFieldId);
      }
      if (workEmailFieldId != null) {
        identity(workEmailFieldId);
      }
      if (workLocationFieldId != null) {
        identity(workLocationFieldId);
      }
    }

    /** Returns effective user targeting mode. */
    public PermissionUserMode effectiveUserMode() {
      if (userMode != null) {
        return userMode;
      }
      return userFieldId != null ? PermissionUserMode.USER_FIELD : PermissionUserMode.SUBMITTER;
    }
  }

  /** Each step owns one business action, writeback, notification, permission, schedule, attendance, or contacts task. */
  public record Step(
      String key,
      String label,
      Trigger trigger,
      FormExecutionRule.Spec action,
      Writeback writeback,
      String resumeNode,
      @JsonInclude(JsonInclude.Include.NON_NULL) NotificationSpec notification,
      @JsonInclude(JsonInclude.Include.NON_NULL) PermissionChangeSpec permissionChange,
      @JsonInclude(JsonInclude.Include.NON_NULL) ScheduleSpec schedule,
      @JsonInclude(JsonInclude.Include.NON_NULL) AttendanceActionSpec attendance,
      @JsonInclude(JsonInclude.Include.NON_NULL) ContactsSyncSpec contacts) {
    /** Creates an execution step without notification, permission, schedule, attendance, or contacts. */
    public Step(
        String key,
        String label,
        Trigger trigger,
        FormExecutionRule.Spec action,
        Writeback writeback,
        String resumeNode) {
      this(key, label, trigger, action, writeback, resumeNode, null, null, null, null, null);
    }

    /** Creates an execution step without permission, schedule, attendance, or contacts. */
    public Step(
        String key,
        String label,
        Trigger trigger,
        FormExecutionRule.Spec action,
        Writeback writeback,
        String resumeNode,
        NotificationSpec notification) {
      this(key, label, trigger, action, writeback, resumeNode, notification, null, null, null, null);
    }

    /** Creates an execution step without schedule, attendance, or contacts. */
    public Step(
        String key,
        String label,
        Trigger trigger,
        FormExecutionRule.Spec action,
        Writeback writeback,
        String resumeNode,
        NotificationSpec notification,
        PermissionChangeSpec permissionChange) {
      this(
          key,
          label,
          trigger,
          action,
          writeback,
          resumeNode,
          notification,
          permissionChange,
          null,
          null,
          null);
    }

    /** Creates an execution step without attendance or contacts. */
    public Step(
        String key,
        String label,
        Trigger trigger,
        FormExecutionRule.Spec action,
        Writeback writeback,
        String resumeNode,
        NotificationSpec notification,
        PermissionChangeSpec permissionChange,
        ScheduleSpec schedule) {
      this(
          key,
          label,
          trigger,
          action,
          writeback,
          resumeNode,
          notification,
          permissionChange,
          schedule,
          null,
          null);
    }

    /** Validates the step key, label, operation exclusivity, and receipt dependencies. */
    public Step {
      identity(key);
      Objects.requireNonNull(trigger, "trigger");
      int operations =
          (action != null ? 1 : 0)
              + (writeback != null ? 1 : 0)
              + (notification != null ? 1 : 0)
              + (permissionChange != null ? 1 : 0)
              + (schedule != null ? 1 : 0)
              + (attendance != null ? 1 : 0)
              + (contacts != null ? 1 : 0);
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

  /**
   * Linked target form page resolved from an active root or detail-row reference relation on the
   * source form. When {@code targetDetailId} and {@code rowMatchFieldId} are set, the root relation
   * resolves one parent aggregate and each row of {@code sourceDetailId} updates its matching owned
   * target detail row atomically.
   */
  public record RelatedTarget(
      String relationId,
      String sourceFieldId,
      String targetApplicationId,
      String targetPageId,
      String targetFormId,
      int targetFormVersion,
      @JsonInclude(JsonInclude.Include.NON_NULL) String sourceDetailId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String targetDetailId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String rowMatchFieldId) {
    /** Creates a root-field related target without a source detail table. */
    public RelatedTarget(
        String relationId,
        String sourceFieldId,
        String targetApplicationId,
        String targetPageId,
        String targetFormId,
        int targetFormVersion) {
      this(
          relationId,
          sourceFieldId,
          targetApplicationId,
          targetPageId,
          targetFormId,
          targetFormVersion,
          null,
          null,
          null);
    }

    /** Creates a detail-row batch related target targeting root fields on distinct linked records. */
    public RelatedTarget(
        String relationId,
        String sourceFieldId,
        String targetApplicationId,
        String targetPageId,
        String targetFormId,
        int targetFormVersion,
        String sourceDetailId) {
      this(
          relationId,
          sourceFieldId,
          targetApplicationId,
          targetPageId,
          targetFormId,
          targetFormVersion,
          sourceDetailId,
          null,
          null);
    }

    /** Validates relation, optional source/target detail, source field, and target form identities. */
    public RelatedTarget {
      identity(relationId);
      if (sourceDetailId != null) {
        identity(sourceDetailId);
      }
      if ((targetDetailId == null) != (rowMatchFieldId == null)) {
        throw new IllegalArgumentException(
            "Target detail fulfillment requires both targetDetailId and rowMatchFieldId");
      }
      if (targetDetailId != null) {
        if (sourceDetailId == null) {
          throw new IllegalArgumentException(
              "Target detail fulfillment requires a sourceDetailId");
        }
        identity(targetDetailId);
        identity(rowMatchFieldId);
      }
      identity(sourceFieldId);
      resourceIdentity(targetApplicationId);
      resourceIdentity(targetPageId);
      resourceIdentity(targetFormId);
      if (targetFormVersion < 1) {
        throw new IllegalArgumentException("Related writeback target requires a published version");
      }
    }

    /** Returns whether this related writeback updates matched owned detail rows on one parent target. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isTargetDetailFulfillment() {
      return targetDetailId != null;
    }

    /** Returns the detail scope where {@code relationId} / {@code sourceFieldId} is defined. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public String relationSourceDetailId() {
      return targetDetailId != null ? null : sourceDetailId;
    }
  }

  /**
   * Post-write conditional status/field derivation evaluated against the recalculated target record
   * inside the same atomic update transaction. First matching transition per target field wins.
   */
  public record TargetTransition(
      @JsonInclude(JsonInclude.Include.NON_NULL) FormCondition when,
      Target target,
      Value value) {
    /** Validates that transitions target a main field with a deterministic constant or timestamp. */
    public TargetTransition {
      Objects.requireNonNull(target, "target");
      Objects.requireNonNull(value, "value");
      if (target.detailId() != null) {
        throw new IllegalArgumentException("Target transitions support main target fields only");
      }
      if (value.source() != Source.CONSTANT && value.source() != Source.DECIDED_AT) {
        throw new IllegalArgumentException(
            "Target transitions support CONSTANT or DECIDED_AT value sources only");
      }
    }
  }

  /**
   * All assignments update either the original record (and its owned detail rows) or one linked
   * target record referenced by an active root/detail relation atomically.
   */
  public record Writeback(
      FormCondition condition,
      ConflictPolicy conflict,
      List<Assignment> assignments,
      @JsonInclude(JsonInclude.Include.NON_NULL) RelatedTarget relatedTarget,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<TargetTransition> transitions) {
    /** Creates a self-record writeback targeting the original submitted record. */
    public Writeback(
        FormCondition condition, ConflictPolicy conflict, List<Assignment> assignments) {
      this(condition, conflict, assignments, null, List.of());
    }

    /** Preserves 4-argument callers without post-write target transitions. */
    public Writeback(
        FormCondition condition,
        ConflictPolicy conflict,
        List<Assignment> assignments,
        RelatedTarget relatedTarget) {
      this(condition, conflict, assignments, relatedTarget, List.of());
    }

    /** Validates conflict policy, target scoping, transitions, and unique bounded assignments. */
    public Writeback {
      Objects.requireNonNull(conflict, "conflict");
      assignments = List.copyOf(assignments);
      transitions = transitions == null ? List.of() : List.copyOf(transitions);
      if (assignments.isEmpty()
          || assignments.size() > 64
          || assignments.stream().map(Assignment::target).distinct().count()
              != assignments.size()) {
        throw new IllegalArgumentException(
            "Writeback requires unique targets and at most sixty-four assignments");
      }
      if (transitions.size() > 32) {
        throw new IllegalArgumentException("Writeback supports at most thirty-two target transitions");
      }
      if (relatedTarget != null) {
        for (Assignment assignment : assignments) {
          if (assignment.target().detailId() != null) {
            if (!relatedTarget.isTargetDetailFulfillment()
                || !relatedTarget.targetDetailId().equals(assignment.target().detailId())) {
              throw new IllegalArgumentException(
                  "Cross-form related writeback supports main target fields or the declared"
                      + " target detail table only");
            }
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
