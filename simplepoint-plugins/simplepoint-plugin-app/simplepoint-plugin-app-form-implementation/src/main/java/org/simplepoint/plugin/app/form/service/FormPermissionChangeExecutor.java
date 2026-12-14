package org.simplepoint.plugin.app.form.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionChangeSpec;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionOperation;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionRoleBinding;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionRoleSource;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.RelatedTarget;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.component.IdentityComponentsContributor;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.AttendanceMemberSyncCommand;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort.MemberSyncAction;
import org.simplepoint.plugin.contacts.api.ContactsSyncPort;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.plugin.notification.api.service.MobileDeviceControlPort;
import org.simplepoint.plugin.oidc.api.service.AccountSessionControlPort;
import org.simplepoint.plugin.rbac.core.api.pojo.command.PermissionAutomationCommand;
import org.simplepoint.plugin.rbac.core.api.pojo.command.PermissionAutomationOperation;
import org.simplepoint.plugin.rbac.core.api.pojo.command.PermissionAutomationSource;
import org.simplepoint.plugin.rbac.core.api.service.IdentityPermissionAutomationPort;
import org.simplepoint.security.context.AuthorizationContextService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * Validates, previews, and executes tenant-scoped RBAC permission automation steps in form plans.
 *
 * <p>For related-form role lookups (e.g. Onboarding/Transfer Position -> Position roles), this
 * executor always performs a live server-side read of the linked Position record and never trusts
 * client-supplied role lists.
 */
@Component
class FormPermissionChangeExecutor {

  private static final Logger LOG = LoggerFactory.getLogger(FormPermissionChangeExecutor.class);
  private static final Set<String> PERMISSION_AUTHORING_RESOURCES =
      Set.of("users.config.role", "roles.config.resource", "tenants.members.manage");

  private final FormApprovalExecutionJournal executions;
  private final FormSubmissionHistory history;
  private final PublishedApplicationFormResolver forms;
  private final FormRelationTargetResolver relations;
  private final DnaInvocationContextFactory contexts;
  private final AuthorizationContextService authorization;
  private final @Nullable IdentityPermissionAutomationPort permissionAutomation;
  private final ObjectProvider<ApplicationFormRecordServiceImpl> recordsProvider;
  private final @Nullable AccountSessionControlPort sessionControl;
  private final @Nullable MobileDeviceControlPort mobileDeviceControl;
  private final @Nullable ContactsSyncPort contactsSync;
  private final @Nullable AttendanceAutomationPort attendanceAutomation;

  FormPermissionChangeExecutor(
      final FormApprovalExecutionJournal executions,
      final FormSubmissionHistory history,
      final PublishedApplicationFormResolver forms,
      final FormRelationTargetResolver relations,
      final DnaInvocationContextFactory contexts,
      final AuthorizationContextService authorization,
      final @Nullable IdentityPermissionAutomationPort permissionAutomation,
      final ObjectProvider<ApplicationFormRecordServiceImpl> recordsProvider) {
    this(
        executions,
        history,
        forms,
        relations,
        contexts,
        authorization,
        permissionAutomation,
        recordsProvider,
        null,
        null,
        null,
        null);
  }

  @Autowired
  FormPermissionChangeExecutor(
      final FormApprovalExecutionJournal executions,
      final FormSubmissionHistory history,
      final PublishedApplicationFormResolver forms,
      final FormRelationTargetResolver relations,
      final DnaInvocationContextFactory contexts,
      final AuthorizationContextService authorization,
      @Autowired(required = false) @Nullable
          final IdentityPermissionAutomationPort permissionAutomation,
      final ObjectProvider<ApplicationFormRecordServiceImpl> recordsProvider,
      @Autowired(required = false) @Nullable final AccountSessionControlPort sessionControl,
      @Autowired(required = false) @Nullable final MobileDeviceControlPort mobileDeviceControl,
      @Autowired(required = false) @Nullable final ContactsSyncPort contactsSync,
      @Autowired(required = false) @Nullable final AttendanceAutomationPort attendanceAutomation) {
    this.executions = executions;
    this.history = history;
    this.forms = forms;
    this.relations = relations;
    this.contexts = contexts;
    this.authorization = authorization;
    this.permissionAutomation = permissionAutomation;
    this.recordsProvider = recordsProvider;
    this.sessionControl = sessionControl;
    this.mobileDeviceControl = mobileDeviceControl;
    this.contactsSync = contactsSync;
    this.attendanceAutomation = attendanceAutomation;
  }

