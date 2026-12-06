package org.simplepoint.plugin.app.form.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventPublisher;
import org.simplepoint.plugin.app.form.api.event.FormExternalActionEvents;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels.Channel;
import org.simplepoint.plugin.app.form.entity.ApplicationFormSubmissionEntity;
import org.simplepoint.plugin.app.form.entity.FormApprovalExecution;
import org.simplepoint.plugin.app.form.service.FormExecutionRules.ReceiptPlan;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Owns action state, lease, immutable write command and delivery receipt. */
@Service
@Transactional
public class FormApprovalExecutionJournal {
  static final String CREATE = "CREATE_RECEIPT";
  static final String EXTERNAL = "REQUEST_EXTERNAL_RESULT";
  private static final List<String> REMOTE_KINDS = List.of(EXTERNAL);
  private final EntityManager entities;
  private final FormSubmissionCodec codec;
  private final Clock clock;
  private final EventPublisher events;
  private final FormExecutionPlanJournal plans;

  public FormApprovalExecutionJournal(EntityManager entities, FormSubmissionCodec codec,
      Clock clock, @Nullable EventPublisher events, FormExecutionPlanJournal plans) {
    this.entities = entities;
    this.codec = codec;
    this.clock = clock;
    this.events = events;
    this.plans = plans;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void enqueue(String tenant, String submission, ReceiptPlan plan) {
    enqueue(tenant, submission, plan.revision(), CREATE);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void enqueueExternal(String tenant, String submission, int revision) {
    enqueue(tenant, submission, revision, EXTERNAL);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void workflowDecision(ApplicationFormSubmissionEntity row, AcceptedFormSubmission accepted,
      org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind decision,
      String node, String occurrence, String instance, Instant decidedAt, java.util.Map<String, String> waits) {
    plans.workflow(row, accepted, decision, node, occurrence, instance, decidedAt, waits);
  }

  static String kind(org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Action action) {
    return switch (action) {
      case CREATE_RECEIPT -> CREATE;
      case REQUEST_EXTERNAL_RESULT -> EXTERNAL;
      default -> throw FormApprovalMapping.invalid("Invalid approval operation owner");
    };
  }

  private static boolean waitingForResult(FormApprovalExecution row) {
    return "WAITING_RESULT".equals(row.getState())
        || "ATTENTION".equals(row.getState()) && row.getCommandJson() != null;
  }

  public void dispatchExternal(Work work, ExternalExpectation expectation, EventMessage event) {
    var row = locked(work);
    if (row == null) return;
    events.publish(event);
    finish(row, "WAITING_RESULT");
    row.setCommandJson(codec.write(expectation));
    row.setNextAttemptAt(clock.instant().plus(java.time.Duration.ofDays(1)));
  }

  public void expireOutstandingResults() {
    entities.createQuery("update FormApprovalExecution e set e.state = 'ATTENTION',"
            + " e.errorCode = 'ACTION_RESULT_UNCONFIRMED', e.nextAttemptAt = null"
            + " where e.kind in :kinds and e.state = 'WAITING_RESULT' and e.nextAttemptAt <= :now")
        .setParameter("kinds", REMOTE_KINDS).setParameter("now", clock.instant()).executeUpdate();
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void externalResult(EventMessage event, FormExternalActionEvents.Report report,
      FormEventSubscriptionStore grants, Channel channel) {
    var row = entities.find(FormApprovalExecution.class, event.operationId(), LockModeType.PESSIMISTIC_WRITE);
    if (!externalRow(row, event.tenantId()) || !row.getSubmissionId().equals(event.correlationId())
        || !waitingForResult(row)) return;
    var expectation = row.getCommandJson();
    var expected = codec.read(expectation, ExternalExpectation.class);
    if (!expected.addresses(channel, event) || !expected.producer().equals(event.producer())
        || !expected.fingerprint().equals(report.inputFingerprint())) return;
    var grant = grants.lockInbound(channel, expected.grant(), expected.revision(), expected.page());
    if (grant == null || !grant.authority().inbound().acceptsResults()) return;
    String status = report.status().name();
    plans.recordOutputs(row, report);
    finish(row, status);
    // Bind delayed receipt delivery to the same service even after the operation has completed.
    row.setCommandJson(expectation);
    if ("REJECTED".equals(status)) row.setErrorCode("EXTERNAL_ACTION_REJECTED");
    completed(row, event.occurredAt());
    events.publish(FormExternalActionEvents.receipt(event.tenantId(), expected.page(), expected.revision(),
        row.getId(), row.getSubmissionId(), channel.audience(), row.getId(), "RESULT_RECEIPT",
        status, null, null, clock.instant()));
  }

  @Transactional(readOnly = true)
  public ExternalRequest externalRequest(String tenant, String id) {
    var row = entities.find(FormApprovalExecution.class, id);
    if (!externalRow(row, tenant) || !"WAITING_RESULT".equals(row.getState())) return null;
    return new ExternalRequest(row.getSubmissionId(), codec.read(row.getCommandJson(), ExternalExpectation.class));
  }

  @Transactional(readOnly = true)
  public boolean externalReceiptFor(Channel channel, EventMessage event) {
    var row = entities.find(FormApprovalExecution.class, event.operationId());
    if (!externalRow(row, channel.tenantId()) || !event.correlationId().equals(row.getSubmissionId())
        || row.getCommandJson() == null || !("SUCCEEDED".equals(row.getState()) || "REJECTED".equals(row.getState()))) {
      return false;
    }
    return codec.read(row.getCommandJson(), ExternalExpectation.class).addresses(channel, event);
  }

  private static boolean externalRow(FormApprovalExecution row, String tenant) {
    return row != null && EXTERNAL.equals(row.getKind()) && tenant.equals(row.getTenantId());
  }

  private void enqueue(String tenant, String submission, int revision, String kind) {
    var row = new FormApprovalExecution();
    row.setId(codec.fingerprint(List.of("app.form.approval", tenant, submission, revision, kind)));
    row.setTenantId(tenant);
    row.setSubmissionId(submission);
    row.setKind(kind);
    row.setState("PENDING");
    row.setNextAttemptAt(clock.instant());
    entities.persist(row);
  }

  @Transactional(readOnly = true)
  public List<String> due() {
    return entities.createQuery("select e.id from FormApprovalExecution e where e.nextAttemptAt"
            + " <= :now and e.state <> 'WAITING_RESULT' order by e.nextAttemptAt, e.id", String.class)
        .setParameter("now", clock.instant()).setMaxResults(20).getResultList();
  }

  public Work claim(String id) {
    var row = entities.find(FormApprovalExecution.class, id, LockModeType.PESSIMISTIC_WRITE);
    Instant now = clock.instant();
    if (row == null || "WAITING_RESULT".equals(row.getState())
        || row.getNextAttemptAt() == null || row.getNextAttemptAt().isAfter(now)) return null;
    String token = UUID.randomUUID().toString();
    row.setExecutionToken(token);
    row.setState("PROCESSING");
    row.setAttempts(row.getAttempts() + 1);
    row.setNextAttemptAt(now.plusSeconds(180));
    return new Work(id, token, row.getTenantId(), row.getSubmissionId(), row.getKind(), row.getPlanStep(),
        row.getTriggerJson() == null ? null : codec.read(row.getTriggerJson(), FormExecutionPlanJournal.Signal.class),
        row.getCommandJson());
  }

  public boolean pin(Work work, String commandJson) {
    var row = locked(work);
    if (row == null) return false;
    if (row.getCommandJson() != null && !row.getCommandJson().equals(commandJson)) {
      throw FormApprovalMapping.invalid("The approval write command changed after its first attempt");
    }
    row.setCommandJson(commandJson);
    return true;
  }

  public void skipped(Work work) {
    var row = locked(work);
    if (row != null) {
      finish(row, "SKIPPED");
      row.setCompletedAt(clock.instant());
    }
  }

  public void created(Work work, String recordId) {
    var row = locked(work);
    if (row == null) return;
    row.setResultRecordId(recordId);
    finish(row, "SUCCEEDED");
    completed(row, clock.instant());
  }

  public void written(Work work, String recordId, FormExecutionPlanJournal.WritebackReceipt outcome) {
    var row = locked(work);
    if (row == null) return;
    row.setResultRecordId(recordId);
    if (!outcome.changes().isEmpty()) row.setWritebackJson(codec.write(outcome));
    finish(row, "SUCCEEDED");
    completed(row, clock.instant());
  }

  private void finish(FormApprovalExecution row, String state) {
    row.setState(state);
    row.setCommandJson(null);
    row.setExecutionToken(null);
    row.setNextAttemptAt(null);
    row.setErrorCode(null);
  }

  private void completed(FormApprovalExecution row, Instant at) {
    row.setCompletedAt(at);
    plans.advance(row);
  }

  public void failed(Work work, String code, boolean needsAttention) {
    var row = locked(work);
    if (row == null) return;
    boolean hold = needsAttention || row.getAttempts() >= 8;
    row.setErrorCode(code);
    row.setState(hold ? "ATTENTION" : "PENDING");
    row.setNextAttemptAt(hold ? null : clock.instant().plusSeconds(1L << row.getAttempts()));
    row.setExecutionToken(null);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void retry(String tenant, String submission) {
    entities.createQuery("update FormApprovalExecution e set e.state = 'PENDING', e.attempts = 0,"
            + " e.nextAttemptAt = :now where e.tenantId = :tenant and e.submissionId = :submission"
            + " and e.planStep is null and e.state = 'ATTENTION' and (e.kind not in :remoteKinds or e.commandJson is null)")
        .setParameter("now", clock.instant()).setParameter("tenant", tenant)
        .setParameter("submission", submission).setParameter("remoteKinds", REMOTE_KINDS).executeUpdate();
  }

  public void retryStep(String tenant, String submission, String id) {
    var row = entities.find(FormApprovalExecution.class, id, LockModeType.PESSIMISTIC_WRITE);
    if (row == null || !tenant.equals(row.getTenantId()) || !submission.equals(row.getSubmissionId())
        || !stepRetryable(row)) {
      throw FormApprovalMapping.invalid("The selected execution step cannot be retried");
    }
    row.setState("PENDING");
    row.setAttempts(0);
    row.setNextAttemptAt(clock.instant());
  }

  static boolean stepRetryable(FormApprovalExecution row) {
    return row.getPlanStep() != null && stepRetryable(row.getKind(), row.getState(),
        row.getErrorCode(), row.getCommandJson() != null);
  }

  static boolean stepRetryable(String kind, String state, String error, boolean pinned) {
    return "ATTENTION".equals(state)
        && (!pinned || !REMOTE_KINDS.contains(kind) && !"RECORD_CONFLICT".equals(error));
  }

  private FormApprovalExecution locked(Work work) {
    var row = entities.find(FormApprovalExecution.class, work.id(), LockModeType.PESSIMISTIC_WRITE);
    return row == null || !work.token().equals(row.getExecutionToken()) ? null : row;
  }

  record Work(String id, String token, String tenant, String submission, String kind,
      String planStep, FormExecutionPlanJournal.Signal signal, String commandJson) {}
  record ExternalExpectation(String page, String grant, long revision, String client, String producer,
      String fingerprint) {
    boolean addresses(Channel channel, EventMessage event) {
      return client.equals(channel.clientId()) && producer.equals(channel.externalProducer())
          && page.equals(event.resourceId()) && revision == event.generation();
    }
  }
  record ExternalRequest(String submission, ExternalExpectation expectation) {}
}
