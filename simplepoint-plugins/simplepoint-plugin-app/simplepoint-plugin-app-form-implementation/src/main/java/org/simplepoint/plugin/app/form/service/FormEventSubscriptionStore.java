package org.simplepoint.plugin.app.form.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventPublisher;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.event.FormIntegrationEvents;
import org.simplepoint.plugin.app.form.api.model.FormCondition;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.HistoricalGrant;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.HistoryPage;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Inbound;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Kind;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Management;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Mode;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Selection;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.View;
import org.simplepoint.plugin.app.form.api.service.ApplicationAccessPort;
import org.simplepoint.plugin.app.form.api.service.ApplicationPageAccessPort;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels.Channel;
import org.simplepoint.plugin.app.form.entity.ApplicationFormSubmissionEntity;
import org.simplepoint.plugin.app.form.entity.FormEventDeliveryEntity;
import org.simplepoint.plugin.app.form.entity.FormEventSubscriptionEntity;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Configures exact subscriptions and records a delivery atomically with its source fact. */
@Service
@Transactional(readOnly = true)
public class FormEventSubscriptionStore {
  private final EntityManager entities;
  private final FormSubmissionCodec codec;
  private final Clock clock;
  private final FormIntegrationChannels channels;
  private final EventPublisher events;
  private final ApplicationAccessPort applications;
  private final ApplicationPageAccessPort pages;

  /** Creates the form event subscription store. */
  public FormEventSubscriptionStore(
      EntityManager entities,
      FormSubmissionCodec codec,
      Clock clock,
      FormIntegrationChannels channels,
      @Nullable EventPublisher events,
      ApplicationAccessPort applications,
      ApplicationPageAccessPort pages) {
    this.entities = entities;
    this.codec = codec;
    this.clock = clock;
    this.channels = channels;
    this.events = events;
    this.applications = applications;
    this.pages = pages;
  }

  /** Grants or revokes a client subscription ceiling for the active form version. */
  @Transactional
  public View grant(
      PublishedApplicationForm form, Channel channel, long expectedRevision, Authority authority) {
    lockCurrent(form);
    FormResourceLifecycleGuard.requireAvailable(entities, form.tenantId(), form.pageId());
    String id = subscriptionId(form, channel);
    var row = entities.find(FormEventSubscriptionEntity.class, id, LockModeType.PESSIMISTIC_WRITE);
    if (row == null) {
      if (expectedRevision != 0 || authority == null) {
        throw changed();
      }
      row = new FormEventSubscriptionEntity();
      row.setId(id);
      row.setTenantId(form.tenantId());
      row.setClientId(channel.clientId());
      row.setApplicationId(form.applicationId());
      row.setPageId(form.pageId());
      row.setFormId(form.formId());
      row.setFormVersion(form.formVersion());
      update(row, authority, null);
      entities.persist(row);
    } else {
      var existing = authority(row);
      if (Objects.equals(existing, authority) && expectedRevision + 1 == row.getRevision()) {
        return view(row);
      }
      if (row.getRevision() != expectedRevision) {
        throw changed();
      }
      if (!Objects.equals(existing, authority)) {
        update(row, authority, null);
      }
    }
    return view(row);
  }

  /** Returns subscription management summaries and delivery counts for registered channels. */
  public List<Management> management(PublishedApplicationForm form, List<Channel> registered) {
    if (registered.isEmpty()) {
      return List.of();
    }
    var rows =
        entities
            .createQuery(
                "from FormEventSubscriptionEntity s where s.tenantId = :tenant"
                    + " and s.pageId = :page and s.formId = :form and s.formVersion = :version"
                    + " and s.clientId in :clients",
                FormEventSubscriptionEntity.class)
            .setParameter("tenant", form.tenantId())
            .setParameter("page", form.pageId())
            .setParameter("form", form.formId())
            .setParameter("version", form.formVersion())
            .setParameter("clients", registered.stream().map(Channel::clientId).toList())
            .getResultList();
    var byClient = new java.util.HashMap<String, FormEventSubscriptionEntity>();
    rows.forEach(row -> byClient.put(row.getClientId(), row));
    var progress = new java.util.HashMap<String, Progress>();
    if (!rows.isEmpty()) {
      for (var aggregate :
          entities
              .createQuery(
                  "select d.subscriptionId, d.state, count(d), max(d.confirmedAt) from"
                      + " FormEventDeliveryEntity d where d.tenantId = :tenant and d.subscriptionId"
                      + " in :ids group by d.subscriptionId, d.state",
                  Object[].class)
              .setParameter("tenant", form.tenantId())
              .setParameter("ids", rows.stream().map(FormEventSubscriptionEntity::getId).toList())
              .getResultList()) {
        progress
            .computeIfAbsent((String) aggregate[0], ignored -> new Progress())
            .add((String) aggregate[1], (Long) aggregate[2], (java.time.Instant) aggregate[3]);
      }
    }
    return registered.stream()
        .map(
            channel -> {
              var row = byClient.get(channel.clientId());
              var counts =
                  row == null ? new Progress() : progress.getOrDefault(row.getId(), new Progress());
              return new Management(
                  channel.clientId(),
                  row == null ? null : view(row),
                  row == null || row.getGrantJson() == null ? null : authority(row).condition(),
                  counts.queued,
                  counts.confirmed,
                  counts.suppressed,
                  counts.lastConfirmation,
                  channel.externalProducer() != null);
            })
        .toList();
  }

