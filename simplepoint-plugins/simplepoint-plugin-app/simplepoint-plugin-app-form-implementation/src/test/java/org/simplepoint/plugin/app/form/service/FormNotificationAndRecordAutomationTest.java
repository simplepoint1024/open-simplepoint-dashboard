package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Assignment;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ConflictPolicy;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.NotificationRecipientMode;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.NotificationSpec;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Source;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Step;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Target;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Trigger;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Value;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Writeback;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.notification.api.vo.NotificationDeliveryCommand;
import org.springframework.beans.factory.ObjectProvider;

class FormNotificationAndRecordAutomationTest {
  private static final String CHECKSUM = "a".repeat(64);
  private static final Instant NOW = Instant.parse("2026-12-10T08:00:00Z");

  @Test
  void validatesNotificationTemplatesAgainstFieldAuthorizationAndRendersTokens() {
    var form = sampleForm();
    var spec =
        new NotificationSpec(
            null,
            NotificationRecipientMode.USER_FIELD,
            "ownerId",
            List.of(),
            "Order {{title}} updated",
            "Record {{recordId}} in {{formName}} triggered {{decision}}",
            "HIGH");
    assertThatCode(() -> FormNotificationExecutor.validate(form, spec, Map.of()))
        .doesNotThrowAnyException();

    // Masked or hidden fields cannot be interpolated into notifications.
    var titleKey = RecordPermissionModel.key("model") + "#" + RecordPermissionModel.field("title");
    var ownerKey =
        RecordPermissionModel.key("model") + "#" + RecordPermissionModel.field("ownerId");
    assertThatThrownBy(
            () -> FormNotificationExecutor.validate(form, spec, Map.of(titleKey, "MASKED")))
        .isInstanceOf(ApplicationFormException.class);
    assertThatThrownBy(
            () -> FormNotificationExecutor.validate(form, spec, Map.of(ownerKey, "HIDDEN")))
        .isInstanceOf(ApplicationFormException.class);

    var record =
        new ApplicationFormRecordView(
            "rec-1", 1L, FormRecordState.DRAFT, Map.of("title", "PO-100", "ownerId", "user-42"));
    var signal =
        new FormExecutionPlanJournal.Signal("occ", TriggerKind.RECORD_CREATED, NOW, null, null);
    var preview = FormNotificationExecutor.preview(form, spec, record, signal, "actor-1", Map.of());
    assertThat(preview)
        .containsEntry("title", "Order PO-100 updated")
        .containsEntry("content", "Record rec-1 in Orders triggered RECORD_CREATED")
        .containsEntry("priority", "HIGH")
        .containsEntry("recipients", List.of("user-42"));
  }

  @Test
  void rejectsMixingWorkflowAndRecordLifecycleTriggersInSameExecutionPlan() {
    var notify =
        new NotificationSpec(
            null,
            NotificationRecipientMode.SUBMITTER,
            null,
            List.of(),
            "Done",
            "Done {{recordId}}",
            "NORMAL");
    var recordStep =
        new Step("s1", "On create", new Trigger(TriggerKind.RECORD_CREATED, null), null, null, null, notify);
    var workflowStep =
        new Step("s2", "On approve", new Trigger(TriggerKind.APPROVED, null), null, null, null, notify);
    assertThatThrownBy(() -> new FormExecutionPlan(List.of(recordStep, workflowStep)))
        .isInstanceOf(IllegalArgumentException.class);

    var recordPlan = new FormExecutionPlan(List.of(recordStep));
    assertThat(recordPlan.recordLifecyclePlan()).isTrue();
    assertThatCode(
            () ->
                FormExecutionRuleService.validateRecordLifecycleBinding(
                    FormExecutionRule.Spec.plan(recordPlan)))
        .doesNotThrowAnyException();

    var workflowPlan = new FormExecutionPlan(List.of(workflowStep));
    assertThat(workflowPlan.recordLifecyclePlan()).isFalse();
    assertThatThrownBy(
            () ->
                FormExecutionRuleService.validateRecordLifecycleBinding(
                    FormExecutionRule.Spec.plan(workflowPlan)))
        .isInstanceOf(ApplicationFormException.class);
  }

