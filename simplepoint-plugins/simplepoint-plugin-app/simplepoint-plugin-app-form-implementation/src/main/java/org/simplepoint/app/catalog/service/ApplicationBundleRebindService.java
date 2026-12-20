package org.simplepoint.app.catalog.service;

import static org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources.CREATE_APPLICATION;
import static org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources.CREATE_FORM;
import static org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources.CREATE_PAGE;
import static org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources.EDIT_FORM;
import static org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources.VIEW;
import static org.simplepoint.plugin.app.form.service.ApplicationWorkbenchAccess.allowed;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Bundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindEntry;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindKind;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindPreview;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindStatus;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.TargetScope;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationNavigation;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationCardinality;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationField;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationTarget;
import org.simplepoint.plugin.app.form.entity.ApplicationFormDraftEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormEntity;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplication;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplicationPage;
import org.simplepoint.plugin.app.form.service.FormDocumentCodec;
import org.simplepoint.plugin.app.form.service.FormDocumentValidator;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Evaluates and restores same-application navigation trees and form relations from an original
 * portable application bundle after target forms are published.
 */
@Service
public class ApplicationBundleRebindService {

  private final EntityManager em;
  private final ApplicationBundleCodec bundleCodec;
  private final FormDocumentCodec documentCodec;
  private final FormDocumentValidator documentValidator;
  private final ApplicationNavigationService navigationService;
  private final TransactionTemplate writeTx;
  private final TransactionTemplate readTx;

  /** Creates the stateless same-application auto-rebind coordinator. */
  public ApplicationBundleRebindService(
      final EntityManager em,
      final ApplicationBundleCodec bundleCodec,
      final FormDocumentCodec documentCodec,
      final FormDocumentValidator documentValidator,
      final ApplicationNavigationService navigationService,
      final PlatformTransactionManager transactionManager) {
    this.em = em;
    this.bundleCodec = bundleCodec;
    this.documentCodec = documentCodec;
    this.documentValidator = documentValidator;
    this.navigationService = navigationService;
    this.writeTx = new TransactionTemplate(transactionManager);
    this.readTx = new TransactionTemplate(transactionManager);
    this.readTx.setReadOnly(true);
  }

  /** Evaluates which rebind items in the bundle can be restored right now without mutating. */
  public RebindPreview previewRebind(final String applicationId, final Bundle bundle) {
    requireImportAccess();
    validateBundle(bundle);
    String tenantId = tenantId();
    return readTx.execute(status -> evaluate(tenantId, applicationId, bundle));
  }

  /**
   * Restores all currently ready same-application form relations into source drafts and applies
   * portable custom navigation directories through {@link ApplicationNavigationService}.
   */
  public RebindResult applyRebind(final String applicationId, final Bundle bundle) {
    requireImportAccess();
    validateBundle(bundle);
    String tenantId = tenantId();
    String actorId = actorId();

    int relationsRestored =
        Objects.requireNonNullElse(
            writeTx.execute(status -> applyRelations(tenantId, actorId, applicationId, bundle)), 0);

    int navigationRestored = 0;
    if (shouldRestoreNavigation(tenantId, applicationId, bundle)) {
      var restored = buildNavigation(tenantId, applicationId, bundle);
      if (restored != null) {
        var currentNav = navigationService.view(applicationId);
        navigationService.update(
            applicationId, new ApplicationNavigationState.Update(currentNav.revision(), restored));
        navigationRestored = bundle.navigation().directories().size();
      }
    }

    RebindPreview after = readTx.execute(status -> evaluate(tenantId, applicationId, bundle));
    return new RebindResult(
        applicationId,
        relationsRestored + (navigationRestored > 0 ? 1 : 0),
        navigationRestored,
        relationsRestored,
        after == null ? List.of() : after.items());
  }

