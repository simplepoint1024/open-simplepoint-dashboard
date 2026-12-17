package org.simplepoint.plugin.app.form.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.RelatedTarget;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Action;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Binding;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.RelatedWritebackTarget;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Spec;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.service.ApplicationAccessPort;
import org.simplepoint.plugin.app.form.service.FormExecutionRuleStore.Scope;
import org.simplepoint.plugin.app.form.service.FormExecutionRules.PublishedRule;
import org.simplepoint.plugin.app.form.service.FormExecutionRules.ReceiptPlan;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.plugin.workflow.api.model.WorkflowAutomationTopology;
import org.springframework.stereotype.Service;

/** Validates workflow and field dependencies outside the publication transaction. */
@Service
public class FormExecutionRuleService {
  private final FormRequestContext actors;
  private final ApplicationAccessPort applications;
  private final PublishedApplicationFormResolver forms;
  private final FormRelationTargetResolver relations;
  private final DnaInvocationContextFactory contexts;
  private final FormWorkflowGateway workflow;
  private final FormExecutionRuleStore store;
  private final FormSubmissionJournal submissions;
  private final FormSubmissionHistory history;
  private final FormExternalResultService external;
  private final @org.jspecify.annotations.Nullable FormPermissionChangeExecutor permissionChanges;
  private final @org.jspecify.annotations.Nullable FormScheduleExecutor schedules;
  private final @org.jspecify.annotations.Nullable FormAttendanceActionExecutor attendanceActions;
  private final @org.jspecify.annotations.Nullable FormContactsSyncExecutor contactsSyncs;

  /** Creates the form execution rule service. */
  public FormExecutionRuleService(
      FormRequestContext actors,
      ApplicationAccessPort applications,
      PublishedApplicationFormResolver forms,
      FormRelationTargetResolver relations,
      DnaInvocationContextFactory contexts,
      FormWorkflowGateway workflow,
      FormExecutionRuleStore store,
      FormSubmissionJournal submissions,
      FormSubmissionHistory history,
      FormExternalResultService external) {
    this(
        actors,
        applications,
        forms,
        relations,
        contexts,
        workflow,
        store,
        submissions,
        history,
        external,
        null,
        null,
        null,
        null);
  }

  /** Creates the form execution rule service with permission and schedule automation support. */
  public FormExecutionRuleService(
      FormRequestContext actors,
      ApplicationAccessPort applications,
      PublishedApplicationFormResolver forms,
      FormRelationTargetResolver relations,
      DnaInvocationContextFactory contexts,
      FormWorkflowGateway workflow,
      FormExecutionRuleStore store,
      FormSubmissionJournal submissions,
      FormSubmissionHistory history,
      FormExternalResultService external,
      @org.jspecify.annotations.Nullable FormPermissionChangeExecutor permissionChanges,
      @org.jspecify.annotations.Nullable FormScheduleExecutor schedules) {
    this(
        actors,
        applications,
        forms,
        relations,
        contexts,
        workflow,
        store,
        submissions,
        history,
        external,
        permissionChanges,
        schedules,
        null,
        null);
  }

  /** Creates the form execution rule service with permission, schedule, attendance, and contacts support. */
  @org.springframework.beans.factory.annotation.Autowired
  public FormExecutionRuleService(
      FormRequestContext actors,
      ApplicationAccessPort applications,
      PublishedApplicationFormResolver forms,
      FormRelationTargetResolver relations,
      DnaInvocationContextFactory contexts,
      FormWorkflowGateway workflow,
      FormExecutionRuleStore store,
      FormSubmissionJournal submissions,
      FormSubmissionHistory history,
      FormExternalResultService external,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          @org.jspecify.annotations.Nullable
          FormPermissionChangeExecutor permissionChanges,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          @org.jspecify.annotations.Nullable
          FormScheduleExecutor schedules,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          @org.jspecify.annotations.Nullable
          FormAttendanceActionExecutor attendanceActions,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          @org.jspecify.annotations.Nullable
          FormContactsSyncExecutor contactsSyncs) {
    this.actors = actors;
    this.applications = applications;
    this.forms = forms;
    this.relations = relations;
    this.contexts = contexts;
    this.workflow = workflow;
    this.store = store;
    this.submissions = submissions;
    this.history = history;
    this.external = external;
    this.permissionChanges = permissionChanges;
    this.schedules = schedules;
    this.attendanceActions = attendanceActions;
    this.contactsSyncs = contactsSyncs;
  }