  @Test
  void dispatchesRecordCreatedWritebackAndChainedInAppNotification() {
    var form = sampleForm();
    var selfWrite =
        new Step(
            "mark_status",
            "Mark status",
            new Trigger(TriggerKind.RECORD_CREATED, null),
            null,
            new Writeback(
                null,
                ConflictPolicy.PROTECT_FIELDS,
                List.of(
                    new Assignment(
                        new Target(null, "status"),
                        new Value(
                            Source.CONSTANT,
                            new FormValue(FormValueKind.STRING, "NEW"),
                            null,
                            null,
                            null)))),
            null,
            null);
    var notifyStep =
        new Step(
            "notify_owner",
            "Notify owner",
            new Trigger(TriggerKind.STEP_SUCCEEDED, "mark_status"),
            null,
            null,
            null,
            new NotificationSpec(
                null,
                NotificationRecipientMode.USER_FIELD,
                "ownerId",
                List.of(),
                "New record {{title}}",
                "Status is now {{status}}",
                "URGENT"));
    var plan = new FormExecutionPlan(List.of(selfWrite, notifyStep));

    var rules = mock(FormExecutionRuleStore.class);
    var forms = mock(PublishedApplicationFormResolver.class);
    var relations = mock(FormRelationTargetResolver.class);
    var contexts = mock(DnaInvocationContextFactory.class);
    var actors = mock(FormRequestContext.class);
    var delivery = mock(NotificationDeliveryService.class);
    var recordService = mock(ApplicationFormRecordServiceImpl.class);
    ObjectProvider<ApplicationFormRecordServiceImpl> provider =
        new ObjectProvider<>() {
          @Override
          public ApplicationFormRecordServiceImpl getObject() {
            return recordService;
          }

          @Override
          public ApplicationFormRecordServiceImpl getObject(Object... args) {
            return recordService;
          }

          @Override
          public ApplicationFormRecordServiceImpl getIfAvailable() {
            return recordService;
          }

          @Override
          public ApplicationFormRecordServiceImpl getIfUnique() {
            return recordService;
          }
        };

    when(rules.publishedRecordLifecycle(form)).thenReturn(FormExecutionRule.Spec.plan(plan));
    when(actors.requireActor())
        .thenReturn(new FormRequestContext.FormActor("tenant-1", "actor-1"));
    when(contexts.forForm(form))
        .thenReturn(
            new DnaInvocationContext(
                "tenant-1",
                "actor-1",
                null,
                form.resourceCode(),
                true,
                Set.of(),
                "ALL",
                Set.of(),
                true,
                List.of(),
                Map.of()));

    var created =
        new ApplicationFormRecordView(
            "rec-99",
            1L,
            FormRecordState.DRAFT,
            Map.of("title", "Laptop Request", "status", "INIT", "ownerId", "user-7"));
    var updated =
        new ApplicationFormRecordView(
            "rec-99",
            2L,
            FormRecordState.DRAFT,
            Map.of("title", "Laptop Request", "status", "NEW", "ownerId", "user-7"));
    when(recordService.get(form, "rec-99")).thenReturn(created);
    when(recordService.captureUpdate(eq(form), eq("rec-99"), any())).thenReturn(updated);

    var notificationExecutor =
        new FormNotificationExecutor(null, null, forms, contexts, null, delivery);
    var dispatcher =
        new FormRecordAutomationDispatcher(
            rules,
            forms,
            relations,
            contexts,
            actors,
            notificationExecutor,
            new FormSubmissionCodec(new ObjectMapper()),
            Clock.fixed(NOW, ZoneOffset.UTC),
            provider);

    dispatcher.dispatch(form, created, TriggerKind.RECORD_CREATED);

    var captor = ArgumentCaptor.forClass(NotificationDeliveryCommand.class);
    verify(delivery).deliver(captor.capture());
    assertThat(captor.getValue().tenantId()).isEqualTo("tenant-1");
    assertThat(captor.getValue().targetUserId()).isEqualTo("user-7");
    assertThat(captor.getValue().title()).isEqualTo("New record Laptop Request");
    assertThat(captor.getValue().content()).isEqualTo("Status is now NEW");
    assertThat(captor.getValue().priority()).isEqualTo(NotificationPriority.URGENT);
  }