  private RebindPreview evaluate(
      final String tenantId, final String applicationId, final Bundle bundle) {
    WorkspaceApplication app = requireApplication(tenantId, applicationId);
    List<WorkspaceApplicationPage> appPages = loadPages(tenantId, applicationId);
    List<ApplicationFormEntity> appForms = loadForms(tenantId, applicationId);
    Map<String, ApplicationFormEntity> formByCode = indexFormsByCode(appForms);
    Map<String, WorkspaceApplicationPage> publishedPageByFormId =
        indexPublishedPagesByFormId(appPages);
    Map<String, ApplicationFormDocument> draftDocByFormId =
        loadDraftDocuments(tenantId, appForms);
    Map<String, WorkspaceApplicationPage> pageByKey = matchPagesByKey(bundle, appPages, formByCode);

    List<RebindEntry> entries = new ArrayList<>();
    int ready = 0;
    int waiting = 0;
    int already = 0;
    int manual = 0;

    for (var item : bundle.rebindItems()) {
      RebindStatus status =
          classify(
              item,
              app,
              bundle,
              formByCode,
              publishedPageByFormId,
              draftDocByFormId,
              pageByKey);
      switch (status) {
        case READY -> ready++;
        case WAITING_TARGET_PUBLISH -> waiting++;
        case ALREADY_BOUND -> already++;
        case MANUAL_REQUIRED -> manual++;
        default -> throw new IllegalStateException("Unexpected rebind status: " + status);
      }
      entries.add(
          new RebindEntry(
              item.kind(),
              item.scope(),
              status,
              item.formCode(),
              item.pageKey(),
              item.itemId(),
              item.fieldId(),
              item.detailId(),
              item.targetFormCode(),
              item.summary()));
    }
    return new RebindPreview(applicationId, ready, waiting, already, manual, entries);
  }

  private RebindStatus classify(
      final ApplicationBundle.RebindItem item,
      final WorkspaceApplication app,
      final Bundle bundle,
      final Map<String, ApplicationFormEntity> formByCode,
      final Map<String, WorkspaceApplicationPage> publishedPageByFormId,
      final Map<String, ApplicationFormDocument> draftDocByFormId,
      final Map<String, WorkspaceApplicationPage> pageByKey) {
    if (item.scope() != TargetScope.SAME_APPLICATION) {
      return RebindStatus.MANUAL_REQUIRED;
    }
    if (item.kind() == RebindKind.NAVIGATION_DIRECTORY) {
      if (bundle.navigation() == null || bundle.navigation().directories().isEmpty()) {
        return RebindStatus.MANUAL_REQUIRED;
      }
      if (app.getNavigationDefinition() != null && !app.getNavigationDefinition().isBlank()) {
        return RebindStatus.ALREADY_BOUND;
      }
      return pageByKey.size() == bundle.pages().size()
          ? RebindStatus.READY
          : RebindStatus.MANUAL_REQUIRED;
    }
    if (item.kind() == RebindKind.FORM_RELATION) {
      if (item.formCode() == null || item.targetFormCode() == null || item.itemId() == null) {
        return RebindStatus.MANUAL_REQUIRED;
      }
      ApplicationFormEntity source = formByCode.get(item.formCode());
      ApplicationFormEntity target = formByCode.get(item.targetFormCode());
      if (source == null || target == null) {
        return RebindStatus.MANUAL_REQUIRED;
      }
      ApplicationFormDocument sourceDoc = draftDocByFormId.get(source.getId());
      if (sourceDoc == null) {
        return RebindStatus.MANUAL_REQUIRED;
      }
      boolean exists =
          sourceDoc.relations().stream()
              .anyMatch(rel -> item.itemId().equals(rel.relationId()) && !rel.retired());
      if (exists) {
        return RebindStatus.ALREADY_BOUND;
      }
      WorkspaceApplicationPage targetPage = publishedPageByFormId.get(target.getId());
      if (targetPage == null || targetPage.getResourceId() == null) {
        return RebindStatus.WAITING_TARGET_PUBLISH;
      }
      return RebindStatus.READY;
    }
    return RebindStatus.MANUAL_REQUIRED;
  }

