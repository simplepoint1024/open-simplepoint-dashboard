package org.simplepoint.plugin.app.form.service;

import java.util.Map;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Action;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.PreviewApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.SubmitApplicationFormCommand;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels.Channel;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Reauthorizes each command and uses the same durable operations as the generated form page. */
@Service
@ConditionalOnProperty(prefix = "simplepoint.events", name = "enabled", havingValue = "true")
public class FormExternalInvocationWorker {
  private static final org.slf4j.Logger LOG =
      org.slf4j.LoggerFactory.getLogger(FormExternalInvocationWorker.class);
  private final FormExternalInvocationJournal journal;
  private final FormEventSubscriptionStore grants;
  private final FormIntegrationChannels channels;
  private final AuthorizationContextService authorization;
  private final PublishedApplicationFormResolver forms;
  private final DnaInvocationContextFactory contexts;
  private final ApplicationFormRecordServiceImpl records;
  private final ApplicationFormSubmissionService submissions;

  /** Creates the external invocation worker. */
  public FormExternalInvocationWorker(
      FormExternalInvocationJournal journal,
      FormEventSubscriptionStore grants,
      FormIntegrationChannels channels,
      AuthorizationContextService authorization,
      PublishedApplicationFormResolver forms,
      DnaInvocationContextFactory contexts,
      ApplicationFormRecordServiceImpl records,
      ApplicationFormSubmissionService submissions) {
    this.journal = journal;
    this.grants = grants;
    this.channels = channels;
    this.authorization = authorization;
    this.forms = forms;
    this.contexts = contexts;
    this.records = records;
    this.submissions = submissions;
  }

  /** Claims and executes due external form invocations. */
  @Scheduled(
      scheduler = "formApprovalScheduler",
      fixedDelayString = "${simplepoint.app.form.integration.delay:2s}")
  public void dispatch() {
    for (String id : journal.due()) {
      var work = journal.claim(id);
      if (work != null) {
        execute(work);
      }
    }
  }

  private void execute(FormExternalInvocationJournal.Work work) {
    Channel channel =
        channels
            .producer(work.producer())
            .filter(
                item ->
                    item.tenantId().equals(work.tenant()) && item.clientId().equals(work.client()))
            .orElse(null);
    try {
      if (channel == null) {
        throw FormEventSubscriptionStore.denied();
      }
      var grant = grants.findInbound(channel, work.grant(), work.revision(), work.page());
      if (grant == null || grant.authority().inbound().invocation() == null) {
        throw FormEventSubscriptionStore.denied();
      }
      var authority = grant.authority();
      var invocation = authority.inbound().invocation();
      var current =
          FormSubmissionAuthorization.current(
              authorization, work.tenant(), authority.actor(), authority.role());
      if (!FormEventIntegrationService.tenantManager(current)) {
        throw FormEventSubscriptionStore.denied();
      }
      try (var ignored = new FormSubmissionAuthorization(current, null)) {
        var form = forms.resolve(grant.application(), grant.page());
        if (!grant.form().equals(form.formId()) || grant.version() != form.formVersion()) {
          throw FormEventSubscriptionStore.denied();
        }
        try (var scoped = new FormSubmissionAuthorization(current, form.resourceCode())) {
          boolean submit = invocation.action() == Action.SUBMIT;
          forms.requireAction(form, submit ? "process.start" : "records.create");
          var value = work.command().values();
          var runtime = new ApplicationFormRuntimeIdentity(form.formId(), form.formVersion());
          if (authority.condition() != null || !submit) {
            var prospective =
                records.preview(
                    form,
                    new PreviewApplicationFormRecordCommand(
                        runtime,
                        null,
                        null,
                        submit ? FormRecordState.SUBMITTED : FormRecordState.DRAFT,
                        value));
            if (authority.condition() != null) {
              FormExternalInvocationInput.requireScope(
                  authority.condition(),
                  form,
                  prospective.values(),
                  contexts.forWrite(form).fieldPermissions());
            }
          }
          if (!journal.markStarted(work, channel)) {
            return;
          }
          String key = "external:" + work.id();
          if (submit) {
            var view =
                submissions.submit(
                    form.applicationId(),
                    form.pageId(),
                    new SubmitApplicationFormCommand(
                        runtime,
                        key,
                        null,
                        null,
                        invocation.definitionId(),
                        invocation.definitionVersion(),
                        null,
                        work.command().title(),
                        value,
                        Map.of(),
                        null));
            journal.complete(work, channel, "ACCEPTED", view.id());
          } else {
            var view =
                records.captureCreate(
                    form,
                    new CreateApplicationFormRecordCommand(
                        runtime, key, FormRecordState.DRAFT, value));
            journal.complete(work, channel, "CREATED", view.id());
          }
        }
      }
    } catch (RuntimeException failure) {
      var code =
          failure instanceof ApplicationFormException domain
              ? domain.errorCode()
              : ApplicationFormErrorCode.RUNTIME_UNAVAILABLE;
      LOG.warn("External form invocation deferred: id={}, code={}", work.id(), code);
      boolean definite =
          switch (code) {
            case RECORD_INVALID,
                RESOURCE_ACCESS_DENIED,
                RECORD_NOT_FOUND,
                PAGE_NOT_PUBLISHED,
                RECORD_OPERATION_REJECTED,
                RECORD_REFERENCE_CONFLICT,
                RECORD_CONFLICT,
                FORM_NOT_FOUND,
                PAGE_NOT_FOUND,
                VERSION_NOT_FOUND,
                PAGE_BINDING_CONFLICT ->
                true;
            default -> false;
          };
      journal.failed(work, channel, code.name(), definite);
    }
  }
}