  @Test
  void onTransitionOnlyAlertFiresOnceWhenCrossingThresholdAndSkipsRepeatedUpdates() {
    var form = inventoryForm();
    var delivery = mock(NotificationDeliveryService.class);
    var executor = new FormNotificationExecutor(null, null, null, null, null, delivery);
    var lowCond =
        new org.simplepoint.plugin.app.form.api.model.FormCondition(
            org.simplepoint.plugin.app.form.api.model.FormConditionOperator.LESS_THAN_OR_EQUAL,
            "onHandQty",
            List.of(),
            List.of(),
            "safetyStock");
    var spec =
        new NotificationSpec(
            lowCond,
            NotificationRecipientMode.USER_FIELD,
            "ownerId",
            List.of(),
            "低库存预警：{{sku}}",
            "当前库存 {{onHandQty}} 已低于安全阈值 {{safetyStock}}",
            "URGENT",
            true);

    var normalBefore =
        new ApplicationFormRecordView(
            "inv-1",
            1L,
            FormRecordState.SUBMITTED,
            Map.of("sku", "SKU-1", "onHandQty", 10, "safetyStock", 5, "status", "NORMAL", "ownerId", "user-1"));
    var lowAfter =
        new ApplicationFormRecordView(
            "inv-1",
            2L,
            FormRecordState.SUBMITTED,
            Map.of("sku", "SKU-1", "onHandQty", 4, "safetyStock", 5, "status", "LOW", "ownerId", "user-1"));
    var lowerAfter =
        new ApplicationFormRecordView(
            "inv-1",
            3L,
            FormRecordState.SUBMITTED,
            Map.of("sku", "SKU-1", "onHandQty", 3, "safetyStock", 5, "status", "LOW", "ownerId", "user-1"));

    // Crossing NORMAL (10) -> LOW (4 <= 5) MUST fire
    assertThat(
            executor.deliverForRecordEvent(
                form, spec, normalBefore, lowAfter, TriggerKind.RECORD_UPDATED, "user-1", "op-1", NOW, Map.of()))
        .isTrue();
    // Already LOW (4 <= 5) -> LOW (3 <= 5) MUST NOT fire again
    assertThat(
            executor.deliverForRecordEvent(
                form, spec, lowAfter, lowerAfter, TriggerKind.RECORD_UPDATED, "user-1", "op-2", NOW, Map.of()))
        .isFalse();
    verify(delivery, org.mockito.Mockito.times(1)).deliver(any());
  }

