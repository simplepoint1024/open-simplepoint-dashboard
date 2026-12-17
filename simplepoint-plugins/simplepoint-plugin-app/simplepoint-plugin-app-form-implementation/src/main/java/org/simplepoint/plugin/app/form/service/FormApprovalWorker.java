package org.simplepoint.plugin.app.form.service;

import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.simplepoint.calculation.WorkCalendarLookup;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Advances each durable operation outside APP's database transaction. */
@Service
@ConditionalOnProperty(prefix = "simplepoint.events", name = "enabled", havingValue = "true")
public class FormApprovalWorker {
  private static final org.slf4j.Logger LOG =
      org.slf4j.LoggerFactory.getLogger(FormApprovalWorker.class);
  private final FormApprovalExecutionJournal executions;
  private final FormSubmissionJournal submissions;
  private final AuthorizationContextService authorization;
  private final PublishedApplicationFormResolver forms;
  private final DnaInvocationContextFactory contexts;
  private final FormSubmissionHistory history;
  private final ApplicationFormRecordServiceImpl records;
  private final FormSubmissionCodec codec;
  private final FormExternalResultService external;
  private final FormWritebackExecutor writebacks;
  private final @Nullable FormNotificationExecutor notifications;
  private final @Nullable FormPermissionChangeExecutor permissionChanges;
  private final @Nullable FormScheduleExecutor schedules;
  private final @Nullable FormAutomatedReferenceMappingResolver referenceMappings;
  private final @Nullable FormAttendanceActionExecutor attendanceActions;
  private final @Nullable FormContactsSyncExecutor contactsSyncs;

  /** Creates the approval worker with journal, form, record, external, and writeback services. */
  public FormApprovalWorker(
      FormApprovalExecutionJournal executions,
      FormSubmissionJournal submissions,
      AuthorizationContextService authorization,
      PublishedApplicationFormResolver forms,
      DnaInvocationContextFactory contexts,
      FormSubmissionHistory history,
      ApplicationFormRecordServiceImpl records,
      FormSubmissionCodec codec,
      FormExternalResultService external,
      FormWritebackExecutor writebacks) {
    this(
        executions,
        submissions,
        authorization,
        forms,
        contexts,
        history,
        records,
        codec,
        external,
        writebacks,
        null);
  }

  /** Creates the approval worker with all step executors including in-app notifications. */
  public FormApprovalWorker(
      FormApprovalExecutionJournal executions,
      FormSubmissionJournal submissions,
      AuthorizationContextService authorization,
      PublishedApplicationFormResolver forms,
      DnaInvocationContextFactory contexts,
      FormSubmissionHistory history,
      ApplicationFormRecordServiceImpl records,
      FormSubmissionCodec codec,
      FormExternalResultService external,
      FormWritebackExecutor writebacks,
      @Nullable FormNotificationExecutor notifications) {
    this(
        executions,
        submissions,
        authorization,
        forms,
        contexts,
        history,
        records,
        codec,
        external,
        writebacks,
        notifications,
        null,
        null,
        null);
  }

  /** Creates the approval worker with notification, permission, and schedule step executors. */
  public FormApprovalWorker(
      FormApprovalExecutionJournal executions,
      FormSubmissionJournal submissions,
      AuthorizationContextService authorization,
      PublishedApplicationFormResolver forms,
      DnaInvocationContextFactory contexts,
      FormSubmissionHistory history,
      ApplicationFormRecordServiceImpl records,
      FormSubmissionCodec codec,
      FormExternalResultService external,
      FormWritebackExecutor writebacks,
      @Nullable FormNotificationExecutor notifications,
      @Nullable FormPermissionChangeExecutor permissionChanges,
      @Nullable FormScheduleExecutor schedules) {
    this(
        executions,
        submissions,
        authorization,
        forms,
        contexts,
        history,
        records,
        codec,
        external,
        writebacks,
        notifications,
        permissionChanges,
        schedules,
        null);
  }

