package org.simplepoint.plugin.app.form.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Binding;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Spec;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Version;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Workspace;
import org.simplepoint.plugin.app.form.api.service.ApplicationAccessPort;
import org.simplepoint.plugin.app.form.api.service.ApplicationPageAccessPort;
import org.simplepoint.plugin.app.form.entity.ApplicationFormEntity;
import org.simplepoint.plugin.app.form.entity.FormExecutionRuleEntity;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.BoundVersion;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns draft fencing and immutable activation. Submission acceptance locks the same source form.
 */
@Service
@Transactional(readOnly = true)
public class FormExecutionRuleStore {
  private static final int MAX_APPLICATION_BINDINGS = 500;
  private final EntityManager entities;
  private final ApplicationAccessPort applications;
  private final ApplicationPageAccessPort pages;
  private final FormSubmissionCodec codec;
  private final Clock clock;

  /** Creates the form execution rule store. */
  public FormExecutionRuleStore(
      EntityManager entities,
      ApplicationAccessPort applications,
      ApplicationPageAccessPort pages,
      FormSubmissionCodec codec,
      Clock clock) {
    this.entities = entities;
    this.applications = applications;
    this.pages = pages;
    this.codec = codec;
    this.clock = clock;
  }

  /** Loads the draft revision and recent published rule versions for the binding scope. */
  public Workspace workspace(Scope scope) {
    String key = key(scope);
    var draft = entities.find(FormExecutionRuleEntity.class, id(key, 0));
    var versions =
        entities
            .createQuery(
                "from FormExecutionRuleEntity r where r.bindingId = :binding"
                    + " and r.version > 0 order by r.version desc",
                FormExecutionRuleEntity.class)
            .setParameter("binding", key)
            .setMaxResults(20)
            .getResultList()
            .stream()
            .map(this::version)
            .toList();
    return new Workspace(
        draft == null ? 0 : draft.getDraftRevision(), draft == null ? null : spec(draft), versions);
  }

  /** Loads the draft rule specification and verifies its expected revision. */
  public Spec requireDraft(Scope scope, long expectedRevision) {
    var draft = entities.find(FormExecutionRuleEntity.class, id(key(scope), 0));
    if (draft == null || draft.getDraftRevision() != expectedRevision) {
      throw changed();
    }
    return spec(draft);
  }

  /** Persists an updated execution rule draft after fencing its binding and revision. */
  @Transactional
  public long save(Scope scope, String actor, long expectedRevision, Spec spec) {
    lock(scope, spec);
    String key = key(scope);
    String json = codec.write(spec);
    if (json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 64 * 1024) {
      throw FormApprovalMapping.invalid("Execution rule exceeds the configuration size limit");
    }
    var draft = entities.find(FormExecutionRuleEntity.class, id(key, 0));
    long revision = draft == null ? 0 : draft.getDraftRevision();
    if (draft != null && json.equals(draft.getSpecJson()) && expectedRevision == revision - 1) {
      return revision;
    }
    if (revision != expectedRevision) {
      throw changed();
    }
    if (draft == null) {
      if (countBindings(scope.form()) >= MAX_APPLICATION_BINDINGS) {
        throw FormApprovalMapping.invalid("The application has reached its execution rule limit");
      }
      draft = row(scope, key, 0);
      update(draft, actor, revision + 1, json);
      entities.persist(draft);
    } else if (!json.equals(draft.getSpecJson())) {
      update(draft, actor, revision + 1, json);
    }
    return draft.getDraftRevision();
  }

  /** Publishes a validated execution rule draft as the next immutable rule version. */
  @Transactional
  public Version publish(Scope scope, String actor, long expectedRevision, Spec validated) {
    lock(scope, validated);
    String key = key(scope);
    var draft = entities.find(FormExecutionRuleEntity.class, id(key, 0));
    if (draft == null
        || draft.getDraftRevision() != expectedRevision
        || !draft.getSpecJson().equals(codec.write(validated))) {
      throw changed();
    }
    var previous = latest(key);
    if (previous != null && previous.getDraftRevision() == expectedRevision) {
      return version(previous);
    }
    requireAcyclic(scope, key, validated);
    var published =
        row(scope, key, previous == null ? 1 : Math.incrementExact(previous.getVersion()));
    update(published, actor, expectedRevision, draft.getSpecJson());
    entities.persist(published);
    return version(published);
  }

  /** Freezes the latest published execution rule onto an accepted form submission. */
  @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
  public AcceptedFormSubmission freeze(AcceptedFormSubmission accepted) {
    var command = accepted.command();
    var scope =
        new Scope(
            accepted.form(),
            new Binding(
                accepted.form().formVersion(),
                command.definitionId(),
                command.definitionVersion()));
    var published = latest(key(scope));
    if (published != null) {
      return accepted.withPublishedRule(
          FormExecutionRules.compile(scope, spec(published), published.getVersion()));
    }
    return accepted;
  }

