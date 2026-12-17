package org.simplepoint.plugin.app.form.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.simplepoint.events.api.EventPublisher;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormSubmissionView;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Kind;
import org.simplepoint.plugin.app.form.entity.ApplicationFormEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormSubmissionEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationRemovedSubmissionEntity;
import org.simplepoint.plugin.app.form.service.FormInvoiceLifecycleCoordinator.SettlementTarget;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents.Outcome;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Short control-plane transactions; remote DNA/Workflow calls never hold this database lock. */
@Service
@Transactional(propagation = Propagation.REQUIRES_NEW)
public class FormSubmissionJournal {
  /** Recoverable journal step used when terminal workflow invoice settlement needs retry. */
  public static final String STEP_SETTLEMENT_RETRY = "SETTLEMENT_RETRY";

  private final EntityManager entityManager;
  private final FormSubmissionCodec codec;
  private final Clock clock;
  private final EventPublisher events;
  private final FormApprovalExecutionJournal approvals;
  private final FormExecutionRuleStore rules;
  private final FormEventSubscriptionStore integrations;

  /** Creates the coordinator with explicit persistence, policy and service dependencies. */
  public FormSubmissionJournal(
      EntityManager entityManager,
      FormSubmissionCodec codec,
      Clock clock,
      @Nullable EventPublisher events,
      FormApprovalExecutionJournal approvals,
      FormExecutionRuleStore rules,
      FormEventSubscriptionStore integrations) {
    this.entityManager = entityManager;
    this.codec = codec;
    this.clock = clock;
    this.events = events;
    this.approvals = approvals;
    this.rules = rules;
    this.integrations = integrations;
  }

