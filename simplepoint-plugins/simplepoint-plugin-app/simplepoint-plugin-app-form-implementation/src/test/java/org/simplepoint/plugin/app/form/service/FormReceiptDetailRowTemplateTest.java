package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.calculation.FormulaEngine;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormSubmissionView;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormCalculation;
import org.simplepoint.plugin.app.form.api.model.FormChoiceOption;
import org.simplepoint.plugin.app.form.api.model.FormCondition;
import org.simplepoint.plugin.app.form.api.model.FormConditionOperator;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Source;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Step;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Target;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Trigger;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Value;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Action;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Binding;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.DetailRowTemplate;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Receipt;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Spec;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormFieldWritePolicy;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValidationConstraint;
import org.simplepoint.plugin.app.form.api.model.FormValidationConstraint.Kind;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.api.model.SubmitApplicationFormCommand;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.plugin.workflow.api.model.WorkflowInvocationContext;
import org.simplepoint.security.context.AuthorizationContextService;

class FormReceiptDetailRowTemplateTest {
  private static final String TENANT = "tenant-fin";
  private static final String APP = "app-fin";
  private static final String ACTOR = "user-fin";
  private static final String CHECKSUM = "e".repeat(64);
  private static final Instant DECIDED_AT = Instant.parse("2026-12-17T09:19:21.123456789Z");

  private final PublishedApplicationForm expenseClaimForm = expenseClaimForm();
  private final PublishedApplicationForm glVoucherForm = glVoucherForm();
  private final FormExecutionRuleStore.Scope scope =
      new FormExecutionRuleStore.Scope(expenseClaimForm, new Binding(1, "wf_expense_claim", 1));
  private final FormSubmissionCodec codec =
      new FormSubmissionCodec(new ObjectMapper().findAndRegisterModules());

  @Test
  void legacyReceiptAndReceiptPlanJsonDeserializeWithoutValueFieldsOrDetailRowTemplates() {
    String legacyReceiptJson =
        """
        {
          "targetPageId": "page_gl_vouchers",
          "targetFormId": "fin_gl_vouchers",
          "targetFormVersion": 1,
          "sourceRecordField": "sourceRecordId",
          "fields": {"claimTitle": "summary"},
          "sourceDetailId": null,
          "targetDetailId": null,
          "sourceRowField": null,
          "detailFields": {},
          "targetState": "DRAFT",
          "constants": {"sourceType": {"kind": "STRING", "value": "EXPENSE_CLAIM"}}
        }
        """;
    Receipt deserializedReceipt = codec.read(legacyReceiptJson, Receipt.class);
    assertThat(deserializedReceipt.valueFields()).isEmpty();
    assertThat(deserializedReceipt.detailRowTemplates()).isEmpty();
    assertThat(deserializedReceipt.fields()).containsEntry("claimTitle", "summary");
    String reserializedReceipt = codec.write(deserializedReceipt);
    assertThat(reserializedReceipt).doesNotContain("valueFields");
    assertThat(reserializedReceipt).doesNotContain("detailRowTemplates");

    String legacyPlanJson =
        """
        {
          "revision": 1,
          "tenantId": "tenant-fin",
          "applicationId": "app-fin",
          "sourcePageId": "page_expense_claims",
          "sourceFormId": "fin_expense_claims",
          "sourceFormVersion": 1,
          "definitionId": "wf_expense_claim",
          "definitionVersion": 1,
          "targetApplicationId": "app-fin",
          "targetPageId": "page_gl_vouchers",
          "targetFormId": "fin_gl_vouchers",
          "targetFormVersion": 1,
          "sourceRecordField": "sourceRecordId",
          "fields": {"claimTitle": "summary"},
          "detail": null,
          "targetState": "DRAFT",
          "constants": {}
        }
        """;
    FormExecutionRules.ReceiptPlan deserializedPlan =
        codec.read(legacyPlanJson, FormExecutionRules.ReceiptPlan.class);
    assertThat(deserializedPlan.valueFields()).isEmpty();
    assertThat(deserializedPlan.detailRowTemplates()).isEmpty();
    String reserializedPlan = codec.write(deserializedPlan);
    assertThat(reserializedPlan).doesNotContain("valueFields");
    assertThat(reserializedPlan).doesNotContain("detailRowTemplates");

    Receipt modernReceipt =
        glVoucherReceipt("COALESCE([totalAmount], 0) - COALESCE([invoiceDeductibleTax], 0)");
    Receipt roundTripped = codec.read(codec.write(modernReceipt), Receipt.class);
    assertThat(roundTripped).isEqualTo(modernReceipt);
    assertThat(roundTripped.valueFields()).containsKeys("voucherDate", "approvedAt", "summary");
    assertThat(roundTripped.detailRowTemplates()).hasSize(3);
  }

