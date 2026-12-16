package org.simplepoint.plugin.app.form.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormSubmissionView;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.security.context.AuthorizationContextService;

/** Verifies deterministic business rejections trigger declared STEP_FAILED Saga handlers. */
class StepFailedSagaCompensationTest {

  private static FormExecutionPlan.Writeback sampleWriteback() {
    return new FormExecutionPlan.Writeback(
        null,
        FormExecutionPlan.ConflictPolicy.PROTECT_FIELDS,
        List.of(
            new FormExecutionPlan.Assignment(
                new FormExecutionPlan.Target(null, "status"),
                new FormExecutionPlan.Value(
                    FormExecutionPlan.Source.CONSTANT,
                    new FormValue(FormValueKind.STRING, "REJECTED"),
                    null,
                    null,
                    null))));
  }

  private static FormApprovalWorker newWorker(
      FormApprovalExecutionJournal executions,
      FormSubmissionJournal submissions,
      FormWritebackExecutor writebacks) {
    return new FormApprovalWorker(
        executions,
        submissions,
        mock(AuthorizationContextService.class),
        mock(PublishedApplicationFormResolver.class),
        mock(DnaInvocationContextFactory.class),
        mock(FormSubmissionHistory.class),
        mock(ApplicationFormRecordServiceImpl.class),
        mock(FormSubmissionCodec.class),
        mock(FormExternalResultService.class),
        writebacks,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  @Test
  void deterministicBusinessRejectionDispatchesRejectedWhenStepFailedHandlerDeclared() {
    var executions = mock(FormApprovalExecutionJournal.class);
    var submissions = mock(FormSubmissionJournal.class);
    var writebacks = mock(FormWritebackExecutor.class);

    var plan =
        new FormExecutionPlan(
            List.of(
                new FormExecutionPlan.Step(
                    "reserve_inv",
                    "Reserve inventory",
                    new FormExecutionPlan.Trigger(FormExecutionPlan.TriggerKind.APPROVED, null),
                    null,
                    sampleWriteback(),
                    null),
                new FormExecutionPlan.Step(
                    "rollback_ar",
                    "Rollback AR",
                    new FormExecutionPlan.Trigger(
                        FormExecutionPlan.TriggerKind.STEP_FAILED, "reserve_inv"),
                    null,
                    sampleWriteback(),
                    null)));
    var accepted = mock(AcceptedFormSubmission.class);
    when(accepted.executionPlan()).thenReturn(plan);
    var view = mock(ApplicationFormSubmissionView.class);
    when(view.processInstanceId()).thenReturn("proc-1");
    var snapshot = mock(FormSubmissionJournal.Snapshot.class);
    when(snapshot.accepted()).thenReturn(accepted);
    when(snapshot.view()).thenReturn(view);

    var signal =
        new FormExecutionPlanJournal.Signal(
            "occ-1",
            FormExecutionPlan.TriggerKind.APPROVED,
            Instant.parse("2026-12-15T00:00:00Z"),
            "proc-1",
            Map.of(),
            null);
    var work =
        new FormApprovalExecutionJournal.Work(
            "exec-1",
            "token-1",
            "tenant-1",
            "sub-1",
            "UPDATE_ORIGINAL",
            "reserve_inv",
            signal,
            null);

    when(executions.due()).thenReturn(List.of("exec-1"));
    when(executions.claim("exec-1")).thenReturn(work);
    when(submissions.snapshot("sub-1", "tenant-1")).thenReturn(snapshot);
    org.mockito.Mockito.doThrow(
            new ApplicationFormException(
                ApplicationFormErrorCode.RECORD_INVALID, "Insufficient available stock"))
        .when(writebacks)
        .execute(any(), any(), any());

    newWorker(executions, submissions, writebacks).dispatch();

    verify(executions).rejected(work, "RECORD_INVALID");
    verify(executions, never()).failed(any(), any(), org.mockito.ArgumentMatchers.anyBoolean());
  }

  @Test
  void rejectionWithoutStepFailedHandlerStillHoldsInAttention() {
    var executions = mock(FormApprovalExecutionJournal.class);
    var submissions = mock(FormSubmissionJournal.class);
    var writebacks = mock(FormWritebackExecutor.class);

    var plan =
        new FormExecutionPlan(
            List.of(
                new FormExecutionPlan.Step(
                    "reserve_inv",
                    "Reserve inventory",
                    new FormExecutionPlan.Trigger(FormExecutionPlan.TriggerKind.APPROVED, null),
                    null,
                    sampleWriteback(),
                    null)));
    var accepted = mock(AcceptedFormSubmission.class);
    when(accepted.executionPlan()).thenReturn(plan);
    var view = mock(ApplicationFormSubmissionView.class);
    when(view.processInstanceId()).thenReturn("proc-1");
    var snapshot = mock(FormSubmissionJournal.Snapshot.class);
    when(snapshot.accepted()).thenReturn(accepted);
    when(snapshot.view()).thenReturn(view);

    var signal =
        new FormExecutionPlanJournal.Signal(
            "occ-1",
            FormExecutionPlan.TriggerKind.APPROVED,
            Instant.parse("2026-12-15T00:00:00Z"),
            "proc-1",
            Map.of(),
            null);
    var work =
        new FormApprovalExecutionJournal.Work(
            "exec-1",
            "token-1",
            "tenant-1",
            "sub-1",
            "UPDATE_ORIGINAL",
            "reserve_inv",
            signal,
            null);

    when(executions.due()).thenReturn(List.of("exec-1"));
    when(executions.claim("exec-1")).thenReturn(work);
    when(submissions.snapshot("sub-1", "tenant-1")).thenReturn(snapshot);
    org.mockito.Mockito.doThrow(
            new ApplicationFormException(
                ApplicationFormErrorCode.RECORD_INVALID, "Insufficient available stock"))
        .when(writebacks)
        .execute(any(), any(), any());

    newWorker(executions, submissions, writebacks).dispatch();

    verify(executions).failed(work, "RECORD_INVALID", true);
    verify(executions, never()).rejected(any(), any());
  }
}
