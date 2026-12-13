package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordMutationView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormSubmissionView;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Assignment;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ConflictPolicy;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.RelatedTarget;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Source;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Target;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Value;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.WriteMode;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Writeback;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.SubmitApplicationFormCommand;
import org.simplepoint.plugin.app.form.api.model.UpdateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceView;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationCardinality;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationField;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationTarget;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.workflow.api.model.WorkflowInvocationContext;
import org.simplepoint.security.context.AuthorizationContextService;

class FormWritebackExecutorBatchTest {
  private static final String CHECKSUM = "a".repeat(64);
  private static final String TENANT = "tenant-1";
  private static final String ACTOR = "user-1";
  private static final FormExecutionPlanJournal.Signal SIGNAL =
      new FormExecutionPlanJournal.Signal(
          "approved", TriggerKind.APPROVED, Instant.parse("2026-12-13T08:00:00Z"), "proc-1", null);

  private final FormSubmissionCodec codec = new FormSubmissionCodec(new ObjectMapper().findAndRegisterModules());

  @Test
  void aggregatesDuplicateTargetRowsAndCommitsOncePerUniqueTarget() {
    var env = setup();
    var work = work(null);

    env.executor.execute(work, env.snapshot, env.spec);

    verify(env.records, times(2))
        .validateRelatedWritebackMutation(eq(env.targetForm), any(), any(), any());

    var idCaptor = ArgumentCaptor.forClass(String.class);
    var cmdCaptor = ArgumentCaptor.forClass(UpdateApplicationFormRecordCommand.class);
    verify(env.records, times(2))
        .updateInternal(eq(env.targetForm), idCaptor.capture(), cmdCaptor.capture());

    assertThat(idCaptor.getAllValues()).containsExactly("inv-1", "inv-2");
    // inv-1: 10 + (3 + 2) = 15; inv-2: 20 + 4 = 24
    assertThat(new BigDecimal(cmdCaptor.getAllValues().get(0).values().get("onHandQty").toString()))
        .isEqualByComparingTo("15");
    assertThat(new BigDecimal(cmdCaptor.getAllValues().get(1).values().get("onHandQty").toString()))
        .isEqualByComparingTo("24");
    verify(env.executions).written(eq(work), eq("inv-2"), any());
  }

  @Test
  void rejectsEntireBatchUpfrontWithoutMutatingEarlierTargetWhenLaterTargetFailsValidation() {
    var env = setup();
    doThrow(
            new ApplicationFormException(
                ApplicationFormErrorCode.RECORD_INVALID, "onHandQty cannot be negative"))
        .when(env.records)
        .validateRelatedWritebackMutation(
            eq(env.targetForm), eq(env.inv2Record), any(), any());

    var work = work(null);
    assertThatThrownBy(() -> env.executor.execute(work, env.snapshot, env.spec))
        .isInstanceOf(ApplicationFormException.class)
        .extracting("errorCode")
        .isEqualTo(ApplicationFormErrorCode.RECORD_INVALID);

    verify(env.records, never()).updateInternal(any(), anyString(), any());
    verify(env.executions, never()).updatePin(any(), anyString());
    verify(env.executions, never()).written(any(), anyString(), any());
  }

  @Test
  void resumesFromPersistedBatchProgressWithoutDoubleApplyingCompletedTargets() {
    var env = setup();
    // Simulate a crash after inv-1 was already committed and persisted as DONE
    var progressJson =
        """
        {
          "items": [
            {
              "targetRecordId": "inv-1",
              "status": "DONE",
              "attempt": 1,
              "command": null,
              "changes": [
                {
                  "target": { "detailId": null, "fieldId": "onHandQty" },
                  "rowId": "inv-1",
                  "before": 10,
                  "after": 15
                }
              ]
            },
            {
              "targetRecordId": "inv-2",
              "status": "PENDING",
              "attempt": 0,
              "command": null,
              "changes": []
            }
          ]
        }
        """;
    var work = work(progressJson);

    env.executor.execute(work, env.snapshot, env.spec);

    // Must NOT re-run upfront validation or mutate inv-1 again
    verify(env.records, never()).validateRelatedWritebackMutation(any(), any(), any(), any());
    var idCaptor = ArgumentCaptor.forClass(String.class);
    verify(env.records, times(1))
        .updateInternal(eq(env.targetForm), idCaptor.capture(), any());
    assertThat(idCaptor.getValue()).isEqualTo("inv-2");
    verify(env.executions).written(eq(work), eq("inv-2"), any());
  }

