package org.simplepoint.plugin.app.form.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormCondition;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.DetailRowTemplate;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Receipt;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Spec;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.service.FormExecutionRuleStore.Scope;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;

/** Compiles authored action inputs into the same typed commands used at dispatch. */
final class FormExecutionRules {
  private FormExecutionRules() {}

  static PublishedRule compile(Scope scope, Spec spec, int version) {
    var form = scope.form();
    var binding = scope.binding();
    try {
      return switch (spec.action()) {
        case NONE -> new PublishedRule(version, null, null, null, spec.plan());
        case CREATE_RECEIPT -> {
          var r = spec.receipt();
          yield new PublishedRule(
              version,
              spec.condition(),
              new ReceiptPlan(
                  version,
                  form.tenantId(),
                  form.applicationId(),
                  form.pageId(),
                  form.formId(),
                  form.formVersion(),
                  binding.definitionId(),
                  binding.definitionVersion(),
                  r.effectiveTargetApplicationId(form.applicationId()),
                  r.targetPageId(),
                  r.targetFormId(),
                  r.targetFormVersion(),
                  r.sourceRecordField(),
                  r.fields(),
                  detailMapping(r),
                  r.targetState(),
                  r.constants(),
                  r.valueFields(),
                  r.detailRowTemplates()),
              null,
              null);
        }
        case REQUEST_EXTERNAL_RESULT ->
            new PublishedRule(version, spec.condition(), null, spec.external().clientId(), null);
      };
    } catch (IllegalArgumentException | java.time.DateTimeException failure) {
      throw FormApprovalMapping.invalid("Invalid execution action parameters");
    }
  }

  private static ReceiptDetail detailMapping(Receipt receipt) {
    if (receipt.sourceDetailId() == null
        && receipt.targetDetailId() == null
        && receipt.sourceRowField() == null
        && receipt.detailFields().isEmpty()) {
      return null;
    }
    return new ReceiptDetail(
        receipt.sourceDetailId(),
        receipt.targetDetailId(),
        receipt.sourceRowField(),
        receipt.detailFields());
  }

  static boolean matches(
      FormCondition condition,
      PublishedApplicationForm form,
      ApplicationFormRecordView record,
      Map<String, String> policy) {
    return matches(condition, form, record.values(), policy);
  }

  static boolean matches(
      FormCondition condition,
      PublishedApplicationForm form,
      Map<String, Object> projected,
      Map<String, String> policy) {
    if (condition == null) {
      return true;
    }
    var values = new LinkedHashMap<String, Object>();
    var types = new LinkedHashMap<String, FormFieldType>();
    for (String id : fieldIds(condition)) {
      var field = FormApprovalMapping.receiptField(form.document().fields(), id);
      values.put(id, FormApprovalMapping.read(field, form.physicalModelId(), projected, policy));
      types.put(id, field.type());
    }
    return FormRuleEvaluator.matches(condition, values, types);
  }

  static List<String> fieldIds(FormCondition condition) {
    if (condition == null) {
      return List.of();
    }
    var nodes = new ArrayDeque<FormCondition>();
    var fields = new java.util.LinkedHashSet<String>();
    nodes.add(condition);
    while (!nodes.isEmpty()) {
      var node = nodes.removeFirst();
      if (node.fieldId() != null) {
        fields.add(node.fieldId());
      }
      if (node.compareFieldId() != null) {
        fields.add(node.compareFieldId());
      }
      nodes.addAll(node.children());
    }
    return List.copyOf(fields);
  }

  static boolean storedScalar(org.simplepoint.plugin.app.form.api.model.FormFieldDefinition field) {
    return field.type() != FormFieldType.JSON
        && (field.storageMode() == FormStorageMode.STORED
            || field.storageMode() == FormStorageMode.COMPUTED && field.calculation() != null);
  }

  /** Fields eligible for declarative execution-rule conditions (scalars plus reference pointers). */
  static boolean conditionField(
      org.simplepoint.plugin.app.form.api.model.FormFieldDefinition field) {
    return storedScalar(field) || FormApprovalMapping.referenceField(field);
  }

