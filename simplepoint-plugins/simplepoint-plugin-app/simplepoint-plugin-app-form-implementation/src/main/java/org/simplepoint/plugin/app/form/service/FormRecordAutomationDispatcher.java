package org.simplepoint.plugin.app.form.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.RelatedTarget;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Step;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Writeback;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Action;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Binding;
import org.simplepoint.plugin.app.form.api.model.UpdateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.service.FormExecutionPlanJournal.Receipt;
import org.simplepoint.plugin.app.form.service.FormExecutionPlanJournal.Signal;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** Executes published non-approval record-lifecycle automation rules with bounded recursion. */
@Component
class FormRecordAutomationDispatcher {
  private static final Logger LOG = LoggerFactory.getLogger(FormRecordAutomationDispatcher.class);
  private static final int MAX_RECURSION_DEPTH = 2;
  private static final int MAX_RELATED_CONFLICT_RETRIES = 3;
  private static final ThreadLocal<Integer> DEPTH = ThreadLocal.withInitial(() -> 0);

  private final FormExecutionRuleStore rules;
  private final PublishedApplicationFormResolver forms;
  private final FormRelationTargetResolver relations;
  private final DnaInvocationContextFactory contexts;
  private final FormRequestContext actors;
  private final FormNotificationExecutor notifications;
  private final @org.jspecify.annotations.Nullable FormPermissionChangeExecutor permissionChanges;
  private final @org.jspecify.annotations.Nullable FormScheduleExecutor schedules;
  private final FormSubmissionCodec codec;
  private final Clock clock;
  private final ObjectProvider<ApplicationFormRecordServiceImpl> recordsProvider;

  FormRecordAutomationDispatcher(
      FormExecutionRuleStore rules,
      PublishedApplicationFormResolver forms,
      FormRelationTargetResolver relations,
      DnaInvocationContextFactory contexts,
      FormRequestContext actors,
      FormNotificationExecutor notifications,
      FormSubmissionCodec codec,
      Clock clock,
      ObjectProvider<ApplicationFormRecordServiceImpl> recordsProvider) {
    this(
        rules,
        forms,
        relations,
        contexts,
        actors,
        notifications,
        null,
        null,
        codec,
        clock,
        recordsProvider);
  }

  @org.springframework.beans.factory.annotation.Autowired
  FormRecordAutomationDispatcher(
      FormExecutionRuleStore rules,
      PublishedApplicationFormResolver forms,
      FormRelationTargetResolver relations,
      DnaInvocationContextFactory contexts,
      FormRequestContext actors,
      FormNotificationExecutor notifications,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          @org.jspecify.annotations.Nullable
          FormPermissionChangeExecutor permissionChanges,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          @org.jspecify.annotations.Nullable
          FormScheduleExecutor schedules,
      FormSubmissionCodec codec,
      Clock clock,
      ObjectProvider<ApplicationFormRecordServiceImpl> recordsProvider) {
    this.rules = rules;
    this.forms = forms;
    this.relations = relations;
    this.contexts = contexts;
    this.actors = actors;
    this.notifications = notifications;
    this.permissionChanges = permissionChanges;
    this.schedules = schedules;
    this.codec = codec;
    this.clock = clock;
    this.recordsProvider = recordsProvider;
  }

