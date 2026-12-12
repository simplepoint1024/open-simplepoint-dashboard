package org.simplepoint.plugin.app.form.service;

import static org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources.PUBLISH_FORM;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventPublisher;
import org.simplepoint.platform.resource.ResourceLifecycleEvents;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormPageBindingStatus;
import org.simplepoint.plugin.app.form.api.service.ApplicationAccessPort;
import org.simplepoint.plugin.app.form.api.service.ApplicationPageAccessPort;
import org.simplepoint.plugin.app.form.entity.ApplicationFormEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormPageBindingEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationResourceOfflineEntity;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** APP owns lifecycle intent; permission and data modules own their local effects. */
@Service
@ConditionalOnProperty(prefix = "simplepoint.events", name = "enabled", havingValue = "true")
public class ApplicationResourceLifecycleService {
  static final int MAX_OFFLINE_FORMS = 100;
  private static final int MAX_OFFLINE_PAGES = 500;
  private static final Set<ApplicationFormPageBindingStatus> SETTLED_BINDINGS =
      Set.of(
          ApplicationFormPageBindingStatus.ACTIVE,
          ApplicationFormPageBindingStatus.RETIRED,
          ApplicationFormPageBindingStatus.CANCELLED);
  private final EntityManager em;
  private final FormRequestContext context;
  private final ApplicationAccessPort applications;
  private final ApplicationPageAccessPort pages;
  private final EventPublisher events;
  private final FormEventSubscriptionStore integrations;
  private final @org.jspecify.annotations.Nullable FormScheduleExecutor scheduleExecutor;

  /** Creates the lifecycle coordinator without depending on participant implementations. */
  public ApplicationResourceLifecycleService(
      EntityManager em,
      FormRequestContext context,
      ApplicationAccessPort applications,
      ApplicationPageAccessPort pages,
      EventPublisher events,
      FormEventSubscriptionStore integrations) {
    this(em, context, applications, pages, events, integrations, null);
  }

  /** Creates the lifecycle coordinator with optional scheduler cleanup hooks. */
  @org.springframework.beans.factory.annotation.Autowired
  public ApplicationResourceLifecycleService(
      EntityManager em,
      FormRequestContext context,
      ApplicationAccessPort applications,
      ApplicationPageAccessPort pages,
      EventPublisher events,
      FormEventSubscriptionStore integrations,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          @org.jspecify.annotations.Nullable
          FormScheduleExecutor scheduleExecutor) {
    this.em = em;
    this.context = context;
    this.applications = applications;
    this.pages = pages;
    this.events = events;
    this.integrations = integrations;
    this.scheduleExecutor = scheduleExecutor;
  }

  /** Lists every online page of the selected forms and the blockers shown before confirmation. */
  @Transactional(readOnly = true)
  public List<OfflinePage> planOffline(String applicationId, List<String> formIds) {
    ApplicationWorkbenchAccess.require(PUBLISH_FORM);
    var tenant = context.requireActor().tenantId();
    applications.requireApplication(tenant, applicationId);
    return offlinePages(tenant, applicationId, formSelection(formIds));
  }

  /** Accepts the entire batch and its outbox messages in one application transaction. */
  @Transactional
  public List<LifecycleView> offlineForms(String applicationId, OfflineBatch batch) {
    ApplicationWorkbenchAccess.require(PUBLISH_FORM);
    if (batch == null) {
      throw selectionChanged();
    }
    var forms = formSelection(batch.formIds());
    var entries = batch.pages();
    if (entries == null || entries.isEmpty() || entries.size() > MAX_OFFLINE_PAGES) {
      throw selectionChanged();
    }
    var requested = new HashMap<String, OfflineMember>();
    var operationIds = new HashSet<UUID>();
    for (var entry : entries) {
      if (entry == null
          || !boundedId(entry.pageId())
          || !forms.contains(entry.formId())
          || entry.expectedGeneration() < 0
          || requested.putIfAbsent(entry.pageId(), entry) != null
          || !operationIds.add(operationIdentity(entry.operationId()))) {
        throw selectionChanged();
      }
    }
    if (!entries.stream().map(OfflineMember::formId).collect(Collectors.toSet()).equals(forms)) {
      throw selectionChanged();
    }
    var tenant = context.requireActor().tenantId();
    applications.requireApplicationForUpdate(tenant, applicationId);
    int replays = 0;
    for (var entry : entries) {
      var prior = em.find(ApplicationResourceOfflineEntity.class, entry.operationId());
      if (prior == null) {
        continue;
      }
      if (!tenant.equals(prior.getTenantId())
          || !applicationId.equals(prior.getApplicationId())
          || !entry.pageId().equals(prior.getPageId())
          || !entry.formId().equals(prior.getFormId())
          || entry.expectedGeneration() != prior.getGeneration()) {
        throw selectionChanged();
      }
      replays++;
    }
    if (replays == 0) {
      var plan = offlinePages(tenant, applicationId, forms);
      if (plan.size() != entries.size()) {
        throw selectionChanged();
      }
      for (var page : plan) {
        var entry = requested.get(page.pageId());
        if (entry == null
            || !page.formId().equals(entry.formId())
            || page.generation() != entry.expectedGeneration()) {
          throw selectionChanged();
        }
        if (page.publicationPending() || page.unfinishedSubmissions() > 0) {
          throw new ApplicationFormException(
              ApplicationFormErrorCode.OFFLINE_BATCH_BLOCKED,
              "An offline target still has pending work");
        }
      }
    } else if (replays != entries.size()) {
      throw selectionChanged();
    }
    return entries.stream()
        .sorted(Comparator.comparing(OfflineMember::pageId))
        .map(
            entry ->
                offline(
                    applicationId, entry.pageId(), entry.operationId(), entry.expectedGeneration()))
        .toList();
  }