  /** Requires RBAC role-assignment or tenant-administrator authority to author/publish rules. */
  void requireAuthoringAuthority() {
    var context = AuthorizationContextHolder.getContext();
    if (context == null) {
      throw accessDenied("Permission automation authoring requires an authenticated tenant context");
    }
    if (Boolean.TRUE.equals(context.getIsAdministrator())) {
      return;
    }
    if (context.getResources() != null
        && PERMISSION_AUTHORING_RESOURCES.stream().anyMatch(context.getResources()::contains)) {
      return;
    }
    throw accessDenied("需要角色授权或成员管理权限才能配置或发布自动权限变更规则");
  }

  /** Collects readable {@code field.role} descriptors configured with stable tenant role IDs. */
  static List<FormExecutionRule.Field> readableRoleFields(
      final PublishedApplicationForm form, final Map<String, String> policy) {
    var roleSpecs = FormRoleValueValidator.collectTenantRoleIdFields(form.document());
    if (roleSpecs.isEmpty()) {
      return List.of();
    }
    var result = new ArrayList<FormExecutionRule.Field>();
    for (var field : form.document().fields()) {
      if (!roleSpecs.containsKey(field.fieldId())) {
        continue;
      }
      String access =
          RecordPermissionModel.access(
              policy, form.physicalModelId(), field.fieldId(), field.storageCode());
      if (!FormExecutionFields.readable(access)) {
        continue;
      }
      result.add(
          FormExecutionRule.Field.from(
              field, false, false, IdentityComponentsContributor.ROLE_TYPE));
    }
    return List.copyOf(result);
  }

  /** Collects active root references whose target form exposes readable tenant-ID role fields. */
  List<FormExecutionRule.RelatedRoleTarget> relatedRoleTargets(
      final PublishedApplicationForm form, final Map<String, String> sourcePolicy) {
    var result = new ArrayList<FormExecutionRule.RelatedRoleTarget>();
    for (var relation : form.document().relations()) {
      if (relation.retired()
          || relation.sourceField() == null
          || relation.sourceField().detailId() != null) {
        continue;
      }
      var field =
          form.document().fields().stream()
              .filter(candidate -> candidate.fieldId().equals(relation.sourceField().fieldId()))
              .findFirst()
              .orElse(null);
      if (field == null
          || !FormExecutionFields.readable(
              RecordPermissionModel.access(
                  sourcePolicy, form.physicalModelId(), field.fieldId(), field.storageCode()))) {
        continue;
      }
      PublishedApplicationForm target;
      try {
        target = relations.resolve(form, relation.relationId()).target();
      } catch (ApplicationFormException | AccessDeniedException ignored) {
        continue;
      }
      var targetPolicy = contexts.forForm(target).fieldPermissions();
      var roleFields = readableRoleFields(target, targetPolicy);
      if (roleFields.isEmpty()) {
        continue;
      }
      result.add(
          new FormExecutionRule.RelatedRoleTarget(
              relation.relationId(),
              field.fieldId(),
              field.label(),
              field.labelLocalization(),
              target.applicationId(),
              target.pageId(),
              target.pageName(),
              target.formId(),
              target.formVersion(),
              roleFields));
    }
    return List.copyOf(result);
  }

  /** Validates conditions, target user/org fields, related role lookups, and static role IDs. */
  void validate(
      final PublishedApplicationForm form,
      final PermissionChangeSpec spec,
      final Map<String, String> sourcePolicy) {
    if (spec.condition() != null) {
      FormDocumentValidator.validateRelationCondition(
          spec.condition(),
          form.document().fields().stream().filter(FormExecutionRules::conditionField).toList());
      for (String fieldId : FormExecutionRules.fieldIds(spec.condition())) {
        FormExecutionRuleService.requireReadableCondition(
            form.document().fields(), form.physicalModelId(), fieldId, sourcePolicy);
      }
    }
    if (spec.userMode()
        == org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.PermissionUserMode
            .USER_FIELD) {
      var userField = requireReadable(form, spec.userFieldId(), sourcePolicy);
      if (userField.type() != FormFieldType.STRING && userField.type() != FormFieldType.UUID) {
        throw FormApprovalMapping.invalid(
            "Permission change target user field must be a string or UUID field");
      }
    }
    if (spec.organizationFieldId() != null) {
      var orgField = requireReadable(form, spec.organizationFieldId(), sourcePolicy);
      if (orgField.type() != FormFieldType.STRING && orgField.type() != FormFieldType.UUID) {
        throw FormApprovalMapping.invalid(
            "Permission change organization field must be a string or UUID field");
      }
    }
    validateRoleBinding(form, spec.grantRoles(), sourcePolicy);
    validateRoleBinding(form, spec.revokeRoles(), sourcePolicy);
  }

