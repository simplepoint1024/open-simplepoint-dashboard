package org.simplepoint.plugin.app.form.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.simplepoint.calculation.FormulaEngine;
import org.simplepoint.calculation.FormulaException;
import org.simplepoint.calculation.FormulaValues;
import org.simplepoint.calculation.StandardFunctions;
import org.simplepoint.calculation.WorkCalendarLookup;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Assignment;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Source;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Target;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TargetTransition;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.WriteMode;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Writeback;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.service.FormDetailRecordCoordinator.DetailRow;
import org.simplepoint.plugin.app.form.service.FormExecutionPlanJournal.Signal;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;

/** Typed mapping and optimistic conflict checks shared by preview and execution. */
final class FormWritebackMapping {
  static final int MAX_RELATED_BATCH_TARGETS = 100;

  private FormWritebackMapping() {}

  static FormExecutionRule.WritebackCatalog catalog(
      PublishedApplicationForm form, Map<String, String> policy, boolean canEdit) {
    var fields = catalogFields(form.document().fields(), form.physicalModelId(), policy, canEdit);
    var details =
        form.document().details().stream()
            .map(
                detail ->
                    new FormExecutionRule.WritebackDetail(
                        detail.detailId(),
                        detail.label(),
                        detail.labelLocalization(),
                        catalogFields(
                            detail.fields(),
                            FormDetailRecordCoordinator.reference(form, detail.detailId())
                                .physicalModelId(),
                            policy,
                            canEdit)))
            .toList();
    return new FormExecutionRule.WritebackCatalog(fields, details);
  }

  private static List<FormExecutionRule.WritebackField> catalogFields(
      List<FormFieldDefinition> fields, String model, Map<String, String> policy, boolean canEdit) {
    var options = new ArrayList<FormExecutionRule.WritebackField>();
    for (var field : fields) {
      if (!field.persistent()) {
        continue;
      }
      var access =
          RecordPermissionModel.access(policy, model, field.fieldId(), field.storageCode());
      if (!FormExecutionFields.readable(access)) {
        continue;
      }
      options.add(
          new FormExecutionRule.WritebackField(
              FormExecutionRule.Field.from(field, canEdit && writable(field, access), false),
              field.choices(),
              field.storageMode()));
    }
    return List.copyOf(options);
  }

  static void validate(
      PublishedApplicationForm form, Writeback writeback, Map<String, String> policy) {
    validateInternal(form, form, writeback, policy, policy, false);
  }

  static void validateRelated(
      PublishedApplicationForm source,
      PublishedApplicationForm target,
      Writeback writeback,
      Map<String, String> sourcePolicy,
      Map<String, String> targetPolicy) {
    validateInternal(source, target, writeback, sourcePolicy, targetPolicy, true);
  }

  private static void validateInternal(
      PublishedApplicationForm sourceForm,
      PublishedApplicationForm targetForm,
      Writeback writeback,
      Map<String, String> sourcePolicy,
      Map<String, String> targetPolicy,
      boolean crossForm) {
    if (writeback.condition() != null) {
      FormDocumentValidator.validateRelationCondition(
          writeback.condition(),
          sourceForm.document().fields().stream()
              .filter(FormExecutionRules::conditionField)
              .toList());
      for (String field : FormExecutionRules.fieldIds(writeback.condition())) {
        FormExecutionRuleService.requireReadableCondition(
            sourceForm.document().fields(), sourceForm.physicalModelId(), field, sourcePolicy);
      }
    }
    var relatedTarget = crossForm ? writeback.relatedTarget() : null;
    String sourceDetailId = relatedTarget != null ? relatedTarget.sourceDetailId() : null;
    boolean targetDetailFulfillment =
        relatedTarget != null && relatedTarget.isTargetDetailFulfillment();
    if (targetDetailFulfillment) {
      var matchSlot =
          slot(sourceForm, new Target(sourceDetailId, relatedTarget.rowMatchFieldId()));
      requireReadable(matchSlot, sourcePolicy);
      if (matchSlot.field().type() != FormFieldType.STRING
          && matchSlot.field().type() != FormFieldType.UUID) {
        throw invalid("Fulfillment rowMatchFieldId must reference a STRING or UUID field");
      }
      FormDetailRecordCoordinator.reference(targetForm, relatedTarget.targetDetailId());
    }
    for (Assignment assignment : writeback.assignments()) {
      if (crossForm && assignment.target().detailId() != null) {
        if (!targetDetailFulfillment
            || !relatedTarget.targetDetailId().equals(assignment.target().detailId())) {
          throw invalid("Cross-form related writeback supports main target fields only");
        }
      }
      var target = slot(targetForm, assignment.target());
      requireWritable(target, targetPolicy);
      var mode = assignment.effectiveMode();
      if (mode != WriteMode.SET && !numeric(target.field())) {
        throw invalid("Additive or subtractive writeback requires a numeric target field");
      }
      var value = assignment.value();
      if (target.field().storageMode() == FormStorageMode.ATTACHMENT
          && (value.source() != Source.SNAPSHOT || mode != WriteMode.SET)) {
        throw invalid("An attachment mapping requires an authorized snapshot field");
      }
      switch (value.source()) {
        case CONSTANT -> constant(assignment, target.field());
        case SNAPSHOT -> {
          var source = value.snapshot();
          if (crossForm) {
            if (sourceDetailId == null && source.detailId() != null) {
              throw invalid("Cross-form snapshot writeback requires a main source field");
            }
            if (targetDetailFulfillment
                && assignment.target().detailId() == null
                && source.detailId() != null) {
              throw invalid(
                  "Main-target assignment in fulfillment writeback requires a main source field");
            }
            if (sourceDetailId != null
                && source.detailId() != null
                && !sourceDetailId.equals(source.detailId())) {
              throw invalid(
                  "Detail-row related writeback snapshot must come from the main form or the same"
                      + " detail table");
            }
          }
          if (!crossForm
              && source.detailId() != null
              && !source.detailId().equals(assignment.target().detailId())) {
            throw invalid("A detail mapping requires the same approved row");
          }
          var input = slot(sourceForm, source);
          requireReadable(input, sourcePolicy);
          if (mode == WriteMode.SET) {
            if (!FormExecutionFields.assignable(input.field(), target.field())) {
              throw invalid("Writeback field types, precision or storage differ");
            }
          } else if (!numeric(input.field())) {
            throw invalid("Additive or subtractive snapshot requires a numeric source field");
          }
        }
        case DECISION -> requireText(target.field());
        case DECIDED_AT -> requireTime(target.field());
        case CALCULATION -> {
          var formula = formula(assignment, Instant.EPOCH);
          var refScope =
              crossForm && sourceDetailId != null
                  ? new Target(sourceDetailId, assignment.target().fieldId())
                  : assignment.target();
          for (String reference : formula.references()) {
            requireReadable(slot(sourceForm, reference(refScope, reference)), sourcePolicy);
          }
        }
        case RECEIPT -> {
          switch (value.receipt()) {
            case COMPLETED_AT -> requireTime(target.field());
            case RECORD_ID -> {
              if (target.field().type() != FormFieldType.UUID) {
                requireText(target.field());
              }
            }
            case OPERATION_ID, RESULT, REASON -> requireText(target.field());
            case OUTPUT -> {}
            default ->
                throw new IllegalStateException("Unexpected receipt field: " + value.receipt());
          }
        }
        default ->
            throw new IllegalStateException("Unexpected writeback source: " + value.source());
      }
    }
    validateTransitions(targetForm, writeback.transitions(), targetPolicy);
  }