  /** Returns authorized field, action, and writeback metadata for configuring execution rules. */
  public FormExecutionRule.Page metadata(String app, String page) {
    var form = authorized(app, page, ApplicationWorkbenchResources.PUBLISH_FORM);
    var policy = contexts.forForm(form).fieldPermissions();
    var capabilities = forms.capabilities(form);
    var fields = FormExecutionFields.project(form, policy, capabilities, false);
    final var references =
        form.document().fields().stream()
            .filter(FormApprovalMapping::referenceField)
            .filter(
                field ->
                    FormRelationDocumentValidator.isReference(
                        form.document(), null, field.fieldId()))
            .filter(
                field ->
                    FormExecutionFields.readable(
                        RecordPermissionModel.access(
                            policy, form.physicalModelId(), field.fieldId(), field.storageCode())))
            .map(
                field -> {
                  String access =
                      RecordPermissionModel.access(
                          policy, form.physicalModelId(), field.fieldId(), field.storageCode());
                  return FormExecutionRule.Field.fromReference(
                      field,
                      capabilities.canCreate() && FormExecutionFields.writable(field, access),
                      false,
                      FormApprovalMapping.referenceTargetKey(form, null, field.fieldId()));
                })
            .toList();
    var clients = external.clients(form);
    var actions = new ArrayList<Action>();
    actions.add(Action.NONE);
    actions.add(Action.CREATE_RECEIPT);
    if (!clients.isEmpty()) {
      actions.add(Action.REQUEST_EXTERNAL_RESULT);
    }
    return new FormExecutionRule.Page(
        form.formId(),
        form.formVersion(),
        fields.fields(),
        references,
        fields.details(),
        List.copyOf(actions),
        clients,
        FormWritebackMapping.catalog(form, policy, capabilities.canEdit()),
        relatedWritebackTargets(form, policy),
        FormPermissionChangeExecutor.readableRoleFields(form, policy),
        permissionChanges == null
            ? List.of()
            : permissionChanges.relatedRoleTargets(form, policy),
        FormScheduleExecutor.readableScheduleRuleFields(form, policy));
  }

  private List<RelatedWritebackTarget> relatedWritebackTargets(
      PublishedApplicationForm form, Map<String, String> sourcePolicy) {
    var result = new ArrayList<RelatedWritebackTarget>();
    for (var relation : form.document().relations()) {
      if (relation.retired() || relation.sourceField() == null) {
        continue;
      }
      String detailId = relation.sourceField().detailId();
      String detailLabel = null;
      org.simplepoint.api.locale.LocalizedText detailLabelLocalization = null;
      FormFieldDefinition field;
      String sourceModelId;
      if (detailId == null) {
        field =
            form.document().fields().stream()
                .filter(candidate -> candidate.fieldId().equals(relation.sourceField().fieldId()))
                .findFirst()
                .orElse(null);
        sourceModelId = form.physicalModelId();
      } else {
        var detail =
            form.document().details().stream()
                .filter(candidate -> candidate.detailId().equals(detailId))
                .findFirst()
                .orElse(null);
        if (detail == null) {
          continue;
        }
        detailLabel = detail.label();
        detailLabelLocalization = detail.labelLocalization();
        field =
            detail.fields().stream()
                .filter(candidate -> candidate.fieldId().equals(relation.sourceField().fieldId()))
                .findFirst()
                .orElse(null);
        sourceModelId = FormDetailRecordCoordinator.reference(form, detailId).physicalModelId();
      }
      if (field == null
          || !FormExecutionFields.readable(
              RecordPermissionModel.access(
                  sourcePolicy, sourceModelId, field.fieldId(), field.storageCode()))) {
        continue;
      }
      PublishedApplicationForm target;
      try {
        target = relations.resolve(form, relation.relationId()).target();
      } catch (ApplicationFormException | org.springframework.security.access.AccessDeniedException
          ignored) {
        continue;
      }
      var targetCapabilities = forms.capabilities(target);
      if (!targetCapabilities.canEdit()) {
        continue;
      }
      var targetPolicy = contexts.forForm(target).fieldPermissions();
      var catalog = FormWritebackMapping.catalog(target, targetPolicy, true);
      if (catalog.fields().stream().noneMatch(item -> item.field().writable())) {
        continue;
      }
      result.add(
          new RelatedWritebackTarget(
              relation.relationId(),
              field.fieldId(),
              field.label(),
              field.labelLocalization(),
              target.applicationId(),
              target.pageId(),
              target.pageName(),
              target.formId(),
              target.formVersion(),
              new FormExecutionRule.WritebackCatalog(catalog.fields(), List.of()),
              detailId,
              detailLabel,
              detailLabelLocalization));
    }
    return List.copyOf(result);
  }

  /** Returns the execution rule draft and published versions for the workflow binding. */
  public FormExecutionRule.Workspace workspace(String app, String page, Binding binding) {
    return store.workspace(scope(app, page, binding, ApplicationWorkbenchResources.PUBLISH_FORM));
  }

  /** Returns the automation topology nodes for the bound workflow version. */
  public WorkflowAutomationTopology workflowNodes(String app, String page, Binding binding) {
    var scope = scope(app, page, binding, ApplicationWorkbenchResources.PUBLISH_FORM);
    if (scope.binding().recordLifecycle()) {
      return new WorkflowAutomationTopology(List.of(), List.of());
    }
    return workflowNodes(scope, contexts.forForm(scope.form()));
  }

