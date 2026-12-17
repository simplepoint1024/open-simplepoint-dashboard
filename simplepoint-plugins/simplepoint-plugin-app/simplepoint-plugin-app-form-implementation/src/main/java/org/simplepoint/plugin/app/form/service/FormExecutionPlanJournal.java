package org.simplepoint.plugin.app.form.service;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.events.api.EventPublisher;
import org.simplepoint.plugin.app.form.api.event.FormExternalActionEvents.Report;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Step;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.entity.ApplicationFormSubmissionEntity;
import org.simplepoint.plugin.app.form.entity.FormApprovalExecution;
import org.simplepoint.plugin.workflow.api.event.WorkflowFormActionEvents;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Delivers each configured operation once per authenticated root occurrence. */
@Component
class FormExecutionPlanJournal {
  static final String WRITEBACK = "UPDATE_ORIGINAL";
  private static final Set<String> FAILURE = Set.of("REJECTED", "CANCELLED");

  private final EntityManager entities;
  private final FormSubmissionCodec codec;
  private final Clock clock;
  private final @org.jspecify.annotations.Nullable EventPublisher events;

  FormExecutionPlanJournal(
      EntityManager entities,
      FormSubmissionCodec codec,
      Clock clock,
      @org.jspecify.annotations.Nullable EventPublisher events) {
    this.entities = entities;
    this.codec = codec;
    this.clock = clock;
    this.events = events;
  }

  void workflow(
      ApplicationFormSubmissionEntity row,
      AcceptedFormSubmission accepted,
      TriggerKind kind,
      String node,
      String occurrence,
      String instance,
      Instant decidedAt,
      Map<String, String> waits) {
    var plan = accepted.executionPlan();
    if (plan == null) {
      return;
    }
    var decision = kind == TriggerKind.APPROVAL_NODE ? TriggerKind.APPROVED : kind;
    var signal = new Signal(occurrence, decision, decidedAt, instance, waits, null);
    for (Step step : plan.steps()) {
      if (step.trigger().kind() == kind
          && java.util.Objects.equals(step.trigger().reference(), node)) {
        enqueue(accepted, row.getId(), step, signal);
      }
    }
  }

  void advance(FormApprovalExecution row) {
    if (row.getPlanStep() == null) {
      return;
    }
    TriggerKind trigger;
    if ("SUCCEEDED".equals(row.getState())) {
      trigger = TriggerKind.STEP_SUCCEEDED;
    } else if (FAILURE.contains(row.getState())) {
      trigger = TriggerKind.STEP_FAILED;
    } else {
      return;
    }

    var submission = entities.find(ApplicationFormSubmissionEntity.class, row.getSubmissionId());
    if (submission == null || !row.getTenantId().equals(submission.getTenantId())) {
      throw FormApprovalMapping.invalid("Execution step lost its submission binding");
    }
    var accepted = codec.read(submission.getIntentJson(), AcceptedFormSubmission.class);
    var plan = accepted.executionPlan();
    var completed = requireStep(plan, row.getPlanStep());
    var source = codec.read(row.getTriggerJson(), Signal.class);
    var outputs =
        row.getExternalOutputJson() == null
            ? Map.<String, FormValue>of()
            : codec.read(row.getExternalOutputJson(), ExternalOutputs.class).values();
    var receipt =
        new Receipt(
            row.getId(),
            row.getResultRecordId(),
            row.getState(),
            row.getErrorCode(),
            row.getCompletedAt(),
            outputs);
    for (Step step : plan.steps()) {
      if (step.trigger().kind() == trigger
          && row.getPlanStep().equals(step.trigger().reference())) {
        enqueue(accepted, row.getSubmissionId(), step, source.withReceipt(receipt));
      }
    }
    var node = completed.resumeNode();
    var token = node == null ? null : source.waits().get(node);
    if (events != null && token != null && trigger == TriggerKind.STEP_SUCCEEDED) {
      events.publish(
          WorkflowFormActionEvents.resume(
              row.getTenantId(),
              row.getSubmissionId(),
              submission.getDefinitionVersion(),
              row.getId(),
              new WorkflowFormActionEvents.Wait(source.instance(), node, token),
              row.getCompletedAt()));
    }
  }

  @Transactional(readOnly = true)
  public Map<String, Map<String, FormValueKind>> externalOutputTypes(
      String tenant, String operation) {
    var row = entities.find(FormApprovalExecution.class, operation);
    if (row == null || !tenant.equals(row.getTenantId()) || row.getPlanStep() == null) {
      return Map.of();
    }
    var accepted = accepted(row);
    return FormExecutionOutputSchema.types(
        FormExecutionOutputSchema.forStep(
            accepted.form(), accepted.executionPlan(), row.getPlanStep()));
  }