  private static void validateTransitions(
      PublishedApplicationForm targetForm,
      List<TargetTransition> transitions,
      Map<String, String> targetPolicy) {
    if (transitions == null || transitions.isEmpty()) {
      return;
    }
    var targetConditionFields =
        targetForm.document().fields().stream()
            .filter(FormExecutionRules::conditionField)
            .toList();
    for (TargetTransition transition : transitions) {
      var target = slot(targetForm, transition.target());
      requireWritable(target, targetPolicy);
      if (transition.when() != null) {
        FormDocumentValidator.validateRelationCondition(transition.when(), targetConditionFields);
        for (String fieldId : FormExecutionRules.fieldIds(transition.when())) {
          FormExecutionRuleService.requireReadableCondition(
              targetForm.document().fields(), targetForm.physicalModelId(), fieldId, targetPolicy);
        }
      }
      var value = transition.value();
      switch (value.source()) {
        case CONSTANT -> {
          Object resolved = constant(value.constant(), target.field());
          if (resolved != null
              && !target.field().choices().isEmpty()
              && target.field().choices().stream()
                  .noneMatch(choice -> choice.value().equals(String.valueOf(resolved)))) {
            throw invalid("Target transition constant value must match an authored field choice");
          }
        }
        case DECIDED_AT -> requireTime(target.field());
        default ->
            throw invalid("Target transitions support CONSTANT or DECIDED_AT value sources only");
      }
    }
  }

  static List<Change> changes(
      PublishedApplicationForm form,
      Writeback writeback,
      ApplicationFormRecordView approved,
      Signal signal,
      Map<String, String> policy) {
    return changes(form, writeback, approved, signal, policy, WorkCalendarLookup.DEFAULT);
  }

  static List<Change> changes(
      PublishedApplicationForm form,
      Writeback writeback,
      ApplicationFormRecordView approved,
      Signal signal,
      Map<String, String> policy,
      WorkCalendarLookup calendars) {
    var result = new ArrayList<Change>();
    var approvedRows = new DetailRows(approved);
    for (Assignment assignment : writeback.assignments()) {
      var target = slot(form, assignment.target());
      requireWritable(target, policy);
      var detail = assignment.target().detailId();
      var formula =
          assignment.value().source() == Source.CALCULATION
              ? formula(assignment, signal.decidedAt(), calendars)
              : null;
      if (detail == null) {
        result.add(
            change(form, approved, approvedRows, null, assignment, target, signal, policy, formula));
      } else {
        for (DetailRow row : approvedRows.rows(detail)) {
          result.add(
              change(
                  form, approved, approvedRows, row, assignment, target, signal, policy, formula));
        }
      }
    }
    return List.copyOf(result);
  }

  static List<RelatedAssignment> relatedInputs(
      PublishedApplicationForm sourceForm,
      PublishedApplicationForm targetForm,
      Writeback writeback,
      ApplicationFormRecordView sourceRecord,
      Signal signal,
      Map<String, String> sourcePolicy,
      Map<String, String> targetPolicy) {
    return relatedInputs(
        sourceForm,
        targetForm,
        writeback,
        sourceRecord,
        signal,
        sourcePolicy,
        targetPolicy,
        WorkCalendarLookup.DEFAULT);
  }

  static List<RelatedAssignment> relatedInputs(
      PublishedApplicationForm sourceForm,
      PublishedApplicationForm targetForm,
      Writeback writeback,
      ApplicationFormRecordView sourceRecord,
      Signal signal,
      Map<String, String> sourcePolicy,
      Map<String, String> targetPolicy,
      WorkCalendarLookup calendars) {
    return relatedInputsForRow(
        sourceForm, targetForm, writeback, sourceRecord, null, signal, sourcePolicy, targetPolicy,
        calendars);
  }