  void dispatch(
      PublishedApplicationForm form, ApplicationFormRecordView record, TriggerKind trigger) {
    if (form == null || record == null || trigger == null || !trigger.equals(TriggerKind.RECORD_CREATED)
        && !trigger.equals(TriggerKind.RECORD_UPDATED)
        && !trigger.equals(TriggerKind.RECORD_SUBMITTED)) {
      return;
    }
    int currentDepth = DEPTH.get();
    if (currentDepth >= MAX_RECURSION_DEPTH) {
      return;
    }
    FormExecutionRule.Spec spec = rules.publishedRecordLifecycle(form);
    if (spec == null || spec.plan() == null || !spec.plan().recordLifecyclePlan()) {
      return;
    }
    FormExecutionPlan plan = spec.plan();
    var matchingRoots =
        plan.steps().stream().filter(step -> step.trigger().kind() == trigger).toList();
    if (matchingRoots.isEmpty()) {
      return;
    }
    var recordService = recordsProvider.getIfAvailable();
    if (recordService == null) {
      return;
    }
    DEPTH.set(currentDepth + 1);
    try {
      executePlan(form, record, trigger, plan, matchingRoots, recordService);
    } finally {
      if (currentDepth == 0) {
        DEPTH.remove();
      } else {
        DEPTH.set(currentDepth);
      }
    }
  }

  private void executePlan(
      PublishedApplicationForm form,
      ApplicationFormRecordView initialRecord,
      TriggerKind trigger,
      FormExecutionPlan plan,
      List<Step> roots,
      ApplicationFormRecordServiceImpl recordService) {
    var actor = actors.requireActor();
    var sourcePolicy = contexts.forForm(form).fieldPermissions();
    Instant occurredAt = clock.instant();
    String occurrence =
        codec.fingerprint(
            List.of(
                "app.form.record-auto",
                form.tenantId(),
                form.pageId(),
                form.formId(),
                form.formVersion(),
                initialRecord.id(),
                initialRecord.version(),
                trigger.name()));
    var rootSignal = new Signal(occurrence, trigger, occurredAt, null, null);
    var queue = new ArrayDeque<PendingStep>();
    var executed = new HashSet<String>();
    for (Step root : roots) {
      queue.addLast(new PendingStep(root, rootSignal));
    }
    var latestRecord = initialRecord;
    while (!queue.isEmpty() && executed.size() < 24) {
      var next = queue.removeFirst();
      var step = next.step();
      if (!executed.add(step.key())) {
        continue;
      }
      String operationId =
          codec.fingerprint(List.of("app.form.record-auto-step", occurrence, step.key()));
      try {
        var outcome =
            executeStep(
                form,
                latestRecord,
                step,
                next.signal(),
                operationId,
                actor.actorId(),
                sourcePolicy,
                recordService);
        if (outcome.updatedSource() != null) {
          latestRecord = outcome.updatedSource();
        }
        if (outcome.skipped()) {
          continue;
        }
        var receipt =
            new Receipt(
                operationId, outcome.resultRecordId(), "SUCCEEDED", null, clock.instant(), Map.of());
        enqueueSuccessors(plan, step.key(), TriggerKind.STEP_SUCCEEDED, next.signal().withReceipt(receipt), queue);
      } catch (RuntimeException failure) {
        String code =
            failure instanceof ApplicationFormException domain
                ? domain.errorCode().name()
                : ApplicationFormErrorCode.RUNTIME_UNAVAILABLE.name();
        LOG.warn(
            "Record automation step failed: page={}, record={}, trigger={}, step={}, code={}",
            form.pageId(),
            initialRecord.id(),
            trigger,
            step.key(),
            code);
        var receipt =
            new Receipt(operationId, null, "REJECTED", code, clock.instant(), Map.of());
        enqueueSuccessors(plan, step.key(), TriggerKind.STEP_FAILED, next.signal().withReceipt(receipt), queue);
      }
    }
  }

