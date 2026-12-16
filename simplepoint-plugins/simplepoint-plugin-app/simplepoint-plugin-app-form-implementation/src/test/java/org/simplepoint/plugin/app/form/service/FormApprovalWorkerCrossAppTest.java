package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.ResourcePolicyContext;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormSubmissionView;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Step;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Trigger;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.SubmitApplicationFormCommand;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.workflow.api.model.WorkflowInvocationContext;
import org.simplepoint.security.context.AuthorizationContextService;

class FormApprovalWorkerCrossAppTest {
  private static final String CHECKSUM = "b".repeat(64);
  private static final String TENANT = "tenant-1";
  private static final String ACTOR = "user-1";

  @Test
  void createsCrossApplicationReceiptUnderTargetResourceAuthorizationAndAutoReferenceMapping() {
    final var executions = mock(FormApprovalExecutionJournal.class);
    final var submissions = mock(FormSubmissionJournal.class);
    final var authorization = mock(AuthorizationContextService.class);
    final var forms = mock(PublishedApplicationFormResolver.class);
    final var contexts = mock(DnaInvocationContextFactory.class);
    final var history = mock(FormSubmissionHistory.class);
    final var records = mock(ApplicationFormRecordServiceImpl.class);
    final var external = mock(FormExternalResultService.class);
    final var writebacks = mock(FormWritebackExecutor.class);
    final var refMappings = mock(FormAutomatedReferenceMappingResolver.class);
    final var codec = new FormSubmissionCodec(new ObjectMapper().findAndRegisterModules());

    var poForm = form("app-proc", "page-po", "form-po", "app.runtime.page.po", "orderTitle", null);
    final var stockInForm =
        form("app-scm", "page-in", "form-in", "app.runtime.page.in", "title", "purchaseOrderId");

    var receiptSpec =
        new FormExecutionRule.Spec(
            FormExecutionRule.Action.CREATE_RECEIPT,
            null,
            new FormExecutionRule.Receipt(
                "page-in",
                "form-in",
                1,
                "purchaseOrderId",
                Map.of("orderTitle", "title"),
                null,
                null,
                null,
                Map.of(),
                FormRecordState.DRAFT,
                Map.of(),
                "app-scm"),
            null);
    var plan =
        new FormExecutionPlan(
            List.of(
                new Step(
                    "push_stock_in",
                    "跨应用生成采购入库单",
                    new Trigger(TriggerKind.APPROVED, null),
                    receiptSpec,
                    null,
                    null,
                    null,
                    null,
                    null)));

    var sourceCtx =
        new DnaInvocationContext(
            TENANT,
            ACTOR,
            null,
            poForm.resourceCode(),
            true,
            Set.of(),
            null,
            Set.of(),
            false,
            List.of(),
            Map.of());
    var accepted =
        new AcceptedFormSubmission(
            poForm,
            new SubmitApplicationFormCommand(
                new ApplicationFormRuntimeIdentity("form-po", 1),
                "idem-po-1",
                null,
                null,
                "def-po",
                1,
                null,
                "PO-001",
                Map.of(),
                Map.of(),
                List.of()),
            sourceCtx,
            new WorkflowInvocationContext(TENANT, ACTOR, true, Set.of(), Set.of()),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            1,
            null,
            plan);
    var poRecId = "11111111-1111-4111-8111-111111111111";
    var poRecord =
        new ApplicationFormRecordView(
            poRecId, 1L, FormRecordState.SUBMITTED, Map.of("orderTitle", "华东交付采购单"));
    final var snapshot =
        new FormSubmissionJournal.Snapshot(
            new ApplicationFormSubmissionView(
                "sub-po-1",
                "PO-001",
                "app-proc",
                "page-po",
                "form-po",
                1,
                poRecId,
                1L,
                "def-po",
                1,
                null,
                "proc-po-1",
                "COMPLETED",
                "SUBMITTED",
                "COMPLETED",
                null,
                1,
                Instant.now(),
                Instant.now()),
            accepted,
            poRecord);

    final var work =
        new FormApprovalExecutionJournal.Work(
            "work-po-1",
            "tok-1",
            TENANT,
            "sub-po-1",
            "RECEIPT",
            "push_stock_in",
            new FormExecutionPlanJournal.Signal(
                "approved", TriggerKind.APPROVED, Instant.now(), "proc-po-1", null),
            null,
            1);

    var authContext = new AuthorizationContext();
    authContext.setUserId(ACTOR);
    authContext.setScopeType(AuthorizationScopeType.TENANT);
    authContext.setIsAdministrator(true);
    authContext.setAttributes(Map.of("X-Tenant-Id", TENANT));

    when(executions.due()).thenReturn(List.of("work-po-1"));
    when(executions.claim("work-po-1")).thenReturn(work);
    when(submissions.snapshot("sub-po-1", TENANT)).thenReturn(snapshot);
    when(authorization.checkedCalculate(any(), any(), org.mockito.ArgumentMatchers.isNull(), any())).thenReturn(authContext);
    when(forms.resolveVersion("app-proc", "page-po", "form-po", 1)).thenReturn(poForm);
    when(forms.resolveVersion("app-scm", "page-in", "form-in", 1)).thenReturn(stockInForm);
    when(contexts.forForm(poForm)).thenReturn(sourceCtx);
    when(history.read(any())).thenReturn(poRecord);
    when(refMappings.resolveForCreate(eq(stockInForm), any()))
        .thenAnswer(
            inv ->
                new FormAutomatedReferenceMappingResolver.ResolvedWrite(
                    inv.getArgument(1), null));
    when(executions.pin(eq(work), any())).thenReturn(true);

    var capturedResourceCode = new AtomicReference<String>();
    when(records.captureCreate(eq(stockInForm), any()))
        .thenAnswer(
            inv -> {
              capturedResourceCode.set(ResourcePolicyContext.get());
              return new ApplicationFormRecordView(
                  "stock-in-rec-1", 1L, FormRecordState.DRAFT, Map.of());
            });

    var worker =
        new FormApprovalWorker(
            executions,
            submissions,
            authorization,
            forms,
            contexts,
            history,
            records,
            codec,
            external,
            writebacks,
            null,
            null,
            null,
            refMappings);

    worker.dispatch();

    assertThat(capturedResourceCode.get()).isEqualTo("app.runtime.page.in");
    var cmdCaptor = ArgumentCaptor.forClass(CreateApplicationFormRecordCommand.class);
    verify(records).captureCreate(eq(stockInForm), cmdCaptor.capture());
    assertThat(cmdCaptor.getValue().values())
        .containsEntry("title", "华东交付采购单")
        .containsEntry("purchaseOrderId", poRecId);
    assertThat(cmdCaptor.getValue().state()).isEqualTo(FormRecordState.DRAFT);
    verify(refMappings).resolveForCreate(eq(stockInForm), any());
    verify(executions).created(work, "stock-in-rec-1");
  }