  static List<RelatedAssignment> relatedInputsForRow(
      PublishedApplicationForm sourceForm,
      PublishedApplicationForm targetForm,
      Writeback writeback,
      ApplicationFormRecordView sourceRecord,
      DetailRow row,
      Signal signal,
      Map<String, String> sourcePolicy,
      Map<String, String> targetPolicy,
      WorkCalendarLookup calendars) {
    var result = new ArrayList<RelatedAssignment>();
    var sourceRows = new DetailRows(sourceRecord);
    String sourceDetailId =
        writeback.relatedTarget() == null ? null : writeback.relatedTarget().sourceDetailId();
    for (Assignment assignment : writeback.assignments()) {
      var target = slot(targetForm, assignment.target());
      requireWritable(target, targetPolicy);
      var formula =
          assignment.value().source() == Source.CALCULATION
              ? formula(assignment, signal.decidedAt(), calendars)
              : null;
      var refScope =
          sourceDetailId != null
              ? new Target(sourceDetailId, assignment.target().fieldId())
              : assignment.target();
      var computed =
          computeValue(
              sourceForm,
              sourceRecord,
              sourceRows,
              row,
              assignment,
              target,
              refScope,
              signal,
              sourcePolicy,
              formula);
      result.add(new RelatedAssignment(assignment.target(), assignment.effectiveMode(), computed));
    }
    return List.copyOf(result);
  }

  /**
   * Computes and aggregates detail-row related writeback assignments per unique target record ID.
   * Multiple rows referencing the same target record combine ADD/SUBTRACT deltas into one update.
   */
  static Map<String, List<RelatedAssignment>> aggregateRelatedRows(
      PublishedApplicationForm sourceForm,
      PublishedApplicationForm targetForm,
      Writeback writeback,
      ApplicationFormRecordView sourceRecord,
      Signal signal,
      Map<String, String> sourcePolicy,
      Map<String, String> targetPolicy,
      WorkCalendarLookup calendars) {
    var related = writeback.relatedTarget();
    if (related == null || related.sourceDetailId() == null) {
      return Map.of();
    }
    if (!sourceRecord.values().containsKey(related.sourceDetailId())) {
      throw denied();
    }
    var rows = FormDetailRecordCoordinator.parseRows(sourceRecord.values().get(related.sourceDetailId()));
    if (rows.isEmpty()) {
      return Map.of();
    }
    var aggregated = new LinkedHashMap<String, LinkedHashMap<Target, RelatedAssignment>>();
    for (DetailRow row : rows) {
      if (!row.values().containsKey(related.sourceFieldId())) {
        throw denied();
      }
      var rawTarget = row.values().get(related.sourceFieldId());
      if (rawTarget == null) {
        continue;
      }
      String targetRecordId = rawTarget.toString().trim();
      if (targetRecordId.isEmpty()) {
        continue;
      }
      var bucket = aggregated.get(targetRecordId);
      if (bucket == null) {
        if (aggregated.size() >= MAX_RELATED_BATCH_TARGETS) {
          throw invalid(
              "Detail-row related writeback exceeds the maximum of "
                  + MAX_RELATED_BATCH_TARGETS
                  + " unique target records");
        }
        bucket = new LinkedHashMap<>();
        aggregated.put(targetRecordId, bucket);
      }
      var rowInputs =
          relatedInputsForRow(
              sourceForm,
              targetForm,
              writeback,
              sourceRecord,
              row,
              signal,
              sourcePolicy,
              targetPolicy,
              calendars);
      for (var input : rowInputs) {
        var existing = bucket.get(input.target());
        if (existing == null || input.mode() == WriteMode.SET) {
          bucket.put(input.target(), input);
        } else if (input.value() != null) {
          if (existing.value() == null) {
            bucket.put(input.target(), input);
          } else {
            var targetField = slot(targetForm, input.target()).field();
            try {
              BigDecimal sum =
                  FormulaValues.number(existing.value()).add(FormulaValues.number(input.value()));
              bucket.put(
                  input.target(),
                  new RelatedAssignment(input.target(), input.mode(), wire(targetField, sum)));
            } catch (FormulaException failure) {
              throw invalid("Aggregated detail writeback value violates its field definition");
            }
          }
        }
      }
    }
    var result = new LinkedHashMap<String, List<RelatedAssignment>>();
    aggregated.forEach((id, map) -> result.put(id, List.copyOf(map.values())));
    return Collections.unmodifiableMap(result);
  }

  static List<RelatedAssignment> relatedParentInputs(
      PublishedApplicationForm sourceForm,
      PublishedApplicationForm targetForm,
      Writeback writeback,
      ApplicationFormRecordView sourceRecord,
      Signal signal,
      Map<String, String> sourcePolicy,
      Map<String, String> targetPolicy,
      WorkCalendarLookup calendars) {
    var result = new ArrayList<RelatedAssignment>();
    var sourceRows = new DetailRows(sourceRecord);
    for (Assignment assignment : writeback.assignments()) {
      if (assignment.target().detailId() != null) {
        continue;
      }
      var target = slot(targetForm, assignment.target());
      requireWritable(target, targetPolicy);
      var formula =
          assignment.value().source() == Source.CALCULATION
              ? formula(assignment, signal.decidedAt(), calendars)
              : null;
      var computed =
          computeValue(
              sourceForm,
              sourceRecord,
              sourceRows,
              null,
              assignment,
              target,
              assignment.target(),
              signal,
              sourcePolicy,
              formula);
      result.add(new RelatedAssignment(assignment.target(), assignment.effectiveMode(), computed));
    }
    return List.copyOf(result);
  }

