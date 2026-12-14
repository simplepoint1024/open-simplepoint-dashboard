package org.simplepoint.plugin.app.form.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.security.ServiceClientIdentity;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Step;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Writeback;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormScheduleCallbackCommand;
import org.simplepoint.plugin.app.form.api.model.FormScheduleCallbackResult;
import org.simplepoint.plugin.app.form.api.model.UpdateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.service.AppFormScheduleCallbackPort;
import org.simplepoint.plugin.app.form.configuration.ApplicationFormScheduleCallbackProperties;
import org.simplepoint.plugin.app.form.service.FormExecutionPlanJournal.Receipt;
import org.simplepoint.plugin.app.form.service.FormExecutionPlanJournal.Signal;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.remoting.RemoteProvider;
import org.simplepoint.security.context.AuthorizationContextService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * Trusted RPC callback handler invoked by the independent unified scheduler module when a
 * form-managed timer fires.
 *
 * <p>Revalidates caller identity and tenant actor authority, resolves matching {@code
 * SCHEDULE_TRIGGERED} steps from the frozen submission snapshot or latest published form rules, and
 * executes downstream permission changes, writebacks, notifications, or chained schedules.
 */
@Service
@RemoteProvider
public class AppFormScheduleCallbackPortImpl implements AppFormScheduleCallbackPort {

  private static final Logger LOG = LoggerFactory.getLogger(AppFormScheduleCallbackPortImpl.class);
  private static final Pattern TRUSTED_SCHEDULER_CALLER =
      Pattern.compile(
          "^(?:scheduler|simplepoint-service-scheduler|simplepoint-module-scheduler(?:-deployment-[0-9a-f]{32})?)$");
  private static final Set<ApplicationFormErrorCode> TERMINAL_CANCEL_CODES =
      Set.of(
          ApplicationFormErrorCode.RECORD_NOT_FOUND,
          ApplicationFormErrorCode.PAGE_NOT_FOUND,
          ApplicationFormErrorCode.PAGE_NOT_PUBLISHED,
          ApplicationFormErrorCode.FORM_NOT_FOUND,
          ApplicationFormErrorCode.FORM_ARCHIVED,
          ApplicationFormErrorCode.APPLICATION_NOT_FOUND);

  private final AuthorizationContextService authorization;
  private final PublishedApplicationFormResolver forms;
  private final DnaInvocationContextFactory contexts;
  private final FormSubmissionJournal submissions;
  private final FormExecutionRuleStore rules;
  private final FormNotificationExecutor notifications;
  private final @Nullable FormPermissionChangeExecutor permissionChanges;
  private final @Nullable FormScheduleExecutor schedules;
  private final @Nullable FormAttendanceActionExecutor attendanceActions;
  private final @Nullable FormContactsSyncExecutor contactsSyncs;
  private final FormSubmissionCodec codec;
  private final Clock clock;
  private final ObjectProvider<ApplicationFormRecordServiceImpl> recordsProvider;
  private final ApplicationFormScheduleCallbackProperties callbackProperties;

  /** Creates the APP form schedule callback RPC provider with default caller rules. */
  public AppFormScheduleCallbackPortImpl(
      final AuthorizationContextService authorization,
      final PublishedApplicationFormResolver forms,
      final DnaInvocationContextFactory contexts,
      final FormSubmissionJournal submissions,
      final FormExecutionRuleStore rules,
      final FormNotificationExecutor notifications,
      final @Nullable FormPermissionChangeExecutor permissionChanges,
      final @Nullable FormScheduleExecutor schedules,
      final FormSubmissionCodec codec,
      final Clock clock,
      final ObjectProvider<ApplicationFormRecordServiceImpl> recordsProvider) {
    this(
        authorization,
        forms,
        contexts,
        submissions,
        rules,
        notifications,
        permissionChanges,
        schedules,
        codec,
        clock,
        recordsProvider,
        null);
  }

