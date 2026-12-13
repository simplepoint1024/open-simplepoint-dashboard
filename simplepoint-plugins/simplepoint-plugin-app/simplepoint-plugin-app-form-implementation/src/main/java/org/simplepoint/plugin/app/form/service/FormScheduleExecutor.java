package org.simplepoint.plugin.app.form.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ScheduleAction;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ScheduleSource;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.ScheduleSpec;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.component.ScheduleRuleComponentContributor;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.plugin.scheduler.api.model.HolidayPolicy;
import org.simplepoint.plugin.scheduler.api.model.ScheduleMode;
import org.simplepoint.plugin.scheduler.api.model.ScheduleRuleSpec;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobHandlerType;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobUpsertRequest;
import org.simplepoint.plugin.scheduler.api.model.ScheduledJobView;
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Validates, previews, and executes scheduler orchestration steps in APP form execution plans.
 *
 * <p>Bridges approved/submitted APP form records into durable, tenant-scoped managed jobs in the
 * independent unified Scheduler Center via {@link SchedulerControlPort}.
 */
@Component
public class FormScheduleExecutor {

  public static final String SOURCE_MODULE = "app-form";
  private static final Pattern PLACEHOLDER =
      Pattern.compile("\\{\\{([A-Za-z0-9_-]{1,64})}}|\\{([A-Za-z0-9_-]{1,64})}");

  private final FormApprovalExecutionJournal executions;
  private final FormSubmissionHistory history;
  private final PublishedApplicationFormResolver forms;
  private final DnaInvocationContextFactory contexts;
  private final AuthorizationContextService authorization;
  private final Clock clock;
  private final @Nullable SchedulerControlPort scheduler;
  private final ObjectProvider<ApplicationFormRecordServiceImpl> recordsProvider;

  /** Creates the form schedule orchestration executor. */
  @Autowired
  public FormScheduleExecutor(
      final FormApprovalExecutionJournal executions,
      final FormSubmissionHistory history,
      final PublishedApplicationFormResolver forms,
      final DnaInvocationContextFactory contexts,
      final AuthorizationContextService authorization,
      final Clock clock,
      @Autowired(required = false) @Nullable final SchedulerControlPort scheduler,
      final ObjectProvider<ApplicationFormRecordServiceImpl> recordsProvider) {
    this.executions = executions;
    this.history = history;
    this.forms = forms;
    this.contexts = contexts;
    this.authorization = authorization;
    this.clock = clock;
    this.scheduler = scheduler;
    this.recordsProvider = recordsProvider;
  }

