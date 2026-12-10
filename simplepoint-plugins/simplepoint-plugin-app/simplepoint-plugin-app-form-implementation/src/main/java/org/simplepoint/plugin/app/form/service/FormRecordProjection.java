package org.simplepoint.plugin.app.form.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordFilter;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordSort;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.record.RecordFilter;
import org.simplepoint.plugin.dna.runtime.api.record.RecordFilterOperator;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.plugin.dna.runtime.api.record.RecordSchemaReference;
import org.simplepoint.plugin.dna.runtime.api.record.RecordSort;
import org.simplepoint.plugin.dna.runtime.api.record.RecordSortDirection;
import org.simplepoint.plugin.dna.runtime.api.record.RecordView;

/** Maps published logical fields to DNA queries and rows back to form record views. */
final class FormRecordProjection {
  private static final String RECORD_STATE_FIELD = "recordState";

  private FormRecordProjection() {}

  static ApplicationFormRecordView view(final RecordView record, final FieldMapping mapping) {
    Object stateValue = record.values().get(FormStorageProjectionCompiler.RECORD_STATE_CODE);
    FormRecordState state;
    try {
      state = FormRecordState.valueOf(String.valueOf(stateValue));
    } catch (RuntimeException exception) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_OPERATION_FAILED,
          "The stored form record state is invalid",
          exception);
    }
    Map<String, Object> values = new LinkedHashMap<>();
    record
        .values()
        .forEach(
            (code, value) -> {
              String fieldId = mapping.idsByCode().get(code);
              if (fieldId != null) {
                values.put(
                    fieldId,
                    FormChoiceValues.displayValue(mapping.fieldsById().get(fieldId), value));
              }
            });
    return new ApplicationFormRecordView(
        record.id(),
        record.version(),
        state,
        values,
        FormRecordSystemFields.fromStorage(record.values()));
  }

  static FieldMapping mapping(final PublishedApplicationForm form) {
    Map<String, String> codesById =
        form.document().fields().stream()
            .filter(FormFieldDefinition::persistent)
            .collect(
                Collectors.toMap(
                    FormFieldDefinition::fieldId,
                    FormFieldDefinition::storageCode,
                    (left, right) -> left,
                    LinkedHashMap::new));
    Map<String, String> idsByCode =
        codesById.entrySet().stream()
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getValue, Map.Entry::getKey));
    Map<String, FormFieldDefinition> fieldsById =
        form.document().fields().stream()
            .collect(Collectors.toUnmodifiableMap(FormFieldDefinition::fieldId, field -> field));
    return new FieldMapping(
        java.util.Collections.unmodifiableMap(codesById), idsByCode, fieldsById);
  }

  static List<String> projection(
      final List<String> requested,
      final FieldMapping mapping,
      final PublishedApplicationForm form,
      final DnaInvocationContext context) {
    List<String> ids =
        requested == null || requested.isEmpty()
            ? visibleFieldIds(mapping, form, context)
            : List.copyOf(requested);
    var result = new java.util.LinkedHashSet<String>();
    ids.forEach(id -> result.add(mapping.code(id)));
    result.add(FormStorageProjectionCompiler.RECORD_STATE_CODE);
    String prefix = RecordPermissionModel.key(form.physicalModelId()) + "#";
    for (var field : org.simplepoint.plugin.dna.runtime.api.record.RecordSystemField.values()) {
      if (!"HIDDEN".equals(context.fieldPermissions().get(prefix + field.storageCode()))) {
        result.add(field.storageCode());
      }
    }
    return List.copyOf(result);
  }

  private static List<String> visibleFieldIds(
      final FieldMapping mapping,
      final PublishedApplicationForm form,
      final DnaInvocationContext context) {
    if (context.fieldPermissions().isEmpty()) {
      return List.copyOf(mapping.codesById().keySet());
    }
    return mapping.codesById().entrySet().stream()
        .filter(
            entry ->
                !"HIDDEN"
                    .equals(
                        RecordPermissionModel.access(
                            context.fieldPermissions(),
                            form.physicalModelId(),
                            entry.getKey(),
                            entry.getValue())))
        .map(Map.Entry::getKey)
        .toList();
  }

  static RecordFilter filter(final ApplicationFormRecordFilter filter, final FieldMapping mapping) {
    if (filter == null) {
      return null;
    }
    RecordFilterOperator operator = RecordFilterOperator.valueOf(filter.operator().name());
    return new RecordFilter(
        operator,
        operator.group() ? null : mapping.code(filter.fieldId()),
        filter.values(),
        filter.children().stream().map(child -> filter(child, mapping)).toList());
  }

  static List<RecordSort> sorts(
      final List<ApplicationFormRecordSort> sorts, final FieldMapping mapping) {
    if (sorts == null) {
      return List.of();
    }
    return sorts.stream()
        .map(
            sort ->
                new RecordSort(
                    mapping.code(sort.fieldId()),
                    RecordSortDirection.valueOf(sort.direction().name())))
        .toList();
  }

  static RecordSchemaReference schema(final PublishedApplicationForm form) {
    return new RecordSchemaReference(form.physicalModelVersion(), form.storageChecksum());
  }

  private static ApplicationFormException invalid(final String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, message);
  }

  record FieldMapping(
      Map<String, String> codesById,
      Map<String, String> idsByCode,
      Map<String, FormFieldDefinition> fieldsById) {

    private String code(final String fieldId) {
      if (RECORD_STATE_FIELD.equals(fieldId)) {
        return FormStorageProjectionCompiler.RECORD_STATE_CODE;
      }
      var system =
          org.simplepoint.plugin.dna.runtime.api.record.RecordSystemField.findProperty(fieldId);
      if (system != null) {
        return system.storageCode();
      }
      String code = codesById.get(fieldId);
      if (code == null) {
        throw invalid("Record query references an unknown form field");
      }
      return code;
    }
  }
}