  private WorkflowAutomationTopology workflowNodes(Scope scope, DnaInvocationContext policy) {
    var binding = scope.binding();
    var context = FormSubmissionAuthorization.workflowContext();
    var starter = workflow.startForm(context, binding.definitionId(), binding.definitionVersion());
    FormSubmissionMapping.requireBinding(scope.form(), starter, policy);
    return workflow.automationTopology(
        context, binding.definitionId(), binding.definitionVersion());
  }

  /** Validates and saves an execution rule draft revision. */
  public long save(String app, String page, FormExecutionRule.Save command) {
    if (command == null || command.spec() == null) {
      throw invalid("Execution draft is required");
    }
    var scope = scope(app, page, command.binding(), ApplicationWorkbenchResources.EDIT_FORM);
    validate(scope, command.spec());
    return store.save(
        scope, actors.requireActor().actorId(), command.expectedRevision(), command.spec());
  }

  /** Validates and publishes the current execution rule draft as an immutable version. */
  public FormExecutionRule.Version publish(
      String app, String page, FormExecutionRule.Publish command) {
    if (command == null) {
      throw invalid("Execution publication is required");
    }
    var scope = scope(app, page, command.binding(), ApplicationWorkbenchResources.PUBLISH_FORM);
    var draft = store.requireDraft(scope, command.expectedRevision());
    validate(scope, draft);
    return store.publish(scope, actors.requireActor().actorId(), command.expectedRevision(), draft);
  }

  /** Simulates execution rule matching and outputs against a submission or sample record. */
  public FormExecutionRule.Preview preview(
      String app, String page, FormExecutionRule.DryRun command) {
    if (command == null
        || command.spec() == null
        || (command.submissionId() == null) == (command.sample() == null)) {
      throw invalid("Choose one submission snapshot or one manual sample for simulation");
    }
    var scope = scope(app, page, command.binding(), ApplicationWorkbenchResources.PUBLISH_FORM);
    var validated = validate(scope, command.spec());
    var form = scope.form();
    var policy = contexts.forForm(form).fieldPermissions();
    var sample = command.sample() != null;
    if (scope.binding().recordLifecycle() && !sample) {
      throw invalid("Record-triggered rules require manual sample data for simulation");
    }
    var data =
        sample
            ? new PreviewData(
                FormExecutionSample.record(form, command.sample(), policy), java.time.Instant.now())
            : submitted(scope, command.submissionId());
    if (command.spec().plan() != null) {
      return new FormExecutionRule.Preview(
          Action.NONE,
          true,
          Map.of(
              "steps",
              previewPlan(form, command.spec().plan(), data, validated.steps(), policy, sample)));
    }
    boolean matched =
        command.spec().action() != Action.NONE
            && FormExecutionRules.matches(
                validated.rule().condition(), form, data.record(), policy);
    return new FormExecutionRule.Preview(
        command.spec().action(),
        matched,
        matched
            ? previewInput(
                form,
                validated,
                data.record(),
                policy,
                data.decidedAt(),
                FormExecutionPlan.TriggerKind.APPROVED)
            : Map.of());
  }

  private record PreviewData(
      org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView record,
      java.time.Instant decidedAt) {}

  private PreviewData submitted(Scope scope, String submissionId) {
    if (!submissionId.matches("[0-9a-f]{64}")) {
      throw invalid("Invalid submission reference");
    }
    var actor = actors.requireActor();
    submissions.getOwned(submissionId, actor.tenantId(), actor.actorId());
    var snapshot = submissions.snapshot(submissionId, actor.tenantId());
    var form = scope.form();
    if (!form.pageId().equals(snapshot.view().pageId())
        || !form.applicationId().equals(snapshot.view().applicationId())
        || !form.formId().equals(snapshot.view().formId())
        || form.formVersion() != snapshot.view().formVersion()
        || !scope.binding().definitionId().equals(snapshot.view().definitionId())
        || scope.binding().definitionVersion() != snapshot.view().definitionVersion()) {
      throw invalid("The submission does not match this execution rule");
    }
    return new PreviewData(history.read(snapshot), snapshot.view().updatedAt());
  }

  private Map<String, Object> previewInput(
      PublishedApplicationForm form,
      Validation validated,
      org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView record,
      Map<String, String> policy,
      java.time.Instant decidedAt,
      FormExecutionPlan.TriggerKind decision) {
    if (validated.rule().receipt() != null) {
      var receiptPlan = validated.rule().receipt();
      var calendars = contexts.workCalendars(form.tenantId());
      if (receiptPlan.detail() != null && receiptPlan.detail().fanOut()) {
        var entries =
            FormApprovalMapping.createFanOut(
                receiptPlan,
                form,
                validated.target(),
                record,
                policy,
                decidedAt,
                decision,
                calendars);
        return Map.of(
            "fanOutRecords",
            entries.stream().map(FormApprovalMapping.FanOutEntry::values).toList());
      }
      return FormApprovalMapping.create(
          receiptPlan,
          form,
          validated.target(),
          record,
          policy,
          decidedAt,
          decision,
          calendars);
    }
    if (validated.rule().externalClient() != null) {
      return Map.of("clientId", validated.rule().externalClient());
    }
    return Map.of();
  }