  /** Creates the APP form schedule callback RPC provider with optional caller allowlist settings. */
  public AppFormScheduleCallbackPortImpl(
      final AuthorizationContextService authorization,
      final PublishedApplicationFormResolver forms,
      final DnaInvocationContextFactory contexts,
      final FormSubmissionJournal submissions,
      final FormExecutionRuleStore rules,
      final FormNotificationExecutor notifications,
      final @Nullable FormPermissionChangeExecutor permissionChanges,
      final @Nullable FormScheduleExecutor schedules,
      final FormSubmissionCodec codec,
      final Clock clock,
      final ObjectProvider<ApplicationFormRecordServiceImpl> recordsProvider,
      final @Nullable ApplicationFormScheduleCallbackProperties callbackProperties) {
    this(
        authorization,
        forms,
        contexts,
        submissions,
        rules,
        notifications,
        permissionChanges,
        schedules,
        null,
        null,
        codec,
        clock,
        recordsProvider,
        callbackProperties);
  }

  /** Creates the APP form schedule callback RPC provider with full HR automation executors. */
  @Autowired
  public AppFormScheduleCallbackPortImpl(
      final AuthorizationContextService authorization,
      final PublishedApplicationFormResolver forms,
      final DnaInvocationContextFactory contexts,
      final FormSubmissionJournal submissions,
      final FormExecutionRuleStore rules,
      final FormNotificationExecutor notifications,
      @Autowired(required = false) @Nullable final FormPermissionChangeExecutor permissionChanges,
      @Autowired(required = false) @Nullable final FormScheduleExecutor schedules,
      @Autowired(required = false) @Nullable final FormAttendanceActionExecutor attendanceActions,
      @Autowired(required = false) @Nullable final FormContactsSyncExecutor contactsSyncs,
      final FormSubmissionCodec codec,
      final Clock clock,
      final ObjectProvider<ApplicationFormRecordServiceImpl> recordsProvider,
      @Autowired(required = false) @Nullable
          final ApplicationFormScheduleCallbackProperties callbackProperties) {
    this.authorization = authorization;
    this.forms = forms;
    this.contexts = contexts;
    this.submissions = submissions;
    this.rules = rules;
    this.notifications = notifications;
    this.permissionChanges = permissionChanges;
    this.schedules = schedules;
    this.attendanceActions = attendanceActions;
    this.contactsSyncs = contactsSyncs;
    this.codec = codec;
    this.clock = clock;
    this.recordsProvider = recordsProvider;
    this.callbackProperties =
        callbackProperties == null
            ? new ApplicationFormScheduleCallbackProperties()
            : callbackProperties;
  }

