package org.simplepoint.plugin.app.form.service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.simplepoint.calculation.FormulaEngine;
import org.simplepoint.calculation.FormulaException;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRelatedCalculation;
import org.simplepoint.plugin.app.form.api.model.FormRelatedCalculation.Input;
import org.simplepoint.plugin.app.form.api.model.FormRelatedCalculation.Operation;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationCardinality;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationTarget;

/** Keeps on-read dependencies separate from stored formulas, indexes and validation rules. */
final class FormRelatedCalculationRules {
  private static final FormulaEngine ENGINE = new FormulaEngine();

  private FormRelatedCalculationRules() {}

  static List<FormRelatedCalculation> definitions(ApplicationFormDocument document) {
    return document.presentation() == null
        ? List.of()
        : document.presentation().relatedCalculations();
  }

  static void validate(ApplicationFormDocument document, Map<String, FormFieldDefinition> fields) {
    var outputs = new HashSet<String>();
    for (var definition : definitions(document)) {
      var output = fields.get(definition.fieldId());
      if (output == null
          || output.storageMode() != FormStorageMode.TRANSIENT
          || output.submitRequired()
          || !output.choices().isEmpty()
          || !scalar(output)
          || document.relations().stream()
              .flatMap(relation -> relation.mappings().stream())
              .anyMatch(mapping -> mapping.destinationFieldId().equals(definition.fieldId()))) {
        throw invalid();
      }
      outputs.add(output.fieldId());
      var expected = new HashSet<String>();
      for (var input : definition.inputs()) {
        if (fields.containsKey(input.alias())) {
          throw invalid();
        }
        target(document, input);
        expected.add(input.alias());
      }
      var references = compile(definition).references();
      if (!references.containsAll(expected)) {
        throw invalid();
      }
      for (var reference : references) {
        if (!expected.contains(reference) && !inputField(fields.get(reference))) {
          throw invalid();
        }
      }
    }
    if (document.rules().stream().anyMatch(rule -> conditionUses(rule.condition(), outputs))) {
      throw invalid();
    }
  }

  private static boolean conditionUses(
      org.simplepoint.plugin.app.form.api.model.FormCondition condition,
      java.util.Set<String> outputs) {
    return outputs.contains(condition.fieldId())
        || condition.children().stream().anyMatch(child -> conditionUses(child, outputs));
  }

  static FormulaEngine.CompiledFormula compile(FormRelatedCalculation definition) {
    try {
      return ENGINE.compile(definition.formula().expression());
    } catch (FormulaException failure) {
      throw invalid();
    }
  }

  static FormRelationTarget target(ApplicationFormDocument document, Input input) {
    if (input.source() == FormRelatedCalculation.Source.INVERSE) {
      return document.presentation().inverseViews().stream()
          .filter(view -> view.viewId().equals(input.relationId()))
          .findFirst()
          .orElseThrow(FormRelatedCalculationRules::invalid)
          .source();
    }
    return document.relations().stream()
        .filter(
            relation ->
                !relation.retired()
                    && relation.relationId().equals(input.relationId())
                    && (input.source() == FormRelatedCalculation.Source.COLLECTION
                        ? relation.cardinality() == FormRelationCardinality.MANY_TO_MANY
                        : relation.sourceField() != null
                            && relation.sourceField().detailId() == null))
        .findFirst()
        .orElseThrow(FormRelatedCalculationRules::invalid)
        .target();
  }

  static FormFieldDefinition targetField(ApplicationFormDocument target, Input input) {
    var field =
        target.fields().stream()
            .filter(value -> value.fieldId().equals(input.targetFieldId()))
            .findFirst()
            .orElseThrow(FormRelatedCalculationRules::invalid);
    if (!inputField(field) || (input.operation() != Operation.VALUE && !numeric(field))) {
      throw invalid();
    }
    return field;
  }

  static boolean numeric(FormFieldDefinition field) {
    return switch (field.type()) {
      case INT32, INT64, DECIMAL -> true;
      default -> false;
    };
  }

  private static boolean inputField(FormFieldDefinition field) {
    return field != null
        && field.persistent()
        && field.storageMode() != FormStorageMode.ATTACHMENT
        && scalar(field);
  }

  private static boolean scalar(FormFieldDefinition field) {
    return field.type() != org.simplepoint.plugin.app.form.api.model.FormFieldType.JSON;
  }

  private static ApplicationFormException invalid() {
    return new ApplicationFormException(
        ApplicationFormErrorCode.RELATED_CALCULATION_INVALID,
        "Invalid related calculation or field binding");
  }
}
