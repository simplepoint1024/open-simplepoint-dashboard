package org.simplepoint.plugin.app.form.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.calculation.FormulaException;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageQuery;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRelatedCalculation.Input;
import org.simplepoint.plugin.app.form.api.model.FormRelatedCalculation.Operation;
import org.simplepoint.plugin.app.form.api.model.FormRelatedCalculation.Source;
import org.simplepoint.plugin.app.form.api.model.relation.FormInverseViewIdentity;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationField;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormCollectionService;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormInverseRecordService;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.api.record.RecordCurrentTargetsQuery;
import org.simplepoint.plugin.dna.runtime.api.record.RecordFilter;
import org.simplepoint.plugin.dna.runtime.api.record.RecordFilterOperator;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPageQuery;
import org.simplepoint.plugin.dna.runtime.api.record.RecordSchemaReference;
import org.simplepoint.plugin.dna.runtime.api.service.DnaFormRuntimeService;
import org.springframework.stereotype.Service;

/** Evaluates visible live outputs through the current relation, row and field policies. */
@Service
public class ApplicationFormRelatedCalculations {
  private static final int MAX_AGGREGATE_ROWS = 500;

  private final PublishedApplicationFormResolver forms;
  private final ApplicationFormRecordServiceImpl records;
  private final FormRelationTargetResolver relations;
  private final ApplicationFormInverseRecordService inverse;
  private final ApplicationFormCollectionService collections;
  private final DnaInvocationContextFactory contexts;
  private final FormRecordReadAuthority reads;
  private final DnaFormRuntimeService dna;

  /** Creates the related-calculation evaluator with form, relation, and runtime services. */
  public ApplicationFormRelatedCalculations(
      PublishedApplicationFormResolver forms,
      ApplicationFormRecordServiceImpl records,
      FormRelationTargetResolver relations,
      ApplicationFormInverseRecordService inverse,
      ApplicationFormCollectionService collections,
      DnaInvocationContextFactory contexts,
      FormRecordReadAuthority reads,
      DnaFormRuntimeService dna) {
    this.forms = forms;
    this.records = records;
    this.relations = relations;
    this.inverse = inverse;
    this.collections = collections;
    this.contexts = contexts;
    this.reads = reads;
    this.dna = dna;
  }