  @Override
  public FormScheduleCallbackResult onScheduleTriggered(final FormScheduleCallbackCommand command) {
    requireTrustedSchedulerCaller();
    if (command == null
        || command.tenantId() == null
        || command.tenantId().isBlank()
        || command.applicationId() == null
        || command.pageId() == null
        || command.triggerKey() == null
        || command.triggerKey().isBlank()) {
      return new FormScheduleCallbackResult(false, "定时回调缺少必需的租户或表单定位信息", null);
    }
    if (command.actorId() == null || command.actorId().isBlank()) {
      return new FormScheduleCallbackResult(false, "定时回调缺少授权执行人身份", null);
    }

    var current =
        FormSubmissionAuthorization.current(
            authorization, command.tenantId(), command.actorId(), null);
    try (var ignored = new FormSubmissionAuthorization(current, null)) {
      PublishedApplicationForm form;
      try {
        form = resolveForm(command);
      } catch (ApplicationFormException failure) {
        if (TERMINAL_CANCEL_CODES.contains(failure.errorCode())) {
          return new FormScheduleCallbackResult(
              false,
              "关联表单页面已下线或不存在，定时任务已自动终止 (" + failure.errorCode().name() + ")",
              null,
              true);
        }
        throw failure;
      }
      forms.requireRead(form);
      var recordService = recordsProvider.getIfAvailable();
      if (recordService == null) {
        return new FormScheduleCallbackResult(false, "表单记录服务不可用", null);
      }
      if (command.recordId() == null || command.recordId().isBlank()) {
        return new FormScheduleCallbackResult(false, "定时回调缺少目标记录 ID", null, true);
      }
      ApplicationFormRecordView record;
      try {
        record = recordService.get(form, command.recordId());
      } catch (ApplicationFormException failure) {
        if (TERMINAL_CANCEL_CODES.contains(failure.errorCode())) {
          return new FormScheduleCallbackResult(
              false,
              "目标表单记录已被删除，定时任务已自动终止 (" + failure.errorCode().name() + ")",
              null,
              true);
        }
        throw failure;
      }
      List<FormExecutionPlan> candidatePlans = resolveCandidatePlans(form, command);
      if (candidatePlans.isEmpty()) {
        return new FormScheduleCallbackResult(
            true, "未找到匹配 triggerKey=" + command.triggerKey() + " 的已发布回调规则", record.id());
      }

      var policy = contexts.forForm(form).fieldPermissions();
      int executedCount = 0;
      List<String> summaries = new ArrayList<>();
      for (FormExecutionPlan plan : candidatePlans) {
        var roots =
            plan.steps().stream()
                .filter(
                    step ->
                        step.trigger().kind() == TriggerKind.SCHEDULE_TRIGGERED
                            && command.triggerKey().equals(step.trigger().reference()))
                .toList();
        if (roots.isEmpty()) {
          continue;
        }
        var outcome =
            runPlanChain(form, record, command, plan, roots, policy, recordService);
        record = outcome.latestRecord();
        executedCount += outcome.executedCount();
        summaries.addAll(outcome.stepLabels());
      }
      if (executedCount == 0) {
        return new FormScheduleCallbackResult(
            true, "定时回调未命中任何满足条件的步骤 (triggerKey=" + command.triggerKey() + ")", record.id());
      }
      return new FormScheduleCallbackResult(
          true,
          "定时回调已执行 " + executedCount + " 个步骤：" + String.join("、", summaries),
          record.id());
    }
  }

  private PublishedApplicationForm resolveForm(final FormScheduleCallbackCommand command) {
    if (command.formId() != null
        && !command.formId().isBlank()
        && command.formVersion() != null
        && command.formVersion() > 0) {
      return forms.resolveVersion(
          command.applicationId(), command.pageId(), command.formId(), command.formVersion());
    }
    return forms.resolve(command.applicationId(), command.pageId());
  }

  private List<FormExecutionPlan> resolveCandidatePlans(
      final PublishedApplicationForm form, final FormScheduleCallbackCommand command) {
    List<FormExecutionPlan> plans = new ArrayList<>();
    if (command.submissionId() != null && !command.submissionId().isBlank()) {
      try {
        var snapshot = submissions.snapshot(command.submissionId(), command.tenantId());
        if (snapshot != null && snapshot.accepted().executionPlan() != null) {
          plans.add(snapshot.accepted().executionPlan());
          return plans;
        }
      } catch (RuntimeException ignored) {
        // Fall back to latest published rules on the page if submission snapshot is unavailable.
      }
    }
    for (FormExecutionRule.Spec spec :
        rules.latestPublishedForPage(
            form.tenantId(), form.applicationId(), form.pageId(), form.formId())) {
      if (spec != null && spec.plan() != null) {
        plans.add(spec.plan());
      }
    }
    return plans;
  }

