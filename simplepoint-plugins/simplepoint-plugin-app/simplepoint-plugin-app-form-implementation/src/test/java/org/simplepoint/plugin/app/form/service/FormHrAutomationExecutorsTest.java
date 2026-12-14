package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.plugin.app.form.api.ApplicationFormApiVersion;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.AttendanceActionSpec;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.AttendanceOperation;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ContactsSyncOperation;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ContactsSyncSpec;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionChangeSpec;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionOperation;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionUserMode;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Step;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Trigger;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormSceneType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceAdjustmentCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceCancelAdjustmentCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceLockPeriodCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceMemberSyncCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.MemberSyncAction;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentType;
import org.simplepoint.plugin.contacts.api.ContactsSyncPort;
import org.simplepoint.plugin.contacts.api.ContactsSyncPort.ContactsMemberSyncCommand;
import org.simplepoint.plugin.notification.api.service.MobileDeviceControlPort;
import org.simplepoint.plugin.oidc.api.service.AccountSessionControlPort;
import org.simplepoint.plugin.rbac.core.api.service.IdentityPermissionAutomationPort;

class FormHrAutomationExecutorsTest {

  private final ObjectMapper json = new ObjectMapper();

  @Test
  void attendanceAndContactsStepsRoundTripJsonAndDispatchNormalizedCommands() throws Exception {
    var attendancePort = mock(AttendanceAutomationPort.class);
    var contactsPort = mock(ContactsSyncPort.class);
    var attendanceExec =
        new FormAttendanceActionExecutor(null, null, null, null, null, attendancePort);
    var contactsExec = new FormContactsSyncExecutor(null, null, null, null, null, contactsPort);

    var form =
        sampleForm(
            "emp_user",
            "start_date",
            "end_date",
            "punch_time",
            "hours",
            "days",
            "leave_type",
            "remark",
            "cancel_leave_id",
            "year_month",
            "emp_no",
            "job_title",
            "work_phone",
            "work_email",
            "work_location");

    var upsertSpec =
        new AttendanceActionSpec(
            null,
            AttendanceOperation.UPSERT_ADJUSTMENT,
            PermissionUserMode.USER_FIELD,
            "emp_user",
            "MAKEUP_IN",
            "start_date",
            "end_date",
            "punch_time",
            "days",
            "hours",
            "leave_type",
            "remark",
            null,
            null,
            null,
            null,
            null);
    var cancelSpec =
        new AttendanceActionSpec(
            null,
            AttendanceOperation.CANCEL_ADJUSTMENT,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            "remark",
            "cancel_leave_id",
            null,
            null,
            null,
            null);
    var lockSpec =
        new AttendanceActionSpec(
            null,
            AttendanceOperation.LOCK_PERIOD,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            "year_month");
    var contactsSpec =
        new ContactsSyncSpec(
            null,
            ContactsSyncOperation.UPSERT_PROFILE,
            PermissionUserMode.USER_FIELD,
            "emp_user",
            "emp_no",
            "job_title",
            "work_phone",
            "work_email",
            "work_location");

    var plan =
        new FormExecutionPlan(
            List.of(
                new Step(
                    "s_att_upsert",
                    "写入补卡调整",
                    new Trigger(TriggerKind.APPROVED, null),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    upsertSpec,
                    null),
                new Step(
                    "s_att_cancel",
                    "撤销请假调整",
                    new Trigger(TriggerKind.STEP_SUCCEEDED, "s_att_upsert"),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    cancelSpec,
                    null),
                new Step(
                    "s_att_lock",
                    "锁定月度考勤",
                    new Trigger(TriggerKind.STEP_SUCCEEDED, "s_att_cancel"),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    lockSpec,
                    null),
                new Step(
                    "s_contacts",
                    "同步通讯录名片",
                    new Trigger(TriggerKind.STEP_SUCCEEDED, "s_att_lock"),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    contactsSpec)));

    String encoded = json.writeValueAsString(plan);
    var decoded = json.readValue(encoded, FormExecutionPlan.class);
    assertThat(decoded.steps()).hasSize(4);
    assertThat(decoded.steps().get(0).attendance().operation())
        .isEqualTo(AttendanceOperation.UPSERT_ADJUSTMENT);
    assertThat(decoded.steps().get(3).contacts().operation())
        .isEqualTo(ContactsSyncOperation.UPSERT_PROFILE);

    var record =
        new ApplicationFormRecordView(
            "rec-100",
            1L,
            FormRecordState.SUBMITTED,
            Map.ofEntries(
                Map.entry("emp_user", "user-42"),
                Map.entry("start_date", "2026-12-14T00:00:00+08:00"),
                Map.entry("end_date", "2026-12-14"),
                Map.entry("punch_time", "2026-12-14T09:05:00+08:00"),
                Map.entry("hours", "1.5"),
                Map.entry("days", "1"),
                Map.entry("leave_type", "ANNUAL"),
                Map.entry("remark", "忘记打卡"),
                Map.entry("cancel_leave_id", "leave-rec-9"),
                Map.entry("year_month", "2026-12-31"),
                Map.entry("emp_no", "EMP-042"),
                Map.entry("job_title", "高级研发工程师"),
                Map.entry("work_phone", "13800138042"),
                Map.entry("work_email", "dev42@simplepoint.local"),
                Map.entry("work_location", "北京总部 A座")));

    assertThat(
            attendanceExec.executeForRecordEvent(
                form, upsertSpec, record, "actor-1", "op-1", Map.of()))
        .isTrue();
    var adjCaptor = ArgumentCaptor.forClass(AttendanceAdjustmentCommand.class);
    verify(attendancePort).upsertAdjustment(adjCaptor.capture());
    assertThat(adjCaptor.getValue().userId()).isEqualTo("user-42");
    assertThat(adjCaptor.getValue().startDate()).isEqualTo("2026-12-14");
    assertThat(adjCaptor.getValue().effectiveTime()).isEqualTo("09:05");
    assertThat(adjCaptor.getValue().adjustmentType()).isEqualTo(AdjustmentType.MAKEUP_IN);
    assertThat(adjCaptor.getValue().durationHours()).isEqualByComparingTo(new BigDecimal("1.5"));

    assertThat(
            attendanceExec.executeForRecordEvent(
                form, cancelSpec, record, "actor-1", "op-2", Map.of()))
        .isTrue();
    var cancelCaptor = ArgumentCaptor.forClass(AttendanceCancelAdjustmentCommand.class);
    verify(attendancePort).cancelAdjustment(cancelCaptor.capture());
    assertThat(cancelCaptor.getValue().sourceId()).isEqualTo("leave-rec-9");

    assertThat(
            attendanceExec.executeForRecordEvent(
                form, lockSpec, record, "actor-1", "op-3", Map.of()))
        .isTrue();
    var lockCaptor = ArgumentCaptor.forClass(AttendanceLockPeriodCommand.class);
    verify(attendancePort).lockPeriod(lockCaptor.capture());
    assertThat(lockCaptor.getValue().yearMonth()).isEqualTo("2026-12");

    assertThat(contactsExec.executeForRecordEvent(form, contactsSpec, record, "actor-1", Map.of()))
        .isTrue();
    var contactsCaptor = ArgumentCaptor.forClass(ContactsMemberSyncCommand.class);
    verify(contactsPort).upsertMemberProfile(contactsCaptor.capture());
    assertThat(contactsCaptor.getValue().employeeNo()).isEqualTo("EMP-042");
    assertThat(contactsCaptor.getValue().jobTitle()).isEqualTo("高级研发工程师");
  }