  /** Evaluated live values and per-field error codes for a record's related calculations. */
  public record View(Map<String, Object> values, Map<String, String> errors) {
    /** Copies evaluated values and errors into unmodifiable maps. */
    public View {
      values = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(values));
      errors = Map.copyOf(errors);
    }
  }

  private record Group(Source kind, String relationId) {}

  /** Evaluates readable related calculations for the specified record version. */
  public View read(
      String applicationId,
      String pageId,
      String recordId,
      ApplicationFormRuntimeIdentity runtime,
      long recordVersion) {
    var form = forms.resolve(applicationId, pageId);
    ApplicationFormRuntimeIdentity.requireCurrent(runtime, form.formId(), form.formVersion());
    var anchor = records.get(form, recordId);
    requireVersion(anchor, recordVersion);
    var policy = contexts.forForm(form).fieldPermissions();
    var definitions =
        FormRelatedCalculationRules.definitions(form.document()).stream()
            .filter(item -> field(form, item.fieldId()).readable(policy))
            .toList();
    if (definitions.isEmpty()) {
      return new View(Map.of(), Map.of());
    }

    var groups = new LinkedHashMap<Group, List<Input>>();
    for (var formula : definitions) {
      for (var input : formula.inputs()) {
        groups
            .computeIfAbsent(
                new Group(input.source(), input.relationId()), unused -> new ArrayList<>())
            .add(input);
      }
    }
    var inputs = new LinkedHashMap<Input, Object>();
    var failures = new LinkedHashMap<Group, ApplicationFormErrorCode>();
    long deadline = FormRecordReadAuthority.deadline();
    groups.forEach(
        (group, bindings) -> {
          try {
            if (System.nanoTime() >= deadline) {
              throw limit();
            }
            inputs.putAll(readGroup(form, anchor, runtime, group, bindings, deadline));
          } catch (ApplicationFormException failure) {
            failures.put(group, failure.errorCode());
          } catch (DnaRuntimeException failure) {
            failures.put(group, FormRecordFailures.fromDna(failure).errorCode());
          }
        });

    var values = new LinkedHashMap<String, Object>();
    var errors = new LinkedHashMap<String, String>();
    for (var definition : definitions) {
      try {
        var arguments = new LinkedHashMap<String, Object>();
        for (var input : definition.inputs()) {
          var failure = failures.get(new Group(input.source(), input.relationId()));
          if (failure != null) {
            throw error(failure);
          }
          if (!inputs.containsKey(input)) {
            throw denied();
          }
          arguments.put(input.alias(), inputs.get(input));
        }
        var compiled = FormRelatedCalculationRules.compile(definition);
        for (var reference : compiled.references()) {
          if (arguments.containsKey(reference)) {
            continue;
          }
          var local = field(form, reference);
          if (!local.readable(policy)) {
            throw denied();
          }
          arguments.put(reference, authorizedValue(anchor.values(), local.field(), reference));
        }
        var output = field(form, definition.fieldId()).field();
        values.put(
            output.fieldId(),
            FormCalculationValues.wire(
                output, FormCalculationValues.typed(output, compiled.evaluate(arguments))));
      } catch (ApplicationFormException failure) {
        errors.put(definition.fieldId(), "app.error." + failure.errorCode().name());
      } catch (FormulaException failure) {
        errors.put(definition.fieldId(), "app.error.RELATED_CALCULATION_INVALID");
      }
    }
    requireVersion(records.get(form, recordId), recordVersion);
    return new View(values, errors);
  }

  private Map<Input, Object> readGroup(
      PublishedApplicationForm form,
      ApplicationFormRecordView anchor,
      ApplicationFormRuntimeIdentity runtime,
      Group group,
      List<Input> bindings,
      long deadline) {
    var target =
        group.kind() == Source.INVERSE
            ? relations.describeTarget(
                FormRelatedCalculationRules.target(form.document(), bindings.getFirst()))
            : relations.resolve(form, group.relationId()).target();
    var authority = contexts.forRelatedRead(form, target);
    if (authority == null) {
      throw denied();
    }
    var policy = authority.fieldPermissions();
    var permitted = new LinkedHashMap<Input, FormFieldDefinition>();
    for (var input : bindings) {
      if (input.operation() == Operation.COUNT) {
        permitted.put(input, null);
      } else if (field(target, input.targetFieldId()).readable(policy)) {
        permitted.put(input, FormRelatedCalculationRules.targetField(target.document(), input));
      }
    }
    if (permitted.isEmpty()) {
      return Map.of();
    }
    if (group.kind() == Source.REFERENCE) {
      return reference(form, anchor, target, group, permitted, authority, deadline);
    }
    var selected =
        permitted.keySet().stream()
            .map(Input::targetFieldId)
            .filter(java.util.Objects::nonNull)
            .distinct()
            .toList();
    var query =
        new ApplicationFormRecordPageQuery(
            0, selected.isEmpty() ? 1 : MAX_AGGREGATE_ROWS, selected, null, List.of());
    var page =
        group.kind() == Source.INVERSE
            ? inverse.page(
                form.applicationId(),
                form.pageId(),
                new FormInverseViewIdentity(runtime, group.relationId(), anchor.id()),
                query)
            : collections.page(
                form.applicationId(),
                form.pageId(),
                new ApplicationFormCollectionService.Scope(
                    runtime, anchor.id(), group.relationId(), false),
                false,
                query);
    var result = new LinkedHashMap<Input, Object>();
    for (var entry : permitted.entrySet()) {
      var input = entry.getKey();
      if (input.operation() == Operation.COUNT) {
        result.put(input, BigDecimal.valueOf(page.total()));
      } else {
        if (page.total() > MAX_AGGREGATE_ROWS || page.total() != page.records().size()) {
          if (permitted.keySet().stream()
              .noneMatch(candidate -> candidate.operation() == Operation.COUNT)) {
            throw limit();
          }
          continue;
        }
        var numbers = new ArrayList<BigDecimal>();
        boolean complete = true;
        for (var row : page.records()) {
          if (!row.values().containsKey(input.targetFieldId())
              || "***".equals(row.values().get(input.targetFieldId()))) {
            complete = false;
            break;
          }
          var value = authorizedValue(row.values(), entry.getValue(), input.targetFieldId());
          if (value != null) {
            numbers.add((BigDecimal) value);
          }
        }
        if (complete) {
          result.put(input, aggregate(input.operation(), numbers));
        }
      }
    }
    return result;
  }

  private Map<Input, Object> reference(
      PublishedApplicationForm form,
      ApplicationFormRecordView anchor,
      PublishedApplicationForm target,
      Group group,
      Map<Input, FormFieldDefinition> permitted,
      org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext context,
      long deadline) {
    var definition =
        form.document().relations().stream()
            .filter(relation -> relation.relationId().equals(group.relationId()))
            .findFirst()
            .orElseThrow();
    String sourceFieldId = definition.sourceField().fieldId();
    var source = field(form, sourceFieldId);
    if (!source.readable(contexts.forForm(form).fieldPermissions())) {
      throw denied();
    }
    var id = authorizedValue(anchor.values(), source.field(), sourceFieldId);
    var result = new LinkedHashMap<Input, Object>();
    if (id == null) {
      permitted.keySet().forEach(input -> result.put(input, null));
      return result;
    }
    var query =
        new RecordPageQuery(
            target.physicalModelId(),
            new RecordSchemaReference(target.physicalModelVersion(), target.storageChecksum()),
            0,
            1,
            permitted.values().stream().map(FormFieldDefinition::storageCode).distinct().toList(),
            new RecordFilter(RecordFilterOperator.IN, "id", List.of(id), List.of()),
            List.of());
    var authority =
        reads.current(
            target,
            context,
            new RecordCurrentTargetsQuery("1", null, query, null, 30_000),
            deadline);
    var page = dna.pageRecords(authority, query);
    if (page.records().size() != 1 || !id.equals(page.records().getFirst().id())) {
      throw denied();
    }
    var values = page.records().getFirst().values();
    permitted.forEach(
        (input, field) -> {
          if (values.containsKey(field.storageCode())
              && !"***".equals(values.get(field.storageCode()))) {
            result.put(input, authorizedValue(values, field, field.storageCode()));
          }
        });
    return result;
  }

  static BigDecimal aggregate(Operation operation, List<BigDecimal> values) {
    return switch (operation) {
      case SUM -> values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
      case MIN -> values.stream().min(BigDecimal::compareTo).orElse(null);
      case MAX -> values.stream().max(BigDecimal::compareTo).orElse(null);
      case AVERAGE ->
          values.isEmpty()
              ? null
              : aggregate(Operation.SUM, values)
                  .divide(BigDecimal.valueOf(values.size()), MathContext.DECIMAL128);
      default -> throw new IllegalArgumentException("An aggregate operation is required");
    };
  }

  private static Object authorizedValue(
      Map<String, Object> values, FormFieldDefinition field, String key) {
    if (!values.containsKey(key) || "***".equals(values.get(key))) {
      throw denied();
    }
    return FormCalculationValues.typed(field, values.get(key));
  }

  private static FormRelationSourceField field(PublishedApplicationForm form, String id) {
    return FormRelationSourceField.resolve(form, new FormRelationField(null, id));
  }

  private static void requireVersion(ApplicationFormRecordView row, long version) {
    if (row.version() != version) {
      throw error(ApplicationFormErrorCode.RECORD_CONFLICT);
    }
  }

  private static ApplicationFormException limit() {
    return error(ApplicationFormErrorCode.RELATED_CALCULATION_LIMIT);
  }

  private static ApplicationFormException denied() {
    return error(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED);
  }

  private static ApplicationFormException error(ApplicationFormErrorCode code) {
    return new ApplicationFormException(
        code, "The related calculation could not resolve its current inputs");
  }
}
