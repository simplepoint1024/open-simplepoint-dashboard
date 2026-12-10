package org.simplepoint.plugin.app.form.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.security.ServiceClientIdentity;
import org.simplepoint.events.api.EventDispatchPolicy;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventPublication;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.event.FormIntegrationEvents;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Mode;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.View;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels.Channel;
import org.simplepoint.plugin.app.form.service.FormEventSubscriptionStore.Authority;
import org.simplepoint.plugin.app.form.service.FormEventSubscriptionStore.Delivery;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * Applies current row and field authority for browser grants, delivery, replay and snapshot reads.
 */
@Service
public class FormEventIntegrationService implements EventDispatchPolicy {
  private final FormIntegrationChannels channels;
  private final FormEventSubscriptionStore store;
  private final PublishedApplicationFormResolver forms;
  private final DnaInvocationContextFactory contexts;
  private final AuthorizationContextService authorization;
  private final FormSubmissionJournal submissions;
  private final FormSubmissionHistory history;
  private final FormWorkflowGateway workflow;
  private final FormSubmissionCodec codec;
  private final ObjectMapper mapper;
  private final FormExternalInvocationJournal invocations;

  /** Creates the form event integration service. */
  public FormEventIntegrationService(
      FormIntegrationChannels channels,
      FormEventSubscriptionStore store,
      PublishedApplicationFormResolver forms,
      DnaInvocationContextFactory contexts,
      AuthorizationContextService authorization,
      FormSubmissionJournal submissions,
      FormSubmissionHistory history,
      FormSubmissionCodec codec,
      ObjectMapper mapper,
      FormWorkflowGateway workflow,
      FormExternalInvocationJournal invocations) {
    this.channels = channels;
    this.store = store;
    this.forms = forms;
    this.contexts = contexts;
    this.authorization = authorization;
    this.submissions = submissions;
    this.history = history;
    this.codec = codec;
    this.mapper = mapper;
    this.workflow = workflow;
    this.invocations = invocations;
  }

  /** Returns subscription management state and inbound progress for the page. */
  public FormEventSubscription.ManagementPage management(String app, String page) {
    var form = managedForm(app, page);
    var registered =
        store.management(
            form,
            channels.channels().stream()
                .filter(channel -> channel.tenantId().equals(form.tenantId()))
                .toList());
    var fields =
        FormExecutionFields.project(
            form, contexts.forForm(form).fieldPermissions(), forms.capabilities(form), true);
    var inbound =
        invocations.progress(
            form.tenantId(),
            form.pageId(),
            registered.stream()
                .filter(FormEventSubscription.Management::supportsInbound)
                .map(FormEventSubscription.Management::clientId)
                .toList());
    return new FormEventSubscription.ManagementPage(
        new ApplicationFormRuntimeIdentity(form.formId(), form.formVersion()),
        fields,
        registered,
        inbound);
  }

  /** Returns historical subscription grants for prior versions of the page. */
  public FormEventSubscription.HistoryPage history(String app, String page, int number, int size) {
    return store.history(managedForm(app, page), number, size);
  }

  /** Revokes a historical subscription grant for a prior version of the page. */
  public void revokeHistorical(String app, String page, String grantId, long revision) {
    store.revokeHistorical(managedForm(app, page), id(grantId), revision);
  }

  private PublishedApplicationForm managedForm(String app, String page) {
    if (!tenantManager(AuthorizationContextHolder.getContext())) {
      throw denied();
    }
    return forms.resolve(app, page);
  }