  private int applyRelations(
      final String tenantId,
      final String actorId,
      final String applicationId,
      final Bundle bundle) {
    requireApplication(tenantId, applicationId);
    List<WorkspaceApplicationPage> appPages = loadPages(tenantId, applicationId);
    List<ApplicationFormEntity> appForms = loadForms(tenantId, applicationId);
    Map<String, ApplicationFormEntity> formByCode = indexFormsByCode(appForms);
    Map<String, WorkspaceApplicationPage> publishedPageByFormId =
        indexPublishedPagesByFormId(appPages);

    Map<String, List<ApplicationBundle.RebindItem>> bySourceForm = new LinkedHashMap<>();
    for (var item : bundle.rebindItems()) {
      if (item.kind() == RebindKind.FORM_RELATION
          && item.scope() == TargetScope.SAME_APPLICATION
          && item.formCode() != null
          && item.targetFormCode() != null
          && item.itemId() != null) {
        bySourceForm.computeIfAbsent(item.formCode(), ignored -> new ArrayList<>()).add(item);
      }
    }

    int restoredCount = 0;
    Instant now = Instant.now();
    for (var entry : bySourceForm.entrySet()) {
      ApplicationFormEntity sourceForm = formByCode.get(entry.getKey());
      if (sourceForm == null) {
        continue;
      }
      ApplicationFormEntity lockedForm =
          em.find(ApplicationFormEntity.class, sourceForm.getId(), LockModeType.PESSIMISTIC_WRITE);
      ApplicationFormDraftEntity draft =
          em.find(
              ApplicationFormDraftEntity.class, sourceForm.getId(), LockModeType.PESSIMISTIC_WRITE);
      if (lockedForm == null || draft == null) {
        continue;
      }
      ApplicationFormDocument doc = documentCodec.decode(draft.getDocumentJson());
      List<FormRelationDefinition> relations = new ArrayList<>(doc.relations());
      List<FormFieldDefinition> rootFields = new ArrayList<>(doc.fields());
      List<FormDetailDefinition> details = new ArrayList<>(doc.details());
      int formAdded = 0;

      for (var item : entry.getValue()) {
        boolean already =
            relations.stream()
                .anyMatch(rel -> item.itemId().equals(rel.relationId()) && !rel.retired());
        if (already) {
          continue;
        }
        ApplicationFormEntity targetForm = formByCode.get(item.targetFormCode());
        if (targetForm == null) {
          continue;
        }
        WorkspaceApplicationPage targetPage = publishedPageByFormId.get(targetForm.getId());
        if (targetPage == null || targetPage.getResourceId() == null) {
          continue;
        }
        FormRelationCardinality cardinality = parseCardinality(item.summary(), item.fieldId());
        FormRelationField sourceField =
            cardinality == FormRelationCardinality.MANY_TO_MANY
                ? null
                : new FormRelationField(item.detailId(), item.fieldId());
        if (sourceField != null) {
          if (sourceField.detailId() == null) {
            restoreRootReferenceField(rootFields, sourceField.fieldId());
          } else {
            restoreDetailReferenceField(details, sourceField.detailId(), sourceField.fieldId());
          }
        }
        var target =
            new FormRelationTarget(applicationId, targetForm.getId(), targetPage.getResourceId());
        relations.add(
            new FormRelationDefinition("1", item.itemId(), cardinality, sourceField, target));
        formAdded++;
      }

      if (formAdded == 0) {
        continue;
      }
      ApplicationFormDocument updated =
          new ApplicationFormDocument(
              doc.contractVersion(),
              rootFields,
              doc.indexes(),
              doc.scenes(),
              doc.rules(),
              details,
              doc.constraints(),
              doc.presentation(),
              relations,
              doc.printTemplate());
      documentValidator.validate(updated);
      final FormDocumentCodec.EncodedDocument encoded = documentCodec.encode(updated);
      long nextRevision = lockedForm.getDraftRevision() + 1L;
      lockedForm.setDraftRevision(nextRevision);
      lockedForm.setUpdatedAt(now);
      draft.setRevision(nextRevision);
      draft.setDocumentJson(encoded.json());
      draft.setChecksum(encoded.checksum());
      draft.setUpdatedBy(actorId);
      draft.setUpdatedAt(now);
      restoredCount += formAdded;
    }
    if (restoredCount > 0) {
      em.flush();
    }
    return restoredCount;
  }