  /** Simulates target user inspection and live role resolution without mutating identity state. */
  Map<String, Object> preview(
      final PublishedApplicationForm form,
      final PermissionChangeSpec spec,
      final ApplicationFormRecordView record,
      final String actorId,
      final Map<String, String> sourcePolicy) {
    var result = new LinkedHashMap<String, Object>();
    result.put("operation", spec.operation().name());
    String targetUserId = resolveTargetUserId(form, spec, record, actorId, sourcePolicy);
    result.put("targetUserId", targetUserId);
    result.put("ensureTenantMembership", spec.ensureTenantMembership());
    String orgId = resolveOrganizationId(form, spec, record, sourcePolicy);
    if (orgId != null) {
      result.put("organizationId", orgId);
    }
    var warnings = new ArrayList<String>();
    if (targetUserId == null) {
      warnings.add("Target user ID is empty in the preview sample");
    } else if (permissionAutomation != null) {
      try {
        var candidate = permissionAutomation.inspectCandidate(form.tenantId(), targetUserId);
        result.put("accountExists", candidate.accountExists());
        result.put("accountEnabled", candidate.accountEnabled());
        result.put("targetUserDisplay", candidate.displayName());
        result.put("currentlyInTenant", candidate.tenantMember());
        result.put("willAutoJoinTenant", !candidate.tenantMember() && spec.ensureTenantMembership());
        result.put(
            "currentRoles",
            candidate.currentRoles().stream().map(r -> r.roleName() + "(" + r.id() + ")").toList());
        if (!candidate.accountExists() || !candidate.accountEnabled()) {
          warnings.add("Target user account does not exist or is disabled");
        }
        if (candidate.tenantOwner()
            && (spec.operation() == PermissionOperation.OFFBOARD_TENANT_MEMBER
                || spec.operation() == PermissionOperation.REVOKE_ALL_NON_ADMIN_ROLES)) {
          warnings.add("Tenant owner cannot be offboarded or mass-revoked");
        }
        if (!candidate.tenantMember()
            && !spec.ensureTenantMembership()
            && (spec.operation() == PermissionOperation.GRANT_ROLES
                || spec.operation() == PermissionOperation.REPLACE_ROLES
                || spec.operation() == PermissionOperation.SYNC_MEMBER_ORG)) {
          warnings.add("Target user is not yet a tenant member and auto-join is disabled");
        }
      } catch (RuntimeException failure) {
        warnings.add("Candidate inspection unavailable: " + failure.getMessage());
      }
    }
    var grant = resolveRoles(form, spec.grantRoles(), record, sourcePolicy);
    var revoke = resolveRoles(form, spec.revokeRoles(), record, sourcePolicy);
    if (!grant.roleIds().isEmpty()) {
      result.put("grantRoleIds", grant.roleIds());
    }
    if (grant.relatedRecordId() != null) {
      result.put("grantRelatedRecordId", grant.relatedRecordId());
    }
    if (!revoke.roleIds().isEmpty()) {
      result.put("revokeRoleIds", revoke.roleIds());
    }
    if (revoke.relatedRecordId() != null) {
      result.put("revokeRelatedRecordId", revoke.relatedRecordId());
    }
    if (!warnings.isEmpty()) {
      result.put("warnings", warnings);
    }
    return Map.copyOf(result);
  }

