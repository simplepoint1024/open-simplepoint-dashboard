package org.simplepoint.plugin.workflow.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import org.simplepoint.events.api.EventHandler;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventPublisher;
import org.simplepoint.events.api.EventSubscription;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents.Outcome;
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowSubmissionRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Stores the local inbox effect and publishes committed workflow outcomes. */
@Component
@ConditionalOnProperty(prefix = "simplepoint.events", name = "enabled", havingValue = "true")
public class WorkflowSubmissionJournal implements EventHandler {
  private final EntityManager entities;
  private final EventPublisher events;

  /** Creates a journal backed by JPA persistence and the durable event publisher. */
  public WorkflowSubmissionJournal(EntityManager entities, EventPublisher events) {
    this.entities = entities;
    this.events = events;
  }

  @Override
  public EventSubscription subscription() {
    return WorkflowSubmissionEvents.START;
  }

  @Override
  public void handle(EventMessage event) {
    subscription().validate(event);
    String id = WorkflowSubmissionEvents.submission(event);
    var existing = entities.find(WorkflowSubmissionRequest.class, id);
    int version = (int) event.generation();
    if (existing != null) {
      verify(existing, event.tenantId(), version);
      return;
    }
    var request = new WorkflowSubmissionRequest();
    request.setId(id);
    request.setTenantId(event.tenantId());
    request.setDefinitionVersion(version);
    request.setNextAttemptAt(Instant.now());
    entities.persist(request);
  }

  List<Start> due(Instant now) {
    return entities
        .createQuery(
            "select new "
                + Start.class.getName()
                + "(r.id, r.tenantId, r.definitionVersion)"
                + " from WorkflowSubmissionRequest r where r.nextAttemptAt <= :now"
                + " order by r.nextAttemptAt, r.id",
            Start.class)
        .setParameter("now", now)
        .setMaxResults(20)
        .getResultList();
  }

  WorkflowSubmissionRequest lockDue(Start start) {
    var row =
        entities.find(WorkflowSubmissionRequest.class, start.id(), LockModeType.PESSIMISTIC_WRITE);
    if (row == null
        || row.getNextAttemptAt() == null
        || row.getNextAttemptAt().isAfter(Instant.now())) {
      return null;
    }
    verify(row, start.tenant(), start.version());
    return row;
  }

  void finish(WorkflowSubmissionRequest request, Outcome outcome) {
    request.setNextAttemptAt(null);
    request.setInstanceId(outcome.instanceId());
    request.setErrorCode(outcome.errorCode());
    publish(request, outcome);
  }

  void defer(WorkflowSubmissionRequest request) {
    int attempt = Math.min(request.getAttempts() + 1, 8);
    request.setAttempts(attempt);
    request.setNextAttemptAt(Instant.now().plusSeconds(1L << attempt));
  }

  /** Called in the same transaction that commits a terminal instance. */
  void terminal(WorkflowInstanceEntity instance) {
    String key = instance.getBusinessKey();
    if (key == null || !key.matches("app-form:[0-9a-f]{64}")) {
      return;
    }
    var request =
        entities.find(WorkflowSubmissionRequest.class, key.substring("app-form:".length()));
    if (request == null || !instance.getProcessInstanceId().equals(request.getInstanceId())) {
      return;
    }
    verify(request, instance.getTenantId(), instance.getDefinitionVersion());
    publish(request, outcome(instance));
  }

  NodeApproval beforeApproval(
      org.flowable.engine.RuntimeService runtime,
      WorkflowInstanceEntity instance,
      org.flowable.task.api.Task task,
      String xml) {
    var request = bound(instance);
    if (request == null
        || request.getAutomationNodes() == null
        || !java.util.Arrays.asList(request.getAutomationNodes().split("\\n"))
            .contains(task.getTaskDefinitionKey())) {
      return null;
    }
    var topology = BpmnApprovalActions.topology(BpmnDefinitionValidator.parse(xml));
    var waitIds =
        topology.waits().stream()
            .filter(wait -> task.getTaskDefinitionKey().equals(wait.approvalNode()))
            .map(org.simplepoint.plugin.workflow.api.model.WorkflowAutomationTopology.Wait::id)
            .toList();
    var tokens = waits(runtime, instance, waitIds);
    return new NodeApproval(
        request,
        task.getTaskDefinitionKey(),
        task.getId(),
        waitIds,
        tokens.values().stream()
            .flatMap(java.util.Collection::stream)
            .collect(java.util.stream.Collectors.toSet()));
  }

  void nodeApproved(
      org.flowable.engine.RuntimeService runtime,
      WorkflowInstanceEntity instance,
      NodeApproval approval) {
    if (approval == null) {
      return;
    }
    var gates = new java.util.LinkedHashMap<String, String>();
    waits(runtime, instance, approval.waitIds())
        .forEach(
            (node, tokens) -> {
              var opened =
                  tokens.stream().filter(token -> !approval.priorTokens().contains(token)).toList();
              if (opened.size() > 1) {
                throw new IllegalStateException("One approval opened the same business wait twice");
              }
              if (!opened.isEmpty()) {
                gates.put(node, opened.getFirst());
              }
            });
    var request = approval.request();
    events.publish(
        org.simplepoint.plugin.workflow.api.event.WorkflowFormActionEvents.approved(
            request.getTenantId(),
            request.getId(),
            request.getDefinitionVersion(),
            new org.simplepoint.plugin.workflow.api.event.WorkflowFormActionEvents.Approval(
                instance.getProcessInstanceId(), approval.node(), approval.task(), gates),
            Instant.now()));
  }

