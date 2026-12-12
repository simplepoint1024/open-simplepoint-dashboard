package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.FormCondition;
import org.simplepoint.plugin.app.form.api.model.FormConditionOperator;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValidationConstraint;
import org.simplepoint.plugin.app.form.api.model.FormValidationConstraint.Kind;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationCardinality;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationField;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationTarget;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPageView;
import org.simplepoint.plugin.dna.runtime.api.record.RecordView;
import org.simplepoint.plugin.dna.runtime.api.service.DnaFormRuntimeService;

class FormCrossRecordConstraintValidatorTest {

  @Test
  void compareConstraintEnforcesNumericOrderAndProjectsToDna() {
    FormFieldDefinition total = decimalField("totalAmount", "total_amount");
    FormFieldDefinition offset = decimalField("offsetLoanAmount", "offset_loan_amount");
    FormValidationConstraint compare =
        new FormValidationConstraint(
            "offset_le_total",
            Kind.COMPARE,
            "offsetLoanAmount",
            "totalAmount",
            null,
            null,
            null,
            null,
            "冲抵借款金额不能超过报销总金额",
            "LE",
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null);
    ApplicationFormDocument doc =
        new ApplicationFormDocument(
            "1", List.of(total, offset), List.of(), List.of(), List.of(), List.of(), List.of(compare));

    FormAggregateValidation.validateDefinition(doc);
    FormAggregateValidation.validate(
        doc, Map.of("totalAmount", "1000.00", "offsetLoanAmount", "500.00"), Map.of());
    assertThatThrownBy(
            () ->
                FormAggregateValidation.validate(
                    doc, Map.of("totalAmount", "1000.00", "offsetLoanAmount", "1200.00"), Map.of()))
        .isInstanceOf(ApplicationFormException.class)
        .hasMessageContaining("冲抵借款金额不能超过报销总金额");

    var rules = FormCalculationValidationProjection.compile(doc);
    assertThat(rules)
        .anyMatch(r -> r.kind() == org.simplepoint.plugin.dna.runtime.api.record.RecordValidationRule.Kind.COMPARE
            && "LE".equals(r.operator()));
  }

  @Test
  void noOverlapRejectsConflictingSubmittedRecordAndIgnoresExcludedAndSelf() {
    final DnaFormRuntimeService dna = mock(DnaFormRuntimeService.class);
    final DnaInvocationContextFactory contexts = mock(DnaInvocationContextFactory.class);
    final FormRelationTargetResolver relations = mock(FormRelationTargetResolver.class);
    when(contexts.forTenantInvariantCheck("app.page.booking")).thenReturn(testContext("app.page.booking"));

    FormFieldDefinition roomId = stringField("roomId", "room_id");
    FormFieldDefinition date = dateField("meetingDate", "meeting_date");
    FormFieldDefinition start = timeField("startTime", "start_time");
    FormFieldDefinition end = timeField("endTime", "end_time");
    FormFieldDefinition status = stringField("approvalStatus", "approval_status");
    FormValidationConstraint noOverlap =
        new FormValidationConstraint(
            "room_no_overlap",
            Kind.NO_OVERLAP,
            null,
            null,
            null,
            null,
            null,
            null,
            "该会议室在此时间段已被预定",
            null,
            List.of("roomId", "meetingDate"),
            "startTime",
            "endTime",
            "approvalStatus",
            List.of("REJECTED", "WITHDRAWN"),
            null,
            null,
            null);
    ApplicationFormDocument doc =
        new ApplicationFormDocument(
            "1",
            List.of(roomId, date, start, end, status),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(noOverlap));
    PublishedApplicationForm form = publishedForm("booking-form", "app.page.booking", doc);
    FormCrossRecordConstraintValidator validator =
        new FormCrossRecordConstraintValidator(dna, contexts, relations);

    // Existing rejected booking does NOT conflict.
    when(dna.pageRecords(any(), any()))
        .thenReturn(
            new RecordPageView(
                0,
                50,
                1,
                List.of(
                    new RecordView(
                        "rec-rejected",
                        1L,
                        Map.of("start_time", "10:00:00", "approval_status", "REJECTED")))));
    validator.validate(
        form,
        null,
        Map.of(),
        Map.of(
            "roomId", "room-1",
            "meetingDate", "2026-12-20",
            "startTime", "10:30:00",
            "endTime", "11:30:00"),
        null,
        FormRecordState.SUBMITTED);

    // Existing approved booking DOES conflict unless it is self.
    when(dna.pageRecords(any(), any()))
        .thenReturn(
            new RecordPageView(
                0,
                50,
                1,
                List.of(
                    new RecordView(
                        "rec-approved",
                        1L,
                        Map.of("start_time", "10:00:00", "approval_status", "APPROVED")))));
    assertThatThrownBy(
            () ->
                validator.validate(
                    form,
                    null,
                    Map.of(),
                    Map.of(
                        "roomId", "room-1",
                        "meetingDate", "2026-12-20",
                        "startTime", "10:30:00",
                        "endTime", "11:30:00"),
                    null,
                    FormRecordState.SUBMITTED))
        .isInstanceOf(ApplicationFormException.class)
        .hasMessageContaining("该会议室在此时间段已被预定");

    // Self record on update does NOT conflict with itself.
    validator.validate(
        form,
        "rec-approved",
        Map.of(
            "roomId", "room-1",
            "meetingDate", "2026-12-20",
            "startTime", "10:00:00",
            "endTime", "11:00:00"),
        Map.of("startTime", "10:15:00"),
        FormRecordState.SUBMITTED,
        FormRecordState.SUBMITTED);
  }

