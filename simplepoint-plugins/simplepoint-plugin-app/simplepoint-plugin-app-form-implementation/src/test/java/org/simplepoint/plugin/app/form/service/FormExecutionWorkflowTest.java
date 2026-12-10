package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.FormCondition;
import org.simplepoint.plugin.app.form.api.model.FormConditionOperator;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Step;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Trigger;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.workflow.api.model.WorkflowAutomationTopology;

class FormExecutionWorkflowTest {
  private static final WorkflowAutomationTopology TOPOLOGY =
      new WorkflowAutomationTopology(
          List.of(new WorkflowAutomationTopology.Node("approval", "Approval")),
          List.of(new WorkflowAutomationTopology.Wait("handoff", "Handoff", "approval")));
  private static final FormCondition CONDITION =
      new FormCondition(FormConditionOperator.IS_NOT_EMPTY, "name", List.of(), List.of());

  @Test
  void waitRequiresAnUnconditionalSuccessChainButUnrelatedBranchesMaySkipOrHandleFailure() {
    var first = step("first", TriggerKind.APPROVAL_NODE, "approval", null, null);
    var middle = step("middle", TriggerKind.STEP_SUCCEEDED, "first", null, null);
    var resume = step("resume", TriggerKind.STEP_SUCCEEDED, "middle", null, "handoff");

    for (var broken :
        List.of(
            List.of(
                step("first", TriggerKind.APPROVAL_NODE, "approval", CONDITION, null),
                middle,
                resume),
            List.of(
                first,
                step("middle", TriggerKind.STEP_SUCCEEDED, "first", CONDITION, null),
                resume),
            List.of(
                first,
                middle,
                step("resume", TriggerKind.STEP_SUCCEEDED, "middle", CONDITION, "handoff")),
            List.of(first, step("middle", TriggerKind.STEP_FAILED, "first", null, null), resume))) {
      assertThatThrownBy(
              () ->
                  FormExecutionRuleService.validateWorkflow(
                      new FormExecutionPlan(broken), TOPOLOGY))
          .isInstanceOf(ApplicationFormException.class);
    }
    var failureOnly = step("compensate", TriggerKind.STEP_FAILED, "first", CONDITION, null);
    assertThatCode(
            () ->
                FormExecutionRuleService.validateWorkflow(
                    new FormExecutionPlan(List.of(first, middle, resume, failureOnly)), TOPOLOGY))
        .doesNotThrowAnyException();
  }

  @Test
  void skippedConditionsBlockBothReceiptBranchesAndTheirDescendantsRegardlessOfDisplayOrder() {
    var first = step("source", TriggerKind.APPROVED, null, CONDITION, null);
    var yes = step("yes", TriggerKind.STEP_SUCCEEDED, "source", null, null);
    var no = step("no", TriggerKind.STEP_FAILED, "source", null, null);
    var follow = step("follow", TriggerKind.STEP_SUCCEEDED, "no", null, null);
    var independent = step("other", TriggerKind.REJECTED, null, null, null);
    var plan = new FormExecutionPlan(List.of(follow, no, yes, first, independent));
    var steps =
        plan.steps().stream().collect(java.util.stream.Collectors.toMap(Step::key, step -> step));
    var matches = new java.util.HashMap<String, Boolean>();
    steps.keySet().forEach(key -> matches.put(key, true));
    matches.put("source", false);
    for (var dependent : List.of(yes, no, follow)) {
      assertThat(FormExecutionRuleService.skippedPredecessor(dependent, steps, matches))
          .isEqualTo("source");
    }
    assertThat(FormExecutionRuleService.skippedPredecessor(independent, steps, matches)).isNull();
    matches.put("source", true);
    assertThat(FormExecutionRuleService.skippedPredecessor(follow, steps, matches)).isNull();
  }

  @Test
  void terminalActionCanOnlyBindWorkflowWithoutBusinessWaits() {
    assertThatThrownBy(() -> FormExecutionRuleService.validateWorkflow(null, TOPOLOGY))
        .isInstanceOf(ApplicationFormException.class);
    assertThatCode(
            () ->
                FormExecutionRuleService.validateWorkflow(
                    null, new WorkflowAutomationTopology(TOPOLOGY.approvals(), List.of())))
        .doesNotThrowAnyException();
  }

  @Test
  void sourceRecordAndRowTargetsMustHoldCompleteRecordIdAndExposeTheirCapacity() {
    var shortText = field(FormFieldType.STRING, 35, null, null);
    var text = field(FormFieldType.STRING, 36, null, null);
    assertThatThrownBy(() -> FormApprovalMapping.requireRecordIdTarget(shortText))
        .isInstanceOf(ApplicationFormException.class);
    assertThatCode(() -> FormApprovalMapping.requireRecordIdTarget(text))
        .doesNotThrowAnyException();
    assertThatCode(
            () ->
                FormApprovalMapping.requireRecordIdTarget(
                    field(FormFieldType.UUID, null, null, null)))
        .doesNotThrowAnyException();
    assertThat(FormExecutionRule.Field.from(text, true, false).length()).isEqualTo(36);
    var amount =
        FormExecutionRule.Field.from(field(FormFieldType.DECIMAL, null, 9, 2), true, false);
    assertThat(amount.precision()).isEqualTo(9);
    assertThat(amount.scale()).isEqualTo(2);
  }

  private static FormFieldDefinition field(
      FormFieldType type, Integer length, Integer precision, Integer scale) {
    return new FormFieldDefinition(
        "field",
        "field",
        "Field",
        "Field",
        type,
        FormStorageMode.STORED,
        false,
        false,
        length,
        precision,
        scale,
        null,
        List.of());
  }

  private static Step step(
      String key, TriggerKind kind, String parent, FormCondition condition, String resume) {
    var action =
        new FormExecutionRule.Spec(
            FormExecutionRule.Action.REQUEST_EXTERNAL_RESULT,
            condition,
            null,
            new FormExecutionRule.External("external-service"));
    return new Step(key, key, new Trigger(kind, parent), action, null, resume);
  }
}
