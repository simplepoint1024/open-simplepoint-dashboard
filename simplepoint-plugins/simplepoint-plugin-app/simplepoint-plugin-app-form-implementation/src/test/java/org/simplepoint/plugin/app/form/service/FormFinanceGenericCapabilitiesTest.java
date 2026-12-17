package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormSubmissionView;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormCondition;
import org.simplepoint.plugin.app.form.api.model.FormConditionOperator;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Step;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Trigger;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValidationConstraint;
import org.simplepoint.plugin.app.form.api.model.FormValidationConstraint.Kind;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.api.model.SubmitApplicationFormCommand;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationCardinality;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationField;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationTarget;
import org.simplepoint.plugin.app.form.entity.ApplicationFormSubmissionEntity;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.record.RecordLookupQuery;
import org.simplepoint.plugin.dna.runtime.api.record.RecordView;
import org.simplepoint.plugin.dna.runtime.api.service.DnaFormRuntimeService;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.simplepoint.plugin.workflow.api.model.WorkflowInvocationContext;
import org.simplepoint.security.context.AuthorizationContextService;

/**
 * Verifies the four generic form-engine enhancements: RELATION_MATCH, detail-row RELATION_LIMIT
 * with same-target aggregation, detail-row fan-out CREATE_RECEIPT, and workflow SUBMITTED trigger.
 */
class FormFinanceGenericCapabilitiesTest {
  private static final String CHECKSUM = "c".repeat(64);
  private static final String TENANT = "tenant-fin";
  private static final String ACTOR = "user-fin";

  @Test
  void relationMatchBlocksClosedAccountingPeriodAndAllowsOpenPeriod() {
    final DnaFormRuntimeService dna = mock(DnaFormRuntimeService.class);
    final DnaInvocationContextFactory contexts = mock(DnaInvocationContextFactory.class);
    final FormRelationTargetResolver relations = mock(FormRelationTargetResolver.class);
    when(contexts.forTenantInvariantCheck("app.page.period"))
        .thenReturn(testContext("app.page.period"));

    final FormFieldDefinition periodRef = refField("periodId", "period_id");
    final FormRelationDefinition rel =
        new FormRelationDefinition(
            "1",
            "rel_period",
            FormRelationCardinality.MANY_TO_ONE,
            new FormRelationField(null, "periodId"),
            new FormRelationTarget("app-fin", "form-period", "res-period"));
    final FormValidationConstraint periodOpen =
        new FormValidationConstraint(
            "period_must_be_open",
            Kind.RELATION_MATCH,
            null,
            null,
            null,
            null,
            null,
            null,
            "所属会计期间已结账锁期，禁止提交单据",
            "IN",
            null,
            null,
            null,
            null,
            null,
            "rel_period",
            "periodStatus",
            null,
            List.of("OPEN"));
    final ApplicationFormDocument sourceDoc =
        new ApplicationFormDocument(
            "1",
            List.of(periodRef),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(periodOpen),
            null,
            List.of(rel));
    final ApplicationFormDocument periodDoc =
        new ApplicationFormDocument(
            "1",
            List.of(stringField("periodStatus", "period_status")),
            List.of(),
            List.of(),
            List.of());
    FormAggregateValidation.validateDefinition(sourceDoc);
    assertThat(FormCalculationValidationProjection.compile(sourceDoc))
        .noneMatch(rule -> rule.ruleId().startsWith("aggregate-"));

    final PublishedApplicationForm sourceForm =
        publishedForm("app-fin", "page-exp", "form-exp", "app.page.exp", sourceDoc, List.of());
    final PublishedApplicationForm periodForm =
        publishedForm(
            "app-fin", "page-period", "form-period", "app.page.period", periodDoc, List.of());
    when(relations.resolve(sourceForm, "rel_period"))
        .thenReturn(new FormRelationTargetResolver.ResolvedRelation(rel, periodForm));
    when(dna.getRecord(any(), any(RecordLookupQuery.class)))
        .thenAnswer(
            inv -> {
              RecordLookupQuery query = inv.getArgument(1);
              String status = "period-closed".equals(query.recordId()) ? "CLOSED" : "OPEN";
              return new RecordView(query.recordId(), 1L, Map.of("period_status", status));
            });

    final FormCrossRecordConstraintValidator validator =
        new FormCrossRecordConstraintValidator(dna, contexts, relations);

    validator.validate(
        sourceForm,
        null,
        Map.of(),
        Map.of("periodId", "period-open"),
        null,
        FormRecordState.SUBMITTED);

    assertThatThrownBy(
            () ->
                validator.validate(
                    sourceForm,
                    null,
                    Map.of(),
                    Map.of("periodId", "period-closed"),
                    null,
                    FormRecordState.SUBMITTED))
        .isInstanceOf(ApplicationFormException.class)
        .hasMessageContaining("所属会计期间已结账锁期");
  }