  /** Returns a page of active subscription grants from prior form versions. */
  public HistoryPage history(PublishedApplicationForm current, int page, int size) {
    long offset = (long) page * size;
    if (page < 0
        || size < 1
        || size > TablePagination.MAX_PAGE_SIZE
        || offset > Integer.MAX_VALUE) {
      throw FormApprovalMapping.invalid("Invalid subscription history page");
    }
    var criteria =
        " from FormEventSubscriptionEntity s where s.tenantId = :tenant and s.applicationId = :app"
            + " and s.pageId = :page and s.grantJson is not null and (s.formId <> :form or"
            + " s.formVersion <> :version)";
    var count = entities.createQuery("select count(s)" + criteria, Long.class);
    var data =
        entities.createQuery(
            criteria + " order by s.changedAt desc, s.id", FormEventSubscriptionEntity.class);
    for (var query : List.of(count, data)) {
      query
          .setParameter("tenant", current.tenantId())
          .setParameter("app", current.applicationId())
          .setParameter("page", current.pageId())
          .setParameter("form", current.formId())
          .setParameter("version", current.formVersion());
    }
    long total = count.getSingleResult();
    var rows =
        offset >= total
            ? List.<HistoricalGrant>of()
            : data.setFirstResult((int) offset).setMaxResults(size).getResultList().stream()
                .map(
                    row ->
                        new HistoricalGrant(
                            row.getId(),
                            row.getClientId(),
                            row.getFormId(),
                            row.getFormVersion(),
                            row.getRevision(),
                            row.getChangedAt()))
                .toList();
    return new HistoryPage(rows, total);
  }

  /** Revokes a historical subscription grant belonging to a prior form version. */
  @Transactional
  public void revokeHistorical(PublishedApplicationForm current, String id, long revision) {
    lockCurrent(current);
    var row = entities.find(FormEventSubscriptionEntity.class, id, LockModeType.PESSIMISTIC_WRITE);
    if (row == null
        || !row.getTenantId().equals(current.tenantId())
        || !row.getApplicationId().equals(current.applicationId())
        || !row.getPageId().equals(current.pageId())
        || row.getFormId().equals(current.formId())
            && row.getFormVersion() == current.formVersion()) {
      throw denied();
    }
    if (row.getGrantJson() == null && revision + 1 == row.getRevision()) {
      return;
    }
    if (row.getRevision() != revision) {
      throw changed();
    }
    if (row.getGrantJson() != null) {
      update(row, null, null);
    }
  }

  private void lockCurrent(PublishedApplicationForm form) {
    applications.requireApplicationForUpdate(form.tenantId(), form.applicationId());
    var active = pages.requireActiveBinding(form.tenantId(), form.applicationId(), form.pageId());
    if (!form.formId().equals(active.formId()) || form.formVersion() != active.formVersion()) {
      throw changed();
    }
  }

  /** Updates a channel's active event selection within its granted ceiling. */
  @Transactional
  public View select(Channel channel, String id, long revision, Selection requested) {
    var row = subscription(channel, id, LockModeType.PESSIMISTIC_WRITE);
    var authority = authority(row);
    if (requested != null
        && (authority.allowed() == null || !authority.allowed().includes(requested))) {
      throw denied();
    }
    var current = selected(row);
    if (Objects.equals(current, requested) && revision + 1 == row.getRevision()) {
      return view(row);
    }
    if (revision != row.getRevision()) {
      throw changed();
    }
    if (!Objects.equals(current, requested)) {
      update(row, authority, requested);
    }
    return view(row);
  }

