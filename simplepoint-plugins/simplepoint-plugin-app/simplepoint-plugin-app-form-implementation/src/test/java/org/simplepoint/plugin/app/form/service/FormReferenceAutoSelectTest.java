package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormConditionOperator;
import org.simplepoint.plugin.app.form.api.model.FormFieldAccess;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormSceneType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceContextFilter;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMapping;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMappingConfirmation;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMappingIntent;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMappingObservation;
import org.simplepoint.plugin.app.form.api.model.relation.FormReferenceView;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationCardinality;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationField;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationTarget;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPageView;
import org.simplepoint.plugin.dna.runtime.api.record.RecordReferenceMappingObservation;
import org.simplepoint.plugin.dna.runtime.api.record.RecordReferenceMappingView;
import org.simplepoint.plugin.dna.runtime.api.record.RecordView;
import org.simplepoint.plugin.dna.runtime.api.service.DnaFormRuntimeService;
import org.simplepoint.plugin.dna.runtime.api.service.DnaOwnedRecordService;

class FormReferenceAutoSelectTest {

  private static final String EMP_ID = "11111111-1111-4111-8111-111111111111";
  private static final String OTHER_EMP_ID = "22222222-2222-4222-8222-222222222222";

  @Test
  void readOnlyAutoSelectSingleReferenceResolvesCurrentEmployeeAndRejectsSpoofing() {
    final var sourceDoc = leaveDocument(true);
    final var targetDoc = employeeArchiveDocument();
    final var sourceForm = published("leave", sourceDoc);
    final var targetForm = published("employees", targetDoc);

    // Publication allows required read-only autoSelectSingle reference.
    var validator = new FormDocumentValidator(new DefaultFormComponentRegistry());
    validator.validatePublication(sourceDoc);

    // DNA write rule allows create while locking all update states.
    var writeRules = FormCalculationWriteProjection.compile(sourceDoc);
    assertThat(writeRules).hasSize(1);
    assertThat(writeRules.getFirst().field().fieldId()).isEqualTo("employee");
    assertThat(writeRules.getFirst().create()).isTrue();
    assertThat(writeRules.getFirst().updateStates()).isEmpty();

    var relations = mock(FormRelationTargetResolver.class);
    var contexts = mock(DnaInvocationContextFactory.class);
    var dna = mock(DnaFormRuntimeService.class);
    var readAuthority = mock(FormRecordReadAuthority.class);
    var ctx = mock(DnaInvocationContext.class);
    when(ctx.actorId()).thenReturn("user-42");
    when(ctx.organizationId()).thenReturn("dept-9");
    when(ctx.fieldPermissions()).thenReturn(Map.of());
    when(relations.resolve(sourceForm, "rel_employee"))
        .thenReturn(
            new FormRelationTargetResolver.ResolvedRelation(
                sourceDoc.relations().getFirst(), targetForm));
    when(contexts.forForm(sourceForm)).thenReturn(ctx);
    when(contexts.forRelatedRead(sourceForm, targetForm)).thenReturn(ctx);
    when(readAuthority.current(any(), any(), any(), any(long.class))).thenReturn(ctx);
    when(dna.pageConditionedRecords(any(), any()))
        .thenReturn(
            new RecordPageView(
                0,
                2,
                1L,
                List.of(new RecordView(EMP_ID, 1L, Map.of("emp_name", "张三")))));

    var autoSelect = new FormReferenceAutoSelect(relations, contexts, dna, readAuthority);
    var compiler = new FormRecordPayloadCompiler();

    // Omitted read-only reference is resolved authoritatively to current user's unique employee record.
    var resolved =
        autoSelect.resolveForCreate(
            sourceForm, Map.of(), new FormDynamicDefaults.FillResult(Map.of(), Set.of()), ctx, false);
    assertThat(resolved.values()).containsEntry("employee", EMP_ID);
    assertThat(resolved.serverFilled()).containsExactly("employee");
    var compiled =
        compiler.compile(
            sourceDoc,
            Map.of(),
            resolved.values(),
            null,
            FormRecordState.SUBMITTED,
            FormRecordValueProviders.forRow(sourceDoc, null, null, null, resolved.serverFilled()));
    assertThat(compiled).containsEntry("employee_id", EMP_ID);

    // Direct API spoofing with another employee ID is rejected.
    var spoofedRaw = Map.<String, Object>of("employee", OTHER_EMP_ID);
    var spoofed =
        autoSelect.resolveForCreate(
            sourceForm,
            spoofedRaw,
            new FormDynamicDefaults.FillResult(spoofedRaw, Set.of()),
            ctx,
            false);
    assertThat(spoofed.serverFilled()).isEmpty();
    assertThatThrownBy(
            () ->
                compiler.compile(
                    sourceDoc,
                    Map.of(),
                    spoofed.values(),
                    null,
                    FormRecordState.SUBMITTED,
                    FormRecordValueProviders.forRow(sourceDoc, null, null, null, spoofed.serverFilled())))
        .isInstanceOf(ApplicationFormException.class)
        .hasMessageContaining("Field is not writable");

    // When multiple candidates exist (total > 1), server does NOT auto-select ambiguously.
    when(dna.pageConditionedRecords(any(), any()))
        .thenReturn(
            new RecordPageView(
                0,
                2,
                2L,
                List.of(
                    new RecordView(EMP_ID, 1L, Map.of("emp_name", "张三")),
                    new RecordView(OTHER_EMP_ID, 1L, Map.of("emp_name", "李四")))));
    var ambiguous =
        autoSelect.resolveForCreate(
            sourceForm, Map.of(), new FormDynamicDefaults.FillResult(Map.of(), Set.of()), ctx, false);
    assertThat(ambiguous.values()).doesNotContainKey("employee");
    assertThat(ambiguous.serverFilled()).isEmpty();
  }

