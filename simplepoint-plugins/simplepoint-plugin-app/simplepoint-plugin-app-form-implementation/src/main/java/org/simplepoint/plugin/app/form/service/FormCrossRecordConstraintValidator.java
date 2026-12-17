package org.simplepoint.plugin.app.form.service;

import java.math.BigDecimal;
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
import org.simplepoint.plugin.app.form.api.model.FormCondition;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValidationConstraint;
import org.simplepoint.plugin.app.form.api.model.FormValidationConstraint.Kind;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMapping;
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
 * Enforces cross-record temporal non-overlap ({@code NO_OVERLAP}), cross-form numeric quota
 * ({@code RELATION_LIMIT}, root or detail with same-target aggregation), and cross-form target
 * attribute/status invariants ({@code RELATION_MATCH}) on the server before committing a submitted
 * record.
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
                rule ->
                    rule.kind() == Kind.NO_OVERLAP
                        || rule.kind() == Kind.RELATION_LIMIT
                        || rule.kind() == Kind.RELATION_MATCH)
            .toList();
    if (crossRules.isEmpty()) {
      return;
    }
    final boolean initialSubmission = currentState != FormRecordState.SUBMITTED;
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
    boolean hasComputed =
        document.fields().stream().anyMatch(f -> f.storageMode() == FormStorageMode.COMPUTED)
            || document.details().stream()
                .flatMap(d -> d.fields().stream())
                .anyMatch(f -> f.storageMode() == FormStorageMode.COMPUTED);
    if (hasComputed) {
      evaluateComputed(form, prospectiveParent, prospectiveDetails);
    }
    hydrateMappedSnapshots(form, crossRules, prospectiveParent, prospectiveDetails);
    for (FormValidationConstraint rule : crossRules) {
      if (!initialSubmission && !affectsRule(document, rule, requestedValues)) {
        continue;
      }
      if (rule.detailId() == null
          && rule.condition() != null
          && !FormRuleEvaluator.matches(rule.condition(), prospectiveParent, typesById)) {
        continue;
      }
      if (rule.kind() == Kind.NO_OVERLAP) {
        validateNoOverlap(form, currentRecordId, fieldsById, prospectiveParent, rule);
      } else if (rule.kind() == Kind.RELATION_LIMIT) {
        validateRelationLimit(form, prospectiveParent, prospectiveDetails, typesById, rule);
      } else if (rule.kind() == Kind.RELATION_MATCH) {
        validateRelationMatch(form, prospectiveParent, prospectiveDetails, typesById, rule);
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
    if (rule.kind() == Kind.RELATION_LIMIT || rule.kind() == Kind.RELATION_MATCH) {
      if (rule.detailId() != null) {
        return requestedValues.containsKey(rule.detailId());
      }
      if (rule.fieldId() != null && requestedValues.containsKey(rule.fieldId())) {
        return true;
      }
      if (rule.kind() == Kind.RELATION_LIMIT && rule.fieldId() != null) {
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
      final Map<String, List<Map<String, Object>>> prospectiveDetails,
      final Map<String, FormFieldType> parentTypesById,
      final FormValidationConstraint rule) {
    FormRelationDefinition relation =
        form.document().relations().stream()
            .filter(r -> !r.retired() && r.relationId().equals(rule.relationId()))
            .findFirst()
            .orElse(null);
    if (relation == null || relation.sourceField() == null) {
      return;
    }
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

    if (rule.detailId() == null) {
      Object sourceValue = prospective.get(rule.fieldId());
      if (isBlank(sourceValue)) {
        return;
      }
      Object rawTargetId = prospective.get(relation.sourceField().fieldId());
      if (isBlank(rawTargetId)) {
        return;
      }
      Object targetValue = lookupTargetValue(targetForm, targetField, rawTargetId.toString().trim());
      if (targetValue == null) {
        return;
      }
      assertNumericLimit(sourceValue, targetValue, rule.operator(), rule.message());
      return;
    }

    List<Map<String, Object>> detailRows =
        prospectiveDetails.getOrDefault(rule.detailId(), List.of());
    if (detailRows.isEmpty()) {
      return;
    }
    Map<String, FormFieldType> rowTypesById =
        mergedDetailTypes(form.document(), rule.detailId(), parentTypesById);
    boolean aggregateSum = "LE".equals(rule.operator()) || "LT".equals(rule.operator());
    if (aggregateSum) {
      Map<String, BigDecimal> sumsByTarget = new LinkedHashMap<>();
      for (Map<String, Object> row : detailRows) {
        if (!matchesRowCondition(rule, prospective, row, rowTypesById)) {
          continue;
        }
        Object rawTargetId = row.get(relation.sourceField().fieldId());
        Object rawAmount = row.get(rule.detailFieldId());
        if (isBlank(rawTargetId) || isBlank(rawAmount)) {
          continue;
        }
        String targetId = rawTargetId.toString().trim();
        BigDecimal amount;
        try {
          amount = new BigDecimal(rawAmount.toString().trim());
        } catch (NumberFormatException failure) {
          throw new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, rule.message());
        }
        sumsByTarget.merge(targetId, amount, BigDecimal::add);
      }
      for (Map.Entry<String, BigDecimal> entry : sumsByTarget.entrySet()) {
        Object targetValue = lookupTargetValue(targetForm, targetField, entry.getKey());
        if (targetValue == null) {
          continue;
        }
        assertNumericLimit(entry.getValue(), targetValue, rule.operator(), rule.message());
      }
      return;
    }

    Map<String, Object> cachedTargets = new HashMap<>();
    for (Map<String, Object> row : detailRows) {
      if (!matchesRowCondition(rule, prospective, row, rowTypesById)) {
        continue;
      }
      Object rawTargetId = row.get(relation.sourceField().fieldId());
      Object rawAmount = row.get(rule.detailFieldId());
      if (isBlank(rawTargetId) || isBlank(rawAmount)) {
        continue;
      }
      String targetId = rawTargetId.toString().trim();
      Object targetValue =
          cachedTargets.containsKey(targetId)
              ? cachedTargets.get(targetId)
              : lookupTargetValue(targetForm, targetField, targetId);
      cachedTargets.put(targetId, targetValue);
      if (targetValue == null) {
        continue;
      }
      assertNumericLimit(rawAmount, targetValue, rule.operator(), rule.message());
    }
  }

  private void validateRelationMatch(
      final PublishedApplicationForm form,
      final Map<String, Object> prospective,
      final Map<String, List<Map<String, Object>>> prospectiveDetails,
      final Map<String, FormFieldType> parentTypesById,
      final FormValidationConstraint rule) {
    FormRelationDefinition relation =
        form.document().relations().stream()
            .filter(r -> !r.retired() && r.relationId().equals(rule.relationId()))
            .findFirst()
            .orElse(null);
    if (relation == null || relation.sourceField() == null) {
      return;
    }
    PublishedApplicationForm targetForm = relations.resolve(form, rule.relationId()).target();
    FormFieldDefinition targetField =
        targetForm.document().fields().stream()
            .filter(f -> f.fieldId().equals(rule.targetFieldId()) && f.persistent())
            .findFirst()
            .orElseThrow(
                () ->
                    new ApplicationFormException(
                        ApplicationFormErrorCode.DOCUMENT_INVALID,
                        "RELATION_MATCH target field does not exist"));

    Set<String> targetIds = new java.util.LinkedHashSet<>();
    if (rule.detailId() == null) {
      Object rawTargetId = prospective.get(relation.sourceField().fieldId());
      if (!isBlank(rawTargetId)) {
        targetIds.add(rawTargetId.toString().trim());
      }
    } else {
      List<Map<String, Object>> detailRows =
          prospectiveDetails.getOrDefault(rule.detailId(), List.of());
      Map<String, FormFieldType> rowTypesById =
          mergedDetailTypes(form.document(), rule.detailId(), parentTypesById);
      for (Map<String, Object> row : detailRows) {
        if (!matchesRowCondition(rule, prospective, row, rowTypesById)) {
          continue;
        }
        Object rawTargetId = row.get(relation.sourceField().fieldId());
        if (!isBlank(rawTargetId)) {
          targetIds.add(rawTargetId.toString().trim());
        }
      }
    }

    for (String targetId : targetIds) {
      Object targetValue = lookupTargetValue(targetForm, targetField, targetId);
      String actual = targetValue == null ? null : targetValue.toString();
      if (!matchesExpected(actual, rule.operator(), rule.expectedValues())) {
        throw new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, rule.message());
      }
    }
  }

  private void hydrateMappedSnapshots(
      final PublishedApplicationForm form,
      final List<FormValidationConstraint> crossRules,
      final Map<String, Object> prospectiveParent,
      final Map<String, List<Map<String, Object>>> prospectiveDetails) {
    Set<String> neededFields = new HashSet<>();
    for (FormValidationConstraint rule : crossRules) {
      if (rule.fieldId() != null) {
        neededFields.add(rule.fieldId());
      }
      if (rule.detailFieldId() != null) {
        neededFields.add(rule.detailFieldId());
      }
      collectConditionFields(rule.condition(), neededFields);
    }
    if (neededFields.isEmpty()) {
      return;
    }
    for (FormRelationDefinition relation : form.document().relations()) {
      if (relation.retired() || relation.sourceField() == null || relation.mappings().isEmpty()) {
        continue;
      }
      List<FormReferenceMapping> activeMappings =
          relation.mappings().stream()
              .filter(
                  m ->
                      (m.mode() == FormReferenceMapping.Mode.SERVER_SNAPSHOT
                              || m.mode() == FormReferenceMapping.Mode.LIVE)
                          && neededFields.contains(m.destinationFieldId()))
              .toList();
      if (activeMappings.isEmpty()) {
        continue;
      }
      PublishedApplicationForm targetForm =
          relations.resolve(form, relation.relationId()).target();
      Map<String, String> targetStorageCodes = new LinkedHashMap<>();
      for (FormReferenceMapping m : activeMappings) {
        targetForm.document().fields().stream()
            .filter(f -> f.fieldId().equals(m.targetFieldId()) && f.persistent())
            .findFirst()
            .ifPresent(f -> targetStorageCodes.put(m.targetFieldId(), f.storageCode()));
      }
      if (targetStorageCodes.isEmpty()) {
        continue;
      }
      List<String> projection = List.copyOf(new java.util.LinkedHashSet<>(targetStorageCodes.values()));
      Map<String, Map<String, Object>> cache = new HashMap<>();
      String detailId = relation.sourceField().detailId();
      String refFieldId = relation.sourceField().fieldId();
      List<Map<String, Object>> targets =
          detailId == null
              ? List.of(prospectiveParent)
              : prospectiveDetails.getOrDefault(detailId, List.of());
      for (Map<String, Object> row : targets) {
        Object rawId = row.get(refFieldId);
        if (isBlank(rawId)) {
          for (FormReferenceMapping m : activeMappings) {
            row.remove(m.destinationFieldId());
          }
          continue;
        }
        String targetId = rawId.toString().trim();
        Map<String, Object> targetRow =
            cache.computeIfAbsent(
                targetId,
                id ->
                    dna.getRecord(
                            contexts.forTenantInvariantCheck(targetForm.resourceCode()),
                            new RecordLookupQuery(
                                targetForm.physicalModelId(),
                                new RecordSchemaReference(
                                    targetForm.physicalModelVersion(), targetForm.storageChecksum()),
                                id,
                                projection))
                        .values());
        for (FormReferenceMapping m : activeMappings) {
          String storageCode = targetStorageCodes.get(m.targetFieldId());
          if (storageCode == null) {
            continue;
          }
          Object resolvedVal = targetRow.get(storageCode);
          if (resolvedVal == null) {
            row.remove(m.destinationFieldId());
          } else {
            row.put(m.destinationFieldId(), resolvedVal);
          }
        }
      }
    }
  }

  private static void collectConditionFields(
      final FormCondition condition, final Set<String> out) {
    if (condition == null) {
      return;
    }
    if (condition.fieldId() != null) {
      out.add(condition.fieldId());
    }
    if (condition.compareFieldId() != null) {
      out.add(condition.compareFieldId());
    }
    for (FormCondition child : condition.children()) {
      collectConditionFields(child, out);
    }
  }

  private Object lookupTargetValue(
      final PublishedApplicationForm targetForm,
      final FormFieldDefinition targetField,
      final String targetRecordId) {
    var targetRecord =
        dna.getRecord(
            contexts.forTenantInvariantCheck(targetForm.resourceCode()),
            new RecordLookupQuery(
                targetForm.physicalModelId(),
                new RecordSchemaReference(
                    targetForm.physicalModelVersion(), targetForm.storageChecksum()),
                targetRecordId,
                List.of(targetField.storageCode())));
    return targetRecord.values().get(targetField.storageCode());
  }

  private static void assertNumericLimit(
      final Object sourceValue,
      final Object targetValue,
      final String operator,
      final String message) {
    boolean satisfied;
    try {
      satisfied = FormAggregateValidation.compareNumeric(sourceValue, targetValue, operator);
    } catch (IllegalArgumentException | ArithmeticException failure) {
      satisfied = false;
    }
    if (!satisfied) {
      throw new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, message);
    }
  }

  private static boolean matchesExpected(
      final String actual, final String operator, final List<String> expectedValues) {
    if (expectedValues == null || expectedValues.isEmpty()) {
      return false;
    }
    return switch (operator) {
      case "EQ" -> actual != null && actual.equals(expectedValues.getFirst());
      case "NE" -> actual == null || !actual.equals(expectedValues.getFirst());
      case "IN" -> actual != null && expectedValues.contains(actual);
      case "NOT_IN" -> actual == null || !expectedValues.contains(actual);
      default -> false;
    };
  }

  private static Map<String, FormFieldType> mergedDetailTypes(
      final ApplicationFormDocument document,
      final String detailId,
      final Map<String, FormFieldType> parentTypesById) {
    Map<String, FormFieldType> merged = new HashMap<>(parentTypesById);
    document.details().stream()
        .filter(d -> d.detailId().equals(detailId))
        .findFirst()
        .ifPresent(
            detail -> {
              for (FormFieldDefinition field : detail.fields()) {
                merged.put(field.fieldId(), field.type());
              }
            });
    return merged;
  }

  private static boolean matchesRowCondition(
      final FormValidationConstraint rule,
      final Map<String, Object> prospectiveParent,
      final Map<String, Object> row,
      final Map<String, FormFieldType> rowTypesById) {
    if (rule.condition() == null) {
      return true;
    }
    Map<String, Object> merged = new LinkedHashMap<>(prospectiveParent);
    merged.putAll(row);
    return FormRuleEvaluator.matches(rule.condition(), merged, rowTypesById);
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
      if (evaluated.details() != null) {
        evaluated
            .details()
            .forEach(
                (detailId, computedRows) -> {
                  List<Map<String, Object>> targetRows = prospectiveDetails.get(detailId);
                  if (targetRows != null && computedRows != null) {
                    int limit = Math.min(targetRows.size(), computedRows.size());
                    for (int i = 0; i < limit; i++) {
                      if (computedRows.get(i) != null) {
                        targetRows.get(i).putAll(computedRows.get(i));
                      }
                    }
                  }
                });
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