  private List<OfflinePage> offlinePages(String tenant, String applicationId, Set<String> forms) {
    var bindings =
        em.createQuery(
                "select b from ApplicationFormPageBindingEntity b join WorkspaceApplicationPage p"
                    + " on p.id = b.pageId and p.tenantId = b.tenantId where b.tenantId = :tenant"
                    + " and b.applicationId = :app and b.formId in :forms and p.applicationId ="
                    + " :app and p.formId = b.formId and p.status = 'PUBLISHED' and b.status ="
                    + " :active order by b.pageId",
                ApplicationFormPageBindingEntity.class)
            .setParameter("tenant", tenant)
            .setParameter("app", applicationId)
            .setParameter("forms", forms)
            .setParameter("active", ApplicationFormPageBindingStatus.ACTIVE)
            .setMaxResults(MAX_OFFLINE_PAGES + 1)
            .getResultList();
    var pageIds = bindings.stream().map(ApplicationFormPageBindingEntity::getPageId).toList();
    if (pageIds.size() > MAX_OFFLINE_PAGES
        || new HashSet<>(pageIds).size() != pageIds.size()
        || !bindings.stream()
            .map(ApplicationFormPageBindingEntity::getFormId)
            .collect(Collectors.toSet())
            .equals(forms)) {
      throw selectionChanged();
    }
    var unfinished = new HashMap<String, Long>();
    em.createQuery(
            "select s.pageId, count(s) from ApplicationFormSubmissionEntity s where s.tenantId ="
                + " :tenant and s.pageId in :pages and s.step <> 'TERMINAL' group by s.pageId",
            Object[].class)
        .setParameter("tenant", tenant)
        .setParameter("pages", pageIds)
        .getResultList()
        .forEach(row -> unfinished.put((String) row[0], (Long) row[1]));
    var pending =
        new HashSet<>(
            em.createQuery(
                    "select distinct b.pageId from ApplicationFormPageBindingEntity b where"
                        + " b.tenantId = :tenant and b.applicationId = :app and b.pageId in :pages"
                        + " and b.status not in :settled",
                    String.class)
                .setParameter("tenant", tenant)
                .setParameter("app", applicationId)
                .setParameter("pages", pageIds)
                .setParameter("settled", SETTLED_BINDINGS)
                .getResultList());
    return bindings.stream()
        .map(
            binding ->
                new OfflinePage(
                    binding.getPageId(),
                    binding.getFormId(),
                    binding.getGeneration(),
                    unfinished.getOrDefault(binding.getPageId(), 0L),
                    pending.contains(binding.getPageId())))
        .toList();
  }

  private static Set<String> formSelection(List<String> ids) {
    if (ids == null
        || ids.isEmpty()
        || ids.size() > MAX_OFFLINE_FORMS
        || ids.stream().anyMatch(id -> !boundedId(id))) {
      throw selectionChanged();
    }
    var forms = new HashSet<>(ids);
    if (forms.size() != ids.size()) {
      throw selectionChanged();
    }
    return forms;
  }

  private static boolean boundedId(String id) {
    return id != null && !id.isBlank() && id.length() <= 36;
  }

  private static UUID operationIdentity(String id) {
    try {
      var uuid = UUID.fromString(id);
      if (uuid.toString().equals(id)) {
        return uuid;
      }
    } catch (IllegalArgumentException | NullPointerException invalid) {
      throw selectionChanged();
    }
    throw selectionChanged();
  }