  /** Grants an installed client a field and record ceiling for the active form version. */
  public View grant(String app, String page, FormEventSubscription.Grant request) {
    var actor = AuthorizationContextHolder.getContext();
    if (!tenantManager(actor) || request == null || request.clientId() == null) {
      throw denied();
    }
    var form = forms.resolve(app, page);
    ApplicationFormRuntimeIdentity.requireCurrent(
        request.runtime(), form.formId(), form.formVersion());
    var channel =
        channels
            .client(request.clientId())
            .filter(candidate -> candidate.tenantId().equals(form.tenantId()))
            .orElseThrow(FormEventIntegrationService::denied);
    var allowed = request.allowed();
    var inbound = request.inbound();
    if (allowed == null && inbound == null) {
      return store.grant(form, channel, request.expectedRevision(), null);
    }
    var context = contexts.forForm(form);
    var policy = context.fieldPermissions();
    if (allowed != null) {
      requireFields(form.document().fields(), form.physicalModelId(), policy, allowed.fields());
      allowed
          .details()
          .forEach(
              (id, fields) -> {
                var detail = FormApprovalMapping.detail(form, id);
                requireFields(
                    detail.fields(),
                    FormDetailRecordCoordinator.reference(form, id).physicalModelId(),
                    policy,
                    fields);
              });
    }
    if (inbound != null) {
      if (channel.externalProducer() == null
          || inbound.acceptsResults()
              && (allowed == null
                  || !allowed.events().contains(FormEventSubscription.Kind.APPROVED))) {
        throw denied();
      }
      var invocation = inbound.invocation();
      if (invocation != null) {
        forms.requireAction(form, "records.create");
        invocation
            .fields()
            .values()
            .forEach(
                id ->
                    FormExecutionRuleService.requireWritable(
                        form.document().fields(), form.physicalModelId(), id, policy));
        invocation
            .details()
            .values()
            .forEach(
                mapping -> {
                  var detail = FormApprovalMapping.detail(form, mapping.detailId());
                  var model =
                      FormDetailRecordCoordinator.reference(form, mapping.detailId())
                          .physicalModelId();
                  mapping
                      .fields()
                      .values()
                      .forEach(
                          id ->
                              FormExecutionRuleService.requireWritable(
                                  detail.fields(), model, id, policy));
                });
        if (invocation.action() == FormEventSubscription.Action.SUBMIT) {
          forms.requireAction(form, "process.start");
          var definition =
              workflow.startForm(
                  FormSubmissionAuthorization.workflowContext(),
                  invocation.definitionId(),
                  invocation.definitionVersion());
          FormSubmissionMapping.requireBinding(form, definition, context);
        }
      }
    }
    if (request.recordScope() != null) {
      FormDocumentValidator.validateRelationCondition(
          request.recordScope(),
          form.document().fields().stream().filter(FormExecutionRules::storedScalar).toList());
      for (String id : FormExecutionRules.fieldIds(request.recordScope())) {
        var field = FormApprovalMapping.field(form.document().fields(), id);
        String access =
            RecordPermissionModel.access(policy, form.physicalModelId(), id, field.storageCode());
        if (!FormExecutionFields.readable(access)) {
          throw denied();
        }
      }
    }
    return store.grant(
        form,
        channel,
        request.expectedRevision(),
        new Authority(
            actor.getUserId(),
            actor.getAttribute("X-Role-Id"),
            allowed,
            request.recordScope(),
            inbound));
  }

  /** Lists only the authenticating service's rights and current selections. */
  public FormEventSubscription.Catalog catalog(String after, int limit) {
    if (limit < 1 || limit > 100) {
      throw FormApprovalMapping.invalid("Invalid subscription page size");
    }
    return new FormEventSubscription.Catalog(
        store.catalog(caller(), after == null ? null : id(after), limit));
  }

  /** Updates the authenticated service's event selection for a subscription. */
  public View select(String subscription, FormEventSubscription.Change request) {
    if (request == null) {
      throw FormApprovalMapping.invalid("Subscription change is required");
    }
    return store.select(
        caller(), id(subscription), request.expectedRevision(), request.selection());
  }

  /** Returns the authorized record snapshot for a recorded event delivery. */
  public Map<String, Object> snapshot(String id) {
    var channel = caller();
    var delivery = store.load(channel, id(id), null);
    var result = project(channel, delivery);
    store.load(channel, delivery.id(), null);
    return result;
  }

  @Override
  public EventPublication publication() {
    return FormIntegrationEvents.DELIVERY;
  }

  @Override
  public EventMessage prepare(EventMessage event, Predicate<EventMessage> fits) {
    if (!publication().accepts(event)
        || !"app".equals(event.producer())
        || event.audience() == null) {
      throw new IllegalArgumentException("Invalid targeted form delivery event");
    }
    var channel =
        channels.channels().stream()
            .filter(
                candidate ->
                    candidate.audience().equals(event.audience())
                        && candidate.tenantId().equals(event.tenantId()))
            .findFirst()
            .orElse(null);
    if (channel == null) {
      store.suppressed(event);
      return null;
    }
    try {
      var delivery = store.load(channel, id(event.operationId()), event);
      var data = project(channel, delivery);
      EventMessage outgoing = event;
      Mode mode = Mode.REFERENCE;
      if (delivery.selection().mode() == Mode.INLINE && delivery.wireMode() != Mode.REFERENCE) {
        var payload = (ObjectNode) event.payload();
        payload.put("mode", "INLINE");
        payload.set("data", mapper.valueToTree(data));
        var inline = event.withPayload(payload);
        if (fits.test(inline)) {
          outgoing = inline;
          mode = Mode.INLINE;
        }
      }
      String fingerprint = codec.fingerprint(outgoing.payload());
      return store.pin(channel, delivery.id(), mode, fingerprint) ? outgoing : null;
    } catch (ApplicationFormException denied) {
      switch (denied.errorCode()) {
        case RESOURCE_ACCESS_DENIED,
            RECORD_NOT_FOUND,
            FORM_NOT_FOUND,
            PAGE_NOT_FOUND,
            PAGE_NOT_PUBLISHED,
            PAGE_BINDING_CONFLICT,
            VERSION_NOT_FOUND -> {
          store.suppressed(event);
          return null;
        }
        default -> throw denied;
      }
    }
  }

