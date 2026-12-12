package org.simplepoint.plugin.app.form.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValidationConstraint;
import org.simplepoint.plugin.app.form.api.model.FormValidationConstraint.Kind;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordFilter;
import org.simplepoint.plugin.dna.runtime.api.record.RecordFilterOperator;
import org.simplepoint.plugin.dna.runtime.api.record.RecordLookupQuery;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPageQuery;
import org.simplepoint.plugin.dna.runtime.api.record.RecordSchemaReference;
import org.simplepoint.plugin.dna.runtime.api.service.DnaFormRuntimeService;
import org.springframework.stereotype.Component;

/**
 * Enforces cross-record temporal non-overlap ({@code NO_OVERLAP}) and cross-form numeric quota
 * ({@code RELATION_LIMIT}) invariants on the server before committing a submitted record.
 */
@Component
class FormCrossRecordConstraintValidator {
  private final DnaFormRuntimeService dna;
  private final DnaInvocationContextFactory contexts;
  private final FormRelationTargetResolver relations;

  FormCrossRecordConstraintValidator(
      final DnaFormRuntimeService dna,
      final DnaInvocationContextFactory contexts,
      final FormRelationTargetResolver relations) {
    this.dna = dna;
    this.contexts = contexts;
    this.relations = relations;
  }

  void validate(
      final PublishedApplicationForm form,
      final String currentRecordId,
      final Map<String, Object> existingValues,
      final Map<String, Object> requestedValues,
      final FormRecordState currentState,
      final FormRecordState targetState) {
    if (targetState != FormRecordState.SUBMITTED) {
      return;
    }
    List<FormValidationConstraint> crossRules =
        form.document().constraints().stream()
            .filter(
                rule -> rule.kind() == Kind.NO_OVERLAP || rule.kind() == Kind.RELATION_LIMIT)
            .toList();
    if (crossRules.isEmpty()) {
      return;
    }
    boolean initialSubmission = currentState != FormRecordState.SUBMITTED;
    ApplicationFormDocument document = form.document();
    Map<String, FormFieldDefinition> fieldsById = new HashMap<>();
    Map<String, FormFieldType> typesById = new HashMap<>();
    for (FormFieldDefinition field : document.fields()) {
      fieldsById.put(field.fieldId(), field);
      typesById.put(field.fieldId(), field.type());
    }
    Map<String, Object> prospectiveParent =
        mergeParent(document, existingValues, requestedValues);
    Map<String, List<Map<String, Object>>> prospectiveDetails =
        extractDetails(document, existingValues, requestedValues);
    if (document.fields().stream().anyMatch(f -> f.storageMode() == FormStorageMode.COMPUTED)) {
      evaluateComputed(form, prospectiveParent, prospectiveDetails);
    }
    for (FormValidationConstraint rule : crossRules) {
      if (!initialSubmission && !affectsRule(document, rule, requestedValues)) {
        continue;
      }
      if (rule.condition() != null
          && !FormRuleEvaluator.matches(rule.condition(), prospectiveParent, typesById)) {
        continue;
      }
      if (rule.kind() == Kind.NO_OVERLAP) {
        validateNoOverlap(form, currentRecordId, fieldsById, prospectiveParent, rule);
      } else if (rule.kind() == Kind.RELATION_LIMIT) {
        validateRelationLimit(form, prospectiveParent, rule);
      }
    }
  }

  private static boolean affectsRule(
      final ApplicationFormDocument document,
      final FormValidationConstraint rule,
      final Map<String, Object> requestedValues) {
    if (requestedValues == null || requestedValues.isEmpty()) {
      return false;
    }
    if (rule.kind() == Kind.NO_OVERLAP) {
      if (requestedValues.containsKey(rule.startFieldId())
          || requestedValues.containsKey(rule.endFieldId())) {
        return true;
      }
      if (rule.scopeFieldIds() != null) {
        for (String scopeField : rule.scopeFieldIds()) {
          if (requestedValues.containsKey(scopeField)) {
            return true;
          }
        }
      }
      return false;
    }
    if (rule.kind() == Kind.RELATION_LIMIT) {
      if (requestedValues.containsKey(rule.fieldId())) {
        return true;
      }
      boolean sourceIsComputed =
          document.fields().stream()
              .anyMatch(
                  f ->
                      f.fieldId().equals(rule.fieldId())
                          && f.storageMode() == FormStorageMode.COMPUTED);
      if (sourceIsComputed) {
        for (FormDetailDefinition detail : document.details()) {
          if (requestedValues.containsKey(detail.detailId())) {
            return true;
          }
        }
        // Check if any field referenced by the computed formula was edited.
        var field =
            document.fields().stream()
                .filter(f -> f.fieldId().equals(rule.fieldId()))
                .findFirst()
                .orElse(null);
        if (field != null && field.calculation() != null) {
          String expr = field.calculation().expression();
          for (String key : requestedValues.keySet()) {
            if (expr.contains("[" + key + "]")) {
              return true;
            }
          }
        }
      }
      return document.relations().stream()
          .filter(r -> !r.retired() && r.relationId().equals(rule.relationId()))
          .anyMatch(
              r ->
                  r.sourceField() != null
                      && requestedValues.containsKey(r.sourceField().fieldId()));
    }
    return false;
  }