  /** Loads the latest published record-lifecycle execution rule for the form version, if any. */
  public Spec publishedRecordLifecycle(PublishedApplicationForm form) {
    var published = latest(key(new Scope(form, Binding.recordLifecycle(form.formVersion()))));
    return published == null ? null : spec(published);
  }

  /** Loads the latest published execution rule per binding for a page/form (for schedule callbacks). */
  public List<Spec> latestPublishedForPage(
      String tenantId, String applicationId, String pageId, String formId) {
    return entities
        .createQuery(
            "from FormExecutionRuleEntity r where r.tenantId = :tenant"
                + " and r.applicationId = :app and r.pageId = :page and r.formId = :form"
                + " and r.version > 0 and r.version = (select max(v.version) from"
                + " FormExecutionRuleEntity v where v.bindingId = r.bindingId)",
            FormExecutionRuleEntity.class)
        .setParameter("tenant", tenantId)
        .setParameter("app", applicationId)
        .setParameter("page", pageId)
        .setParameter("form", formId)
        .setMaxResults(50)
        .getResultList()
        .stream()
        .map(this::spec)
        .toList();
  }

  /** Loads the latest published execution rule specifications for the given workflow definitions. */
  public List<Spec> publishedFor(PublishedApplicationForm form, List<BoundVersion> definitions) {
    if (definitions.isEmpty()) {
      return List.of();
    }
    var keys =
        definitions.stream()
            .map(
                definition ->
                    key(
                        new Scope(
                            form,
                            new Binding(
                                form.formVersion(), definition.id(), definition.version()))))
            .distinct()
            .toList();
    return entities
        .createQuery(
            "from FormExecutionRuleEntity r where r.bindingId in :bindings and r.version > 0 and"
                + " r.version = (select max(v.version) from FormExecutionRuleEntity v where"
                + " v.bindingId = r.bindingId)",
            FormExecutionRuleEntity.class)
        .setParameter("bindings", keys)
        .getResultList()
        .stream()
        .map(this::spec)
        .toList();
  }

  private long countBindings(PublishedApplicationForm form) {
    return entities
        .createQuery(
            "select count(r) from FormExecutionRuleEntity r where"
                + " r.tenantId = :tenant and r.applicationId = :app and r.version = 0",
            Long.class)
        .setParameter("tenant", form.tenantId())
        .setParameter("app", form.applicationId())
        .getSingleResult();
  }

  private void requireAcyclic(Scope scope, String key, Spec proposed) {
    var targets = receipts(proposed);
    if (targets.isEmpty()) {
      return;
    }
    var form = scope.form();
    var rulesByApp =
        new java.util.HashMap<String, java.util.Map<String, List<FormExecutionRuleEntity>>>();
    var totalLoaded = new int[] {0};
    java.util.function.Function<String, java.util.Map<String, List<FormExecutionRuleEntity>>>
        loadApp =
            appId ->
                rulesByApp.computeIfAbsent(
                    appId,
                    id -> {
                      var active =
                          entities
                              .createQuery(
                                  "from FormExecutionRuleEntity r where r.tenantId = :tenant"
                                      + " and r.applicationId = :app and r.bindingId <> :binding"
                                      + " and r.version > 0 and r.version = (select max(v.version)"
                                      + " from FormExecutionRuleEntity v where v.bindingId ="
                                      + " r.bindingId)",
                                  FormExecutionRuleEntity.class)
                              .setParameter("tenant", form.tenantId())
                              .setParameter("app", id)
                              .setParameter("binding", key)
                              .setMaxResults(MAX_APPLICATION_BINDINGS + 1)
                              .getResultList();
                      totalLoaded[0] += active.size();
                      if (active.size() > MAX_APPLICATION_BINDINGS
                          || totalLoaded[0] > MAX_APPLICATION_BINDINGS * 4) {
                        throw FormApprovalMapping.invalid("Too many active execution rules");
                      }
                      return active.stream()
                          .collect(
                              java.util.stream.Collectors.groupingBy(
                                  FormExecutionRuleEntity::getPageId));
                    });
    var pending = new ArrayDeque<String[]>();
    var visited = new HashSet<String>();
    targets.forEach(
        receipt ->
            pending.add(
                new String[] {
                  receipt.effectiveTargetApplicationId(form.applicationId()),
                  receipt.targetPageId()
                }));
    while (!pending.isEmpty()) {
      String[] node = pending.removeFirst();
      String appId = node[0];
      String page = node[1];
      if (form.pageId().equals(page)) {
        throw FormApprovalMapping.invalid("Execution rule would create a cycle");
      }
      if (!visited.add(appId + ":" + page)) {
        continue;
      }
      for (var binding : loadApp.apply(appId).getOrDefault(page, List.of())) {
        receipts(spec(binding))
            .forEach(
                receipt ->
                    pending.add(
                        new String[] {
                          receipt.effectiveTargetApplicationId(binding.getApplicationId()),
                          receipt.targetPageId()
                        }));
      }
    }
  }

