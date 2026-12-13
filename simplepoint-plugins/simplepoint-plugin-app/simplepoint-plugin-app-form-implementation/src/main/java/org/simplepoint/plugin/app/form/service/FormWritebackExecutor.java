package org.simplepoint.plugin.app.form.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.RelatedTarget;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Writeback;
import org.simplepoint.plugin.app.form.api.model.UpdateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Applies an approved partial mutation outside the APP execution journal transaction. */
@Component
class FormWritebackExecutor {
  private final FormSubmissionJournal submissions;
  private final FormApprovalExecutionJournal executions;
  private final FormExecutionPlanJournal plans;
  private final FormSubmissionHistory history;
  private final PublishedApplicationFormResolver forms;
  private final FormRelationTargetResolver relations;
  private final DnaInvocationContextFactory contexts;
  private final ApplicationFormRecordServiceImpl records;
  private final AuthorizationContextService authorization;
  private final FormSubmissionCodec codec;
  private final @Nullable FormAutomatedReferenceMappingResolver referenceMappings;

  FormWritebackExecutor(
      FormSubmissionJournal submissions,
      FormApprovalExecutionJournal executions,
      FormExecutionPlanJournal plans,
      FormSubmissionHistory history,
      PublishedApplicationFormResolver forms,
      FormRelationTargetResolver relations,
      DnaInvocationContextFactory contexts,
      ApplicationFormRecordServiceImpl records,
      AuthorizationContextService authorization,
      FormSubmissionCodec codec) {
    this(
        submissions,
        executions,
        plans,
        history,
        forms,
        relations,
        contexts,
        records,
        authorization,
        codec,
        null);
  }

  @Autowired
  FormWritebackExecutor(
      FormSubmissionJournal submissions,
      FormApprovalExecutionJournal executions,
      FormExecutionPlanJournal plans,
      FormSubmissionHistory history,
      PublishedApplicationFormResolver forms,
      FormRelationTargetResolver relations,
      DnaInvocationContextFactory contexts,
      ApplicationFormRecordServiceImpl records,
      AuthorizationContextService authorization,
      FormSubmissionCodec codec,
      @Autowired(required = false) @Nullable FormAutomatedReferenceMappingResolver referenceMappings) {
    this.submissions = submissions;
    this.executions = executions;
    this.plans = plans;
    this.history = history;
    this.forms = forms;
    this.relations = relations;
    this.contexts = contexts;
    this.records = records;
    this.authorization = authorization;
    this.codec = codec;
    this.referenceMappings = referenceMappings;
  }

  void execute(
      FormApprovalExecutionJournal.Work work,
      FormSubmissionJournal.Snapshot snapshot,
      Writeback spec) {
    var accepted = snapshot.accepted();
    var source = accepted.form();
    var authority = FormSubmissionAuthorization.current(authorization, accepted);
    try (var ignored = new FormSubmissionAuthorization(authority, source.resourceCode())) {
      var form =
          forms.resolveVersion(
              source.applicationId(), source.pageId(), source.formId(), source.formVersion());
      forms.requireRead(form);
      if (spec.relatedTarget() != null) {
        executeRelated(work, snapshot, form, spec, authority);
        return;
      }
      forms.requireAction(form, "records.edit");
      var policy = contexts.forForm(form).fieldPermissions();
      FormWritebackMapping.validate(form, spec, policy);
      var prepared =
          work.commandJson() == null ? null : codec.read(work.commandJson(), Prepared.class);
      if (prepared == null) {
        var approved = history.read(snapshot);
        if (!FormExecutionRules.matches(spec.condition(), form, approved, policy)) {
          executions.skipped(work);
          return;
        }
        var changes =
            FormWritebackMapping.changes(
                form, spec, approved, work.signal(), policy, contexts.workCalendars(form.tenantId()));
        var current = records.get(form, approved.id());
        submissions.requireCurrentAttempt(snapshot);
        var preceding = plans.priorWrites(work, approved.id());
        var mutation =
            FormWritebackMapping.prepare(
                form,
                spec,
                approved,
                current,
                changes,
                preceding.changes(),
                preceding.version() == null ? approved.version() : preceding.version(),
                policy);
        mutation = applyPostWriteTransitions(form, spec, current, mutation, work.signal(), policy);
        if (mutation.changes().isEmpty()) {
          executions.written(
              work,
              current.id(),
              new FormExecutionPlanJournal.WritebackReceipt(current.version(), List.of()));
          return;
        }
        var resolved =
            referenceMappings == null
                ? new FormAutomatedReferenceMappingResolver.ResolvedWrite(mutation.values(), null)
                : referenceMappings.resolveForUpdate(form, current, mutation.values());
        prepared =
            new Prepared(
                snapshot.record().id(),
                new UpdateApplicationFormRecordCommand(
                    new ApplicationFormRuntimeIdentity(form.formId(), form.formVersion()),
                    current.version(),
                    "approval:" + work.id(),
                    current.state(),
                    resolved.values(),
                    resolved.referenceMappings()),
                mutation.changes());
        if (!executions.pin(work, codec.write(prepared))) {
          return;
        }
      }
      var result = records.captureUpdate(form, snapshot.record().id(), prepared.command());
      executions.written(
          work,
          result.id(),
          new FormExecutionPlanJournal.WritebackReceipt(result.version(), prepared.changes()));
    }
  }

