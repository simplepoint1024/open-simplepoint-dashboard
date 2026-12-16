package org.simplepoint.plugin.app.form.service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.AttendanceActionSpec;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionUserMode;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceAdjustmentCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceCancelAdjustmentCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceLockPeriodCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceMemberSyncCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.MemberSyncAction;
import org.simplepoint.plugin.attendance.api.AttendanceModels.AdjustmentType;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Validates, previews, and executes tenant-scoped attendance ledger, roster sync, and period lock
 * steps bound to APP forms (leave, makeup, overtime, business trip, onboarding/offboarding,
 * monthly attendance confirmation).
 */
@Component
class FormAttendanceActionExecutor {

  private final FormApprovalExecutionJournal executions;
  private final FormSubmissionHistory history;
  private final PublishedApplicationFormResolver forms;
  private final DnaInvocationContextFactory contexts;
  private final AuthorizationContextService authorization;
  private final @Nullable AttendanceAutomationPort attendanceAutomation;

  @Autowired
  FormAttendanceActionExecutor(
      final FormApprovalExecutionJournal executions,
      final FormSubmissionHistory history,
      final PublishedApplicationFormResolver forms,
      final DnaInvocationContextFactory contexts,
      final AuthorizationContextService authorization,
      @Autowired(required = false) @Nullable final AttendanceAutomationPort attendanceAutomation) {
    this.executions = executions;
    this.history = history;
    this.forms = forms;
    this.contexts = contexts;
    this.authorization = authorization;
    this.attendanceAutomation = attendanceAutomation;
  }

  void validate(
      final PublishedApplicationForm form,
      final AttendanceActionSpec spec,
      final Map<String, String> policy) {
    if (spec.condition() != null) {
      FormDocumentValidator.validateRelationCondition(
          spec.condition(),
          form.document().fields().stream().filter(FormExecutionRules::conditionField).toList());
      for (String fieldId : FormExecutionRules.fieldIds(spec.condition())) {
        FormExecutionRuleService.requireReadableCondition(
            form.document().fields(), form.physicalModelId(), fieldId, policy);
      }
    }
    if (spec.userFieldId() != null) {
      requireReadable(form, spec.userFieldId(), policy);
    }
    if (spec.startDateFieldId() != null) {
      requireReadable(form, spec.startDateFieldId(), policy);
    }
    if (spec.endDateFieldId() != null) {
      requireReadable(form, spec.endDateFieldId(), policy);
    }
    if (spec.effectiveTimeFieldId() != null) {
      requireReadable(form, spec.effectiveTimeFieldId(), policy);
    }
    if (spec.durationDaysFieldId() != null) {
      requireReadable(form, spec.durationDaysFieldId(), policy);
    }
    if (spec.durationHoursFieldId() != null) {
      requireReadable(form, spec.durationHoursFieldId(), policy);
    }
    if (spec.leaveTypeFieldId() != null) {
      requireReadable(form, spec.leaveTypeFieldId(), policy);
    }
    if (spec.remarkFieldId() != null) {
      requireReadable(form, spec.remarkFieldId(), policy);
    }
    if (spec.cancelSourceFieldId() != null) {
      requireReadable(form, spec.cancelSourceFieldId(), policy);
    }
    if (spec.groupIdFieldId() != null) {
      requireReadable(form, spec.groupIdFieldId(), policy);
    }
    if (spec.effectiveDateFieldId() != null) {
      requireReadable(form, spec.effectiveDateFieldId(), policy);
    }
    if (spec.yearMonthFieldId() != null) {
      requireReadable(form, spec.yearMonthFieldId(), policy);
    }
  }