  @Test
  void offboardTenantMemberCascadesCleanupToAttendanceContactsPushAndSessions() {
    var permPort = mock(IdentityPermissionAutomationPort.class);
    var sessionPort = mock(AccountSessionControlPort.class);
    var pushPort = mock(MobileDeviceControlPort.class);
    var contactsPort = mock(ContactsSyncPort.class);
    var attendancePort = mock(AttendanceAutomationPort.class);

    when(permPort.execute(any())).thenReturn(null);

    var executor =
        new FormPermissionChangeExecutor(
            null,
            null,
            null,
            null,
            null,
            null,
            permPort,
            null,
            sessionPort,
            pushPort,
            contactsPort,
            attendancePort);

    var form = sampleForm("emp_user");
    var spec =
        new PermissionChangeSpec(
            null,
            PermissionOperation.OFFBOARD_TENANT_MEMBER,
            PermissionUserMode.USER_FIELD,
            "emp_user",
            null,
            false,
            null,
            null,
            null);
    var record =
        new ApplicationFormRecordView(
            "offboard-1",
            1L,
            FormRecordState.SUBMITTED,
            Map.of("emp_user", "user-off-99"));

    boolean applied =
        executor.executeForRecordEvent(form, spec, record, "hr-admin", "op-off-1", "s_off", Map.of());
    assertThat(applied).isTrue();

    var attCaptor = ArgumentCaptor.forClass(AttendanceMemberSyncCommand.class);
    verify(attendancePort).syncMember(attCaptor.capture());
    assertThat(attCaptor.getValue().userId()).isEqualTo("user-off-99");
    assertThat(attCaptor.getValue().action()).isEqualTo(MemberSyncAction.REMOVE_FROM_ALL);

    verify(contactsPort).clearMemberProfile("tenant-hr", "user-off-99");
    verify(pushPort).deactivateUserDevices("user-off-99");
    verify(sessionPort).revokeAllUserSessions("user-off-99");
  }

