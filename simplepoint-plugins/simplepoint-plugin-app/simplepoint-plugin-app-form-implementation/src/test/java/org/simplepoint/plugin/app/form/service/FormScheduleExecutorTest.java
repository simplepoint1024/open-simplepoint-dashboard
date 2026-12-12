package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.app.form.api.ApplicationFormApiVersion;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionChangeSpec;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionOperation;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionRoleBinding;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionRoleSource;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionUserMode;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ScheduleAction;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ScheduleSource;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ScheduleSpec;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Step;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.Trigger;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormSceneType;
import org.simplepoint.plugin.app.form.api.model.FormScheduleCallbackCommand;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.component.ScheduleRuleComponentContributor;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.scheduler.api.model.HolidayPolicy;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobUpsertRequest;
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.ClaimAccessor;

/** Verifies field.schedule-rule validation, schedule step orchestration, and callback execution. */
class FormScheduleExecutorTest {

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void scheduleRuleComponentValidationEnforcesModesAndIntervalFloor() {
    var doc = sampleDocument();
    FormComponentValues.validate(
        doc,
        Map.of(
            "sched_rule",
            "{\"mode\":\"ONCE\",\"fireAt\":\"2026-12-20T09:00:00Z\",\"timeZone\":\"Asia/Shanghai\",\"holidayPolicy\":\"RUN\"}"));
    assertThatThrownBy(
            () ->
                FormComponentValues.validate(
                    doc,
                    Map.of(
                        "sched_rule",
                        "{\"mode\":\"INTERVAL\",\"intervalSeconds\":15,\"timeZone\":\"Asia/Shanghai\"}")))
        .isInstanceOf(ApplicationFormException.class);
    assertThatThrownBy(
            () ->
                FormComponentValues.validate(
                    doc,
                    Map.of(
                        "sched_rule",
                        "{\"mode\":\"CRON\",\"cronExpression\":\"0 9 * * *\",\"timeZone\":\"Mars/Olympus\"}")))
        .isInstanceOf(ApplicationFormException.class);
  }

  @Test
  void planAllowsCombiningApprovalScheduleAndScheduleTriggeredCallbackSteps() {
    var grant =
        new Step(
            "grant_temp",
            "授予临时角色",
            new Trigger(TriggerKind.APPROVED, null),
            null,
            null,
            null,
            null,
            new PermissionChangeSpec(
                null,
                PermissionOperation.GRANT_ROLES,
                PermissionUserMode.USER_FIELD,
                "target_user",
                null,
                false,
                null,
                new PermissionRoleBinding(
                    PermissionRoleSource.STATIC_ROLES, null, null, null, List.of("role-fin")),
                null));
    var scheduleExpire =
        new Step(
            "sched_expire",
            "注册到期回收任务",
            new Trigger(TriggerKind.STEP_SUCCEEDED, "grant_temp"),
            null,
            null,
            null,
            null,
            null,
            new ScheduleSpec(
                null,
                ScheduleAction.UPSERT,
                "expire_revoke",
                ScheduleSource.DATETIME_FIELD,
                "expire_at",
                null,
                null,
                null,
                "Asia/Shanghai",
                null,
                "RUN",
                "临时权限到期回收"));
    var callbackRevoke =
        new Step(
            "revoke_on_expire",
            "到期自动收回临时角色",
            new Trigger(TriggerKind.SCHEDULE_TRIGGERED, "expire_revoke"),
            null,
            null,
            null,
            null,
            new PermissionChangeSpec(
                null,
                PermissionOperation.REVOKE_ROLES,
                PermissionUserMode.USER_FIELD,
                "target_user",
                null,
                false,
                null,
                null,
                new PermissionRoleBinding(
                    PermissionRoleSource.STATIC_ROLES, null, null, null, List.of("role-fin"))));

    var plan = new FormExecutionPlan(List.of(grant, scheduleExpire, callbackRevoke));
    assertThat(plan.hasWorkflowRoot()).isTrue();
    assertThat(plan.hasRecordLifecycleRoot()).isFalse();
  }