  record ReceiptPlan(
      int revision,
      String tenantId,
      String applicationId,
      String sourcePageId,
      String sourceFormId,
      int sourceFormVersion,
      String definitionId,
      int definitionVersion,
      @JsonInclude(JsonInclude.Include.NON_NULL) String targetApplicationId,
      String targetPageId,
      String targetFormId,
      int targetFormVersion,
      String sourceRecordField,
      Map<String, String> fields,
      ReceiptDetail detail,
      FormRecordState targetState,
      Map<String, FormValue> constants,
      @JsonInclude(JsonInclude.Include.NON_EMPTY)
          Map<String, FormExecutionPlan.Value> valueFields,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<DetailRowTemplate> detailRowTemplates) {
    ReceiptPlan(
        int revision,
        String tenantId,
        String applicationId,
        String sourcePageId,
        String sourceFormId,
        int sourceFormVersion,
        String definitionId,
        int definitionVersion,
        String targetPageId,
        String targetFormId,
        int targetFormVersion,
        String sourceRecordField,
        Map<String, String> fields,
        ReceiptDetail detail) {
      this(
          revision,
          tenantId,
          applicationId,
          sourcePageId,
          sourceFormId,
          sourceFormVersion,
          definitionId,
          definitionVersion,
          applicationId,
          targetPageId,
          targetFormId,
          targetFormVersion,
          sourceRecordField,
          fields,
          detail,
          null,
          Map.of(),
          Map.of(),
          List.of());
    }

    ReceiptPlan(
        int revision,
        String tenantId,
        String applicationId,
        String sourcePageId,
        String sourceFormId,
        int sourceFormVersion,
        String definitionId,
        int definitionVersion,
        String targetPageId,
        String targetFormId,
        int targetFormVersion,
        String sourceRecordField,
        Map<String, String> fields,
        ReceiptDetail detail,
        FormRecordState targetState,
        Map<String, FormValue> constants) {
      this(
          revision,
          tenantId,
          applicationId,
          sourcePageId,
          sourceFormId,
          sourceFormVersion,
          definitionId,
          definitionVersion,
          applicationId,
          targetPageId,
          targetFormId,
          targetFormVersion,
          sourceRecordField,
          fields,
          detail,
          targetState,
          constants,
          Map.of(),
          List.of());
    }

    ReceiptPlan(
        int revision,
        String tenantId,
        String applicationId,
        String sourcePageId,
        String sourceFormId,
        int sourceFormVersion,
        String definitionId,
        int definitionVersion,
        String targetApplicationId,
        String targetPageId,
        String targetFormId,
        int targetFormVersion,
        String sourceRecordField,
        Map<String, String> fields,
        ReceiptDetail detail,
        FormRecordState targetState,
        Map<String, FormValue> constants) {
      this(
          revision,
          tenantId,
          applicationId,
          sourcePageId,
          sourceFormId,
          sourceFormVersion,
          definitionId,
          definitionVersion,
          targetApplicationId,
          targetPageId,
          targetFormId,
          targetFormVersion,
          sourceRecordField,
          fields,
          detail,
          targetState,
          constants,
          Map.of(),
          List.of());
    }

    ReceiptPlan {
      if (targetApplicationId == null || targetApplicationId.isBlank()) {
        targetApplicationId = applicationId;
      }
      for (String id :
          new String[] {
            tenantId,
            applicationId,
            sourcePageId,
            sourceFormId,
            definitionId,
            targetApplicationId,
            targetPageId,
            targetFormId
          }) {
        identifier(id);
      }
      if (sourceRecordField != null) {
        identifier(sourceRecordField);
      }
      if (revision < 1
          || sourceFormVersion < 1
          || definitionVersion < 1
          || targetFormVersion < 1
          || sourcePageId.equals(targetPageId)
          || sourceFormId.equals(targetFormId)) {
        throw new IllegalArgumentException("Invalid downstream draft execution binding");
      }
      if (targetState != null
          && targetState != FormRecordState.DRAFT
          && targetState != FormRecordState.SUBMITTED) {
        throw new IllegalArgumentException("Unsupported downstream target record state");
      }
      fields = mapping(fields, sourceRecordField);
      constants = constants == null ? Map.of() : Map.copyOf(constants);
      if (constants.size() > 32) {
        throw new IllegalArgumentException("Too many downstream constant assignments");
      }
      var mappedTargets = new java.util.HashSet<>(fields.values());
      if (detail != null && detail.fanOut()) {
        for (String detailTarget : detail.fields().values()) {
          if (detailTarget.equals(sourceRecordField) || !mappedTargets.add(detailTarget)) {
            throw new IllegalArgumentException("Conflicting downstream fan-out target field");
          }
        }
        if (detail.sourceRowField() != null
            && (detail.sourceRowField().equals(sourceRecordField)
                || !mappedTargets.add(detail.sourceRowField()))) {
          throw new IllegalArgumentException("Conflicting downstream fan-out source row field");
        }
      }
      for (var entry : constants.entrySet()) {
        identifier(entry.getKey());
        if (entry.getValue() == null
            || entry.getKey().equals(sourceRecordField)
            || !mappedTargets.add(entry.getKey())) {
          throw new IllegalArgumentException("Conflicting downstream constant target");
        }
      }
      if (valueFields == null || valueFields.isEmpty()) {
        valueFields = Map.of();
      } else {
        if (valueFields.size() > Receipt.MAX_VALUE_FIELDS) {
          throw new IllegalArgumentException("Too many downstream dynamic value assignments");
        }
        var normalized = new LinkedHashMap<String, FormExecutionPlan.Value>(valueFields.size());
        for (var entry : valueFields.entrySet()) {
          identifier(entry.getKey());
          if (entry.getValue() == null
              || entry.getValue().source() == FormExecutionPlan.Source.RECEIPT
              || entry.getKey().equals(sourceRecordField)
              || !mappedTargets.add(entry.getKey())) {
            throw new IllegalArgumentException("Conflicting or invalid downstream value target");
          }
          normalized.put(entry.getKey(), entry.getValue());
        }
        valueFields = Collections.unmodifiableMap(normalized);
      }
      if (detailRowTemplates == null || detailRowTemplates.isEmpty()) {
        detailRowTemplates = List.of();
      } else {
        if (detailRowTemplates.size() > Receipt.MAX_DETAIL_ROW_TEMPLATES) {
          throw new IllegalArgumentException("Too many downstream detail row templates");
        }
        for (var template : detailRowTemplates) {
          if (template == null) {
            throw new IllegalArgumentException("Downstream detail row template cannot be null");
          }
        }
        detailRowTemplates = List.copyOf(detailRowTemplates);
      }
      if (!detailRowTemplates.isEmpty() && detail != null) {
        throw new IllegalArgumentException(
            "Detail row templates cannot be combined with source detail mapping");
      }
      if (sourceRecordField == null
          && fields.isEmpty()
          && constants.isEmpty()
          && valueFields.isEmpty()
          && detailRowTemplates.isEmpty()
          && (detail == null || !detail.fanOut())) {
        throw new IllegalArgumentException("Downstream receipt requires at least one target value");
      }
    }

    FormRecordState effectiveTargetState() {
      return targetState == null ? FormRecordState.DRAFT : targetState;
    }
  }