  private boolean shouldRestoreNavigation(
      final String tenantId, final String applicationId, final Bundle bundle) {
    if (bundle.navigation() == null || bundle.navigation().directories().isEmpty()) {
      return false;
    }
    return Boolean.TRUE.equals(
        readTx.execute(
            status -> {
              final WorkspaceApplication app = requireApplication(tenantId, applicationId);
              return app.getNavigationDefinition() == null
                  || app.getNavigationDefinition().isBlank();
            }));
  }

  private ApplicationNavigation buildNavigation(
      final String tenantId, final String applicationId, final Bundle bundle) {
    return readTx.execute(
        status -> {
          final WorkspaceApplication app = requireApplication(tenantId, applicationId);
          List<WorkspaceApplicationPage> appPages = loadPages(tenantId, applicationId);
          List<ApplicationFormEntity> appForms = loadForms(tenantId, applicationId);
          Map<String, WorkspaceApplicationPage> pageByKey =
              matchPagesByKey(bundle, appPages, indexFormsByCode(appForms));
          if (pageByKey.size() != bundle.pages().size()) {
            return null;
          }
          Map<String, String> dirIdByKey = new LinkedHashMap<>();
          for (var dir : bundle.navigation().directories()) {
            dirIdByKey.put(dir.key(), UUID.randomUUID().toString());
          }
          List<ApplicationNavigation.Directory> dirs = new ArrayList<>();
          for (var dir : bundle.navigation().directories()) {
            String parentId = dir.parentKey() == null ? null : dirIdByKey.get(dir.parentKey());
            dirs.add(
                new ApplicationNavigation.Directory(
                    dirIdByKey.get(dir.key()),
                    parentId,
                    normalizeLocale(dir.name(), dir.key()),
                    dir.icon(),
                    dir.sort()));
          }
          Map<String, ApplicationBundle.PagePlacement> placementByKey = new HashMap<>();
          for (var placement : bundle.navigation().pages()) {
            placementByKey.put(placement.pageKey(), placement);
          }
          List<ApplicationNavigation.Page> navPages = new ArrayList<>();
          for (var bundlePage : bundle.pages()) {
            WorkspaceApplicationPage actual = pageByKey.get(bundlePage.pageKey());
            if (actual == null) {
              continue;
            }
            var placement = placementByKey.get(bundlePage.pageKey());
            String dirId =
                placement == null || placement.directoryKey() == null
                    ? null
                    : dirIdByKey.get(placement.directoryKey());
            LocalizedText label =
                placement != null && placement.name() != null
                    ? normalizeLocale(placement.name(), actual.getName())
                    : normalizeLocale(actual.getNameLocalization(), actual.getName());
            Integer sort = placement != null ? placement.sort() : actual.getSortOrder();
            navPages.add(new ApplicationNavigation.Page(actual.getId(), dirId, label, sort));
          }
          LocalizedText appLabel = normalizeLocale(app.getNameLocalization(), app.getName());
          return new ApplicationNavigation(null, appLabel, dirs, navPages, app.getDescription());
        });
  }

