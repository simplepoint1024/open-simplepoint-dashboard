package org.simplepoint.plugin.app.form.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.dna.runtime.api.record.RecordFieldWriteRule;
import org.simplepoint.plugin.dna.runtime.api.record.RecordValidationField;

/** Projects trusted operation/lifecycle policies; no UI or APP enum escapes into DNA. */
final class FormCalculationWriteProjection {
  private FormCalculationWriteProjection() {}

  static List<RecordFieldWriteRule> compile(final ApplicationFormDocument document) {
    List<RecordFieldWriteRule> rules = new ArrayList<>();
    append(document, rules, "parent", document.fields());
    document.details().forEach(detail -> append(document, rules, detail.detailId(), detail.fields()));
    return List.copyOf(rules);
  }

  private static void append(
      final ApplicationFormDocument document,
      final List<RecordFieldWriteRule> rules,
      final String scope,
      final List<FormFieldDefinition> fields) {
    String detailId = "parent".equals(scope) ? null : scope;
    fields.stream().filter(field -> field.persistent() && field.calculation() == null).forEach(field -> {
      var states = Arrays.stream(FormRecordState.values()).filter(field::allowsWrite).map(Enum::name).toList();
      boolean allowCreate =
          field.allowsWrite(null) || isServerAutoFilledOnCreate(document, detailId, field);
      if (!allowCreate || states.size() != FormRecordState.values().length) {
        rules.add(new RecordFieldWriteRule(new RecordValidationField(scope, field.fieldId()), allowCreate, states));
      }
    });
  }

  private static boolean isServerAutoFilledOnCreate(
      final ApplicationFormDocument document,
      final String detailId,
      final FormFieldDefinition field) {
    if (field.serialNumber() != null) {
      return false;
    }
    if (detailId == null && field.storageMode() == FormStorageMode.STORED && field.dynamicDefault() != null) {
      return true;
    }
    return detailId == null
        && field.storageMode() == FormStorageMode.REFERENCE
        && FormReferenceAutoSelect.isAutoSelectSingleField(document, null, field.fieldId());
  }
}
