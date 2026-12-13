package org.simplepoint.plugin.app.form.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeCapabilities;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;

final class FormExecutionFields {
  private FormExecutionFields() {}

  static FormExecutionRule.FieldCatalog project(
      PublishedApplicationForm form,
      Map<String, String> policy,
      ApplicationFormRuntimeCapabilities capabilities,
      boolean includeMasked) {
    var componentTypes = componentTypesByField(form.document());
    var fields =
        fields(
            form.document().fields(),
            form.physicalModelId(),
            policy,
            capabilities.canCreate(),
            includeMasked,
            componentTypes);
    var details =
        form.document().details().stream()
            .map(
                detail ->
                    new FormExecutionRule.Detail(
                        detail.detailId(),
                        detail.label(),
                        detail.labelLocalization(),
                        detailFields(
                            form,
                            detail.detailId(),
                            detail.fields(),
                            FormDetailRecordCoordinator.reference(form, detail.detailId())
                                .physicalModelId(),
                            policy,
                            capabilities.canCreate(),
                            includeMasked)))
            .toList();
    return new FormExecutionRule.FieldCatalog(
        fields, details, capabilities.canCreate(), capabilities.canStartProcess());
  }

  private static List<FormExecutionRule.Field> detailFields(
      PublishedApplicationForm form,
      String detailId,
      List<FormFieldDefinition> fields,
      String model,
      Map<String, String> policy,
      boolean allowCreate,
      boolean includeMasked) {
    var result = new java.util.ArrayList<FormExecutionRule.Field>();
    for (var field : fields) {
      boolean scalar = FormExecutionRules.storedScalar(field);
      boolean reference =
          !scalar
              && FormApprovalMapping.referenceField(field)
              && FormRelationDocumentValidator.isReference(
                  form.document(), detailId, field.fieldId());
      if (!scalar && !reference) {
        continue;
      }
      String access =
          RecordPermissionModel.access(policy, model, field.fieldId(), field.storageCode());
      if ("HIDDEN".equals(access) || !includeMasked && "MASKED".equals(access)) {
        continue;
      }
      if (reference) {
        result.add(
            FormExecutionRule.Field.fromReference(
                field,
                allowCreate && writable(field, access),
                "MASKED".equals(access),
                FormApprovalMapping.referenceTargetKey(form, detailId, field.fieldId())));
      } else {
        result.add(
            FormExecutionRule.Field.from(
                field, allowCreate && writable(field, access), "MASKED".equals(access), null));
      }
    }
    return List.copyOf(result);
  }

  private static List<FormExecutionRule.Field> fields(
      List<FormFieldDefinition> fields,
      String model,
      Map<String, String> policy,
      boolean allowCreate,
      boolean includeMasked,
      Map<String, String> componentTypes) {
    var result = new java.util.ArrayList<FormExecutionRule.Field>();
    for (var field : fields) {
      if (!FormExecutionRules.storedScalar(field)) {
        continue;
      }
      String access =
          RecordPermissionModel.access(policy, model, field.fieldId(), field.storageCode());
      if ("HIDDEN".equals(access) || !includeMasked && "MASKED".equals(access)) {
        continue;
      }
      result.add(
          FormExecutionRule.Field.from(
              field,
              allowCreate && writable(field, access),
              "MASKED".equals(access),
              componentTypes.get(field.fieldId())));
    }
    return List.copyOf(result);
  }

  static Map<String, String> componentTypesByField(
      org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument document) {
    if (document == null || document.scenes() == null) {
      return Map.of();
    }
    var map = new java.util.LinkedHashMap<String, String>();
    for (var scene : document.scenes()) {
      collectComponentTypes(scene.root(), map);
    }
    return map;
  }

  private static void collectComponentTypes(
      org.simplepoint.plugin.app.form.api.model.FormComponentDefinition node,
      Map<String, String> map) {
    if (node == null) {
      return;
    }
    if (node.fieldId() != null && node.componentType() != null) {
      map.putIfAbsent(node.fieldId(), node.componentType());
    }
    if (node.children() != null) {
      for (var child : node.children()) {
        collectComponentTypes(child, map);
      }
    }
  }

  static boolean assignable(FormFieldDefinition source, FormFieldDefinition target) {
    return source.type() == target.type()
        && (target.storageMode() != FormStorageMode.ATTACHMENT
            || source.storageMode() == FormStorageMode.ATTACHMENT)
        && (target.length() == null
            || source.length() != null && source.length() <= target.length())
        && (source.type() != FormFieldType.DECIMAL
            || source.scale() <= target.scale()
                && source.precision() - source.scale() <= target.precision() - target.scale());
  }

  static boolean readable(String access) {
    return !"HIDDEN".equals(access) && !"MASKED".equals(access);
  }

  static boolean writable(FormFieldDefinition field, String access) {
    return (access == null || access.equals("EDITABLE")) && field.allowsWrite(null);
  }
}