  private void executeRelated(
      FormApprovalExecutionJournal.Work work,
      FormSubmissionJournal.Snapshot snapshot,
      PublishedApplicationForm sourceForm,
      Writeback spec,
      AuthorizationContext authority) {
    var related = spec.relatedTarget();
    var sourcePolicy = contexts.forForm(sourceForm).fieldPermissions();
    var targetForm = resolveRelatedTarget(sourceForm, related, sourcePolicy);
    if (related.sourceDetailId() != null && !related.isTargetDetailFulfillment()) {
      executeRelatedBatch(work, snapshot, sourceForm, targetForm, spec, sourcePolicy, authority);
      return;
    }
    var prepared =
        work.commandJson() == null ? null : codec.read(work.commandJson(), Prepared.class);
    ApplicationFormRecordView approved = null;
    if (prepared == null) {
      approved = history.read(snapshot);
      if (!FormExecutionRules.matches(spec.condition(), sourceForm, approved, sourcePolicy)) {
        executions.skipped(work);
        return;
      }
    }
    try (var ignored = new FormSubmissionAuthorization(authority, targetForm.resourceCode())) {
      forms.requireRead(targetForm);
      forms.requireAction(targetForm, "records.edit");
      var targetPolicy = contexts.forForm(targetForm).fieldPermissions();
      FormWritebackMapping.validateRelated(sourceForm, targetForm, spec, sourcePolicy, targetPolicy);
      if (prepared == null) {
        var targetRecordId = extractLinkedRecordId(sourceForm, related, approved.values());
        if (targetRecordId == null) {
          executions.skipped(work);
          return;
        }
        submissions.requireCurrentAttempt(snapshot);
        var currentTarget = records.get(targetForm, targetRecordId);
        FormWritebackMapping.Mutation mutation;
        if (related.isTargetDetailFulfillment()) {
          var parentInputs =
              FormWritebackMapping.relatedParentInputs(
                  sourceForm,
                  targetForm,
                  spec,
                  approved,
                  work.signal(),
                  sourcePolicy,
                  targetPolicy,
                  contexts.workCalendars(sourceForm.tenantId()));
          var rowInputs =
              FormWritebackMapping.aggregateTargetDetailRows(
                  sourceForm,
                  targetForm,
                  spec,
                  approved,
                  work.signal(),
                  sourcePolicy,
                  targetPolicy,
                  contexts.workCalendars(sourceForm.tenantId()));
          if (parentInputs.isEmpty() && rowInputs.isEmpty()) {
            executions.skipped(work);
            return;
          }
          mutation =
              FormWritebackMapping.prepareRelatedDetailFulfillment(
                  targetForm,
                  related.targetDetailId(),
                  parentInputs,
                  rowInputs,
                  currentTarget,
                  targetPolicy);
        } else {
          var inputs =
              FormWritebackMapping.relatedInputs(
                  sourceForm,
                  targetForm,
                  spec,
                  approved,
                  work.signal(),
                  sourcePolicy,
                  targetPolicy,
                  contexts.workCalendars(sourceForm.tenantId()));
          mutation =
              FormWritebackMapping.prepareRelated(targetForm, inputs, currentTarget, targetPolicy);
        }
        mutation =
            applyPostWriteTransitions(
                targetForm, spec, currentTarget, mutation, work.signal(), targetPolicy);
        if (mutation.changes().isEmpty()) {
          executions.written(
              work,
              currentTarget.id(),
              new FormExecutionPlanJournal.WritebackReceipt(currentTarget.version(), List.of()));
          return;
        }
        var resolved =
            referenceMappings == null
                ? new FormAutomatedReferenceMappingResolver.ResolvedWrite(mutation.values(), null)
                : referenceMappings.resolveForUpdate(targetForm, currentTarget, mutation.values());
        String key =
            work.attempts() <= 1
                ? "approval:" + work.id()
                : "approval:" + work.id() + ":a" + work.attempts();
        prepared =
            new Prepared(
                currentTarget.id(),
                new UpdateApplicationFormRecordCommand(
                    new ApplicationFormRuntimeIdentity(
                        targetForm.formId(), targetForm.formVersion()),
                    currentTarget.version(),
                    key,
                    currentTarget.state(),
                    resolved.values(),
                    resolved.referenceMappings()),
                mutation.changes());
        if (!executions.pin(work, codec.write(prepared))) {
          return;
        }
      }
      final var recordId = prepared.targetRecordId();
      try {
        var result = records.updateInternal(targetForm, recordId, prepared.command()).currentRecord();
        executions.written(
            work,
            result.id(),
            new FormExecutionPlanJournal.WritebackReceipt(result.version(), prepared.changes()));
      } catch (ApplicationFormException failure) {
        if (failure.errorCode() == ApplicationFormErrorCode.RECORD_CONFLICT) {
          executions.clearPin(work);
        }
        throw failure;
      }
    }
  }