  /**
   * Computes and aggregates source-detail fulfillment mutations per matched target detail row ID
   * (combining duplicate references to the same target row for ADD/SUBTRACT).
   */
  static Map<String, List<RelatedAssignment>> aggregateTargetDetailRows(
      PublishedApplicationForm sourceForm,
      PublishedApplicationForm targetForm,
      Writeback writeback,
      ApplicationFormRecordView sourceRecord,
      Signal signal,
      Map<String, String> sourcePolicy,
      Map<String, String> targetPolicy,
      WorkCalendarLookup calendars) {
    var related = writeback.relatedTarget();
    if (related == null || !related.isTargetDetailFulfillment()) {
      return Map.of();
    }
    var detailAssignments =
        writeback.assignments().stream()
            .filter(a -> related.targetDetailId().equals(a.target().detailId()))
            .toList();
    if (detailAssignments.isEmpty()) {
      return Map.of();
    }
    if (!sourceRecord.values().containsKey(related.sourceDetailId())) {
      throw denied();
    }
    var rows =
        FormDetailRecordCoordinator.parseRows(sourceRecord.values().get(related.sourceDetailId()));
    if (rows.isEmpty()) {
      return Map.of();
    }
    var sourceRows = new DetailRows(sourceRecord);
    var aggregated = new LinkedHashMap<String, LinkedHashMap<Target, RelatedAssignment>>();
    for (DetailRow row : rows) {
      if (!row.values().containsKey(related.rowMatchFieldId())) {
        continue;
      }
      var rawRowId = row.values().get(related.rowMatchFieldId());
      if (rawRowId == null) {
        continue;
      }
      String targetRowId = rawRowId.toString().trim();
      if (targetRowId.isEmpty()) {
        continue;
      }
      var bucket = aggregated.computeIfAbsent(targetRowId, ignored -> new LinkedHashMap<>());
      for (Assignment assignment : detailAssignments) {
        var target = slot(targetForm, assignment.target());
        requireWritable(target, targetPolicy);
        var formula =
            assignment.value().source() == Source.CALCULATION
                ? formula(assignment, signal.decidedAt(), calendars)
                : null;
        var refScope = new Target(related.sourceDetailId(), assignment.target().fieldId());
        var computed =
            computeValue(
                sourceForm,
                sourceRecord,
                sourceRows,
                row,
                assignment,
                target,
                refScope,
                signal,
                sourcePolicy,
                formula);
        var input = new RelatedAssignment(assignment.target(), assignment.effectiveMode(), computed);
        var existing = bucket.get(input.target());
        if (existing == null || input.mode() == WriteMode.SET) {
          bucket.put(input.target(), input);
        } else if (input.value() != null) {
          if (existing.value() == null) {
            bucket.put(input.target(), input);
          } else {
            try {
              BigDecimal sum =
                  FormulaValues.number(existing.value()).add(FormulaValues.number(input.value()));
              bucket.put(
                  input.target(),
                  new RelatedAssignment(
                      input.target(), input.mode(), wire(target.field(), sum)));
            } catch (FormulaException failure) {
              throw invalid("Unable to aggregate numeric fulfillment writeback values");
            }
          }
        }
      }
    }
    var result = new LinkedHashMap<String, List<RelatedAssignment>>(aggregated.size());
    aggregated.forEach((id, map) -> result.put(id, List.copyOf(map.values())));
    return Collections.unmodifiableMap(result);
  }

  /**
   * Prepares an atomic parent + owned-detail-row fulfillment mutation on one linked target record.
   * Untouched target detail rows are preserved with their existing versions; missing target rows
   * fail with RECORD_NOT_FOUND so fulfillment never silently drops mismatches.
   */
  static Mutation prepareRelatedDetailFulfillment(
      PublishedApplicationForm targetForm,
      String targetDetailId,
      List<RelatedAssignment> parentInputs,
      Map<String, List<RelatedAssignment>> rowInputs,
      ApplicationFormRecordView currentTarget,
      Map<String, String> targetPolicy) {
    Map<String, Object> values = new LinkedHashMap<>();
    var applied = new ArrayList<Change>();
    for (var input : parentInputs) {
      var target = slot(targetForm, input.target());
      requireWritable(target, targetPolicy);
      Object before = wire(target.field(), read(target, currentTarget.values(), null, targetPolicy));
      Object after = applyMode(target.field(), before, input.value(), input.mode());
      if (Objects.equals(before, after)) {
        continue;
      }
      applied.add(new Change(input.target(), null, before, after));
      values.put(input.target().fieldId(), after);
    }
    if (!rowInputs.isEmpty()) {
      if (!currentTarget.values().containsKey(targetDetailId)) {
        throw denied();
      }
      var existingRows =
          FormDetailRecordCoordinator.parseRows(currentTarget.values().get(targetDetailId));
      var byId = new LinkedHashMap<String, DetailRow>();
      for (DetailRow row : existingRows) {
        if (row.id() != null) {
          byId.put(row.id(), row);
        }
      }
      for (String requiredRowId : rowInputs.keySet()) {
        if (!byId.containsKey(requiredRowId)) {
          throw new ApplicationFormException(
              ApplicationFormErrorCode.RECORD_NOT_FOUND,
              "Target fulfillment detail row not found: " + requiredRowId);
        }
      }
      var nextRows = new ArrayList<Map<String, Object>>(existingRows.size());
      boolean anyRowChanged = false;
      for (DetailRow row : existingRows) {
        var mutationsForRow = row.id() == null ? null : rowInputs.get(row.id());
        Map<String, Object> rowPatch = new LinkedHashMap<>();
        if (mutationsForRow != null) {
          for (var input : mutationsForRow) {
            var target = slot(targetForm, input.target());
            requireWritable(target, targetPolicy);
            Object before =
                wire(target.field(), read(target, currentTarget.values(), row, targetPolicy));
            Object after = applyMode(target.field(), before, input.value(), input.mode());
            if (Objects.equals(before, after)) {
              continue;
            }
            anyRowChanged = true;
            applied.add(new Change(input.target(), row.id(), before, after));
            rowPatch.put(input.target().fieldId(), after);
          }
        }
        nextRows.add(
            Map.of(
                "id",
                row.id(),
                "version",
                row.version() == null ? 0L : row.version(),
                "values",
                Collections.unmodifiableMap(rowPatch)));
      }
      if (anyRowChanged) {
        values.put(targetDetailId, List.copyOf(nextRows));
      }
    }
    return new Mutation(Collections.unmodifiableMap(values), List.copyOf(applied));
  }