  @Test
  void scheduleExecutorUpsertsManagedJobAndCallbackRunsScheduledChain() {
    var schedulerPort = mock(SchedulerControlPort.class);
    var clock = Clock.fixed(Instant.parse("2026-12-12T10:00:00Z"), ZoneOffset.UTC);
    @SuppressWarnings("unchecked")
    ObjectProvider<ApplicationFormRecordServiceImpl> recordProvider = mock(ObjectProvider.class);
    var executor =
        new FormScheduleExecutor(
            mock(FormApprovalExecutionJournal.class),
            mock(FormSubmissionHistory.class),
            mock(PublishedApplicationFormResolver.class),
            mock(DnaInvocationContextFactory.class),
            mock(AuthorizationContextService.class),
            clock,
            schedulerPort,
            recordProvider);

    final var form = sampleForm();
    final var record =
        new ApplicationFormRecordView(
            "rec-99",
            1L,
            FormRecordState.SUBMITTED,
            Map.of(
                "target_user",
                "emp-1",
                "expire_at",
                "2026-12-13T10:00:00Z",
                "sched_rule",
                "{\"mode\":\"ONCE\",\"fireAt\":\"2026-12-14T08:00:00Z\","
                    + "\"timeZone\":\"Asia/Shanghai\",\"holidayPolicy\":\"NEXT_WORKDAY\","
                    + "\"calendarCode\":\"CN_LEGAL\"}"));

    var spec =
        new ScheduleSpec(
            null,
            ScheduleAction.UPSERT,
            "expire_revoke",
            ScheduleSource.SCHEDULE_RULE_FIELD,
            null,
            "sched_rule",
            null,
            null,
            "Asia/Shanghai",
            null,
            "RUN",
            "到期回收-{target_user}");

    boolean applied =
        executor.executeForRecordEvent(form, spec, record, "sub-1", "admin-1", Map.of());
    assertThat(applied).isTrue();
    var captor = ArgumentCaptor.forClass(ScheduledJobUpsertRequest.class);
    verify(schedulerPort).upsertManagedJob(captor.capture());
    var upsert = captor.getValue();
    assertThat(upsert.tenantId()).isEqualTo("tenant-1");
    assertThat(upsert.sourceModule()).isEqualTo("app-form");
    assertThat(upsert.businessKey()).isEqualTo("page-temp:rec-99:expire_revoke");
    assertThat(upsert.sourceRecordId()).isEqualTo("rec-99");
    assertThat(upsert.name()).isEqualTo("到期回收-emp-1");
    assertThat(upsert.handlerType()).isEqualTo(ScheduledJobHandlerType.APP_FORM_CALLBACK);
    assertThat(upsert.schedule().mode()).isEqualTo(ScheduleMode.ONCE);
    assertThat(upsert.schedule().calendarCode()).isEqualTo("CN_LEGAL");
    assertThat(upsert.schedule().holidayPolicy()).isEqualTo(HolidayPolicy.NEXT_WORKDAY);
    assertThat(upsert.payload()).containsEntry("triggerKey", "expire_revoke");
    assertThat(upsert.payload()).containsEntry("submissionId", "sub-1");

    var authService = mock(AuthorizationContextService.class);
    var forms = mock(PublishedApplicationFormResolver.class);
    var contexts = mock(DnaInvocationContextFactory.class);
    var submissions = mock(FormSubmissionJournal.class);
    var ruleStore = mock(FormExecutionRuleStore.class);
    var notifications = mock(FormNotificationExecutor.class);
    var permExecutor = mock(FormPermissionChangeExecutor.class);
    var recordService = mock(ApplicationFormRecordServiceImpl.class);
    when(recordProvider.getIfAvailable()).thenReturn(recordService);

    var callbackPort =
        new AppFormScheduleCallbackPortImpl(
            authService,
            forms,
            contexts,
            submissions,
            ruleStore,
            notifications,
            permExecutor,
            executor,
            new FormSubmissionCodec(new com.fasterxml.jackson.databind.ObjectMapper()),
            clock,
            recordProvider);

    var cmd =
        new FormScheduleCallbackCommand(
            "exec-1",
            "job-1",
            "tenant-1",
            "app-hr",
            "page-temp",
            "form-temp",
            1,
            "rec-99",
            null,
            "expire_revoke",
            "RECORD_STEP",
            "admin-1",
            Instant.now(),
            Map.of());

    SecurityContextHolder.getContext()
        .setAuthentication(
            new TestingAuthenticationToken("random-client", null, "SCOPE_service-router.invoke"));
    assertThatThrownBy(() -> callbackPort.onScheduleTriggered(cmd))
        .isInstanceOf(AccessDeniedException.class);

    ClaimAccessor schedulerPrincipal =
        () ->
            Map.of(
                "grant_type", "client_credentials",
                "client_id", "simplepoint-module-scheduler");
    var trustedAuth =
        new TestingAuthenticationToken(
            schedulerPrincipal, null, "SCOPE_service-router.invoke");
    trustedAuth.setAuthenticated(true);
    SecurityContextHolder.getContext().setAuthentication(trustedAuth);
    var authCtx = new AuthorizationContext();
    authCtx.setUserId("admin-1");
    authCtx.setScopeType(AuthorizationScopeType.TENANT);
    authCtx.setAttributes(Map.of("X-Tenant-Id", "tenant-1"));
    authCtx.setResources(Set.of("page.temp"));
    when(authService.checkedCalculate(eq("tenant-1"), eq("admin-1"), any(), any()))
        .thenReturn(authCtx);
    when(forms.resolveVersion("app-hr", "page-temp", "form-temp", 1)).thenReturn(form);
    when(recordService.get(form, "rec-99")).thenReturn(record);
    var dnaCtx = mock(DnaInvocationContext.class);
    when(dnaCtx.fieldPermissions()).thenReturn(Map.of());
    when(contexts.forForm(form)).thenReturn(dnaCtx);

    var revokeStep =
        new Step(
            "revoke_on_expire",
            "到期自动收回临时角色",
            new Trigger(TriggerKind.SCHEDULE_TRIGGERED, "expire_revoke"),
            null,
            null,
            null,
            null,
            new PermissionChangeSpec(
                null,
                PermissionOperation.REVOKE_ROLES,
                PermissionUserMode.USER_FIELD,
                "target_user",
                null,
                false,
                null,
                null,
                new PermissionRoleBinding(
                    PermissionRoleSource.STATIC_ROLES, null, null, null, List.of("role-fin"))));
    when(ruleStore.latestPublishedForPage("tenant-1", "app-hr", "page-temp", "form-temp"))
        .thenReturn(
            List.of(FormExecutionRule.Spec.plan(new FormExecutionPlan(List.of(revokeStep)))));
    when(permExecutor.executeForRecordEvent(any(), any(), any(), any(), any(), any(), any()))
        .thenReturn(true);

    var result = callbackPort.onScheduleTriggered(cmd);
    assertThat(result.succeeded()).isTrue();
    assertThat(result.summary()).contains("到期自动收回临时角色");
    verify(permExecutor)
        .executeForRecordEvent(
            eq(form), any(), eq(record), eq("admin-1"), any(), eq("revoke_on_expire"), any());

    // Deleted record returns cancelJob=true so scheduler stops retrying immediately.
    when(recordService.get(form, "rec-deleted"))
        .thenThrow(
            new ApplicationFormException(
                org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode.RECORD_NOT_FOUND,
                "Record not found"));
    var goneCmd =
        new FormScheduleCallbackCommand(
            "exec-gone",
            "job-gone",
            "tenant-1",
            "app-hr",
            "page-temp",
            "form-temp",
            1,
            "rec-deleted",
            null,
            "expire_revoke",
            "RECORD_STEP",
            "admin-1",
            Instant.parse("2026-12-20T09:00:00Z"),
            Map.of());
    var goneResult = callbackPort.onScheduleTriggered(goneCmd);
    assertThat(goneResult.succeeded()).isFalse();
    assertThat(goneResult.cancelJob()).isTrue();
  }