  private static ApplicationFormException selectionChanged() {
    return new ApplicationFormException(
        ApplicationFormErrorCode.OFFLINE_SELECTION_CHANGED,
        "The selected forms or online pages have changed");
  }

  /** Inspects persisted blockers and progress; a repeated inspection never starts an operation. */
  @Transactional(readOnly = true)
  public LifecycleView inspect(String applicationId, String pageId) {
    var actor = context.requireActor();
    applications.requireApplication(actor.tenantId(), applicationId);
    var bindings =
        em.createQuery(
                "from ApplicationFormPageBindingEntity b where b.tenantId = :tenant and"
                    + " b.applicationId = :app and b.pageId = :page order by case when b.status in"
                    + " :published then 0 else 1 end, b.generation desc",
                ApplicationFormPageBindingEntity.class)
            .setParameter("tenant", actor.tenantId())
            .setParameter("app", applicationId)
            .setParameter("page", pageId)
            .setParameter(
                "published",
                Set.of(
                    ApplicationFormPageBindingStatus.ACTIVE,
                    ApplicationFormPageBindingStatus.RETIRED))
            .setMaxResults(1)
            .getResultList();
    if (bindings.isEmpty()) {
      throw conflict("The page has no published resource");
    }
    var binding = bindings.getFirst();
    var operations =
        em.createQuery(
                "from ApplicationResourceOfflineEntity o where o.tenantId = :tenant "
                    + "and o.pageId = :page and o.generation = :generation",
                ApplicationResourceOfflineEntity.class)
            .setParameter("tenant", actor.tenantId())
            .setParameter("page", pageId)
            .setParameter("generation", binding.getGeneration())
            .getResultList();
    return operations.isEmpty()
        ? new LifecycleView(
            null,
            pageId,
            binding.getGeneration(),
            binding.getStatus() == ApplicationFormPageBindingStatus.ACTIVE
                ? "ONLINE"
                : "UNAVAILABLE",
            unfinished(actor.tenantId(), pageId),
            List.of(),
            List.of())
        : view(operations.getFirst(), unfinished(actor.tenantId(), pageId));
  }

  /** Fences submissions and publication before recording a transactional offline request. */
  @Transactional
  public LifecycleView offline(
      String applicationId, String pageId, String operationId, long expectedGeneration) {
    try {
      UUID.fromString(operationId);
    } catch (RuntimeException invalid) {
      throw conflict("A UUID operationId is required");
    }
    var actor = context.requireActor();
    applications.requireApplicationForUpdate(actor.tenantId(), applicationId);
    var existing = em.find(ApplicationResourceOfflineEntity.class, operationId);
    if (existing != null) {
      if (!actor.tenantId().equals(existing.getTenantId())
          || !pageId.equals(existing.getPageId())
          || !applicationId.equals(existing.getApplicationId())
          || expectedGeneration != existing.getGeneration()) {
        throw conflict("Offline operation identity is already in use");
      }
      return view(existing, unfinished(actor.tenantId(), pageId));
    }
    pages.requirePageForUpdate(actor.tenantId(), applicationId, pageId);
    var bindings =
        em.createQuery(
                "from ApplicationFormPageBindingEntity b where b.tenantId = :tenant "
                    + "and b.applicationId = :app and b.pageId = :page and b.status = :active",
                ApplicationFormPageBindingEntity.class)
            .setParameter("tenant", actor.tenantId())
            .setParameter("app", applicationId)
            .setParameter("page", pageId)
            .setParameter("active", ApplicationFormPageBindingStatus.ACTIVE)
            .getResultList();
    if (bindings.size() != 1 || bindings.getFirst().getGeneration() != expectedGeneration) {
      throw conflict("Publication changed; inspect the current resource before taking it offline");
    }
    var binding = bindings.getFirst();
    var form =
        em.find(ApplicationFormEntity.class, binding.getFormId(), LockModeType.PESSIMISTIC_WRITE);
    if (form == null || !actor.tenantId().equals(form.getTenantId())) {
      throw conflict("Form is unavailable");
    }
    if (unfinished(actor.tenantId(), pageId) > 0) {
      throw conflict(
          "Unfinished submissions or workflows must be resolved before taking the resource"
              + " offline");
    }
    Long publishing =
        em.createQuery(
                "select count(b) from ApplicationFormPageBindingEntity b "
                    + "where b.tenantId = :tenant and b.pageId = :page and b.status not in :closed",
                Long.class)
            .setParameter("tenant", actor.tenantId())
            .setParameter("page", pageId)
            .setParameter("closed", SETTLED_BINDINGS)
            .getSingleResult();
    if (publishing > 0) {
      throw conflict("Finish or cancel the pending publication first");
    }
    pages.offlineBinding(actor.tenantId(), applicationId, pageId, false);
    integrations.revokePage(actor.tenantId(), pageId);
    Instant now = Instant.now();
    var operation = new ApplicationResourceOfflineEntity();
    operation.setId(operationId);
    operation.setTenantId(actor.tenantId());
    operation.setApplicationId(applicationId);
    operation.setPageId(pageId);
    operation.setFormId(form.getId());
    operation.setBindingId(binding.getId());
    operation.setResourceId(binding.getResourceId());
    operation.setGeneration(expectedGeneration);
    operation.setState("OFFLINING");
    operation.setRequiredParticipants(
        String.join(",", ResourceLifecycleEvents.REQUIRED_PARTICIPANTS.stream().sorted().toList()));
    operation.setCompletedParticipants("");
    operation.setRequestEventId(UUID.randomUUID().toString());
    operation.setCreatedBy(actor.actorId());
    operation.setCreatedAt(now);
    operation.setUpdatedAt(now);
    em.persist(operation);
    em.flush();
    events.publish(
        new EventMessage(
            UUID.fromString(operation.getRequestEventId()),
            ResourceLifecycleEvents.OFFLINE_REQUESTED,
            1,
            "app",
            actor.tenantId(),
            binding.getResourceId(),
            expectedGeneration,
            operationId,
            operationId,
            now,
            JsonNodeFactory.instance
                .objectNode()
                .put("managedOwner", "app")
                .put("managedKey", binding.getResourceManagedKey())
                .put("resourceCode", binding.getResourceCode())
                .put("rootRequestEventId", operation.getRequestEventId())));
    cancelPageScheduledJobsAfterCommit(actor.tenantId(), pageId, actor.actorId());
    return view(operation, 0);
  }