  @Test
  void postWriteTargetTransitionsDeriveFirstMatchingStatusFromRecalculatedValues() {
    var form = inventoryForm();
    var outCond =
        new org.simplepoint.plugin.app.form.api.model.FormCondition(
            org.simplepoint.plugin.app.form.api.model.FormConditionOperator.LESS_THAN_OR_EQUAL,
            "onHandQty",
            List.of(new FormValue(FormValueKind.INTEGER, "0")),
            List.of());
    var lowCond =
        new org.simplepoint.plugin.app.form.api.model.FormCondition(
            org.simplepoint.plugin.app.form.api.model.FormConditionOperator.LESS_THAN_OR_EQUAL,
            "onHandQty",
            List.of(),
            List.of(),
            "safetyStock");
    var spec =
        new Writeback(
            null,
            ConflictPolicy.PROTECT_FIELDS,
            List.of(
                new Assignment(
                    new Target(null, "onHandQty"),
                    new Value(Source.CONSTANT, new FormValue(FormValueKind.INTEGER, "4"), null, null, null))),
            null,
            List.of(
                new FormExecutionPlan.TargetTransition(
                    outCond,
                    new Target(null, "status"),
                    new Value(Source.CONSTANT, new FormValue(FormValueKind.STRING, "OUT_OF_STOCK"), null, null, null)),
                new FormExecutionPlan.TargetTransition(
                    lowCond,
                    new Target(null, "status"),
                    new Value(Source.CONSTANT, new FormValue(FormValueKind.STRING, "LOW"), null, null, null)),
                new FormExecutionPlan.TargetTransition(
                    null,
                    new Target(null, "status"),
                    new Value(Source.CONSTANT, new FormValue(FormValueKind.STRING, "NORMAL"), null, null, null))));

    FormWritebackMapping.validate(form, spec, Map.of());
    var current =
        new ApplicationFormRecordView(
            "inv-1",
            1L,
            FormRecordState.SUBMITTED,
            Map.of("sku", "SKU-1", "onHandQty", 10, "safetyStock", 5, "status", "NORMAL", "ownerId", "user-1"));
    var base =
        new FormWritebackMapping.Mutation(
            Map.of("onHandQty", 4),
            List.of(new FormWritebackMapping.Change(new Target(null, "onHandQty"), null, 10, 4)));
    var signal = new FormExecutionPlanJournal.Signal("op", TriggerKind.APPROVED, NOW, "proc", null);

    var transitioned =
        FormWritebackMapping.applyTransitions(
            form,
            spec,
            current,
            base,
            Map.of("onHandQty", 4, "safetyStock", 5, "status", "NORMAL"),
            signal,
            Map.of());
    assertThat(transitioned.values()).containsEntry("onHandQty", 4).containsEntry("status", "LOW");
    assertThat(transitioned.changes()).hasSize(2);

    // When onHandQty drops to 0, first transition OUT_OF_STOCK wins over LOW!
    var zeroBase =
        new FormWritebackMapping.Mutation(
            Map.of("onHandQty", 0),
            List.of(new FormWritebackMapping.Change(new Target(null, "onHandQty"), null, 10, 0)));
    var zeroTransitioned =
        FormWritebackMapping.applyTransitions(
            form,
            spec,
            current,
            zeroBase,
            Map.of("onHandQty", 0, "safetyStock", 5, "status", "NORMAL"),
            signal,
            Map.of());
    assertThat(zeroTransitioned.values()).containsEntry("status", "OUT_OF_STOCK");
  }

  private static PublishedApplicationForm inventoryForm() {
    var fields =
        List.of(
            field("sku", FormFieldType.STRING),
            field("onHandQty", FormFieldType.INT32),
            field("safetyStock", FormFieldType.INT32),
            field("status", FormFieldType.STRING),
            field("ownerId", FormFieldType.STRING));
    var document =
        new ApplicationFormDocument("1", fields, List.of(), List.of(), List.of(), List.of());
    return new PublishedApplicationForm(
        "tenant-1",
        "app-scm",
        "page-inv",
        "Inventory",
        "form-inv",
        "Inventory",
        1,
        "app.inv",
        "model-inv",
        1,
        CHECKSUM,
        document,
        1,
        1,
        List.of());
  }

  private static PublishedApplicationForm sampleForm() {
    var fields =
        List.of(
            field("title", FormFieldType.STRING),
            field("status", FormFieldType.STRING),
            field("ownerId", FormFieldType.STRING));
    var document =
        new ApplicationFormDocument("1", fields, List.of(), List.of(), List.of(), List.of());
    return new PublishedApplicationForm(
        "tenant-1",
        "app-1",
        "page-1",
        "Orders Page",
        "form-1",
        "Orders",
        1,
        "app.orders",
        "model",
        1,
        CHECKSUM,
        document,
        1,
        1,
        List.of());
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
        120,
        null,
        null,
        null,
        List.of());
  }
}