  private static ApplicationFormDocument sampleDocument() {
    var userField =
        new FormFieldDefinition(
            "target_user",
            "target_user",
            "目标员工",
            "目标员工",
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
            null,
            null);
    var expireField =
        new FormFieldDefinition(
            "expire_at",
            "expire_at",
            "到期时间",
            "到期时间",
            FormFieldType.DATETIME,
            FormStorageMode.STORED,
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
            null,
            null);
    var schedField =
        new FormFieldDefinition(
            "sched_rule",
            "sched_rule",
            "调度规则",
            "调度规则",
            FormFieldType.JSON,
            FormStorageMode.STORED,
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
            null,
            null);
    var root =
        new FormComponentDefinition(
            "root",
            "layout.form",
            ApplicationFormApiVersion.RENDERER_V1,
            null,
            12,
            "临时权限表单",
            null,
            null,
            null,
            false,
            Map.of(),
            List.of(
                new FormComponentDefinition(
                    "c1",
                    "field.user",
                    ApplicationFormApiVersion.RENDERER_V1,
                    "target_user",
                    12,
                    "目标员工",
                    null,
                    null,
                    null,
                    false,
                    Map.of(),
                    List.of(),
                    null),
                new FormComponentDefinition(
                    "c2",
                    "field.datetime",
                    ApplicationFormApiVersion.RENDERER_V1,
                    "expire_at",
                    12,
                    "到期时间",
                    null,
                    null,
                    null,
                    false,
                    Map.of(),
                    List.of(),
                    null),
                new FormComponentDefinition(
                    "c3",
                    ScheduleRuleComponentContributor.SCHEDULE_RULE_TYPE,
                    ApplicationFormApiVersion.RENDERER_V1,
                    "sched_rule",
                    12,
                    "调度规则",
                    null,
                    null,
                    null,
                    false,
                    Map.of(
                        "allowedModes",
                        new FormValue(FormValueKind.STRING, "ONCE,CRON,INTERVAL"),
                        "defaultTimeZone",
                        new FormValue(FormValueKind.STRING, "Asia/Shanghai"),
                        "allowHolidayPolicy",
                        new FormValue(FormValueKind.BOOLEAN, "true")),
                    List.of(),
                    null)),
            null);
    var scene = new FormSceneDefinition("s1", "main", "默认场景", FormSceneType.MAIN, null, root);
    return new ApplicationFormDocument(
        ApplicationFormApiVersion.DOCUMENT_V1,
        List.of(userField, expireField, schedField),
        List.of(),
        List.of(scene),
        List.of(),
        List.of(),
        List.of());
  }

  private static PublishedApplicationForm sampleForm() {
    return new PublishedApplicationForm(
        "tenant-1",
        "app-hr",
        "page-temp",
        "临时权限申请",
        "form-temp",
        "临时权限表单",
        1,
        "page.temp",
        "pm-temp",
        1,
        "checksum-1",
        sampleDocument());
  }
}
