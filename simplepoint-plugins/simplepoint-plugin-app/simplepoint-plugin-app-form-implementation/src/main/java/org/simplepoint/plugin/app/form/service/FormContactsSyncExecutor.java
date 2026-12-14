package org.simplepoint.plugin.app.form.service;

import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ContactsSyncSpec;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionUserMode;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.contacts.api.ContactsSyncPort;
import org.simplepoint.plugin.contacts.api.ContactsSyncPort.ContactsMemberSyncCommand;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Validates, previews, and executes tenant-scoped enterprise contacts member-profile sync steps
 * bound to HR onboarding, transfer, regularization, and offboarding forms.
 */
@Component
class FormContactsSyncExecutor {

  private final FormApprovalExecutionJournal executions;
  private final FormSubmissionHistory history;
  private final PublishedApplicationFormResolver forms;
  private final DnaInvocationContextFactory contexts;
  private final AuthorizationContextService authorization;
  private final @Nullable ContactsSyncPort contactsSync;

  @Autowired
  FormContactsSyncExecutor(
      final FormApprovalExecutionJournal executions,
      final FormSubmissionHistory history,
      final PublishedApplicationFormResolver forms,
      final DnaInvocationContextFactory contexts,
      final AuthorizationContextService authorization,
      @Autowired(required = false) @Nullable final ContactsSyncPort contactsSync) {
    this.executions = executions;
    this.history = history;
    this.forms = forms;
    this.contexts = contexts;
    this.authorization = authorization;
    this.contactsSync = contactsSync;
  }

  void validate(
      final PublishedApplicationForm form,
      final ContactsSyncSpec spec,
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
    for (String fieldId :
        new String[] {
          spec.userFieldId(),
          spec.employeeNoFieldId(),
          spec.jobTitleFieldId(),
          spec.workPhoneFieldId(),
          spec.workEmailFieldId(),
          spec.workLocationFieldId()
        }) {
      if (fieldId != null) {
        requireReadable(form, fieldId, policy);
      }
    }
  }

  Map<String, Object> preview(
      final PublishedApplicationForm form,
      final ContactsSyncSpec spec,
      final ApplicationFormRecordView record,
      final String actorId,
      final Map<String, String> policy) {
    var result = new LinkedHashMap<String, Object>();
    result.put("operation", spec.operation().name());
    result.put("targetUserId", resolveTargetUserId(spec, record, actorId));
    if (spec.employeeNoFieldId() != null) {
      result.put("employeeNo", stringValue(record, spec.employeeNoFieldId()));
    }
    if (spec.jobTitleFieldId() != null) {
      result.put("jobTitle", stringValue(record, spec.jobTitleFieldId()));
    }
    if (spec.workPhoneFieldId() != null) {
      result.put("workPhone", stringValue(record, spec.workPhoneFieldId()));
    }
    if (spec.workEmailFieldId() != null) {
      result.put("workEmail", stringValue(record, spec.workEmailFieldId()));
    }
    return Map.copyOf(result);
  }

  void execute(
      final FormApprovalExecutionJournal.Work work,
      final FormSubmissionJournal.Snapshot snapshot,
      final ContactsSyncSpec spec) {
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
      boolean executed = dispatch(form, spec, approved, accepted.dataAuthority().actorId());
      if (!executed) {
        executions.skipped(work);
        return;
      }
      executions.created(work, snapshot.record().id());
    }
  }

  boolean executeForRecordEvent(
      final PublishedApplicationForm form,
      final ContactsSyncSpec spec,
      final ApplicationFormRecordView record,
      final String actorId,
      final Map<String, String> policy) {
    validate(form, spec, policy);
    if (!FormExecutionRules.matches(spec.condition(), form, record, policy)) {
      return false;
    }
    return dispatch(form, spec, record, actorId);
  }

  private boolean dispatch(
      final PublishedApplicationForm form,
      final ContactsSyncSpec spec,
      final ApplicationFormRecordView record,
      final String actorId) {
    if (contactsSync == null) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
          "Contacts synchronization service is currently unavailable");
    }
    String userId = resolveTargetUserId(spec, record, actorId);
    if (userId == null) {
      return false;
    }
    return switch (spec.operation()) {
      case UPSERT_PROFILE -> {
        contactsSync.upsertMemberProfile(
            new ContactsMemberSyncCommand(
                form.tenantId(),
                actorId,
                userId,
                stringValue(record, spec.employeeNoFieldId()),
                stringValue(record, spec.jobTitleFieldId()),
                stringValue(record, spec.workPhoneFieldId()),
                stringValue(record, spec.workEmailFieldId()),
                stringValue(record, spec.workLocationFieldId())));
        yield true;
      }
      case CLEAR_PROFILE -> {
        contactsSync.clearMemberProfile(form.tenantId(), userId);
        yield true;
      }
    };
  }

  private static @Nullable String resolveTargetUserId(
      final ContactsSyncSpec spec,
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

  private static void requireReadable(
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
                        "Contacts sync references an unknown field: " + fieldId));
    String access =
        RecordPermissionModel.access(
            policy, form.physicalModelId(), field.fieldId(), field.storageCode());
    if (!FormExecutionFields.readable(access)) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "Contacts sync references an inaccessible field: " + fieldId);
    }
  }
}