  /** Lists active subscriptions granted to the given service channel. */
  public List<View> catalog(Channel channel, String after, int limit) {
    return entities
        .createQuery(
            "from FormEventSubscriptionEntity s where s.tenantId = :tenant and s.clientId = :client"
                + " and s.grantJson is not null and s.id > :after order by s.id",
            FormEventSubscriptionEntity.class)
        .setParameter("tenant", channel.tenantId())
        .setParameter("client", channel.clientId())
        .setParameter("after", after == null ? "" : after)
        .setMaxResults(limit)
        .getResultList()
        .stream()
        .map(this::view)
        .toList();
  }

  /** Records and publishes event deliveries for a committed submission fact. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void fact(ApplicationFormSubmissionEntity submission, Kind kind) {
    var eligible =
        channels.channels().stream()
            .filter(channel -> channel.tenantId().equals(submission.getTenantId()))
            .map(Channel::clientId)
            .toList();
    if (eligible.isEmpty()) {
      return;
    }
    var subscriptions =
        entities
            .createQuery(
                "from FormEventSubscriptionEntity s where s.tenantId = :tenant and s.pageId = :page"
                    + " and s.formId = :form and s.formVersion = :version and s.selectionJson is"
                    + " not null and s.clientId in :clients",
                FormEventSubscriptionEntity.class)
            .setParameter("tenant", submission.getTenantId())
            .setParameter("page", submission.getPageId())
            .setParameter("form", submission.getFormId())
            .setParameter("version", submission.getFormVersion())
            .setParameter("clients", eligible)
            .setMaxResults(eligible.size())
            .getResultList();
    // Installed channels cap the eligible fan-out. An uninstalled identity has no audience.
    for (var row : subscriptions) {
      var channel =
          channels
              .client(row.getClientId())
              .filter(candidate -> candidate.tenantId().equals(row.getTenantId()))
              .orElse(null);
      if (channel == null || !selected(row).events().contains(kind)) {
        continue;
      }
      String id =
          codec.fingerprint(List.of(row.getId(), row.getRevision(), submission.getId(), kind));
      var delivery = new FormEventDeliveryEntity();
      delivery.setId(id);
      delivery.setTenantId(row.getTenantId());
      delivery.setSubscriptionId(row.getId());
      delivery.setSubscriptionRevision(row.getRevision());
      delivery.setSubmissionId(submission.getId());
      delivery.setAudience(channel.audience());
      delivery.setFact(kind.name());
      delivery.setState("QUEUED");
      entities.persist(delivery);
      events.publish(
          FormIntegrationEvents.delivery(
              channel.audience(),
              row.getTenantId(),
              row.getPageId(),
              row.getFormVersion(),
              submission.getId(),
              id,
              row.getId(),
              kind,
              submission.getRecordVersion(),
              submission.getProcessInstanceId(),
              clock.instant()));
    }
  }

  /** Revokes all active subscription grants associated with the page. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void revokePage(String tenant, String page) {
    entities
        .createQuery(
            "update FormEventSubscriptionEntity s set s.grantJson = null,"
                + " s.selectionJson = null, s.revision = s.revision + 1, s.changedAt = :now"
                + " where s.tenantId = :tenant and s.pageId = :page and s.grantJson is not null")
        .setParameter("tenant", tenant)
        .setParameter("page", page)
        .setParameter("now", clock.instant())
        .executeUpdate();
  }

  /** Finds an active inbound grant matching the channel, revision, and page. */
  public BoundGrant findInbound(Channel channel, String id, long revision, String page) {
    return findInbound(channel, id, revision, page, LockModeType.NONE);
  }

  private BoundGrant findInbound(
      Channel channel, String id, long revision, String page, LockModeType lock) {
    var row = entities.find(FormEventSubscriptionEntity.class, id, lock);
    if (row == null
        || !channel.tenantId().equals(row.getTenantId())
        || !channel.clientId().equals(row.getClientId())
        || row.getGrantJson() == null
        || !page.equals(row.getPageId())
        || revision != row.getRevision()
        || !FormResourceLifecycleGuard.available(entities, row.getTenantId(), row.getPageId())) {
      return null;
    }
    var grant = bound(row);
    return grant.authority().inbound() == null ? null : grant;
  }