  @Test
  void detailRelationLimitAggregatesMultipleRowsTargetingSameBudgetLedgerAndRespectsRowCondition() {
    final DnaFormRuntimeService dna = mock(DnaFormRuntimeService.class);
    final DnaInvocationContextFactory contexts = mock(DnaInvocationContextFactory.class);
    final FormRelationTargetResolver relations = mock(FormRelationTargetResolver.class);
    when(contexts.forTenantInvariantCheck("app.page.budget"))
        .thenReturn(testContext("app.page.budget"));

    final FormFieldDefinition ledgerRef = refField("budgetLedgerId", "budget_ledger_id");
    final FormFieldDefinition controlMode = stringField("controlMode", "control_mode");
    final FormFieldDefinition amount = decimalField("amount", "amount");
    final FormDetailDefinition items =
        new FormDetailDefinition(
            "items", "items", "费用明细", List.of(ledgerRef, controlMode, amount), List.of());
    final FormRelationDefinition detailRel =
        new FormRelationDefinition(
            "1",
            "rel_item_budget",
            FormRelationCardinality.MANY_TO_ONE,
            new FormRelationField("items", "budgetLedgerId"),
            new FormRelationTarget("app-fin", "form-budget", "res-budget"));
    final FormValidationConstraint detailLimit =
        new FormValidationConstraint(
            "detail_budget_hard_limit",
            Kind.RELATION_LIMIT,
            null,
            null,
            "items",
            "amount",
            null,
            null,
            "同一预算台账明细累计金额超出可用余额",
            "LE",
            null,
            null,
            null,
            null,
            null,
            "rel_item_budget",
            "availableBudget",
            new FormCondition(
                FormConditionOperator.EQUALS,
                "controlMode",
                List.of(new FormValue(FormValueKind.STRING, "HARD")),
                List.of()),
            null);
    final FormValidationConstraint detailActive =
        new FormValidationConstraint(
            "detail_budget_active",
            Kind.RELATION_MATCH,
            null,
            null,
            "items",
            null,
            null,
            null,
            "所选预算台账已冻结或关闭",
            "EQ",
            null,
            null,
            null,
            null,
            null,
            "rel_item_budget",
            "ledgerStatus",
            null,
            List.of("ACTIVE"));
    final ApplicationFormDocument sourceDoc =
        new ApplicationFormDocument(
            "1",
            List.of(stringField("subject", "subject")),
            List.of(),
            List.of(),
            List.of(),
            List.of(items),
            List.of(detailLimit, detailActive),
            null,
            List.of(detailRel));
    final ApplicationFormDocument budgetDoc =
        new ApplicationFormDocument(
            "1",
            List.of(
                decimalField("availableBudget", "available_budget"),
                stringField("ledgerStatus", "ledger_status")),
            List.of(),
            List.of(),
            List.of());
    FormAggregateValidation.validateDefinition(sourceDoc);

    final PublishedApplicationForm sourceForm =
        publishedForm("app-fin", "page-exp", "form-exp", "app.page.exp", sourceDoc, List.of());
    final PublishedApplicationForm budgetForm =
        publishedForm(
            "app-fin", "page-budget", "form-budget", "app.page.budget", budgetDoc, List.of());
    when(relations.resolve(sourceForm, "rel_item_budget"))
        .thenReturn(new FormRelationTargetResolver.ResolvedRelation(detailRel, budgetForm));
    when(dna.getRecord(any(), any(RecordLookupQuery.class)))
        .thenAnswer(
            inv -> {
              RecordLookupQuery query = inv.getArgument(1);
              if ("bdg-frozen".equals(query.recordId())) {
                return new RecordView(
                    query.recordId(),
                    1L,
                    Map.of("available_budget", "5000.00", "ledger_status", "FROZEN"));
              }
              return new RecordView(
                  query.recordId(),
                  1L,
                  Map.of("available_budget", "1000.00", "ledger_status", "ACTIVE"));
            });

    final FormCrossRecordConstraintValidator validator =
        new FormCrossRecordConstraintValidator(dna, contexts, relations);

    // Split 600 + 600 = 1200 against same HARD budget (1000 available) -> MUST FAIL
    final Map<String, Object> splitOverrun =
        Map.of(
            "subject",
            "差旅报销",
            "items",
            List.of(
                Map.of("budgetLedgerId", "bdg-1", "controlMode", "HARD", "amount", "600.00"),
                Map.of("budgetLedgerId", "bdg-1", "controlMode", "HARD", "amount", "600.00")));
    assertThatThrownBy(
            () ->
                validator.validate(
                    sourceForm, null, Map.of(), splitOverrun, null, FormRecordState.SUBMITTED))
        .isInstanceOf(ApplicationFormException.class)
        .hasMessageContaining("同一预算台账明细累计金额超出可用余额");

    // 600 on bdg-1 + 600 on bdg-2 (each <= 1000) -> MUST PASS
    final Map<String, Object> distinctLedgers =
        Map.of(
            "subject",
            "多科目报销",
            "items",
            List.of(
                Map.of("budgetLedgerId", "bdg-1", "controlMode", "HARD", "amount", "600.00"),
                Map.of("budgetLedgerId", "bdg-2", "controlMode", "HARD", "amount", "600.00")));
    validator.validate(
        sourceForm, null, Map.of(), distinctLedgers, null, FormRecordState.SUBMITTED);

    // WARN controlMode allows overrun (1500 > 1000) -> MUST PASS (for soft-control CFO routing)
    final Map<String, Object> softWarn =
        Map.of(
            "subject",
            "柔性超预算",
            "items",
            List.of(
                Map.of("budgetLedgerId", "bdg-1", "controlMode", "WARN", "amount", "1500.00")));
    validator.validate(sourceForm, null, Map.of(), softWarn, null, FormRecordState.SUBMITTED);

    // Frozen budget ledger -> MUST FAIL via detail RELATION_MATCH
    final Map<String, Object> frozenLedger =
        Map.of(
            "subject",
            "冻结台账",
            "items",
            List.of(
                Map.of("budgetLedgerId", "bdg-frozen", "controlMode", "WARN", "amount", "100.00")));
    assertThatThrownBy(
            () ->
                validator.validate(
                    sourceForm, null, Map.of(), frozenLedger, null, FormRecordState.SUBMITTED))
        .isInstanceOf(ApplicationFormException.class)
        .hasMessageContaining("所选预算台账已冻结或关闭");
  }

