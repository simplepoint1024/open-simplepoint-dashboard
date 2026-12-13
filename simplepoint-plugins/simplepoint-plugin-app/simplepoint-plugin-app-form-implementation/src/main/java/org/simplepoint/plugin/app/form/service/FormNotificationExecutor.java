package org.simplepoint.plugin.app.form.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.NotificationSpec;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.TriggerKind;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.service.FormExecutionPlanJournal.Signal;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.plugin.notification.api.model.NotificationPriority;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.notification.api.vo.NotificationDeliveryCommand;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.stereotype.Component;

/** Validates, previews, and delivers tenant-scoped in-app notifications for execution plans. */
@Component
class FormNotificationExecutor {
  private static final Pattern TOKEN = Pattern.compile("\\{\\{([A-Za-z0-9_-]{1,64})}}");
  private static final Set<String> BUILTIN_TOKENS =
      Set.of("recordId", "formName", "pageName", "decision", "decidedAt");
  private static final int MAX_RECIPIENTS = 20;

  private final FormApprovalExecutionJournal executions;
  private final FormSubmissionHistory history;
  private final PublishedApplicationFormResolver forms;
  private final DnaInvocationContextFactory contexts;
  private final AuthorizationContextService authorization;
  private final @Nullable NotificationDeliveryService notifications;

  FormNotificationExecutor(
      FormApprovalExecutionJournal executions,
      FormSubmissionHistory history,
      PublishedApplicationFormResolver forms,
      DnaInvocationContextFactory contexts,
      AuthorizationContextService authorization,
      @Nullable NotificationDeliveryService notifications) {
    this.executions = executions;
    this.history = history;
    this.forms = forms;
    this.contexts = contexts;
    this.authorization = authorization;
    this.notifications = notifications;
  }

  static void validate(
      PublishedApplicationForm form, NotificationSpec spec, Map<String, String> policy) {
    if (spec.condition() != null) {
      FormDocumentValidator.validateRelationCondition(
          spec.condition(),
          form.document().fields().stream().filter(FormExecutionRules::conditionField).toList());
      for (String fieldId : FormExecutionRules.fieldIds(spec.condition())) {
        FormExecutionRuleService.requireReadableCondition(
            form.document().fields(), form.physicalModelId(), fieldId, policy);
      }
    }
    if (spec.recipientMode()
        == org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.NotificationRecipientMode
            .USER_FIELD) {
      var field = requireReadable(form, spec.userFieldId(), policy);
      if (field.type() != FormFieldType.STRING
          && field.type() != FormFieldType.TEXT
          && field.type() != FormFieldType.UUID) {
        throw FormApprovalMapping.invalid(
            "Notification recipient field must be a text or UUID field");
      }
    }
    validateTemplate(form, spec.titleTemplate(), policy);
    validateTemplate(form, spec.contentTemplate(), policy);
  }

  static Map<String, Object> preview(
      PublishedApplicationForm form,
      NotificationSpec spec,
      ApplicationFormRecordView record,
      Signal signal,
      String actorId,
      Map<String, String> policy) {
    var recipients = resolveRecipients(form, spec, record, actorId, policy);
    var title = render(spec.titleTemplate(), form, record, signal, policy, 200);
    var content = render(spec.contentTemplate(), form, record, signal, policy, 2000);
    var result = new LinkedHashMap<String, Object>();
    result.put("recipientMode", spec.recipientMode().name());
    result.put("recipients", recipients);
    result.put("priority", spec.effectivePriority());
    result.put("title", title);
    result.put("content", content);
    return Map.copyOf(result);
  }

