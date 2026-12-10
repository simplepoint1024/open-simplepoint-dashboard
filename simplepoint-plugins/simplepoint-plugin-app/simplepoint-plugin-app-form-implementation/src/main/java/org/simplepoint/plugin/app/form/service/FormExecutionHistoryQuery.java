package org.simplepoint.plugin.app.form.service;

import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.app.form.api.model.FormExecutionHistory;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Target;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Field;
import org.simplepoint.plugin.app.form.entity.FormApprovalExecution;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class FormExecutionHistoryQuery {
  private static final String SCOPE =
      " from FormApprovalExecution e where e.tenantId = :tenant"
          + " and e.submissionId = :submission and e.planStep is not null";
  private final EntityManager entities;
  private final FormSubmissionCodec codec;

  FormExecutionHistoryQuery(EntityManager entities, FormSubmissionCodec codec) {
    this.entities = entities;
    this.codec = codec;
  }

  @Transactional(readOnly = true)
  public FormExecutionHistory.Page page(
      FormSubmissionJournal.Snapshot snapshot, int number, int size, boolean retry) {
    var plan = snapshot.accepted().executionPlan();
    var tenant = snapshot.accepted().form().tenantId();
    var id = snapshot.view().id();
    var rows =
        entities
            .createQuery(
                "select e.id, e.planStep, e.kind, e.state, e.errorCode, e.triggeredAt,"
                    + " e.completedAt, case when e.commandJson is null then false else true end,"
                    + " case when e.writebackJson is null then false else true end"
                    + SCOPE
                    + " order by e.triggeredAt desc, e.id desc",
                Object[].class)
            .setParameter("tenant", tenant)
            .setParameter("submission", id)
            .setFirstResult(number * size)
            .setMaxResults(size)
            .getResultList();
    long total =
        entities
            .createQuery("select count(e)" + SCOPE, Long.class)
            .setParameter("tenant", tenant)
            .setParameter("submission", id)
            .getSingleResult();
    var steps =
        rows.stream()
            .map(
                row -> {
                  var step = FormExecutionPlanJournal.requireStep(plan, (String) row[1]);
                  String rawKind = (String) row[2];
                  String displayKind =
                      step.notification() != null
                          ? "SEND_NOTIFICATION"
                          : step.writeback() != null && step.writeback().relatedTarget() != null
                              ? "UPDATE_RELATED"
                              : rawKind;
                  String state = (String) row[3];
                  String reason = (String) row[4];
                  return new FormExecutionHistory.Step(
                      (String) row[0],
                      step.key(),
                      step.label(),
                      displayKind,
                      state,
                      reason,
                      (java.time.Instant) row[5],
                      (java.time.Instant) row[6],
                      retry
                          && FormApprovalExecutionJournal.stepRetryable(
                              rawKind, state, reason, (Boolean) row[7]),
                      (Boolean) row[8]);
                })
            .toList();
    return new FormExecutionHistory.Page(steps, total, number, size);
  }

  @Transactional(readOnly = true)
  public String stepKey(String tenant, String submission, String id) {
    var row = entities.find(FormApprovalExecution.class, id);
    if (row == null
        || row.getPlanStep() == null
        || !tenant.equals(row.getTenantId())
        || !submission.equals(row.getSubmissionId())) {
      throw FormApprovalMapping.invalid("Execution evidence is outside the requested submission");
    }
    return row.getPlanStep();
  }

  @Transactional(readOnly = true)
  public List<FormExecutionHistory.Change> changes(
      String tenant, String submission, String id, Map<Target, Field> fields) {
    var row = entities.find(FormApprovalExecution.class, id);
    if (row == null
        || row.getPlanStep() == null
        || !tenant.equals(row.getTenantId())
        || !submission.equals(row.getSubmissionId())) {
      throw FormApprovalMapping.invalid("Execution evidence is outside the requested submission");
    }
    if (row.getWritebackJson() == null) {
      return List.of();
    }
    var result = new ArrayList<FormExecutionHistory.Change>();
    for (var change :
        codec
            .read(row.getWritebackJson(), FormExecutionPlanJournal.WritebackReceipt.class)
            .changes()) {
      var field = fields.get(change.target());
      if (field != null) {
        result.add(
            new FormExecutionHistory.Change(
                change.target(),
                change.rowId(),
                field.label(),
                field.type(),
                field.labelLocalization(),
                change.before(),
                change.after()));
      }
    }
    return List.copyOf(result);
  }
}
