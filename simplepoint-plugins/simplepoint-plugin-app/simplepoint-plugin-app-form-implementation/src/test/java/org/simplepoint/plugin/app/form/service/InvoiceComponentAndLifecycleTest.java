package org.simplepoint.plugin.app.form.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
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
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.api.numbering.SerialNumberRule;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormSceneType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.component.InvoiceComponentContributor;
import org.simplepoint.plugin.app.form.service.FormInvoiceLifecycleCoordinator.SettlementTarget;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationStatus;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.AllocationView;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BindSourceRecordCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.BudgetBasis;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReconcileAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.ReserveAllocationsReceipt;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.RuleAction;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SettleAllocationsCommand;
import org.simplepoint.plugin.invoice.api.model.InvoiceModels.SplitMode;
import org.simplepoint.plugin.invoice.api.service.InvoiceAllocationPort;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents.Outcome;
import org.simplepoint.security.entity.User;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class InvoiceComponentAndLifecycleTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void contributorValidatesPropertiesAndPayloads() throws Exception {
    InvoiceComponentContributor contributor = new InvoiceComponentContributor();
    assertEquals(1, contributor.descriptors().size());
    FormComponentDefinition valid =
        invoiceComponent(
            Map.of(
                "allowPartialSplit", new FormValue(FormValueKind.BOOLEAN, "true"),
                "allowMultiple", new FormValue(FormValueKind.BOOLEAN, "false"),
                "budgetBasisOverride", new FormValue(FormValueKind.STRING, "EXCL_DEDUCTIBLE_TAX"),
                "requireVerifiedOverride", new FormValue(FormValueKind.STRING, "BLOCK"),
                "grossAmountFieldId", new FormValue(FormValueKind.STRING, "gross_total"),
                "expenseBookAmountFieldId", new FormValue(FormValueKind.STRING, "book_total"),
                "deductibleTaxFieldId", new FormValue(FormValueKind.STRING, "ded_tax")));
    contributor.validate(valid);
    assertFalse(InvoiceComponentContributor.allowMultiple(valid));
    assertTrue(InvoiceComponentContributor.allowPartialSplit(valid));
    assertEquals("EXCL_DEDUCTIBLE_TAX", InvoiceComponentContributor.budgetBasisOverride(valid));
    assertEquals("BLOCK", InvoiceComponentContributor.requireVerifiedOverride(valid));

    FormComponentDefinition badBasis =
        invoiceComponent(
            Map.of("budgetBasisOverride", new FormValue(FormValueKind.STRING, "UNKNOWN")));
    assertThrows(ApplicationFormException.class, () -> contributor.validate(badBasis));

    FormComponentDefinition badVerify =
        invoiceComponent(
            Map.of("requireVerifiedOverride", new FormValue(FormValueKind.STRING, "STRICT")));
    assertThrows(ApplicationFormException.class, () -> contributor.validate(badVerify));

    var twoAllocations =
        mapper.readTree(
            """
            {"allocations":[
              {"invoiceId":"inv-1","splitMode":"FULL","allocatedGross":"100.00"},
              {"invoiceId":"inv-2","splitMode":"FULL","allocatedGross":"200.00"}
            ]}
            """);
    assertThrows(
        ApplicationFormException.class,
        () -> InvoiceComponentContributor.validatePayload(twoAllocations, valid));

    FormComponentDefinition noPartial =
        invoiceComponent(Map.of("allowPartialSplit", new FormValue(FormValueKind.BOOLEAN, "false")));
    var partialPayload =
        mapper.readTree(
            """
            {"allocations":[{"invoiceId":"inv-1","splitMode":"BY_AMOUNT","allocatedGross":"50.00"}]}
            """);
    assertThrows(
        ApplicationFormException.class,
        () -> InvoiceComponentContributor.validatePayload(partialPayload, noPartial));
  }

  @Test
  void reserveBeforeSubmitEnrichesSnapshotAndAutofillsAmounts() {
    PluginRegistryPort registry = mock(PluginRegistryPort.class);
    InvoiceAllocationPort port = mock(InvoiceAllocationPort.class);
    when(registry.isPluginActiveForTenant("tenant-1", "com.simplepoint.invoice")).thenReturn(true);

    Map<String, Object> snapshot =
        Map.of(
            "version", "1",
            "grossTotal", "1060.00",
            "expenseBookTotal", "1000.00",
            "deductibleTaxTotal", "60.00");
    ReserveAllocationsReceipt receipt =
        new ReserveAllocationsReceipt(
            "idem-1",
            false,
            List.of(
                new AllocationView(
                    "alloc-1",
                    "tenant-1",
                    "inv-1",
                    null,
                    "idem-1:0",
                    SplitMode.BY_AMOUNT,
                    "app-fin",
                    "form-exp",
                    "rec-1",
                    null,
                    null,
                    "user-1",
                    "TRAVEL_HOTEL",
                    null,
                    new BigDecimal("1060.00"),
                    new BigDecimal("1000.00"),
                    new BigDecimal("60.00"),
                    true,
                    new BigDecimal("60.00"),
                    BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                    new BigDecimal("1000.00"),
                    AllocationStatus.RESERVED,
                    null,
                    Instant.now(),
                    Instant.now())),
            new BigDecimal("1060.00"),
            new BigDecimal("1000.00"),
            new BigDecimal("60.00"),
            new BigDecimal("60.00"),
            new BigDecimal("1000.00"),
            snapshot);
    when(port.reserveAllocations(any())).thenReturn(receipt);

    FormInvoiceLifecycleCoordinator coordinator =
        new FormInvoiceLifecycleCoordinator(registry, port, mapper);
    PublishedApplicationForm form =
        publishedForm(
            invoiceComponent(
                Map.of(
                    "budgetBasisOverride",
                        new FormValue(FormValueKind.STRING, "EXCL_DEDUCTIBLE_TAX"),
                    "requireVerifiedOverride", new FormValue(FormValueKind.STRING, "WARN"),
                    "grossAmountFieldId", new FormValue(FormValueKind.STRING, "gross_total"),
                    "expenseBookAmountFieldId", new FormValue(FormValueKind.STRING, "book_total"),
                    "deductibleTaxFieldId", new FormValue(FormValueKind.STRING, "ded_tax"))));

    Map<String, Object> inputValues =
        Map.of(
            "invoice_bundle",
            Map.of(
                "allocations",
                List.of(
                    Map.of(
                        "invoiceId", "inv-1",
                        "splitMode", "BY_AMOUNT",
                        "requestedGross", "1060.00",
                        "expenseSubjectCode", "TRAVEL_HOTEL"))));

    // Draft does NOT reserve
    var draftRes =
        coordinator.reserveBeforeSubmit(
            form, "user-1", "rec-1", "op-1", FormRecordState.DRAFT, inputValues);
    assertFalse(draftRes.hasReservations());
    verify(port, never()).reserveAllocations(any());

    // Submit reserves, patches canonical JSON text fieldSnapshot, and auto-fills sibling amount fields
    var submitRes =
        coordinator.reserveBeforeSubmit(
            form, "user-1", "rec-1", "op-1", FormRecordState.SUBMITTED, inputValues);
    assertTrue(submitRes.hasReservations());
    Object storedSnapshot = submitRes.effectiveValues().get("invoice_bundle");
    assertTrue(storedSnapshot instanceof String, "JSON field snapshot must be serialized text");
    assertTrue(((String) storedSnapshot).contains("\"grossTotal\":\"1060.00\""));
    assertEquals("1060", submitRes.effectiveValues().get("gross_total"));
    assertEquals("1000", submitRes.effectiveValues().get("book_total"));
    assertEquals("60", submitRes.effectiveValues().get("ded_tax"));

    ArgumentCaptor<ReserveAllocationsCommand> captor =
        ArgumentCaptor.forClass(ReserveAllocationsCommand.class);
    verify(port).reserveAllocations(captor.capture());
    assertEquals(BudgetBasis.EXCL_DEDUCTIBLE_TAX, captor.getValue().budgetBasisOverride());
    assertEquals(RuleAction.WARN, captor.getValue().requireVerifiedOverride());
    assertEquals("rec-1", captor.getValue().sourceRecordId());

    // Compensate release on DNA failure
    coordinator.compensateRelease(submitRes);
    verify(port).releaseAllocations(any(SettleAllocationsCommand.class));
  }

  @Test
  void reserveBlocksWhenPluginUninstalledOrQuotaInsufficient() {
    PluginRegistryPort registry = mock(PluginRegistryPort.class);
    InvoiceAllocationPort port = mock(InvoiceAllocationPort.class);
    when(registry.isPluginActiveForTenant("tenant-1", "com.simplepoint.invoice")).thenReturn(false);

    FormInvoiceLifecycleCoordinator coordinator =
        new FormInvoiceLifecycleCoordinator(registry, port, mapper);
    PublishedApplicationForm form = publishedForm(invoiceComponent(Map.of()));
    Map<String, Object> values =
        Map.of(
            "invoice_bundle",
            Map.of("allocations", List.of(Map.of("invoiceId", "inv-1", "splitMode", "FULL"))));

    ApplicationFormException uninstalled =
        assertThrows(
            ApplicationFormException.class,
            () ->
                coordinator.reserveBeforeSubmit(
                    form, "user-1", "rec-1", "op-1", FormRecordState.SUBMITTED, values));
    assertEquals(ApplicationFormErrorCode.RECORD_OPERATION_REJECTED, uninstalled.errorCode());
    verify(port, never()).reserveAllocations(any());

    when(registry.isPluginActiveForTenant("tenant-1", "com.simplepoint.invoice")).thenReturn(true);
    when(port.reserveAllocations(any()))
        .thenThrow(new InvoiceException(InvoiceErrorCode.INVOICE_QUOTA_EXCEEDED, "剩余额度不足"));
    ApplicationFormException rejected =
        assertThrows(
            ApplicationFormException.class,
            () ->
                coordinator.reserveBeforeSubmit(
                    form, "user-1", "rec-1", "op-1", FormRecordState.SUBMITTED, values));
    assertEquals(ApplicationFormErrorCode.RECORD_OPERATION_REJECTED, rejected.errorCode());
    assertEquals("invoice.error.quotaExceeded", rejected.messageKey());
    assertEquals("剩余额度不足", rejected.getMessage());
  }

  @Test
  void workflowTerminalOutcomesConsumeOrReleaseIdempotently() {
    InvoiceAllocationPort port = mock(InvoiceAllocationPort.class);
    when(port.prePaymentReverify(eq("tenant-1"), eq("user-1"), any()))
        .thenReturn(new InvoiceComplianceReport("PASS", List.of()));
    FormInvoiceLifecycleCoordinator coordinator =
        new FormInvoiceLifecycleCoordinator(null, port, mapper);

    SettlementTarget target =
        new SettlementTarget("tenant-1", "sub-123", "user-1", "rec-99", true);
    coordinator.onWorkflowTerminalOutcome(
        target, new Outcome("COMPLETED", "inst-1", null, Instant.now(), Boolean.TRUE));
    verify(port, times(2)).prePaymentReverify(eq("tenant-1"), eq("user-1"), any());
    verify(port, times(2)).consumeAllocations(any(SettleAllocationsCommand.class));

    coordinator.onWorkflowTerminalOutcome(
        target, new Outcome("REJECTED", "inst-1", null, Instant.now(), null));
    verify(port, times(2)).releaseAllocations(any(SettleAllocationsCommand.class));

    // COMPLETED with approved == false must release reserved allocations instead of consuming
    coordinator.onWorkflowTerminalOutcome(
        target, new Outcome("COMPLETED", "inst-1", null, Instant.now(), Boolean.FALSE));
    verify(port, times(2)).consumeAllocations(any(SettleAllocationsCommand.class));
    verify(port, times(4)).releaseAllocations(any(SettleAllocationsCommand.class));

    // Delete release
    coordinator.releaseOnRecordDelete(publishedForm(invoiceComponent(Map.of())), "user-1", "rec-99");
    verify(port, times(5)).releaseAllocations(any(SettleAllocationsCommand.class));
  }

  @Test
  void mergeCommittedInvoiceValuesOverlaysSnapshotAndAutoFillTargetsOnly() {
    FormComponentDefinition component =
        invoiceComponent(
            Map.of(
                "grossAmountFieldId", new FormValue(FormValueKind.STRING, "gross_total"),
                "expenseBookAmountFieldId", new FormValue(FormValueKind.STRING, "book_amount"),
                "deductibleTaxFieldId", new FormValue(FormValueKind.STRING, "deductible_tax")));
    ApplicationFormDocument doc = publishedForm(component).document();
    Map<String, Object> submitted =
        Map.of("expense_subject", "差旅报销", "invoice_bundle", "{\"allocations\":[{\"invoiceId\":\"inv-1\"}]}");
    Map<String, Object> committed =
        Map.of(
            "expense_subject", "被篡改摘要不应覆盖",
            "invoice_bundle", "{\"schemaVersion\":1,\"allocations\":[{\"allocationId\":\"a1\"}]}",
            "gross_total", "636",
            "book_amount", "600",
            "deductible_tax", "36");

    assertTrue(
        FormInvoiceLifecycleCoordinator.hasInvoicePayload(doc, FormRecordState.SUBMITTED, submitted));
    assertFalse(
        FormInvoiceLifecycleCoordinator.hasInvoicePayload(doc, FormRecordState.DRAFT, submitted));

    Map<String, Object> merged =
        FormInvoiceLifecycleCoordinator.mergeCommittedInvoiceValues(doc, submitted, committed);
    assertEquals("差旅报销", merged.get("expense_subject"));
    assertEquals(committed.get("invoice_bundle"), merged.get("invoice_bundle"));
    assertEquals("636", merged.get("gross_total"));
    assertEquals("600", merged.get("book_amount"));
    assertEquals("36", merged.get("deductible_tax"));
  }

  @Test
  void resubmitAfterRejectionUsesFreshAttemptIdemKeyAndPersistsSourceRecordBinding() {
    PluginRegistryPort registry = mock(PluginRegistryPort.class);
    InvoiceAllocationPort port = mock(InvoiceAllocationPort.class);
    when(registry.isPluginActiveForTenant("tenant-1", "com.simplepoint.invoice")).thenReturn(true);
    when(port.reserveAllocations(any()))
        .thenAnswer(
            inv -> {
              ReserveAllocationsCommand cmd = inv.getArgument(0);
              return new ReserveAllocationsReceipt(
                  cmd.idempotencyKey(),
                  false,
                  List.of(
                      new AllocationView(
                          "alloc-" + cmd.sourceRecordId(),
                          "tenant-1",
                          "inv-1",
                          null,
                          cmd.idempotencyKey() + ":0",
                          SplitMode.FULL,
                          "app-fin",
                          "form-exp",
                          cmd.sourceRecordId(),
                          null,
                          null,
                          "user-1",
                          null,
                          null,
                          new BigDecimal("100.00"),
                          new BigDecimal("94.34"),
                          new BigDecimal("5.66"),
                          true,
                          new BigDecimal("5.66"),
                          BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                          new BigDecimal("94.34"),
                          AllocationStatus.RESERVED,
                          null,
                          Instant.now(),
                          Instant.now())),
                  new BigDecimal("100.00"),
                  new BigDecimal("94.34"),
                  new BigDecimal("5.66"),
                  new BigDecimal("5.66"),
                  new BigDecimal("94.34"),
                  Map.of("grossTotal", "100.00"));
            });

    FormInvoiceLifecycleCoordinator coordinator =
        new FormInvoiceLifecycleCoordinator(registry, port, mapper);
    PublishedApplicationForm form = publishedForm(invoiceComponent(Map.of()));
    Map<String, Object> values =
        Map.of(
            "invoice_bundle",
            Map.of("allocations", List.of(Map.of("invoiceId", "inv-1", "splitMode", "FULL"))));

    // Two distinct submission attempts for the same recordId (e.g. resubmit after rejection)
    coordinator.reserveBeforeSubmit(
        form, "user-1", "rec-1", "op-attempt-1", FormRecordState.SUBMITTED, values);
    coordinator.reserveBeforeSubmit(
        form, "user-1", "rec-1", "op-attempt-2", FormRecordState.SUBMITTED, values);
    // Retrying attempt 2 with the same operationKey reuses the exact same idempotencyKey
    coordinator.reserveBeforeSubmit(
        form, "user-1", "rec-1", "op-attempt-2", FormRecordState.SUBMITTED, values);

    // Direct submit with recordId == null && operationKey == null persists sourceRecordId + allocationIds
    final var directRes =
        coordinator.reserveBeforeSubmit(
            form, "user-1", null, null, FormRecordState.SUBMITTED, values);

    ArgumentCaptor<ReserveAllocationsCommand> captor =
        ArgumentCaptor.forClass(ReserveAllocationsCommand.class);
    verify(port, times(4)).reserveAllocations(captor.capture());
    List<ReserveAllocationsCommand> cmds = captor.getAllValues();
    assertNotEquals(cmds.get(0).idempotencyKey(), cmds.get(1).idempotencyKey());
    assertEquals(cmds.get(1).idempotencyKey(), cmds.get(2).idempotencyKey());

    String directSourceId = cmds.get(3).sourceRecordId();
    assertNotNull(directSourceId);
    assertTrue(directSourceId.startsWith("op:form-exp:"));

    List<String> extractedSources =
        coordinator.extractPersistedSourceRecordIds(form.document(), directRes.effectiveValues());
    List<String> extractedAllocations =
        FormInvoiceLifecycleCoordinator.extractPersistedAllocationIds(
            form.document(), directRes.effectiveValues(), mapper);
    assertEquals(List.of(directSourceId), extractedSources);
    assertEquals(List.of("alloc-" + directSourceId), extractedAllocations);

    // Deleting the record with persisted sourceRecordIds releases that exact binding
    coordinator.releaseOnRecordDelete(form, "user-1", "rec-generated", extractedSources);
    ArgumentCaptor<SettleAllocationsCommand> releaseCaptor =
        ArgumentCaptor.forClass(SettleAllocationsCommand.class);
    verify(port, times(2)).releaseAllocations(releaseCaptor.capture());
    assertTrue(
        releaseCaptor.getAllValues().stream()
            .anyMatch(c -> directSourceId.equals(c.sourceRecordId())));
  }

  @Test
  void workflowTerminalOutcomeSurfacesRiskBlocksAndTransientFailuresWithoutSilentLoss() {
    InvoiceAllocationPort port = mock(InvoiceAllocationPort.class);
    when(port.prePaymentReverify("tenant-1", "user-1", "op:form-exp:tok-1"))
        .thenReturn(new InvoiceComplianceReport("BLOCKED", List.of()));

    FormInvoiceLifecycleCoordinator coordinator =
        new FormInvoiceLifecycleCoordinator(null, port, mapper);
    String submissionId = "a".repeat(64);
    SettlementTarget target =
        new SettlementTarget(
            "tenant-1",
            submissionId,
            "user-1",
            "rec-1",
            true,
            List.of("op:form-exp:tok-1"),
            List.of("alloc-1"));
    Outcome approved = new Outcome("COMPLETED", "inst-1", null, Instant.now(), Boolean.TRUE);

    InvoiceException blocked =
        assertThrows(
            InvoiceException.class, () -> coordinator.onWorkflowTerminalOutcome(target, approved));
    assertEquals(InvoiceErrorCode.INVOICE_RISK_BLOCKED.code(), blocked.code());
    verify(port, never()).consumeAllocations(any());

    // FormWorkflowResultHandler records permanent ATTENTION status on INVOICE_RISK_BLOCKED and rethrows
    FormSubmissionJournal journal = mock(FormSubmissionJournal.class);
    when(journal.findSettlementTarget("tenant-1", submissionId)).thenReturn(target);
    FormWorkflowResultHandler handler = new FormWorkflowResultHandler(journal, coordinator);
    var event =
        WorkflowSubmissionEvents.result("tenant-1", submissionId, 1, approved, Instant.now());

    assertThrows(InvoiceException.class, () -> handler.handle(event));
    verify(journal)
        .recordInvoiceSettlementFailure(
            "tenant-1", submissionId, InvoiceErrorCode.INVOICE_RISK_BLOCKED.code(), true);

    // Transient settlement error records retryable failure and rethrows
    doThrow(new IllegalStateException("downstream timeout"))
        .when(port)
        .releaseAllocations(any(SettleAllocationsCommand.class));
    Outcome rejected = new Outcome("REJECTED", "inst-1", null, Instant.now(), null);
    var rejectEvent =
        WorkflowSubmissionEvents.result("tenant-1", submissionId, 1, rejected, Instant.now());
    assertThrows(IllegalStateException.class, () -> handler.handle(rejectEvent));
    verify(journal)
        .recordInvoiceSettlementFailure(
            "tenant-1", submissionId, "INVOICE_SETTLEMENT_FAILED", false);
  }

  @Test
  void compensateNewlyReservedSkipsReplayedHandles() {
    InvoiceAllocationPort port = mock(InvoiceAllocationPort.class);
    FormInvoiceLifecycleCoordinator coordinator =
        new FormInvoiceLifecycleCoordinator(null, port, mapper);
    var mixed =
        new FormInvoiceLifecycleCoordinator.ReservationContext(
            Map.of(),
            List.of(
                new FormInvoiceLifecycleCoordinator.ReservedHandle(
                    "tenant-1", "user-1", "rec-replayed", "f1", true),
                new FormInvoiceLifecycleCoordinator.ReservedHandle(
                    "tenant-1", "user-1", "rec-fresh", "f2", false)));

    coordinator.compensateNewlyReserved(mixed);
    ArgumentCaptor<SettleAllocationsCommand> captor =
        ArgumentCaptor.forClass(SettleAllocationsCommand.class);
    verify(port, times(1)).releaseAllocations(captor.capture());
    assertEquals("rec-fresh", captor.getValue().sourceRecordId());
  }

  @Test
  void contributorValidatesDetailFillMappingProperties() {
    InvoiceComponentContributor contributor = new InvoiceComponentContributor();
    FormComponentDefinition valid =
        invoiceComponent(
            Map.of(
                "detailTargetId", new FormValue(FormValueKind.STRING, "expenseItems"),
                "detailDateFieldId", new FormValue(FormValueKind.STRING, "expenseDate"),
                "detailInvoiceNoFieldId", new FormValue(FormValueKind.STRING, "invoiceNo"),
                "detailAmountFieldId", new FormValue(FormValueKind.STRING, "lineAmount"),
                "detailDescriptionFieldId", new FormValue(FormValueKind.STRING, "expenseDesc")));
    contributor.validate(valid);
    assertEquals("expenseItems", InvoiceComponentContributor.detailTargetId(valid));
    assertEquals("expenseDate", InvoiceComponentContributor.detailDateFieldId(valid));
    assertEquals("invoiceNo", InvoiceComponentContributor.detailInvoiceNoFieldId(valid));
    assertEquals("lineAmount", InvoiceComponentContributor.detailAmountFieldId(valid));
    assertEquals("expenseDesc", InvoiceComponentContributor.detailDescriptionFieldId(valid));

    FormComponentDefinition badDetailTarget =
        invoiceComponent(
            Map.of("detailTargetId", new FormValue(FormValueKind.STRING, "invalid field!")));
    assertThrows(ApplicationFormException.class, () -> contributor.validate(badDetailTarget));
  }

  @Test
  @SuppressWarnings("unchecked")
  void detailTableInvoiceReserveAutofillExtractAndMergeWorkEndToEnd() {
    PluginRegistryPort registry = mock(PluginRegistryPort.class);
    InvoiceAllocationPort port = mock(InvoiceAllocationPort.class);
    when(registry.isPluginActiveForTenant("tenant-1", "com.simplepoint.invoice")).thenReturn(true);

    ReserveAllocationsReceipt receipt =
        new ReserveAllocationsReceipt(
            "idem-detail",
            false,
            List.of(
                new AllocationView(
                    "alloc-row-1",
                    "tenant-1",
                    "inv-row-1",
                    null,
                    "idem-detail:0",
                    SplitMode.FULL,
                    "app-fin",
                    "form-exp",
                    "op:op-detail-1",
                    "expenseItems:row-0",
                    null,
                    "user-1",
                    null,
                    null,
                    new BigDecimal("636.00"),
                    new BigDecimal("600.00"),
                    new BigDecimal("36.00"),
                    true,
                    new BigDecimal("36.00"),
                    BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                    new BigDecimal("600.00"),
                    AllocationStatus.RESERVED,
                    null,
                    Instant.now(),
                    Instant.now())),
            new BigDecimal("636.00"),
            new BigDecimal("600.00"),
            new BigDecimal("36.00"),
            new BigDecimal("36.00"),
            new BigDecimal("600.00"),
            Map.of("schemaVersion", 1, "grossTotal", "636.00"));
    when(port.reserveAllocations(any())).thenReturn(receipt);

    FormComponentDefinition detailInvoiceNode =
        new FormComponentDefinition(
            "cmp-detail-inv",
            InvoiceComponentContributor.INVOICE_TYPE,
            "1",
            "rowInvoice",
            24,
            "行发票",
            null,
            null,
            null,
            false,
            Map.of(
                "grossAmountFieldId", new FormValue(FormValueKind.STRING, "lineAmount"),
                "deductibleTaxFieldId", new FormValue(FormValueKind.STRING, "lineTax")),
            List.of());
    FormComponentDefinition detailContainer =
        new FormComponentDefinition(
            "cmp-detail-table",
            "data.detail",
            "1",
            null,
            24,
            "费用明细",
            null,
            null,
            null,
            false,
            Map.of("detailId", new FormValue(FormValueKind.STRING, "expenseItems")),
            List.of(detailInvoiceNode));
    ApplicationFormDocument doc =
        new ApplicationFormDocument(
            "1.0",
            List.of(),
            List.of(),
            List.of(
                new FormSceneDefinition(
                    "main",
                    "main",
                    "主表单",
                    FormSceneType.MAIN,
                    null,
                    new FormComponentDefinition(
                        "root",
                        "layout.form",
                        "1",
                        null,
                        24,
                        "主表单",
                        null,
                        null,
                        null,
                        false,
                        Map.of(),
                        List.of(detailContainer)))),
            List.of(),
            List.of(
                new FormDetailDefinition(
                    "expenseItems", "expense_items", "费用明细", List.of(), List.of())));
    final PublishedApplicationForm form =
        new PublishedApplicationForm(
            "tenant-1",
            "app-fin",
            "page-exp",
            "费用报销",
            "form-exp",
            "费用报销单",
            1,
            "app.fin.exp",
            "model-exp",
            1,
            "checksum-1",
            doc,
            1,
            1L,
            List.of());

    assertTrue(FormInvoiceLifecycleCoordinator.hasInvoiceComponent(doc));
    assertTrue(FormInvoiceLifecycleCoordinator.hasDetailInvoiceComponent(doc));

    Map<String, Object> submittedValues =
        Map.of(
            "expenseItems",
            List.of(
                Map.of(
                    "values",
                    Map.of(
                        "rowInvoice",
                        Map.of(
                            "allocations",
                            List.of(Map.of("invoiceId", "inv-row-1", "splitMode", "FULL")))))));
    assertTrue(
        FormInvoiceLifecycleCoordinator.hasInvoicePayload(
            doc, FormRecordState.SUBMITTED, submittedValues));

    FormInvoiceLifecycleCoordinator coordinator =
        new FormInvoiceLifecycleCoordinator(registry, port, mapper);
    var res =
        coordinator.reserveBeforeSubmit(
            form, "user-1", null, "op-detail-1", FormRecordState.SUBMITTED, submittedValues);
    assertTrue(res.hasReservations());

    ArgumentCaptor<ReserveAllocationsCommand> captor =
        ArgumentCaptor.forClass(ReserveAllocationsCommand.class);
    verify(port).reserveAllocations(captor.capture());
    assertEquals("expenseItems:row-0", captor.getValue().sourceDetailRowId());

    List<Map<String, Object>> patchedRows =
        (List<Map<String, Object>>) res.effectiveValues().get("expenseItems");
    Map<String, Object> patchedRowValues =
        (Map<String, Object>) patchedRows.get(0).get("values");
    assertEquals("636", patchedRowValues.get("lineAmount"));
    assertEquals("36", patchedRowValues.get("lineTax"));
    assertEquals(
        List.of("op:op-detail-1"),
        coordinator.extractPersistedSourceRecordIds(doc, res.effectiveValues()));
    assertEquals(
        List.of("alloc-row-1"),
        FormInvoiceLifecycleCoordinator.extractPersistedAllocationIds(
            doc, res.effectiveValues(), mapper));

    Map<String, Object> merged =
        FormInvoiceLifecycleCoordinator.mergeCommittedInvoiceValues(
            doc, submittedValues, res.effectiveValues());
    List<Map<String, Object>> mergedRows = (List<Map<String, Object>>) merged.get("expenseItems");
    Map<String, Object> mergedRowValues = (Map<String, Object>) mergedRows.get(0).get("values");
    assertEquals("636", mergedRowValues.get("lineAmount"));
    assertEquals("36", mergedRowValues.get("lineTax"));
  }

  @Test
  void reconcileBeforeUpdateAndBindAfterCommitPropagateTraceabilityMetadata() {
    PluginRegistryPort registry = mock(PluginRegistryPort.class);
    InvoiceAllocationPort port = mock(InvoiceAllocationPort.class);
    when(registry.isPluginActiveForTenant("tenant-1", "com.simplepoint.invoice")).thenReturn(true);

    ReserveAllocationsReceipt reconcileReceipt =
        new ReserveAllocationsReceipt(
            "idem-rec",
            false,
            List.of(
                new AllocationView(
                    "alloc-swapped",
                    "tenant-1",
                    "inv-2",
                    null,
                    "idem-rec:0",
                    SplitMode.FULL,
                    "app-fin",
                    "form-exp",
                    "rec-100",
                    null,
                    null,
                    "user-1",
                    null,
                    null,
                    new BigDecimal("424.00"),
                    new BigDecimal("400.00"),
                    new BigDecimal("24.00"),
                    true,
                    new BigDecimal("24.00"),
                    BudgetBasis.EXCL_DEDUCTIBLE_TAX,
                    new BigDecimal("400.00"),
                    AllocationStatus.RESERVED,
                    null,
                    Instant.now(),
                    Instant.now(),
                    "page-exp",
                    "EXP-2026-0099",
                    "客户差旅报销",
                    "张三")),
            new BigDecimal("424.00"),
            new BigDecimal("400.00"),
            new BigDecimal("24.00"),
            new BigDecimal("24.00"),
            new BigDecimal("400.00"),
            Map.of("schemaVersion", 1, "grossTotal", "424.00"));
    when(port.reconcileAllocations(any())).thenReturn(reconcileReceipt);

    AuthorizationContext authCtx = new AuthorizationContext();
    authCtx.setUserId("user-1");
    authCtx.setAttributes(Map.of("X-Tenant-Id", "tenant-1", "X-User-Display-Name", "张三"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, authCtx);
    try {
      ApplicationFormDocument doc =
          new ApplicationFormDocument(
              "1.0",
              List.of(
                  new FormFieldDefinition(
                      "claimNo",
                      "claim_no",
                      "单号",
                      "单号",
                      FormFieldType.STRING,
                      FormStorageMode.STORED,
                      false,
                      false,
                      64,
                      null,
                      null,
                      null,
                      List.of(),
                      null,
                      null,
                      null,
                      null,
                      null,
                      new SerialNumberRule(
                          1, SerialNumberRule.Mode.SNOWFLAKE, null, null, null, null)),
                  new FormFieldDefinition(
                      "claimTitle",
                      "claim_title",
                      "事由",
                      "事由",
                      FormFieldType.STRING,
                      FormStorageMode.STORED,
                      false,
                      false,
                      200,
                      null,
                      null,
                      null,
                      List.of()),
                  new FormFieldDefinition(
                      "invoice_bundle",
                      "invoice_bundle",
                      "关联发票",
                      "关联发票",
                      FormFieldType.JSON,
                      FormStorageMode.STORED,
                      false,
                      false,
                      null,
                      null,
                      null,
                      null,
                      List.of())),
              List.of(),
              List.of(
                  new FormSceneDefinition(
                      "main",
                      "main",
                      "主表单",
                      FormSceneType.MAIN,
                      null,
                      new FormComponentDefinition(
                          "root",
                          "layout.form",
                          "1",
                          null,
                          24,
                          "主表单",
                          null,
                          null,
                          null,
                          false,
                          Map.of(),
                          List.of(
                              invoiceComponent(
                                  Map.of(
                                      "grossAmountFieldId",
                                      new FormValue(FormValueKind.STRING, "gross_total"))))))),
              List.of());
      PublishedApplicationForm form =
          new PublishedApplicationForm(
              "tenant-1",
              "app-fin",
              "page-exp",
              "费用报销",
              "form-exp",
              "费用报销单",
              1,
              "app.fin.exp",
              "model-exp",
              1,
              "checksum-1",
              doc,
              1,
              1L,
              List.of());

      FormInvoiceLifecycleCoordinator coordinator =
          new FormInvoiceLifecycleCoordinator(registry, port, mapper);
      Map<String, Object> currentValues =
          Map.of(
              "claimNo", "EXP-2026-0099",
              "claimTitle", "客户差旅报销",
              "invoice_bundle", "{\"sourceRecordId\":\"op:sub-old\",\"allocationIds\":[\"alloc-old\"]}");
      Map<String, Object> incomingValues =
          Map.of(
              "claimNo", "EXP-2026-0099",
              "claimTitle", "客户差旅报销",
              "invoice_bundle",
              Map.of("allocations", List.of(Map.of("invoiceId", "inv-2", "splitMode", "FULL"))));

      var reconciled =
          coordinator.reconcileBeforeUpdate(
              form,
              "user-1",
              "rec-100",
              "op-edit-1",
              FormRecordState.SUBMITTED,
              FormRecordState.SUBMITTED,
              currentValues,
              incomingValues);
      assertTrue(reconciled.hasReservations());
      assertEquals("424", reconciled.effectiveValues().get("gross_total"));

      ArgumentCaptor<ReconcileAllocationsCommand> recCaptor =
          ArgumentCaptor.forClass(ReconcileAllocationsCommand.class);
      verify(port).reconcileAllocations(recCaptor.capture());
      assertEquals("page-exp", recCaptor.getValue().sourcePageId());
      assertEquals("rec-100", recCaptor.getValue().sourceRecordId());
      assertEquals(List.of("op:sub-old"), recCaptor.getValue().previousSourceRecordIds());
      assertEquals("EXP-2026-0099", recCaptor.getValue().sourceBillNo());
      assertEquals("客户差旅报销", recCaptor.getValue().sourceTitle());
      assertEquals("张三", recCaptor.getValue().claimantDisplayName());

      // Post-commit bindSourceRecord stamps real recordId, pageId, billNo, title, claimantDisplayName
      var prevReservation =
          new FormInvoiceLifecycleCoordinator.ReservationContext(
              reconciled.effectiveValues(),
              List.of(
                  new FormInvoiceLifecycleCoordinator.ReservedHandle(
                      "tenant-1",
                      "user-1",
                      "op:sub-new",
                      "invoice_bundle",
                      false,
                      List.of("alloc-swapped"))));
      coordinator.bindAfterCommit(
          form, "user-1", "rec-100", reconciled.effectiveValues(), prevReservation);
      ArgumentCaptor<BindSourceRecordCommand> bindCaptor =
          ArgumentCaptor.forClass(BindSourceRecordCommand.class);
      verify(port).bindSourceRecord(bindCaptor.capture());
      assertEquals("op:sub-new", bindCaptor.getValue().previousSourceRecordId());
      assertEquals("rec-100", bindCaptor.getValue().sourceRecordId());
      assertEquals("page-exp", bindCaptor.getValue().sourcePageId());
      assertEquals("EXP-2026-0099", bindCaptor.getValue().sourceBillNo());
      assertEquals("客户差旅报销", bindCaptor.getValue().sourceTitle());
      assertEquals("张三", bindCaptor.getValue().claimantDisplayName());
      assertEquals(List.of("alloc-swapped"), bindCaptor.getValue().allocationIds());
    } finally {
      RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    }
  }

  @Test
  void partialSubmittedUpdateOmittingInvoiceFieldPreservesAllocationsAndStripsStaleTargetsOnlyOnSwap() {
    PluginRegistryPort registry = mock(PluginRegistryPort.class);
    InvoiceAllocationPort port = mock(InvoiceAllocationPort.class);
    when(registry.isPluginActiveForTenant("tenant-1", "com.simplepoint.invoice")).thenReturn(true);

    PublishedApplicationForm form =
        publishedForm(
            invoiceComponent(
                Map.of(
                    "grossAmountFieldId", new FormValue(FormValueKind.STRING, "invoiceGrossTotal"),
                    "deductibleTaxFieldId", new FormValue(FormValueKind.STRING, "invoiceTax"))));
    FormInvoiceLifecycleCoordinator coordinator =
        new FormInvoiceLifecycleCoordinator(registry, port, new ObjectMapper());

    Map<String, Object> existingValues =
        Map.of(
            "invoice_bundle",
            "{\"allocations\":[{\"invoiceId\":\"inv-1\",\"allocationId\":\"alloc-1\"}]}",
            "invoiceGrossTotal",
            "636.00",
            "invoiceTax",
            "36.00");

    // 1. Workflow writeback (e.g. mark_approved) sends partial update omitting invoice_bundle
    Map<String, Object> partialPatch = Map.of("approvalStatus", "APPROVED");
    FormInvoiceLifecycleCoordinator.ReservationContext partialCtx =
        coordinator.reconcileBeforeUpdate(
            form,
            "user-1",
            "rec-100",
            "op-approve-writeback",
            FormRecordState.SUBMITTED,
            FormRecordState.SUBMITTED,
            existingValues,
            partialPatch);
    assertFalse(partialCtx.hasReservations());
    verify(port, never()).reconcileAllocations(any());

    // stripStaleAutoFillTargetsForUpdate keeps currentValues intact for partial patch
    assertSame(
        existingValues,
        coordinator.stripStaleAutoFillTargetsForUpdate(
            form.document(), existingValues, partialPatch, FormRecordState.SUBMITTED));

    // 2. Explicit swap updating invoice_bundle while omitting invoiceGrossTotal strips stale target
    Map<String, Object> swapWithoutGross =
        Map.of(
            "payableAmount",
            "424.00",
            "invoice_bundle",
            "{\"allocations\":[{\"invoiceId\":\"inv-2\",\"allocatedGross\":\"424.00\"}]}");
    Map<String, Object> sanitized =
        coordinator.stripStaleAutoFillTargetsForUpdate(
            form.document(), existingValues, swapWithoutGross, FormRecordState.SUBMITTED);
    assertFalse(sanitized.containsKey("invoiceGrossTotal"));
    assertFalse(sanitized.containsKey("invoiceTax"));
    assertTrue(sanitized.containsKey("invoice_bundle"));

    // 3. SecurityContext User nickname takes priority over bare UUID username during bindAfterCommit
    User user = new User();
    user.setId("c26e1624-b2bc-40af-afd6-9989d06d5241");
    user.setNickname("超级管理员");
    user.setEmail("admin@example.com");
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));
    try {
      coordinator.bindAfterCommit(
          form,
          user.getId(),
          "rec-100",
          Map.of("expenseSubject", "财务差旅报销"),
          new FormInvoiceLifecycleCoordinator.ReservationContext(
              Map.of(),
              List.of(
                  new FormInvoiceLifecycleCoordinator.ReservedHandle(
                      "tenant-1",
                      user.getId(),
                      "op:bind-user-name",
                      "invoice_bundle",
                      false,
                      List.of("alloc-1")))));
      ArgumentCaptor<BindSourceRecordCommand> captor =
          ArgumentCaptor.forClass(BindSourceRecordCommand.class);
      verify(port).bindSourceRecord(captor.capture());
      assertEquals("超级管理员", captor.getValue().claimantDisplayName());
    } finally {
      SecurityContextHolder.clearContext();
    }
  }

  private static FormComponentDefinition invoiceComponent(final Map<String, FormValue> props) {
    return new FormComponentDefinition(
        "cmp-inv-1",
        InvoiceComponentContributor.INVOICE_TYPE,
        "1",
        "invoice_bundle",
        24,
        "关联发票",
        null,
        null,
        null,
        false,
        props,
        List.of());
  }

  private static PublishedApplicationForm publishedForm(final FormComponentDefinition component) {
    ApplicationFormDocument document =
        new ApplicationFormDocument(
            "1.0",
            List.of(
                new FormFieldDefinition(
                    "invoice_bundle",
                    "invoice_bundle",
                    "关联发票",
                    "关联发票",
                    FormFieldType.JSON,
                    FormStorageMode.STORED,
                    false,
                    false,
                    null,
                    null,
                    null,
                    null,
                    List.of())),
            List.of(),
            List.of(
                new FormSceneDefinition(
                    "main",
                    "main",
                    "主表单",
                    FormSceneType.MAIN,
                    null,
                    new FormComponentDefinition(
                        "root",
                        "layout.form",
                        "1",
                        null,
                        24,
                        "主表单",
                        null,
                        null,
                        null,
                        false,
                        Map.of(),
                        List.of(component)))),
            List.of());
    return new PublishedApplicationForm(
        "tenant-1",
        "app-fin",
        "page-exp",
        "费用报销",
        "form-exp",
        "费用报销单",
        1,
        "app.fin.exp",
        "model-exp",
        1,
        "checksum-1",
        document,
        1,
        1L,
        List.of());
  }
}