  private void validateNoOverlap(
      final PublishedApplicationForm form,
      final String currentRecordId,
      final Map<String, FormFieldDefinition> fieldsById,
      final Map<String, Object> prospective,
      final FormValidationConstraint rule) {
    if (rule.excludeFieldId() != null && rule.excludeValues() != null) {
      Object currentStatus = prospective.get(rule.excludeFieldId());
      if (currentStatus != null && rule.excludeValues().contains(currentStatus.toString())) {
        return;
      }
    }
    FormFieldDefinition startField = fieldsById.get(rule.startFieldId());
    FormFieldDefinition endField = fieldsById.get(rule.endFieldId());
    Object startVal = prospective.get(rule.startFieldId());
    Object endVal = prospective.get(rule.endFieldId());
    if (startField == null || endField == null || isBlank(startVal) || isBlank(endVal)) {
      return;
    }
    List<RecordFilter> predicates = new ArrayList<>();
    for (String scopeFieldId : rule.scopeFieldIds()) {
      FormFieldDefinition scopeField = fieldsById.get(scopeFieldId);
      Object scopeVal = prospective.get(scopeFieldId);
      if (scopeField == null || isBlank(scopeVal)) {
        return;
      }
      predicates.add(
          new RecordFilter(
              RecordFilterOperator.EQUALS,
              scopeField.storageCode(),
              List.of(scopeVal.toString()),
              List.of()));
    }
    boolean inclusive = startField.type() == FormFieldType.DATE;
    predicates.add(
        new RecordFilter(
            inclusive
                ? RecordFilterOperator.LESS_THAN_OR_EQUAL
                : RecordFilterOperator.LESS_THAN,
            startField.storageCode(),
            List.of(endVal.toString()),
            List.of()));
    predicates.add(
        new RecordFilter(
            inclusive
                ? RecordFilterOperator.GREATER_THAN_OR_EQUAL
                : RecordFilterOperator.GREATER_THAN,
            endField.storageCode(),
            List.of(startVal.toString()),
            List.of()));
    predicates.add(
        new RecordFilter(
            RecordFilterOperator.EQUALS,
            FormStorageProjectionCompiler.RECORD_STATE_CODE,
            List.of(FormRecordState.SUBMITTED.name()),
            List.of()));
    RecordFilter filter = new RecordFilter(RecordFilterOperator.AND, null, List.of(), predicates);
    List<String> projection = new ArrayList<>();
    projection.add(startField.storageCode());
    String excludeCode = null;
    if (rule.excludeFieldId() != null) {
      FormFieldDefinition excludeField = fieldsById.get(rule.excludeFieldId());
      if (excludeField != null && !projection.contains(excludeField.storageCode())) {
        excludeCode = excludeField.storageCode();
        projection.add(excludeCode);
      }
    }
    var page =
        dna.pageRecords(
            contexts.forTenantInvariantCheck(form.resourceCode()),
            new RecordPageQuery(
                form.physicalModelId(),
                new RecordSchemaReference(form.physicalModelVersion(), form.storageChecksum()),
                0,
                50,
                projection,
                filter,
                List.of()));
    Set<String> excluded =
        rule.excludeValues() == null ? Set.of() : new HashSet<>(rule.excludeValues());
    for (var existing : page.records()) {
      if (currentRecordId != null && currentRecordId.equals(existing.id())) {
        continue;
      }
      if (excludeCode != null) {
        Object status = existing.values().get(excludeCode);
        if (status != null && excluded.contains(status.toString())) {
          continue;
        }
      }
      throw new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, rule.message());
    }
  }

  private void validateRelationLimit(
      final PublishedApplicationForm form,
      final Map<String, Object> prospective,
      final FormValidationConstraint rule) {
    Object sourceValue = prospective.get(rule.fieldId());
    if (isBlank(sourceValue)) {
      return;
    }
    FormRelationDefinition relation =
        form.document().relations().stream()
            .filter(r -> !r.retired() && r.relationId().equals(rule.relationId()))
            .findFirst()
            .orElse(null);
    if (relation == null || relation.sourceField() == null) {
      return;
    }
    Object rawTargetId = prospective.get(relation.sourceField().fieldId());
    if (isBlank(rawTargetId)) {
      return;
    }
    String targetRecordId = rawTargetId.toString().trim();
    PublishedApplicationForm targetForm = relations.resolve(form, rule.relationId()).target();
    FormFieldDefinition targetField =
        targetForm.document().fields().stream()
            .filter(f -> f.fieldId().equals(rule.targetFieldId()) && f.persistent())
            .findFirst()
            .orElseThrow(
                () ->
                    new ApplicationFormException(
                        ApplicationFormErrorCode.DOCUMENT_INVALID,
                        "RELATION_LIMIT target field does not exist"));
    var targetRecord =
        dna.getRecord(
            contexts.forTenantInvariantCheck(targetForm.resourceCode()),
            new RecordLookupQuery(
                targetForm.physicalModelId(),
                new RecordSchemaReference(
                    targetForm.physicalModelVersion(), targetForm.storageChecksum()),
                targetRecordId,
                List.of(targetField.storageCode())));
    Object targetValue = targetRecord.values().get(targetField.storageCode());
    if (targetValue == null) {
      return;
    }
    boolean satisfied;
    try {
      satisfied = FormAggregateValidation.compareNumeric(sourceValue, targetValue, rule.operator());
    } catch (IllegalArgumentException | ArithmeticException failure) {
      satisfied = false;
    }
    if (!satisfied) {
      throw new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, rule.message());
    }
  }

  private void evaluateComputed(
      final PublishedApplicationForm form,
      final Map<String, Object> prospectiveParent,
      final Map<String, List<Map<String, Object>>> prospectiveDetails) {
    try {
      var compiler =
          new FormCalculationCompiler(Clock.systemUTC(), contexts.workCalendars(form.tenantId()));
      var evaluated =
          compiler.compile(form.document()).evaluate(prospectiveParent, prospectiveDetails);
      if (evaluated.parent() != null) {
        prospectiveParent.putAll(evaluated.parent());
      }
    } catch (RuntimeException ignored) {
      // Incomplete input values are already checked by standard field/aggregate validation.
    }
  }

  private static Map<String, Object> mergeParent(
      final ApplicationFormDocument document,
      final Map<String, Object> existing,
      final Map<String, Object> requested) {
    Set<String> detailIds = new HashSet<>();
    for (FormDetailDefinition detail : document.details()) {
      detailIds.add(detail.detailId());
    }
    Map<String, Object> merged = new LinkedHashMap<>();
    if (existing != null) {
      existing.forEach(
          (key, value) -> {
            if (!detailIds.contains(key)) {
              merged.put(key, value);
            }
          });
    }
    for (FormFieldDefinition field : document.fields()) {
      if (!merged.containsKey(field.fieldId())
          && field.defaultValue() != null
          && field.defaultValue().value() != null) {
        merged.put(field.fieldId(), field.defaultValue().value());
      }
    }
    if (requested != null) {
      requested.forEach(
          (key, value) -> {
            if (!detailIds.contains(key)) {
              merged.put(key, value);
            }
          });
    }
    return merged;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, List<Map<String, Object>>> extractDetails(
      final ApplicationFormDocument document,
      final Map<String, Object> existing,
      final Map<String, Object> requested) {
    Map<String, List<Map<String, Object>>> result = new LinkedHashMap<>();
    for (FormDetailDefinition detail : document.details()) {
      Object raw =
          requested != null && requested.containsKey(detail.detailId())
              ? requested.get(detail.detailId())
              : existing == null ? null : existing.get(detail.detailId());
      List<Map<String, Object>> rows = new ArrayList<>();
      if (raw instanceof List<?> list) {
        for (Object item : list) {
          if (item instanceof Map<?, ?> map) {
            Object nested = map.get("values");
            if (nested instanceof Map<?, ?> nestedValues) {
              rows.add(new LinkedHashMap<>((Map<String, Object>) nestedValues));
            } else {
              rows.add(new LinkedHashMap<>((Map<String, Object>) map));
            }
          }
        }
      }
      result.put(detail.detailId(), rows);
    }
    return result;
  }

  private static boolean isBlank(final Object value) {
    return value == null || value instanceof String text && text.isBlank();
  }
}
