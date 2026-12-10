package org.simplepoint.plugin.app.form.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventPublisher;
import org.simplepoint.plugin.app.form.api.event.FormExternalActionEvents;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.InvocationProgress;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels.Channel;
import org.simplepoint.plugin.app.form.entity.FormExternalInvocation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The inbox commits command admission first. A separate leased worker can invoke APP services. */
@Service
@Transactional
public class FormExternalInvocationJournal {
  private final EntityManager entities;
  private final Clock clock;
  private final FormSubmissionCodec codec;
  private final FormEventSubscriptionStore grants;
  private final EventPublisher events;

  /** Creates the external invocation journal service. */
  public FormExternalInvocationJournal(
      EntityManager entities,
      Clock clock,
      FormSubmissionCodec codec,
      FormEventSubscriptionStore grants,
      @Nullable EventPublisher events) {
    this.entities = entities;
    this.clock = clock;
    this.codec = codec;
    this.grants = grants;
    this.events = events;
  }

  /** Admits an inbound external form invocation event into the durable journal. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void accept(Channel channel, EventMessage event, FormExternalActionEvents.Invoke request) {
    String id = invocationId(channel, event.operationId());
    final var grant =
        grants.lockInbound(channel, event.correlationId(), event.generation(), event.resourceId());
    var existing = entities.find(FormExternalInvocation.class, id);
    String fingerprint =
        codec.fingerprint(
            List.of(
                event.correlationId(),
                event.resourceId(),
                event.generation(),
                codec.read(request.input().toString(), Map.class),
                request.title() == null ? "" : request.title()));
    if (existing != null) {
      if (!fingerprint.equals(existing.getFingerprint())) {
        throw new IllegalArgumentException("Conflicting external form request identity");
      }
      return;
    }
    var row = new FormExternalInvocation();
    row.setId(id);
    row.setTenantId(channel.tenantId());
    row.setProducer(channel.externalProducer());
    row.setClientId(channel.clientId());
    row.setRequestId(event.operationId());
    row.setPageId(event.resourceId());
    row.setGrantId(event.correlationId());
    row.setGrantRevision(event.generation());
    row.setFingerprint(fingerprint);
    row.setReceivedAt(clock.instant());
    if (grant == null || grant.authority().inbound().invocation() == null) {
      receipt(row, channel, "REJECTED", null, "RESOURCE_ACCESS_DENIED");
    } else {
      try {
        var invocation = grant.authority().inbound().invocation();
        if (invocation.action()
                == org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Action.SUBMIT
            && request.title() == null) {
          throw new IllegalArgumentException("Submission title is required");
        }
        var mapped = FormExternalInvocationInput.map(invocation, request.input(), codec);
        row.setCommandJson(codec.write(new Command(mapped, request.title())));
        row.setState("PENDING");
        row.setNextAttemptAt(clock.instant());
      } catch (IllegalArgumentException failure) {
        receipt(row, channel, "REJECTED", null, "RECORD_INVALID");
      }
    }
    entities.persist(row);
  }

  private String invocationId(Channel channel, String operationId) {
    return codec.fingerprint(
        List.of(
            "app.form.external.invoke.v1",
            channel.tenantId(),
            channel.externalProducer(),
            operationId));
  }

  /** Verifies whether an outbound receipt event matches a recorded external invocation. */
  @Transactional(readOnly = true)
  public boolean receiptFor(Channel channel, EventMessage event) {
    String id = invocationId(channel, event.operationId());
    if (!FormExternalActionEvents.identifiesDelivery(event, id)) {
      return false;
    }
    var row = entities.find(FormExternalInvocation.class, id);
    return row != null
        && channel.clientId().equals(row.getClientId())
        && event.correlationId().equals(row.getGrantId())
        && event.resourceId().equals(row.getPageId())
        && event.generation() == row.getGrantRevision();
  }

  /** Returns aggregated external invocation counts per client for the page. */
  @Transactional(readOnly = true)
  public Map<String, InvocationProgress> progress(
      String tenant, String page, List<String> clients) {
    if (clients.isEmpty()) {
      return Map.of();
    }
    var result = new java.util.HashMap<String, InvocationProgress>();
    for (var row :
        entities
            .createQuery(
                """
        select e.clientId, sum(case when e.state in ('PENDING', 'PROCESSING') then 1 else 0 end),
               sum(case when e.state in ('ACCEPTED', 'CREATED') then 1 else 0 end),
               sum(case when e.state = 'REJECTED' then 1 else 0 end),
               sum(case when e.state = 'ATTENTION' then 1 else 0 end), max(e.receivedAt)
        from FormExternalInvocation e
        where e.tenantId = :tenant and e.pageId = :page and e.clientId in :clients
        group by e.clientId
        """,
                Object[].class)
            .setParameter("tenant", tenant)
            .setParameter("page", page)
            .setParameter("clients", clients)
            .getResultList()) {
      result.put(
          (String) row[0],
          new InvocationProgress(
              (Long) row[1], (Long) row[2], (Long) row[3], (Long) row[4], (Instant) row[5]));
    }
    return Map.copyOf(result);
  }