  private ChainOutcome runPlanChain(
      final PublishedApplicationForm form,
      final ApplicationFormRecordView initialRecord,
      final FormScheduleCallbackCommand command,
      final FormExecutionPlan plan,
      final List<Step> roots,
      final Map<String, String> policy,
      final ApplicationFormRecordServiceImpl recordService) {
    Instant occurredAt = command.scheduledAt() != null ? command.scheduledAt() : clock.instant();
    String occurrence = "sched:" + command.executionId();
    var rootSignal = new Signal(occurrence, TriggerKind.SCHEDULE_TRIGGERED, occurredAt, null, null);
    var queue = new ArrayDeque<PendingStep>();
    var seen = new HashSet<String>();
    for (Step root : roots) {
      queue.addLast(new PendingStep(root, rootSignal));
    }
    var latestRecord = initialRecord;
    int count = 0;
    List<String> labels = new ArrayList<>();
    while (!queue.isEmpty() && seen.size() < 24) {
      var pending = queue.removeFirst();
      var step = pending.step();
      if (!seen.add(step.key())) {
        continue;
      }
      String opId = codec.fingerprint(List.of("app.form.sched-cb", occurrence, step.key()));
      try {
        var stepResult =
            executeStep(form, latestRecord, step, pending.signal(), command, opId, policy, recordService);
        if (stepResult.updatedRecord() != null) {
          latestRecord = stepResult.updatedRecord();
        }
        if (stepResult.skipped()) {
          continue;
        }
        count++;
        labels.add(step.label());
        var receipt =
            new Receipt(
                opId, stepResult.resultRecordId(), "SUCCEEDED", null, clock.instant(), Map.of());
        enqueueSuccessors(
            plan, step.key(), TriggerKind.STEP_SUCCEEDED, pending.signal().withReceipt(receipt),
            queue);
      } catch (RuntimeException failure) {
        String code =
            failure instanceof ApplicationFormException domain
                ? domain.errorCode().name()
                : ApplicationFormErrorCode.RUNTIME_UNAVAILABLE.name();
        LOG.warn(
            "Scheduled callback step failed: executionId={}, triggerKey={}, step={}, code={}",
            command.executionId(),
            command.triggerKey(),
            step.key(),
            code);
        var receipt = new Receipt(opId, null, "REJECTED", code, clock.instant(), Map.of());
        boolean hasFailureHandler =
            enqueueSuccessors(
                plan,
                step.key(),
                TriggerKind.STEP_FAILED,
                pending.signal().withReceipt(receipt),
                queue);
        if (!hasFailureHandler) {
          throw failure;
        }
      }
    }
    return new ChainOutcome(latestRecord, count, List.copyOf(labels));
  }