  /** Serializes acceptance on the stable form identity, before any external side effect. */
  public ApplicationFormSubmissionView accept(
      String id, String fingerprint, AcceptedFormSubmission accepted) {
    var form = accepted.form();
    if (events == null) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RUNTIME_UNAVAILABLE, "Reliable workflow events are unavailable");
    }
    var owner =
        entityManager.find(
            ApplicationFormEntity.class, form.formId(), LockModeType.PESSIMISTIC_WRITE);
    if (owner == null || !owner.getTenantId().equals(form.tenantId())) {
      throw conflict("Form is unavailable");
    }
    var existing = entityManager.find(ApplicationFormSubmissionEntity.class, id);
    if (existing != null) {
      return checked(existing, form.tenantId(), accepted.dataAuthority().actorId(), fingerprint);
    }
    requireNotRemoved(id, form.tenantId());
    if (accepted.command().previousSubmissionId() != null) {
      requireNotRemoved(accepted.command().previousSubmissionId(), form.tenantId());
    }
    FormResourceLifecycleGuard.requireAvailable(entityManager, form.tenantId(), form.pageId());
    var row = new ApplicationFormSubmissionEntity();
    row.setId(id);
    row.setTenantId(form.tenantId());
    row.setApplicationId(form.applicationId());
    row.setPageId(form.pageId());
    row.setFormId(form.formId());
    row.setFormVersion(form.formVersion());
    row.setActorId(accepted.dataAuthority().actorId());
    row.setRequestFingerprint(fingerprint);
    var frozen = rules.freeze(accepted);
    row.setIntentJson(codec.write(frozen));
    row.setExecutionPlan(frozen.executionPlan() != null);
    row.setTitle(accepted.command().title());
    row.setDefinitionId(accepted.command().definitionId());
    row.setDefinitionVersion(accepted.command().definitionVersion());
    row.setPreviousSubmissionId(accepted.command().previousSubmissionId());
    row.setRecordId(accepted.command().recordId());
    row.setRecordVersion(accepted.command().expectedVersion());
    row.setStatus("ACCEPTED");
    row.setStep("PREPARED");
    row.setCreatedAt(clock.instant());
    row.setUpdatedAt(clock.instant());
    row.setNextAttemptAt(clock.instant());
    entityManager.persist(row);
    entityManager.flush();
    return view(row);
  }

  /** Finds an accepted intent only when tenant, actor and request fingerprint match. */
  public ApplicationFormSubmissionView findExact(
      String id, String tenant, String actor, String fingerprint) {
    var row = entityManager.find(ApplicationFormSubmissionEntity.class, id);
    if (row != null) {
      return checked(row, tenant, actor, fingerprint);
    }
    requireNotRemoved(id, tenant);
    return null;
  }

  private void requireNotRemoved(String id, String tenant) {
    var receipt = entityManager.find(ApplicationRemovedSubmissionEntity.class, id);
    if (receipt != null && tenant.equals(receipt.getTenantId())) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_NOT_FOUND, "Submission is unavailable");
    }
  }

  /** Returns bounded submission metadata only to its original tenant and actor. */
  public ApplicationFormSubmissionView getOwned(String id, String tenant, String actor) {
    var row = entityManager.find(ApplicationFormSubmissionEntity.class, id);
    if (row == null || !row.getTenantId().equals(tenant) || !row.getActorId().equals(actor)) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_NOT_FOUND, "Submission is unavailable");
    }
    return view(row);
  }

  /** Related status reads retain the accepted scope as well as the original tenant and actor. */
  public ApplicationFormSubmissionView getOwnedRelated(
      String id,
      String tenant,
      String actor,
      org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordScope scope) {
    var result = getOwned(id, tenant, actor);
    var row = entityManager.find(ApplicationFormSubmissionEntity.class, id);
    var accepted = codec.read(row.getIntentJson(), AcceptedFormSubmission.class);
    if (scope == null || !scope.equals(accepted.relatedScope())) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_NOT_FOUND, "Submission is unavailable");
    }
    return result;
  }

  /**
   * Internal loader; the caller must first establish workflow participation or original-submitter
   * ownership.
   */
  public Snapshot snapshot(String id, String tenant) {
    var row = entityManager.find(ApplicationFormSubmissionEntity.class, id);
    if (row == null || !row.getTenantId().equals(tenant) || row.getSnapshotJson() == null) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_NOT_FOUND, "Submission snapshot is unavailable");
    }
    return new Snapshot(
        view(row),
        codec.read(row.getIntentJson(), AcceptedFormSubmission.class),
        codec.read(row.getSnapshotJson(), ApplicationFormRecordView.class));
  }

  /** A committed or still recoverable later intent fences field-level merges on a newer version. */
  @Transactional(readOnly = true)
  public void requireCurrentAttempt(Snapshot snapshot) {
    var newer =
        entityManager
            .createQuery(
                """
        select s.id from ApplicationFormSubmissionEntity s where s.tenantId = :tenant
          and s.formId = :form and s.recordId = :record and s.id <> :submission
          and (s.recordVersion > :version
            or (s.recordVersion = :version and s.snapshotJson is null and s.status <> 'FAILED'))
        """,
                String.class)
            .setParameter("tenant", snapshot.accepted().form().tenantId())
            .setParameter("form", snapshot.accepted().form().formId())
            .setParameter("record", snapshot.record().id())
            .setParameter("submission", snapshot.view().id())
            .setParameter("version", snapshot.record().version())
            .setMaxResults(1)
            .getResultList();
    if (!newer.isEmpty()) {
      throw conflict("A later approval attempt is already bound to this record");
    }
  }

  /** Claims at most one bounded operation. A crashed worker is replaced after its lease expires. */
  public Work claim(String id) {
    var row =
        entityManager.find(
            ApplicationFormSubmissionEntity.class, id, LockModeType.PESSIMISTIC_WRITE);
    Instant now = clock.instant();
    if (row == null
        || "TERMINAL".equals(row.getStep())
        || "ATTENTION".equals(row.getStatus())
        || "STARTED".equals(row.getStep()) && !"RETRY".equals(row.getStatus())
        || row.getNextAttemptAt().isAfter(now)
        || row.getLeaseUntil() != null && row.getLeaseUntil().isAfter(now)) {
      return null;
    }
    row.setExecutionToken(UUID.randomUUID().toString());
    row.setLeaseUntil(now.plusSeconds(90));
    row.setAttempt(row.getAttempt() + 1);
    row.setStatus("PROCESSING");
    row.setUpdatedAt(now);
    return new Work(
        row.getId(),
        row.getExecutionToken(),
        row.getStep(),
        codec.read(row.getIntentJson(), AcceptedFormSubmission.class),
        row.getDefinitionVersion());
  }

  /**
   * Snapshot identity is immutable even when a stale worker returns after another worker
   * progressed.
   */
  public void captured(String id, String token, ApplicationFormRecordView snapshot) {
    var row = locked(id, token);
    if (row == null) {
      return;
    }
    if (!"PREPARED".equals(row.getStep()) || snapshot == null) {
      throw conflict("Unexpected submission capture state");
    }
    row.setSnapshotJson(codec.write(snapshot));
    row.setRecordId(snapshot.id());
    row.setRecordVersion(snapshot.version());
    row.setStep("DATA_COMMITTED");
    ready(row, "ACCEPTED", clock.instant().plusSeconds(120));
    events.publish(
        WorkflowSubmissionEvents.requested(
            row.getTenantId(), id, row.getDefinitionVersion(), clock.instant()));
    integrations.fact(row, Kind.SUBMITTED);
  }

  /** Projects the authority's result in the subscriber's inbox transaction. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void project(String tenant, String id, int version, Outcome outcome) {
    apply(tenant, id, version, outcome, null);
  }

  /** Applies a reconciled workflow outcome under the active worker execution token. */
  public void reconciled(String tenant, String id, int version, String token, Outcome outcome) {
    apply(tenant, id, version, outcome, token);
  }

  private void apply(String tenant, String id, int version, Outcome outcome, String token) {
    var row =
        entityManager.find(
            ApplicationFormSubmissionEntity.class, id, LockModeType.PESSIMISTIC_WRITE);
    if (row == null || token != null && !token.equals(row.getExecutionToken())) {
      return;
    }
    if (!tenant.equals(row.getTenantId())
        || row.getDefinitionVersion() != version
        || row.getSnapshotJson() == null) {
      throw conflict("Workflow result does not belong to this submission");
    }
    if (outcome == null) {
      ready(
          row,
          "STARTED".equals(row.getStep()) ? "SUCCEEDED" : "ACCEPTED",
          clock.instant().plusSeconds(120));
      return;
    }
    if (row.getProcessInstanceId() != null
        && !row.getProcessInstanceId().equals(outcome.instanceId())) {
      throw conflict("Workflow result has a different process instance");
    }
    if ("TERMINAL".equals(row.getStep()) || STEP_SETTLEMENT_RETRY.equals(row.getStep())) {
      if (row.getProcessStatus() != null
          && WorkflowSubmissionEvents.terminal(outcome.state())
          && !row.getProcessStatus().equals(outcome.state())) {
        throw conflict("Workflow result conflicts with the terminal outcome");
      }
      return;
    }
    if (WorkflowSubmissionEvents.REJECTED_START.equals(outcome.state())) {
      row.setStep("TERMINAL");
      ready(row, "FAILED", clock.instant());
      row.setErrorCode(outcome.errorCode());
      return;
    }
    final boolean firstStart = row.getProcessInstanceId() == null;
    row.setProcessInstanceId(outcome.instanceId());
    row.setProcessStatus(outcome.state());
    row.setStep(WorkflowSubmissionEvents.terminal(outcome.state()) ? "TERMINAL" : "STARTED");
    ready(row, "SUCCEEDED", clock.instant());
    AcceptedFormSubmission accepted = null;
    if (firstStart && outcome.instanceId() != null) {
      accepted = codec.read(row.getIntentJson(), AcceptedFormSubmission.class);
      if (accepted.executionPlan() != null) {
        approvals.workflowDecision(
            row,
            accepted,
            org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind.SUBMITTED,
            null,
            "submitted",
            outcome.instanceId(),
            clock.instant(),
            java.util.Map.of());
      }
    }
    // Workflow can reach its end through an automatic branch without an approval decision.
    if ("COMPLETED".equals(outcome.state()) && !Boolean.TRUE.equals(outcome.approved())) {
      return;
    }
    switch (outcome.state()) {
      case "COMPLETED" -> integrations.fact(row, Kind.APPROVED);
      case "REJECTED" -> integrations.fact(row, Kind.REJECTED);
      case "WITHDRAWN" -> integrations.fact(row, Kind.WITHDRAWN);
      default -> {}
    }
    var decision =
        switch (outcome.state()) {
          case "COMPLETED" ->
              org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind.APPROVED;
          case "REJECTED" ->
              org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind.REJECTED;
          case "WITHDRAWN" ->
              org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind.WITHDRAWN;
          default -> null;
        };
    if (decision == null) {
      return;
    }
    if (accepted == null) {
      accepted = codec.read(row.getIntentJson(), AcceptedFormSubmission.class);
    }
    if (accepted.executionPlan() != null) {
      approvals.workflowDecision(
          row,
          accepted,
          decision,
          null,
          "terminal",
          outcome.instanceId(),
          outcome.decidedAt() == null ? clock.instant() : outcome.decidedAt(),
          java.util.Map.of());
    }
    if ("COMPLETED".equals(outcome.state())) {
      if (accepted.approvalPlan() != null) {
        approvals.enqueue(row.getTenantId(), row.getId(), accepted.approvalPlan());
      }
      if (accepted.externalClient() != null) {
        approvals.enqueueExternal(
            row.getTenantId(), row.getId(), accepted.publishedExecutionVersion());
      }
    }
  }

  /** Projects an intermediate workflow approval node event onto the submission. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void projectApprovalNode(
      String tenant,
      String id,
      int version,
      org.simplepoint.plugin.workflow.api.event.WorkflowFormActionEvents.Approval approval,
      Instant at) {
    var row =
        entityManager.find(
            ApplicationFormSubmissionEntity.class, id, LockModeType.PESSIMISTIC_WRITE);
    if (row == null) {
      return;
    }
    if (!tenant.equals(row.getTenantId())
        || row.getDefinitionVersion() != version
        || row.getSnapshotJson() == null
        || row.getProcessInstanceId() != null
            && !row.getProcessInstanceId().equals(approval.instance())) {
      throw conflict("Approval occurrence does not belong to this submission");
    }
    var accepted = codec.read(row.getIntentJson(), AcceptedFormSubmission.class);
    if (accepted.executionPlan() == null) {
      return;
    }
    final boolean firstStart = row.getProcessInstanceId() == null;
    row.setProcessInstanceId(approval.instance());
    if (firstStart && approval.instance() != null) {
      approvals.workflowDecision(
          row,
          accepted,
          org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind.SUBMITTED,
          null,
          "submitted",
          approval.instance(),
          at,
          java.util.Map.of());
    }
    approvals.workflowDecision(
        row,
        accepted,
        org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind.APPROVAL_NODE,
        approval.node(),
        approval.task(),
        approval.instance(),
        at,
        approval.waits());
  }

  /** Uncertain network outcomes remain recoverable; no committed data or process is undone here. */
  public void failed(String id, String token, String code, boolean permanent) {
    var row = locked(id, token);
    if (row == null) {
      return;
    }
    row.setErrorCode(
        code == null ? "SUBMISSION_FAILED" : code.substring(0, Math.min(80, code.length())));
    row.setStatus(permanent || row.getAttempt() >= 10 ? "ATTENTION" : "RETRY");
    row.setExecutionToken(null);
    row.setLeaseUntil(null);
    row.setNextAttemptAt(
        clock.instant().plusSeconds(Math.min(300, 5L << Math.min(6, row.getAttempt() - 1))));
    row.setUpdatedAt(clock.instant());
  }

  /** Ends only a pre-data intent whose DNA operation has a durable negative receipt. */
  public void rejected(String id, String token) {
    rejected(id, token, ApplicationFormErrorCode.RECORD_OPERATION_REJECTED);
  }

  /**
   * Preserves the durable negative receipt's safe diagnostic without permitting arbitrary terminal
   * errors.
   */
  public void rejected(String id, String token, ApplicationFormErrorCode code) {
    if (code != ApplicationFormErrorCode.RECORD_OPERATION_REJECTED
        && code != ApplicationFormErrorCode.RECORD_REFERENCE_CONFLICT) {
      throw conflict("Only a durable data rejection may terminate an uncommitted submission");
    }
    var row = locked(id, token);
    if (row == null) {
      return;
    }
    if (!"PREPARED".equals(row.getStep())
        || row.getSnapshotJson() != null
        || row.getProcessInstanceId() != null) {
      throw conflict("Only an uncommitted submission may be rejected");
    }
    row.setStep("TERMINAL");
    ready(row, "FAILED", clock.instant());
    row.setErrorCode(code.name());
  }

  /** Explicit retry keeps the same intent, data receipt and process operation key. */
  public void retry(String id, String tenant, String actor) {
    var row =
        entityManager.find(
            ApplicationFormSubmissionEntity.class, id, LockModeType.PESSIMISTIC_WRITE);
    if (row == null || !row.getTenantId().equals(tenant) || !row.getActorId().equals(actor)) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_NOT_FOUND, "Submission is unavailable");
    }
    if ("TERMINAL".equals(row.getStep())) {
      if ("COMPLETED".equals(row.getProcessStatus())) {
        approvals.retry(tenant, id);
      }
      return;
    }
    if (row.getLeaseUntil() != null && row.getLeaseUntil().isAfter(clock.instant())) {
      return;
    }
    String nextStatus =
        "STARTED".equals(row.getStep()) || STEP_SETTLEMENT_RETRY.equals(row.getStep())
            ? "RETRY"
            : "ACCEPTED";
    ready(row, nextStatus, clock.instant());
  }

  /** Returns minimal submission settlement target without holding write locks. */
  @Transactional(readOnly = true)
  public @Nullable SettlementTarget findSettlementTarget(String tenant, String id) {
    var row = entityManager.find(ApplicationFormSubmissionEntity.class, id);
    if (row == null || !tenant.equals(row.getTenantId()) || row.getIntentJson() == null) {
      return null;
    }
    var accepted = codec.read(row.getIntentJson(), AcceptedFormSubmission.class);
    boolean hasInvoice =
        accepted != null
            && accepted.form() != null
            && FormInvoiceLifecycleCoordinator.hasInvoiceComponent(accepted.form().document());
    List<String> sourceRecordIds = List.of();
    List<String> allocationIds = List.of();
    if (hasInvoice && row.getSnapshotJson() != null) {
      var snapshot = codec.read(row.getSnapshotJson(), ApplicationFormRecordView.class);
      if (snapshot != null && snapshot.values() != null) {
        sourceRecordIds =
            FormInvoiceLifecycleCoordinator.extractPersistedSourceRecordIds(
                accepted.form().document(), snapshot.values(), codec.mapper());
        allocationIds =
            FormInvoiceLifecycleCoordinator.extractPersistedAllocationIds(
                accepted.form().document(), snapshot.values(), codec.mapper());
      }
    }
    return new SettlementTarget(
        row.getTenantId(),
        row.getId(),
        row.getActorId(),
        row.getRecordId(),
        hasInvoice,
        sourceRecordIds,
        allocationIds);
  }

  /**
   * Returns a fallback terminal workflow outcome reconstructed from persisted journal metadata for
   * non-approval terminal states when the remote workflow store has no active instance record.
   */
  @Transactional(readOnly = true)
  public @Nullable Outcome findFallbackTerminalOutcome(final String tenant, final String id) {
    var row = entityManager.find(ApplicationFormSubmissionEntity.class, id);
    if (row == null || !tenant.equals(row.getTenantId())) {
      return null;
    }
    if (!STEP_SETTLEMENT_RETRY.equals(row.getStep())
        && !"TERMINAL".equals(row.getStep())
        && !"FAILED".equals(row.getStatus())) {
      return null;
    }
    if (row.getProcessStatus() == null && row.getProcessInstanceId() == null) {
      String rawError = row.getErrorCode();
      String validError =
          rawError != null && rawError.matches("[A-Z_]{1,60}")
              ? rawError
              : WorkflowSubmissionEvents.REJECTED_START;
      return new Outcome(WorkflowSubmissionEvents.REJECTED_START, null, validError, null, null);
    }
    if (row.getProcessStatus() == null
        || !WorkflowSubmissionEvents.terminal(row.getProcessStatus())
        || "COMPLETED".equals(row.getProcessStatus())
        || row.getProcessInstanceId() == null
        || row.getProcessInstanceId().isBlank()) {
      return null;
    }
    return new Outcome(
        row.getProcessStatus(), row.getProcessInstanceId(), null, row.getUpdatedAt(), null);
  }

  /**
   * Durably records an explicit invoice settlement failure on a terminal submission so risk blocks
   * or transient settlement errors transition into {@link #STEP_SETTLEMENT_RETRY} and remain
   * recoverable via background recovery or operator retry.
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void recordInvoiceSettlementFailure(
      final String tenant, final String id, final String errorCode, final boolean permanent) {
    recordInvoiceSettlementFailure(tenant, id, null, errorCode, permanent);
  }

  /**
   * Token-fenced variant of {@link #recordInvoiceSettlementFailure(String, String, String,
   * boolean)} used during leased recovery attempts.
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void recordInvoiceSettlementFailure(
      final String tenant,
      final String id,
      final @Nullable String token,
      final String errorCode,
      final boolean permanent) {
    var row =
        entityManager.find(
            ApplicationFormSubmissionEntity.class, id, LockModeType.PESSIMISTIC_WRITE);
    if (row == null || !tenant.equals(row.getTenantId())) {
      return;
    }
    if (token != null && !token.equals(row.getExecutionToken())) {
      return;
    }
    String boundedCode =
        errorCode == null
            ? "INVOICE_SETTLEMENT_FAILED"
            : errorCode.substring(0, Math.min(80, errorCode.length()));
    Instant now = clock.instant();
    boolean needsAttention = permanent || row.getAttempt() >= 10;
    int backoffShift = Math.max(0, Math.min(6, row.getAttempt() - 1));
    row.setStep(STEP_SETTLEMENT_RETRY);
    row.setErrorCode(boundedCode);
    row.setStatus(needsAttention ? "ATTENTION" : "RETRY");
    row.setExecutionToken(null);
    row.setLeaseUntil(null);
    row.setNextAttemptAt(
        needsAttention ? now : now.plusSeconds(Math.min(300, 5L << backoffShift)));
    row.setUpdatedAt(now);
  }

  /**
   * Transitions a submission in {@link #STEP_SETTLEMENT_RETRY} back to {@code TERMINAL} once
   * invoice settlement succeeds.
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void completeInvoiceSettlement(
      final String tenant, final String id, final @Nullable String token) {
    var row =
        entityManager.find(
            ApplicationFormSubmissionEntity.class, id, LockModeType.PESSIMISTIC_WRITE);
    if (row == null || !tenant.equals(row.getTenantId())) {
      return;
    }
    if (token != null && !token.equals(row.getExecutionToken())) {
      return;
    }
    if (!STEP_SETTLEMENT_RETRY.equals(row.getStep())) {
      return;
    }
    String finalStatus =
        row.getProcessStatus() == null
                || WorkflowSubmissionEvents.REJECTED_START.equals(row.getProcessStatus())
            ? "FAILED"
            : "SUCCEEDED";
    row.setStep("TERMINAL");
    ready(row, finalStatus, clock.instant());
  }

  /** Selects due intents whose leases expired, excluding terminal and operator-held work. */
  public List<String> recoverable(int limit) {
    if (limit < 1 || limit > 100) {
      throw new IllegalArgumentException("Invalid recovery batch size");
    }
    return entityManager
        .createQuery(
            "select submission.id from ApplicationFormSubmissionEntity submission where"
                + " submission.step <> 'TERMINAL' and submission.status <> 'ATTENTION' and"
                + " (submission.step <> 'STARTED' or submission.status = 'RETRY') and"
                + " submission.nextAttemptAt <= :now and (submission.leaseUntil is null or"
                + " submission.leaseUntil <= :now) order by submission.nextAttemptAt,"
                + " submission.id",
            String.class)
        .setParameter("now", clock.instant())
        .setMaxResults(limit)
        .getResultList();
  }

  private ApplicationFormSubmissionEntity locked(String id, String token) {
    var row =
        entityManager.find(
            ApplicationFormSubmissionEntity.class, id, LockModeType.PESSIMISTIC_WRITE);
    return row == null || token == null || !token.equals(row.getExecutionToken()) ? null : row;
  }

  private void ready(ApplicationFormSubmissionEntity row, String status, Instant next) {
    row.setStatus(status);
    row.setAttempt(0);
    row.setErrorCode(null);
    row.setExecutionToken(null);
    row.setLeaseUntil(null);
    row.setNextAttemptAt(next);
    row.setUpdatedAt(clock.instant());
  }

  private static ApplicationFormSubmissionView checked(
      ApplicationFormSubmissionEntity row, String tenant, String actor, String fingerprint) {
    if (!row.getTenantId().equals(tenant)
        || !row.getActorId().equals(actor)
        || !Objects.equals(row.getRequestFingerprint(), fingerprint)) {
      throw conflict("Submission key belongs to a different intent");
    }
    return view(row);
  }

  static ApplicationFormSubmissionView view(ApplicationFormSubmissionEntity row) {
    return new ApplicationFormSubmissionView(
        row.getId(),
        row.getTitle(),
        row.getApplicationId(),
        row.getPageId(),
        row.getFormId(),
        row.getFormVersion(),
        row.getRecordId(),
        row.getRecordVersion(),
        row.getDefinitionId(),
        row.getDefinitionVersion(),
        row.getPreviousSubmissionId(),
        row.getProcessInstanceId(),
        row.getProcessStatus(),
        row.getStatus(),
        row.getStep(),
        row.getErrorCode(),
        row.getAttempt(),
        row.getCreatedAt(),
        row.getUpdatedAt());
  }

  private static ApplicationFormException conflict(String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.RECORD_CONFLICT, message);
  }

  record Snapshot(
      ApplicationFormSubmissionView view,
      AcceptedFormSubmission accepted,
      ApplicationFormRecordView record) {}

  record Work(
      String id,
      String token,
      String step,
      AcceptedFormSubmission accepted,
      int definitionVersion) {}
}