  /** Lists external invocation identifiers due for processing. */
  @Transactional(readOnly = true)
  public List<String> due() {
    return entities
        .createQuery(
            "select e.id from FormExternalInvocation e where e.nextAttemptAt <= :now"
                + " order by e.nextAttemptAt, e.id",
            String.class)
        .setParameter("now", clock.instant())
        .setMaxResults(20)
        .getResultList();
  }

  /** Claims a due external invocation under a fresh execution lease token. */
  public Work claim(String id) {
    var row = entities.find(FormExternalInvocation.class, id, LockModeType.PESSIMISTIC_WRITE);
    var now = clock.instant();
    if (row == null || row.getNextAttemptAt() == null || row.getNextAttemptAt().isAfter(now)) {
      return null;
    }
    String token = UUID.randomUUID().toString();
    row.setExecutionToken(token);
    row.setState("PROCESSING");
    row.setAttempts(row.getAttempts() + 1);
    row.setNextAttemptAt(now.plusSeconds(180));
    return new Work(
        id,
        token,
        row.getTenantId(),
        row.getProducer(),
        row.getClientId(),
        row.getPageId(),
        row.getGrantId(),
        row.getGrantRevision(),
        codec.read(row.getCommandJson(), Command.class));
  }

  /** Records that remote write execution has started for the claimed invocation. */
  public boolean markStarted(Work work, Channel channel) {
    var grant = grants.lockInbound(channel, work.grant(), work.revision(), work.page());
    if (grant == null || grant.authority().inbound().invocation() == null) {
      throw FormEventSubscriptionStore.denied();
    }
    var row = locked(work);
    if (row == null) {
      return false;
    }
    row.setWriteStarted(true);
    return true;
  }

  /** Completes a claimed invocation and publishes its terminal receipt event. */
  public void complete(Work work, Channel channel, String status, String reference) {
    var row = locked(work);
    if (row != null) {
      receipt(row, channel, status, reference, null);
    }
  }

  /** Records a processing failure, scheduling retry or holding the invocation for attention. */
  public void failed(Work work, Channel channel, String code, boolean definite) {
    var row = locked(work);
    if (row == null) {
      return;
    }
    // A previous lease or uncertain response can hide an already committed remote write.
    if (definite && !row.isWriteStarted() && channel != null) {
      receipt(row, channel, "REJECTED", null, code);
      return;
    }
    boolean hold = definite || row.getAttempts() >= 8;
    row.setErrorCode(code);
    row.setState(hold ? "ATTENTION" : "PENDING");
    row.setNextAttemptAt(hold ? null : clock.instant().plusSeconds(1L << row.getAttempts()));
    row.setExecutionToken(null);
    if (hold && channel != null) {
      events.publish(
          FormExternalActionEvents.receipt(
              row.getTenantId(),
              row.getPageId(),
              row.getGrantRevision(),
              row.getRequestId(),
              row.getGrantId(),
              channel.audience(),
              row.getId(),
              "INVOCATION_ATTENTION",
              "ATTENTION",
              null,
              code,
              clock.instant()));
    }
  }

  private void receipt(
      FormExternalInvocation row, Channel channel, String status, String reference, String code) {
    events.publish(
        FormExternalActionEvents.receipt(
            row.getTenantId(),
            row.getPageId(),
            row.getGrantRevision(),
            row.getRequestId(),
            row.getGrantId(),
            channel.audience(),
            row.getId(),
            "INVOCATION_RECEIPT",
            status,
            reference,
            code,
            clock.instant()));
    row.setState(status);
    row.setReceiptReference(reference);
    row.setErrorCode(code);
    row.setExecutionToken(null);
    row.setNextAttemptAt(null);
    row.setCommandJson(null);
  }

  private FormExternalInvocation locked(Work work) {
    var row =
        entities.find(FormExternalInvocation.class, work.id(), LockModeType.PESSIMISTIC_WRITE);
    return row == null || !work.token().equals(row.getExecutionToken()) ? null : row;
  }

  record Command(Map<String, Object> values, String title) {}

  record Work(
      String id,
      String token,
      String tenant,
      String producer,
      String client,
      String page,
      String grant,
      long revision,
      Command command) {}
}