  @Test
  void generatesBalancedGlVoucherDraftWithDeductibleVatInvoice() {
    Receipt receipt =
        glVoucherReceipt("COALESCE([totalAmount], 0) - COALESCE([invoiceDeductibleTax], 0)");
    FormExecutionRules.ReceiptPlan plan = compile(receipt);
    FormExecutionRuleService.validateReceiptBindings(
        expenseClaimForm, glVoucherForm, plan, Map.of(), Map.of());

    ApplicationFormRecordView claim =
        claimRecord("claim-1", "华东差旅报销", "636.00", "36.00", "10.00");
    Map<String, Object> generated =
        FormApprovalMapping.create(
            plan, expenseClaimForm, glVoucherForm, claim, Map.of(), DECIDED_AT, TriggerKind.APPROVED);

    assertThat(generated)
        .containsEntry("sourceRecordId", "claim-1")
        .containsEntry("sourceType", "EXPENSE_CLAIM")
        .containsEntry("voucherDate", "2026-12-17")
        .containsEntry("approvedAt", "2026-12-17T09:19:21.123456Z")
        .containsEntry("approvalDecision", "APPROVED")
        .containsEntry("summary", "费用报销-华东差旅报销");

    List<Map<String, Object>> entries = extractEntryValues(generated);
    assertThat(entries).hasSize(3);
    assertThat(entries.get(0))
        .containsEntry("accountCode", "6602")
        .containsEntry("lineSummary", "华东差旅报销")
        .containsEntry("debitAmount", "600.00")
        .containsEntry("creditAmount", "0.00");
    assertThat(entries.get(1))
        .containsEntry("accountCode", "22210101")
        .containsEntry("lineSummary", "进项税额")
        .containsEntry("debitAmount", "36.00")
        .containsEntry("creditAmount", "0.00");
    assertThat(entries.get(2))
        .containsEntry("accountCode", "2241")
        .containsEntry("lineSummary", "华东差旅报销")
        .containsEntry("debitAmount", "0.00")
        .containsEntry("creditAmount", "636.00");

    assertBalancedVoucherAndTargetConstraints(generated, new BigDecimal("636.00"));
  }

  @Test
  void generatesTwoLineGlVoucherWhenDeductibleVatIsZeroOrNull() {
    List<String> formulas =
        List.of(
            "COALESCE([totalAmount], 0) - COALESCE([invoiceDeductibleTax], 0)",
            "IF([invoiceDeductibleTax] > 0, [totalAmount] - [invoiceDeductibleTax], [totalAmount])",
            "[totalAmount] - [invoiceDeductibleTax]");

    for (String formula : formulas) {
      FormExecutionRules.ReceiptPlan plan = compile(glVoucherReceipt(formula));
      FormExecutionRuleService.validateReceiptBindings(
          expenseClaimForm, glVoucherForm, plan, Map.of(), Map.of());

      for (String taxValue : new String[] {"0.00", null}) {
        ApplicationFormRecordView claim =
            claimRecord("claim-no-vat", "普通费用报销", "424.00", taxValue, "0.00");
        Map<String, Object> generated =
            FormApprovalMapping.create(
                plan,
                expenseClaimForm,
                glVoucherForm,
                claim,
                Map.of(),
                DECIDED_AT,
                TriggerKind.APPROVED);

        List<Map<String, Object>> entries = extractEntryValues(generated);
        assertThat(entries).hasSize(2);
        assertThat(entries.get(0))
            .containsEntry("accountCode", "6602")
            .containsEntry("debitAmount", "424.00")
            .containsEntry("creditAmount", "0.00");
        assertThat(entries.get(1))
            .containsEntry("accountCode", "2241")
            .containsEntry("debitAmount", "0.00")
            .containsEntry("creditAmount", "424.00");

        assertBalancedVoucherAndTargetConstraints(generated, new BigDecimal("424.00"));
      }
    }
  }