  static List<Change> previewRelatedChanges(
      PublishedApplicationForm sourceForm,
      PublishedApplicationForm targetForm,
      Writeback writeback,
      ApplicationFormRecordView sourceRecord,
      Signal signal,
      Map<String, String> sourcePolicy,
      Map<String, String> targetPolicy) {
    return previewRelatedChanges(
        sourceForm,
        targetForm,
        writeback,
        sourceRecord,
        signal,
        sourcePolicy,
        targetPolicy,
        WorkCalendarLookup.DEFAULT);
  }

  static List<Change> previewRelatedChanges(
      PublishedApplicationForm sourceForm,
      PublishedApplicationForm targetForm,
      Writeback writeback,
      ApplicationFormRecordView sourceRecord,
      Signal signal,
      Map<String, String> sourcePolicy,
      Map<String, String> targetPolicy,
      WorkCalendarLookup calendars) {
    if (writeback.relatedTarget() != null && writeback.relatedTarget().isTargetDetailFulfillment()) {
      var changes = new ArrayList<Change>();
      relatedParentInputs(
              sourceForm, targetForm, writeback, sourceRecord, signal, sourcePolicy, targetPolicy, calendars)
          .forEach(input -> changes.add(new Change(input.target(), null, null, input.value())));
      aggregateTargetDetailRows(
              sourceForm, targetForm, writeback, sourceRecord, signal, sourcePolicy, targetPolicy, calendars)
          .forEach(
              (rowId, inputs) ->
                  inputs.forEach(
                      input -> changes.add(new Change(input.target(), rowId, null, input.value()))));
      return List.copyOf(changes);
    }
    if (writeback.relatedTarget() != null && writeback.relatedTarget().sourceDetailId() != null) {
      var changes = new ArrayList<Change>();
      aggregateRelatedRows(
              sourceForm,
              targetForm,
              writeback,
              sourceRecord,
              signal,
              sourcePolicy,
              targetPolicy,
              calendars)
          .forEach(
              (targetId, inputs) ->
                  inputs.forEach(
                      input -> changes.add(new Change(input.target(), targetId, null, input.value()))));
      return List.copyOf(changes);
    }
    return relatedInputs(
            sourceForm,
            targetForm,
            writeback,
            sourceRecord,
            signal,
            sourcePolicy,
            targetPolicy,
            calendars)
        .stream()
        .map(input -> new Change(input.target(), null, null, input.value()))
        .toList();
  }

  static Mutation prepareRelated(
      PublishedApplicationForm targetForm,
      List<RelatedAssignment> inputs,
      ApplicationFormRecordView currentTarget,
      Map<String, String> targetPolicy) {
    Map<String, Object> values = new LinkedHashMap<>();
    var applied = new ArrayList<Change>();
    for (var input : inputs) {
      var target = slot(targetForm, input.target());
      requireWritable(target, targetPolicy);
      Object before = wire(target.field(), read(target, currentTarget.values(), null, targetPolicy));
      Object after = applyMode(target.field(), before, input.value(), input.mode());
      if (Objects.equals(before, after)) {
        continue;
      }
      applied.add(new Change(input.target(), null, before, after));
      values.put(input.target().fieldId(), after);
    }
    return new Mutation(Collections.unmodifiableMap(values), List.copyOf(applied));
  }

  /**
   * Evaluates ordered post-write target transitions against recalculated target values (first
   * matching transition per target field wins) and merges resulting changes into the mutation.
   */
  static Mutation applyTransitions(
      PublishedApplicationForm targetForm,
      Writeback spec,
      ApplicationFormRecordView currentTarget,
      Mutation base,
      Map<String, Object> prospectiveValues,
      Signal signal,
      Map<String, String> targetPolicy) {
    if (spec.transitions().isEmpty()) {
      return base;
    }
    Map<String, Object> workingValues = new LinkedHashMap<>(base.values());
    Map<String, Object> evalValues = new LinkedHashMap<>(currentTarget.values());
    if (prospectiveValues != null) {
      evalValues.putAll(prospectiveValues);
    }
    evalValues.putAll(workingValues);
    var changes = new ArrayList<Change>(base.changes());
    Set<String> matchedFields = new HashSet<>();
    for (TargetTransition transition : spec.transitions()) {
      String fieldId = transition.target().fieldId();
      if (matchedFields.contains(fieldId)) {
        continue;
      }
      if (transition.when() != null
          && !FormExecutionRules.matches(transition.when(), targetForm, evalValues, targetPolicy)) {
        continue;
      }
      matchedFields.add(fieldId);
      var target = slot(targetForm, transition.target());
      requireWritable(target, targetPolicy);
      Object raw =
          transition.value().source() == Source.CONSTANT
              ? constant(transition.value().constant(), target.field())
              : instant(signal.decidedAt(), target.field());
      Object after = wire(target.field(), raw);
      Object before = wire(target.field(), read(target, currentTarget.values(), null, targetPolicy));
      evalValues.put(fieldId, after);
      if (!Objects.equals(before, after)) {
        workingValues.put(fieldId, after);
        changes.removeIf(c -> Objects.equals(c.target(), transition.target()) && c.rowId() == null);
        changes.add(new Change(transition.target(), null, before, after));
      }
    }
    return new Mutation(Collections.unmodifiableMap(workingValues), List.copyOf(changes));
  }