  @Test
  void relationLimitEnforcesTargetBalanceAndSkipsStatusOnlyWriteback() {
    final DnaFormRuntimeService dna = mock(DnaFormRuntimeService.class);
    final DnaInvocationContextFactory contexts = mock(DnaInvocationContextFactory.class);
    final FormRelationTargetResolver relations = mock(FormRelationTargetResolver.class);
    when(contexts.forTenantInvariantCheck("app.page.emp")).thenReturn(testContext("app.page.emp"));

    FormFieldDefinition empRef =
        new FormFieldDefinition(
            "employeeId",
            "employee_id",
            "员工",
            "员工",
            FormFieldType.UUID,
            FormStorageMode.REFERENCE,
            true,
            false,
            null,
            null,
            null,
            null,
            List.of());
    FormFieldDefinition leaveType = stringField("leaveType", "leave_type");
    FormFieldDefinition leaveDays = decimalField("leaveDays", "leave_days");
    FormFieldDefinition approvalStatus = stringField("approvalStatus", "approval_status");
    FormRelationDefinition rel =
        new FormRelationDefinition(
            "1",
            "rel_leave_emp",
            FormRelationCardinality.MANY_TO_ONE,
            new FormRelationField(null, "employeeId"),
            new FormRelationTarget("app1", "emp-form", "res-emp"));
    FormValidationConstraint quota =
        new FormValidationConstraint(
            "annual_quota_limit",
            Kind.RELATION_LIMIT,
            "leaveDays",
            null,
            null,
            null,
            null,
            null,
            "申请年假天数超过当前剩余年假额度",
            "LE",
            null,
            null,
            null,
            null,
            null,
            "rel_leave_emp",
            "remainingAnnualLeave",
            new FormCondition(
                FormConditionOperator.EQUALS,
                "leaveType",
                List.of(new FormValue(FormValueKind.STRING, "ANNUAL")),
                List.of()));
    ApplicationFormDocument sourceDoc =
        new ApplicationFormDocument(
            "1",
            List.of(empRef, leaveType, leaveDays, approvalStatus),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(quota),
            null,
            List.of(rel));
    ApplicationFormDocument targetDoc =
        new ApplicationFormDocument(
            "1",
            List.of(decimalField("remainingAnnualLeave", "remaining_annual_leave")),
            List.of(),
            List.of(),
            List.of());
    PublishedApplicationForm sourceForm = publishedForm("leave-form", "app.page.leave", sourceDoc);
    PublishedApplicationForm targetForm = publishedForm("emp-form", "app.page.emp", targetDoc);
    when(relations.resolve(sourceForm, "rel_leave_emp"))
        .thenReturn(new FormRelationTargetResolver.ResolvedRelation(rel, targetForm));
    when(dna.getRecord(any(), any()))
        .thenReturn(
            new RecordView("emp-1", 1L, Map.of("remaining_annual_leave", "3.0")));

    FormCrossRecordConstraintValidator validator =
        new FormCrossRecordConstraintValidator(dna, contexts, relations);

    // Exceeds remaining annual leave (5.0 > 3.0) -> blocked!
    assertThatThrownBy(
            () ->
                validator.validate(
                    sourceForm,
                    null,
                    Map.of(),
                    Map.of("employeeId", "emp-1", "leaveType", "ANNUAL", "leaveDays", "5.0"),
                    null,
                    FormRecordState.SUBMITTED))
        .isInstanceOf(ApplicationFormException.class)
        .hasMessageContaining("申请年假天数超过当前剩余年假额度");

    // Non-annual leave (PERSONAL) skips annual quota check!
    validator.validate(
        sourceForm,
        null,
        Map.of(),
        Map.of("employeeId", "emp-1", "leaveType", "PERSONAL", "leaveDays", "5.0"),
        null,
        FormRecordState.SUBMITTED);

    // Status-only writeback update on already-submitted record skips re-checking depleted balance!
    DnaFormRuntimeService freshDna = mock(DnaFormRuntimeService.class);
    FormCrossRecordConstraintValidator freshValidator =
        new FormCrossRecordConstraintValidator(freshDna, contexts, relations);
    freshValidator.validate(
        sourceForm,
        "leave-1",
        Map.of("employeeId", "emp-1", "leaveType", "ANNUAL", "leaveDays", "3.0"),
        Map.of("approvalStatus", "APPROVED"),
        FormRecordState.SUBMITTED,
        FormRecordState.SUBMITTED);
    verify(freshDna, never()).getRecord(any(), any());
  }