  private static LocalizedText normalizeLocale(
      final LocalizedText candidate, final String fallbackText) {
    if (candidate == null) {
      return new LocalizedText(fallbackText, "zh-CN", Map.of());
    }
    String locale =
        candidate.defaultLocale() == null || candidate.defaultLocale().isBlank()
            ? "zh-CN"
            : candidate.defaultLocale();
    String text =
        candidate.defaultValue() == null || candidate.defaultValue().isBlank()
            ? fallbackText
            : candidate.defaultValue();
    return new LocalizedText(text, locale, candidate.translations());
  }

  private static FormRelationCardinality parseCardinality(String summary, String fieldId) {
    if (fieldId == null) {
      return FormRelationCardinality.MANY_TO_MANY;
    }
    if (summary != null && summary.contains("ONE_TO_ONE")) {
      return FormRelationCardinality.ONE_TO_ONE;
    }
    return FormRelationCardinality.MANY_TO_ONE;
  }

  private static void restoreRootReferenceField(
      final List<FormFieldDefinition> fields, final String fieldId) {
    for (int i = 0; i < fields.size(); i++) {
      var field = fields.get(i);
      if (field.fieldId().equals(fieldId) && field.storageMode() != FormStorageMode.REFERENCE) {
        fields.set(i, withStorageMode(field, FormStorageMode.REFERENCE));
      }
    }
  }

  private static void restoreDetailReferenceField(
      final List<FormDetailDefinition> details, final String detailId, final String fieldId) {
    for (int i = 0; i < details.size(); i++) {
      var detail = details.get(i);
      if (!detail.detailId().equals(detailId)) {
        continue;
      }
      var updatedFields = new ArrayList<>(detail.fields());
      boolean changed = false;
      for (int j = 0; j < updatedFields.size(); j++) {
        var field = updatedFields.get(j);
        if (field.fieldId().equals(fieldId) && field.storageMode() != FormStorageMode.REFERENCE) {
          updatedFields.set(j, withStorageMode(field, FormStorageMode.REFERENCE));
          changed = true;
        }
      }
      if (changed) {
        details.set(
            i,
            new FormDetailDefinition(
                detail.detailId(),
                detail.storageCode(),
                detail.label(),
                updatedFields,
                detail.indexes(),
                detail.labelLocalization()));
      }
    }
  }

  private static FormFieldDefinition withStorageMode(
      final FormFieldDefinition field, final FormStorageMode mode) {
    return new FormFieldDefinition(
        field.fieldId(),
        field.storageCode(),
        field.label(),
        field.storageLabel(),
        field.type(),
        mode,
        field.submitRequired(),
        field.storageRequired(),
        field.length(),
        field.precision(),
        field.scale(),
        field.defaultValue(),
        field.choices(),
        field.writePolicy(),
        field.validation(),
        field.access(),
        field.calculation(),
        field.labelLocalization(),
        field.serialNumber(),
        field.dynamicDefault());
  }

  private Map<String, WorkspaceApplicationPage> matchPagesByKey(
      final Bundle bundle,
      final List<WorkspaceApplicationPage> appPages,
      final Map<String, ApplicationFormEntity> formByCode) {
    Map<String, String> formCodeById = new HashMap<>();
    formByCode.forEach((code, form) -> formCodeById.put(form.getId(), code));
    Map<String, WorkspaceApplicationPage> matched = new LinkedHashMap<>();
    var usedPageIds = new java.util.HashSet<String>();
    for (var bundlePage : bundle.pages()) {
      WorkspaceApplicationPage candidate = null;
      if (bundlePage.formCode() != null) {
        candidate =
            appPages.stream()
                .filter(p -> !usedPageIds.contains(p.getId()))
                .filter(p -> bundlePage.formCode().equals(formCodeById.get(p.getFormId())))
                .filter(p -> Objects.equals(bundlePage.kind(), p.getKind()))
                .findFirst()
                .orElse(null);
      }
      if (candidate == null) {
        candidate =
            appPages.stream()
                .filter(p -> !usedPageIds.contains(p.getId()))
                .filter(p -> Objects.equals(bundlePage.kind(), p.getKind()))
                .filter(p -> Objects.equals(bundlePage.name(), p.getName()))
                .findFirst()
                .orElse(null);
      }
      if (candidate != null) {
        usedPageIds.add(candidate.getId());
        matched.put(bundlePage.pageKey(), candidate);
      }
    }
    return matched;
  }