  private static List<org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Receipt> receipts(
      Spec spec) {
    if (spec.receipt() != null) {
      return List.of(spec.receipt());
    }
    if (spec.plan() == null) {
      return List.of();
    }
    return spec.plan().steps().stream()
        .filter(step -> step.action() != null && step.action().receipt() != null)
        .map(step -> step.action().receipt())
        .toList();
  }

  private void lock(Scope scope, Spec spec) {
    var form = scope.form();
    applications.requireApplicationForUpdate(form.tenantId(), form.applicationId());
    var owner =
        entities.find(ApplicationFormEntity.class, form.formId(), LockModeType.PESSIMISTIC_WRITE);
    if (owner == null
        || !owner.getTenantId().equals(form.tenantId())
        || !owner.getApplicationId().equals(form.applicationId())) {
      throw changed();
    }
    requireBinding(
        form.tenantId(), form.applicationId(), form.pageId(), form.formId(), form.formVersion());
    for (var target : receipts(spec)) {
      String targetApp = target.effectiveTargetApplicationId(form.applicationId());
      if (!form.applicationId().equals(targetApp)) {
        applications.requireApplication(form.tenantId(), targetApp);
      }
      requireBinding(
          form.tenantId(),
          targetApp,
          target.targetPageId(),
          target.targetFormId(),
          target.targetFormVersion());
    }
    for (var related : relatedTargets(spec)) {
      requireBinding(
          form.tenantId(),
          related.targetApplicationId(),
          related.targetPageId(),
          related.targetFormId(),
          related.targetFormVersion());
    }
  }

  private static List<org.simplepoint.plugin.app.form.api.model.FormExecutionPlan.RelatedTarget>
      relatedTargets(Spec spec) {
    if (spec.plan() == null) {
      return List.of();
    }
    return spec.plan().steps().stream()
        .filter(step -> step.writeback() != null && step.writeback().relatedTarget() != null)
        .map(step -> step.writeback().relatedTarget())
        .toList();
  }

  private void requireBinding(
      String tenantId, String applicationId, String page, String form, int version) {
    FormResourceLifecycleGuard.requireAvailable(entities, tenantId, page);
    var active = pages.requireActiveBinding(tenantId, applicationId, page);
    if (!form.equals(active.formId()) || version != active.formVersion()) {
      throw changed();
    }
  }

  private FormExecutionRuleEntity latest(String key) {
    return entities
        .createQuery(
            "from FormExecutionRuleEntity r where r.bindingId = :binding"
                + " and r.version > 0 order by r.version desc",
            FormExecutionRuleEntity.class)
        .setParameter("binding", key)
        .setMaxResults(1)
        .getResultList()
        .stream()
        .findFirst()
        .orElse(null);
  }

  private String key(Scope scope) {
    var form = scope.form();
    return codec.fingerprint(
        List.of(
            "app.form.execution.v1",
            form.tenantId(),
            form.applicationId(),
            form.pageId(),
            form.formId(),
            scope.binding()));
  }

  private String id(String key, int version) {
    return codec.fingerprint(List.of(key, version));
  }

  private FormExecutionRuleEntity row(Scope scope, String key, int version) {
    var form = scope.form();
    var row = new FormExecutionRuleEntity();
    row.setId(id(key, version));
    row.setBindingId(key);
    row.setTenantId(form.tenantId());
    row.setApplicationId(form.applicationId());
    row.setPageId(form.pageId());
    row.setFormId(form.formId());
    row.setVersion(version);
    return row;
  }

  private void update(FormExecutionRuleEntity row, String actor, long draftRevision, String json) {
    row.setDraftRevision(draftRevision);
    row.setSpecJson(json);
    row.setModifiedAt(clock.instant());
    row.setModifiedBy(actor);
  }

  private Spec spec(FormExecutionRuleEntity row) {
    return codec.read(row.getSpecJson(), Spec.class);
  }

  private Version version(FormExecutionRuleEntity row) {
    return new Version(row.getVersion(), spec(row), row.getModifiedAt());
  }

  static ApplicationFormException changed() {
    return new ApplicationFormException(
        ApplicationFormErrorCode.DRAFT_REVISION_CONFLICT,
        "The execution draft or its binding has changed");
  }

  record Scope(PublishedApplicationForm form, Binding binding) {}
}