  /** Creates the approval worker with all executors and automated reference mapping support. */
  public FormApprovalWorker(
      FormApprovalExecutionJournal executions,
      FormSubmissionJournal submissions,
      AuthorizationContextService authorization,
      PublishedApplicationFormResolver forms,
      DnaInvocationContextFactory contexts,
      FormSubmissionHistory history,
      ApplicationFormRecordServiceImpl records,
      FormSubmissionCodec codec,
      FormExternalResultService external,
      FormWritebackExecutor writebacks,
      @Nullable FormNotificationExecutor notifications,
      @Nullable FormPermissionChangeExecutor permissionChanges,
      @Nullable FormScheduleExecutor schedules,
      @Nullable FormAutomatedReferenceMappingResolver referenceMappings) {
    this(
        executions,
        submissions,
        authorization,
        forms,
        contexts,
        history,
        records,
        codec,
        external,
        writebacks,
        notifications,
        permissionChanges,
        schedules,
        referenceMappings,
        null,
        null);
  }

  /** Creates the approval worker with all step executors including attendance and contacts sync. */
  @Autowired
  public FormApprovalWorker(
      FormApprovalExecutionJournal executions,
      FormSubmissionJournal submissions,
      AuthorizationContextService authorization,
      PublishedApplicationFormResolver forms,
      DnaInvocationContextFactory contexts,
      FormSubmissionHistory history,
      ApplicationFormRecordServiceImpl records,
      FormSubmissionCodec codec,
      FormExternalResultService external,
      FormWritebackExecutor writebacks,
      @Nullable FormNotificationExecutor notifications,
      @Autowired(required = false) @Nullable FormPermissionChangeExecutor permissionChanges,
      @Autowired(required = false) @Nullable FormScheduleExecutor schedules,
      @Autowired(required = false) @Nullable FormAutomatedReferenceMappingResolver referenceMappings,
      @Autowired(required = false) @Nullable FormAttendanceActionExecutor attendanceActions,
      @Autowired(required = false) @Nullable FormContactsSyncExecutor contactsSyncs) {
    this.executions = executions;
    this.submissions = submissions;
    this.authorization = authorization;
    this.forms = forms;
    this.contexts = contexts;
    this.history = history;
    this.records = records;
    this.codec = codec;
    this.external = external;
    this.writebacks = writebacks;
    this.notifications = notifications;
    this.permissionChanges = permissionChanges;
    this.schedules = schedules;
    this.referenceMappings = referenceMappings;
    this.attendanceActions = attendanceActions;
    this.contactsSyncs = contactsSyncs;
  }

  /** Expires overdue external waits and dispatches all currently due approval executions. */
  @Scheduled(
      scheduler = "formApprovalScheduler",
      fixedDelayString = "${simplepoint.app.form.approval.delay:2s}")
  public void dispatch() {
    executions.expireOutstandingResults();
    for (String id : executions.due()) {
      var work = executions.claim(id);
      if (work == null) {
        continue;
      }
      try {
        execute(work);
      } catch (RuntimeException failure) {
        var code =
            failure instanceof ApplicationFormException domain
                ? domain.errorCode()
                : ApplicationFormErrorCode.RUNTIME_UNAVAILABLE;
        LOG.warn(
            "Form approval operation deferred: id={}, kind={}, code={}", id, work.kind(), code);
        boolean terminalRejection =
            switch (code) {
              case RECORD_INVALID, RECORD_OPERATION_REJECTED, RECORD_REFERENCE_CONFLICT -> true;
              default -> false;
            };
        if (terminalRejection && hasStepFailedHandler(work)) {
          executions.rejected(work, code.name());
          continue;
        }
        boolean hold =
            switch (code) {
              case RECORD_INVALID,
                  RESOURCE_ACCESS_DENIED,
                  RECORD_NOT_FOUND,
                  PAGE_NOT_PUBLISHED,
                  RECORD_OPERATION_REJECTED,
                  RECORD_REFERENCE_CONFLICT ->
                  true;
              case RECORD_CONFLICT -> !isRelatedWriteback(work);
              default -> false;
            };
        executions.failed(work, code.name(), hold);
      }
    }
  }