  private Map<String, ApplicationFormDocument> loadDraftDocuments(
      final String tenantId, final List<ApplicationFormEntity> appForms) {
    Map<String, ApplicationFormDocument> docs = new HashMap<>();
    for (var form : appForms) {
      var draft = em.find(ApplicationFormDraftEntity.class, form.getId());
      if (draft != null && tenantId.equals(draft.getTenantId())) {
        docs.put(form.getId(), documentCodec.decode(draft.getDocumentJson()));
      }
    }
    return docs;
  }

  private static Map<String, ApplicationFormEntity> indexFormsByCode(
      final List<ApplicationFormEntity> forms) {
    Map<String, ApplicationFormEntity> byCode = new HashMap<>();
    for (var form : forms) {
      byCode.put(form.getCode(), form);
    }
    return byCode;
  }

  private static Map<String, WorkspaceApplicationPage> indexPublishedPagesByFormId(
      final List<WorkspaceApplicationPage> pages) {
    Map<String, WorkspaceApplicationPage> byFormId = new HashMap<>();
    for (var page : pages) {
      if ("PUBLISHED".equals(page.getStatus())
          && page.getFormId() != null
          && page.getResourceId() != null) {
        byFormId.putIfAbsent(page.getFormId(), page);
      }
    }
    return byFormId;
  }

  private WorkspaceApplication requireApplication(
      final String tenantId, final String applicationId) {
    WorkspaceApplication app = em.find(WorkspaceApplication.class, applicationId);
    if (app == null || !tenantId.equals(app.getTenantId())) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.APPLICATION_NOT_FOUND, "Application not found");
    }
    return app;
  }

  private List<WorkspaceApplicationPage> loadPages(
      final String tenantId, final String applicationId) {
    return em.createQuery(
            "from WorkspaceApplicationPage p where p.tenantId = :tenant and p.applicationId = :app"
                + " order by p.sortOrder asc, p.id asc",
            WorkspaceApplicationPage.class)
        .setParameter("tenant", tenantId)
        .setParameter("app", applicationId)
        .getResultList();
  }

  private List<ApplicationFormEntity> loadForms(
      final String tenantId, final String applicationId) {
    return em.createQuery(
            "from ApplicationFormEntity f where f.tenantId = :tenant and f.applicationId = :app"
                + " order by f.code asc",
            ApplicationFormEntity.class)
        .setParameter("tenant", tenantId)
        .setParameter("app", applicationId)
        .getResultList();
  }

  private void validateBundle(final Bundle bundle) {
    if (bundle == null
        || !ApplicationBundle.FORMAT_VERSION.equals(bundle.formatVersion())
        || !bundleCodec.verifyChecksum(bundle)) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.DOCUMENT_INVALID,
          "Application bundle payload or checksum is invalid");
    }
  }

  private static void requireImportAccess() {
    if (!allowed(VIEW)
        || !allowed(CREATE_APPLICATION)
        || !allowed(CREATE_PAGE)
        || !allowed(CREATE_FORM)
        || !allowed(EDIT_FORM)) {
      throw new AccessDeniedException("Application bundle rebind permission required");
    }
  }

  private static String tenantId() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null
        || context.getScopeType() != AuthorizationScopeType.TENANT
        || context.getAttribute("X-Tenant-Id") == null) {
      throw new AccessDeniedException("Active tenant workspace required");
    }
    return context.getAttribute("X-Tenant-Id");
  }

  private static String actorId() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null || context.getUserId() == null || context.getUserId().isBlank()) {
      throw new AccessDeniedException("Authenticated actor required");
    }
    return context.getUserId();
  }
}