  private Env setup() {
    var submissions = mock(FormSubmissionJournal.class);
    var executions = mock(FormApprovalExecutionJournal.class);
    var plans = mock(FormExecutionPlanJournal.class);
    var history = mock(FormSubmissionHistory.class);
    var forms = mock(PublishedApplicationFormResolver.class);
    var relations = mock(FormRelationTargetResolver.class);
    var contexts = mock(DnaInvocationContextFactory.class);
    var records = mock(ApplicationFormRecordServiceImpl.class);
    var authorization = mock(AuthorizationContextService.class);

    var targetForm = inventoryForm();
    var sourceForm = stockInForm(targetForm);

    var authContext = new AuthorizationContext();
    authContext.setUserId(ACTOR);
    authContext.setScopeType(AuthorizationScopeType.TENANT);
    authContext.setIsAdministrator(true);
    authContext.setAttributes(Map.of("X-Tenant-Id", TENANT));
    when(authorization.checkedCalculate(any(), any(), org.mockito.ArgumentMatchers.isNull(), any())).thenReturn(authContext);

    when(forms.resolveVersion("app-scm", "page-in", "form-in", 1)).thenReturn(sourceForm);
    when(forms.resolveVersion("app-scm", "page-inv", "form-inv", 1)).thenReturn(targetForm);
    when(relations.resolve(sourceForm, "rel_in_inv"))
        .thenReturn(
            new FormRelationTargetResolver.ResolvedRelation(
                sourceForm.document().relations().getFirst(), targetForm));

    var sourceCtx =
        new DnaInvocationContext(
            TENANT,
            ACTOR,
            null,
            sourceForm.resourceCode(),
            true,
            Set.of(),
            null,
            Set.of(),
            false,
            List.of(),
            Map.of());
    var targetCtx =
        new DnaInvocationContext(
            TENANT,
            ACTOR,
            null,
            targetForm.resourceCode(),
            true,
            Set.of(),
            null,
            Set.of(),
            false,
            List.of(),
            Map.of());
    when(contexts.forForm(sourceForm)).thenReturn(sourceCtx);
    when(contexts.forForm(targetForm)).thenReturn(targetCtx);
    when(contexts.workCalendars(TENANT)).thenReturn(null);

    var approvedSource =
        new ApplicationFormRecordView(
            "rec-in-1",
            1L,
            FormRecordState.SUBMITTED,
            Map.of(
                "items",
                List.of(
                    Map.of(
                        "id", "row-1", "version", 1L,
                        "values", Map.of("inventoryId", "inv-1", "qty", new BigDecimal("3"))),
                    Map.of(
                        "id", "row-2", "version", 1L,
                        "values", Map.of("inventoryId", "inv-2", "qty", new BigDecimal("4"))),
                    Map.of(
                        "id", "row-3", "version", 1L,
                        "values", Map.of("inventoryId", "inv-1", "qty", new BigDecimal("2"))))));

    var inv1 =
        new ApplicationFormRecordView(
            "inv-1", 1L, FormRecordState.SUBMITTED, Map.of("onHandQty", new BigDecimal("10")));
    var inv2 =
        new ApplicationFormRecordView(
            "inv-2", 1L, FormRecordState.SUBMITTED, Map.of("onHandQty", new BigDecimal("20")));
    when(records.get(targetForm, "inv-1")).thenReturn(inv1);
    when(records.get(targetForm, "inv-2")).thenReturn(inv2);
    when(records.updateInternal(eq(targetForm), eq("inv-1"), any()))
        .thenReturn(
            new ApplicationFormRecordMutationView(
                "inv-1",
                2L,
                FormRecordState.SUBMITTED,
                new ApplicationFormRecordView(
                    "inv-1", 2L, FormRecordState.SUBMITTED, Map.of("onHandQty", new BigDecimal("15")))));
    when(records.updateInternal(eq(targetForm), eq("inv-2"), any()))
        .thenReturn(
            new ApplicationFormRecordMutationView(
                "inv-2",
                2L,
                FormRecordState.SUBMITTED,
                new ApplicationFormRecordView(
                    "inv-2", 2L, FormRecordState.SUBMITTED, Map.of("onHandQty", new BigDecimal("24")))));
    when(executions.updatePin(any(), anyString())).thenReturn(true);

    var accepted =
        new AcceptedFormSubmission(
            sourceForm,
            new SubmitApplicationFormCommand(
                new ApplicationFormRuntimeIdentity("form-in", 1),
                "idem-1",
                null,
                null,
                "def-1",
                1,
                null,
                "Stock-In #1",
                Map.of(),
                Map.of(),
                List.of()),
            sourceCtx,
            new WorkflowInvocationContext(TENANT, ACTOR, true, Set.of(), Set.of()),
            null,
            null);
    var snapshot =
        new FormSubmissionJournal.Snapshot(
            new ApplicationFormSubmissionView(
                "sub-1",
                "Stock-In #1",
                "app-scm",
                "page-in",
                "form-in",
                1,
                "rec-in-1",
                1L,
                "def-1",
                1,
                null,
                "proc-1",
                "COMPLETED",
                "SUBMITTED",
                "COMPLETED",
                null,
                1,
                Instant.now(),
                Instant.now()),
            accepted,
            approvedSource);
    when(history.read(snapshot)).thenReturn(approvedSource);

    var spec =
        new Writeback(
            null,
            ConflictPolicy.PROTECT_FIELDS,
            List.of(
                new Assignment(
                    new Target(null, "onHandQty"),
                    new Value(Source.SNAPSHOT, null, new Target("items", "qty"), null, null),
                    WriteMode.ADD)),
            new RelatedTarget(
                "rel_in_inv", "inventoryId", "app-scm", "page-inv", "form-inv", 1, "items"));

    var executor =
        new FormWritebackExecutor(
            submissions,
            executions,
            plans,
            history,
            forms,
            relations,
            contexts,
            records,
            authorization,
            codec,
            null);

    return new Env(executor, executions, records, targetForm, inv2, snapshot, spec);
  }

