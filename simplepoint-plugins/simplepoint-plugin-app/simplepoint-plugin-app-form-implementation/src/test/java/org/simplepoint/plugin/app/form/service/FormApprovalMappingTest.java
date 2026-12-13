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
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationCardinality;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationField;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationTarget;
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

  @Test
  void mapsMatchingReferencesConstantsAndOptionalSourceIdentityWithSubmittedState() {
    var projectRef = referenceField("projectId");
    var supplierRef = referenceField("supplierId");
    var status = field("status", null, null, null);
    var refSource =
        formWithRelations(
            "admission",
            List.of(subject, projectRef, supplierRef),
            List.of(
                relation("rel_proj", "projectId", "projects"),
                relation("rel_sup", "supplierId", "suppliers")));
    var refTarget =
        formWithRelations(
            "contract",
            List.of(subject, projectRef, supplierRef, status),
            List.of(
                relation("rel_proj_t", "projectId", "projects"),
                relation("rel_sup_t", "supplierId", "suppliers")));
    var refScope =
        new FormExecutionRuleStore.Scope(
            refSource, new FormExecutionRule.Binding(1, "approval", 1));
    var receipt =
        new FormExecutionRule.Receipt(
            refTarget.pageId(),
            refTarget.formId(),
            1,
            null,
            Map.of("subject", "subject", "projectId", "projectId", "supplierId", "supplierId"),
            null,
            null,
            null,
            Map.of(),
            FormRecordState.SUBMITTED,
            Map.of("status", new FormValue(FormValueKind.STRING, "ACTIVE")));
    var compiled =
        FormExecutionRules.compile(
                refScope,
                new FormExecutionRule.Spec(
                    FormExecutionRule.Action.CREATE_RECEIPT, null, receipt, null),
                1)
            .receipt();
    assertThat(compiled.effectiveTargetState()).isEqualTo(FormRecordState.SUBMITTED);
    var record =
        new ApplicationFormRecordView(
            "rec-1",
            1,
            FormRecordState.SUBMITTED,
            Map.of(
                "subject", "Contract A",
                "projectId", "11111111-1111-1111-1111-111111111111",
                "supplierId", "22222222-2222-2222-2222-222222222222"));
    assertThat(FormApprovalMapping.create(compiled, refSource, refTarget, record, Map.of()))
        .containsExactlyInAnyOrderEntriesOf(
            Map.of(
                "subject", "Contract A",
                "projectId", "11111111-1111-1111-1111-111111111111",
                "supplierId", "22222222-2222-2222-2222-222222222222",
                "status", "ACTIVE"));

    // Reject cross-target reference mapping (projectId -> supplierId).
    var mismatched =
        new FormExecutionRule.Receipt(
            refTarget.pageId(),
            refTarget.formId(),
            1,
            null,
            Map.of("projectId", "supplierId"),
            null,
            null,
            null,
            Map.of(),
            FormRecordState.SUBMITTED,
            Map.of());
    var mismatchedPlan =
        FormExecutionRules.compile(
                refScope,
                new FormExecutionRule.Spec(
                    FormExecutionRule.Action.CREATE_RECEIPT, null, mismatched, null),
                1)
            .receipt();
    assertThatThrownBy(
            () -> FormApprovalMapping.create(mismatchedPlan, refSource, refTarget, record, Map.of()))
        .isInstanceOf(ApplicationFormException.class);
  }

  private static FormFieldDefinition referenceField(String id) {
    return new FormFieldDefinition(
        id,
        id,
        id,
        id,
        FormFieldType.UUID,
        FormStorageMode.REFERENCE,
        false,
        false,
        null,
        null,
        null,
        null,
        List.of(),
        null,
        null,
        null,
        null,
        null,
        null);
  }

  private static FormRelationDefinition relation(
      String relationId, String fieldId, String targetFormId) {
    return new FormRelationDefinition(
        "1",
        relationId,
        FormRelationCardinality.MANY_TO_ONE,
        new FormRelationField(null, fieldId),
        new FormRelationTarget("app", targetFormId, "res-" + targetFormId),
        null,
        null,
        List.of(),
        null,
        null,
        null);
  }

  private static PublishedApplicationForm formWithRelations(
      String id,
      List<FormFieldDefinition> fields,
      List<FormRelationDefinition> relations) {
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
        new ApplicationFormDocument(
            "1", fields, List.of(), List.of(), List.of(), List.of(), List.of(), null, relations),
        1,
        1,
        List.of());
  }

  @Test
  void crossApplicationReceiptPreservesExplicitTargetApplicationAndDefaultsLegacyToSource() {
    var crossAppReceipt =
        new FormExecutionRule.Receipt(
            target.pageId(),
            target.formId(),
            1,
            "source",
            Map.of("display", "subject"),
            null,
            null,
            null,
            Map.of(),
            FormRecordState.DRAFT,
            Map.of(),
            "scm-app");
    var compiledCross = compile(crossAppReceipt);
    assertThat(compiledCross.applicationId()).isEqualTo("app");
    assertThat(compiledCross.targetApplicationId()).isEqualTo("scm-app");

    var sameAppReceipt =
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
    var compiledSame = compile(sameAppReceipt);
    assertThat(compiledSame.targetApplicationId()).isEqualTo("app");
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