  @Override
  public void confirmed(EventMessage event) {
    store.confirmed(event);
  }

  Map<String, Object> project(Channel channel, Delivery delivery) {
    var snapshot = submissions.snapshot(delivery.submission(), channel.tenantId());
    var form = snapshot.accepted().form();
    if (!delivery.application().equals(form.applicationId())
        || !delivery.page().equals(form.pageId())
        || !delivery.form().equals(form.formId())
        || delivery.version() != form.formVersion()) {
      throw denied();
    }
    var guard = delivery.authority();
    var current =
        FormSubmissionAuthorization.current(
            authorization, channel.tenantId(), guard.actor(), guard.role());
    if (!tenantManager(current)) {
      throw denied();
    }
    try (var ignored = new FormSubmissionAuthorization(current, form.resourceCode())) {
      forms.requireRead(form);
      forms.resolveVersion(form.applicationId(), form.pageId(), form.formId(), form.formVersion());
      var snapshotData = history.read(snapshot);
      var policy = contexts.forForm(form).fieldPermissions();
      if (!FormExecutionRules.matches(guard.condition(), form, snapshotData, policy)) {
        throw denied();
      }
      var result = new LinkedHashMap<String, Object>();
      result.put("formId", form.formId());
      result.put("recordId", snapshotData.id());
      result.put("recordVersion", snapshotData.version());
      result.put("event", delivery.kind().name());
      result.put(
          "fields",
          fields(
              form.document().fields(),
              form.physicalModelId(),
              snapshotData.values(),
              policy,
              delivery.selection().fields()));
      var projected = new LinkedHashMap<String, Object>();
      delivery
          .selection()
          .details()
          .forEach(
              (id, selected) -> {
                var detail = FormApprovalMapping.detail(form, id);
                String model = FormDetailRecordCoordinator.reference(form, id).physicalModelId();
                var rows = new ArrayList<Map<String, Object>>();
                for (var row :
                    FormDetailRecordCoordinator.parseRows(
                        snapshotData.values().getOrDefault(id, List.of()))) {
                  if (row.id() != null) {
                    rows.add(
                        Map.of(
                            "rowId",
                            row.id(),
                            "fields",
                            fields(detail.fields(), model, row.values(), policy, selected)));
                  }
                }
                projected.put(id, rows);
              });
      if (!projected.isEmpty()) {
        result.put("details", projected);
      }
      return result;
    }
  }

  private static Map<String, Object> fields(
      List<FormFieldDefinition> fields,
      String model,
      Map<String, Object> source,
      Map<String, String> policy,
      java.util.Set<String> selected) {
    var result = new LinkedHashMap<String, Object>();
    for (var field : fields) {
      String id = field.fieldId();
      if (!selected.contains(id) || !source.containsKey(id)) {
        continue;
      }
      String access = RecordPermissionModel.access(policy, model, id, field.storageCode());
      if (!"HIDDEN".equals(access)) {
        Object value = source.get(id);
        result.put(id, "MASKED".equals(access) && value != null ? "***" : value);
      }
    }
    return result;
  }

  private static void requireFields(
      List<FormFieldDefinition> all,
      String model,
      Map<String, String> policy,
      java.util.Set<String> fields) {
    for (String id : fields) {
      var field = FormApprovalMapping.field(all, id);
      if ("HIDDEN".equals(RecordPermissionModel.access(policy, model, id, field.storageCode()))) {
        throw denied();
      }
    }
  }

  static boolean tenantManager(org.simplepoint.core.AuthorizationContext actor) {
    return actor != null
        && actor.getScopeType() == AuthorizationScopeType.TENANT
        && (actor.getActorRole() == AuthorizationActorRole.TENANT_OWNER
            || actor.getActorRole() == AuthorizationActorRole.TENANT_ADMIN)
        && actor.getResources() != null
        && actor
            .getResources()
            .containsAll(
                List.of(
                    ApplicationWorkbenchResources.VIEW,
                    ApplicationWorkbenchResources.PUBLISH_FORM));
  }

  Channel caller() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    return ServiceClientIdentity.authenticatedClientId(auth)
        .flatMap(channels::client)
        .orElseThrow(FormEventIntegrationService::denied);
  }

  private static String id(String value) {
    if (value == null || !value.matches("[a-f0-9]{64}")) {
      throw denied();
    }
    return value;
  }

  private static ApplicationFormException denied() {
    return FormEventSubscriptionStore.denied();
  }
}
