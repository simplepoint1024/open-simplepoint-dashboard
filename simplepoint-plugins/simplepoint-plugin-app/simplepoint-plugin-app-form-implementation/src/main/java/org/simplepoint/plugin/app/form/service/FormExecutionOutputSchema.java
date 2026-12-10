package org.simplepoint.plugin.app.form.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.app.form.api.event.FormExternalActionEvents.Report;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ReceiptField;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Target;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;

/** Published and branch-specific names constrain the data accepted from an external result. */
final class FormExecutionOutputSchema {
  private FormExecutionOutputSchema() {}

  static Map<String, Map<String, Output>> forStep(
      PublishedApplicationForm form, FormExecutionPlan plan, String step) {
    Map<String, Map<String, Output>> branches = new LinkedHashMap<>();
    for (var successor : plan.steps()) {
      if (successor.writeback() == null || !step.equals(successor.trigger().reference())) {
        continue;
      }
      String branch =
          successor.trigger().kind() == FormExecutionPlan.TriggerKind.STEP_SUCCEEDED
              ? "SUCCEEDED"
              : "REJECTED";
      for (var assignment : successor.writeback().assignments()) {
        var source = assignment.value();
        if (source.receipt() != ReceiptField.OUTPUT) {
          continue;
        }
        var fields = branches.computeIfAbsent(branch, ignored -> new LinkedHashMap<>());
        var kind = FormWritebackMapping.externalOutputKind(form, assignment.target());
        var target =
            fields.computeIfAbsent(source.output(), ignored -> new Output(kind, new ArrayList<>()));
        if (target.kind() != kind || fields.size() > 16) {
          throw FormApprovalMapping.invalid(
              "External result output names must have one type and at most sixteen fields");
        }
        target.targets().add(assignment.target());
      }
    }
    return branches;
  }

  static Map<String, Map<String, FormValueKind>> types(Map<String, Map<String, Output>> branches) {
    Map<String, Map<String, FormValueKind>> result = new LinkedHashMap<>();
    branches.forEach(
        (branch, outputs) -> {
          Map<String, FormValueKind> fields = new LinkedHashMap<>();
          outputs.forEach((name, output) -> fields.put(name, output.kind()));
          result.put(branch, Map.copyOf(fields));
        });
    return Map.copyOf(result);
  }

  static void validate(PublishedApplicationForm form, Map<String, Output> expected, Report report) {
    if (!report.outputs().keySet().equals(expected.keySet())) {
      throw FormApprovalMapping.invalid(
          "External result does not match the authorized output contract");
    }
    for (var entry : expected.entrySet()) {
      var value = report.outputs().get(entry.getKey());
      for (var target : entry.getValue().targets()) {
        FormWritebackMapping.validateExternalOutput(form, target, value);
      }
    }
  }

  record Output(FormValueKind kind, List<Target> targets) {}
}
