package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.numbering.SerialNumberRule;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeCapabilities;
import org.simplepoint.plugin.app.form.api.model.FormCalculation;
import org.simplepoint.plugin.app.form.api.model.FormCondition;
import org.simplepoint.plugin.app.form.api.model.FormConditionOperator;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormFieldWritePolicy;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;

class FormApprovalMappingTest {
  private final FormFieldDefinition subject =
      field("subject", FormFieldWritePolicy.CREATE_ONLY, null, null);
  private final FormFieldDefinition sourceId = field("source", null, null, null);
  private final FormFieldDefinition serial =
      field(
          "serial",
          null,
          null,
          new SerialNumberRule(1, SerialNumberRule.Mode.UUID, null, null, null, null));
  private final FormFieldDefinition calculated =
      field("display", null, new FormCalculation("1", "[subject]"), null);
  private final PublishedApplicationForm source =
      form("request", List.of(subject, calculated, serial));
  private final PublishedApplicationForm target = form("handover", List.of(subject, sourceId));
  private final FormExecutionRuleStore.Scope scope =
      new FormExecutionRuleStore.Scope(source, new FormExecutionRule.Binding(1, "approval", 1));

  @Test
  void mapsOnlyAuthorizedHeaderValuesAndSourceIdentityWithoutAnyDetailModel() {
    var receipt =
        new FormExecutionRule.Receipt(
            target.pageId(),
            target.formId(),
            1,
            "source",
            Map.of("display", "subject"),
            null,
            null,
            null,
            Map.of());
    var rule = compile(receipt);
    assertThat(rule.detail()).isNull();
    var record =
        new ApplicationFormRecordView(
            "approved",
            1,
            FormRecordState.SUBMITTED,
            Map.of("subject", "internal", "display", "handover", "serial", "A-001"));
    assertThat(FormApprovalMapping.create(rule, source, target, record, Map.of()))
        .containsExactlyInAnyOrderEntriesOf(Map.of("subject", "handover", "source", "approved"));
    assertThatThrownBy(
            () ->
                FormApprovalMapping.create(
                    rule,
                    source,
                    target,
                    record,
                    Map.of(RecordPermissionModel.key("model") + "#display", "MASKED")))
        .isInstanceOf(ApplicationFormException.class);
  }

  @Test
  void partialDetailRulesCannotSilentlyProduceHeaderOnlyDocument() {
    for (var partial :
        List.of(
            new FormExecutionRule.Receipt(
                "page", "form", 1, "source", Map.of(), "lines", null, null, Map.of()),
            new FormExecutionRule.Receipt(
                "page", "form", 1, "source", Map.of(), null, null, null, Map.of("x", "y")),
            new FormExecutionRule.Receipt(
                "page", "form", 1, "source", Map.of(), "lines", "items", "row", Map.of()))) {
      assertThatThrownBy(() -> compile(partial)).isInstanceOf(ApplicationFormException.class);
    }
  }

  @Test
  void catalogAndServerValidationApplyTheSameCreateAndSubmittedWritePolicies() {
    var metadata =
        FormExecutionFields.project(
            source,
            Map.of(),
            new ApplicationFormRuntimeCapabilities(true, true, false, true),
            false);
    assertThat(metadata.fields())
        .filteredOn(FormExecutionRule.Field::writable)
        .extracting(FormExecutionRule.Field::id)
        .containsExactly("subject");
    assertThat(metadata.fields())
        .extracting(FormExecutionRule.Field::id)
        .containsExactly("subject", "display", "serial");
    for (var field : List.of(calculated, serial)) {
      assertThatThrownBy(
              () ->
                  FormExecutionRuleService.requireWritable(
                      source.document().fields(), "model", field.fieldId(), Map.of()))
          .isInstanceOf(ApplicationFormException.class);
    }
    for (var field : source.document().fields()) {
      assertThat(FormWritebackMapping.writable(field, "EDITABLE")).isFalse();
    }
    assertThat(FormWritebackMapping.writable(sourceId, "EDITABLE")).isTrue();
  }

  @Test
  void inboundScopeRequiresAnObservedFieldEvenWhenTheConditionTestsForAnEmptyValue() {
    var filter = new FormCondition(FormConditionOperator.IS_EMPTY, "serial", List.of(), List.of());
    assertThatThrownBy(
            () -> FormExternalInvocationInput.requireScope(filter, source, Map.of(), Map.of()))
        .isInstanceOf(ApplicationFormException.class);
    var projectedNull = java.util.Collections.<String, Object>singletonMap("serial", null);
    FormExternalInvocationInput.requireScope(filter, source, projectedNull, Map.of());
    assertThatThrownBy(
            () ->
                FormExternalInvocationInput.requireScope(
                    filter,
                    source,
                    projectedNull,
                    Map.of(RecordPermissionModel.key("model") + "#serial", "HIDDEN")))
        .isInstanceOf(ApplicationFormException.class);
  }

  private FormExecutionRules.ReceiptPlan compile(FormExecutionRule.Receipt receipt) {
    return FormExecutionRules.compile(
            scope,
            new FormExecutionRule.Spec(
                FormExecutionRule.Action.CREATE_RECEIPT, null, receipt, null),
            1)
        .receipt();
  }

  private static FormFieldDefinition field(
      String id,
      FormFieldWritePolicy writePolicy,
      FormCalculation calculation,
      SerialNumberRule serial) {
    return new FormFieldDefinition(
        id,
        id,
        id,
        id,
        FormFieldType.STRING,
        calculation == null ? FormStorageMode.STORED : FormStorageMode.COMPUTED,
        false,
        false,
        120,
        null,
        null,
        null,
        List.of(),
        writePolicy,
        null,
        null,
        calculation,
        null,
        serial);
  }

  private static PublishedApplicationForm form(String id, List<FormFieldDefinition> fields) {
    return new PublishedApplicationForm(
        "tenant",
        "app",
        id,
        id,
        id,
        id,
        1,
        "app." + id,
        "model",
        1,
        "f".repeat(64),
        new ApplicationFormDocument("1", fields, List.of(), List.of(), List.of()),
        1,
        1,
        List.of());
  }
}
