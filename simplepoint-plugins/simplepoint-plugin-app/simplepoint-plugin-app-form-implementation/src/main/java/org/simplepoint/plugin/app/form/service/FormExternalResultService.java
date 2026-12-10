package org.simplepoint.plugin.app.form.service;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.simplepoint.events.api.EventDispatchPolicy;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventPublication;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.event.FormExternalActionEvents;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Kind;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels.Channel;
import org.simplepoint.plugin.app.form.service.FormApprovalExecutionJournal.ExternalExpectation;
import org.simplepoint.plugin.app.form.service.FormEventSubscriptionStore.BoundGrant;
import org.simplepoint.plugin.app.form.service.FormEventSubscriptionStore.Delivery;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.stereotype.Service;

/** Dispatches external approval actions and serves their authorized, immutable input. */
@Service
public class FormExternalResultService implements EventDispatchPolicy {
  private final FormIntegrationChannels channels;
  private final FormEventSubscriptionStore grants;
  private final FormEventIntegrationService integration;
  private final FormApprovalExecutionJournal executions;
  private final FormExternalInvocationJournal invocations;
  private final PublishedApplicationFormResolver forms;
  private final FormSubmissionHistory history;
  private final DnaInvocationContextFactory contexts;
  private final AuthorizationContextService authorization;
  private final FormSubmissionCodec codec;
  private final Clock clock;
  private final FormExecutionPlanJournal plans;

  /** Creates the external result dispatch and callback service. */
  public FormExternalResultService(
      FormIntegrationChannels channels,
      FormEventSubscriptionStore grants,
      FormEventIntegrationService integration,
      FormApprovalExecutionJournal executions,
      PublishedApplicationFormResolver forms,
      FormSubmissionHistory history,
      DnaInvocationContextFactory contexts,
      AuthorizationContextService authorization,
      FormSubmissionCodec codec,
      Clock clock,
      FormExecutionPlanJournal plans,
      FormExternalInvocationJournal invocations) {
    this.channels = channels;
    this.grants = grants;
    this.integration = integration;
    this.executions = executions;
    this.invocations = invocations;
    this.forms = forms;
    this.history = history;
    this.contexts = contexts;
    this.authorization = authorization;
    this.codec = codec;
    this.clock = clock;
    this.plans = plans;
  }

  List<String> clients(PublishedApplicationFormResolver.PublishedApplicationForm form) {
    return grants.externalResultClients(
        form,
        channels.channels().stream()
            .filter(
                channel ->
                    channel.externalProducer() != null
                        && form.tenantId().equals(channel.tenantId()))
            .map(Channel::clientId)
            .toList());
  }

  BoundGrant grant(PublishedApplicationFormResolver.PublishedApplicationForm form, String client) {
    return grants.forExternalResult(form, channel(form.tenantId(), client));
  }

  void request(FormApprovalExecutionJournal.Work work, FormSubmissionJournal.Snapshot snapshot) {
    var accepted = snapshot.accepted();
    var source = accepted.form();
    var actor = FormSubmissionAuthorization.current(authorization, accepted);
    try (var ignored = new FormSubmissionAuthorization(actor, source.resourceCode())) {
      forms.requireRead(source);
      forms.resolveVersion(
          source.applicationId(), source.pageId(), source.formId(), source.formVersion());
      if (accepted.executionCondition() != null
          && !FormExecutionRules.matches(
              accepted.executionCondition(),
              source,
              history.read(snapshot),
              contexts.forForm(source).fieldPermissions())) {
        executions.skipped(work);
        return;
      }
    }
    var channel = channel(work.tenant(), accepted.externalClient());
    var grant = grants.forExternalResult(source, channel);
    String digest = codec.fingerprint(project(channel, grant, work.submission(), work.id()));
    var expected =
        new ExternalExpectation(
            source.pageId(),
            grant.id(),
            grant.revision(),
            channel.clientId(),
            channel.externalProducer(),
            digest);
    executions.dispatchExternal(
        work,
        expected,
        FormExternalActionEvents.requested(
            work.tenant(),
            source.pageId(),
            grant.revision(),
            work.id(),
            work.submission(),
            channel.audience(),
            digest,
            clock.instant()));
  }

