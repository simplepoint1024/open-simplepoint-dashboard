package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormCalculation;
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
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;

class FormWritebackMappingTest {
  private static final String CHECKSUM = "f".repeat(64);
  private static final FormExecutionPlanJournal.Signal SIGNAL =
      new FormExecutionPlanJournal.Signal(
          "terminal",
          TriggerKind.APPROVED,
          Instant.parse("2026-12-03T05:00:42.123456Z"),
          "process",
          null);
  private static final PublishedApplicationForm FORM = form();

  @Test
  void mergesUnrelatedEditsAndWritesOnlyApprovedOwnedRows() {
    var request =
        new Writeback(
            null,
            ConflictPolicy.PROTECT_FIELDS,
            List.of(
                new Assignment(
                    new Target(null, "status"), new Value(Source.DECISION, null, null, null, null)),
                new Assignment(
                    new Target(null, "decided"),
                    new Value(Source.DECIDED_AT, null, null, null, null)),
                new Assignment(
                    new Target("lines", "amount"),
                    new Value(
                        Source.CALCULATION,
                        null,
                        null,
                        new FormCalculation("1", "[row.quantity]*2"),
                        null))));
    var before = version(4, "PENDING", "first", 2, false);
    var current = version(7, "PENDING", "changed elsewhere", 2, true);
    FormWritebackMapping.validate(FORM, request, Map.of());
    var changes = FormWritebackMapping.changes(FORM, request, before, SIGNAL, Map.of());
    assertThat(
            FormWritebackMapping.prepare(
                    FORM, request, before, current, changes, List.of(), 4, Map.of())
                .values())
        .containsEntry("status", "APPROVED")
        .containsEntry("decided", "2026-12-03T05:00:42.123456Z")
        .containsEntry(
            "lines",
            List.of(
                Map.of("id", "row-1", "version", 3L, "values", Map.of("amount", 4)),
                Map.of("id", "row-2", "version", 0L, "values", Map.of())))
        .doesNotContainKey("note");

    assertThatThrownBy(
            () ->
                FormWritebackMapping.prepare(
                    FORM,
                    request,
                    before,
                    version(7, "PENDING", "first", 3, false),
                    changes,
                    List.of(),
                    4,
                    Map.of()))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            failure ->
                assertThat(failure.errorCode())
                    .isEqualTo(ApplicationFormErrorCode.RECORD_CONFLICT));
  }

  @Test
  void matchingAssignmentsProduceNoMutationWhileConflictsStillProtectTheOriginalValue() {
    var target = new Target(null, "status");
    var status =
        new Assignment(
            target,
            new Value(
                Source.CONSTANT,
                new FormValue(FormValueKind.STRING, "APPROVED"),
                null,
                null,
                null));
    var sameLine =
        new Assignment(
            new Target("lines", "amount"),
            new Value(Source.SNAPSHOT, null, new Target("lines", "amount"), null, null));
    var spec = new Writeback(null, ConflictPolicy.PROTECT_FIELDS, List.of(status, sameLine));
    var approved = version(4, "PENDING", "note", 2, false);
    var current = version(5, "APPROVED", "note", 2, false);
    var proposed = FormWritebackMapping.changes(FORM, spec, approved, SIGNAL, Map.of());
    var first =
        FormWritebackMapping.prepare(
            FORM, spec, approved, approved, proposed, List.of(), 4, Map.of());
    var change = new FormWritebackMapping.Change(target, null, "PENDING", "APPROVED");
    assertThat(first.values()).containsExactlyEntriesOf(Map.of("status", "APPROVED"));
    assertThat(first.changes()).containsExactly(change);
    var next =
        FormWritebackMapping.prepare(
            FORM, spec, approved, current, proposed, List.of(change), 5, Map.of());
    assertThat(next.values()).isEmpty();
    assertThat(next.changes()).isEmpty();
    assertThatThrownBy(
            () ->
                FormWritebackMapping.prepare(
                    FORM, spec, approved, current, proposed, List.of(), 4, Map.of()))
        .isInstanceOf(ApplicationFormException.class);
  }

  @Test
  void acceptsOnlyNamedExternalOutputsDeclaredByTheMatchingResultBranch() {
    var external =
        new org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Spec(
            org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Action
                .REQUEST_EXTERNAL_RESULT,
            null,
            null,
            new org.simplepoint.plugin.app.form.api.model.FormExecutionRule.External(
                "external-service"));
    var write =
        new Writeback(
            null,
            ConflictPolicy.PROTECT_FIELDS,
            List.of(
                new Assignment(
                    new Target(null, "status"),
                    new Value(
                        Source.RECEIPT,
                        null,
                        null,
                        null,
                        org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ReceiptField
                            .OUTPUT,
                        "order"))));
    var plan =
        new org.simplepoint.plugin.app.form.api.model.FormExecutionPlan(
            List.of(
                new org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Step(
                    "send",
                    "Send",
                    new org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Trigger(
                        TriggerKind.APPROVED, null),
                    external,
                    null,
                    null),
                new org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Step(
                    "receive",
                    "Receive",
                    new org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Trigger(
                        TriggerKind.STEP_SUCCEEDED, "send"),
                    null,
                    write,
                    null)));
    var declared = FormExecutionOutputSchema.forStep(FORM, plan, "send");
    assertThat(FormExecutionOutputSchema.types(declared))
        .isEqualTo(Map.of("SUCCEEDED", Map.of("order", FormValueKind.STRING)));
    var status =
        org.simplepoint.plugin.app.form.api.event.FormExternalActionEvents.ResultStatus.SUCCEEDED;
    var good = Map.of("order", new FormValue(FormValueKind.STRING, "PO-001"));
    FormExecutionOutputSchema.validate(
        FORM,
        declared.get("SUCCEEDED"),
        new org.simplepoint.plugin.app.form.api.event.FormExternalActionEvents.Report(
            "fingerprint", status, good));
    assertThatThrownBy(
            () ->
                FormExecutionOutputSchema.validate(
                    FORM,
                    declared.get("SUCCEEDED"),
                    new org.simplepoint.plugin.app.form.api.event.FormExternalActionEvents.Report(
                        "fingerprint",
                        status,
                        Map.of("unexpected", new FormValue(FormValueKind.STRING, "PO-001")))))
        .isInstanceOf(ApplicationFormException.class);
  }

  @Test
  void checksStrictVersionsAndAcceptsTheCausalPredecessorsOwnWrite() {
    var status = new Target(null, "status");
    var request =
        new Writeback(
            null,
            ConflictPolicy.REQUIRE_VERSION,
            List.of(
                new Assignment(
                    status,
                    new Value(
                        Source.CONSTANT,
                        new FormValue(FormValueKind.STRING, "REGISTERED"),
                        null,
                        null,
                        null))));
    var approved = version(4, "PENDING", "first", 2, false);
    var current = version(5, "APPROVED", "first", 2, false);
    var changes = FormWritebackMapping.changes(FORM, request, approved, SIGNAL, Map.of());
    assertThatThrownBy(
            () ->
                FormWritebackMapping.prepare(
                    FORM, request, approved, current, changes, List.of(), 4, Map.of()))
        .isInstanceOf(ApplicationFormException.class);
    assertThat(
            FormWritebackMapping.prepare(
                    FORM,
                    request,
                    approved,
                    current,
                    changes,
                    List.of(new FormWritebackMapping.Change(status, null, "PENDING", "APPROVED")),
                    5,
                    Map.of())
                .values())
        .containsOnlyKeys("status")
        .containsEntry("status", "REGISTERED");
  }

  @Test
  void aggregatesDetailRowsAndWritesApprovalDateAndAmountToRelatedTargetRecord() {
    var targetForm = targetForm();
    var related =
        new RelatedTarget("rel_contract", "contractId", "app", "contract-page", "contract-form", 1);
    var writeback =
        new Writeback(
            null,
            ConflictPolicy.PROTECT_FIELDS,
            List.of(
                new Assignment(
                    new Target(null, "approvedDate"),
                    new Value(Source.DECIDED_AT, null, null, null, null)),
                new Assignment(
                    new Target(null, "paidAmount"),
                    new Value(
                        Source.CALCULATION,
                        null,
                        null,
                        new FormCalculation("1", "SUM([lines.amount])"),
                        null),
                    WriteMode.ADD),
                new Assignment(
                    new Target(null, "remainingAmount"),
                    new Value(
                        Source.CALCULATION,
                        null,
                        null,
                        new FormCalculation("1", "SUM([lines.amount])"),
                        null),
                    WriteMode.SUBTRACT)),
            related);
    FormWritebackMapping.validateRelated(FORM, targetForm, writeback, Map.of(), Map.of());
    var approved = versionWithTwoLines(4, "PENDING", 120, 80);
    var inputs =
        FormWritebackMapping.relatedInputs(
            FORM, targetForm, writeback, approved, SIGNAL, Map.of(), Map.of());
    var liveTarget =
        new ApplicationFormRecordView(
            "contract-1",
            3L,
            FormRecordState.DRAFT,
            Map.of("approvedDate", "2026-11-01", "paidAmount", 50, "remainingAmount", 500));
    var mutation = FormWritebackMapping.prepareRelated(targetForm, inputs, liveTarget, Map.of());
    assertThat(mutation.values())
        .containsEntry("approvedDate", "2026-12-03")
        .containsEntry("paidAmount", 250)
        .containsEntry("remainingAmount", 300);
    assertThat(mutation.changes()).hasSize(3);

    // Null baseline on numeric target is treated as 0 for ADD.
    var emptyBaseline =
        new ApplicationFormRecordView(
            "contract-2",
            1L,
            FormRecordState.DRAFT,
            new java.util.HashMap<>(
                java.util.Collections.singletonMap("approvedDate", null)) {
              {
                put("paidAmount", null);
                put("remainingAmount", 1000);
              }
            });
    var fromNull = FormWritebackMapping.prepareRelated(targetForm, inputs, emptyBaseline, Map.of());
    assertThat(fromNull.values())
        .containsEntry("approvedDate", "2026-12-03")
        .containsEntry("paidAmount", 200)
        .containsEntry("remainingAmount", 800);
  }

  @Test
  void rejectsAdditiveModeOnNonNumericTargetAndDetailTargetsOnCrossFormWriteback() {
    var targetForm = targetForm();
    var related =
        new RelatedTarget("rel_contract", "contractId", "app", "contract-page", "contract-form", 1);
    var invalidMode =
        new Writeback(
            null,
            ConflictPolicy.PROTECT_FIELDS,
            List.of(
                new Assignment(
                    new Target(null, "approvedDate"),
                    new Value(Source.DECIDED_AT, null, null, null, null),
                    WriteMode.ADD)),
            related);
    assertThatThrownBy(
            () ->
                FormWritebackMapping.validateRelated(
                    FORM, targetForm, invalidMode, Map.of(), Map.of()))
        .isInstanceOf(ApplicationFormException.class);

    assertThatThrownBy(
            () ->
                new Writeback(
                    null,
                    ConflictPolicy.PROTECT_FIELDS,
                    List.of(
                        new Assignment(
                            new Target("lines", "amount"),
                            new Value(
                                Source.CONSTANT,
                                new FormValue(FormValueKind.INTEGER, "10"),
                                null,
                                null,
                                null))),
                    related))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static ApplicationFormRecordView versionWithTwoLines(
      long version, String status, int firstAmount, int secondAmount) {
    var rows =
        List.of(
            Map.<String, Object>of(
                "id", "row-1", "version", 1L, "values", Map.of("quantity", 1, "amount", firstAmount)),
            Map.<String, Object>of(
                "id",
                "row-2",
                "version",
                1L,
                "values",
                Map.of("quantity", 2, "amount", secondAmount)));
    return new ApplicationFormRecordView(
        "record",
        version,
        FormRecordState.SUBMITTED,
        Map.of(
            "status",
            status,
            "decided",
            "2026-12-03T04:00:00Z",
            "note",
            "ok",
            "lines",
            rows));
  }

  @Test
  void detailRowRelatedWritebackAggregatesDuplicateTargetsAndValidatesDetailScope() {
    var target = targetForm();
    var related =
        new RelatedTarget(
            "rel_lines_contract",
            "contractId",
            target.applicationId(),
            target.pageId(),
            target.formId(),
            target.formVersion(),
            "lines");
    var spec =
        new Writeback(
            null,
            ConflictPolicy.PROTECT_FIELDS,
            List.of(
                new Assignment(
                    new Target(null, "paidAmount"),
                    new Value(Source.SNAPSHOT, null, new Target("lines", "amount"), null, null),
                    WriteMode.ADD),
                new Assignment(
                    new Target(null, "remainingAmount"),
                    new Value(
                        Source.CALCULATION,
                        null,
                        null,
                        new FormCalculation("1", "[row.quantity]*2"),
                        null),
                    WriteMode.SUBTRACT),
                new Assignment(
                    new Target(null, "approvedDate"),
                    new Value(Source.DECIDED_AT, null, null, null, null))),
            related);
    FormWritebackMapping.validateRelated(FORM, target, spec, Map.of(), Map.of());

    var invalidOtherDetail =
        new Writeback(
            null,
            ConflictPolicy.PROTECT_FIELDS,
            List.of(
                new Assignment(
                    new Target(null, "paidAmount"),
                    new Value(Source.SNAPSHOT, null, new Target("other_lines", "amount"), null, null),
                    WriteMode.ADD)),
            related);
    assertThatThrownBy(
            () ->
                FormWritebackMapping.validateRelated(
                    FORM, target, invalidOtherDetail, Map.of(), Map.of()))
        .isInstanceOf(ApplicationFormException.class);

    var sourceRecord =
        new ApplicationFormRecordView(
            "rec-1",
            1,
            FormRecordState.SUBMITTED,
            Map.of(
                "status",
                "PENDING",
                "lines",
                List.of(
                    Map.of(
                        "id",
                        "r1",
                        "version",
                        0L,
                        "values",
                        Map.of("contractId", "sku-a", "quantity", 3, "amount", 50)),
                    Map.of(
                        "id",
                        "r2",
                        "version",
                        0L,
                        "values",
                        Map.of("contractId", "sku-b", "quantity", 4, "amount", 20)),
                    Map.of(
                        "id",
                        "r3",
                        "version",
                        0L,
                        "values",
                        Map.of("contractId", "sku-a", "quantity", 2, "amount", 30)))));
    var grouped =
        FormWritebackMapping.aggregateRelatedRows(
            FORM,
            target,
            spec,
            sourceRecord,
            SIGNAL,
            Map.of(),
            Map.of(),
            org.simplepoint.calculation.WorkCalendarLookup.DEFAULT);
    assertThat(grouped.keySet()).containsExactly("sku-a", "sku-b");
    var skuA =
        FormWritebackMapping.prepareRelated(
            target,
            grouped.get("sku-a"),
            new ApplicationFormRecordView(
                "sku-a",
                1,
                FormRecordState.SUBMITTED,
                Map.of("paidAmount", 100, "remainingAmount", 50, "approvedDate", "2026-01-01")),
            Map.of());
    assertThat(skuA.values())
        .containsEntry("paidAmount", 180)
        .containsEntry("remainingAmount", 40)
        .containsEntry("approvedDate", "2026-12-03");
    var skuB =
        FormWritebackMapping.prepareRelated(
            target,
            grouped.get("sku-b"),
            new ApplicationFormRecordView(
                "sku-b",
                1,
                FormRecordState.SUBMITTED,
                Map.of("paidAmount", 10, "remainingAmount", 20, "approvedDate", "2026-01-01")),
            Map.of());
    assertThat(skuB.values())
        .containsEntry("paidAmount", 30)
        .containsEntry("remainingAmount", 12)
        .containsEntry("approvedDate", "2026-12-03");
  }

  private static PublishedApplicationForm targetForm() {
    var fields =
        List.of(
            field("approvedDate", FormFieldType.DATE),
            field("paidAmount", FormFieldType.INT32),
            field("remainingAmount", FormFieldType.INT32));
    var document =
        new ApplicationFormDocument("1", fields, List.of(), List.of(), List.of(), List.of());
    return new PublishedApplicationForm(
        "tenant",
        "app",
        "contract-page",
        "Contracts",
        "contract-form",
        "Contract",
        1,
        "app.contract",
        "contract-model",
        1,
        CHECKSUM,
        document,
        1,
        1,
        List.of());
  }

  private static ApplicationFormRecordView version(
      long version, String status, String note, int quantity, boolean addedRow) {
    var rows = new java.util.ArrayList<Map<String, Object>>();
    rows.add(
        Map.of("id", "row-1", "version", 3L, "values", Map.of("quantity", quantity, "amount", 2)));
    if (addedRow) {
      rows.add(Map.of("id", "row-2", "version", 0L, "values", Map.of("quantity", 5, "amount", 0)));
    }
    return new ApplicationFormRecordView(
        "record",
        version,
        FormRecordState.SUBMITTED,
        Map.of("status", status, "decided", "2026-12-03T04:00:00Z", "note", note, "lines", rows));
  }

  private static PublishedApplicationForm form() {
    var detail =
        new FormDetailDefinition(
            "lines",
            "lines",
            "Lines",
            List.of(field("quantity", FormFieldType.INT32), field("amount", FormFieldType.INT32)),
            List.of());
    var fields =
        List.of(
            field("status", FormFieldType.STRING),
            field("note", FormFieldType.STRING),
            field("decided", FormFieldType.DATETIME));
    var document =
        new ApplicationFormDocument("1", fields, List.of(), List.of(), List.of(), List.of(detail));
    return new PublishedApplicationForm(
        "tenant",
        "app",
        "page",
        "Page",
        "form",
        "Form",
        1,
        "app.test",
        "model",
        1,
        CHECKSUM,
        document,
        1,
        1,
        List.of(new FormDetailBinding("lines", "line-model", 1, CHECKSUM)));
  }

  private static FormFieldDefinition field(String id, FormFieldType type) {
    return new FormFieldDefinition(
        id,
        id,
        id,
        id,
        type,
        FormStorageMode.STORED,
        false,
        false,
        type == FormFieldType.STRING ? 120 : null,
        null,
        null,
        null,
        List.of());
  }
}