  @Test
  void fanOutReceiptCreatesOneTargetRecordPerSourceDetailRowWithResumableIdempotency() {
    final FormApprovalExecutionJournal executions = mock(FormApprovalExecutionJournal.class);
    final FormSubmissionJournal submissions = mock(FormSubmissionJournal.class);
    final AuthorizationContextService authorization = mock(AuthorizationContextService.class);
    final PublishedApplicationFormResolver forms = mock(PublishedApplicationFormResolver.class);
    final DnaInvocationContextFactory contexts = mock(DnaInvocationContextFactory.class);
    final FormSubmissionHistory history = mock(FormSubmissionHistory.class);
    final ApplicationFormRecordServiceImpl records = mock(ApplicationFormRecordServiceImpl.class);
    final FormExternalResultService external = mock(FormExternalResultService.class);
    final FormWritebackExecutor writebacks = mock(FormWritebackExecutor.class);
    final FormSubmissionCodec codec =
        new FormSubmissionCodec(new ObjectMapper().findAndRegisterModules());

    final FormDetailDefinition planLines =
        new FormDetailDefinition(
            "items",
            "items",
            "预算科目明细",
            List.of(
                stringField("subjectCode", "subject_code"),
                decimalField("planAmount", "plan_amount")),
            List.of());
    final ApplicationFormDocument planDoc =
        new ApplicationFormDocument(
            "1",
            List.of(stringField("fiscalYear", "fiscal_year")),
            List.of(),
            List.of(),
            List.of(),
            List.of(planLines),
            List.of());
    final ApplicationFormDocument ledgerDoc =
        new ApplicationFormDocument(
            "1",
            List.of(
                stringField("fiscalYear", "fiscal_year"),
                stringField("subjectCode", "subject_code"),
                decimalField("initialBudget", "initial_budget"),
                stringField("planId", "plan_id"),
                stringField("planRowId", "plan_row_id"),
                stringField("ledgerStatus", "ledger_status")),
            List.of(),
            List.of(),
            List.of());
    final PublishedApplicationForm planForm =
        publishedForm(
            "app-fin",
            "page-plan",
            "form-plan",
            "app.page.plan",
            planDoc,
            List.of(new FormDetailBinding("items", "model-plan-items", 1, "d".repeat(64))));
    final PublishedApplicationForm ledgerForm =
        publishedForm(
            "app-fin", "page-ledger", "form-ledger", "app.page.ledger", ledgerDoc, List.of());

    final FormExecutionRule.Spec fanOutSpec =
        new FormExecutionRule.Spec(
            FormExecutionRule.Action.CREATE_RECEIPT,
            null,
            new FormExecutionRule.Receipt(
                "page-ledger",
                "form-ledger",
                1,
                "planId",
                Map.of("fiscalYear", "fiscalYear"),
                "items",
                null,
                "planRowId",
                Map.of("subjectCode", "subjectCode", "planAmount", "initialBudget"),
                FormRecordState.SUBMITTED,
                Map.of("ledgerStatus", new FormValue(FormValueKind.STRING, "ACTIVE")),
                "app-fin"),
            null);
    final FormExecutionPlan plan =
        new FormExecutionPlan(
            List.of(
                new Step(
                    "fanout_ledgers",
                    "按明细批量生成预算台账",
                    new Trigger(TriggerKind.APPROVED, null),
                    fanOutSpec,
                    null,
                    null,
                    null,
                    null,
                    null)));

    final DnaInvocationContext sourceCtx = testContext("app.page.plan");
    final AcceptedFormSubmission accepted =
        new AcceptedFormSubmission(
            planForm,
            new SubmitApplicationFormCommand(
                new ApplicationFormRuntimeIdentity("form-plan", 1),
                "idem-plan-1",
                null,
                null,
                "def-plan",
                1,
                null,
                "2027研发预算编制",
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
    final ApplicationFormRecordView sourceRecord =
        new ApplicationFormRecordView(
            "rec-plan-1",
            1L,
            FormRecordState.SUBMITTED,
            Map.of(
                "fiscalYear",
                "2027",
                "items",
                List.of(
                    Map.of(
                        "id",
                        "row-1",
                        "version",
                        1L,
                        "values",
                        Map.of("subjectCode", "TRAVEL", "planAmount", "50000.00")),
                    Map.of(
                        "id",
                        "row-2",
                        "version",
                        1L,
                        "values",
                        Map.of("subjectCode", "CLOUD", "planAmount", "120000.00")))));
    final ApplicationFormSubmissionView subView =
        new ApplicationFormSubmissionView(
            "sub-plan-1",
            "2027研发预算编制",
            "app-fin",
            "page-plan",
            "form-plan",
            1,
            "rec-plan-1",
            1L,
            "def-plan",
            1,
            null,
            "proc-plan-1",
            "COMPLETED",
            "SUBMITTED",
            "TERMINAL",
            null,
            1,
            Instant.now(),
            Instant.now());
    final var snapshot = new FormSubmissionJournal.Snapshot(subView, accepted, sourceRecord);

    final var work =
        new FormApprovalExecutionJournal.Work(
            "exec-fanout-1",
            "tok-1",
            TENANT,
            "sub-plan-1",
            FormApprovalExecutionJournal.CREATE,
            "fanout_ledgers",
            new FormExecutionPlanJournal.Signal(
                "terminal", TriggerKind.APPROVED, Instant.now(), "proc-plan-1", null),
            null,
            1);

    final var authContext = new AuthorizationContext();
    authContext.setUserId(ACTOR);
    authContext.setScopeType(AuthorizationScopeType.TENANT);
    authContext.setIsAdministrator(true);
    authContext.setAttributes(Map.of("X-Tenant-Id", TENANT));

    when(executions.due()).thenReturn(List.of("exec-fanout-1"));
    when(executions.claim("exec-fanout-1")).thenReturn(work);
    when(submissions.snapshot("sub-plan-1", TENANT)).thenReturn(snapshot);
    when(authorization.checkedCalculate(any(), any(), isNull(), any())).thenReturn(authContext);
    when(forms.resolveVersion("app-fin", "page-plan", "form-plan", 1)).thenReturn(planForm);
    when(forms.resolveVersion("app-fin", "page-ledger", "form-ledger", 1)).thenReturn(ledgerForm);
    when(history.read(any())).thenReturn(sourceRecord);
    when(contexts.forForm(planForm)).thenReturn(sourceCtx);
    when(executions.pin(eq(work), anyString())).thenReturn(true);
    when(executions.updatePin(eq(work), anyString())).thenReturn(true);
    final AtomicInteger seq = new AtomicInteger();
    when(records.captureCreate(eq(ledgerForm), any(CreateApplicationFormRecordCommand.class)))
        .thenAnswer(
            inv -> {
              CreateApplicationFormRecordCommand cmd = inv.getArgument(1);
              return new ApplicationFormRecordView(
                  "ledger-created-" + seq.incrementAndGet(),
                  1L,
                  cmd.state(),
                  cmd.values());
            });

    final FormApprovalWorker worker =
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

    final ArgumentCaptor<CreateApplicationFormRecordCommand> captor =
        ArgumentCaptor.forClass(CreateApplicationFormRecordCommand.class);
    verify(records, times(2)).captureCreate(eq(ledgerForm), captor.capture());
    final List<CreateApplicationFormRecordCommand> created = captor.getAllValues();
    assertThat(created).hasSize(2);
    assertThat(created.get(0).idempotencyKey()).isEqualTo("approval:exec-fanout-1:row:row-1");
    assertThat(created.get(0).values())
        .containsEntry("fiscalYear", "2027")
        .containsEntry("subjectCode", "TRAVEL")
        .containsEntry("initialBudget", "50000.00")
        .containsEntry("planId", "rec-plan-1")
        .containsEntry("planRowId", "row-1")
        .containsEntry("ledgerStatus", "ACTIVE");
    assertThat(created.get(1).idempotencyKey()).isEqualTo("approval:exec-fanout-1:row:row-2");
    assertThat(created.get(1).values())
        .containsEntry("subjectCode", "CLOUD")
        .containsEntry("initialBudget", "120000.00")
        .containsEntry("planRowId", "row-2");
    verify(executions).created(work, "ledger-created-2");
  }

  @Test
  void fanOutReceiptResumesFromPersistedProgressWithoutDuplicatingAlreadyCreatedRows() {
    final FormApprovalExecutionJournal executions = mock(FormApprovalExecutionJournal.class);
    final FormSubmissionJournal submissions = mock(FormSubmissionJournal.class);
    final AuthorizationContextService authorization = mock(AuthorizationContextService.class);
    final PublishedApplicationFormResolver forms = mock(PublishedApplicationFormResolver.class);
    final DnaInvocationContextFactory contexts = mock(DnaInvocationContextFactory.class);
    final FormSubmissionHistory history = mock(FormSubmissionHistory.class);
    final ApplicationFormRecordServiceImpl records = mock(ApplicationFormRecordServiceImpl.class);
    final FormExternalResultService external = mock(FormExternalResultService.class);
    final FormWritebackExecutor writebacks = mock(FormWritebackExecutor.class);
    final FormSubmissionCodec codec =
        new FormSubmissionCodec(new ObjectMapper().findAndRegisterModules());

    final FormDetailDefinition planLines =
        new FormDetailDefinition(
            "items",
            "items",
            "预算科目明细",
            List.of(
                stringField("subjectCode", "subject_code"),
                decimalField("planAmount", "plan_amount")),
            List.of());
    final ApplicationFormDocument planDoc =
        new ApplicationFormDocument(
            "1",
            List.of(stringField("fiscalYear", "fiscal_year")),
            List.of(),
            List.of(),
            List.of(),
            List.of(planLines),
            List.of());
    final ApplicationFormDocument ledgerDoc =
        new ApplicationFormDocument(
            "1",
            List.of(
                stringField("fiscalYear", "fiscal_year"),
                stringField("subjectCode", "subject_code"),
                decimalField("initialBudget", "initial_budget"),
                stringField("planId", "plan_id"),
                stringField("planRowId", "plan_row_id"),
                stringField("ledgerStatus", "ledger_status")),
            List.of(),
            List.of(),
            List.of());
    final PublishedApplicationForm planForm =
        publishedForm(
            "app-fin",
            "page-plan",
            "form-plan",
            "app.page.plan",
            planDoc,
            List.of(new FormDetailBinding("items", "model-plan-items", 1, "d".repeat(64))));
    final PublishedApplicationForm ledgerForm =
        publishedForm(
            "app-fin", "page-ledger", "form-ledger", "app.page.ledger", ledgerDoc, List.of());

    final FormExecutionRule.Spec fanOutSpec =
        new FormExecutionRule.Spec(
            FormExecutionRule.Action.CREATE_RECEIPT,
            null,
            new FormExecutionRule.Receipt(
                "page-ledger",
                "form-ledger",
                1,
                "planId",
                Map.of("fiscalYear", "fiscalYear"),
                "items",
                null,
                "planRowId",
                Map.of("subjectCode", "subjectCode", "planAmount", "initialBudget"),
                FormRecordState.SUBMITTED,
                Map.of("ledgerStatus", new FormValue(FormValueKind.STRING, "ACTIVE")),
                "app-fin"),
            null);
    final FormExecutionPlan plan =
        new FormExecutionPlan(
            List.of(
                new Step(
                    "fanout_ledgers",
                    "按明细批量生成预算台账",
                    new Trigger(TriggerKind.APPROVED, null),
                    fanOutSpec,
                    null,
                    null,
                    null,
                    null,
                    null)));

    final var cmdRow1 =
        new CreateApplicationFormRecordCommand(
            new ApplicationFormRuntimeIdentity("form-ledger", 1),
            "approval:exec-resume-1:row:row-1",
            FormRecordState.SUBMITTED,
            Map.of("subjectCode", "TRAVEL", "initialBudget", "50000.00", "planRowId", "row-1"));
    final var cmdRow2 =
        new CreateApplicationFormRecordCommand(
            new ApplicationFormRuntimeIdentity("form-ledger", 1),
            "approval:exec-resume-1:row:row-2",
            FormRecordState.SUBMITTED,
            Map.of("subjectCode", "CLOUD", "initialBudget", "120000.00", "planRowId", "row-2"));
    final String pinnedProgress =
        codec.write(
            new FormApprovalWorker.FanOutProgress(
                List.of(
                    new FormApprovalWorker.FanOutItem("row-1", cmdRow1, "ledger-already-1"),
                    new FormApprovalWorker.FanOutItem("row-2", cmdRow2, null))));

    final DnaInvocationContext sourceCtx = testContext("app.page.plan");
    final AcceptedFormSubmission accepted =
        new AcceptedFormSubmission(
            planForm,
            new SubmitApplicationFormCommand(
                new ApplicationFormRuntimeIdentity("form-plan", 1),
                "idem-plan-2",
                null,
                null,
                "def-plan",
                1,
                null,
                "2027研发预算编制",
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
    final ApplicationFormRecordView sourceRecord =
        new ApplicationFormRecordView(
            "rec-plan-2",
            1L,
            FormRecordState.SUBMITTED,
            Map.of("fiscalYear", "2027", "items", List.of()));
    final ApplicationFormSubmissionView subView =
        new ApplicationFormSubmissionView(
            "sub-plan-2",
            "2027研发预算编制",
            "app-fin",
            "page-plan",
            "form-plan",
            1,
            "rec-plan-2",
            1L,
            "def-plan",
            1,
            null,
            "proc-plan-2",
            "COMPLETED",
            "SUBMITTED",
            "TERMINAL",
            null,
            1,
            Instant.now(),
            Instant.now());
    final var snapshot = new FormSubmissionJournal.Snapshot(subView, accepted, sourceRecord);
    final var work =
        new FormApprovalExecutionJournal.Work(
            "exec-resume-1",
            "tok-2",
            TENANT,
            "sub-plan-2",
            FormApprovalExecutionJournal.CREATE,
            "fanout_ledgers",
            new FormExecutionPlanJournal.Signal(
                "terminal", TriggerKind.APPROVED, Instant.now(), "proc-plan-2", null),
            pinnedProgress,
            2);

    final var authContext = new AuthorizationContext();
    authContext.setUserId(ACTOR);
    authContext.setScopeType(AuthorizationScopeType.TENANT);
    authContext.setIsAdministrator(true);
    authContext.setAttributes(Map.of("X-Tenant-Id", TENANT));

    when(executions.due()).thenReturn(List.of("exec-resume-1"));
    when(executions.claim("exec-resume-1")).thenReturn(work);
    when(submissions.snapshot("sub-plan-2", TENANT)).thenReturn(snapshot);
    when(authorization.checkedCalculate(any(), any(), isNull(), any())).thenReturn(authContext);
    when(forms.resolveVersion("app-fin", "page-plan", "form-plan", 1)).thenReturn(planForm);
    when(forms.resolveVersion("app-fin", "page-ledger", "form-ledger", 1)).thenReturn(ledgerForm);
    when(history.read(any())).thenReturn(sourceRecord);
    when(contexts.forForm(planForm)).thenReturn(sourceCtx);
    when(executions.updatePin(eq(work), anyString())).thenReturn(true);
    when(records.captureCreate(eq(ledgerForm), any(CreateApplicationFormRecordCommand.class)))
        .thenReturn(
            new ApplicationFormRecordView(
                "ledger-resumed-2", 1L, FormRecordState.SUBMITTED, cmdRow2.values()));

    final FormApprovalWorker worker =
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

    final ArgumentCaptor<CreateApplicationFormRecordCommand> captor =
        ArgumentCaptor.forClass(CreateApplicationFormRecordCommand.class);
    verify(records, times(1)).captureCreate(eq(ledgerForm), captor.capture());
    assertThat(captor.getValue().idempotencyKey()).isEqualTo("approval:exec-resume-1:row:row-2");
    verify(executions).created(work, "ledger-resumed-2");
  }

  @Test
  void executionJournalDueQueryDefersTerminalStepsWhileSubmittedStepInFlight() {
    final EntityManager em = mock(EntityManager.class);
    @SuppressWarnings("unchecked")
    final jakarta.persistence.TypedQuery<String> query =
        mock(jakarta.persistence.TypedQuery.class);
    final ArgumentCaptor<String> jpql = ArgumentCaptor.forClass(String.class);
    when(em.createQuery(jpql.capture(), eq(String.class))).thenReturn(query);
    when(query.setParameter(eq("now"), any(Instant.class))).thenReturn(query);
    when(query.setMaxResults(20)).thenReturn(query);
    when(query.getResultList()).thenReturn(List.of("exec-sub-1"));

    final FormApprovalExecutionJournal journal =
        new FormApprovalExecutionJournal(
            em,
            new FormSubmissionCodec(new ObjectMapper().findAndRegisterModules()),
            Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneOffset.UTC),
            null,
            mock(FormExecutionPlanJournal.class));
    assertThat(journal.due()).containsExactly("exec-sub-1");
    assertThat(jpql.getValue())
        .contains("\"occurrence\":\"submitted\"")
        .contains("not exists")
        .contains("s.submissionId = e.submissionId");
  }

  @Test
  void relationLimitHydratesServerSnapshotConditionAuthoritativelyAgainstTargetRecord() {
    final DnaFormRuntimeService dna = mock(DnaFormRuntimeService.class);
    final DnaInvocationContextFactory contexts = mock(DnaInvocationContextFactory.class);
    final FormRelationTargetResolver relations = mock(FormRelationTargetResolver.class);
    when(contexts.forTenantInvariantCheck("app.page.budget"))
        .thenReturn(testContext("app.page.budget"));

    final FormFieldDefinition ledgerRef = refField("budgetLedgerId", "budget_ledger_id");
    final FormFieldDefinition controlMode = stringField("controlMode", "control_mode");
    final FormFieldDefinition amount = decimalField("amount", "amount");
    final FormRelationDefinition rel =
        new FormRelationDefinition(
            "1",
            "rel_budget",
            FormRelationCardinality.MANY_TO_ONE,
            new FormRelationField(null, "budgetLedgerId"),
            new FormRelationTarget("app-fin", "form-budget", "res-budget"),
            null,
            null,
            List.of(
                new org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMapping(
                    "map_ctrl",
                    "controlMode",
                    "controlMode",
                    org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMapping.Mode
                        .SERVER_SNAPSHOT,
                    org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMapping
                        .Conversion.IDENTITY,
                    org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMapping
                        .NullPolicy.CLEAR)),
            null);
    final FormValidationConstraint hardLimit =
        new FormValidationConstraint(
            "hard_budget_limit",
            Kind.RELATION_LIMIT,
            "amount",
            null,
            null,
            null,
            null,
            null,
            "超过刚性控制预算可用余额",
            "LE",
            null,
            null,
            null,
            null,
            null,
            "rel_budget",
            "availableBudget",
            new FormCondition(
                FormConditionOperator.EQUALS,
                "controlMode",
                List.of(new FormValue(FormValueKind.STRING, "HARD")),
                List.of()),
            null);
    final ApplicationFormDocument sourceDoc =
        new ApplicationFormDocument(
            "1",
            List.of(ledgerRef, controlMode, amount),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(hardLimit),
            null,
            List.of(rel));
    final ApplicationFormDocument budgetDoc =
        new ApplicationFormDocument(
            "1",
            List.of(
                decimalField("availableBudget", "available_budget"),
                stringField("controlMode", "control_mode")),
            List.of(),
            List.of(),
            List.of());
    final PublishedApplicationForm sourceForm =
        publishedForm("app-fin", "page-pre", "form-pre", "app.page.pre", sourceDoc, List.of());
    final PublishedApplicationForm budgetForm =
        publishedForm(
            "app-fin", "page-budget", "form-budget", "app.page.budget", budgetDoc, List.of());
    when(relations.resolve(sourceForm, "rel_budget"))
        .thenReturn(new FormRelationTargetResolver.ResolvedRelation(rel, budgetForm));
    when(dna.getRecord(any(), any(RecordLookupQuery.class)))
        .thenAnswer(
            inv -> {
              RecordLookupQuery query = inv.getArgument(1);
              String mode = "bdg-warn".equals(query.recordId()) ? "WARN" : "HARD";
              return new RecordView(
                  query.recordId(),
                  1L,
                  Map.of("available_budget", "1000.00", "control_mode", mode));
            });

    final FormCrossRecordConstraintValidator validator =
        new FormCrossRecordConstraintValidator(dna, contexts, relations);

    // Omitting controlMode on a HARD ledger -> MUST STILL BLOCK via authoritative hydration
    assertThatThrownBy(
            () ->
                validator.validate(
                    sourceForm,
                    null,
                    Map.of(),
                    Map.of("budgetLedgerId", "bdg-hard", "amount", "1500.00"),
                    null,
                    FormRecordState.SUBMITTED))
        .isInstanceOf(ApplicationFormException.class)
        .hasMessageContaining("超过刚性控制预算可用余额");

    // Spoofing controlMode=WARN on a HARD ledger -> MUST STILL BLOCK
    assertThatThrownBy(
            () ->
                validator.validate(
                    sourceForm,
                    null,
                    Map.of(),
                    Map.of(
                        "budgetLedgerId", "bdg-hard", "controlMode", "WARN", "amount", "1500.00"),
                    null,
                    FormRecordState.SUBMITTED))
        .isInstanceOf(ApplicationFormException.class)
        .hasMessageContaining("超过刚性控制预算可用余额");

    // Genuine WARN ledger -> MUST PASS
    validator.validate(
        sourceForm,
        null,
        Map.of(),
        Map.of("budgetLedgerId", "bdg-warn", "amount", "1500.00"),
        null,
        FormRecordState.SUBMITTED);
  }

  @Test
  void submissionJournalFiresSubmittedTriggerOnceOnWorkflowStartBeforeTerminalDecision() {
    final EntityManager em = mock(EntityManager.class);
    final FormSubmissionCodec codec =
        new FormSubmissionCodec(new ObjectMapper().findAndRegisterModules());
    final Clock clock = Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneOffset.UTC);
    final FormApprovalExecutionJournal approvals = mock(FormApprovalExecutionJournal.class);
    final FormExecutionRuleStore rules = mock(FormExecutionRuleStore.class);
    final FormEventSubscriptionStore integrations = mock(FormEventSubscriptionStore.class);

    final FormExecutionPlan plan =
        new FormExecutionPlan(
            List.of(
                new Step(
                    "reserve_budget",
                    "提交即预占预算",
                    new Trigger(TriggerKind.SUBMITTED, null),
                    null,
                    new FormExecutionPlan.Writeback(
                        null,
                        FormExecutionPlan.ConflictPolicy.PROTECT_FIELDS,
                        List.of(
                            new FormExecutionPlan.Assignment(
                                new FormExecutionPlan.Target(null, "approvalStatus"),
                                new FormExecutionPlan.Value(
                                    FormExecutionPlan.Source.CONSTANT,
                                    new FormValue(FormValueKind.STRING, "PENDING"),
                                    null,
                                    null,
                                    null,
                                    null),
                                FormExecutionPlan.WriteMode.SET)),
                        null,
                        List.of()),
                    null,
                    null,
                    null,
                    null)));
    assertThat(plan.hasWorkflowRoot()).isTrue();
    assertThat(plan.hasRecordLifecycleRoot()).isFalse();

    final ApplicationFormDocument doc =
        new ApplicationFormDocument(
            "1",
            List.of(stringField("approvalStatus", "approval_status")),
            List.of(),
            List.of(),
            List.of());
    final PublishedApplicationForm form =
        publishedForm("app-fin", "page-exp", "form-exp", "app.page.exp", doc, List.of());
    final AcceptedFormSubmission accepted =
        new AcceptedFormSubmission(
            form,
            new SubmitApplicationFormCommand(
                new ApplicationFormRuntimeIdentity("form-exp", 1),
                "idem-exp-1",
                null,
                null,
                "def-exp",
                1,
                null,
                "报销-1",
                Map.of(),
                Map.of(),
                List.of()),
            testContext("app.page.exp"),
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

    final ApplicationFormSubmissionEntity entity = new ApplicationFormSubmissionEntity();
    entity.setId("sub-1");
    entity.setTenantId(TENANT);
    entity.setDefinitionVersion(1);
    entity.setStep("DATA_COMMITTED");
    entity.setSnapshotJson("{\"id\":\"rec-1\"}");
    entity.setIntentJson(codec.write(accepted));
    when(em.find(ApplicationFormSubmissionEntity.class, "sub-1", LockModeType.PESSIMISTIC_WRITE))
        .thenReturn(entity);

    final FormSubmissionJournal journal =
        new FormSubmissionJournal(em, codec, clock, null, approvals, rules, integrations);

    // 1. Workflow transitions to RUNNING -> SUBMITTED trigger fires once with occurrence="submitted"
    journal.project(
        TENANT,
        "sub-1",
        1,
        new WorkflowSubmissionEvents.Outcome("RUNNING", "proc-1", null, null, null));
    verify(approvals, times(1))
        .workflowDecision(
            eq(entity),
            any(AcceptedFormSubmission.class),
            eq(TriggerKind.SUBMITTED),
            eq(null),
            eq("submitted"),
            eq("proc-1"),
            any(Instant.class),
            eq(Map.of()));

    // 2. Workflow later transitions to COMPLETED -> SUBMITTED does NOT fire again; APPROVED fires
    journal.project(
        TENANT,
        "sub-1",
        1,
        new WorkflowSubmissionEvents.Outcome(
            "COMPLETED", "proc-1", null, Instant.parse("2026-12-16T12:05:00Z"), Boolean.TRUE));
    verify(approvals, times(1))
        .workflowDecision(
            eq(entity),
            any(AcceptedFormSubmission.class),
            eq(TriggerKind.SUBMITTED),
            eq(null),
            eq("submitted"),
            eq("proc-1"),
            any(Instant.class),
            eq(Map.of()));
    verify(approvals, times(1))
        .workflowDecision(
            eq(entity),
            any(AcceptedFormSubmission.class),
            eq(TriggerKind.APPROVED),
            eq(null),
            eq("terminal"),
            eq("proc-1"),
            eq(Instant.parse("2026-12-16T12:05:00Z")),
            eq(Map.of()));
  }

  private static FormFieldDefinition stringField(String id, String storage) {
    return new FormFieldDefinition(
        id,
        storage,
        id,
        id,
        FormFieldType.STRING,
        FormStorageMode.STORED,
        true,
        false,
        200,
        null,
        null,
        null,
        List.of());
  }

  private static FormFieldDefinition decimalField(String id, String storage) {
    return new FormFieldDefinition(
        id,
        storage,
        id,
        id,
        FormFieldType.DECIMAL,
        FormStorageMode.STORED,
        true,
        false,
        null,
        18,
        2,
        null,
        List.of());
  }

  private static FormFieldDefinition refField(String id, String storage) {
    return new FormFieldDefinition(
        id,
        storage,
        id,
        id,
        FormFieldType.UUID,
        FormStorageMode.REFERENCE,
        true,
        false,
        null,
        null,
        null,
        null,
        List.of());
  }

  private static PublishedApplicationForm publishedForm(
      String appId,
      String pageId,
      String formId,
      String resourceCode,
      ApplicationFormDocument doc,
      List<FormDetailBinding> detailBindings) {
    return new PublishedApplicationForm(
        TENANT,
        appId,
        pageId,
        pageId,
        formId,
        formId,
        1,
        resourceCode,
        "model-" + formId,
        1,
        CHECKSUM,
        doc,
        1,
        1,
        detailBindings,
        null,
        List.of());
  }

  private static DnaInvocationContext testContext(String resourceCode) {
    return new DnaInvocationContext(
        TENANT,
        ACTOR,
        null,
        resourceCode,
        true,
        Set.of(),
        null,
        Set.of(),
        false,
        new ArrayList<>(),
        Map.of());
  }
}
