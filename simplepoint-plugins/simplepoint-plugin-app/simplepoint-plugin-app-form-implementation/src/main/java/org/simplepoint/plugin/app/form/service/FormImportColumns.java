package org.simplepoint.plugin.app.form.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeDocument;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.schema.CanonicalLogicalValueConverter;

/**
 * Uses the runtime's permission-projected scene and published write rules for flat scalar imports.
 */
final class FormImportColumns {
  private static final CanonicalLogicalValueConverter VALUES = new CanonicalLogicalValueConverter();

  private FormImportColumns() {}

  static Map<String, FormFieldDefinition> from(
      PublishedApplicationForm form, ApplicationFormRuntimeDocument runtime) {
    if (!form.document().details().isEmpty()) {
      return Map.of();
    }
    Set<String> editable = ApplicationFormRecordSchemaServiceImpl.editableFields(runtime);
    var unmapped =
        runtime.fields().stream()
            .filter(field -> field.reference() == null && field.referenceValueMode() == null)
            .map(field -> field.fieldId())
            .collect(java.util.stream.Collectors.toSet());
    Map<String, FormFieldDefinition> columns = new LinkedHashMap<>();
    for (var field : form.document().fields()) {
      if (field.storageMode() == FormStorageMode.STORED
          && field.type() != FormFieldType.JSON
          && field.allowsWrite(null)
          && editable.contains(field.fieldId())
          && unmapped.contains(field.fieldId())) {
        columns.put(field.fieldId(), field);
      }
    }
    return columns;
  }

  static Object value(FormFieldDefinition field, String text) {
    Object wire =
        switch (field.type()) {
          case STRING, TEXT -> text;
          default -> FormChoiceValues.wireValue(field.type(), text);
        };
    var normalized = VALUES.normalize(FormLogicalFields.valueType(field), wire);
    FormRecordPayloadCompiler.validateChoice(field, wire);
    return switch (field.type()) {
      case BOOLEAN, INT32 -> wire;
      default -> normalized.canonicalValue();
    };
  }
}