  private StepResult executeStep(
      final PublishedApplicationForm form,
      final ApplicationFormRecordView sourceRecord,
      final Step step,
      final Signal signal,
      final FormScheduleCallbackCommand command,
      final String operationId,
      final Map<String, String> policy,
      final ApplicationFormRecordServiceImpl recordService) {
    if (step.permissionChange() != null) {
      if (permissionChanges == null) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
            "Permission automation service is unavailable");
      }
      boolean applied =
          permissionChanges.executeForRecordEvent(
              form,
              step.permissionChange(),
              sourceRecord,
              command.actorId(),
              operationId,
              step.key(),
              policy);
      return applied ? StepResult.succeeded(sourceRecord.id(), null) : StepResult.skippedResult();
    }
    if (step.notification() != null) {
      boolean sent =
          notifications.deliverForRecordEvent(
              form,
              step.notification(),
              sourceRecord,
              TriggerKind.SCHEDULE_TRIGGERED,
              command.actorId(),
              operationId,
              signal.decidedAt(),
              policy);
      return sent ? StepResult.succeeded(sourceRecord.id(), null) : StepResult.skippedResult();
    }
    if (step.schedule() != null) {
      if (schedules == null) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
            "Unified scheduler service is unavailable");
      }
      boolean applied =
          schedules.executeForRecordEvent(
              form,
              step.schedule(),
              sourceRecord,
              command.submissionId(),
              command.actorId(),
              policy);
      return applied ? StepResult.succeeded(sourceRecord.id(), null) : StepResult.skippedResult();
    }
    if (step.attendance() != null) {
      if (attendanceActions == null) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
            "Attendance automation service is unavailable");
      }
      boolean applied =
          attendanceActions.executeForRecordEvent(
              form, step.attendance(), sourceRecord, command.actorId(), operationId, policy);
      return applied ? StepResult.succeeded(sourceRecord.id(), null) : StepResult.skippedResult();
    }
    if (step.contacts() != null) {
      if (contactsSyncs == null) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
            "Contacts synchronization service is unavailable");
      }
      boolean applied =
          contactsSyncs.executeForRecordEvent(
              form, step.contacts(), sourceRecord, command.actorId(), policy);
      return applied ? StepResult.succeeded(sourceRecord.id(), null) : StepResult.skippedResult();
    }
    if (step.writeback() != null && step.writeback().relatedTarget() == null) {
      return executeSelfWriteback(
          form, sourceRecord, step.writeback(), signal, operationId, policy, recordService);
    }
    return StepResult.skippedResult();
  }

  private StepResult executeSelfWriteback(
      final PublishedApplicationForm form,
      final ApplicationFormRecordView sourceRecord,
      final Writeback writeback,
      final Signal signal,
      final String operationId,
      final Map<String, String> policy,
      final ApplicationFormRecordServiceImpl recordService) {
    forms.requireAction(form, "records.edit");
    FormWritebackMapping.validate(form, writeback, policy);
    var current = recordService.get(form, sourceRecord.id());
    if (!FormExecutionRules.matches(writeback.condition(), form, current, policy)) {
      return StepResult.skippedResult();
    }
    var changes =
        FormWritebackMapping.changes(
            form, writeback, current, signal, policy, contexts.workCalendars(form.tenantId()));
    var mutation =
        FormWritebackMapping.prepare(
            form, writeback, current, current, changes, List.of(), current.version(), policy);
    if (mutation.changes().isEmpty()) {
      return StepResult.succeeded(current.id(), current);
    }
    var updated =
        recordService.captureUpdate(
            form,
            current.id(),
            new UpdateApplicationFormRecordCommand(
                new ApplicationFormRuntimeIdentity(form.formId(), form.formVersion()),
                current.version(),
                "sched-cb:" + operationId,
                current.state(),
                mutation.values()));
    return StepResult.succeeded(updated.id(), updated);
  }

  private static boolean enqueueSuccessors(
      final FormExecutionPlan plan,
      final String stepKey,
      final TriggerKind outcomeKind,
      final Signal signal,
      final ArrayDeque<PendingStep> queue) {
    boolean added = false;
    for (Step candidate : plan.steps()) {
      if (candidate.trigger().kind() == outcomeKind
          && stepKey.equals(candidate.trigger().reference())) {
        queue.addLast(new PendingStep(candidate, signal));
        added = true;
      }
    }
    return added;
  }

  private void requireTrustedSchedulerCaller() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    Set<String> configured = callbackProperties.getAllowedCallers();
    if (!configured.isEmpty()) {
      if (!ServiceClientIdentity.allowed(auth, configured)) {
        throw new AccessDeniedException(
            "Caller is not permitted to invoke APP form schedule callback");
      }
      return;
    }
    String clientId =
        ServiceClientIdentity.authenticatedClientId(auth)
            .orElseThrow(
                () ->
                    new AccessDeniedException(
                        "APP form schedule callback requires an authenticated service client"));
    if (!TRUSTED_SCHEDULER_CALLER.matcher(clientId).matches()) {
      throw new AccessDeniedException(
          "Service client is not permitted to invoke APP form schedule callback: " + clientId);
    }
  }

  private record PendingStep(Step step, Signal signal) {}

  private record StepResult(
      boolean skipped, String resultRecordId, ApplicationFormRecordView updatedRecord) {
    static StepResult skippedResult() {
      return new StepResult(true, null, null);
    }

    static StepResult succeeded(String resultRecordId, ApplicationFormRecordView updatedRecord) {
      return new StepResult(false, resultRecordId, updatedRecord);
    }
  }

  private record ChainOutcome(
      ApplicationFormRecordView latestRecord, int executedCount, List<String> stepLabels) {}
}