  private static DnaInvocationContext testContext(final String resourceCode) {
    return new DnaInvocationContext(
        "tenant-1",
        "actor-1",
        "org-1",
        resourceCode,
        true,
        Set.of(),
        "ALL",
        Set.of(),
        true,
        List.of(),
        Map.of(),
        Map.of(),
        List.of());
  }

  private static PublishedApplicationForm publishedForm(
      final String formId, final String resourceCode, final ApplicationFormDocument doc) {
    return new PublishedApplicationForm(
        "tenant-1",
        "app1",
        "page-" + formId,
        "Page",
        formId,
        "Form",
        1,
        resourceCode,
        "model-" + formId,
        1,
        "a".repeat(64),
        doc,
        1,
        1L,
        List.of(),
        null,
        List.of());
  }

  private static FormFieldDefinition decimalField(final String id, final String code) {
    return new FormFieldDefinition(
        id,
        code,
        id,
        id,
        FormFieldType.DECIMAL,
        FormStorageMode.STORED,
        false,
        false,
        null,
        16,
        2,
        null,
        List.of());
  }

  private static FormFieldDefinition stringField(final String id, final String code) {
    return new FormFieldDefinition(
        id,
        code,
        id,
        id,
        FormFieldType.STRING,
        FormStorageMode.STORED,
        false,
        false,
        64,
        null,
        null,
        null,
        List.of());
  }

  private static FormFieldDefinition dateField(final String id, final String code) {
    return new FormFieldDefinition(
        id,
        code,
        id,
        id,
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

  private static FormFieldDefinition timeField(final String id, final String code) {
    return new FormFieldDefinition(
        id,
        code,
        id,
        id,
        FormFieldType.TIME,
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
