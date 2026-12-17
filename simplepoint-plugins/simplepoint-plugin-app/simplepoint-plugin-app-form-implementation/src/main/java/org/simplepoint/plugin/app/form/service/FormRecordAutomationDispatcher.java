package org.simplepoint.plugin.app.form.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
  private final @org.jspecify.annotations.Nullable FormAutomatedReferenceMappingResolver
      referenceMappings;
  private final @org.jspecify.annotations.Nullable FormAttendanceActionExecutor attendanceActions;
  private final @org.jspecify.annotations.Nullable FormContactsSyncExecutor contactsSyncs;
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
        null,
        codec,
        clock,
        recordsProvider);
  }

  FormRecordAutomationDispatcher(
      FormExecutionRuleStore rules,
      PublishedApplicationFormResolver forms,
      FormRelationTargetResolver relations,
      DnaInvocationContextFactory contexts,
      FormRequestContext actors,
      FormNotificationExecutor notifications,
      @org.jspecify.annotations.Nullable FormPermissionChangeExecutor permissionChanges,
      @org.jspecify.annotations.Nullable FormScheduleExecutor schedules,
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
        permissionChanges,
        schedules,
        null,
        codec,
        clock,
        recordsProvider);
  }

  FormRecordAutomationDispatcher(
      FormExecutionRuleStore rules,
      PublishedApplicationFormResolver forms,
      FormRelationTargetResolver relations,
      DnaInvocationContextFactory contexts,
      FormRequestContext actors,
      FormNotificationExecutor notifications,
      @org.jspecify.annotations.Nullable FormPermissionChangeExecutor permissionChanges,
      @org.jspecify.annotations.Nullable FormScheduleExecutor schedules,
      @org.jspecify.annotations.Nullable FormAutomatedReferenceMappingResolver referenceMappings,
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
        permissionChanges,
        schedules,
        referenceMappings,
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
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          @org.jspecify.annotations.Nullable
          FormAutomatedReferenceMappingResolver referenceMappings,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          @org.jspecify.annotations.Nullable
          FormAttendanceActionExecutor attendanceActions,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          @org.jspecify.annotations.Nullable
          FormContactsSyncExecutor contactsSyncs,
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
    this.referenceMappings = referenceMappings;
    this.attendanceActions = attendanceActions;
    this.contactsSyncs = contactsSyncs;
    this.codec = codec;
    this.clock = clock;
    this.recordsProvider = recordsProvider;
  }

  void dispatch(
      PublishedApplicationForm form, ApplicationFormRecordView record, TriggerKind trigger) {
    dispatchInternal(form, null, record, trigger);
  }

  void dispatchUpdated(
      PublishedApplicationForm form,
      ApplicationFormRecordView beforeRecord,
      ApplicationFormRecordView afterRecord) {
    dispatchInternal(form, beforeRecord, afterRecord, TriggerKind.RECORD_UPDATED);
  }

  private void dispatchInternal(
      PublishedApplicationForm form,
      @org.jspecify.annotations.Nullable ApplicationFormRecordView beforeRecord,
      ApplicationFormRecordView record,
      TriggerKind trigger) {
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
      executePlan(form, beforeRecord, record, trigger, plan, matchingRoots, recordService);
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
      @org.jspecify.annotations.Nullable ApplicationFormRecordView beforeRecord,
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
                beforeRecord,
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
      @org.jspecify.annotations.Nullable ApplicationFormRecordView beforeRecord,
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
              beforeRecord,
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
    if (step.attendance() != null) {
      if (attendanceActions == null) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
            "Attendance automation service is unavailable");
      }
      boolean applied =
          attendanceActions.executeForRecordEvent(
              form, step.attendance(), sourceRecord, actorId, operationId, sourcePolicy);
      return applied ? StepOutcome.succeeded(sourceRecord.id(), null) : StepOutcome.skippedOutcome();
    }
    if (step.contacts() != null) {
      if (contactsSyncs == null) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
            "Contacts synchronization service is unavailable");
      }
      boolean applied =
          contactsSyncs.executeForRecordEvent(
              form, step.contacts(), sourceRecord, actorId, sourcePolicy);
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
          form, sourceRecord, step.action(), signal, operationId, sourcePolicy, recordService);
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
    mutation =
        applyPostWriteTransitions(
            form, writeback, current, mutation, signal, sourcePolicy, recordService);
    if (mutation.changes().isEmpty()) {
      return StepOutcome.succeeded(current.id(), current);
    }
    var resolved =
        referenceMappings == null
            ? new FormAutomatedReferenceMappingResolver.ResolvedWrite(mutation.values(), null)
            : referenceMappings.resolveForUpdate(form, current, mutation.values());
    var updated =
        recordService.captureUpdate(
            form,
            current.id(),
            new UpdateApplicationFormRecordCommand(
                new ApplicationFormRuntimeIdentity(form.formId(), form.formVersion()),
                current.version(),
                "rec-auto:" + operationId,
                current.state(),
                resolved.values(),
                resolved.referenceMappings()));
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
    var targetForm = resolveRelatedTarget(sourceForm, related, sourcePolicy);
    forms.requireRead(targetForm);
    forms.requireAction(targetForm, "records.edit");
    var targetPolicy = contexts.forForm(targetForm).fieldPermissions();
    FormWritebackMapping.validateRelated(
        sourceForm, targetForm, writeback, sourcePolicy, targetPolicy);
    if (related.sourceDetailId() != null && !related.isTargetDetailFulfillment()) {
      var grouped =
          FormWritebackMapping.aggregateRelatedRows(
              sourceForm,
              targetForm,
              writeback,
              sourceRecord,
              signal,
              sourcePolicy,
              targetPolicy,
              contexts.workCalendars(sourceForm.tenantId()));
      if (grouped.isEmpty()) {
        return StepOutcome.skippedOutcome();
      }
      for (var entry : grouped.entrySet()) {
        var currentTarget = recordService.get(targetForm, entry.getKey());
        var mutation =
            FormWritebackMapping.prepareRelated(
                targetForm, entry.getValue(), currentTarget, targetPolicy);
        mutation =
            applyPostWriteTransitions(
                targetForm, writeback, currentTarget, mutation, signal, targetPolicy, recordService);
        if (!mutation.changes().isEmpty()) {
          var resolved =
              referenceMappings == null
                  ? new FormAutomatedReferenceMappingResolver.ResolvedWrite(mutation.values(), null)
                  : referenceMappings.resolveForUpdate(targetForm, currentTarget, mutation.values());
          recordService.validateRelatedWritebackMutation(
              targetForm, currentTarget, resolved.values(), resolved.referenceMappings());
        }
      }
      String lastId = null;
      int index = 0;
      for (var entry : grouped.entrySet()) {
        lastId =
            applySingleRelatedUpdate(
                targetForm,
                entry.getKey(),
                writeback,
                entry.getValue(),
                signal,
                targetPolicy,
                "rec-auto:" + operationId + ":t" + index,
                recordService);
        index++;
      }
      return lastId == null ? StepOutcome.skippedOutcome() : StepOutcome.succeeded(lastId, null);
    }
    if (related.isTargetDetailFulfillment()) {
      var targetRecordId =
          FormWritebackExecutor.extractLinkedRecordId(sourceForm, related, sourceRecord.values());
      if (targetRecordId == null) {
        return StepOutcome.skippedOutcome();
      }
      var parentInputs =
          FormWritebackMapping.relatedParentInputs(
              sourceForm,
              targetForm,
              writeback,
              sourceRecord,
              signal,
              sourcePolicy,
              targetPolicy,
              contexts.workCalendars(sourceForm.tenantId()));
      var rowInputs =
          FormWritebackMapping.aggregateTargetDetailRows(
              sourceForm,
              targetForm,
              writeback,
              sourceRecord,
              signal,
              sourcePolicy,
              targetPolicy,
              contexts.workCalendars(sourceForm.tenantId()));
      if (parentInputs.isEmpty() && rowInputs.isEmpty()) {
        return StepOutcome.skippedOutcome();
      }
      for (int attempt = 1; attempt <= MAX_RELATED_CONFLICT_RETRIES; attempt++) {
        var currentTarget = recordService.get(targetForm, targetRecordId);
        var mutation =
            FormWritebackMapping.prepareRelatedDetailFulfillment(
                targetForm,
                related.targetDetailId(),
                parentInputs,
                rowInputs,
                currentTarget,
                targetPolicy);
        mutation =
            applyPostWriteTransitions(
                targetForm, writeback, currentTarget, mutation, signal, targetPolicy, recordService);
        if (mutation.changes().isEmpty()) {
          return StepOutcome.succeeded(currentTarget.id(), null);
        }
        var resolved =
            referenceMappings == null
                ? new FormAutomatedReferenceMappingResolver.ResolvedWrite(mutation.values(), null)
                : referenceMappings.resolveForUpdate(targetForm, currentTarget, mutation.values());
        String key =
            attempt == 1 ? "rec-auto:" + operationId : "rec-auto:" + operationId + ":a" + attempt;
        try {
          var updated =
              recordService
                  .updateInternal(
                      targetForm,
                      currentTarget.id(),
                      new UpdateApplicationFormRecordCommand(
                          new ApplicationFormRuntimeIdentity(
                              targetForm.formId(), targetForm.formVersion()),
                          currentTarget.version(),
                          key,
                          currentTarget.state(),
                          resolved.values(),
                          resolved.referenceMappings()))
                  .currentRecord();
          return StepOutcome.succeeded(updated.id(), null);
        } catch (ApplicationFormException failure) {
          if (failure.errorCode() != ApplicationFormErrorCode.RECORD_CONFLICT
              || attempt == MAX_RELATED_CONFLICT_RETRIES) {
            throw failure;
          }
        }
      }
      return StepOutcome.skippedOutcome();
    }
    var targetRecordId =
        FormWritebackExecutor.extractLinkedRecordId(sourceForm, related, sourceRecord.values());
    if (targetRecordId == null) {
      return StepOutcome.skippedOutcome();
    }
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
    String updatedId =
        applySingleRelatedUpdate(
            targetForm,
            targetRecordId,
            writeback,
            inputs,
            signal,
            targetPolicy,
            "rec-auto:" + operationId,
            recordService);
    return updatedId == null ? StepOutcome.skippedOutcome() : StepOutcome.succeeded(updatedId, null);
  }

  private String applySingleRelatedUpdate(
      PublishedApplicationForm targetForm,
      String targetRecordId,
      Writeback writeback,
      List<FormWritebackMapping.RelatedAssignment> inputs,
      Signal signal,
      Map<String, String> targetPolicy,
      String keyPrefix,
      ApplicationFormRecordServiceImpl recordService) {
    for (int attempt = 1; attempt <= MAX_RELATED_CONFLICT_RETRIES; attempt++) {
      var currentTarget = recordService.get(targetForm, targetRecordId);
      var mutation =
          FormWritebackMapping.prepareRelated(targetForm, inputs, currentTarget, targetPolicy);
      mutation =
          applyPostWriteTransitions(
              targetForm, writeback, currentTarget, mutation, signal, targetPolicy, recordService);
      if (mutation.changes().isEmpty()) {
        return currentTarget.id();
      }
      var resolved =
          referenceMappings == null
              ? new FormAutomatedReferenceMappingResolver.ResolvedWrite(mutation.values(), null)
              : referenceMappings.resolveForUpdate(targetForm, currentTarget, mutation.values());
      String key = attempt == 1 ? keyPrefix : keyPrefix + ":a" + attempt;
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
                    resolved.values(),
                    resolved.referenceMappings()));
        return result.currentRecord().id();
      } catch (ApplicationFormException conflict) {
        if (conflict.errorCode() != ApplicationFormErrorCode.RECORD_CONFLICT
            || attempt == MAX_RELATED_CONFLICT_RETRIES) {
          throw conflict;
        }
      }
    }
    return null;
  }

  private StepOutcome executeReceipt(
      PublishedApplicationForm sourceForm,
      ApplicationFormRecordView sourceRecord,
      FormExecutionRule.Spec spec,
      Signal signal,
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
            plan.targetApplicationId(),
            plan.targetPageId(),
            plan.targetFormId(),
            plan.targetFormVersion());
    var calendars = contexts.workCalendars(sourceForm.tenantId());
    if (plan.detail() != null && plan.detail().fanOut()) {
      var entries =
          FormApprovalMapping.createFanOut(
              plan,
              sourceForm,
              target,
              sourceRecord,
              sourcePolicy,
              signal.decidedAt(),
              signal.decision(),
              calendars);
      String lastId = null;
      for (var entry : entries) {
        var resolved =
            referenceMappings == null
                ? new FormAutomatedReferenceMappingResolver.ResolvedWrite(entry.values(), null)
                : referenceMappings.resolveForCreate(target, entry.values());
        lastId =
            recordService
                .captureCreate(
                    target,
                    new CreateApplicationFormRecordCommand(
                        new ApplicationFormRuntimeIdentity(target.formId(), target.formVersion()),
                        "rec-auto:" + operationId + ":row:" + entry.rowId(),
                        plan.effectiveTargetState(),
                        resolved.values(),
                        resolved.referenceMappings()))
                .id();
      }
      return lastId == null ? StepOutcome.skippedOutcome() : StepOutcome.succeeded(lastId, null);
    }
    var input =
        FormApprovalMapping.create(
            plan,
            sourceForm,
            target,
            sourceRecord,
            sourcePolicy,
            signal.decidedAt(),
            signal.decision(),
            calendars);
    var resolved =
        referenceMappings == null
            ? new FormAutomatedReferenceMappingResolver.ResolvedWrite(input, null)
            : referenceMappings.resolveForCreate(target, input);
    var created =
        recordService.captureCreate(
            target,
            new CreateApplicationFormRecordCommand(
                new ApplicationFormRuntimeIdentity(target.formId(), target.formVersion()),
                "rec-auto:" + operationId,
                plan.effectiveTargetState(),
                resolved.values(),
                resolved.referenceMappings()));
    return StepOutcome.succeeded(created.id(), null);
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
    var field =
        FormApprovalMapping.referenceField(
            sourceForm, relationDetailId, related.sourceFieldId());
    String sourceModelId =
        relationDetailId == null
            ? sourceForm.physicalModelId()
            : FormDetailRecordCoordinator.reference(sourceForm, relationDetailId)
                .physicalModelId();
    if (!FormExecutionFields.readable(
        RecordPermissionModel.access(
            sourcePolicy, sourceModelId, field.fieldId(), field.storageCode()))) {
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

  private FormWritebackMapping.Mutation applyPostWriteTransitions(
      PublishedApplicationForm targetForm,
      Writeback writeback,
      ApplicationFormRecordView currentTarget,
      FormWritebackMapping.Mutation base,
      Signal signal,
      Map<String, String> targetPolicy,
      ApplicationFormRecordServiceImpl recordService) {
    if (writeback.transitions().isEmpty()) {
      return base;
    }
    var resolvedBase =
        referenceMappings == null
            ? new FormAutomatedReferenceMappingResolver.ResolvedWrite(base.values(), null)
            : referenceMappings.resolveForUpdate(targetForm, currentTarget, base.values());
    Map<String, Object> prospective =
        recordService.previewTargetValues(
            targetForm, currentTarget, resolvedBase.values(), resolvedBase.referenceMappings());
    return FormWritebackMapping.applyTransitions(
        targetForm, writeback, currentTarget, base, prospective, signal, targetPolicy);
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