  Map<String, Object> preview(
      final PublishedApplicationForm form,
      final AttendanceActionSpec spec,
      final ApplicationFormRecordView record,
      final String actorId,
      final Map<String, String> policy) {
    var result = new LinkedHashMap<String, Object>();
    result.put("operation", spec.operation().name());
    result.put("targetUserId", resolveTargetUserId(spec, record, actorId));
    if (spec.adjustmentType() != null) {
      result.put("adjustmentType", spec.adjustmentType());
    }
    if (spec.startDateFieldId() != null) {
      result.put("startDate", stringValue(record, spec.startDateFieldId()));
    }
    if (spec.endDateFieldId() != null) {
      result.put("endDate", stringValue(record, spec.endDateFieldId()));
    }
    if (spec.yearMonthFieldId() != null) {
      result.put("yearMonth", stringValue(record, spec.yearMonthFieldId()));
    }
    if (spec.memberAction() != null) {
      result.put("memberAction", spec.memberAction());
    }
    return Map.copyOf(result);
  }

  void execute(
      final FormApprovalExecutionJournal.Work work,
      final FormSubmissionJournal.Snapshot snapshot,
      final AttendanceActionSpec spec) {
    var accepted = snapshot.accepted();
    var source = accepted.form();
    var authority = FormSubmissionAuthorization.current(authorization, accepted);
    try (var ignored = new FormSubmissionAuthorization(authority, source.resourceCode())) {
      var form =
          forms.resolveVersion(
              source.applicationId(), source.pageId(), source.formId(), source.formVersion());
      forms.requireRead(form);
      var policy = contexts.forForm(form).fieldPermissions();
      validate(form, spec, policy);
      var approved = history.read(snapshot);
      if (!FormExecutionRules.matches(spec.condition(), form, approved, policy)) {
        executions.skipped(work);
        return;
      }
      boolean executed =
          dispatch(
              form,
              spec,
              approved,
              accepted.dataAuthority().actorId(),
              "app-form-att:" + work.id(),
              work.submission());
      if (!executed) {
        executions.skipped(work);
        return;
      }
      executions.created(work, snapshot.record().id());
    }
  }

  boolean executeForRecordEvent(
      final PublishedApplicationForm form,
      final AttendanceActionSpec spec,
      final ApplicationFormRecordView record,
      final String actorId,
      final String operationKey,
      final Map<String, String> policy) {
    validate(form, spec, policy);
    if (!FormExecutionRules.matches(spec.condition(), form, record, policy)) {
      return false;
    }
    return dispatch(form, spec, record, actorId, "app-form-rec-att:" + operationKey, null);
  }

