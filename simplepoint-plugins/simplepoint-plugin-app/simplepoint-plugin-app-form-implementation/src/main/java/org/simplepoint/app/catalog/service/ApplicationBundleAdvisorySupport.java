package org.simplepoint.app.catalog.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.simplepoint.api.locale.LocalizedTexts;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Directory;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Navigation;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.PagePlacement;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindItem;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindKind;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.TargetScope;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;

/** Pure execution-rule advisory extraction and navigation validation helpers for app bundles. */
final class ApplicationBundleAdvisorySupport {

  private static final Pattern DIRECTORY_KEY = Pattern.compile("[A-Za-z0-9_-]{1,64}");
  private static final int MAX_NAME_LENGTH = 100;
  private static final int MAX_DIRECTORY_DEPTH = 7;

  private ApplicationBundleAdvisorySupport() {}

  static void appendPlanStepAdvisories(
      final String applicationId,
      final String sourceFormCode,
      final String sourcePageKey,
      final Map<String, String> formCodeById,
      final FormExecutionPlan plan,
      final List<RebindItem> rebindItems) {
    for (var step : plan.steps()) {
      if (step.permissionChange() != null) {
        var perm = step.permissionChange();
        var details = new ArrayList<String>();
        details.add("PERMISSION:" + perm.operation().name());
        if (perm.ensureTenantMembership()) {
          details.add("AUTO_JOIN_TENANT");
        }
        if (perm.userMode() == FormExecutionPlan.PermissionUserMode.STATIC_USER) {
          details.add("STATIC_USER_REBIND_REQUIRED");
        }
        String targetFormCode =
            describeRoleBinding(
                applicationId, formCodeById, "GRANT", perm.grantRoles(), details);
        String revokeTargetFormCode =
            describeRoleBinding(
                applicationId, formCodeById, "REVOKE", perm.revokeRoles(), details);
        String resolvedTargetCode =
            targetFormCode != null ? targetFormCode : revokeTargetFormCode;
        TargetScope scope =
            resolvedTargetCode != null
                ? TargetScope.SAME_APPLICATION
                : TargetScope.WORKFLOW_OR_EXTERNAL;
        rebindItems.add(
            new RebindItem(
                RebindKind.EXECUTION_RULE,
                scope,
                sourceFormCode,
                sourcePageKey,
                "perm_" + step.key(),
                perm.userFieldId(),
                null,
                resolvedTargetCode,
                String.join("|", details)));
      }
      if (step.schedule() != null) {
        var sched = step.schedule();
        StringBuilder desc =
            new StringBuilder("SCHEDULE:")
                .append(sched.action().name())
                .append("|trigger=")
                .append(sched.triggerKey());
        if (sched.scheduleSource() != null) {
          desc.append("|source=").append(sched.scheduleSource().name());
        }
        if (sched.calendarCode() != null && !sched.calendarCode().isBlank()) {
          desc.append("|calendar=").append(sched.calendarCode());
        }
        rebindItems.add(
            new RebindItem(
                RebindKind.EXECUTION_RULE,
                TargetScope.WORKFLOW_OR_EXTERNAL,
                sourceFormCode,
                sourcePageKey,
                "sched_" + step.key(),
                sched.scheduleRuleFieldId() != null
                    ? sched.scheduleRuleFieldId()
                    : sched.dateTimeFieldId(),
                null,
                null,
                desc.toString()));
      }
      if (step.attendance() != null) {
        var att = step.attendance();
        StringBuilder desc = new StringBuilder("ATTENDANCE:").append(att.operation().name());
        if (att.adjustmentType() != null) {
          desc.append("|type=").append(att.adjustmentType());
        }
        if (att.memberAction() != null) {
          desc.append("|memberAction=").append(att.memberAction());
        }
        rebindItems.add(
            new RebindItem(
                RebindKind.EXECUTION_RULE,
                TargetScope.WORKFLOW_OR_EXTERNAL,
                sourceFormCode,
                sourcePageKey,
                "att_" + step.key(),
                att.userFieldId() != null ? att.userFieldId() : att.startDateFieldId(),
                null,
                null,
                desc.toString()));
      }
      if (step.contacts() != null) {
        var con = step.contacts();
        rebindItems.add(
            new RebindItem(
                RebindKind.EXECUTION_RULE,
                TargetScope.WORKFLOW_OR_EXTERNAL,
                sourceFormCode,
                sourcePageKey,
                "contacts_" + step.key(),
                con.userFieldId(),
                null,
                null,
                "CONTACTS:" + con.operation().name()));
      }
    }
  }