  private void executeRelatedBatch(
      FormApprovalExecutionJournal.Work work,
      FormSubmissionJournal.Snapshot snapshot,
      PublishedApplicationForm sourceForm,
      PublishedApplicationForm targetForm,
      Writeback spec,
      Map<String, String> sourcePolicy,
      AuthorizationContext authority) {
    var progress =
        work.commandJson() == null ? null : codec.read(work.commandJson(), BatchProgress.class);
    var approved = history.read(snapshot);
    if (progress == null
        && !FormExecutionRules.matches(spec.condition(), sourceForm, approved, sourcePolicy)) {
      executions.skipped(work);
      return;
    }
    try (var ignored = new FormSubmissionAuthorization(authority, targetForm.resourceCode())) {
      forms.requireRead(targetForm);
      forms.requireAction(targetForm, "records.edit");
      var targetPolicy = contexts.forForm(targetForm).fieldPermissions();
      FormWritebackMapping.validateRelated(sourceForm, targetForm, spec, sourcePolicy, targetPolicy);
      var grouped =
          FormWritebackMapping.aggregateRelatedRows(
              sourceForm,
              targetForm,
              spec,
              approved,
              work.signal(),
              sourcePolicy,
              targetPolicy,
              contexts.workCalendars(sourceForm.tenantId()));
      if (grouped.isEmpty()) {
        executions.skipped(work);
        return;
      }
      List<BatchItem> items;
      if (progress == null) {
        submissions.requireCurrentAttempt(snapshot);
        for (var entry : grouped.entrySet()) {
          var currentTarget = records.get(targetForm, entry.getKey());
          var mutation =
              FormWritebackMapping.prepareRelated(
                  targetForm, entry.getValue(), currentTarget, targetPolicy);
          mutation =
              applyPostWriteTransitions(
                  targetForm, spec, currentTarget, mutation, work.signal(), targetPolicy);
          if (!mutation.changes().isEmpty()) {
            var resolved =
                referenceMappings == null
                    ? new FormAutomatedReferenceMappingResolver.ResolvedWrite(
                        mutation.values(), null)
                    : referenceMappings.resolveForUpdate(
                        targetForm, currentTarget, mutation.values());
            records.validateRelatedWritebackMutation(
                targetForm, currentTarget, resolved.values(), resolved.referenceMappings());
          }
        }
        items = new ArrayList<>(grouped.size());
        for (String targetId : grouped.keySet()) {
          items.add(new BatchItem(targetId, "PENDING", 0, null, List.of()));
        }
      } else {
        items = new ArrayList<>(progress.items());
      }
      String lastRecordId = null;
      long lastVersion = 0;
      var allChanges = new ArrayList<FormWritebackMapping.Change>();
      for (int i = 0; i < items.size(); i++) {
        var item = items.get(i);
        if ("DONE".equals(item.status())) {
          lastRecordId = item.targetRecordId();
          allChanges.addAll(item.changes());
          continue;
        }
        if ("PENDING".equals(item.status())) {
          var inputs = grouped.get(item.targetRecordId());
          var currentTarget = records.get(targetForm, item.targetRecordId());
          var mutation =
              FormWritebackMapping.prepareRelated(targetForm, inputs, currentTarget, targetPolicy);
          mutation =
              applyPostWriteTransitions(
                  targetForm, spec, currentTarget, mutation, work.signal(), targetPolicy);
          if (mutation.changes().isEmpty()) {
            items.set(i, new BatchItem(item.targetRecordId(), "DONE", item.attempt(), null, List.of()));
            if (!executions.updatePin(work, codec.write(new BatchProgress(List.copyOf(items))))) {
              return;
            }
            lastRecordId = currentTarget.id();
            lastVersion = currentTarget.version();
            continue;
          }
          var resolved =
              referenceMappings == null
                  ? new FormAutomatedReferenceMappingResolver.ResolvedWrite(mutation.values(), null)
                  : referenceMappings.resolveForUpdate(targetForm, currentTarget, mutation.values());
          int nextAttempt = item.attempt() + 1;
          String key =
              nextAttempt <= 1
                  ? "approval:" + work.id() + ":t" + i
                  : "approval:" + work.id() + ":t" + i + ":a" + nextAttempt;
          var cmd =
              new UpdateApplicationFormRecordCommand(
                  new ApplicationFormRuntimeIdentity(
                      targetForm.formId(), targetForm.formVersion()),
                  currentTarget.version(),
                  key,
                  currentTarget.state(),
                  resolved.values(),
                  resolved.referenceMappings());
          final String targetId = item.targetRecordId();
          var taggedChanges =
              mutation.changes().stream()
                  .map(
                      c ->
                          new FormWritebackMapping.Change(
                              c.target(), targetId, c.before(), c.after()))
                  .toList();
          item = new BatchItem(item.targetRecordId(), "PINNED", nextAttempt, cmd, taggedChanges);
          items.set(i, item);
          if (!executions.updatePin(work, codec.write(new BatchProgress(List.copyOf(items))))) {
            return;
          }
        }
        try {
          var result =
              records.updateInternal(targetForm, item.targetRecordId(), item.command()).currentRecord();
          items.set(
              i, new BatchItem(item.targetRecordId(), "DONE", item.attempt(), null, item.changes()));
          executions.updatePin(work, codec.write(new BatchProgress(List.copyOf(items))));
          lastRecordId = result.id();
          lastVersion = result.version();
          allChanges.addAll(item.changes());
        } catch (ApplicationFormException failure) {
          if (failure.errorCode() == ApplicationFormErrorCode.RECORD_CONFLICT) {
            items.set(
                i, new BatchItem(item.targetRecordId(), "PENDING", item.attempt(), null, List.of()));
            executions.updatePin(work, codec.write(new BatchProgress(List.copyOf(items))));
          }
          throw failure;
        }
      }
      executions.written(
          work,
          lastRecordId != null ? lastRecordId : items.getLast().targetRecordId(),
          new FormExecutionPlanJournal.WritebackReceipt(lastVersion, List.copyOf(allChanges)));
    }
  }