  private Validation validate(Scope scope, Spec spec) {
    var form = scope.form();
    var policy = contexts.forForm(form);
    if (scope.binding().recordLifecycle()) {
      validateRecordLifecycleBinding(spec);
    } else {
      if (spec.plan() != null && spec.plan().hasRecordLifecycleRoot()) {
        throw invalid("Record lifecycle triggers require the record-triggered binding");
      }
      if (spec.plan() != null || spec.action() != Action.NONE) {
        validateWorkflow(spec.plan(), workflowNodes(scope, policy));
      }
    }
    var steps = new HashMap<String, Validation>();
    if (spec.plan() != null) {
      for (var step : spec.plan().steps()) {
        if (step.writeback() != null) {
          if (step.writeback().relatedTarget() != null) {
            var target =
                validateRelatedWriteback(
                    form, step.writeback(), policy.fieldPermissions());
            steps.put(step.key(), new Validation(null, target, Map.of()));
          } else {
            forms.requireAction(form, "records.edit");
            FormWritebackMapping.validate(form, step.writeback(), policy.fieldPermissions());
          }
        } else if (step.notification() != null) {
          FormNotificationExecutor.validate(form, step.notification(), policy.fieldPermissions());
        } else if (step.permissionChange() != null) {
          if (permissionChanges == null) {
            throw invalid("Permission automation is currently unavailable");
          }
          permissionChanges.requireAuthoringAuthority();
          permissionChanges.validate(form, step.permissionChange(), policy.fieldPermissions());
        } else if (step.schedule() != null) {
          if (schedules == null) {
            throw invalid("Unified scheduler automation is currently unavailable");
          }
          schedules.validate(form, step.schedule(), policy.fieldPermissions());
        } else if (step.attendance() != null) {
          if (attendanceActions == null) {
            throw invalid("Attendance automation is currently unavailable");
          }
          attendanceActions.validate(form, step.attendance(), policy.fieldPermissions());
        } else if (step.contacts() != null) {
          if (contactsSyncs == null) {
            throw invalid("Contacts synchronization automation is currently unavailable");
          }
          contactsSyncs.validate(form, step.contacts(), policy.fieldPermissions());
        } else {
          steps.put(step.key(), validateAction(scope, step.action(), policy.fieldPermissions()));
          if (step.action().action() == Action.REQUEST_EXTERNAL_RESULT) {
            FormExecutionOutputSchema.forStep(form, spec.plan(), step.key());
          }
        }
      }
    }
    var action = validateAction(scope, spec, policy.fieldPermissions());
    return new Validation(action.rule(), action.target(), Map.copyOf(steps));
  }

  static void validateRecordLifecycleBinding(Spec spec) {
    if (spec.action() != Action.NONE) {
      throw invalid("Record-triggered rules must be authored as an execution plan");
    }
    if (spec.plan() == null) {
      return;
    }
    if (spec.plan().hasWorkflowRoot()) {
      throw invalid(
          "Record-triggered rules only support record creation, update, submission, and schedule"
              + " triggers");
    }
    for (var step : spec.plan().steps()) {
      if (step.resumeNode() != null) {
        throw invalid("Record-triggered rules cannot resume workflow wait nodes");
      }
      if (step.action() != null && step.action().action() == Action.REQUEST_EXTERNAL_RESULT) {
        throw invalid("Record-triggered rules do not support external workflow callbacks");
      }
    }
  }

  static void validateWorkflow(FormExecutionPlan plan, WorkflowAutomationTopology topology) {
    var waits = new HashMap<String, String>();
    topology.waits().forEach(wait -> waits.put(wait.id(), wait.approvalNode()));
    var steps = plan == null ? List.<FormExecutionPlan.Step>of() : plan.steps();
    var byKey = steps.stream().collect(Collectors.toMap(FormExecutionPlan.Step::key, step -> step));
    var approvals =
        topology.approvals().stream()
            .map(WorkflowAutomationTopology.Node::id)
            .collect(Collectors.toSet());
    for (var step : steps) {
      if (step.trigger().kind() == FormExecutionPlan.TriggerKind.APPROVAL_NODE
          && !approvals.contains(step.trigger().reference())) {
        throw invalid("The selected approval node is outside the published workflow");
      }
      if (step.resumeNode() != null
          && !waitApproval(step, byKey).equals(waits.remove(step.resumeNode()))) {
        throw invalid("The selected wait must follow this step's approval node");
      }
    }
    if (!waits.isEmpty()) {
      throw invalid("Each business wait needs a successful execution step");
    }
  }