  private static String describeRoleBinding(
      final String applicationId,
      final Map<String, String> formCodeById,
      final String prefix,
      final FormExecutionPlan.PermissionRoleBinding binding,
      final List<String> details) {
    if (binding == null || binding.source() == FormExecutionPlan.PermissionRoleSource.NONE) {
      return null;
    }
    switch (binding.source()) {
      case STATIC_ROLES ->
          details.add(
              prefix
                  + ":STATIC_ROLES("
                  + binding.staticRoleIds().size()
                  + "_REQUIRE_TENANT_REBIND)");
      case DIRECT_ROLE_FIELD ->
          details.add(prefix + ":DIRECT_ROLE_FIELD(" + binding.roleFieldId() + ")");
      case RELATED_FORM_ROLE_FIELD -> {
        var rel = binding.relatedTarget();
        String targetCode =
            rel != null && applicationId.equals(rel.targetApplicationId())
                ? formCodeById.get(rel.targetFormId())
                : null;
        details.add(
            prefix
                + ":RELATED_FORM_ROLE_FIELD("
                + (targetCode != null ? targetCode : "EXTERNAL")
                + "."
                + binding.relatedRoleFieldId()
                + ")");
        return targetCode;
      }
      default -> {}
    }
    return null;
  }

  static int validateNavigation(
      final Navigation navigation,
      final Set<String> availablePageKeys,
      final Consumer<String> iconValidator,
      final Function<String, ApplicationFormException> invalidFactory) {
    if (navigation == null) {
      return 0;
    }
    if (navigation.directories().size() > ApplicationBundle.MAX_DIRECTORIES
        || navigation.pages().size() > ApplicationBundle.MAX_PAGES) {
      throw invalidFactory.apply("Navigation definition exceeds directory or page bounds");
    }
    Map<String, Directory> directories = new LinkedHashMap<>();
    for (Directory dir : navigation.directories()) {
      if (dir == null
          || dir.key() == null
          || !DIRECTORY_KEY.matcher(dir.key()).matches()
          || directories.containsKey(dir.key())) {
        throw invalidFactory.apply("Navigation directory key is invalid or duplicated");
      }
      iconValidator.accept(dir.icon());
      if (dir.name() != null) {
        LocalizedTexts.validate(dir.name(), MAX_NAME_LENGTH, 32);
      }
      if (dir.sort() != null && (dir.sort() < 0 || dir.sort() > 1_000_000)) {
        throw invalidFactory.apply("Navigation sort order is out of bounds");
      }
      directories.put(dir.key(), dir);
    }
    for (Directory dir : directories.values()) {
      Set<String> visited = new HashSet<>();
      Directory cursor = dir;
      while (cursor != null) {
        if (!visited.add(cursor.key()) || visited.size() > MAX_DIRECTORY_DEPTH) {
          throw invalidFactory.apply("Navigation directories contain a cycle or exceed max depth");
        }
        if (cursor.parentKey() == null) {
          break;
        }
        cursor = directories.get(cursor.parentKey());
        if (cursor == null) {
          throw invalidFactory.apply("Navigation directory parent does not exist");
        }
      }
    }
    Set<String> seenPages = new HashSet<>();
    for (PagePlacement placement : navigation.pages()) {
      if (placement == null
          || !availablePageKeys.contains(placement.pageKey())
          || !seenPages.add(placement.pageKey())
          || placement.directoryKey() != null
              && !directories.containsKey(placement.directoryKey())) {
        throw invalidFactory.apply("Navigation page placement is invalid");
      }
      if (placement.name() != null) {
        LocalizedTexts.validate(placement.name(), MAX_NAME_LENGTH, 32);
      }
      if (placement.sort() != null && (placement.sort() < 0 || placement.sort() > 1_000_000)) {
        throw invalidFactory.apply("Navigation page sort order is out of bounds");
      }
    }
    return directories.size();
  }

  static List<RebindItem> deduplicateRebindItems(final List<RebindItem> items) {
    List<RebindItem> unique = new ArrayList<>();
    Set<RebindItem> seen = new HashSet<>();
    for (RebindItem item : items) {
      if (item != null && seen.add(item)) {
        unique.add(item);
        if (unique.size() >= ApplicationBundle.MAX_REBIND_ITEMS) {
          break;
        }
      }
    }
    return unique;
  }
}
