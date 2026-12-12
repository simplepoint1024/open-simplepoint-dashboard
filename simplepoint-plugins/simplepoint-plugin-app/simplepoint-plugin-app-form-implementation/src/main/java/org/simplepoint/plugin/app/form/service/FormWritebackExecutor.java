package org.simplepoint.plugin.app.form.service;

import java.util.List;
import java.util.Map;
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
        if (mutation.changes().isEmpty()) {
          executions.written(
              work,
              current.id(),
              new FormExecutionPlanJournal.WritebackReceipt(current.version(), List.of()));
          return;
        }
        prepared =
            new Prepared(
                snapshot.record().id(),
                new UpdateApplicationFormRecordCommand(
                    new ApplicationFormRuntimeIdentity(form.formId(), form.formVersion()),
                    current.version(),
                    "approval:" + work.id(),
                    current.state(),
                    mutation.values()),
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
        submissions.requireCurrentAttempt(snapshot);
        var currentTarget = records.get(targetForm, targetRecordId);
        var mutation =
            FormWritebackMapping.prepareRelated(targetForm, inputs, currentTarget, targetPolicy);
        if (mutation.changes().isEmpty()) {
          executions.written(
              work,
              currentTarget.id(),
              new FormExecutionPlanJournal.WritebackReceipt(currentTarget.version(), List.of()));
          return;
        }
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
                    mutation.values()),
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

  private PublishedApplicationForm resolveRelatedTarget(
      PublishedApplicationForm sourceForm,
      RelatedTarget related,
      Map<String, String> sourcePolicy) {
    var relation =
        sourceForm.document().relations().stream()
            .filter(
                candidate ->
                    !candidate.retired()
                        && candidate.relationId().equals(related.relationId())
                        && candidate.sourceField() != null
                        && candidate.sourceField().detailId() == null
                        && related.sourceFieldId().equals(candidate.sourceField().fieldId()))
            .findFirst()
            .orElseThrow(
                () ->
                    FormApprovalMapping.invalid(
                        "The configured related writeback relation is unavailable"));
    var sourceField =
        FormApprovalMapping.referenceField(sourceForm, related.sourceFieldId());
    if (!FormExecutionFields.readable(
        RecordPermissionModel.access(
            sourcePolicy,
            sourceForm.physicalModelId(),
            sourceField.fieldId(),
            sourceField.storageCode()))) {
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
}