  private static String waitApproval(
      FormExecutionPlan.Step step, Map<String, FormExecutionPlan.Step> byKey) {
    while (true) {
      var condition = stepCondition(step);
      if (condition != null || step.trigger().kind() == FormExecutionPlan.TriggerKind.STEP_FAILED) {
        throw invalid("A workflow wait needs an unconditional chain of successful steps");
      }
      if (!step.trigger().receipt()) {
        return step.trigger().reference();
      }
      step = byKey.get(step.trigger().reference());
    }
  }

  private static org.simplepoint.plugin.app.form.api.model.FormCondition stepCondition(
      FormExecutionPlan.Step step) {
    if (step.writeback() != null) {
      return step.writeback().condition();
    }
    if (step.notification() != null) {
      return step.notification().condition();
    }
    if (step.permissionChange() != null) {
      return step.permissionChange().condition();
    }
    if (step.schedule() != null) {
      return step.schedule().condition();
    }
    if (step.attendance() != null) {
      return step.attendance().condition();
    }
    if (step.contacts() != null) {
      return step.contacts().condition();
    }
    return step.action().condition();
  }

  private Validation validateAction(Scope scope, Spec spec, Map<String, String> policy) {
    var form = scope.form();
    var rule = FormExecutionRules.compile(scope, spec, 1);
    if (rule.condition() != null) {
      FormDocumentValidator.validateRelationCondition(
          rule.condition(),
          form.document().fields().stream().filter(FormExecutionRules::conditionField).toList());
      FormExecutionRules.fieldIds(rule.condition())
          .forEach(
              id ->
                  requireReadableCondition(
                      form.document().fields(), form.physicalModelId(), id, policy));
    }
    if (rule.externalClient() != null) {
      external.grant(form, rule.externalClient());
    }
    var target = rule.receipt() == null ? null : validateReceipt(form, rule.receipt(), policy);
    return new Validation(rule, target, Map.of());
  }

  private List<PlanPreview> previewPlan(
      PublishedApplicationForm form,
      FormExecutionPlan plan,
      PreviewData data,
      Map<String, Validation> actions,
      Map<String, String> policy,
      boolean sample) {
    var record = data.record();
    var previews = new ArrayList<PlanPreview>();
    var matches =
        plan.steps().stream()
            .collect(
                Collectors.toMap(
                    FormExecutionPlan.Step::key,
                    step ->
                        FormExecutionRules.matches(stepCondition(step), form, record, policy)));
    var byKey =
        plan.steps().stream().collect(Collectors.toMap(FormExecutionPlan.Step::key, step -> step));
    var actorId = actors.requireActor().actorId();
    for (var step : plan.steps()) {
      var trigger = step.trigger();
      boolean matched = matches.get(step.key());
      String skippedBy = skippedPredecessor(step, byKey, matches);
      List<FormWritebackMapping.Change> changes = List.of();
      var decision =
          trigger.kind() == FormExecutionPlan.TriggerKind.APPROVAL_NODE
              ? FormExecutionPlan.TriggerKind.APPROVED
              : trigger.kind();
      var signal =
          new FormExecutionPlanJournal.Signal(
              "preview", decision, data.decidedAt(), null, null);
      if (matched && step.writeback() != null && !trigger.receipt()) {
        var calendars = contexts.workCalendars(form.tenantId());
        if (step.writeback().relatedTarget() != null) {
          var targetForm = actions.get(step.key()).target();
          var targetPolicy = contexts.forForm(targetForm).fieldPermissions();
          changes =
              FormWritebackMapping.previewRelatedChanges(
                  form,
                  targetForm,
                  step.writeback(),
                  record,
                  signal,
                  policy,
                  targetPolicy,
                  calendars);
        } else {
          changes =
              FormWritebackMapping.changes(
                  form, step.writeback(), record, signal, policy, calendars);
        }
      }
      Map<String, Object> input = null;
      if (matched && !trigger.receipt()) {
        if (step.notification() != null) {
          input =
              FormNotificationExecutor.preview(
                  form, step.notification(), record, signal, actorId, policy);
        } else if (step.permissionChange() != null && permissionChanges != null) {
          input =
              permissionChanges.preview(
                  form, step.permissionChange(), record, actorId, policy);
        } else if (step.schedule() != null && schedules != null) {
          input = schedules.preview(form, step.schedule(), record, actorId, policy);
        } else if (step.attendance() != null && attendanceActions != null) {
          input = attendanceActions.preview(form, step.attendance(), record, actorId, policy);
        } else if (step.contacts() != null && contactsSyncs != null) {
          input = contactsSyncs.preview(form, step.contacts(), record, actorId, policy);
        } else if (sample && step.action() != null) {
          input =
              previewInput(
                  form, actions.get(step.key()), record, policy, data.decidedAt(), decision);
        }
      }
      previews.add(
          new PlanPreview(
              step.key(),
              step.label(),
              trigger,
              matched,
              skippedBy,
              step.writeback() == null ? List.of() : step.writeback().assignments(),
              changes,
              input));
    }
    return List.copyOf(previews);
  }