  private static Change change(
      PublishedApplicationForm form,
      ApplicationFormRecordView approved,
      DetailRows approvedRows,
      DetailRow row,
      Assignment assignment,
      Slot target,
      Signal signal,
      Map<String, String> policy,
      FormulaEngine.CompiledFormula formula) {
    var before = read(target, approved.values(), row, policy);
    var computed =
        computeValue(
            form,
            approved,
            approvedRows,
            row,
            assignment,
            target,
            assignment.target(),
            signal,
            policy,
            formula);
    var after = applyMode(target.field(), before, computed, assignment.effectiveMode());
    return new Change(assignment.target(), row == null ? null : row.id(), before, after);
  }

  private static Object computeValue(
      PublishedApplicationForm sourceForm,
      ApplicationFormRecordView sourceRecord,
      DetailRows sourceRows,
      DetailRow row,
      Assignment assignment,
      Slot target,
      Target calculationScope,
      Signal signal,
      Map<String, String> sourcePolicy,
      FormulaEngine.CompiledFormula formula) {
    var source = assignment.value();
    Object raw =
        switch (source.source()) {
          case CONSTANT -> constant(assignment, target.field());
          case SNAPSHOT ->
              read(slot(sourceForm, source.snapshot()), sourceRecord.values(), row, sourcePolicy);
          case DECISION -> signal.decision().name();
          case DECIDED_AT -> instant(signal.decidedAt(), target.field());
          case CALCULATION ->
              evaluate(
                  sourceForm,
                  sourceRecord,
                  sourceRows,
                  row,
                  calculationScope,
                  formula,
                  sourcePolicy);
          case RECEIPT -> receipt(assignment, signal, target.field());
        };
    return raw == null && assignment.effectiveMode() != WriteMode.SET
        ? null
        : wire(target.field(), raw);
  }

  private static Object applyMode(
      FormFieldDefinition field, Object currentValue, Object computedValue, WriteMode mode) {
    if (mode == WriteMode.SET) {
      return wire(field, computedValue);
    }
    if (computedValue == null) {
      return wire(field, currentValue);
    }
    try {
      BigDecimal base =
          currentValue == null ? BigDecimal.ZERO : FormulaValues.number(currentValue);
      BigDecimal delta = FormulaValues.number(computedValue);
      BigDecimal combined = mode == WriteMode.ADD ? base.add(delta) : base.subtract(delta);
      return wire(field, combined);
    } catch (FormulaException failure) {
      throw invalid("The additive or subtractive writeback value violates its field definition");
    }
  }

  private static boolean numeric(FormFieldDefinition field) {
    return field.type() == FormFieldType.INT32
        || field.type() == FormFieldType.INT64
        || field.type() == FormFieldType.DECIMAL;
  }

  /**
   * Prepares a partial parent update and complete row identities for modified owned collections.
   */
  static Mutation prepare(
      PublishedApplicationForm form,
      Writeback writeback,
      ApplicationFormRecordView approved,
      ApplicationFormRecordView current,
      List<Change> changes,
      List<Change> preceding,
      long baselineVersion,
      Map<String, String> policy) {
    if (current.state() != approved.state()
        || writeback.conflict()
                == org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ConflictPolicy
                    .REQUIRE_VERSION
            && current.version() != baselineVersion) {
      throw changed();
    }
    Map<Cell, Object> earlierValues = new HashMap<>();
    for (Change change : preceding) {
      earlierValues.put(new Cell(change.target(), change.rowId()), change.after());
    }
    var applied = new ArrayList<Change>();
    var approvedRows = new DetailRows(approved);
    var currentRows = new DetailRows(current);

    Map<String, Object> values = new LinkedHashMap<>();
    Map<String, Map<String, Map<String, Object>>> detailUpdates = new LinkedHashMap<>();
    Map<Target, Slot> targets = new HashMap<>();
    for (Change change : changes) {
      var target = targets.computeIfAbsent(change.target(), field -> slot(form, field));
      var currentRow =
          change.rowId() == null
              ? null
              : currentRows.require(change.target().detailId(), change.rowId());
      var expected =
          earlierValues.getOrDefault(new Cell(change.target(), change.rowId()), change.before());
      Object before = wire(target.field(), read(target, current.values(), currentRow, policy));
      if (!Objects.equals(wire(target.field(), expected), before)) {
        throw changed();
      }
      if (Objects.equals(before, change.after())) {
        continue;
      }
      applied.add(new Change(change.target(), change.rowId(), before, change.after()));
      if (change.rowId() == null) {
        values.put(change.target().fieldId(), change.after());
      } else {
        detailUpdates
            .computeIfAbsent(change.target().detailId(), ignored -> new LinkedHashMap<>())
            .computeIfAbsent(change.rowId(), ignored -> new LinkedHashMap<>())
            .put(change.target().fieldId(), change.after());
      }
    }
    for (String dependency : FormExecutionRules.fieldIds(writeback.condition())) {
      checkDependency(
          form, approved, currentRows, new Target(null, dependency), null, earlierValues, policy);
    }
    for (Assignment assignment : writeback.assignments()) {
      var value = assignment.value();
      List<Target> inputs =
          switch (value.source()) {
            case SNAPSHOT -> List.of(value.snapshot());
            case CALCULATION ->
                formula(assignment, Instant.EPOCH).references().stream()
                    .map(name -> reference(assignment.target(), name))
                    .toList();
            default -> List.of();
          };
      for (Target input : inputs) {
        if (input.detailId() == null) {
          checkDependency(form, approved, currentRows, input, null, earlierValues, policy);
        } else {
          for (DetailRow row : approvedRows.rows(input.detailId())) {
            checkDependency(form, approved, currentRows, input, row, earlierValues, policy);
          }
        }
      }
    }
    for (var detail : detailUpdates.entrySet()) {
      var updates = detail.getValue();
      values.put(
          detail.getKey(),
          currentRows.rows(detail.getKey()).stream()
              .map(
                  row ->
                      Map.of(
                          "id",
                          row.id(),
                          "version",
                          row.version(),
                          "values",
                          updates.getOrDefault(row.id(), Map.of())))
              .toList());
    }
    return new Mutation(Collections.unmodifiableMap(values), List.copyOf(applied));
  }