  private void cancelPageScheduledJobsAfterCommit(
      final String tenantId, final String pageId, final String actorId) {
    if (scheduleExecutor == null) {
      return;
    }
    if (org.springframework.transaction.support.TransactionSynchronizationManager
        .isSynchronizationActive()) {
      org.springframework.transaction.support.TransactionSynchronizationManager
          .registerSynchronization(
              new org.springframework.transaction.support.TransactionSynchronization() {
                @Override
                public void afterCommit() {
                  scheduleExecutor.cancelJobsForPage(tenantId, pageId, actorId);
                }
              });
    } else {
      scheduleExecutor.cancelJobsForPage(tenantId, pageId, actorId);
    }
  }

  /**
   * Reissues the same business operation after a failure, with bounded and audited retry requests.
   */
  @Transactional
  public LifecycleView retry(
      String applicationId, String pageId, String operationId, String requestId) {
    try {
      UUID.fromString(requestId);
    } catch (RuntimeException invalid) {
      throw conflict("A UUID retry requestId is required");
    }
    var actor = context.requireActor();
    applications.requireApplicationForUpdate(actor.tenantId(), applicationId);
    var operation =
        em.find(
            ApplicationResourceOfflineEntity.class, operationId, LockModeType.PESSIMISTIC_WRITE);
    if (operation == null
        || !actor.tenantId().equals(operation.getTenantId())
        || !applicationId.equals(operation.getApplicationId())
        || !pageId.equals(operation.getPageId())) {
      throw conflict("Offline operation is unavailable");
    }
    if ("OFFLINE".equals(operation.getState()) || requestId.equals(operation.getRetryRequestId())) {
      return view(operation, 0);
    }
    if (operation.getRetryAt() != null
        && operation.getRetryAt().plusSeconds(30).isAfter(Instant.now())) {
      throw conflict("Wait before requesting another recovery attempt");
    }
    final var binding = em.find(ApplicationFormPageBindingEntity.class, operation.getBindingId());
    operation.setRetryRequestId(requestId);
    operation.setRetryActor(actor.actorId());
    operation.setRetryAt(Instant.now());
    operation.setRetries(operation.getRetries() + 1);
    operation.setUpdatedAt(Instant.now());
    events.publish(
        new EventMessage(
            UUID.fromString(requestId),
            ResourceLifecycleEvents.OFFLINE_REQUESTED,
            1,
            "app",
            actor.tenantId(),
            operation.getResourceId(),
            operation.getGeneration(),
            operationId,
            operationId,
            Instant.now(),
            JsonNodeFactory.instance
                .objectNode()
                .put("managedOwner", "app")
                .put("managedKey", binding.getResourceManagedKey())
                .put("resourceCode", binding.getResourceCode())
                .put("rootRequestEventId", operation.getRequestEventId())));
    cancelPageScheduledJobsAfterCommit(actor.tenantId(), pageId, actor.actorId());
    return view(operation, 0);
  }