  /** Collects readable {@code field.schedule-rule} descriptors for execution plan authoring. */
  static List<FormExecutionRule.Field> readableScheduleRuleFields(
      final PublishedApplicationForm form, final Map<String, String> policy) {
    var componentTypes = FormExecutionFields.componentTypesByField(form.document());
    var result = new ArrayList<FormExecutionRule.Field>();
    for (var field : form.document().fields()) {
      if (field.type() != FormFieldType.JSON) {
        continue;
      }
      if (!ScheduleRuleComponentContributor.SCHEDULE_RULE_TYPE.equals(
          componentTypes.get(field.fieldId()))) {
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
              field, false, false, ScheduleRuleComponentContributor.SCHEDULE_RULE_TYPE));
    }
    return List.copyOf(result);
  }

  /** Validates a schedule step specification against the published form's readable fields. */
  void validate(
      final PublishedApplicationForm form,
      final ScheduleSpec spec,
      final Map<String, String> policy) {
    if (spec.condition() != null) {
      FormDocumentValidator.validateRelationCondition(
          spec.condition(),
          form.document().fields().stream().filter(FormExecutionRules::conditionField).toList());
      FormExecutionRules.fieldIds(spec.condition())
          .forEach(
              id ->
                  FormExecutionRuleService.requireReadableCondition(
                      form.document().fields(), form.physicalModelId(), id, policy));
    }
    if (spec.timeZone() != null && !spec.timeZone().isBlank()) {
      try {
        ZoneId.of(spec.timeZone().trim());
      } catch (RuntimeException error) {
        throw invalid("Invalid schedule timeZone: " + spec.timeZone());
      }
    }
    if (spec.action() == ScheduleAction.CANCEL) {
      return;
    }
    if (spec.scheduleSource() == ScheduleSource.DATETIME_FIELD) {
      var field = requireReadableField(form, spec.dateTimeFieldId(), policy);
      if (field.type() != FormFieldType.DATETIME && field.type() != FormFieldType.DATE) {
        throw invalid("Schedule dateTimeFieldId must reference a DATETIME or DATE field");
      }
    } else if (spec.scheduleSource() == ScheduleSource.SCHEDULE_RULE_FIELD) {
      var field = requireReadableField(form, spec.scheduleRuleFieldId(), policy);
      var types = FormExecutionFields.componentTypesByField(form.document());
      if (field.type() != FormFieldType.JSON
          || !ScheduleRuleComponentContributor.SCHEDULE_RULE_TYPE.equals(
              types.get(field.fieldId()))) {
        throw invalid("Schedule scheduleRuleFieldId must reference a field.schedule-rule field");
      }
    }
  }

  /** Dry-run preview for Workbench validation without mutating the scheduler database. */
  Map<String, Object> preview(
      final PublishedApplicationForm form,
      final ScheduleSpec spec,
      final ApplicationFormRecordView record,
      final String actorId,
      final Map<String, String> policy) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("action", spec.action().name());
    out.put("triggerKey", spec.triggerKey());
    out.put("businessKey", businessKey(form.pageId(), record.id(), spec.triggerKey()));
    if (spec.action() == ScheduleAction.CANCEL) {
      out.put("status", "WILL_CANCEL");
      return out;
    }
    out.put("jobName", renderJobName(spec, form, record));
    ScheduleRuleSpec rule = resolveRule(form, spec, record, policy);
    if (rule == null) {
      out.put("status", "SKIPPED_MISSING_SCHEDULE");
      return out;
    }
    out.put("schedule", rule);
    if (scheduler != null) {
      try {
        var preview = scheduler.previewSchedule(form.tenantId(), rule, 5);
        out.put("nextFireTimes", preview.nextFireTimes());
      } catch (RuntimeException error) {
        out.put("previewError", error.getMessage());
      }
    }
    out.put("status", "READY");
    return out;
  }

  /** Executes a schedule orchestration step inside the approval execution worker. */
  void execute(
      final FormApprovalExecutionJournal.Work work,
      final FormSubmissionJournal.Snapshot snapshot,
      final ScheduleSpec spec) {
    var source = snapshot.accepted().form();
    var current = FormSubmissionAuthorization.current(authorization, snapshot.accepted());
    try (var ignored = new FormSubmissionAuthorization(current, source.resourceCode())) {
      forms.requireRead(source);
      var form =
          forms.resolveVersion(
              source.applicationId(), source.pageId(), source.formId(), source.formVersion());
      var policy = contexts.forForm(form).fieldPermissions();
      var record = history.read(snapshot);
      boolean applied =
          applySchedule(
              form,
              spec,
              record,
              snapshot.view().id(),
              snapshot.accepted().dataAuthority().actorId(),
              policy);
      if (!applied) {
        executions.skipped(work);
        return;
      }
      executions.created(work, record.id());
    }
  }

  /** Executes a schedule orchestration step triggered by a record lifecycle or callback event. */
  boolean executeForRecordEvent(
      final PublishedApplicationForm form,
      final ScheduleSpec spec,
      final ApplicationFormRecordView record,
      final @Nullable String submissionId,
      final String actorId,
      final Map<String, String> sourcePolicy) {
    return applySchedule(form, spec, record, submissionId, actorId, sourcePolicy);
  }

  /** Lists managed scheduled jobs attached to one authorized business record. */
  public List<ScheduledJobView> listForRecord(
      final String applicationId, final String pageId, final String recordId) {
    var form = forms.resolve(applicationId, pageId);
    forms.requireRead(form);
    var recordService = recordsProvider.getIfAvailable();
    if (recordService != null) {
      // Enforces row-level data scope and record visibility before exposing attached jobs.
      recordService.get(form, recordId);
    }
    if (scheduler == null) {
      return List.of();
    }
    return scheduler.listManagedJobs(form.tenantId(), SOURCE_MODULE, recordId);
  }

  private boolean applySchedule(
      final PublishedApplicationForm form,
      final ScheduleSpec spec,
      final ApplicationFormRecordView record,
      final @Nullable String submissionId,
      final String actorId,
      final Map<String, String> policy) {
    if (!FormExecutionRules.matches(spec.condition(), form, record, policy)) {
      return false;
    }
    if (scheduler == null) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RUNTIME_UNAVAILABLE, "Unified scheduler service is unavailable");
    }
    String key = businessKey(form.pageId(), record.id(), spec.triggerKey());
    if (spec.action() == ScheduleAction.CANCEL) {
      scheduler.cancelManagedJob(form.tenantId(), SOURCE_MODULE, key, actorId);
      return true;
    }
    ScheduleRuleSpec rule = resolveRule(form, spec, record, policy);
    if (rule == null) {
      return false;
    }
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("applicationId", form.applicationId());
    payload.put("pageId", form.pageId());
    payload.put("formId", form.formId());
    payload.put("formVersion", form.formVersion());
    payload.put("recordId", record.id());
    if (submissionId != null && !submissionId.isBlank()) {
      payload.put("submissionId", submissionId);
    }
    payload.put("triggerKey", spec.triggerKey());
    payload.put("callbackKind", "RECORD_STEP");
    payload.put("actorId", actorId);

    String jobName = renderJobName(spec, form, record);
    String description =
        "表单自动编排定时任务 (page=" + form.pageId() + ", trigger=" + spec.triggerKey() + ")";
    scheduler.upsertManagedJob(
        new ScheduledJobUpsertRequest(
            form.tenantId(),
            SOURCE_MODULE,
            key,
            record.id(),
            jobName,
            description,
            ScheduledJobHandlerType.APP_FORM_CALLBACK,
            payload,
            rule,
            3,
            30,
            actorId));
    return true;
  }

  private @Nullable ScheduleRuleSpec resolveRule(
      final PublishedApplicationForm form,
      final ScheduleSpec spec,
      final ApplicationFormRecordView record,
      final Map<String, String> policy) {
    String tz =
        spec.timeZone() == null || spec.timeZone().isBlank()
            ? ScheduleRuleComponentContributor.DEFAULT_TIME_ZONE
            : spec.timeZone().trim();
    ZoneId zone = ZoneId.of(tz);
    HolidayPolicy holidayPolicy =
        spec.holidayPolicy() == null || spec.holidayPolicy().isBlank()
            ? HolidayPolicy.RUN
            : HolidayPolicy.valueOf(spec.holidayPolicy().trim().toUpperCase());
    String calendarCode =
        spec.calendarCode() == null || spec.calendarCode().isBlank()
            ? null
            : spec.calendarCode().trim();

    return switch (spec.scheduleSource()) {
      case DATETIME_FIELD -> {
        requireReadableField(form, spec.dateTimeFieldId(), policy);
        Object raw = record.values().get(spec.dateTimeFieldId());
        Instant fireAt = parseInstant(raw, zone);
        if (fireAt == null) {
          yield null;
        }
        yield new ScheduleRuleSpec(
            ScheduleMode.ONCE, fireAt, null, null, tz, calendarCode, holidayPolicy, null, null);
      }
      case SCHEDULE_RULE_FIELD -> {
        requireReadableField(form, spec.scheduleRuleFieldId(), policy);
        Object raw = record.values().get(spec.scheduleRuleFieldId());
        yield FormComponentValues.parseScheduleRule(raw);
      }
      case RELATIVE_DELAY -> {
        Instant fireAt = clock.instant().plusSeconds(spec.delaySeconds());
        yield new ScheduleRuleSpec(
            ScheduleMode.ONCE, fireAt, null, null, tz, calendarCode, holidayPolicy, null, null);
      }
      case STATIC_CRON ->
          new ScheduleRuleSpec(
              ScheduleMode.CRON,
              null,
              spec.cronExpression().trim(),
              null,
              tz,
              calendarCode,
              holidayPolicy,
              null,
              null);
    };
  }

  private static @Nullable Instant parseInstant(final @Nullable Object raw, final ZoneId zone) {
    if (raw == null) {
      return null;
    }
    if (raw instanceof Instant instant) {
      return instant;
    }
    String text = raw.toString().trim();
    if (text.isEmpty() || "***".equals(text)) {
      return null;
    }
    try {
      return Instant.parse(text);
    } catch (DateTimeParseException ignored) {
      // Fall through to OffsetDateTime / LocalDateTime / LocalDate.
    }
    try {
      return OffsetDateTime.parse(text).toInstant();
    } catch (DateTimeParseException ignored) {
      // Fall through.
    }
    try {
      return LocalDateTime.parse(text.replace(' ', 'T')).atZone(zone).toInstant();
    } catch (DateTimeParseException ignored) {
      // Fall through.
    }
    try {
      return LocalDate.parse(text).atStartOfDay(zone).toInstant();
    } catch (DateTimeParseException error) {
      throw invalid("Cannot parse schedule datetime value: " + text);
    }
  }

  private static String renderJobName(
      final ScheduleSpec spec,
      final PublishedApplicationForm form,
      final ApplicationFormRecordView record) {
    String template = spec.jobNameTemplate();
    if (template == null || template.isBlank()) {
      String base = form.pageId() + " · " + spec.triggerKey();
      return base.length() <= 160 ? base : base.substring(0, 160);
    }
    Matcher matcher = PLACEHOLDER.matcher(template);
    StringBuilder out = new StringBuilder();
    while (matcher.find()) {
      String key = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
      Object val = record.values().get(key);
      String replacement = val == null ? "" : val.toString();
      matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
    }
    matcher.appendTail(out);
    String rendered = out.toString().trim();
    if (rendered.isEmpty()) {
      rendered = spec.triggerKey();
    }
    return rendered.length() <= 160 ? rendered : rendered.substring(0, 160);
  }

  private static FormFieldDefinition requireReadableField(
      final PublishedApplicationForm form, final String fieldId, final Map<String, String> policy) {
    var field =
        form.document().fields().stream()
            .filter(candidate -> candidate.fieldId().equals(fieldId))
            .findFirst()
            .orElseThrow(() -> invalid("Referenced schedule field does not exist: " + fieldId));
    String access =
        RecordPermissionModel.access(
            policy, form.physicalModelId(), field.fieldId(), field.storageCode());
    if (!FormExecutionFields.readable(access)) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "Referenced schedule field is outside the current authorization: " + fieldId);
    }
    return field;
  }

  static String businessKey(final String pageId, final String recordId, final String triggerKey) {
    String raw = pageId + ":" + recordId + ":" + triggerKey;
    return raw.length() <= 160 ? raw : raw.substring(0, 160);
  }

  /** Cancels all active/paused managed scheduled jobs owned by a deleted record (fail-safe). */
  int cancelJobsForRecord(
      final String tenantId, final String recordId, final @Nullable String actorId) {
    if (scheduler == null
        || tenantId == null
        || tenantId.isBlank()
        || recordId == null
        || recordId.isBlank()) {
      return 0;
    }
    try {
      return scheduler.cancelManagedJobsByRecord(tenantId, SOURCE_MODULE, recordId, actorId);
    } catch (RuntimeException warning) {
      org.slf4j.LoggerFactory.getLogger(FormScheduleExecutor.class)
          .warn(
              "Failed to cancel scheduled jobs for deleted record {}: {}",
              recordId,
              warning.getMessage());
      return 0;
    }
  }

  /** Cancels all active/paused managed scheduled jobs owned by an offlined page (fail-safe). */
  int cancelJobsForPage(
      final String tenantId, final String pageId, final @Nullable String actorId) {
    if (scheduler == null
        || tenantId == null
        || tenantId.isBlank()
        || pageId == null
        || pageId.isBlank()) {
      return 0;
    }
    try {
      return scheduler.cancelManagedJobsByBusinessKeyPrefix(
          tenantId, SOURCE_MODULE, pageId + ":", actorId);
    } catch (RuntimeException warning) {
      org.slf4j.LoggerFactory.getLogger(FormScheduleExecutor.class)
          .warn(
              "Failed to cancel scheduled jobs for offlined page {}: {}",
              pageId,
              warning.getMessage());
      return 0;
    }
  }

  private static ApplicationFormException invalid(final String message) {
    return FormApprovalMapping.invalid(message);
  }
}