  /** Executes an approved workflow execution-plan permission automation step. */
  void execute(
      final FormApprovalExecutionJournal.Work work,
      final FormSubmissionJournal.Snapshot snapshot,
      final PermissionChangeSpec spec) {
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
          dispatchPermissionChange(
              form,
              spec,
              approved,
              accepted.dataAuthority().actorId(),
              "app-form-perm:" + work.id(),
              work.submission(),
              accepted.publishedExecutionVersion(),
              work.planStep(),
              policy);
      if (!executed) {
        executions.skipped(work);
        return;
      }
      executions.created(work, snapshot.record().id());
    }
  }

  /** Executes a non-approval record-lifecycle or scheduled permission automation step. */
  boolean executeForRecordEvent(
      final PublishedApplicationForm form,
      final PermissionChangeSpec spec,
      final ApplicationFormRecordView record,
      final String actorId,
      final String operationKey,
      final String stepKey,
      final Map<String, String> policy) {
    validate(form, spec, policy);
    if (!FormExecutionRules.matches(spec.condition(), form, record, policy)) {
      return false;
    }
    return dispatchPermissionChange(
        form,
        spec,
        record,
        actorId,
        "app-form-rec-perm:" + operationKey,
        null,
        null,
        stepKey,
        policy);
  }

  private boolean dispatchPermissionChange(
      final PublishedApplicationForm form,
      final PermissionChangeSpec spec,
      final ApplicationFormRecordView record,
      final String actorId,
      final String operationId,
      final @Nullable String submissionId,
      final @Nullable Integer ruleVersion,
      final @Nullable String stepKey,
      final Map<String, String> sourcePolicy) {
    if (permissionAutomation == null) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
          "Identity permission automation service is currently unavailable");
    }
    String targetUserId = resolveTargetUserId(form, spec, record, actorId, sourcePolicy);
    if (targetUserId == null) {
      return false;
    }
    String orgId = resolveOrganizationId(form, spec, record, sourcePolicy);
    ResolvedRoles grant = resolveRoles(form, spec.grantRoles(), record, sourcePolicy);
    ResolvedRoles revoke = resolveRoles(form, spec.revokeRoles(), record, sourcePolicy);
    if (spec.operation() == PermissionOperation.GRANT_ROLES
        && grant.roleIds().isEmpty()
        && !spec.ensureTenantMembership()) {
      return false;
    }
    if (spec.operation() == PermissionOperation.REVOKE_ROLES && revoke.roleIds().isEmpty()) {
      return false;
    }
    if (spec.operation() == PermissionOperation.SYNC_MEMBER_ORG && orgId == null) {
      return false;
    }
    String relatedRecordId =
        grant.relatedRecordId() != null ? grant.relatedRecordId() : revoke.relatedRecordId();
    var command =
        new PermissionAutomationCommand(
            operationId,
            form.tenantId(),
            PermissionAutomationOperation.valueOf(spec.operation().name()),
            targetUserId,
            grant.roleIds(),
            revoke.roleIds(),
            spec.ensureTenantMembership(),
            orgId,
            false,
            actorId,
            new PermissionAutomationSource(
                "app-form",
                form.applicationId(),
                form.pageId(),
                form.formId(),
                form.formVersion(),
                record.id(),
                submissionId,
                ruleVersion,
                stepKey,
                relatedRecordId,
                spec.operation().name()));
    try {
      permissionAutomation.execute(command);
      if (spec.operation() == PermissionOperation.OFFBOARD_TENANT_MEMBER) {
        cleanupOffboardedMemberDownstreams(form.tenantId(), actorId, targetUserId);
      }
      return true;
    } catch (AccessDeniedException denied) {
      throw accessDenied(denied.getMessage());
    } catch (IllegalArgumentException invalid) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_OPERATION_REJECTED, invalid.getMessage(), invalid);
    }
  }

  private void validateRoleBinding(
      final PublishedApplicationForm form,
      final @Nullable PermissionRoleBinding binding,
      final Map<String, String> sourcePolicy) {
    if (binding == null || binding.source() == PermissionRoleSource.NONE) {
      return;
    }
    switch (binding.source()) {
      case DIRECT_ROLE_FIELD -> {
        var roleSpecs = FormRoleValueValidator.collectTenantRoleIdFields(form.document());
        if (!roleSpecs.containsKey(binding.roleFieldId())) {
          throw FormApprovalMapping.invalid(
              "Selected role field must use tenant role IDs (directory=tenant-ids): "
                  + binding.roleFieldId());
        }
        requireReadable(form, binding.roleFieldId(), sourcePolicy);
      }
      case RELATED_FORM_ROLE_FIELD -> {
        var target = resolveRelatedRoleTarget(form, binding.relatedTarget(), sourcePolicy);
        var targetPolicy = contexts.forForm(target).fieldPermissions();
        var roleSpecs = FormRoleValueValidator.collectTenantRoleIdFields(target.document());
        if (!roleSpecs.containsKey(binding.relatedRoleFieldId())) {
          throw FormApprovalMapping.invalid(
              "Target form role field must use tenant role IDs (directory=tenant-ids): "
                  + binding.relatedRoleFieldId());
        }
        requireReadable(target, binding.relatedRoleFieldId(), targetPolicy);
      }
      case STATIC_ROLES -> {
        if (permissionAutomation != null) {
          var check =
              permissionAutomation.validateRoles(
                  form.tenantId(), binding.staticRoleIds(), false);
          if (!check.valid()) {
            throw FormApprovalMapping.invalid(
                "Static role binding contains invalid, foreign-tenant, or protected admin roles");
          }
        }
      }
      default -> {}
    }
  }

  private record ResolvedRoles(List<String> roleIds, @Nullable String relatedRecordId) {}

  private ResolvedRoles resolveRoles(
      final PublishedApplicationForm form,
      final @Nullable PermissionRoleBinding binding,
      final ApplicationFormRecordView record,
      final Map<String, String> sourcePolicy) {
    if (binding == null || binding.source() == PermissionRoleSource.NONE) {
      return new ResolvedRoles(List.of(), null);
    }
    return switch (binding.source()) {
      case NONE -> new ResolvedRoles(List.of(), null);
      case STATIC_ROLES -> new ResolvedRoles(binding.staticRoleIds(), null);
      case DIRECT_ROLE_FIELD -> {
        requireReadable(form, binding.roleFieldId(), sourcePolicy);
        var specs = FormRoleValueValidator.collectTenantRoleIdFields(form.document());
        var spec = specs.get(binding.roleFieldId());
        boolean multiple = spec != null && spec.multiple();
        yield new ResolvedRoles(
            FormComponentValues.extractRoleValues(record.values().get(binding.roleFieldId()), multiple),
            null);
      }
      case RELATED_FORM_ROLE_FIELD -> {
        RelatedTarget related = binding.relatedTarget();
        String targetRecordId =
            FormWritebackExecutor.extractLinkedRecordId(form, related, record.values());
        if (targetRecordId == null) {
          yield new ResolvedRoles(List.of(), null);
        }
        var targetForm = resolveRelatedRoleTarget(form, related, sourcePolicy);
        var recordService = recordsProvider.getIfAvailable();
        if (recordService == null) {
          throw new ApplicationFormException(
              ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
              "Record lookup service is unavailable for related role resolution");
        }
        forms.requireRead(targetForm);
        var targetPolicy = contexts.forForm(targetForm).fieldPermissions();
        requireReadable(targetForm, binding.relatedRoleFieldId(), targetPolicy);
        ApplicationFormRecordView linkedRecord = recordService.get(targetForm, targetRecordId);
        var targetSpecs = FormRoleValueValidator.collectTenantRoleIdFields(targetForm.document());
        var targetSpec = targetSpecs.get(binding.relatedRoleFieldId());
        boolean multiple = targetSpec != null && targetSpec.multiple();
        yield new ResolvedRoles(
            FormComponentValues.extractRoleValues(
                linkedRecord.values().get(binding.relatedRoleFieldId()), multiple),
            targetRecordId);
      }
    };
  }

  private PublishedApplicationForm resolveRelatedRoleTarget(
      final PublishedApplicationForm sourceForm,
      final RelatedTarget related,
      final Map<String, String> sourcePolicy) {
    var relation =
        sourceForm.document().relations().stream()
            .filter(
                candidate ->
                    !candidate.retired()
                        && candidate.relationId().equals(related.relationId())
                        && candidate.sourceField() != null
                        && candidate.sourceField().detailId() == null
                        && related.sourceFieldId().equals(candidate.sourceField().fieldId()))
            .findFirst()
            .orElseThrow(
                () ->
                    FormApprovalMapping.invalid(
                        "The configured related role lookup relation is unavailable"));
    FormExecutionRuleService.requireReadableReference(
        sourceForm, related.sourceFieldId(), sourcePolicy);
    var resolved = relations.resolve(sourceForm, relation.relationId()).target();
    if (!related.targetApplicationId().equals(resolved.applicationId())
        || !related.targetPageId().equals(resolved.pageId())
        || !related.targetFormId().equals(resolved.formId())) {
      throw FormApprovalMapping.invalid("The related role lookup target page binding changed");
    }
    return forms.resolveVersion(
        related.targetApplicationId(),
        related.targetPageId(),
        related.targetFormId(),
        related.targetFormVersion());
  }

  private static String resolveTargetUserId(
      final PublishedApplicationForm form,
      final PermissionChangeSpec spec,
      final ApplicationFormRecordView record,
      final String actorId,
      final Map<String, String> policy) {
    return switch (spec.userMode()) {
      case SUBMITTER -> actorId == null || actorId.isBlank() ? null : actorId.trim();
      case STATIC_USER -> spec.staticUserId();
      case USER_FIELD -> {
        requireReadable(form, spec.userFieldId(), policy);
        Object raw = record.values().get(spec.userFieldId());
        if (raw == null) {
          yield null;
        }
        String id = raw.toString().trim();
        yield id.isEmpty() || "***".equals(id) || id.length() > 64 ? null : id;
      }
    };
  }

  private static String resolveOrganizationId(
      final PublishedApplicationForm form,
      final PermissionChangeSpec spec,
      final ApplicationFormRecordView record,
      final Map<String, String> policy) {
    if (spec.organizationFieldId() == null) {
      return null;
    }
    requireReadable(form, spec.organizationFieldId(), policy);
    Object raw = record.values().get(spec.organizationFieldId());
    if (raw == null) {
      return null;
    }
    String id = raw.toString().trim();
    return id.isEmpty() || "***".equals(id) || id.length() > 64 ? null : id;
  }

  private static FormFieldDefinition requireReadable(
      final PublishedApplicationForm form,
      final String fieldId,
      final Map<String, String> policy) {
    var field =
        form.document().fields().stream()
            .filter(
                candidate ->
                    fieldId.equals(candidate.fieldId())
                        && candidate.storageMode() == FormStorageMode.STORED)
            .findFirst()
            .orElseThrow(
                () ->
                    FormApprovalMapping.invalid(
                        "Permission automation field does not exist or is not stored: "
                            + fieldId));
    if (!FormExecutionFields.readable(
        RecordPermissionModel.access(
            policy, form.physicalModelId(), field.fieldId(), field.storageCode()))) {
      throw accessDenied("Permission automation field is outside the current authorization");
    }
    return field;
  }

  private void cleanupOffboardedMemberDownstreams(
      final String tenantId, final String actorId, final String targetUserId) {
    if (attendanceAutomation != null) {
      try {
        attendanceAutomation.syncMember(
            new AttendanceMemberSyncCommand(
                tenantId, actorId, targetUserId, MemberSyncAction.REMOVE_FROM_ALL, null, null));
      } catch (RuntimeException ex) {
        LOG.warn("Offboarding attendance cleanup failed for user {}: {}", targetUserId, ex.getMessage());
      }
    }
    if (contactsSync != null) {
      try {
        contactsSync.clearMemberProfile(tenantId, targetUserId);
      } catch (RuntimeException ex) {
        LOG.warn("Offboarding contacts cleanup failed for user {}: {}", targetUserId, ex.getMessage());
      }
    }
    if (mobileDeviceControl != null) {
      try {
        mobileDeviceControl.deactivateUserDevices(targetUserId);
      } catch (RuntimeException ex) {
        LOG.warn("Offboarding mobile push cleanup failed for user {}: {}", targetUserId, ex.getMessage());
      }
    }
    if (sessionControl != null) {
      try {
        sessionControl.revokeAllUserSessions(targetUserId);
      } catch (RuntimeException ex) {
        LOG.warn("Offboarding session revocation failed for user {}: {}", targetUserId, ex.getMessage());
      }
    }
  }

  private static ApplicationFormException accessDenied(final String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED, message);
  }
}