  private static PublishedApplicationForm form(
      String appId,
      String pageId,
      String formId,
      String resourceCode,
      String textFieldId,
      String sourceLinkFieldId) {
    var fields = new java.util.ArrayList<FormFieldDefinition>();
    fields.add(
        new FormFieldDefinition(
            textFieldId,
            textFieldId,
            textFieldId,
            textFieldId,
            FormFieldType.STRING,
            FormStorageMode.STORED,
            false,
            false,
            200,
            null,
            null,
            null,
            List.of()));
    var relations = new java.util.ArrayList<org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition>();
    if (sourceLinkFieldId != null) {
      fields.add(
          new FormFieldDefinition(
              sourceLinkFieldId,
              sourceLinkFieldId,
              sourceLinkFieldId,
              sourceLinkFieldId,
              FormFieldType.UUID,
              FormStorageMode.REFERENCE,
              false,
              false,
              null,
              null,
              null,
              null,
              List.of()));
      relations.add(
          new org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition(
              "1",
              "rel_in_po",
              org.simplepoint.plugin.app.form.api.model.relation.FormRelationCardinality.MANY_TO_ONE,
              new org.simplepoint.plugin.app.form.api.model.relation.FormRelationField(
                  null, sourceLinkFieldId),
              new org.simplepoint.plugin.app.form.api.model.relation.FormRelationTarget(
                  "app-proc", "form-po", "res-po"),
              null,
              new org.simplepoint.plugin.app.form.api.model.relation.FormReferenceView(
                  "orderTitle", List.of("orderTitle"), List.of("orderTitle"), null, false),
              List.of(),
              null,
              null));
    }
    var doc =
        new ApplicationFormDocument(
            "1", fields, List.of(), List.of(), List.of(), List.of(), List.of(), null, relations);
    return new PublishedApplicationForm(
        TENANT, appId, pageId, pageId, formId, formId, 1, resourceCode, "model-" + formId, 1, CHECKSUM, doc);
  }
}