  /**
   * A skipped step emits neither a success nor a failure receipt. Plans already guarantee an
   * acyclic graph.
   */
  static String skippedPredecessor(
      FormExecutionPlan.Step step,
      Map<String, FormExecutionPlan.Step> byKey,
      Map<String, Boolean> matches) {
    while (step.trigger().receipt()) {
      step = byKey.get(step.trigger().reference());
      if (!matches.get(step.key())) {
        return step.key();
      }
    }
    return null;
  }

  private record PlanPreview(
      String step,
      String label,
      FormExecutionPlan.Trigger trigger,
      boolean matched,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          String skippedBy,
      List<FormExecutionPlan.Assignment> assignments,
      List<FormWritebackMapping.Change> changes,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          Map<String, Object> input) {}

  private PublishedApplicationForm validateRelatedWriteback(
      PublishedApplicationForm source,
      FormExecutionPlan.Writeback writeback,
      Map<String, String> sourcePolicy) {
    RelatedTarget related = writeback.relatedTarget();
    String relationDetailId = related.relationSourceDetailId();
    var relation =
        source.document().relations().stream()
            .filter(
                candidate ->
                    !candidate.retired()
                        && candidate.relationId().equals(related.relationId())
                        && candidate.sourceField() != null
                        && java.util.Objects.equals(
                            relationDetailId, candidate.sourceField().detailId())
                        && related.sourceFieldId().equals(candidate.sourceField().fieldId()))
            .findFirst()
            .orElseThrow(
                () -> invalid("The selected related writeback relation is unavailable"));
    requireReadableReference(source, relationDetailId, related.sourceFieldId(), sourcePolicy);
    var target = relations.resolve(source, relation.relationId()).target();
    if (!related.targetApplicationId().equals(target.applicationId())
        || !related.targetPageId().equals(target.pageId())
        || !related.targetFormId().equals(target.formId())
        || related.targetFormVersion() != target.formVersion()) {
      throw FormExecutionRuleStore.changed();
    }
    forms.requireAction(target, "records.edit");
    var targetPolicy = contexts.forForm(target).fieldPermissions();
    FormWritebackMapping.validateRelated(source, target, writeback, sourcePolicy, targetPolicy);
    return target;
  }

  private PublishedApplicationForm validateReceipt(
      PublishedApplicationForm source, ReceiptPlan plan, Map<String, String> sourcePolicy) {
    if (!source.applicationId().equals(plan.targetApplicationId())) {
      applications.requireApplication(source.tenantId(), plan.targetApplicationId());
    }
    var target = forms.resolve(plan.targetApplicationId(), plan.targetPageId());
    if (!target.formId().equals(plan.targetFormId())
        || target.formVersion() != plan.targetFormVersion()) {
      throw FormExecutionRuleStore.changed();
    }
    forms.requireAction(target, "records.create");
    var targetPolicy = contexts.forForm(target).fieldPermissions();
    validateReceiptBindings(source, target, plan, sourcePolicy, targetPolicy);
    return target;
  }