  /** Called only by explicitly trusted completion subscriptions inside the inbox transaction. */
  @Transactional
  public void completed(EventMessage event) {
    if (!ResourceLifecycleEvents.OFFLINE_COMPLETED.equals(event.eventType())
        || event.schemaVersion() != 1
        || !event.producer().equals(event.payload().path("participant").asText())) {
      throw conflict("Invalid lifecycle completion");
    }
    var initial = em.find(ApplicationResourceOfflineEntity.class, event.operationId());
    if (initial == null
        || !event.tenantId().equals(initial.getTenantId())
        || !event.resourceId().equals(initial.getResourceId())
        || event.generation() != initial.getGeneration()
        || !initial.getRequestEventId().equals(event.payload().path("requestEventId").asText())) {
      throw conflict("Completion does not match the resource operation");
    }
    if ("OFFLINE".equals(initial.getState())) {
      return;
    }
    applications.requireApplicationForUpdate(initial.getTenantId(), initial.getApplicationId());
    em.refresh(initial, LockModeType.PESSIMISTIC_WRITE);
    if ("OFFLINE".equals(initial.getState())) {
      return;
    }
    pages.offlineBinding(
        initial.getTenantId(), initial.getApplicationId(), initial.getPageId(), false);
    em.find(ApplicationFormEntity.class, initial.getFormId(), LockModeType.PESSIMISTIC_WRITE);
    Set<String> required = split(initial.getRequiredParticipants());
    if (!required.contains(event.producer())) {
      throw conflict("Unexpected lifecycle participant");
    }
    Set<String> completed = split(initial.getCompletedParticipants());
    completed.add(event.producer());
    initial.setCompletedParticipants(String.join(",", completed.stream().sorted().toList()));
    initial.setUpdatedAt(Instant.now());
    if (completed.containsAll(required)) {
      var binding =
          em.find(
              ApplicationFormPageBindingEntity.class,
              initial.getBindingId(),
              LockModeType.PESSIMISTIC_WRITE);
      if (binding.getGeneration() != initial.getGeneration()) {
        throw conflict("Resource publication changed during offline");
      }
      binding.setStatus(ApplicationFormPageBindingStatus.RETIRED);
      binding.setUpdatedAt(Instant.now());
      binding.setExecutionToken(null);
      binding.setLeaseUntil(null);
      pages.offlineBinding(
          initial.getTenantId(), initial.getApplicationId(), initial.getPageId(), true);
      initial.setState("OFFLINE");
    }
  }

  private long unfinished(String tenant, String page) {
    return em.createQuery(
            "select count(s) from ApplicationFormSubmissionEntity s where s.tenantId = :tenant "
                + "and s.pageId = :page and s.step <> 'TERMINAL'",
            Long.class)
        .setParameter("tenant", tenant)
        .setParameter("page", page)
        .getSingleResult();
  }

  private static LifecycleView view(ApplicationResourceOfflineEntity row, long blockers) {
    return new LifecycleView(
        row.getId(),
        row.getPageId(),
        row.getGeneration(),
        row.getState(),
        blockers,
        split(row.getRequiredParticipants()).stream().sorted().toList(),
        split(row.getCompletedParticipants()).stream().sorted().toList());
  }

  private static Set<String> split(String value) {
    return value.isBlank()
        ? new LinkedHashSet<>()
        : new LinkedHashSet<>(Arrays.asList(value.split(",")));
  }

  private static ApplicationFormException conflict(String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.PAGE_BINDING_CONFLICT, message);
  }

  /** Safe lifecycle metadata, without credentials, event bodies or authorization snapshots. */
  public record LifecycleView(
      String operationId,
      String pageId,
      long generation,
      String state,
      long unfinishedSubmissions,
      List<String> requiredParticipants,
      List<String> completedParticipants) {}

  /** Readiness summary for a published page eligible to go offline. */
  public record OfflinePage(
      String pageId,
      String formId,
      long generation,
      long unfinishedSubmissions,
      boolean publicationPending) {}

  /** Single page offline command paired with its idempotency ID and expected generation. */
  public record OfflineMember(
      String pageId, String formId, String operationId, long expectedGeneration) {}

  /** Batch offline request covering selected forms and their bound published pages. */
  public record OfflineBatch(List<String> formIds, List<OfflineMember> pages) {}
}