  void execute(
      FormApprovalExecutionJournal.Work work,
      FormSubmissionJournal.Snapshot snapshot,
      NotificationSpec spec) {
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
      var recipients =
          resolveRecipients(form, spec, approved, accepted.dataAuthority().actorId(), policy);
      if (recipients.isEmpty()) {
        executions.skipped(work);
        return;
      }
      deliverAll(form, spec, approved, work.signal(), recipients, "app-form:" + work.id(), policy);
      executions.created(work, snapshot.record().id());
    }
  }

  boolean deliverForRecordEvent(
      PublishedApplicationForm form,
      NotificationSpec spec,
      ApplicationFormRecordView record,
      TriggerKind trigger,
      String actorId,
      String operationKey,
      Instant occurredAt,
      Map<String, String> policy) {
    return deliverForRecordEvent(
        form, spec, null, record, trigger, actorId, operationKey, occurredAt, policy);
  }

  boolean deliverForRecordEvent(
      PublishedApplicationForm form,
      NotificationSpec spec,
      @Nullable ApplicationFormRecordView beforeRecord,
      ApplicationFormRecordView record,
      TriggerKind trigger,
      String actorId,
      String operationKey,
      Instant occurredAt,
      Map<String, String> policy) {
    validate(form, spec, policy);
    if (!FormExecutionRules.matches(spec.condition(), form, record, policy)) {
      return false;
    }
    if (spec.effectiveOnTransitionOnly()
        && beforeRecord != null
        && spec.condition() != null
        && FormExecutionRules.matches(spec.condition(), form, beforeRecord, policy)) {
      return false;
    }
    var recipients = resolveRecipients(form, spec, record, actorId, policy);
    if (recipients.isEmpty()) {
      return false;
    }
    var signal = new Signal(operationKey, trigger, occurredAt, null, null);
    deliverAll(form, spec, record, signal, recipients, "app-form-rec:" + operationKey, policy);
    return true;
  }

  private void deliverAll(
      PublishedApplicationForm form,
      NotificationSpec spec,
      ApplicationFormRecordView record,
      Signal signal,
      List<String> recipients,
      String keyPrefix,
      Map<String, String> policy) {
    if (notifications == null) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
          "Notification delivery service is currently unavailable");
    }
    String title = render(spec.titleTemplate(), form, record, signal, policy, 200);
    String content = render(spec.contentTemplate(), form, record, signal, policy, 2000);
    NotificationPriority priority = NotificationPriority.valueOf(spec.effectivePriority());
    String linkUrl = "/app/runtime/" + form.applicationId() + "/" + form.pageId();
    for (String recipient : recipients) {
      notifications.deliver(
          new NotificationDeliveryCommand(
              "app-form",
              keyPrefix + ":" + recipient,
              recipient,
              title,
              content,
              linkUrl,
              priority,
              null,
              form.tenantId()));
    }
  }

  private static void validateTemplate(
      PublishedApplicationForm form, String template, Map<String, String> policy) {
    var matcher = TOKEN.matcher(template);
    while (matcher.find()) {
      String token = matcher.group(1);
      if (!BUILTIN_TOKENS.contains(token)) {
        requireReadable(form, token, policy);
      }
    }
  }

  static List<String> resolveRecipients(
      PublishedApplicationForm form,
      NotificationSpec spec,
      ApplicationFormRecordView record,
      String actorId,
      Map<String, String> policy) {
    return switch (spec.recipientMode()) {
      case SUBMITTER -> actorId == null || actorId.isBlank() ? List.of() : List.of(actorId.trim());
      case STATIC_USERS -> spec.userIds();
      case USER_FIELD -> {
        requireReadable(form, spec.userFieldId(), policy);
        var raw = record.values().get(spec.userFieldId());
        if (raw == null) {
          yield List.of();
        }
        var unique = new LinkedHashSet<String>();
        for (String item : raw.toString().split("[,;\\s]+")) {
          String trimmed = item.trim();
          if (!trimmed.isEmpty() && trimmed.length() <= 64) {
            unique.add(trimmed);
            if (unique.size() >= MAX_RECIPIENTS) {
              break;
            }
          }
        }
        yield List.copyOf(new ArrayList<>(unique));
      }
    };
  }

  static String render(
      String template,
      PublishedApplicationForm form,
      ApplicationFormRecordView record,
      Signal signal,
      Map<String, String> policy,
      int maxLength) {
    var matcher = TOKEN.matcher(template);
    var out = new StringBuilder();
    while (matcher.find()) {
      String token = matcher.group(1);
      String replacement = resolveToken(token, form, record, signal, policy);
      matcher.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(replacement));
    }
    matcher.appendTail(out);
    String rendered = out.toString().trim();
    if (rendered.length() > maxLength) {
      return rendered.substring(0, maxLength);
    }
    return rendered;
  }

  private static String resolveToken(
      String token,
      PublishedApplicationForm form,
      ApplicationFormRecordView record,
      Signal signal,
      Map<String, String> policy) {
    return switch (token) {
      case "recordId" -> record.id() == null ? "" : record.id();
      case "formName" -> form.formName() == null ? "" : form.formName();
      case "pageName" -> form.pageName() == null ? "" : form.pageName();
      case "decision" -> signal == null || signal.decision() == null ? "" : signal.decision().name();
      case "decidedAt" ->
          signal == null || signal.decidedAt() == null ? "" : signal.decidedAt().toString();
      default -> {
        requireReadable(form, token, policy);
        var value = record.values().get(token);
        yield value == null ? "" : value.toString();
      }
    };
  }

  private static FormFieldDefinition requireReadable(
      PublishedApplicationForm form, String fieldId, Map<String, String> policy) {
    var field = FormApprovalMapping.field(form.document().fields(), fieldId);
    if (!FormExecutionFields.readable(
        RecordPermissionModel.access(
            policy, form.physicalModelId(), field.fieldId(), field.storageCode()))) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "Notification field is outside the current authorization");
    }
    return field;
  }
}