  private boolean hasStepFailedHandler(FormApprovalExecutionJournal.Work work) {
    if (work.planStep() == null) {
      return false;
    }
    try {
      var snapshot = submissions.snapshot(work.submission(), work.tenant());
      var plan = snapshot.accepted().executionPlan();
      return plan != null
          && plan.steps().stream()
              .anyMatch(
                  step ->
                      step.trigger().kind()
                              == org.simplepoint.plugin.app.form.api.model.FormExecutionPlan
                                  .TriggerKind.STEP_FAILED
                          && work.planStep().equals(step.trigger().reference()));
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  private boolean isRelatedWriteback(FormApprovalExecutionJournal.Work work) {
    if (work.planStep() == null) {
      return false;
    }
    try {
      var snapshot = submissions.snapshot(work.submission(), work.tenant());
      var step =
          FormExecutionPlanJournal.requireStep(
              snapshot.accepted().executionPlan(), work.planStep());
      return step.writeback() != null && step.writeback().relatedTarget() != null;
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  private void execute(FormApprovalExecutionJournal.Work work) {
    if (work.planStep() == null) {
      execute(work, approved(work.tenant(), work.submission()));
      return;
    }
    var snapshot = submissions.snapshot(work.submission(), work.tenant());
    if (!work.signal().instance().equals(snapshot.view().processInstanceId())) {
      throw unavailable();
    }
    var step =
        FormExecutionPlanJournal.requireStep(snapshot.accepted().executionPlan(), work.planStep());
    if (step.writeback() != null) {
      writebacks.execute(work, snapshot, step.writeback());
      return;
    }
    if (step.notification() != null) {
      if (notifications == null) {
        throw unavailable();
      }
      notifications.execute(work, snapshot, step.notification());
      return;
    }
    if (step.permissionChange() != null) {
      if (permissionChanges == null) {
        throw unavailable();
      }
      permissionChanges.execute(work, snapshot, step.permissionChange());
      return;
    }
    if (step.schedule() != null) {
      if (schedules == null) {
        throw unavailable();
      }
      schedules.execute(work, snapshot, step.schedule());
      return;
    }
    if (step.attendance() != null) {
      if (attendanceActions == null) {
        throw unavailable();
      }
      attendanceActions.execute(work, snapshot, step.attendance());
      return;
    }
    if (step.contacts() != null) {
      if (contactsSyncs == null) {
        throw unavailable();
      }
      contactsSyncs.execute(work, snapshot, step.contacts());
      return;
    }
    submissions.requireCurrentAttempt(snapshot);
    execute(
        work,
        new FormSubmissionJournal.Snapshot(
            snapshot.view(), snapshot.accepted().forStep(step.action()), snapshot.record()));
  }

  private void execute(
      FormApprovalExecutionJournal.Work work, FormSubmissionJournal.Snapshot snapshot) {
    if (FormApprovalExecutionJournal.EXTERNAL.equals(work.kind())) {
      external.request(work, snapshot);
      return;
    }
    var plan = snapshot.accepted().approvalPlan();
    if (plan == null) {
      throw unavailable();
    }
    var source = snapshot.accepted().form();
    var current = FormSubmissionAuthorization.current(authorization, snapshot.accepted());
    try (var ignored = new FormSubmissionAuthorization(current, source.resourceCode())) {
      forms.requireRead(source);
      forms.resolveVersion(
          source.applicationId(), source.pageId(), source.formId(), source.formVersion());
      var record = history.read(snapshot);
      var policy = contexts.forForm(source).fieldPermissions();
      if (!FormExecutionRules.matches(
          snapshot.accepted().executionCondition(), source, record, policy)) {
        executions.skipped(work);
        return;
      }
      var target =
          forms.resolveVersion(
              plan.targetApplicationId(),
              plan.targetPageId(),
              plan.targetFormId(),
              plan.targetFormVersion());
      if (!plan.tenantId().equals(target.tenantId())
          || !plan.targetFormId().equals(target.formId())
          || plan.targetFormVersion() != target.formVersion()) {
        throw FormApprovalMapping.invalid("The approved target form binding changed");
      }
      var decidedAt =
          work.signal() != null && work.signal().decidedAt() != null
              ? work.signal().decidedAt()
              : snapshot.view().updatedAt();
      var decision =
          work.signal() != null && work.signal().decision() != null
              ? work.signal().decision()
              : TriggerKind.APPROVED;
      var calendars = contexts.workCalendars(source.tenantId());
      if (plan.detail() != null && plan.detail().fanOut()) {
        executeFanOutReceipt(
            work, plan, source, target, record, policy, decidedAt, decision, calendars, current);
        return;
      }
      var input =
          FormApprovalMapping.create(
              plan, source, target, record, policy, decidedAt, decision, calendars);
      String createdId;
      try (var targetAuth = new FormSubmissionAuthorization(current, target.resourceCode())) {
        var command =
            work.commandJson() != null
                ? codec.read(work.commandJson(), CreateApplicationFormRecordCommand.class)
                : buildCreateCommand(work, plan, target, input, "approval:" + work.id());
        if (work.commandJson() == null && !executions.pin(work, codec.write(command))) {
          return;
        }
        createdId = records.captureCreate(target, command).id();
      }
      executions.created(work, createdId);
    }
  }

  private void executeFanOutReceipt(
      FormApprovalExecutionJournal.Work work,
      FormExecutionRules.ReceiptPlan plan,
      PublishedApplicationFormResolver.PublishedApplicationForm source,
      PublishedApplicationFormResolver.PublishedApplicationForm target,
      org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView record,
      java.util.Map<String, String> policy,
      @Nullable Instant decidedAt,
      TriggerKind decision,
      @Nullable WorkCalendarLookup calendars,
      org.simplepoint.core.AuthorizationContext current) {
    try (var targetAuth = new FormSubmissionAuthorization(current, target.resourceCode())) {
      FanOutProgress progress =
          work.commandJson() != null
              ? codec.read(work.commandJson(), FanOutProgress.class)
              : null;
      java.util.List<FanOutItem> items;
      if (progress == null) {
        var entries =
            FormApprovalMapping.createFanOut(
                plan, source, target, record, policy, decidedAt, decision, calendars);
        items = new java.util.ArrayList<>(entries.size());
        for (var entry : entries) {
          String rowKey = "approval:" + work.id() + ":row:" + entry.rowId();
          var cmd = buildCreateCommand(work, plan, target, entry.values(), rowKey);
          items.add(new FanOutItem(entry.rowId(), cmd, null));
        }
        if (!executions.pin(work, codec.write(new FanOutProgress(items)))) {
          return;
        }
      } else {
        items = new java.util.ArrayList<>(progress.items());
      }
      String lastCreatedId = null;
      for (int i = 0; i < items.size(); i++) {
        FanOutItem item = items.get(i);
        if (item.createdId() != null) {
          lastCreatedId = item.createdId();
          continue;
        }
        String createdId = records.captureCreate(target, item.command()).id();
        lastCreatedId = createdId;
        items.set(i, new FanOutItem(item.rowId(), item.command(), createdId));
        if (!executions.updatePin(work, codec.write(new FanOutProgress(items)))) {
          return;
        }
      }
      executions.created(work, lastCreatedId);
    }
  }

  record FanOutItem(
      String rowId, CreateApplicationFormRecordCommand command, String createdId) {}

  record FanOutProgress(java.util.List<FanOutItem> items) {}

  private CreateApplicationFormRecordCommand buildCreateCommand(
      FormApprovalExecutionJournal.Work work,
      FormExecutionRules.ReceiptPlan plan,
      PublishedApplicationFormResolver.PublishedApplicationForm target,
      java.util.Map<String, Object> input,
      String idempotencyKey) {
    var resolved =
        referenceMappings == null
            ? new FormAutomatedReferenceMappingResolver.ResolvedWrite(input, null)
            : referenceMappings.resolveForCreate(target, input);
    return new CreateApplicationFormRecordCommand(
        new ApplicationFormRuntimeIdentity(target.formId(), target.formVersion()),
        idempotencyKey,
        plan.effectiveTargetState(),
        resolved.values(),
        resolved.referenceMappings());
  }

  private FormSubmissionJournal.Snapshot approved(String tenant, String submission) {
    var snapshot = submissions.snapshot(submission, tenant);
    if (!"COMPLETED".equals(snapshot.view().processStatus())) {
      throw unavailable();
    }
    return snapshot;
  }

  private static ApplicationFormException unavailable() {
    return new ApplicationFormException(
        ApplicationFormErrorCode.RECORD_NOT_FOUND, "The approval execution target is unavailable");
  }
}