  @Test
  void supplementForAutoFilledObservesMissingMappingsWhilePreservingClientConfirmations() {
    var employeeField =
        new FormFieldDefinition(
            "employee",
            "employee_id",
            "请假员工",
            "请假员工",
            FormFieldType.UUID,
            FormStorageMode.REFERENCE,
            true,
            false,
            null,
            null,
            null,
            null,
            List.of(),
            null,
            null,
            new FormFieldAccess(
                true, FormFieldAccess.CreateMode.WRITE, FormFieldAccess.EditMode.READ));
    var deptField =
        new FormFieldDefinition(
            "dept",
            "dept_id",
            "部门",
            "部门",
            FormFieldType.STRING,
            FormStorageMode.STORED,
            false,
            false,
            64,
            null,
            null,
            null,
            List.of());
    var rel =
        new FormRelationDefinition(
            "1",
            "rel_employee",
            FormRelationCardinality.MANY_TO_ONE,
            new FormRelationField(null, "employee"),
            new FormRelationTarget("app-hr", "form-emp", "res-emp"),
            null,
            new FormReferenceView(
                "emp_name",
                List.of("emp_name"),
                List.of("emp_name"),
                null,
                false,
                List.of(
                    new FormReferenceContextFilter(
                        "user_id",
                        FormConditionOperator.EQUALS,
                        FormReferenceContextFilter.Source.CURRENT_USER,
                        null)),
                Boolean.TRUE),
            List.of(
                new FormReferenceMapping(
                    "snap_dept",
                    "dept_id",
                    "dept",
                    FormReferenceMapping.Mode.SERVER_SNAPSHOT,
                    FormReferenceMapping.Conversion.IDENTITY,
                    FormReferenceMapping.NullPolicy.CLEAR)));
    var doc =
        new ApplicationFormDocument(
            "1",
            List.of(employeeField, deptField),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            null,
            null,
            List.of(rel));
    var form = published("leave", doc);

    var dnaOwned = mock(DnaOwnedRecordService.class);
    var mappingAuthority = mock(FormReferenceMappingAuthority.class);
    var authCtx = mock(DnaInvocationContext.class);
    when(mappingAuthority.observe(any(), any(), any(), any())).thenReturn(authCtx);
    when(dnaOwned.observeMapping(any(), any()))
        .thenReturn(
            new RecordReferenceMappingView(
                new RecordReferenceMappingObservation("b".repeat(64), EMP_ID, 3L),
                Map.of(),
                Map.of()));
    var resolver = new FormAutomatedReferenceMappingResolver(dnaOwned, mappingAuthority);

    var existingConfirmation =
        new FormReferenceMappingConfirmation(
            "rel_other",
            null,
            null,
            null,
            new FormReferenceMappingObservation("c".repeat(64), OTHER_EMP_ID, 1L),
            List.of());
    var existingIntent = new FormReferenceMappingIntent("1", List.of(existingConfirmation));

    var supplemented =
        resolver.supplementForAutoFilled(
            form,
            Map.of("employee", EMP_ID, "dept", "stale-client-value"),
            Set.of("employee"),
            existingIntent);
    assertThat(supplemented.values()).containsEntry("employee", EMP_ID);
    assertThat(supplemented.values()).doesNotContainKey("dept");
    assertThat(supplemented.referenceMappings().confirmations()).hasSize(2);
    assertThat(supplemented.referenceMappings().confirmations())
        .extracting(FormReferenceMappingConfirmation::relationId)
        .containsExactlyInAnyOrder("rel_other", "rel_employee");
    var autoConfirmed =
        supplemented.referenceMappings().confirmations().stream()
            .filter(c -> "rel_employee".equals(c.relationId()))
            .findFirst()
            .orElseThrow();
    assertThat(autoConfirmed.observation().targetRecordId()).isEqualTo(EMP_ID);
  }