  /** Locks and returns an active inbound grant matching the channel, revision, and page. */
  @Transactional(propagation = Propagation.MANDATORY)
  public BoundGrant lockInbound(Channel channel, String id, long revision, String page) {
    return findInbound(channel, id, revision, page, LockModeType.PESSIMISTIC_WRITE);
  }

  /** Lists clients granted permission to deliver external results for the form version. */
  public List<String> externalResultClients(PublishedApplicationForm form, List<String> clients) {
    if (clients.isEmpty()) {
      return List.of();
    }
    return entities
        .createQuery(
            "from FormEventSubscriptionEntity s where s.tenantId = :tenant"
                + " and s.pageId = :page and s.formId = :form and s.formVersion = :version"
                + " and s.clientId in :clients and s.grantJson is not null order by s.clientId",
            FormEventSubscriptionEntity.class)
        .setParameter("tenant", form.tenantId())
        .setParameter("page", form.pageId())
        .setParameter("form", form.formId())
        .setParameter("version", form.formVersion())
        .setParameter("clients", clients)
        .getResultList()
        .stream()
        .filter(
            row -> {
              var inbound = authority(row).inbound();
              return inbound != null && inbound.acceptsResults();
            })
        .map(FormEventSubscriptionEntity::getClientId)
        .toList();
  }

  /** Loads the active inbound grant authorizing external results for the form and channel. */
  public BoundGrant forExternalResult(PublishedApplicationForm form, Channel channel) {
    var row = subscription(channel, subscriptionId(form, channel), LockModeType.NONE);
    var grant = bound(row);
    if (grant.authority().inbound() == null || !grant.authority().inbound().acceptsResults()) {
      throw denied();
    }
    return grant;
  }

  private BoundGrant bound(FormEventSubscriptionEntity row) {
    return new BoundGrant(
        row.getId(),
        row.getRevision(),
        row.getApplicationId(),
        row.getPageId(),
        row.getFormId(),
        row.getFormVersion(),
        authority(row));
  }

  private String subscriptionId(PublishedApplicationForm form, Channel channel) {
    return codec.fingerprint(
        List.of(
            "app.form.event.subscription.v1",
            form.tenantId(),
            channel.clientId(),
            form.pageId(),
            form.formId(),
            form.formVersion()));
  }

  /** Resolves the immutable delivery under the recipient's current subscription generation. */
  public Delivery load(Channel channel, String id, EventMessage outgoing) {
    var row = entities.find(FormEventDeliveryEntity.class, id);
    if (row == null
        || !channel.tenantId().equals(row.getTenantId())
        || !channel.audience().equals(row.getAudience())
        || "SUPPRESSED".equals(row.getState())) {
      throw denied();
    }
    var subscription = subscription(channel, row.getSubscriptionId(), LockModeType.NONE);
    if (subscription.getRevision() != row.getSubscriptionRevision()
        || subscription.getSelectionJson() == null
        || outgoing != null
            && (!outgoing.resourceId().equals(subscription.getPageId())
                || outgoing.generation() != subscription.getFormVersion()
                || !outgoing.correlationId().equals(row.getSubmissionId())
                || !outgoing.payload().path("subscriptionId").asText().equals(subscription.getId())
                || !outgoing.payload().path("event").asText().equals(row.getFact()))) {
      throw denied();
    }
    return new Delivery(
        row.getId(),
        row.getSubmissionId(),
        subscription.getApplicationId(),
        subscription.getPageId(),
        subscription.getFormId(),
        subscription.getFormVersion(),
        authority(subscription),
        selected(subscription),
        Kind.valueOf(row.getFact()),
        row.getWireMode() == null ? null : Mode.valueOf(row.getWireMode()));
  }

  /** Pins the wire mode and payload fingerprint for an outbound event delivery. */
  @Transactional
  public boolean pin(Channel channel, String id, Mode mode, String fingerprint) {
    var row = entities.find(FormEventDeliveryEntity.class, id, LockModeType.PESSIMISTIC_WRITE);
    if (row == null || "SUPPRESSED".equals(row.getState())) {
      return false;
    }
    try {
      load(channel, id, null);
    } catch (ApplicationFormException failure) {
      if (failure.errorCode() != ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED) {
        throw failure;
      }
      suppress(row);
      return false;
    }
    if (row.getWireMode() == null) {
      row.setWireMode(mode.name());
      row.setWireFingerprint(fingerprint);
      return true;
    }
    if (!mode.name().equals(row.getWireMode()) || !fingerprint.equals(row.getWireFingerprint())) {
      suppress(row);
      return false;
    }
    return true;
  }