  void recordOutputs(FormApprovalExecution row, Report report) {
    if (row.getPlanStep() == null) {
      if (!report.outputs().isEmpty()) {
        throw FormApprovalMapping.invalid("External action has no output contract");
      }
      return;
    }
    var accepted = accepted(row);
    var expected =
        FormExecutionOutputSchema.forStep(
                accepted.form(), accepted.executionPlan(), row.getPlanStep())
            .getOrDefault(report.status().name(), Map.of());
    FormExecutionOutputSchema.validate(accepted.form(), expected, report);
    if (!report.outputs().isEmpty()) {
      row.setExternalOutputJson(codec.write(new ExternalOutputs(report.outputs())));
    }
  }

  private AcceptedFormSubmission accepted(FormApprovalExecution row) {
    var submission = entities.find(ApplicationFormSubmissionEntity.class, row.getSubmissionId());
    if (submission == null || !row.getTenantId().equals(submission.getTenantId())) {
      throw FormApprovalMapping.invalid("Execution step lost its submission binding");
    }
    return codec.read(submission.getIntentJson(), AcceptedFormSubmission.class);
  }

  private void enqueue(
      AcceptedFormSubmission accepted, String submission, Step step, Signal signal) {
    var tenant = accepted.form().tenantId();
    var id =
        codec.fingerprint(
            List.of(
                "app.form.execution-step",
                tenant,
                submission,
                accepted.publishedExecutionVersion(),
                step.key(),
                signal.occurrence()));
    if (entities.find(FormApprovalExecution.class, id) != null) {
      return;
    }
    var row = new FormApprovalExecution();
    row.setId(id);
    row.setTenantId(tenant);
    row.setSubmissionId(submission);
    row.setKind(
        step.action() != null
            ? FormApprovalExecutionJournal.kind(step.action().action())
            : WRITEBACK);
    row.setPlanStep(step.key());
    row.setTriggerJson(codec.write(signal));
    row.setTriggeredAt(clock.instant());
    row.setState("PENDING");
    row.setNextAttemptAt(clock.instant());
    entities.persist(row);
  }

  static Step requireStep(FormExecutionPlan plan, String key) {
    if (plan != null) {
      for (Step step : plan.steps()) {
        if (step.key().equals(key)) {
          return step;
        }
      }
    }
    throw FormApprovalMapping.invalid("Unknown approved execution step");
  }

  /** Reuses only causal predecessors of this operation targeting the same record as a baseline. */
  @Transactional(readOnly = true)
  public PriorWrites priorWrites(FormApprovalExecutionJournal.Work work) {
    return priorWrites(work, null);
  }

  /** Reuses only causal predecessors of this operation targeting the given record ID. */
  @Transactional(readOnly = true)
  public PriorWrites priorWrites(FormApprovalExecutionJournal.Work work, String targetRecordId) {
    var changes = new ArrayDeque<List<FormWritebackMapping.Change>>();
    var seen = new java.util.HashSet<String>();
    Long version = null;
    var source = work.signal();
    while (source.receipt() != null) {
      if (!seen.add(source.receipt().operationId()) || seen.size() > FormExecutionPlan.MAX_STEPS) {
        throw FormApprovalMapping.invalid("The execution receipt chain is inconsistent");
      }
      var parent = entities.find(FormApprovalExecution.class, source.receipt().operationId());
      if (parent == null
          || !work.tenant().equals(parent.getTenantId())
          || !work.submission().equals(parent.getSubmissionId())
          || parent.getTriggerJson() == null) {
        throw FormApprovalMapping.invalid(
            "An execution predecessor does not match the original submission");
      }
      var parentSignal = codec.read(parent.getTriggerJson(), Signal.class);
      if (!work.signal().occurrence().equals(parentSignal.occurrence())) {
        throw FormApprovalMapping.invalid("An execution predecessor has a different trigger");
      }
      if (parent.getWritebackJson() != null
          && (targetRecordId == null || targetRecordId.equals(parent.getResultRecordId()))) {
        var written = codec.read(parent.getWritebackJson(), WritebackReceipt.class);
        if (!written.changes().isEmpty()) {
          if (version == null) {
            version = written.version();
          }
          changes.addFirst(written.changes());
        }
      }
      source = parentSignal;
    }
    var ordered = new ArrayList<FormWritebackMapping.Change>();
    changes.forEach(ordered::addAll);
    return new PriorWrites(version, List.copyOf(ordered));
  }

  record Signal(
      String occurrence,
      TriggerKind decision,
      Instant decidedAt,
      String instance,
      Map<String, String> waits,
      Receipt receipt) {
    Signal(
        String occurrence,
        TriggerKind decision,
        Instant decidedAt,
        String instance,
        Receipt receipt) {
      this(occurrence, decision, decidedAt, instance, Map.of(), receipt);
    }

    Signal withReceipt(Receipt result) {
      return new Signal(occurrence, decision, decidedAt, instance, waits, result);
    }
  }

  record Receipt(
      String operationId,
      String recordId,
      String result,
      String reason,
      Instant completedAt,
      Map<String, FormValue> outputs) {}

  record ExternalOutputs(Map<String, FormValue> values) {}

  record WritebackReceipt(long version, List<FormWritebackMapping.Change> changes) {}

  record PriorWrites(Long version, List<FormWritebackMapping.Change> changes) {}
}
