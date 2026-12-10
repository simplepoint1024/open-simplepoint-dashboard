package org.simplepoint.plugin.app.form.service;

import java.util.List;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Writeback;
import org.simplepoint.plugin.app.form.api.model.UpdateApplicationFormRecordCommand;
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
      DnaInvocationContextFactory contexts,
      ApplicationFormRecordServiceImpl records,
      AuthorizationContextService authorization,
      FormSubmissionCodec codec) {
    this.submissions = submissions;
    this.executions = executions;
    this.plans = plans;
    this.history = history;
    this.forms = forms;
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
        var changes = FormWritebackMapping.changes(form, spec, approved, work.signal(), policy);
        var current = records.get(form, approved.id());
        submissions.requireCurrentAttempt(snapshot);
        var preceding = plans.priorWrites(work);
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

  record Prepared(
      UpdateApplicationFormRecordCommand command, List<FormWritebackMapping.Change> changes) {}
}