  private static FormApprovalExecutionJournal.Work work(String commandJson) {
    return new FormApprovalExecutionJournal.Work(
        "work-1", "tok-1", TENANT, "sub-1", "WRITEBACK", "batch_add_inv", SIGNAL, commandJson, 1);
  }

  private static PublishedApplicationForm inventoryForm() {
    var doc =
        new ApplicationFormDocument(
            "1",
            List.of(
                new FormFieldDefinition(
                    "onHandQty",
                    "on_hand_qty",
                    "在手数量",
                    "在手数量",
                    FormFieldType.DECIMAL,
                    FormStorageMode.STORED,
                    true,
                    true,
                    null,
                    14,
                    2,
                    null,
                    List.of())),
            List.of(),
            List.of(),
            List.of());
    return new PublishedApplicationForm(
        TENANT,
        "app-scm",
        "page-inv",
        "库存台账",
        "form-inv",
        "库存台账",
        1,
        "app.runtime.page.inv",
        "model-inv",
        1,
        CHECKSUM,
        doc);
  }

  private static PublishedApplicationForm stockInForm(PublishedApplicationForm targetForm) {
    var detail =
        new FormDetailDefinition(
            "items",
            "scm_in_items",
            "入库明细",
            List.of(
                new FormFieldDefinition(
                    "inventoryId",
                    "inventory_id",
                    "库存台账",
                    "库存台账",
                    FormFieldType.UUID,
                    FormStorageMode.REFERENCE,
                    true,
                    true,
                    null,
                    null,
                    null,
                    null,
                    List.of()),
                new FormFieldDefinition(
                    "qty",
                    "qty",
                    "入库数量",
                    "入库数量",
                    FormFieldType.DECIMAL,
                    FormStorageMode.STORED,
                    true,
                    true,
                    null,
                    14,
                    2,
                    null,
                    List.of())),
            List.of());
    var rel =
        new FormRelationDefinition(
            "1",
            "rel_in_inv",
            FormRelationCardinality.MANY_TO_ONE,
            new FormRelationField("items", "inventoryId"),
            new FormRelationTarget("app-scm", "form-inv", "res-inv"),
            null,
            new FormReferenceView("onHandQty", List.of("onHandQty"), List.of("onHandQty"), null, false),
            List.of(),
            null,
            null);
    var doc =
        new ApplicationFormDocument(
            "1",
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(detail),
            List.of(),
            null,
            List.of(rel));
    return new PublishedApplicationForm(
        TENANT,
        "app-scm",
        "page-in",
        "采购入库单",
        "form-in",
        "采购入库单",
        1,
        "app.runtime.page.in",
        "model-in",
        1,
        CHECKSUM,
        doc,
        1,
        1L,
        List.of(new FormDetailBinding("items", "model-items", 1, CHECKSUM)));
  }

  private record Env(
      FormWritebackExecutor executor,
      FormApprovalExecutionJournal executions,
      ApplicationFormRecordServiceImpl records,
      PublishedApplicationForm targetForm,
      ApplicationFormRecordView inv2Record,
      FormSubmissionJournal.Snapshot snapshot,
      Writeback spec) {}
}