  boolean resume(
      org.flowable.engine.RuntimeService runtime,
      org.simplepoint.events.api.EventMessage event,
      org.simplepoint.plugin.workflow.api.event.WorkflowFormActionEvents.Wait wait) {
    var submission = entities.find(WorkflowSubmissionRequest.class, event.resourceId());
    if (submission == null) {
      return false;
    }
    verify(submission, event.tenantId(), Math.toIntExact(event.generation()));
    if (!wait.instance().equals(submission.getInstanceId())) {
      throw new IllegalArgumentException(
          "Business receipt does not identify the bound workflow instance");
    }
    var instance =
        entities.find(
            WorkflowInstanceEntity.class, wait.instance(), LockModeType.PESSIMISTIC_WRITE);
    if (instance == null || !"RUNNING".equals(instance.getStatus())) {
      return false;
    }
    var active =
        runtime
            .createEventSubscriptionQuery()
            .id(wait.token())
            .processInstanceId(wait.instance())
            .activityId(wait.node())
            .eventType("message")
            .eventName(
                org.simplepoint.plugin.workflow.api.model.WorkflowAutomationTopology
                    .RECEIPT_MESSAGE)
            .tenantId(event.tenantId())
            .singleResult();
    if (active == null) {
      return false;
    }
    runtime.messageEventReceived(active.getEventName(), active.getExecutionId());
    return true;
  }

  private WorkflowSubmissionRequest bound(WorkflowInstanceEntity instance) {
    var key = instance.getBusinessKey();
    if (key == null || !key.matches("app-form:[0-9a-f]{64}")) {
      return null;
    }
    var request =
        entities.find(WorkflowSubmissionRequest.class, key.substring("app-form:".length()));
    if (request == null || !instance.getProcessInstanceId().equals(request.getInstanceId())) {
      return null;
    }
    verify(request, instance.getTenantId(), instance.getDefinitionVersion());
    return request;
  }

  private static java.util.Map<String, java.util.List<String>> waits(
      org.flowable.engine.RuntimeService runtime,
      WorkflowInstanceEntity instance,
      java.util.List<String> nodes) {
    var result = new java.util.LinkedHashMap<String, java.util.List<String>>();
    for (String node : nodes) {
      var subscriptions =
          runtime
              .createEventSubscriptionQuery()
              .processInstanceId(instance.getProcessInstanceId())
              .activityId(node)
              .eventType("message")
              .tenantId(instance.getTenantId())
              .eventName(
                  org.simplepoint.plugin.workflow.api.model.WorkflowAutomationTopology
                      .RECEIPT_MESSAGE)
              .listPage(0, 25);
      if (subscriptions.size() > 24) {
        throw new IllegalStateException("Too many concurrent business receipt waits");
      }
      result.put(
          node,
          subscriptions.stream()
              .map(org.flowable.eventsubscription.api.EventSubscription::getId)
              .toList());
    }
    return result;
  }

  record NodeApproval(
      WorkflowSubmissionRequest request,
      String node,
      String task,
      java.util.List<String> waitIds,
      java.util.Set<String> priorTokens) {}

  Outcome outcome(String tenant, String id, int version) {
    var request = entities.find(WorkflowSubmissionRequest.class, id);
    if (request == null) {
      return null;
    }
    verify(request, tenant, version);
    if (request.getErrorCode() != null) {
      return new Outcome(WorkflowSubmissionEvents.REJECTED_START, null, request.getErrorCode());
    }
    if (request.getInstanceId() == null) {
      return null;
    }
    var instance = entities.find(WorkflowInstanceEntity.class, request.getInstanceId());
    return instance == null ? null : outcome(instance);
  }

  Outcome outcome(WorkflowInstanceEntity instance) {
    Boolean approved = null;
    if ("COMPLETED".equals(instance.getStatus())) {
      approved =
          !entities
              .createQuery(
                  """
                  select a.id from WorkflowActionEntity a where a.tenantId = :tenant
                    and a.processInstanceId = :instance and a.actionType = 'APPROVED'
                  """,
                  String.class)
              .setParameter("tenant", instance.getTenantId())
              .setParameter("instance", instance.getProcessInstanceId())
              .setMaxResults(1)
              .getResultList()
              .isEmpty();
    }
    return new Outcome(
        instance.getStatus(),
        instance.getProcessInstanceId(),
        null,
        instance.getEndedAt(),
        approved);
  }

  private void publish(WorkflowSubmissionRequest request, Outcome outcome) {
    events.publish(
        WorkflowSubmissionEvents.result(
            request.getTenantId(),
            request.getId(),
            request.getDefinitionVersion(),
            outcome,
            Instant.now()));
  }

  private static void verify(WorkflowSubmissionRequest request, String tenant, int version) {
    if (!request.getTenantId().equals(tenant) || request.getDefinitionVersion() != version) {
      throw new IllegalArgumentException("Workflow submission does not match its original scope");
    }
  }

  record Start(String id, String tenant, int version) {}
}