  /** Returns the authorized immutable input payload for an external action request. */
  public Map<String, Object> input(String id) {
    var channel = integration.caller();
    if (!FormExternalActionEvents.digest(id)) {
      throw FormEventSubscriptionStore.denied();
    }
    var request = executions.externalRequest(channel.tenantId(), id);
    var expected = request == null ? null : request.expectation();
    if (expected == null
        || !expected.client().equals(channel.clientId())
        || !expected.producer().equals(channel.externalProducer())) {
      throw FormEventSubscriptionStore.denied();
    }
    var grant = current(channel, expected);
    var data = project(channel, grant, request.submission(), id);
    if (!expected.fingerprint().equals(codec.fingerprint(data))
        || !request.equals(executions.externalRequest(channel.tenantId(), id))) {
      throw FormEventSubscriptionStore.denied();
    }
    current(channel, expected);
    return data;
  }

  private BoundGrant current(Channel channel, ExternalExpectation expected) {
    var grant = grants.findInbound(channel, expected.grant(), expected.revision(), expected.page());
    if (grant == null || !grant.authority().inbound().acceptsResults()) {
      throw FormEventSubscriptionStore.denied();
    }
    return grant;
  }

  private Map<String, Object> project(
      Channel channel, BoundGrant grant, String submission, String id) {
    var input =
        integration.project(
            channel,
            new Delivery(
                id,
                submission,
                grant.application(),
                grant.page(),
                grant.form(),
                grant.version(),
                grant.authority(),
                grant.authority().allowed(),
                Kind.APPROVED,
                null));
    var outputs = plans.externalOutputTypes(channel.tenantId(), id);
    if (outputs.isEmpty()) {
      return input;
    }
    var described = new java.util.LinkedHashMap<String, Object>(input);
    described.put("expectedOutputs", outputs);
    return java.util.Collections.unmodifiableMap(described);
  }

  void report(Channel channel, EventMessage event, FormExternalActionEvents.Report report) {
    executions.externalResult(event, report, grants, channel);
  }

  @Override
  public EventPublication publication() {
    return FormExternalActionEvents.DELIVERY;
  }

  @Override
  public EventMessage prepare(EventMessage event, Predicate<EventMessage> fits) {
    if (!publication().accepts(event)
        || !"app".equals(event.producer())
        || event.audience() == null) {
      throw new IllegalArgumentException("Invalid external action delivery");
    }
    var channel =
        channels.channels().stream()
            .filter(
                item ->
                    item.externalProducer() != null
                        && item.tenantId().equals(event.tenantId())
                        && item.audience().equals(event.audience()))
            .findFirst()
            .orElse(null);
    if (channel == null) {
      return null;
    }
    return switch (event.payload().path("kind").asText()) {
      case "ACTION_REQUESTED" -> prepareRequest(channel, event);
      case "INVOCATION_RECEIPT", "INVOCATION_ATTENTION" ->
          invocations.receiptFor(channel, event) ? event : null;
      case "RESULT_RECEIPT" -> executions.externalReceiptFor(channel, event) ? event : null;
      default -> null;
    };
  }

  private EventMessage prepareRequest(Channel channel, EventMessage event) {
    var request = executions.externalRequest(channel.tenantId(), event.operationId());
    if (request == null) {
      return null;
    }
    var expected = request.expectation();
    var grant = grants.findInbound(channel, expected.grant(), expected.revision(), expected.page());
    if (grant == null
        || !grant.authority().inbound().acceptsResults()
        || !expected.addresses(channel, event)
        || !request.submission().equals(event.correlationId())
        || !expected.fingerprint().equals(event.payload().path("inputFingerprint").asText())) {
      return null;
    }
    try {
      return expected
              .fingerprint()
              .equals(
                  codec.fingerprint(
                      project(channel, grant, request.submission(), event.operationId())))
          ? event
          : null;
    } catch (ApplicationFormException failure) {
      return switch (failure.errorCode()) {
        case RESOURCE_ACCESS_DENIED,
            RECORD_NOT_FOUND,
            FORM_NOT_FOUND,
            PAGE_NOT_FOUND,
            PAGE_NOT_PUBLISHED,
            PAGE_BINDING_CONFLICT,
            VERSION_NOT_FOUND ->
            null;
        default -> throw failure;
      };
    }
  }

  private Channel channel(String tenant, String client) {
    return channels
        .client(client)
        .filter(item -> tenant.equals(item.tenantId()) && item.externalProducer() != null)
        .orElseThrow(FormEventSubscriptionStore::denied);
  }
}