  private StepOutcome executeStep(
      PublishedApplicationForm form,
      ApplicationFormRecordView sourceRecord,
      Step step,
      Signal signal,
      String operationId,
      String actorId,
      Map<String, String> sourcePolicy,
      ApplicationFormRecordServiceImpl recordService) {
    if (step.notification() != null) {
      boolean sent =
          notifications.deliverForRecordEvent(
              form,
              step.notification(),
              sourceRecord,
              signal.decision(),
              actorId,
              operationId,
              signal.decidedAt(),
              sourcePolicy);
      return sent ? StepOutcome.succeeded(sourceRecord.id(), null) : StepOutcome.skippedOutcome();
    }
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
              actorId,
              operationId,
              step.key(),
              sourcePolicy);
      return applied ? StepOutcome.succeeded(sourceRecord.id(), null) : StepOutcome.skippedOutcome();
    }
    if (step.schedule() != null) {
      if (schedules == null) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
            "Unified scheduler service is unavailable");
      }
      boolean applied =
          schedules.executeForRecordEvent(
              form, step.schedule(), sourceRecord, null, actorId, sourcePolicy);
      return applied ? StepOutcome.succeeded(sourceRecord.id(), null) : StepOutcome.skippedOutcome();
    }
    if (step.writeback() != null) {
      return step.writeback().relatedTarget() != null
          ? executeRelatedWriteback(
              form, sourceRecord, step.writeback(), signal, operationId, sourcePolicy, recordService)
          : executeSelfWriteback(
              form, sourceRecord, step.writeback(), signal, operationId, sourcePolicy, recordService);
    }
    if (step.action() != null && step.action().action() == Action.CREATE_RECEIPT) {
      return executeReceipt(
          form, sourceRecord, step.action(), operationId, sourcePolicy, recordService);
    }
    return StepOutcome.skippedOutcome();
  }

  private StepOutcome executeSelfWriteback(
      PublishedApplicationForm form,
      ApplicationFormRecordView sourceRecord,
      Writeback writeback,
      Signal signal,
      String operationId,
      Map<String, String> sourcePolicy,
      ApplicationFormRecordServiceImpl recordService) {
    forms.requireAction(form, "records.edit");
    FormWritebackMapping.validate(form, writeback, sourcePolicy);
    var current = recordService.get(form, sourceRecord.id());
    if (!FormExecutionRules.matches(writeback.condition(), form, current, sourcePolicy)) {
      return StepOutcome.skippedOutcome();
    }
    var changes =
        FormWritebackMapping.changes(
            form, writeback, current, signal, sourcePolicy, contexts.workCalendars(form.tenantId()));
    var mutation =
        FormWritebackMapping.prepare(
            form, writeback, current, current, changes, List.of(), current.version(), sourcePolicy);
    if (mutation.changes().isEmpty()) {
      return StepOutcome.succeeded(current.id(), current);
    }
    var updated =
        recordService.captureUpdate(
            form,
            current.id(),
            new UpdateApplicationFormRecordCommand(
                new ApplicationFormRuntimeIdentity(form.formId(), form.formVersion()),
                current.version(),
                "rec-auto:" + operationId,
                current.state(),
                mutation.values()));
    return StepOutcome.succeeded(updated.id(), updated);
  }

  private StepOutcome executeRelatedWriteback(
      PublishedApplicationForm sourceForm,
      ApplicationFormRecordView sourceRecord,
      Writeback writeback,
      Signal signal,
      String operationId,
      Map<String, String> sourcePolicy,
      ApplicationFormRecordServiceImpl recordService) {
    if (!FormExecutionRules.matches(writeback.condition(), sourceForm, sourceRecord, sourcePolicy)) {
      return StepOutcome.skippedOutcome();
    }
    RelatedTarget related = writeback.relatedTarget();
    var targetRecordId =
        FormWritebackExecutor.extractLinkedRecordId(sourceForm, related, sourceRecord.values());
    if (targetRecordId == null) {
      return StepOutcome.skippedOutcome();
    }
    var targetForm = resolveRelatedTarget(sourceForm, related, sourcePolicy);
    forms.requireRead(targetForm);
    forms.requireAction(targetForm, "records.edit");
    var targetPolicy = contexts.forForm(targetForm).fieldPermissions();
    FormWritebackMapping.validateRelated(
        sourceForm, targetForm, writeback, sourcePolicy, targetPolicy);
    var inputs =
        FormWritebackMapping.relatedInputs(
            sourceForm,
            targetForm,
            writeback,
            sourceRecord,
            signal,
            sourcePolicy,
            targetPolicy,
            contexts.workCalendars(sourceForm.tenantId()));
    for (int attempt = 1; attempt <= MAX_RELATED_CONFLICT_RETRIES; attempt++) {
      var currentTarget = recordService.get(targetForm, targetRecordId);
      var mutation =
          FormWritebackMapping.prepareRelated(targetForm, inputs, currentTarget, targetPolicy);
      if (mutation.changes().isEmpty()) {
        return StepOutcome.succeeded(currentTarget.id(), null);
      }
      String key =
          attempt == 1 ? "rec-auto:" + operationId : "rec-auto:" + operationId + ":a" + attempt;
      try {
        var result =
            recordService.updateInternal(
                targetForm,
                targetRecordId,
                new UpdateApplicationFormRecordCommand(
                    new ApplicationFormRuntimeIdentity(
                        targetForm.formId(), targetForm.formVersion()),
                    currentTarget.version(),
                    key,
                    currentTarget.state(),
                    mutation.values()));
        return StepOutcome.succeeded(result.currentRecord().id(), null);
      } catch (ApplicationFormException conflict) {
        if (conflict.errorCode() != ApplicationFormErrorCode.RECORD_CONFLICT
            || attempt == MAX_RELATED_CONFLICT_RETRIES) {
          throw conflict;
        }
      }
    }
    return StepOutcome.skippedOutcome();
  }

  private StepOutcome executeReceipt(
      PublishedApplicationForm sourceForm,
      ApplicationFormRecordView sourceRecord,
      FormExecutionRule.Spec spec,
      String operationId,
      Map<String, String> sourcePolicy,
      ApplicationFormRecordServiceImpl recordService) {
    var scope =
        new FormExecutionRuleStore.Scope(
            sourceForm, Binding.recordLifecycle(sourceForm.formVersion()));
    var compiled = FormExecutionRules.compile(scope, spec, 1);
    if (!FormExecutionRules.matches(compiled.condition(), sourceForm, sourceRecord, sourcePolicy)) {
      return StepOutcome.skippedOutcome();
    }
    var plan = compiled.receipt();
    var target =
        forms.resolveVersion(
            plan.applicationId(),
            plan.targetPageId(),
            plan.targetFormId(),
            plan.targetFormVersion());
    var input = FormApprovalMapping.create(plan, sourceForm, target, sourceRecord, sourcePolicy);
    var created =
        recordService.captureCreate(
            target,
            new CreateApplicationFormRecordCommand(
                new ApplicationFormRuntimeIdentity(target.formId(), target.formVersion()),
                "rec-auto:" + operationId,
                plan.effectiveTargetState(),
                input));
    return StepOutcome.succeeded(created.id(), null);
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
    var field = FormApprovalMapping.referenceField(sourceForm, related.sourceFieldId());
    if (!FormExecutionFields.readable(
        RecordPermissionModel.access(
            sourcePolicy, sourceForm.physicalModelId(), field.fieldId(), field.storageCode()))) {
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

  private static void enqueueSuccessors(
      FormExecutionPlan plan,
      String stepKey,
      TriggerKind outcomeKind,
      Signal signal,
      ArrayDeque<PendingStep> queue) {
    for (Step candidate : plan.steps()) {
      if (candidate.trigger().kind() == outcomeKind
          && stepKey.equals(candidate.trigger().reference())) {
        queue.addLast(new PendingStep(candidate, signal));
      }
    }
  }

  private record PendingStep(Step step, Signal signal) {}

  private record StepOutcome(
      boolean skipped, String resultRecordId, ApplicationFormRecordView updatedSource) {
    static StepOutcome skippedOutcome() {
      return new StepOutcome(true, null, null);
    }

    static StepOutcome succeeded(String resultRecordId, ApplicationFormRecordView updatedSource) {
      return new StepOutcome(false, resultRecordId, updatedSource);
    }
  }
}