  private static void checkDependency(
      PublishedApplicationForm form,
      ApplicationFormRecordView approved,
      DetailRows current,
      Target input,
      DetailRow row,
      Map<Cell, Object> earlier,
      Map<String, String> policy) {
    var field = slot(form, input);
    var id = row == null ? null : row.id();
    Object expected =
        earlier.getOrDefault(new Cell(input, id), read(field, approved.values(), row, policy));
    var live = id == null ? null : current.require(input.detailId(), id);
    requireUnchanged(field.field(), expected, read(field, current.record.values(), live, policy));
  }

  private static void requireUnchanged(FormFieldDefinition field, Object expected, Object actual) {
    if (!Objects.equals(wire(field, expected), wire(field, actual))) {
      throw changed();
    }
  }

  private static Object receipt(Assignment assignment, Signal signal, FormFieldDefinition target) {
    var value = signal.receipt();
    if (value == null) {
      throw invalid("The preceding business receipt is unavailable");
    }
    Object result =
        switch (assignment.value().receipt()) {
          case OPERATION_ID -> value.operationId();
          case RECORD_ID -> value.recordId();
          case RESULT -> value.result();
          case REASON -> value.reason();
          case COMPLETED_AT -> instant(value.completedAt(), target);
          case OUTPUT -> {
            var external = value.outputs().get(assignment.value().output());
            if (external == null) {
              throw invalid("The selected external output is absent");
            }
            yield constant(external, target);
          }
        };
    if (result == null
        && assignment.value().receipt()
            != org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ReceiptField.OUTPUT) {
      throw invalid("The selected business receipt field is absent");
    }
    return result;
  }

  private static Object instant(Instant instant, FormFieldDefinition target) {
    if (instant == null) {
      return null;
    }
    var at = instant.truncatedTo(ChronoUnit.MICROS);
    return target.type() == FormFieldType.DATE
        ? at.atOffset(ZoneOffset.UTC).toLocalDate().toString()
        : at.toString();
  }

  private static Target reference(Target target, String name) {
    if (name.startsWith("parent.")) {
      return new Target(null, name.substring("parent.".length()));
    }
    if (name.startsWith("row.") && target.detailId() != null) {
      return new Target(target.detailId(), name.substring("row.".length()));
    }
    if (target.detailId() == null) {
      int dot = name.indexOf('.');
      if (dot > 0 && dot < name.length() - 1 && name.indexOf('.', dot + 1) < 0) {
        return new Target(name.substring(0, dot), name.substring(dot + 1));
      }
    }
    return new Target(target.detailId(), name);
  }

  private static FormulaEngine.CompiledFormula formula(
      Assignment assignment, Instant decisionTime) {
    return formula(assignment, decisionTime, WorkCalendarLookup.DEFAULT);
  }

  private static FormulaEngine.CompiledFormula formula(
      Assignment assignment, Instant decisionTime, WorkCalendarLookup calendars) {
    try {
      return new FormulaEngine(
              StandardFunctions.all(calendars == null ? WorkCalendarLookup.DEFAULT : calendars),
              Clock.fixed(decisionTime, ZoneOffset.UTC))
          .compile(assignment.value().calculation().expression());
    } catch (FormulaException failure) {
      throw invalid("Invalid writeback calculation");
    }
  }

  private static Object evaluate(
      PublishedApplicationForm form,
      ApplicationFormRecordView approved,
      DetailRows approvedRows,
      DetailRow row,
      Target target,
      FormulaEngine.CompiledFormula formula,
      Map<String, String> policy) {
    try {
      return formula.evaluate(
          name -> {
            var source = slot(form, reference(target, name));
            if (target.detailId() == null && source.detail() != null) {
              var items = new ArrayList<Object>();
              for (DetailRow detailRow : approvedRows.rows(source.detail())) {
                items.add(
                    FormCalculationValues.typed(
                        source.field(), read(source, approved.values(), detailRow, policy)));
              }
              return Collections.unmodifiableList(items);
            }
            return FormCalculationValues.typed(
                source.field(), read(source, approved.values(), row, policy));
          });
    } catch (FormulaException failure) {
      throw invalid("Writeback calculation failed");
    }
  }

