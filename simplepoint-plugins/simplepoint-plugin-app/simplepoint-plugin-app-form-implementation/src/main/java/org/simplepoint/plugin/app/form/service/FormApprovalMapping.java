package org.simplepoint.plugin.app.form.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

  /** One target root record payload produced by detail-row fan-out receipt creation. */
  record FanOutEntry(String rowId, Map<String, Object> values) {}

  static List<FanOutEntry> createFanOut(
      ReceiptPlan plan,
      PublishedApplicationForm source,
      PublishedApplicationForm target,
      ApplicationFormRecordView record,
      Map<String, String> policy) {
    if (plan.detail() == null || !plan.detail().fanOut()) {
      throw invalid("Fan-out receipt mapping requires a source detail without a target detail");
    }
    var base =
        convert(
            plan.fields(),
            source,
            null,
            source.document().fields(),
            target,
            null,
            target.document().fields(),
            source.physicalModelId(),
            record.values(),
            policy);
    for (var constant : plan.constants().entrySet()) {
      var targetField = field(target.document().fields(), constant.getKey());
      base.put(
          constant.getKey(),
          FormWritebackMapping.constant(constant.getValue(), targetField));
    }
    if (plan.sourceRecordField() != null) {
      requireSourceRecordTarget(source, target, plan.sourceRecordField());
      base.put(plan.sourceRecordField(), record.id());
    }
    var sourceDetail = detail(source, plan.detail().sourceId());
    if (plan.detail().sourceRowField() != null) {
      requireRecordIdTarget(field(target.document().fields(), plan.detail().sourceRowField()));
    }
    var rows = rows(record, sourceDetail);
    if (rows.isEmpty()) {
      throw invalid("Downstream fan-out requires at least one approved source line");
    }
    String model =
        FormDetailRecordCoordinator.reference(source, sourceDetail.detailId()).physicalModelId();
    return rows.stream()
        .map(
            row -> {
              var values = new LinkedHashMap<String, Object>(base);
              values.putAll(
                  convert(
                      plan.detail().fields(),
                      source,
                      sourceDetail.detailId(),
                      sourceDetail.fields(),
                      target,
                      null,
                      target.document().fields(),
                      model,
                      row.values(),
                      policy));
              if (plan.detail().sourceRowField() != null) {
                values.put(plan.detail().sourceRowField(), row.id());
              }
              return new FanOutEntry(row.id(), values);
            })
        .toList();
  }

  static Map<String, Object> create(
      ReceiptPlan plan,
      PublishedApplicationForm source,
      PublishedApplicationForm target,
      ApplicationFormRecordView record,
      Map<String, String> policy) {
    var input =
        convert(
            plan.fields(),
            source,
            null,
            source.document().fields(),
            target,
            null,
            target.document().fields(),
            source.physicalModelId(),
            record.values(),
            policy);
    for (var constant : plan.constants().entrySet()) {
      var targetField = field(target.document().fields(), constant.getKey());
      input.put(
          constant.getKey(),
          FormWritebackMapping.constant(constant.getValue(), targetField));
    }
    if (plan.sourceRecordField() != null) {
      requireSourceRecordTarget(source, target, plan.sourceRecordField());
      input.put(plan.sourceRecordField(), record.id());
    }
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
                          source,
                          sourceDetail.detailId(),
                          sourceDetail.fields(),
                          target,
                          targetDetail.detailId(),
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
      PublishedApplicationForm sourceForm,
      String sourceDetailId,
      List<FormFieldDefinition> from,
      PublishedApplicationForm targetForm,
      String targetDetailId,
      List<FormFieldDefinition> to,
      String sourceModel,
      Map<String, Object> values,
      Map<String, String> policy) {
    var result = new LinkedHashMap<String, Object>();
    mapping.forEach(
        (source, target) -> {
          var input = receiptField(from, source);
          var output = receiptField(to, target);
          if (input.type() != output.type()) {
            throw invalid("Approval field types are incompatible");
          }
          requireCompatibleReference(
              sourceForm, sourceDetailId, input, targetForm, targetDetailId, output);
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

  static FormFieldDefinition receiptField(List<FormFieldDefinition> fields, String id) {
    return fields.stream()
        .filter(
            field ->
                id.equals(field.fieldId())
                    && (FormExecutionRules.storedScalar(field) || referenceField(field)))
        .findFirst()
        .orElseThrow(
            () -> invalid("Approval mapping must reference a stored scalar or reference field"));
  }

  static String referenceTargetKey(
      PublishedApplicationForm form, String detailId, String fieldId) {
    return form.document().relations().stream()
        .filter(
            relation ->
                !relation.retired()
                    && relation.sourceField() != null
                    && Objects.equals(detailId, relation.sourceField().detailId())
                    && fieldId.equals(relation.sourceField().fieldId()))
        .map(relation -> relation.target().applicationId() + ":" + relation.target().formId())
        .findFirst()
        .orElse(null);
  }

  static void requireCompatibleReference(
      PublishedApplicationForm sourceForm,
      String sourceDetailId,
      FormFieldDefinition input,
      PublishedApplicationForm targetForm,
      String targetDetailId,
      FormFieldDefinition output) {
    boolean sourceRef = referenceField(input);
    boolean targetRef = referenceField(output);
    if (!sourceRef && !targetRef) {
      return;
    }
    if (!sourceRef || !targetRef) {
      throw invalid("Reference fields can only map to reference fields of the same target form");
    }
    String sourceTarget = referenceTargetKey(sourceForm, sourceDetailId, input.fieldId());
    String targetTarget = referenceTargetKey(targetForm, targetDetailId, output.fieldId());
    if (sourceTarget == null || !sourceTarget.equals(targetTarget)) {
      throw invalid("Mapped reference fields must target the same published form");
    }
  }

  static void requireSourceRecordTarget(
      PublishedApplicationForm source, PublishedApplicationForm target, String fieldId) {
    var candidate = receiptField(target.document().fields(), fieldId);
    if (referenceField(candidate)) {
      String refTarget = referenceTargetKey(target, null, fieldId);
      String expected = source.applicationId() + ":" + source.formId();
      if (!expected.equals(refTarget)) {
        throw invalid("A reference source record field must target the source form");
      }
      return;
    }
    requireRecordIdTarget(candidate);
  }

  static boolean referenceField(FormFieldDefinition field) {
    return field.storageMode() == FormStorageMode.REFERENCE && field.type() == FormFieldType.UUID;
  }

  static FormFieldDefinition referenceField(PublishedApplicationForm form, String id) {
    return referenceField(form, null, id);
  }

  static FormFieldDefinition referenceField(
      PublishedApplicationForm form, String detailId, String id) {
    var fields =
        detailId == null ? form.document().fields() : detail(form, detailId).fields();
    return fields.stream()
        .filter(
            field ->
                id.equals(field.fieldId())
                    && referenceField(field)
                    && FormRelationDocumentValidator.isReference(form.document(), detailId, id))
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