  private boolean dispatch(
      final PublishedApplicationForm form,
      final AttendanceActionSpec spec,
      final ApplicationFormRecordView record,
      final String actorId,
      final String operationId,
      final @Nullable String submissionId) {
    if (attendanceAutomation == null) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
          "Attendance automation service is currently unavailable");
    }
    String tenantId = form.tenantId();
    return switch (spec.operation()) {
      case UPSERT_ADJUSTMENT -> {
        String userId = resolveTargetUserId(spec, record, actorId);
        String startDate = normalizeDate(stringValue(record, spec.startDateFieldId()));
        if (userId == null || startDate == null) {
          yield false;
        }
        String endDate =
            spec.endDateFieldId() == null
                ? startDate
                : normalizeDate(stringValue(record, spec.endDateFieldId()));
        attendanceAutomation.upsertAdjustment(
            new AttendanceAdjustmentCommand(
                tenantId,
                actorId,
                userId,
                startDate,
                endDate == null ? startDate : endDate,
                AdjustmentType.valueOf(spec.adjustmentType()),
                stringValue(record, spec.leaveTypeFieldId()),
                decimalValue(record, spec.durationHoursFieldId()),
                decimalValue(record, spec.durationDaysFieldId()),
                normalizeTime(stringValue(record, spec.effectiveTimeFieldId())),
                "APP_FORM",
                record.id(),
                operationId,
                stringValue(record, spec.remarkFieldId())));
        yield true;
      }
      case CANCEL_ADJUSTMENT -> {
        String cancelSourceId = stringValue(record, spec.cancelSourceFieldId());
        if (cancelSourceId == null) {
          yield false;
        }
        attendanceAutomation.cancelAdjustment(
            new AttendanceCancelAdjustmentCommand(
                tenantId,
                actorId,
                null,
                cancelSourceId,
                stringValue(record, spec.remarkFieldId())));
        yield true;
      }
      case SYNC_MEMBER -> {
        String userId = resolveTargetUserId(spec, record, actorId);
        if (userId == null) {
          yield false;
        }
        attendanceAutomation.syncMember(
            new AttendanceMemberSyncCommand(
                tenantId,
                actorId,
                userId,
                MemberSyncAction.valueOf(spec.memberAction()),
                stringValue(record, spec.groupIdFieldId()),
                normalizeDate(stringValue(record, spec.effectiveDateFieldId()))));
        yield true;
      }
      case LOCK_PERIOD -> {
        String ym = normalizeYearMonth(stringValue(record, spec.yearMonthFieldId()));
        if (ym == null) {
          yield false;
        }
        attendanceAutomation.lockPeriod(
            new AttendanceLockPeriodCommand(tenantId, actorId, ym, submissionId));
        yield true;
      }
    };
  }

  private static @Nullable String normalizeDate(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String trimmed = raw.trim();
    if (trimmed.length() >= 10 && trimmed.charAt(4) == '-' && trimmed.charAt(7) == '-') {
      return trimmed.substring(0, 10);
    }
    return trimmed;
  }

  private static @Nullable String normalizeYearMonth(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String trimmed = raw.trim();
    if (trimmed.length() >= 7 && trimmed.charAt(4) == '-') {
      return trimmed.substring(0, 7);
    }
    return trimmed;
  }

  private static @Nullable String normalizeTime(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String trimmed = raw.trim();
    int timeSeparatorIndex = trimmed.indexOf('T');
    if (timeSeparatorIndex > 0 && trimmed.length() >= timeSeparatorIndex + 6) {
      return trimmed.substring(timeSeparatorIndex + 1, timeSeparatorIndex + 6);
    }
    if (trimmed.length() >= 5 && trimmed.charAt(2) == ':') {
      return trimmed.substring(0, 5);
    }
    return trimmed;
  }

  private static @Nullable String resolveTargetUserId(
      final AttendanceActionSpec spec,
      final ApplicationFormRecordView record,
      final String actorId) {
    if (spec.effectiveUserMode() == PermissionUserMode.SUBMITTER) {
      return actorId == null || actorId.isBlank() ? null : actorId.trim();
    }
    return stringValue(record, spec.userFieldId());
  }

  private static @Nullable String stringValue(
      final ApplicationFormRecordView record, final @Nullable String fieldId) {
    if (fieldId == null || record == null || record.values() == null) {
      return null;
    }
    Object raw = record.values().get(fieldId);
    if (raw == null) {
      return null;
    }
    String text = raw.toString().trim();
    return text.isEmpty() ? null : text;
  }

  private static @Nullable BigDecimal decimalValue(
      final ApplicationFormRecordView record, final @Nullable String fieldId) {
    String raw = stringValue(record, fieldId);
    if (raw == null) {
      return null;
    }
    try {
      return new BigDecimal(raw);
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static FormFieldDefinition requireReadable(
      final PublishedApplicationForm form,
      final String fieldId,
      final Map<String, String> policy) {
    var field =
        form.document().fields().stream()
            .filter(candidate -> candidate.fieldId().equals(fieldId))
            .findFirst()
            .orElseThrow(
                () ->
                    FormApprovalMapping.invalid(
                        "Attendance action references an unknown field: " + fieldId));
    String access =
        RecordPermissionModel.access(
            policy, form.physicalModelId(), field.fieldId(), field.storageCode());
    if (!FormExecutionFields.readable(access)) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "Attendance action references an inaccessible field: " + fieldId);
    }
    return field;
  }
}