  @Test
  void generatesBalancedGlVoucherWithMixedPartialInvoice() {
    FormExecutionRules.ReceiptPlan plan =
        compile(glVoucherReceipt("COALESCE([totalAmount], 0) - COALESCE([invoiceDeductibleTax], 0)"));
    ApplicationFormRecordView claim =
        claimRecord("claim-mixed", "混合发票报销", "1000.00", "36.00", "0.00");
    Map<String, Object> generated =
        FormApprovalMapping.create(
            plan, expenseClaimForm, glVoucherForm, claim, Map.of(), DECIDED_AT, TriggerKind.APPROVED);

    List<Map<String, Object>> entries = extractEntryValues(generated);
    assertThat(entries).hasSize(3);
    assertThat(entries.get(0))
        .containsEntry("accountCode", "6602")
        .containsEntry("debitAmount", "964.00")
        .containsEntry("creditAmount", "0.00");
    assertThat(entries.get(1))
        .containsEntry("accountCode", "22210101")
        .containsEntry("debitAmount", "36.00")
        .containsEntry("creditAmount", "0.00");
    assertThat(entries.get(2))
        .containsEntry("accountCode", "2241")
        .containsEntry("debitAmount", "0.00")
        .containsEntry("creditAmount", "1000.00");

    assertBalancedVoucherAndTargetConstraints(generated, new BigDecimal("1000.00"));
  }

  @Test
  void approvalWorkerDispatchesBalancedGlVoucherWithSignalDecidedAtIntoDateField() {
    final var executions = mock(FormApprovalExecutionJournal.class);
    final var submissions = mock(FormSubmissionJournal.class);
    final var authorization = mock(AuthorizationContextService.class);
    final var forms = mock(PublishedApplicationFormResolver.class);
    final var contexts = mock(DnaInvocationContextFactory.class);
    final var history = mock(FormSubmissionHistory.class);
    final var records = mock(ApplicationFormRecordServiceImpl.class);
    final var external = mock(FormExternalResultService.class);
    final var writebacks = mock(FormWritebackExecutor.class);

    Spec receiptSpec =
        new Spec(
            Action.CREATE_RECEIPT,
            null,
            glVoucherReceipt("COALESCE([totalAmount], 0) - COALESCE([invoiceDeductibleTax], 0)"),
            null);
    FormExecutionPlan executionPlan =
        new FormExecutionPlan(
            List.of(
                new Step(
                    "gen_gl_voucher",
                    "自动生成财务凭证草稿",
                    new Trigger(TriggerKind.APPROVED, null),
                    receiptSpec,
                    null,
                    null)));

    DnaInvocationContext sourceCtx =
        new DnaInvocationContext(
            TENANT,
            ACTOR,
            null,
            expenseClaimForm.resourceCode(),
            true,
            Set.of(),
            null,
            Set.of(),
            false,
            List.of(),
            Map.of());
    AcceptedFormSubmission accepted =
        new AcceptedFormSubmission(
            expenseClaimForm,
            new SubmitApplicationFormCommand(
                new ApplicationFormRuntimeIdentity("fin_expense_claims", 1),
                "idem-exp-1",
                null,
                null,
                "wf_expense_claim",
                1,
                null,
                "华东差旅报销",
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
            executionPlan);
    ApplicationFormRecordView claim =
        claimRecord("claim-worker-1", "华东差旅报销", "636.00", "36.00", "0.00");
    final var snapshot =
        new FormSubmissionJournal.Snapshot(
            new ApplicationFormSubmissionView(
                "sub-exp-1",
                "华东差旅报销",
                APP,
                "page_expense_claims",
                "fin_expense_claims",
                1,
                "claim-worker-1",
                1L,
                "wf_expense_claim",
                1,
                null,
                "proc-exp-1",
                "COMPLETED",
                "SUBMITTED",
                "TERMINAL",
                null,
                1,
                DECIDED_AT,
                DECIDED_AT),
            accepted,
            claim);
    final var work =
        new FormApprovalExecutionJournal.Work(
            "exec-vch-1",
            "tok-vch-1",
            TENANT,
            "sub-exp-1",
            FormApprovalExecutionJournal.CREATE,
            "gen_gl_voucher",
            new FormExecutionPlanJournal.Signal(
                "approved", TriggerKind.APPROVED, DECIDED_AT, "proc-exp-1", null),
            null,
            1);

    var authContext = new AuthorizationContext();
    authContext.setUserId(ACTOR);
    authContext.setScopeType(AuthorizationScopeType.TENANT);
    authContext.setIsAdministrator(true);
    authContext.setAttributes(Map.of("X-Tenant-Id", TENANT));

    when(executions.due()).thenReturn(List.of("exec-vch-1"));
    when(executions.claim("exec-vch-1")).thenReturn(work);
    when(submissions.snapshot("sub-exp-1", TENANT)).thenReturn(snapshot);
    when(authorization.checkedCalculate(any(), any(), isNull(), any())).thenReturn(authContext);
    when(forms.resolveVersion(APP, "page_expense_claims", "fin_expense_claims", 1))
        .thenReturn(expenseClaimForm);
    when(forms.resolveVersion(APP, "page_gl_vouchers", "fin_gl_vouchers", 1))
        .thenReturn(glVoucherForm);
    when(contexts.forForm(expenseClaimForm)).thenReturn(sourceCtx);
    when(history.read(any())).thenReturn(claim);
    when(executions.pin(eq(work), any())).thenReturn(true);
    when(records.captureCreate(eq(glVoucherForm), any(CreateApplicationFormRecordCommand.class)))
        .thenReturn(
            new ApplicationFormRecordView("vch-created-1", 1L, FormRecordState.DRAFT, Map.of()));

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
            writebacks);
    worker.dispatch();

    var captor = ArgumentCaptor.forClass(CreateApplicationFormRecordCommand.class);
    verify(records).captureCreate(eq(glVoucherForm), captor.capture());
    CreateApplicationFormRecordCommand created = captor.getValue();
    assertThat(created.state()).isEqualTo(FormRecordState.DRAFT);
    assertThat(created.values())
        .containsEntry("voucherDate", "2026-12-17")
        .containsEntry("sourceType", "EXPENSE_CLAIM")
        .containsEntry("sourceRecordId", "claim-worker-1");
    assertBalancedVoucherAndTargetConstraints(created.values(), new BigDecimal("636.00"));
    verify(executions).created(work, "vch-created-1");
  }

