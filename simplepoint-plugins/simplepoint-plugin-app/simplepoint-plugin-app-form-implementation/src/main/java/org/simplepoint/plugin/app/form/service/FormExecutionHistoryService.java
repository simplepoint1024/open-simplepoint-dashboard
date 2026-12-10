package org.simplepoint.plugin.app.form.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.app.form.api.model.FormExecutionHistory;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Target;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Field;
import org.springframework.stereotype.Service;

/** Applies current page, record and field authority before exposing execution evidence. */
@Service
public class FormExecutionHistoryService {
  private final PublishedApplicationFormResolver forms;
  private final FormRecordAccessCheck access;
  private final FormRequestContext actors;
  private final FormSubmissionJournal submissions;
  private final FormExecutionHistoryQuery queries;
  private final FormApprovalExecutionJournal executions;
  private final DnaInvocationContextFactory contexts;

  /** Creates the form execution history service. */
  public FormExecutionHistoryService(
      PublishedApplicationFormResolver forms,
      FormRecordAccessCheck access,
      FormRequestContext actors,
      FormSubmissionJournal submissions,
      FormExecutionHistoryQuery queries,
      FormApprovalExecutionJournal executions,
      DnaInvocationContextFactory contexts) {
    this.forms = forms;
    this.access = access;
    this.actors = actors;
    this.submissions = submissions;
    this.queries = queries;
    this.executions = executions;
    this.contexts = contexts;
  }

  /** Returns a page of execution history entries for an authorized submission. */
  public FormExecutionHistory.Page page(
      String app, String page, String record, String submission, int number, int size) {
    if (number < 0
        || size < 1
        || size > TablePagination.MAX_PAGE_SIZE
        || (long) number * size > Integer.MAX_VALUE) {
      throw FormApprovalMapping.invalid("Invalid execution history page");
    }
    var scope = scope(app, page, record, submission);
    var snapshot = scope.snapshot();
    if (snapshot.accepted().executionPlan() == null) {
      return new FormExecutionHistory.Page(List.of(), 0, number, size);
    }
    boolean retry =
        snapshot.accepted().dataAuthority().actorId().equals(scope.actor())
            && forms.capabilities(scope.form()).canStartProcess();
    return queries.page(snapshot, number, size, retry);
  }

  /** Returns authorized field changes recorded for a specific execution operation. */
  public List<FormExecutionHistory.Change> changes(
      String app, String page, String record, String submission, String operation) {
    var scope = scope(app, page, record, submission);
    var targetForm = resolveChangeForm(scope, operation);
    if (targetForm == null) {
      return List.of();
    }
    return queries.changes(
        scope.form().tenantId(), scope.snapshot().view().id(), operation, fields(targetForm));
  }

  private PublishedApplicationFormResolver.PublishedApplicationForm resolveChangeForm(
      Scope scope, String operation) {
    var stepKey = queries.stepKey(scope.form().tenantId(), scope.snapshot().view().id(), operation);
    if (stepKey == null || scope.snapshot().accepted().executionPlan() == null) {
      return scope.form();
    }
    var step = FormExecutionPlanJournal.requireStep(scope.snapshot().accepted().executionPlan(), stepKey);
    if (step.writeback() == null || step.writeback().relatedTarget() == null) {
      return scope.form();
    }
    var related = step.writeback().relatedTarget();
    try {
      return forms.resolveVersion(
          related.targetApplicationId(),
          related.targetPageId(),
          related.targetFormId(),
          related.targetFormVersion());
    } catch (RuntimeException denied) {
      return null;
    }
  }

  private Scope scope(String app, String page, String record, String submission) {
    var form = forms.resolve(app, page);
    var actor = actors.requireActor();
    if (record == null) {
      submissions.getOwned(submission, actor.tenantId(), actor.actorId());
    }
    var snapshot = submissions.snapshot(submission, actor.tenantId());
    if (!app.equals(snapshot.view().applicationId())
        || !page.equals(snapshot.view().pageId())
        || record != null && !record.equals(snapshot.record().id())) {
      throw FormApprovalMapping.invalid("Submission is outside the requested page or record");
    }
    access.requireReadable(form, snapshot.record().id());
    return new Scope(form, snapshot, actor.actorId());
  }

  /** Retries a failed execution step for an owned submission. */
  public void retry(String app, String page, String submission, String operation) {
    var form = forms.resolve(app, page);
    forms.requireAction(form, "process.start");
    var actor = actors.requireActor();
    var current = submissions.getOwned(submission, actor.tenantId(), actor.actorId());
    if (!app.equals(current.applicationId())
        || !page.equals(current.pageId())
        || current.recordId() == null) {
      throw FormApprovalMapping.invalid("Execution step is outside the requested page");
    }
    access.requireReadable(form, current.recordId());
    executions.retryStep(actor.tenantId(), submission, operation);
  }

  private Map<Target, Field> fields(
      PublishedApplicationFormResolver.PublishedApplicationForm form) {
    var policy = contexts.forForm(form).fieldPermissions();
    var catalog = FormWritebackMapping.catalog(form, policy, false);
    Map<Target, Field> fields = new HashMap<>();
    catalog
        .fields()
        .forEach(field -> fields.put(new Target(null, field.field().id()), field.field()));
    catalog
        .details()
        .forEach(
            detail ->
                detail
                    .fields()
                    .forEach(
                        field ->
                            fields.put(
                                new Target(detail.id(), field.field().id()), field.field())));
    return fields;
  }

  private record Scope(
      PublishedApplicationFormResolver.PublishedApplicationForm form,
      FormSubmissionJournal.Snapshot snapshot,
      String actor) {}
}