  private static Object constant(Assignment assignment, FormFieldDefinition field) {
    return constant(assignment.value().constant(), field);
  }

  static Object constant(FormValue constant, FormFieldDefinition field) {
    if (constant.kind() == FormValueKind.BOOLEAN
        && !("true".equals(constant.value()) || "false".equals(constant.value()))) {
      throw invalid("Invalid writeback boolean");
    }
    var kind = kind(field.type());
    if (constant.kind() != kind && constant.kind() != FormValueKind.NULL) {
      throw invalid("The writeback constant uses an incorrect type");
    }
    try {
      return wire(field, FormRecordPayloadCompiler.value(constant));
    } catch (IllegalArgumentException failure) {
      throw invalid("The writeback constant is invalid");
    }
  }

  static void validateExternalOutput(
      PublishedApplicationForm form, Target target, FormValue value) {
    constant(value, slot(form, target).field());
  }

  static FormValueKind externalOutputKind(PublishedApplicationForm form, Target target) {
    return kind(slot(form, target).field().type());
  }

  private static FormValueKind kind(FormFieldType type) {
    return switch (type) {
      case STRING, TEXT -> FormValueKind.STRING;
      case INT32, INT64 -> FormValueKind.INTEGER;
      default -> FormValueKind.valueOf(type.name());
    };
  }

  private static Object wire(FormFieldDefinition field, Object value) {
    try {
      return FormCalculationValues.wire(field, FormCalculationValues.typed(field, value));
    } catch (FormulaException failure) {
      throw invalid("The mapped writeback value violates its field definition");
    }
  }

  private static Object read(
      Slot slot, Map<String, Object> parent, DetailRow row, Map<String, String> policy) {
    requireReadable(slot, policy);
    var values =
        slot.detail() == null ? parent : row == null ? Map.<String, Object>of() : row.values();
    if (!values.containsKey(slot.field().fieldId())) {
      throw denied();
    }
    return values.get(slot.field().fieldId());
  }

  private static Slot slot(PublishedApplicationForm form, Target target) {
    var detail =
        target.detailId() == null ? null : FormApprovalMapping.detail(form, target.detailId());
    var fields = detail == null ? form.document().fields() : detail.fields();
    var field =
        fields.stream()
            .filter(
                candidate -> candidate.fieldId().equals(target.fieldId()) && candidate.persistent())
            .findFirst()
            .orElseThrow(() -> invalid("Unknown persisted writeback field"));
    var model =
        detail == null
            ? form.physicalModelId()
            : FormDetailRecordCoordinator.reference(form, detail.detailId()).physicalModelId();
    return new Slot(target.detailId(), model, field);
  }

  static boolean writable(FormFieldDefinition field, String access) {
    return field.persistent()
        && field.allowsWrite(FormRecordState.SUBMITTED)
        && (access == null || "EDITABLE".equals(access));
  }

  private static void requireWritable(Slot slot, Map<String, String> policy) {
    if (!writable(slot.field(), access(slot, policy))) {
      throw denied();
    }
  }

  private static void requireReadable(Slot slot, Map<String, String> policy) {
    if (!FormExecutionFields.readable(access(slot, policy))) {
      throw denied();
    }
  }

  private static String access(Slot slot, Map<String, String> policy) {
    return RecordPermissionModel.access(
        policy, slot.model(), slot.field().fieldId(), slot.field().storageCode());
  }

  private static void requireText(FormFieldDefinition field) {
    if (field.type() != FormFieldType.STRING && field.type() != FormFieldType.TEXT) {
      throw invalid("This writeback source requires a text field");
    }
  }

  private static void requireTime(FormFieldDefinition field) {
    if (field.type() != FormFieldType.DATE && field.type() != FormFieldType.DATETIME) {
      throw invalid("This writeback source requires a date or timestamp field");
    }
  }

  private static ApplicationFormException invalid(String message) {
    return FormApprovalMapping.invalid(message);
  }

  private static ApplicationFormException changed() {
    return new ApplicationFormException(
        ApplicationFormErrorCode.RECORD_CONFLICT,
        "Original record changed after its approval baseline");
  }

  private static ApplicationFormException denied() {
    return new ApplicationFormException(
        ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
        "A writeback field is outside the current authorization");
  }

  record Change(Target target, String rowId, Object before, Object after) {}

  record RelatedAssignment(Target target, WriteMode mode, Object value) {}

  record Mutation(Map<String, Object> values, List<Change> changes) {}

  private record Cell(Target target, String row) {}

  private record Slot(String detail, String model, FormFieldDefinition field) {}

  private static final class DetailRows {
    private final ApplicationFormRecordView record;
    private final Map<String, List<DetailRow>> collections = new HashMap<>();
    private final Map<String, Map<String, DetailRow>> identities = new HashMap<>();

    DetailRows(ApplicationFormRecordView record) {
      this.record = record;
    }

    List<DetailRow> rows(String detail) {
      return collections.computeIfAbsent(
          detail,
          key -> {
            if (!record.values().containsKey(key)) {
              throw denied();
            }
            return FormDetailRecordCoordinator.parseRows(record.values().get(key));
          });
    }

    DetailRow require(String detail, String id) {
      var index =
          identities.computeIfAbsent(
              detail,
              key -> {
                Map<String, DetailRow> rowsById = new HashMap<>();
                for (DetailRow row : rows(key)) {
                  rowsById.put(row.id(), row);
                }
                return rowsById;
              });
      var row = index.get(id);
      if (row == null) {
        throw changed();
      }
      return row;
    }
  }
}
