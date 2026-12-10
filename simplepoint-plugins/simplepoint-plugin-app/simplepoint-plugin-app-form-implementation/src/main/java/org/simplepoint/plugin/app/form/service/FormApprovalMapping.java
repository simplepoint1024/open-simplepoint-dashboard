package org.simplepoint.plugin.app.form.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.service.FormExecutionRules.ReceiptPlan;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;

/**
 * Projects approved immutable values by stable field IDs, carrying source row identity explicitly.
 */
final class FormApprovalMapping {
  private FormApprovalMapping() {}

  static Map<String, Object> create(
      ReceiptPlan plan,
      PublishedApplicationForm source,
      PublishedApplicationForm target,
      ApplicationFormRecordView record,
      Map<String, String> policy) {
    var input =
        convert(
            plan.fields(),
            source.document().fields(),
            target.document().fields(),
            source.physicalModelId(),
            record.values(),
            policy);
    requireRecordIdTarget(field(target.document().fields(), plan.sourceRecordField()));
    input.put(plan.sourceRecordField(), record.id());
    if (plan.detail() == null) {
      return input;
    }
    var sourceDetail = detail(source, plan.detail().sourceId());
    var targetDetail = detail(target, plan.detail().targetId());
    requireRecordIdTarget(field(targetDetail.fields(), plan.detail().sourceRowField()));
    var rows = rows(record, sourceDetail);
    if (rows.isEmpty()) {
      throw invalid("Downstream draft requires at least one approved source line");
    }
    String model =
        FormDetailRecordCoordinator.reference(source, sourceDetail.detailId()).physicalModelId();
    input.put(
        targetDetail.detailId(),
        rows.stream()
            .map(
                row -> {
                  var values =
                      convert(
                          plan.detail().fields(),
                          sourceDetail.fields(),
                          targetDetail.fields(),
                          model,
                          row.values(),
                          policy);
                  values.put(plan.detail().sourceRowField(), row.id());
                  return Map.of("values", values);
                })
            .toList());
    return input;
  }

  private static List<FormDetailRecordCoordinator.DetailRow> rows(
      ApplicationFormRecordView record, FormDetailDefinition detail) {
    var rows =
        FormDetailRecordCoordinator.parseRows(
            record.values().getOrDefault(detail.detailId(), List.of()));
    if (rows.stream().anyMatch(row -> row.id() == null)) {
      throw invalid("Approved source line has no persisted identity");
    }
    return rows;
  }

  private static Map<String, Object> convert(
      Map<String, String> mapping,
      List<FormFieldDefinition> from,
      List<FormFieldDefinition> to,
      String sourceModel,
      Map<String, Object> values,
      Map<String, String> policy) {
    var result = new LinkedHashMap<String, Object>();
    mapping.forEach(
        (source, target) -> {
          var input = field(from, source);
          var output = field(to, target);
          if (input.type() != output.type()) {
            throw invalid("Approval field types are incompatible");
          }
          result.put(target, read(input, sourceModel, values, policy));
        });
    return result;
  }

  static Object read(
      FormFieldDefinition field,
      String model,
      Map<String, Object> values,
      Map<String, String> policy) {
    String access =
        RecordPermissionModel.access(policy, model, field.fieldId(), field.storageCode());
    if ("HIDDEN".equals(access)
        || "MASKED".equals(access)
        || !values.containsKey(field.fieldId())) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "An approval source field is unavailable under the current policy");
    }
    Object value = values.get(field.fieldId());
    if (value != null
        && !(value instanceof Number || value instanceof Boolean || value instanceof String)) {
      throw invalid("Invalid approval source value");
    }
    return value;
  }

  static FormFieldDefinition field(List<FormFieldDefinition> fields, String id) {
    return fields.stream()
        .filter(field -> id.equals(field.fieldId()) && FormExecutionRules.storedScalar(field))
        .findFirst()
        .orElseThrow(() -> invalid("Approval mapping must reference a stored scalar field"));
  }

  static boolean referenceField(FormFieldDefinition field) {
    return field.storageMode() == FormStorageMode.REFERENCE && field.type() == FormFieldType.UUID;
  }

  static FormFieldDefinition referenceField(PublishedApplicationForm form, String id) {
    return form.document().fields().stream()
        .filter(
            field ->
                id.equals(field.fieldId())
                    && referenceField(field)
                    && FormRelationDocumentValidator.isReference(form.document(), null, id))
        .findFirst()
        .orElseThrow(() -> invalid("Approval mapping requires a published record reference"));
  }

  static String readReference(
      PublishedApplicationForm form,
      ApplicationFormRecordView record,
      String id,
      Map<String, String> policy) {
    Object value = read(referenceField(form, id), form.physicalModelId(), record.values(), policy);
    if (value instanceof String reference && !reference.isBlank()) {
      return reference;
    }
    throw invalid("An approved record reference is missing");
  }

  static void requireIdentityField(List<FormFieldDefinition> fields, String id) {
    requireIdentityField(field(fields, id));
  }

  static void requireIdentityField(FormFieldDefinition field) {
    var type = field.type();
    if (type != FormFieldType.STRING && type != FormFieldType.UUID) {
      throw invalid("Source identity needs a string or UUID field");
    }
  }

  static void requireRecordIdTarget(FormFieldDefinition field) {
    requireIdentityField(field);
    if (field.type() == FormFieldType.STRING && field.length() != null && field.length() < 36) {
      throw invalid("A source record or row identity needs space for a UUID");
    }
  }

  static FormDetailDefinition detail(PublishedApplicationForm form, String id) {
    return form.document().details().stream()
        .filter(item -> item.detailId().equals(id))
        .findFirst()
        .orElseThrow(() -> invalid("Approval mapping references an unknown detail"));
  }

  static ApplicationFormException invalid(String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, message);
  }
}