  /** Marks a matching queued delivery as suppressed when dispatch is aborted. */
  @Transactional
  public void suppressed(EventMessage event) {
    var row =
        entities.find(
            FormEventDeliveryEntity.class, event.operationId(), LockModeType.PESSIMISTIC_WRITE);
    if (matches(row, event)) {
      suppress(row);
    }
  }

  private void suppress(FormEventDeliveryEntity row) {
    if (!"CONFIRMED".equals(row.getState())) {
      row.setState("SUPPRESSED");
    }
  }

  /** Marks a matching queued delivery as confirmed upon broker acknowledgement. */
  @Transactional
  public void confirmed(EventMessage event) {
    var row =
        entities.find(
            FormEventDeliveryEntity.class, event.operationId(), LockModeType.PESSIMISTIC_WRITE);
    if (matches(row, event) && "QUEUED".equals(row.getState())) {
      row.setState("CONFIRMED");
      row.setConfirmedAt(clock.instant());
    }
  }

  private boolean matches(FormEventDeliveryEntity row, EventMessage event) {
    return row != null
        && row.getTenantId().equals(event.tenantId())
        && row.getAudience().equals(event.audience())
        && row.getSubmissionId().equals(event.correlationId());
  }

  private FormEventSubscriptionEntity subscription(Channel channel, String id, LockModeType lock) {
    var row = entities.find(FormEventSubscriptionEntity.class, id, lock);
    if (row == null
        || !channel.tenantId().equals(row.getTenantId())
        || !channel.clientId().equals(row.getClientId())
        || row.getGrantJson() == null) {
      throw denied();
    }
    return row;
  }

  private void update(FormEventSubscriptionEntity row, Authority authority, Selection selected) {
    row.setGrantJson(authority == null ? null : codec.write(authority));
    row.setSelectionJson(selected == null ? null : codec.write(selected));
    row.setRevision(Math.incrementExact(row.getRevision()));
    row.setChangedAt(clock.instant());
  }

  private View view(FormEventSubscriptionEntity row) {
    var grant = authority(row);
    return new View(
        row.getId(),
        row.getClientId(),
        row.getApplicationId(),
        row.getPageId(),
        row.getFormVersion(),
        row.getRevision(),
        grant == null ? null : grant.allowed(),
        selected(row),
        row.getChangedAt(),
        grant == null ? null : grant.inbound());
  }

  private Authority authority(FormEventSubscriptionEntity row) {
    return row.getGrantJson() == null ? null : codec.read(row.getGrantJson(), Authority.class);
  }

  private Selection selected(FormEventSubscriptionEntity row) {
    return row.getSelectionJson() == null
        ? null
        : codec.read(row.getSelectionJson(), Selection.class);
  }

  static ApplicationFormException denied() {
    return new ApplicationFormException(
        ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
        "The subscription or delivery is unavailable to this service");
  }

  private static ApplicationFormException changed() {
    return new ApplicationFormException(
        ApplicationFormErrorCode.RECORD_CONFLICT, "The subscription revision has changed");
  }

  private static final class Progress {
    long queued;
    long confirmed;
    long suppressed;
    java.time.Instant lastConfirmation;

    void add(String state, long count, java.time.Instant max) {
      switch (state) {
        case "QUEUED" -> queued = count;
        case "CONFIRMED" -> {
          confirmed = count;
          lastConfirmation = max;
        }
        case "SUPPRESSED" -> suppressed = count;
        default -> throw new IllegalStateException("Unexpected external delivery state");
      }
    }
  }

  record Authority(
      String actor, String role, Selection allowed, FormCondition condition, Inbound inbound) {}

  record BoundGrant(
      String id,
      long revision,
      String application,
      String page,
      String form,
      int version,
      Authority authority) {}

  record Delivery(
      String id,
      String submission,
      String application,
      String page,
      String form,
      int version,
      Authority authority,
      Selection selection,
      Kind kind,
      Mode wireMode) {}
}