  private static ApplicationFormDocument leaveDocument(final boolean readOnlyAccess) {
    var employeeField =
        new FormFieldDefinition(
            "employee",
            "employee_id",
            "请假员工",
            "请假员工",
            FormFieldType.UUID,
            FormStorageMode.REFERENCE,
            true,
            false,
            null,
            null,
            null,
            null,
            List.of(),
            null,
            null,
            readOnlyAccess
                ? new FormFieldAccess(
                    true, FormFieldAccess.CreateMode.WRITE, FormFieldAccess.EditMode.READ)
                : null);
    var relation =
        new FormRelationDefinition(
            "1",
            "rel_employee",
            FormRelationCardinality.MANY_TO_ONE,
            new FormRelationField(null, "employee"),
            new FormRelationTarget("app-hr", "form-emp", "res-emp"),
            null,
            new FormReferenceView(
                "emp_name",
                List.of("emp_name"),
                List.of("emp_name"),
                null,
                false,
                List.of(
                    new FormReferenceContextFilter(
                        "user_id",
                        FormConditionOperator.EQUALS,
                        FormReferenceContextFilter.Source.CURRENT_USER,
                        null)),
                Boolean.TRUE),
            List.of());
    var input =
        new FormComponentDefinition(
            "cmp_employee",
            "field.reference",
            "1",
            "employee",
            12,
            "请假员工",
            null,
            null,
            null,
            readOnlyAccess,
            Map.of(),
            List.of());
    var root =
        new FormComponentDefinition(
            "root",
            "layout.form",
            "1",
            null,
            24,
            null,
            null,
            null,
            null,
            false,
            Map.of(),
            List.of(input));
    return new ApplicationFormDocument(
        "1",
        List.of(employeeField),
        List.of(),
        List.of(new FormSceneDefinition("main", "main", "Main", FormSceneType.MAIN, null, root)),
        List.of(),
        List.of(),
        List.of(),
        null,
        List.of(relation));
  }

  private static ApplicationFormDocument employeeArchiveDocument() {
    var userIdField =
        new FormFieldDefinition(
            "user_id",
            "user_id",
            "关联账号",
            "关联账号",
            FormFieldType.STRING,
            FormStorageMode.STORED,
            false,
            false,
            64,
            null,
            null,
            null,
            List.of());
    var nameField =
        new FormFieldDefinition(
            "emp_name",
            "emp_name",
            "员工姓名",
            "员工姓名",
            FormFieldType.STRING,
            FormStorageMode.STORED,
            true,
            false,
            120,
            null,
            null,
            null,
            List.of());
    return new ApplicationFormDocument(
        "1", List.of(userIdField, nameField), List.of(), List.of(), List.of());
  }

  private static PublishedApplicationForm published(final String name, final ApplicationFormDocument doc) {
    return new PublishedApplicationForm(
        "tenant-1",
        "app-" + name,
        "page-" + name,
        name,
        "form-" + name,
        name,
        1,
        "app:" + name,
        "model-" + name,
        1,
        "a".repeat(64),
        doc,
        1,
        1L,
        List.of(),
        null,
        List.of());
  }
}