  @Test
  void automatedReferenceMappingResolverSkipsLiveOnlyRelations() {
    var dna = mock(org.simplepoint.plugin.dna.runtime.api.service.DnaOwnedRecordService.class);
    var authority = mock(FormReferenceMappingAuthority.class);
    var resolver = new FormAutomatedReferenceMappingResolver(dna, authority);

    var liveMapping =
        new org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMapping(
            "map_bank_name",
            "accountName",
            "payerBankName",
            org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMapping.Mode.LIVE,
            org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMapping.Conversion.IDENTITY,
            org.simplepoint.plugin.app.form.api.model.relation.FormReferenceMapping.NullPolicy.CLEAR);
    var liveOnlyRelation =
        new org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition(
            "1",
            "rel_pay_bank",
            org.simplepoint.plugin.app.form.api.model.relation.FormRelationCardinality.MANY_TO_ONE,
            new org.simplepoint.plugin.app.form.api.model.relation.FormRelationField(
                null, "bankAccountId"),
            new org.simplepoint.plugin.app.form.api.model.relation.FormRelationTarget(
                "11111111-1111-1111-1111-111111111111",
                "22222222-2222-2222-2222-222222222222",
                "33333333-3333-3333-3333-333333333333"),
            null,
            null,
            List.of(liveMapping));
    var baseForm = sampleForm("bankAccountId", "payerBankName");
    var docWithLive =
        new ApplicationFormDocument(
            baseForm.document().contractVersion(),
            baseForm.document().fields(),
            baseForm.document().indexes(),
            baseForm.document().scenes(),
            baseForm.document().rules(),
            baseForm.document().details(),
            baseForm.document().constraints(),
            baseForm.document().presentation(),
            List.of(liveOnlyRelation));
    var target =
        new PublishedApplicationForm(
            baseForm.tenantId(),
            baseForm.applicationId(),
            baseForm.pageId(),
            baseForm.pageName(),
            baseForm.formId(),
            baseForm.formName(),
            baseForm.formVersion(),
            baseForm.resourceCode(),
            baseForm.physicalModelId(),
            baseForm.physicalModelVersion(),
            baseForm.storageChecksum(),
            docWithLive);

    var input = Map.<String, Object>of("bankAccountId", "bank-1");
    var resolved = resolver.resolveForCreate(target, input);
    assertThat(resolved.referenceMappings()).isNull();
    assertThat(resolved.values()).containsEntry("bankAccountId", "bank-1");
    org.mockito.Mockito.verifyNoInteractions(dna, authority);
  }

  private static PublishedApplicationForm sampleForm(final String... fieldIds) {
    var fields =
        java.util.Arrays.stream(fieldIds)
            .map(
                id ->
                    new FormFieldDefinition(
                        id,
                        id,
                        id,
                        id,
                        FormFieldType.STRING,
                        FormStorageMode.STORED,
                        false,
                        true,
                        128,
                        null,
                        null,
                        null,
                        List.of(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null))
            .toList();
    var root =
        new FormComponentDefinition(
            "root",
            "layout.form",
            ApplicationFormApiVersion.RENDERER_V1,
            null,
            24,
            null,
            null,
            null,
            null,
            false,
            Map.of(),
            List.of(),
            null);
    var document =
        new ApplicationFormDocument(
            ApplicationFormApiVersion.DOCUMENT_V1,
            fields,
            List.of(),
            List.of(
                new FormSceneDefinition(
                    "main", "main", "主表单", FormSceneType.MAIN, null, root)),
            List.of(),
            List.of(),
            List.of());
    return new PublishedApplicationForm(
        "tenant-hr",
        "app-hr",
        "page-hr",
        "HR测试单",
        "form-hr",
        "HR测试表单",
        1,
        "app.page.hr",
        "model-hr",
        1,
        "chk-hr",
        document);
  }
}