  record ReceiptDetail(
      String sourceId, String targetId, String sourceRowField, Map<String, String> fields) {
    ReceiptDetail {
      identifier(sourceId);
      if (targetId != null) {
        identifier(targetId);
        identifier(sourceRowField);
      } else if (sourceRowField != null) {
        identifier(sourceRowField);
      }
      fields = mapping(fields, sourceRowField);
      if (fields.isEmpty()) {
        throw new IllegalArgumentException("Downstream detail mapping is empty");
      }
    }

    /** Returns whether each source detail row fans out into its own target root record. */
    boolean fanOut() {
      return targetId == null;
    }
  }

  private static Map<String, String> mapping(Map<String, String> fields, String reserved) {
    var result = fields == null ? Map.<String, String>of() : Map.copyOf(fields);
    if (result.size() > 32
        || reserved != null && result.containsValue(reserved)
        || result.values().stream().distinct().count() != result.size()) {
      throw new IllegalArgumentException("Invalid downstream field mapping");
    }
    result.forEach(
        (source, target) -> {
          identifier(source);
          identifier(target);
        });
    return result;
  }

  private static void identifier(String value) {
    if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}")) {
      throw new IllegalArgumentException("Invalid execution binding identifier");
    }
  }

  record PublishedRule(
      int version,
      FormCondition condition,
      ReceiptPlan receipt,
      String externalClient,
      FormExecutionPlan executionPlan) {}
}