  static void validateReceiptBindings(
      PublishedApplicationForm source,
      PublishedApplicationForm target,
      ReceiptPlan plan,
      Map<String, String> sourcePolicy,
      Map<String, String> targetPolicy) {
    if (plan.sourceRecordField() != null) {
      requireWritableReceipt(
          target.document().fields(),
          target.physicalModelId(),
          plan.sourceRecordField(),
          targetPolicy);
      FormApprovalMapping.requireSourceRecordTarget(source, target, plan.sourceRecordField());
    }
    validateMap(
        plan.fields(),
        source,
        null,
        source.document().fields(),
        source.physicalModelId(),
        sourcePolicy,
        target,
        null,
        target.document().fields(),
        target.physicalModelId(),
        targetPolicy);
    for (var constant : plan.constants().entrySet()) {
      var targetField =
          requireWritable(
              target.document().fields(),
              target.physicalModelId(),
              constant.getKey(),
              targetPolicy);
      Object resolved = FormWritebackMapping.constant(constant.getValue(), targetField);
      if (resolved != null
          && !targetField.choices().isEmpty()
          && targetField.choices().stream()
              .noneMatch(choice -> choice.value().equals(String.valueOf(resolved)))) {
        throw invalid("Downstream constant value must match an authored field choice");
      }
    }
    for (var valueField : plan.valueFields().entrySet()) {
      validateReceiptValue(
          source,
          sourcePolicy,
          target,
          null,
          target.document().fields(),
          target.physicalModelId(),
          targetPolicy,
          valueField.getKey(),
          valueField.getValue());
    }
    if (!plan.detailRowTemplates().isEmpty()) {
      if (plan.detail() != null) {
        throw invalid("Detail row templates cannot be combined with source detail mapping");
      }
      var sourceConditionFields =
          source.document().fields().stream().filter(FormExecutionRules::conditionField).toList();
      for (var template : plan.detailRowTemplates()) {
        var targetDetail = FormApprovalMapping.detail(target, template.targetDetailId());
        String targetDetailModel =
            FormDetailRecordCoordinator.reference(target, targetDetail.detailId())
                .physicalModelId();
        if (template.when() != null) {
          FormDocumentValidator.validateRelationCondition(template.when(), sourceConditionFields);
          for (String fieldId : FormExecutionRules.fieldIds(template.when())) {
            requireReadableCondition(
                source.document().fields(), source.physicalModelId(), fieldId, sourcePolicy);
          }
        }
        for (var entry : template.fields().entrySet()) {
          validateReceiptValue(
              source,
              sourcePolicy,
              target,
              targetDetail.detailId(),
              targetDetail.fields(),
              targetDetailModel,
              targetPolicy,
              entry.getKey(),
              entry.getValue());
        }
      }
    }
    if (plan.detail() == null) {
      return;
    }
    var sourceDetail = FormApprovalMapping.detail(source, plan.detail().sourceId());
    String from =
        FormDetailRecordCoordinator.reference(source, sourceDetail.detailId()).physicalModelId();
    if (plan.detail().fanOut()) {
      if (plan.detail().sourceRowField() != null) {
        FormApprovalMapping.requireRecordIdTarget(
            requireWritable(
                target.document().fields(),
                target.physicalModelId(),
                plan.detail().sourceRowField(),
                targetPolicy));
      }
      validateMap(
          plan.detail().fields(),
          source,
          sourceDetail.detailId(),
          sourceDetail.fields(),
          from,
          sourcePolicy,
          target,
          null,
          target.document().fields(),
          target.physicalModelId(),
          targetPolicy);
      return;
    }
    var targetDetail = FormApprovalMapping.detail(target, plan.detail().targetId());
    String to =
        FormDetailRecordCoordinator.reference(target, targetDetail.detailId()).physicalModelId();
    FormApprovalMapping.requireRecordIdTarget(
        requireWritable(targetDetail.fields(), to, plan.detail().sourceRowField(), targetPolicy));
    validateMap(
        plan.detail().fields(),
        source,
        sourceDetail.detailId(),
        sourceDetail.fields(),
        from,
        sourcePolicy,
        target,
        targetDetail.detailId(),
        targetDetail.fields(),
        to,
        targetPolicy);
  }

  private static void validateReceiptValue(
      PublishedApplicationForm source,
      Map<String, String> sourcePolicy,
      PublishedApplicationForm target,
      @org.jspecify.annotations.Nullable String targetDetailId,
      List<FormFieldDefinition> targetFields,
      String targetModelId,
      Map<String, String> targetPolicy,
      String targetFieldId,
      FormExecutionPlan.Value value) {
    switch (value.source()) {
      case CONSTANT -> {
        var targetField = requireWritable(targetFields, targetModelId, targetFieldId, targetPolicy);
        Object resolved = FormWritebackMapping.constant(value.constant(), targetField);
        if (resolved != null
            && !targetField.choices().isEmpty()
            && targetField.choices().stream()
                .noneMatch(
                    choice ->
                        FormChoiceValues.canonical(targetField.type(), choice.value())
                            .equals(FormChoiceValues.canonical(targetField.type(), resolved)))) {
          throw invalid("Downstream constant value must match an authored field choice");
        }
      }
      case SNAPSHOT -> {
        var snap = value.snapshot();
        if (snap.detailId() != null) {
          throw invalid("Receipt snapshot value must reference a main source field");
        }
        var sourceField =
            requireReadableReceipt(
                source.document().fields(), source.physicalModelId(), snap.fieldId(), sourcePolicy);
        var targetField =
            requireWritableReceipt(targetFields, targetModelId, targetFieldId, targetPolicy);
        FormApprovalMapping.requireCompatibleReference(
            source, null, sourceField, target, targetDetailId, targetField);
        if (!FormExecutionFields.assignable(sourceField, targetField)) {
          throw invalid("Execution field mappings must preserve type, length and precision");
        }
      }
      case DECIDED_AT -> {
        var targetField = requireWritable(targetFields, targetModelId, targetFieldId, targetPolicy);
        FormApprovalMapping.requireTimeTarget(targetField);
      }
      case DECISION -> {
        var targetField = requireWritable(targetFields, targetModelId, targetFieldId, targetPolicy);
        FormApprovalMapping.requireTextTarget(targetField);
      }
      case CALCULATION -> {
        requireWritable(targetFields, targetModelId, targetFieldId, targetPolicy);
        var compiled =
            FormApprovalMapping.compileFormula(
                value.calculation().expression(),
                java.time.Instant.EPOCH,
                org.simplepoint.calculation.WorkCalendarLookup.DEFAULT);
        for (String ref : compiled.references()) {
          var refTarget = FormApprovalMapping.receiptReference(ref);
          if (refTarget.detailId() == null) {
            requireReadableReceipt(
                source.document().fields(),
                source.physicalModelId(),
                refTarget.fieldId(),
                sourcePolicy);
          } else {
            var sourceDetail = FormApprovalMapping.detail(source, refTarget.detailId());
            String detailModel =
                FormDetailRecordCoordinator.reference(source, sourceDetail.detailId())
                    .physicalModelId();
            requireReadableReceipt(
                sourceDetail.fields(), detailModel, refTarget.fieldId(), sourcePolicy);
          }
        }
      }
      case RECEIPT ->
          throw invalid("Receipt value source is not supported for receipt creation");
      default -> throw invalid("Unsupported receipt value source");
    }
  }

