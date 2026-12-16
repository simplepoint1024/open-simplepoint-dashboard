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

  @Test
  void fulfillmentWritebackUpdatesMatchedTargetDetailRowsAndParentAtomically() {
    var poDetail =
        new FormDetailDefinition(
            "items",
            "po_items",
            "采购明细",
            List.of(
                new FormFieldDefinition(
                    "qty", "qty", "订购数量", "订购数量", FormFieldType.DECIMAL, FormStorageMode.STORED,
                    true, true, null, 14, 2, null, List.of()),
                new FormFieldDefinition(
                    "receivedQty", "received_qty", "累计已入库", "累计已入库", FormFieldType.DECIMAL,
                    FormStorageMode.STORED, false, false, null, 14, 2, null, List.of())),
            List.of());
    var poDoc =
        new ApplicationFormDocument(
            "1",
            List.of(
                new FormFieldDefinition(
                    "receivedAmount", "received_amount", "已入库金额", "已入库金额", FormFieldType.DECIMAL,
                    FormStorageMode.STORED, false, false, null, 18, 2, null, List.of())),
            List.of(), List.of(), List.of(), List.of(poDetail), List.of(), null, List.of());
    var poForm =
        new PublishedApplicationForm(
            TENANT, "app-proc", "page-po", "采购订单", "form-po", "采购订单", 1,
            "app.runtime.page.po", "model-po", 1, CHECKSUM, poDoc, 1, 1L,
            List.of(new FormDetailBinding("items", "model-po-items", 1, CHECKSUM)));

    var inDetail =
        new FormDetailDefinition(
            "items",
            "in_items",
            "入库明细",
            List.of(
                new FormFieldDefinition(
                    "sourceRowId", "source_row_id", "来源行ID", "来源行ID", FormFieldType.STRING,
                    FormStorageMode.STORED, false, false, 64, null, null, null, List.of()),
                new FormFieldDefinition(
                    "qty", "qty", "本次入库数量", "本次入库数量", FormFieldType.DECIMAL,
                    FormStorageMode.STORED, true, true, null, 14, 2, null, List.of())),
            List.of());
    var inRel =
        new FormRelationDefinition(
            "1",
            "rel_in_po",
            FormRelationCardinality.MANY_TO_ONE,
            new FormRelationField(null, "purchaseOrderId"),
            new FormRelationTarget("app-proc", "form-po", "res-po"),
            null,
            new FormReferenceView("receivedAmount", List.of("receivedAmount"), List.of("receivedAmount"), null, false),
            List.of(), null, null);
    var inDoc =
        new ApplicationFormDocument(
            "1",
            List.of(
                new FormFieldDefinition(
                    "purchaseOrderId", "purchase_order_id", "采购订单", "采购订单", FormFieldType.UUID,
                    FormStorageMode.REFERENCE, false, false, null, null, null, null, List.of()),
                new FormFieldDefinition(
                    "totalAmount", "total_amount", "入库金额", "入库金额", FormFieldType.DECIMAL,
                    FormStorageMode.STORED, false, false, null, 18, 2, null, List.of())),
            List.of(), List.of(), List.of(), List.of(inDetail), List.of(), null, List.of(inRel));
    var inForm =
        new PublishedApplicationForm(
            TENANT, "app-scm", "page-in", "采购入库单", "form-in", "采购入库单", 1,
            "app.runtime.page.in", "model-in", 1, CHECKSUM, inDoc, 1, 1L,
            List.of(new FormDetailBinding("items", "model-in-items", 1, CHECKSUM)));

    var spec =
        new Writeback(
            null,
            ConflictPolicy.PROTECT_FIELDS,
            List.of(
                new Assignment(
                    new Target(null, "receivedAmount"),
                    new Value(Source.SNAPSHOT, null, new Target(null, "totalAmount"), null, null),
                    WriteMode.ADD),
                new Assignment(
                    new Target("items", "receivedQty"),
                    new Value(Source.SNAPSHOT, null, new Target("items", "qty"), null, null),
                    WriteMode.ADD)),
            new RelatedTarget(
                "rel_in_po", "purchaseOrderId", "app-proc", "page-po", "form-po", 1,
                "items", "items", "sourceRowId"));

    FormWritebackMapping.validateRelated(inForm, poForm, spec, Map.of(), Map.of());

    var sourceIn =
        new ApplicationFormRecordView(
            "in-1", 1L, FormRecordState.SUBMITTED,
            Map.of(
                "purchaseOrderId", "po-1",
                "totalAmount", new BigDecimal("50000"),
                "items", List.of(
                    Map.of("id", "ir-1", "version", 1L, "values", Map.of("sourceRowId", "pr-1", "qty", new BigDecimal("3"))),
                    Map.of("id", "ir-2", "version", 1L, "values", Map.of("sourceRowId", "pr-1", "qty", new BigDecimal("2"))))));
    var currentPo =
        new ApplicationFormRecordView(
            "po-1", 2L, FormRecordState.SUBMITTED,
            Map.of(
                "receivedAmount", new BigDecimal("10000"),
                "items", List.of(
                    Map.of("id", "pr-1", "version", 1L, "values", Map.of("qty", new BigDecimal("10"), "receivedQty", new BigDecimal("1"))),
                    Map.of("id", "pr-2", "version", 1L, "values", Map.of("qty", new BigDecimal("5"), "receivedQty", new BigDecimal("0"))))));

    var parentInputs =
        FormWritebackMapping.relatedParentInputs(
            inForm, poForm, spec, sourceIn, SIGNAL, Map.of(), Map.of(), null);
    var rowInputs =
        FormWritebackMapping.aggregateTargetDetailRows(
            inForm, poForm, spec, sourceIn, SIGNAL, Map.of(), Map.of(), null);
    var mutation =
        FormWritebackMapping.prepareRelatedDetailFulfillment(
            poForm, "items", parentInputs, rowInputs, currentPo, Map.of());

    assertThat(new BigDecimal(mutation.values().get("receivedAmount").toString()))
        .isEqualByComparingTo("60000");
    @SuppressWarnings("unchecked")
    var updatedRows = (List<Map<String, Object>>) mutation.values().get("items");
    assertThat(updatedRows).hasSize(2);
    // pr-1: 1 + (3 + 2) = 6; pr-2 untouched (empty values patch)
    assertThat(updatedRows.get(0)).containsEntry("id", "pr-1");
    @SuppressWarnings("unchecked")
    var row0Vals = (Map<String, Object>) updatedRows.get(0).get("values");
    assertThat(new BigDecimal(row0Vals.get("receivedQty").toString())).isEqualByComparingTo("6");
    assertThat(updatedRows.get(1)).containsEntry("id", "pr-2").containsEntry("values", Map.of());
    assertThat(mutation.changes()).hasSize(2);
  }

  @Test
  void relatedTargetAndTransitionsRoundTripThroughStrictObjectMapper() throws Exception {
    var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
    var target =
        new RelatedTarget(
            "rel_in_po", "purchaseOrderId", "app1", "page1", "form1", 3, "items", "items", "sourceRowId");
    String json = mapper.writeValueAsString(target);
    assertThat(json).doesNotContain("targetDetailFulfillment");
    assertThat(json).doesNotContain("relationSourceDetailId");
    var decoded = mapper.readValue(json, RelatedTarget.class);
    assertThat(decoded).isEqualTo(target);
  }

  private Env setup() {
    final var submissions = mock(FormSubmissionJournal.class);
    final var executions = mock(FormApprovalExecutionJournal.class);
    final var plans = mock(FormExecutionPlanJournal.class);
    final var history = mock(FormSubmissionHistory.class);
    final var forms = mock(PublishedApplicationFormResolver.class);
    final var relations = mock(FormRelationTargetResolver.class);
    final var contexts = mock(DnaInvocationContextFactory.class);
    final var records = mock(ApplicationFormRecordServiceImpl.class);
    final var authorization = mock(AuthorizationContextService.class);

    var targetForm = inventoryForm();
    final var sourceForm = stockInForm(targetForm);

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
