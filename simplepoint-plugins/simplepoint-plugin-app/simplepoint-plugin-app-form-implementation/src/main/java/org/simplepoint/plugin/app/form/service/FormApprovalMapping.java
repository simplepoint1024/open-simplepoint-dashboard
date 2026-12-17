package org.simplepoint.plugin.app.form.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.simplepoint.calculation.FormulaEngine;
import org.simplepoint.calculation.FormulaException;
import org.simplepoint.calculation.StandardFunctions;
import org.simplepoint.calculation.WorkCalendarLookup;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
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
    return createFanOut(
        plan,
        source,
        target,
        record,
        policy,
        Instant.now(),
        TriggerKind.APPROVED,
        WorkCalendarLookup.DEFAULT);
  }

  static List<FanOutEntry> createFanOut(
      ReceiptPlan plan,
      PublishedApplicationForm source,
      PublishedApplicationForm target,
      ApplicationFormRecordView record,
      Map<String, String> policy,
      @Nullable Instant decidedAt,
      @Nullable TriggerKind decision) {
    return createFanOut(
        plan, source, target, record, policy, decidedAt, decision, WorkCalendarLookup.DEFAULT);
  }

  static List<FanOutEntry> createFanOut(
      ReceiptPlan plan,
      PublishedApplicationForm source,
      PublishedApplicationForm target,
      ApplicationFormRecordView record,
      Map<String, String> policy,
      @Nullable Instant decidedAt,
      @Nullable TriggerKind decision,
      @Nullable WorkCalendarLookup calendars) {
    if (plan.detail() == null || !plan.detail().fanOut()) {
      throw invalid("Fan-out receipt mapping requires a source detail without a target detail");
    }
    Instant effectiveDecidedAt = decidedAt == null ? Instant.now() : decidedAt;
    TriggerKind effectiveDecision = decision == null ? TriggerKind.APPROVED : decision;
    WorkCalendarLookup effectiveCalendars =
        calendars == null ? WorkCalendarLookup.DEFAULT : calendars;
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
    for (var entry : plan.valueFields().entrySet()) {
      base.put(
          entry.getKey(),
          evaluateValue(
              entry.getValue(),
              source,
              target,
              null,
              target.document().fields(),
              entry.getKey(),
              record,
              policy,
              effectiveDecidedAt,
              effectiveDecision,
              effectiveCalendars));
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
    return create(
        plan,
        source,
        target,
        record,
        policy,
        Instant.now(),
        TriggerKind.APPROVED,
        WorkCalendarLookup.DEFAULT);
  }

  static Map<String, Object> create(
      ReceiptPlan plan,
      PublishedApplicationForm source,
      PublishedApplicationForm target,
      ApplicationFormRecordView record,
      Map<String, String> policy,
      @Nullable Instant decidedAt,
      @Nullable TriggerKind decision) {
    return create(
        plan, source, target, record, policy, decidedAt, decision, WorkCalendarLookup.DEFAULT);
  }

  static Map<String, Object> create(
      ReceiptPlan plan,
      PublishedApplicationForm source,
      PublishedApplicationForm target,
      ApplicationFormRecordView record,
      Map<String, String> policy,
      @Nullable Instant decidedAt,
      @Nullable TriggerKind decision,
      @Nullable WorkCalendarLookup calendars) {
    Instant effectiveDecidedAt = decidedAt == null ? Instant.now() : decidedAt;
    TriggerKind effectiveDecision = decision == null ? TriggerKind.APPROVED : decision;
    WorkCalendarLookup effectiveCalendars =
        calendars == null ? WorkCalendarLookup.DEFAULT : calendars;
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
    for (var entry : plan.valueFields().entrySet()) {
      input.put(
          entry.getKey(),
          evaluateValue(
              entry.getValue(),
              source,
              target,
              null,
              target.document().fields(),
              entry.getKey(),
              record,
              policy,
              effectiveDecidedAt,
              effectiveDecision,
              effectiveCalendars));
    }
    if (plan.sourceRecordField() != null) {
      requireSourceRecordTarget(source, target, plan.sourceRecordField());
      input.put(plan.sourceRecordField(), record.id());
    }
    if (!plan.detailRowTemplates().isEmpty()) {
      if (plan.detail() != null) {
        throw invalid("Detail row templates cannot be combined with source detail mapping");
      }
      var generatedByDetail = new LinkedHashMap<String, List<Map<String, Object>>>();
      for (var template : plan.detailRowTemplates()) {
        var targetDetail = detail(target, template.targetDetailId());
        var targetRows =
            generatedByDetail.computeIfAbsent(
                targetDetail.detailId(), ignored -> new ArrayList<>());
        if (template.when() != null
            && !FormExecutionRules.matches(template.when(), source, record, policy)) {
          continue;
        }
        var rowValues = new LinkedHashMap<String, Object>(template.fields().size());
        for (var entry : template.fields().entrySet()) {
          rowValues.put(
              entry.getKey(),
              evaluateValue(
                  entry.getValue(),
                  source,
                  target,
                  targetDetail.detailId(),
                  targetDetail.fields(),
                  entry.getKey(),
                  record,
                  policy,
                  effectiveDecidedAt,
                  effectiveDecision,
                  effectiveCalendars));
        }
        targetRows.add(Map.of("values", Collections.unmodifiableMap(rowValues)));
      }
      generatedByDetail.forEach((detailId, rows) -> input.put(detailId, List.copyOf(rows)));
      return input;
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

  static FormulaEngine.CompiledFormula compileFormula(
      String expression, Instant decisionTime, @Nullable WorkCalendarLookup calendars) {
    try {
      return new FormulaEngine(
              StandardFunctions.all(calendars == null ? WorkCalendarLookup.DEFAULT : calendars),
              Clock.fixed(decisionTime == null ? Instant.EPOCH : decisionTime, ZoneOffset.UTC))
          .compile(expression);
    } catch (FormulaException failure) {
      throw invalid("Invalid receipt calculation");
    }
  }

  static FormExecutionPlan.Target receiptReference(String name) {
    try {
      if (name.startsWith("parent.")) {
        return new FormExecutionPlan.Target(null, name.substring("parent.".length()));
      }
      int dot = name.indexOf('.');
      if (dot > 0 && dot < name.length() - 1 && name.indexOf('.', dot + 1) < 0) {
        return new FormExecutionPlan.Target(name.substring(0, dot), name.substring(dot + 1));
      }
      return new FormExecutionPlan.Target(null, name);
    } catch (IllegalArgumentException failure) {
      throw invalid("Invalid receipt calculation field reference");
    }
  }

  private static Object evaluateValue(
      FormExecutionPlan.Value value,
      PublishedApplicationForm source,
      PublishedApplicationForm target,
      @Nullable String targetDetailId,
      List<FormFieldDefinition> targetFields,
      String targetFieldId,
      ApplicationFormRecordView record,
      Map<String, String> policy,
      Instant decidedAt,
      TriggerKind decision,
      WorkCalendarLookup calendars) {
    return switch (value.source()) {
      case CONSTANT -> {
        var targetField = field(targetFields, targetFieldId);
        yield FormWritebackMapping.constant(value.constant(), targetField);
      }
      case SNAPSHOT -> {
        var snap = value.snapshot();
        if (snap.detailId() != null) {
          throw invalid("Receipt snapshot value must reference a main source field");
        }
        var sourceField = receiptField(source.document().fields(), snap.fieldId());
        var targetField = receiptField(targetFields, targetFieldId);
        if (sourceField.type() != targetField.type()) {
          throw invalid("Approval field types are incompatible");
        }
        requireCompatibleReference(source, null, sourceField, target, targetDetailId, targetField);
        Object raw = read(sourceField, source.physicalModelId(), record.values(), policy);
        yield referenceField(targetField) ? raw : wireValue(targetField, raw);
      }
      case DECIDED_AT -> {
        var targetField = field(targetFields, targetFieldId);
        requireTimeTarget(targetField);
        yield wireValue(targetField, FormWritebackMapping.instant(decidedAt, targetField));
      }
      case DECISION -> {
        var targetField = field(targetFields, targetFieldId);
        requireTextTarget(targetField);
        yield wireValue(targetField, decision.name());
      }
      case CALCULATION -> {
        var targetField = field(targetFields, targetFieldId);
        var compiled = compileFormula(value.calculation().expression(), decidedAt, calendars);
        Object evaluated = evaluateFormula(source, record, compiled, policy);
        yield wireValue(targetField, evaluated);
      }
      case RECEIPT -> throw invalid("Receipt value source is not supported for receipt creation");
    };
  }

  private static Object evaluateFormula(
      PublishedApplicationForm source,
      ApplicationFormRecordView record,
      FormulaEngine.CompiledFormula formula,
      Map<String, String> policy) {
    var targets = new LinkedHashMap<String, FormExecutionPlan.Target>();
    for (String ref : formula.references()) {
      var refTarget = receiptReference(ref);
      requireReadableFormulaTarget(source, refTarget, policy);
      targets.put(ref, refTarget);
    }
    try {
      return formula.evaluate(
          name -> {
            var refTarget = targets.get(name);
            if (refTarget == null) {
              refTarget = receiptReference(name);
              requireReadableFormulaTarget(source, refTarget, policy);
            }
            if (refTarget.detailId() == null) {
              var sourceField = receiptField(source.document().fields(), refTarget.fieldId());
              Object raw = read(sourceField, source.physicalModelId(), record.values(), policy);
              return typedSourceValue(sourceField, raw);
            }
            var sourceDetail = detail(source, refTarget.detailId());
            var sourceField = receiptField(sourceDetail.fields(), refTarget.fieldId());
            String detailModel =
                FormDetailRecordCoordinator.reference(source, sourceDetail.detailId())
                    .physicalModelId();
            if (!record.values().containsKey(sourceDetail.detailId())) {
              throw new ApplicationFormException(
                  ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
                  "An approval source detail is unavailable under the current policy");
            }
            var detailRows =
                FormDetailRecordCoordinator.parseRows(
                    record.values().get(sourceDetail.detailId()));
            var items = new ArrayList<Object>(detailRows.size());
            for (var detailRow : detailRows) {
              Object raw = read(sourceField, detailModel, detailRow.values(), policy);
              items.add(typedSourceValue(sourceField, raw));
            }
            return Collections.unmodifiableList(items);
          });
    } catch (FormulaException failure) {
      throw invalid("Receipt calculation failed");
    }
  }

  private static void requireReadableFormulaTarget(
      PublishedApplicationForm source,
      FormExecutionPlan.Target refTarget,
      Map<String, String> policy) {
    if (refTarget.detailId() == null) {
      var sourceField = receiptField(source.document().fields(), refTarget.fieldId());
      String access =
          RecordPermissionModel.access(
              policy, source.physicalModelId(), sourceField.fieldId(), sourceField.storageCode());
      if (!FormExecutionFields.readable(access)) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
            "An approval source field is unavailable under the current policy");
      }
      return;
    }
    var sourceDetail = detail(source, refTarget.detailId());
    var sourceField = receiptField(sourceDetail.fields(), refTarget.fieldId());
    String detailModel =
        FormDetailRecordCoordinator.reference(source, sourceDetail.detailId()).physicalModelId();
    String access =
        RecordPermissionModel.access(
            policy, detailModel, sourceField.fieldId(), sourceField.storageCode());
    if (!FormExecutionFields.readable(access)) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "An approval source field is unavailable under the current policy");
    }
  }

  private static Object typedSourceValue(FormFieldDefinition field, Object raw) {
    if (raw == null) {
      return null;
    }
    try {
      return FormCalculationValues.typed(field, raw);
    } catch (FormulaException failure) {
      throw invalid("Invalid receipt calculation source value");
    }
  }

  private static Object wireValue(FormFieldDefinition targetField, Object value) {
    try {
      return FormCalculationValues.wire(targetField, FormCalculationValues.typed(targetField, value));
    } catch (FormulaException failure) {
      throw invalid("The mapped receipt value violates its field definition");
    }
  }

  static void requireTextTarget(FormFieldDefinition field) {
    if (field.type() != FormFieldType.STRING && field.type() != FormFieldType.TEXT) {
      throw invalid("This receipt value source requires a text field");
    }
  }

  static void requireTimeTarget(FormFieldDefinition field) {
    if (field.type() != FormFieldType.DATE && field.type() != FormFieldType.DATETIME) {
      throw invalid("This receipt value source requires a date or timestamp field");
    }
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