  private static void validateMap(
      Map<String, String> mapping,
      PublishedApplicationForm sourceForm,
      String sourceDetailId,
      List<FormFieldDefinition> from,
      String sourceModel,
      Map<String, String> sourcePolicy,
      PublishedApplicationForm targetForm,
      String targetDetailId,
      List<FormFieldDefinition> to,
      String targetModel,
      Map<String, String> targetPolicy) {
    mapping.forEach(
        (source, target) -> {
          var input = requireReadableReceipt(from, sourceModel, source, sourcePolicy);
          var output = requireWritableReceipt(to, targetModel, target, targetPolicy);
          FormApprovalMapping.requireCompatibleReference(
              sourceForm, sourceDetailId, input, targetForm, targetDetailId, output);
          if (!FormExecutionFields.assignable(input, output)) {
            throw invalid("Execution field mappings must preserve type, length and precision");
          }
        });
  }

  private Scope scope(String app, String page, Binding binding, String permission) {
    if (binding == null) {
      throw invalid("An execution rule binding is required");
    }
    var form = authorized(app, page, permission);
    if (form.formVersion() != binding.formVersion()) {
      throw FormExecutionRuleStore.changed();
    }
    return new Scope(form, binding);
  }

  private PublishedApplicationForm authorized(String app, String page, String permission) {
    var context = AuthorizationContextHolder.getContext();
    if (context == null
        || context.getScopeType() != AuthorizationScopeType.TENANT
        || context.getResources() == null
        || !context
            .getResources()
            .containsAll(List.of(ApplicationWorkbenchResources.VIEW, permission))) {
      throw denied();
    }
    applications.requireApplication(actors.requireActor().tenantId(), app);
    return forms.resolve(app, page);
  }

  static FormFieldDefinition requireReadable(
      List<FormFieldDefinition> fields, String model, String id, Map<String, String> policy) {
    var field = FormApprovalMapping.field(fields, id);
    if (!FormExecutionFields.readable(
        RecordPermissionModel.access(policy, model, id, field.storageCode()))) {
      throw denied();
    }
    return field;
  }

  static FormFieldDefinition requireReadableCondition(
      List<FormFieldDefinition> fields, String model, String id, Map<String, String> policy) {
    var field = FormApprovalMapping.receiptField(fields, id);
    if (!FormExecutionFields.readable(
        RecordPermissionModel.access(policy, model, id, field.storageCode()))) {
      throw denied();
    }
    return field;
  }

  static void requireReadableReference(
      PublishedApplicationForm form, String id, Map<String, String> policy) {
    requireReadableReference(form, null, id, policy);
  }

  static void requireReadableReference(
      PublishedApplicationForm form, String detailId, String id, Map<String, String> policy) {
    var field = FormApprovalMapping.referenceField(form, detailId, id);
    String modelId =
        detailId == null
            ? form.physicalModelId()
            : FormDetailRecordCoordinator.reference(form, detailId).physicalModelId();
    if (!FormExecutionFields.readable(
        RecordPermissionModel.access(policy, modelId, id, field.storageCode()))) {
      throw denied();
    }
  }

  static FormFieldDefinition requireWritable(
      List<FormFieldDefinition> fields, String model, String id, Map<String, String> policy) {
    var field = FormApprovalMapping.field(fields, id);
    if (!FormExecutionFields.writable(
        field, RecordPermissionModel.access(policy, model, id, field.storageCode()))) {
      throw denied();
    }
    return field;
  }

  static FormFieldDefinition requireReadableReceipt(
      List<FormFieldDefinition> fields, String model, String id, Map<String, String> policy) {
    var field = FormApprovalMapping.receiptField(fields, id);
    if (!FormExecutionFields.readable(
        RecordPermissionModel.access(policy, model, id, field.storageCode()))) {
      throw denied();
    }
    return field;
  }

  static FormFieldDefinition requireWritableReceipt(
      List<FormFieldDefinition> fields, String model, String id, Map<String, String> policy) {
    var field = FormApprovalMapping.receiptField(fields, id);
    if (!FormExecutionFields.writable(
        field, RecordPermissionModel.access(policy, model, id, field.storageCode()))) {
      throw denied();
    }
    return field;
  }

  private static ApplicationFormException denied() {
    return new ApplicationFormException(
        ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
        "The requested execution rule or field is outside the current policy");
  }

  private static ApplicationFormException invalid(String message) {
    return FormApprovalMapping.invalid(message);
  }

  private record Validation(
      PublishedRule rule, PublishedApplicationForm target, Map<String, Validation> steps) {}
}