  private FormWritebackMapping.Mutation applyPostWriteTransitions(
      PublishedApplicationForm targetForm,
      Writeback spec,
      ApplicationFormRecordView currentTarget,
      FormWritebackMapping.Mutation base,
      FormExecutionPlanJournal.Signal signal,
      Map<String, String> targetPolicy) {
    if (spec.transitions().isEmpty()) {
      return base;
    }
    var resolvedBase =
        referenceMappings == null
            ? new FormAutomatedReferenceMappingResolver.ResolvedWrite(base.values(), null)
            : referenceMappings.resolveForUpdate(targetForm, currentTarget, base.values());
    Map<String, Object> prospective =
        records.previewTargetValues(
            targetForm, currentTarget, resolvedBase.values(), resolvedBase.referenceMappings());
    return FormWritebackMapping.applyTransitions(
        targetForm, spec, currentTarget, base, prospective, signal, targetPolicy);
  }

  private PublishedApplicationForm resolveRelatedTarget(
      PublishedApplicationForm sourceForm,
      RelatedTarget related,
      Map<String, String> sourcePolicy) {
    String relationDetailId = related.relationSourceDetailId();
    var relation =
        sourceForm.document().relations().stream()
            .filter(
                candidate ->
                    !candidate.retired()
                        && candidate.relationId().equals(related.relationId())
                        && candidate.sourceField() != null
                        && Objects.equals(relationDetailId, candidate.sourceField().detailId())
                        && related.sourceFieldId().equals(candidate.sourceField().fieldId()))
            .findFirst()
            .orElseThrow(
                () ->
                    FormApprovalMapping.invalid(
                        "The configured related writeback relation is unavailable"));
    var sourceField =
        FormApprovalMapping.referenceField(
            sourceForm, relationDetailId, related.sourceFieldId());
    String sourceModelId =
        relationDetailId == null
            ? sourceForm.physicalModelId()
            : FormDetailRecordCoordinator.reference(sourceForm, relationDetailId)
                .physicalModelId();
    if (!FormExecutionFields.readable(
        RecordPermissionModel.access(
            sourcePolicy, sourceModelId, sourceField.fieldId(), sourceField.storageCode()))) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "The related writeback reference field is outside the current authorization");
    }
    var resolved = relations.resolve(sourceForm, relation.relationId()).target();
    if (!related.targetApplicationId().equals(resolved.applicationId())
        || !related.targetPageId().equals(resolved.pageId())
        || !related.targetFormId().equals(resolved.formId())) {
      throw FormApprovalMapping.invalid("The related writeback target page binding changed");
    }
    return forms.resolveVersion(
        related.targetApplicationId(),
        related.targetPageId(),
        related.targetFormId(),
        related.targetFormVersion());
  }

  static String extractLinkedRecordId(
      PublishedApplicationForm sourceForm,
      RelatedTarget related,
      Map<String, Object> sourceValues) {
    if (!sourceValues.containsKey(related.sourceFieldId())) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "The related writeback reference field is unavailable");
    }
    var raw = sourceValues.get(related.sourceFieldId());
    if (raw == null) {
      return null;
    }
    var id = raw.toString().trim();
    return id.isEmpty() ? null : id;
  }

  record Prepared(
      String targetRecordId,
      UpdateApplicationFormRecordCommand command,
      List<FormWritebackMapping.Change> changes) {
    Prepared(
        UpdateApplicationFormRecordCommand command, List<FormWritebackMapping.Change> changes) {
      this(null, command, changes);
    }
  }

  record BatchItem(
      String targetRecordId,
      String status,
      int attempt,
      UpdateApplicationFormRecordCommand command,
      List<FormWritebackMapping.Change> changes) {}

  record BatchProgress(List<BatchItem> items) {}
}
