package org.simplepoint.plugin.app.form.service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;

/** A hypothetical snapshot is assembled entirely in memory from authorized typed fields. */
final class FormExecutionSample {
  private FormExecutionSample() {}

  static ApplicationFormRecordView record(
      PublishedApplicationForm form, FormExecutionRule.Sample sample, Map<String, String> policy) {
    var supplied = sample.values() == null ? Map.<String, Object>of() : sample.values();
    var details =
        sample.details() == null ? Map.<String, List<Map<String, Object>>>of() : sample.details();
    var remaining = new Budget();
    var values =
        fields(
            form,
            null,
            form.document().fields(),
            form.physicalModelId(),
            supplied,
            policy,
            remaining);
    var known = new java.util.HashSet<String>();
    for (var detail : form.document().details()) {
      String id = detail.detailId();
      known.add(id);
      List<Map<String, Object>> rows = details.getOrDefault(id, List.of());
      if (rows == null || rows.size() > 40) {
        throw invalid();
      }
      var output = new ArrayList<Map<String, Object>>();
      for (var row : rows) {
        var rowValues =
            fields(
                form,
                id,
                detail.fields(),
                FormDetailRecordCoordinator.reference(form, id).physicalModelId(),
                row,
                policy,
                remaining);
        output.add(
            Map.of("id", synthetic(id + "/" + output.size()), "version", 1, "values", rowValues));
      }
      values.put(id, output);
    }
    if (!known.containsAll(details.keySet())) {
      throw unavailable();
    }
    return new ApplicationFormRecordView(synthetic("root"), 1, FormRecordState.SUBMITTED, values);
  }

  private static Map<String, Object> fields(
      PublishedApplicationForm form,
      String detail,
      List<FormFieldDefinition> fields,
      String model,
      Map<String, Object> supplied,
      Map<String, String> policy,
      Budget budget) {
    if (supplied == null || supplied.size() > 300) {
      throw invalid();
    }
    Map<String, Object> result = new LinkedHashMap<>();
    for (var field : fields) {
      String id = field.fieldId();
      boolean reference =
          detail == null
              && FormApprovalMapping.referenceField(field)
              && FormRelationDocumentValidator.isReference(form.document(), null, id);
      if ((!FormExecutionRules.storedScalar(field) && !reference)
          || !FormExecutionFields.readable(
              RecordPermissionModel.access(policy, model, id, field.storageCode()))) {
        continue;
      }
      if (--budget.cells < 0) {
        throw invalid();
      }
      Object value = supplied.get(id);
      if (value != null) {
        if (!(value instanceof String || value instanceof Number || value instanceof Boolean)
            || (budget.characters -= value.toString().length()) < 0) {
          throw invalid();
        }
        try {
          value = FormCalculationValues.wire(field, FormCalculationValues.typed(field, value));
        } catch (org.simplepoint.calculation.FormulaException error) {
          throw invalid();
        }
      }
      result.put(id, value);
    }
    if (!result.keySet().containsAll(supplied.keySet())) {
      throw unavailable();
    }
    return result;
  }

  private static String synthetic(String key) {
    return UUID.nameUUIDFromBytes(
            ("simplepoint/execution/sample/" + key).getBytes(StandardCharsets.UTF_8))
        .toString();
  }

  private static class Budget {
    int cells = 5000;
    int characters = 131072;
  }

  private static ApplicationFormException invalid() {
    return new ApplicationFormException(
        ApplicationFormErrorCode.RECORD_INVALID, "Invalid execution sample");
  }

  private static ApplicationFormException unavailable() {
    return new ApplicationFormException(
        ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
        "Execution sample contains an unavailable field");
  }
}