  @Test
  void rejectsHiddenOrMaskedSourceFieldsInWhenDetailRowTemplatesAndValueFields() {
    FormExecutionRules.ReceiptPlan plan =
        compile(glVoucherReceipt("COALESCE([totalAmount], 0) - COALESCE([invoiceDeductibleTax], 0)"));
    ApplicationFormRecordView claim =
        claimRecord("claim-sec-1", "涉密报销", "636.00", "36.00", "99.00");

    // 1. HIDDEN or MASKED source field referenced by DetailRowTemplate.when and CALCULATION
    for (String restricted : List.of("HIDDEN", "MASKED")) {
      Map<String, String> taxPolicy =
          Map.of(
              policyKey(expenseClaimForm.physicalModelId(), "invoiceDeductibleTax"), restricted);
      assertThatThrownBy(
              () ->
                  FormExecutionRuleService.validateReceiptBindings(
                      expenseClaimForm, glVoucherForm, plan, taxPolicy, Map.of()))
          .isInstanceOfSatisfying(
              ApplicationFormException.class,
              ex ->
                  assertThat(ex.errorCode())
                      .isEqualTo(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED));
      assertThatThrownBy(
              () ->
                  FormApprovalMapping.create(
                      plan,
                      expenseClaimForm,
                      glVoucherForm,
                      claim,
                      taxPolicy,
                      DECIDED_AT,
                      TriggerKind.APPROVED))
          .isInstanceOfSatisfying(
              ApplicationFormException.class,
              ex ->
                  assertThat(ex.errorCode())
                      .isEqualTo(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED));
    }

    // 2. MASKED source field in an UNTAKEN IF branch inside a DetailRowTemplate calculation
    FormExecutionRules.ReceiptPlan untakenBranchPlan =
        compile(
            glVoucherReceipt(
                "IF([totalAmount] > 0, [totalAmount] - COALESCE([invoiceDeductibleTax], 0),"
                    + " [secretAmount])"));
    Map<String, String> secretPolicy =
        Map.of(policyKey(expenseClaimForm.physicalModelId(), "secretAmount"), "MASKED");
    assertThatThrownBy(
            () ->
                FormExecutionRuleService.validateReceiptBindings(
                    expenseClaimForm, glVoucherForm, untakenBranchPlan, secretPolicy, Map.of()))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            ex ->
                assertThat(ex.errorCode())
                    .isEqualTo(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED));
    assertThatThrownBy(
            () ->
                FormApprovalMapping.create(
                    untakenBranchPlan,
                    expenseClaimForm,
                    glVoucherForm,
                    claim,
                    secretPolicy,
                    DECIDED_AT,
                    TriggerKind.APPROVED))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            ex ->
                assertThat(ex.errorCode())
                    .isEqualTo(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED));

    // 3. HIDDEN source field referenced by Receipt.valueFields
    Map<String, String> titlePolicy =
        Map.of(policyKey(expenseClaimForm.physicalModelId(), "claimTitle"), "HIDDEN");
    assertThatThrownBy(
            () ->
                FormExecutionRuleService.validateReceiptBindings(
                    expenseClaimForm, glVoucherForm, plan, titlePolicy, Map.of()))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            ex ->
                assertThat(ex.errorCode())
                    .isEqualTo(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED));

    // 4. Absent key in record.values() (DNA omitted a hidden field) must fail closed
    ApplicationFormRecordView omittedTax =
        new ApplicationFormRecordView(
            "claim-omitted",
            1L,
            FormRecordState.SUBMITTED,
            Map.of("claimTitle", "缺失字段", "totalAmount", "424.00", "secretAmount", "0.00"));
    assertThatThrownBy(
            () ->
                FormApprovalMapping.create(
                    plan,
                    expenseClaimForm,
                    glVoucherForm,
                    omittedTax,
                    Map.of(),
                    DECIDED_AT,
                    TriggerKind.APPROVED))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            ex ->
                assertThat(ex.errorCode())
                    .isEqualTo(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED));
  }

  @Test
  void rejectsInvalidDetailRowTemplateContractsAndReceiptConflicts() {
    DetailRowTemplate validTemplate =
        new DetailRowTemplate(
            "entries",
            null,
            Map.of("accountCode", constant(FormValueKind.STRING, "6602")));

    // Blank targetDetailId or empty fields on DetailRowTemplate
    assertThatThrownBy(
            () ->
                new DetailRowTemplate(
                    " ", null, Map.of("accountCode", constant(FormValueKind.STRING, "6602"))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new DetailRowTemplate("entries", null, Map.of()))
        .isInstanceOf(IllegalArgumentException.class);

    // Exceeding bounded template count (41 > 40)
    List<DetailRowTemplate> tooMany = new ArrayList<>();
    for (int i = 0; i <= Receipt.MAX_DETAIL_ROW_TEMPLATES; i++) {
      tooMany.add(validTemplate);
    }
    assertThatThrownBy(
            () ->
                new Receipt(
                    "page_gl_vouchers",
                    "fin_gl_vouchers",
                    1,
                    "sourceRecordId",
                    Map.of(),
                    null,
                    null,
                    null,
                    Map.of(),
                    FormRecordState.DRAFT,
                    Map.of(),
                    APP,
                    Map.of(),
                    tooMany))
        .isInstanceOf(IllegalArgumentException.class);

    // Combining detailRowTemplates with sourceDetailId (1-to-1 copy or fan-out)
    assertThatThrownBy(
            () ->
                new Receipt(
                    "page_gl_vouchers",
                    "fin_gl_vouchers",
                    1,
                    "sourceRecordId",
                    Map.of(),
                    "claimLines",
                    null,
                    null,
                    Map.of("amount", "summary"),
                    FormRecordState.DRAFT,
                    Map.of(),
                    APP,
                    Map.of(),
                    List.of(validTemplate)))
        .isInstanceOf(IllegalArgumentException.class);

    // Also guard ReceiptPlan directly against combining detail and detailRowTemplates
    assertThatThrownBy(
            () ->
                new FormExecutionRules.ReceiptPlan(
                    1,
                    TENANT,
                    APP,
                    "page_expense_claims",
                    "fin_expense_claims",
                    1,
                    "wf_expense_claim",
                    1,
                    APP,
                    "page_gl_vouchers",
                    "fin_gl_vouchers",
                    1,
                    "sourceRecordId",
                    Map.of(),
                    new FormExecutionRules.ReceiptDetail(
                        "claimLines", null, null, Map.of("amount", "summary")),
                    FormRecordState.DRAFT,
                    Map.of(),
                    Map.of(),
                    List.of(validTemplate)))
        .isInstanceOf(IllegalArgumentException.class);

    // Invalid targetDetailId on target form
    Receipt unknownDetailReceipt =
        new Receipt(
            "page_gl_vouchers",
            "fin_gl_vouchers",
            1,
            "sourceRecordId",
            Map.of(),
            null,
            null,
            null,
            Map.of(),
            FormRecordState.DRAFT,
            Map.of(),
            APP,
            Map.of(),
            List.of(
                new DetailRowTemplate(
                    "nonexistent_detail",
                    null,
                    Map.of("accountCode", constant(FormValueKind.STRING, "6602")))));
    FormExecutionRules.ReceiptPlan unknownDetailPlan = compile(unknownDetailReceipt);
    assertThatThrownBy(
            () ->
                FormExecutionRuleService.validateReceiptBindings(
                    expenseClaimForm, glVoucherForm, unknownDetailPlan, Map.of(), Map.of()))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApplicationFormErrorCode.RECORD_INVALID));

    // Non-writable (COMPUTED) target detail field rejected at validation
    Receipt computedDetailReceipt =
        new Receipt(
            "page_gl_vouchers",
            "fin_gl_vouchers",
            1,
            "sourceRecordId",
            Map.of(),
            null,
            null,
            null,
            Map.of(),
            FormRecordState.DRAFT,
            Map.of(),
            APP,
            Map.of(),
            List.of(
                new DetailRowTemplate(
                    "entries",
                    null,
                    Map.of("netAmount", constant(FormValueKind.DECIMAL, "10.00")))));
    FormExecutionRules.ReceiptPlan computedDetailPlan = compile(computedDetailReceipt);
    assertThatThrownBy(
            () ->
                FormExecutionRuleService.validateReceiptBindings(
                    expenseClaimForm, glVoucherForm, computedDetailPlan, Map.of(), Map.of()))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            ex ->
                assertThat(ex.errorCode())
                    .isEqualTo(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED));

    // Target detail field denied write access (VISIBLE = read-only) by targetPolicy rejected
    Receipt validVoucherReceipt =
        glVoucherReceipt("COALESCE([totalAmount], 0) - COALESCE([invoiceDeductibleTax], 0)");
    Map<String, String> readOnlyTargetPolicy =
        Map.of(policyKey("model_gl_voucher_entries", "accountCode"), "VISIBLE");
    assertThatThrownBy(
            () ->
                FormExecutionRuleService.validateReceiptBindings(
                    expenseClaimForm,
                    glVoucherForm,
                    compile(validVoucherReceipt),
                    Map.of(),
                    readOnlyTargetPolicy))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            ex ->
                assertThat(ex.errorCode())
                    .isEqualTo(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED));

    // Incompatible DECIDED_AT mapped to STRING field rejected
    Receipt badTimeReceipt =
        new Receipt(
            "page_gl_vouchers",
            "fin_gl_vouchers",
            1,
            "sourceRecordId",
            Map.of(),
            null,
            null,
            null,
            Map.of(),
            FormRecordState.DRAFT,
            Map.of(),
            APP,
            Map.of("summary", new Value(Source.DECIDED_AT, null, null, null, null)),
            List.of());
    assertThatThrownBy(
            () ->
                FormExecutionRuleService.validateReceiptBindings(
                    expenseClaimForm, glVoucherForm, compile(badTimeReceipt), Map.of(), Map.of()))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApplicationFormErrorCode.RECORD_INVALID));

    // Conflicting target between constants and valueFields rejected at compile time
    Receipt conflictingReceipt =
        new Receipt(
            "page_gl_vouchers",
            "fin_gl_vouchers",
            1,
            "sourceRecordId",
            Map.of(),
            null,
            null,
            null,
            Map.of(),
            FormRecordState.DRAFT,
            Map.of("summary", new FormValue(FormValueKind.STRING, "A")),
            APP,
            Map.of("summary", constant(FormValueKind.STRING, "B")),
            List.of());
    assertThatThrownBy(() -> compile(conflictingReceipt))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApplicationFormErrorCode.RECORD_INVALID));
  }

  private Receipt glVoucherReceipt(String expenseDebitFormula) {
    FormCondition hasDeductibleTax =
        new FormCondition(
            FormConditionOperator.GREATER_THAN,
            "invoiceDeductibleTax",
            List.of(new FormValue(FormValueKind.DECIMAL, "0")),
            List.of());

    var valueFields = new LinkedHashMap<String, Value>();
    valueFields.put("voucherDate", new Value(Source.DECIDED_AT, null, null, null, null));
    valueFields.put("approvedAt", new Value(Source.DECIDED_AT, null, null, null, null));
    valueFields.put("approvalDecision", new Value(Source.DECISION, null, null, null, null));
    valueFields.put(
        "summary",
        new Value(
            Source.CALCULATION,
            null,
            null,
            new FormCalculation("1", "CONCAT(\"费用报销-\", [claimTitle])"),
            null));

    DetailRowTemplate expenseRow =
        new DetailRowTemplate(
            "entries",
            null,
            orderedFields(
                "accountCode",
                constant(FormValueKind.STRING, "6602"),
                "lineSummary",
                snapshot("claimTitle"),
                "debitAmount",
                calculation(expenseDebitFormula),
                "creditAmount",
                constant(FormValueKind.DECIMAL, "0.00")));
    DetailRowTemplate inputTaxRow =
        new DetailRowTemplate(
            "entries",
            hasDeductibleTax,
            orderedFields(
                "accountCode",
                constant(FormValueKind.STRING, "22210101"),
                "lineSummary",
                constant(FormValueKind.STRING, "进项税额"),
                "debitAmount",
                snapshot("invoiceDeductibleTax"),
                "creditAmount",
                constant(FormValueKind.DECIMAL, "0.00")));
    DetailRowTemplate payableRow =
        new DetailRowTemplate(
            "entries",
            null,
            orderedFields(
                "accountCode",
                constant(FormValueKind.STRING, "2241"),
                "lineSummary",
                snapshot("claimTitle"),
                "debitAmount",
                constant(FormValueKind.DECIMAL, "0.00"),
                "creditAmount",
                snapshot("totalAmount")));

    return new Receipt(
        "page_gl_vouchers",
        "fin_gl_vouchers",
        1,
        "sourceRecordId",
        Map.of(),
        null,
        null,
        null,
        Map.of(),
        FormRecordState.DRAFT,
        Map.of("sourceType", new FormValue(FormValueKind.STRING, "EXPENSE_CLAIM")),
        APP,
        valueFields,
        List.of(expenseRow, inputTaxRow, payableRow));
  }

  private void assertBalancedVoucherAndTargetConstraints(
      Map<String, Object> generated, BigDecimal expectedTotal) {
    List<Map<String, Object>> entryValues = extractEntryValues(generated);
    var engine = new FormulaEngine();
    BigDecimal totalDebit =
        (BigDecimal)
            engine
                .compile("SUM([entries.debitAmount])")
                .evaluate(
                    Map.of(
                        "entries.debitAmount",
                        entryValues.stream().map(row -> row.get("debitAmount")).toList()));
    BigDecimal totalCredit =
        (BigDecimal)
            engine
                .compile("SUM([entries.creditAmount])")
                .evaluate(
                    Map.of(
                        "entries.creditAmount",
                        entryValues.stream().map(row -> row.get("creditAmount")).toList()));
    assertThat(totalDebit).isEqualByComparingTo(expectedTotal);
    assertThat(totalCredit).isEqualByComparingTo(expectedTotal);
    assertThat(totalDebit).isEqualByComparingTo(totalCredit);

    var parentValues = new LinkedHashMap<String, Object>(generated);
    parentValues.remove("entries");
    parentValues.put("totalDebit", totalDebit.setScale(2).toPlainString());
    parentValues.put("totalCredit", totalCredit.setScale(2).toPlainString());
    FormAggregateValidation.validate(
        glVoucherForm.document(), parentValues, Map.of("entries", entryValues));
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> extractEntryValues(Map<String, Object> generated) {
    List<Map<String, Object>> rawRows = (List<Map<String, Object>>) generated.get("entries");
    assertThat(rawRows).isNotNull();
    return rawRows.stream().map(row -> (Map<String, Object>) row.get("values")).toList();
  }

  private FormExecutionRules.ReceiptPlan compile(Receipt receipt) {
    return FormExecutionRules.compile(
            scope, new Spec(Action.CREATE_RECEIPT, null, receipt, null), 1)
        .receipt();
  }

  private static ApplicationFormRecordView claimRecord(
      String id, String title, String totalAmount, String deductibleTax, String secretAmount) {
    var values = new LinkedHashMap<String, Object>();
    values.put("claimTitle", title);
    values.put("totalAmount", totalAmount);
    values.put("invoiceDeductibleTax", deductibleTax);
    values.put("secretAmount", secretAmount);
    return new ApplicationFormRecordView(id, 1L, FormRecordState.SUBMITTED, values);
  }

  private static Map<String, Value> orderedFields(Object... pairs) {
    var map = new LinkedHashMap<String, Value>();
    for (int i = 0; i < pairs.length; i += 2) {
      map.put((String) pairs[i], (Value) pairs[i + 1]);
    }
    return map;
  }

  private static Value constant(FormValueKind kind, String value) {
    return new Value(Source.CONSTANT, new FormValue(kind, value), null, null, null);
  }

  private static Value snapshot(String fieldId) {
    return new Value(Source.SNAPSHOT, null, new Target(null, fieldId), null, null);
  }

  private static String policyKey(String modelId, String fieldId) {
    return RecordPermissionModel.key(modelId) + "#" + RecordPermissionModel.field(fieldId);
  }

  private static Value calculation(String expression) {
    return new Value(Source.CALCULATION, null, null, new FormCalculation("1", expression), null);
  }

  private static PublishedApplicationForm expenseClaimForm() {
    var doc =
        new ApplicationFormDocument(
            "1",
            List.of(
                stringField("claimTitle", "claim_title", 200, List.of(), null),
                decimalField("totalAmount", "total_amount", null),
                decimalField("invoiceDeductibleTax", "invoice_deductible_tax", null),
                decimalField("secretAmount", "secret_amount", null)),
            List.of(),
            List.of(),
            List.of());
    return new PublishedApplicationForm(
        TENANT,
        APP,
        "page_expense_claims",
        "费用报销单",
        "fin_expense_claims",
        "费用报销单",
        1,
        "app.fin.page_expense_claims",
        "model_expense_claims",
        1,
        CHECKSUM,
        doc,
        1,
        1,
        List.of());
  }

  private static PublishedApplicationForm glVoucherForm() {
    FormDetailDefinition entries =
        new FormDetailDefinition(
            "entries",
            "entries",
            "凭证分录",
            List.of(
                stringField("accountCode", "account_code", 32, List.of(), null),
                stringField("lineSummary", "line_summary", 200, List.of(), null),
                decimalField("debitAmount", "debit_amount", null),
                decimalField("creditAmount", "credit_amount", null),
                decimalField(
                    "netAmount",
                    "net_amount",
                    new FormCalculation("1", "[debitAmount] - [creditAmount]"))),
            List.of());
    FormValidationConstraint balanced =
        new FormValidationConstraint(
            "c_vch_balanced",
            Kind.COMPARE,
            "totalDebit",
            "totalCredit",
            null,
            null,
            null,
            null,
            "借贷金额不平衡",
            "EQ",
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null);
    FormValidationConstraint minEntries =
        new FormValidationConstraint(
            "c_vch_entries_min",
            Kind.DETAIL_COUNT,
            null,
            null,
            "entries",
            null,
            "2",
            "40",
            "凭证至少需要两条分录");
    var doc =
        new ApplicationFormDocument(
            "1",
            List.of(
                dateField("voucherDate", "voucher_date"),
                dateTimeField("approvedAt", "approved_at"),
                stringField(
                    "sourceType",
                    "source_type",
                    64,
                    List.of(
                        new FormChoiceOption("EXPENSE_CLAIM", "费用报销"),
                        new FormChoiceOption("PAYMENT_REQUEST", "付款申请")),
                    null),
                stringField("sourceRecordId", "source_record_id", 64, List.of(), null),
                stringField("summary", "summary", 200, List.of(), null),
                stringField("approvalDecision", "approval_decision", 32, List.of(), null),
                decimalField(
                    "totalDebit", "total_debit", new FormCalculation("1", "SUM([entries.debitAmount])")),
                decimalField(
                    "totalCredit",
                    "total_credit",
                    new FormCalculation("1", "SUM([entries.creditAmount])"))),
            List.of(),
            List.of(),
            List.of(),
            List.of(entries),
            List.of(balanced, minEntries));
    FormAggregateValidation.validateDefinition(doc);
    return new PublishedApplicationForm(
        TENANT,
        APP,
        "page_gl_vouchers",
        "总账凭证",
        "fin_gl_vouchers",
        "总账凭证",
        1,
        "app.fin.page_gl_vouchers",
        "model_gl_vouchers",
        1,
        CHECKSUM,
        doc,
        1,
        1,
        List.of(new FormDetailBinding("entries", "model_gl_voucher_entries", 1, CHECKSUM)));
  }

  private static FormFieldDefinition stringField(
      String fieldId,
      String storageCode,
      int length,
      List<FormChoiceOption> choices,
      FormFieldWritePolicy writePolicy) {
    return new FormFieldDefinition(
        fieldId,
        storageCode,
        fieldId,
        fieldId,
        FormFieldType.STRING,
        FormStorageMode.STORED,
        false,
        false,
        length,
        null,
        null,
        null,
        choices,
        writePolicy);
  }

  private static FormFieldDefinition decimalField(
      String fieldId, String storageCode, FormCalculation calculation) {
    return new FormFieldDefinition(
        fieldId,
        storageCode,
        fieldId,
        fieldId,
        FormFieldType.DECIMAL,
        calculation == null ? FormStorageMode.STORED : FormStorageMode.COMPUTED,
        false,
        false,
        null,
        18,
        2,
        null,
        List.of(),
        null,
        null,
        null,
        calculation,
        null,
        null);
  }

  private static FormFieldDefinition dateField(String fieldId, String storageCode) {
    return new FormFieldDefinition(
        fieldId,
        storageCode,
        fieldId,
        fieldId,
        FormFieldType.DATE,
        FormStorageMode.STORED,
        false,
        false,
        null,
        null,
        null,
        null,
        List.of());
  }

  private static FormFieldDefinition dateTimeField(String fieldId, String storageCode) {
    return new FormFieldDefinition(
        fieldId,
        storageCode,
        fieldId,
        fieldId,
        FormFieldType.DATETIME,
        FormStorageMode.STORED,
        false,
        false,
        null,
        null,
        null,
        null,
        List.of());
  }
}
