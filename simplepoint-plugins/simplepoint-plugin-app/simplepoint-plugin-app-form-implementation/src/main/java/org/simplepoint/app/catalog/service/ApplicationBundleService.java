package org.simplepoint.app.catalog.service;

import static org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources.CREATE_APPLICATION;
import static org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources.CREATE_FORM;
import static org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources.CREATE_PAGE;
import static org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources.EDIT_FORM;
import static org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources.VIEW;
import static org.simplepoint.plugin.app.form.service.ApplicationWorkbenchAccess.allowed;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.api.locale.LocalizedTexts;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Application;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Bundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Directory;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ExportSource;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Form;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ImportCommand;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ImportOverrides;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ImportResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Navigation;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Page;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.PagePlacement;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Preview;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindItem;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindKind;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.TargetScope;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormStatus;
import org.simplepoint.plugin.app.form.api.model.ApplicationNavigation;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormPresentation;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition;
import org.simplepoint.plugin.app.form.component.ReferenceComponentContributor;
import org.simplepoint.plugin.app.form.entity.ApplicationFormDraftEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormVersionEntity;
import org.simplepoint.plugin.app.form.entity.FormExecutionRuleEntity;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplication;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplicationPage;
import org.simplepoint.plugin.app.form.service.FormDocumentCodec;
import org.simplepoint.plugin.app.form.service.FormDocumentCodec.EncodedDocument;
import org.simplepoint.plugin.app.form.service.FormDocumentValidator;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Exports portable workspace application bundles, runs server-side dry-run import previews, and
 * atomically imports bundles as fresh draft applications without cross-service side effects.
 */
@Service
@Transactional(readOnly = true)
public class ApplicationBundleService {

  private static final Pattern PAGE_KEY = Pattern.compile("[a-z][a-z0-9_-]{0,63}");
  private static final Pattern DIRECTORY_KEY = Pattern.compile("[A-Za-z0-9_-]{1,64}");
  private static final Pattern FORM_CODE = Pattern.compile("[a-z][a-z0-9_]{0,62}");
  private static final Pattern ICON_NAME = Pattern.compile("[A-Za-z0-9]{1,60}");
  private static final int MAX_NAME_LENGTH = 100;
  private static final int MAX_FORM_NAME_LENGTH = 120;
  private static final int MAX_DESCRIPTION_LENGTH = 500;
  private static final int MAX_DIRECTORY_DEPTH = 7;

  private final EntityManager em;
  private final FormDocumentCodec documentCodec;
  private final FormDocumentValidator documentValidator;
  private final ApplicationBundleCodec bundleCodec;

  /** Creates the application bundle export/import service. */
  public ApplicationBundleService(
      final EntityManager em,
      final FormDocumentCodec documentCodec,
      final FormDocumentValidator documentValidator,
      final ApplicationBundleCodec bundleCodec) {
    this.em = em;
    this.documentCodec = documentCodec;
    this.documentValidator = documentValidator;
    this.bundleCodec = bundleCodec;
  }

  /**
   * Exports one tenant-owned application as a self-contained portable bundle.
   *
   * <p>All tenant identifiers, actor identifiers, database UUIDs, published resource IDs, physical
   * model IDs, business records, and external client subscriptions are stripped. Runtime-bound
   * references (form relations, inverse views, related calculations, execution rules, and managed
   * navigation directories) are summarized as read-only rebind advisories.
   */
  public Bundle exportBundle(final String applicationId, final ExportSource requestedSource) {
    requireExportAccess();
    String tenantId = tenantId();
    final ExportSource source = requestedSource == null ? ExportSource.DRAFT : requestedSource;
    WorkspaceApplication app = findApplication(tenantId, applicationId);
    if ("DELETING".equals(app.getStatus())) {
      throw exportUnavailable("Applications being removed cannot be exported");
    }

    List<WorkspaceApplicationPage> pageEntities = pages(tenantId, app.getId());
    if (pageEntities.isEmpty()) {
      throw exportUnavailable("Application has no pages to export");
    }
    List<ApplicationFormEntity> allFormEntities = forms(tenantId, app.getId());
    Map<String, String> formCodeById = new HashMap<>();
    for (ApplicationFormEntity form : allFormEntities) {
      formCodeById.put(form.getId(), form.getCode());
    }

    List<RebindItem> rebindItems = new ArrayList<>();
    List<Form> exportedForms =
        exportForms(tenantId, app.getId(), source, allFormEntities, formCodeById, rebindItems);
    if (source == ExportSource.PUBLISHED && exportedForms.isEmpty()) {
      throw exportUnavailable("No published form versions are available for export");
    }
    Set<String> exportedFormCodes = new HashSet<>();
    for (Form form : exportedForms) {
      exportedFormCodes.add(form.code());
    }

    Map<String, String> pageKeyById = assignPageKeys(app, pageEntities);
    List<Page> exportedPages = new ArrayList<>();
    for (WorkspaceApplicationPage page : pageEntities) {
      String candidateCode = page.getFormId() == null ? null : formCodeById.get(page.getFormId());
      String boundFormCode =
          candidateCode != null && exportedFormCodes.contains(candidateCode) ? candidateCode : null;
      exportedPages.add(
          new Page(
              pageKeyById.get(page.getId()),
              page.getKind(),
              page.getName(),
              page.getNameLocalization(),
              page.getDescription(),
              page.getSortOrder(),
              boundFormCode));
    }

    Navigation navigation = exportNavigation(app, pageKeyById, rebindItems);
    exportExecutionRuleAdvisories(
        tenantId, app.getId(), source, pageKeyById, formCodeById, rebindItems);

    Application appMeta =
        new Application(
            app.getName(),
            app.getNameLocalization(),
            app.getDescription(),
            app.getIcon(),
            app.isNavigationGroup());
    List<RebindItem> boundedRebinds =
        rebindItems.size() > ApplicationBundle.MAX_REBIND_ITEMS
            ? rebindItems.subList(0, ApplicationBundle.MAX_REBIND_ITEMS)
            : rebindItems;

    Bundle unsigned =
        new Bundle(
            ApplicationBundle.FORMAT_VERSION,
            source,
            Instant.now(),
            null,
            appMeta,
            exportedPages,
            navigation,
            exportedForms,
            boundedRebinds);
    String checksum = bundleCodec.computeChecksum(unsigned);
    return new Bundle(
        unsigned.formatVersion(),
        unsigned.source(),
        unsigned.exportedAt(),
        checksum,
        unsigned.application(),
        unsigned.pages(),
        unsigned.navigation(),
        unsigned.forms(),
        unsigned.rebindItems());
  }

  /** Validates an uploaded bundle on the server and returns a dry-run preview without writing. */
  public Preview previewImport(final ImportCommand command) {
    requireImportAccess();
    tenantId();
    ValidatedImport plan = validateImport(command);
    return new Preview(
        plan.bundle().formatVersion(),
        plan.bundle().source(),
        true,
        plan.name(),
        plan.nameLocalization(),
        plan.pages().size(),
        plan.forms().size(),
        plan.directoryCount(),
        plan.forms().stream().map(PreparedForm::code).toList(),
        plan.rebindItems());
  }

  /**
   * Atomically imports a validated bundle as a brand-new draft application in the active tenant.
   *
   * <p>All pages and forms start in {@code DRAFT} status with zero cross-service side effects.
   */
  @Transactional
  public ImportResult importBundle(final ImportCommand command) {
    requireImportAccess();
    String tenantId = tenantId();
    final String actorId = actorId();
    ValidatedImport plan = validateImport(command);

    final Instant now = Instant.now();
    String applicationId = UUID.randomUUID().toString();
    Map<String, String> pageIdsByKey = new LinkedHashMap<>();
    String mainPageId = null;
    for (Page page : plan.pages()) {
      String pageId = UUID.randomUUID().toString();
      pageIdsByKey.put(page.pageKey(), pageId);
      if ("MAIN".equals(page.kind())) {
        mainPageId = pageId;
      }
    }

    WorkspaceApplication app = new WorkspaceApplication();
    app.setId(applicationId);
    app.setTenantId(tenantId);
    app.setName(plan.name());
    app.setNameLocalization(plan.nameLocalization());
    app.setDescription(plan.description());
    app.setIcon(plan.icon());
    app.setNavigationGroup(plan.navigationGroup());
    app.setNavigationDefinition(null);
    app.setNavigationPending(null);
    app.setNavigationRevision(0L);
    app.setStatus("DRAFT");
    app.setMainPageId(mainPageId);
    app.setCreatedBy(actorId);
    app.setCreatedAt(now);
    app.setUpdatedAt(now);
    em.persist(app);

    int sortOrder = 0;
    for (Page page : plan.pages()) {
      WorkspaceApplicationPage entity = new WorkspaceApplicationPage();
      entity.setId(pageIdsByKey.get(page.pageKey()));
      entity.setTenantId(tenantId);
      entity.setApplicationId(applicationId);
      entity.setKind(page.kind());
      entity.setName(page.name());
      entity.setNameLocalization(localizedName(page.name(), page.nameLocalization()));
      entity.setDescription(page.description());
      entity.setSortOrder("MAIN".equals(page.kind()) ? 0 : sortOrder);
      entity.setStatus("DRAFT");
      entity.setPublicationGeneration(0L);
      entity.setCreatedAt(now);
      entity.setUpdatedAt(now);
      em.persist(entity);
      sortOrder += 10;
    }

    for (PreparedForm prepared : plan.forms()) {
      String formId = UUID.randomUUID().toString();
      ApplicationFormEntity form = new ApplicationFormEntity();
      form.setId(formId);
      form.setTenantId(tenantId);
      form.setApplicationId(applicationId);
      form.setCode(prepared.code());
      form.setName(prepared.name());
      form.setDescription(prepared.description());
      form.setStatus(ApplicationFormStatus.DRAFT);
      form.setDraftRevision(0L);
      form.setLatestVersion(0);
      form.setPublishedVersion(null);
      form.setWritePolicyVersion(0L);
      form.setPhysicalModelId(null);
      form.setCreatedBy(actorId);
      form.setCreatedAt(now);
      form.setUpdatedAt(now);

      ApplicationFormDraftEntity draft = new ApplicationFormDraftEntity();
      draft.setFormId(formId);
      draft.setTenantId(tenantId);
      draft.setRevision(0L);
      draft.setDocumentJson(prepared.encoded().json());
      draft.setChecksum(prepared.encoded().checksum());
      draft.setUpdatedBy(actorId);
      draft.setUpdatedAt(now);

      em.persist(form);
      em.persist(draft);
    }

    em.flush();
    return new ImportResult(
        applicationId,
        app.getName(),
        app.getNameLocalization(),
        app.getStatus(),
        plan.pages().size(),
        plan.forms().size(),
        plan.rebindItems());
  }

  private List<Form> exportForms(
      final String tenantId,
      final String applicationId,
      final ExportSource source,
      final List<ApplicationFormEntity> allForms,
      final Map<String, String> formCodeById,
      final List<RebindItem> rebindItems) {
    List<Form> exported = new ArrayList<>();
    for (ApplicationFormEntity form : allForms) {
      if (form.getStatus() == ApplicationFormStatus.ARCHIVED) {
        continue;
      }
      String documentJson;
      if (source == ExportSource.PUBLISHED) {
        if (form.getPublishedVersion() == null) {
          continue;
        }
        documentJson = loadVersionJson(tenantId, form.getId(), form.getPublishedVersion());
      } else {
        documentJson = loadDraftJson(tenantId, form.getId());
      }
      if (documentJson == null) {
        continue;
      }
      ApplicationFormDocument rawDocument = documentCodec.decode(documentJson);
      ApplicationFormDocument portableDocument =
          sanitizeDocumentForExport(
              applicationId, form.getCode(), rawDocument, formCodeById, rebindItems);
      exported.add(
          new Form(form.getCode(), form.getName(), form.getDescription(), portableDocument));
    }
    return exported;
  }

  private ApplicationFormDocument sanitizeDocumentForExport(
      final String applicationId,
      final String formCode,
      final ApplicationFormDocument document,
      final Map<String, String> formCodeById,
      final List<RebindItem> rebindItems) {
    for (FormRelationDefinition relation : document.relations()) {
      if (relation.retired()) {
        continue;
      }
      boolean sameApp =
          applicationId != null && applicationId.equals(relation.target().applicationId());
      String targetCode = sameApp ? formCodeById.get(relation.target().formId()) : null;
      String fieldId =
          relation.sourceField() == null ? null : relation.sourceField().fieldId();
      String detailId =
          relation.sourceField() == null ? null : relation.sourceField().detailId();
      rebindItems.add(
          new RebindItem(
              RebindKind.FORM_RELATION,
              sameApp ? TargetScope.SAME_APPLICATION : TargetScope.EXTERNAL_APPLICATION,
              formCode,
              null,
              relation.relationId(),
              fieldId,
              detailId,
              targetCode,
              relation.cardinality().name()));
    }

    FormPresentation sanitizedPresentation = null;
    if (document.presentation() != null) {
      FormPresentation presentation = document.presentation();
      for (var inverse : presentation.inverseViews()) {
        boolean sameApp =
            applicationId != null && applicationId.equals(inverse.source().applicationId());
        String sourceCode = sameApp ? formCodeById.get(inverse.source().formId()) : null;
        rebindItems.add(
            new RebindItem(
                RebindKind.INVERSE_VIEW,
                sameApp ? TargetScope.SAME_APPLICATION : TargetScope.EXTERNAL_APPLICATION,
                formCode,
                null,
                inverse.viewId(),
                null,
                null,
                sourceCode,
                inverse.sourceRelationId()));
      }
      for (var calculation : presentation.relatedCalculations()) {
        rebindItems.add(
            new RebindItem(
                RebindKind.RELATED_CALCULATION,
                TargetScope.SAME_APPLICATION,
                formCode,
                null,
                calculation.fieldId(),
                calculation.fieldId(),
                null,
                null,
                calculation.inputs().size() + " inputs"));
      }
      sanitizedPresentation =
          new FormPresentation(presentation.listFieldOrder(), presentation.labelWidth());
    }

    List<FormFieldDefinition> sanitizedFields =
        sanitizeRootReferenceFields(document.fields(), document.scenes());
    List<FormDetailDefinition> sanitizedDetails =
        sanitizeDetailReferenceFields(document.details());

    return new ApplicationFormDocument(
        document.contractVersion(),
        sanitizedFields,
        document.indexes(),
        document.scenes(),
        document.rules(),
        sanitizedDetails,
        document.constraints(),
        sanitizedPresentation,
        List.of());
  }

  private List<FormFieldDefinition> sanitizeRootReferenceFields(
      final List<FormFieldDefinition> fields, final List<FormSceneDefinition> scenes) {
    if (fields.isEmpty()) {
      return fields;
    }
    Set<String> mountedReferenceFields = new HashSet<>();
    for (FormSceneDefinition scene : scenes) {
      collectReferenceComponentFields(scene.root(), mountedReferenceFields);
    }
    boolean modified = false;
    List<FormFieldDefinition> updated = new ArrayList<>(fields.size());
    for (FormFieldDefinition field : fields) {
      if (field.storageMode() == FormStorageMode.REFERENCE
          && field.storageRequired()
          && field.defaultValue() == null
          && !mountedReferenceFields.contains(field.fieldId())) {
        updated.add(rebuildField(field, field.storageMode(), false));
        modified = true;
      } else {
        updated.add(field);
      }
    }
    return modified ? updated : fields;
  }

  private static void collectReferenceComponentFields(
      final FormComponentDefinition component, final Set<String> fieldIds) {
    if (component == null) {
      return;
    }
    if (ReferenceComponentContributor.TYPE.equals(component.componentType())
        && component.fieldId() != null) {
      fieldIds.add(component.fieldId());
    }
    for (FormComponentDefinition child : component.children()) {
      collectReferenceComponentFields(child, fieldIds);
    }
  }

  private List<FormDetailDefinition> sanitizeDetailReferenceFields(
      final List<FormDetailDefinition> details) {
    if (details.isEmpty()) {
      return details;
    }
    List<FormDetailDefinition> updated = new ArrayList<>(details.size());
    for (FormDetailDefinition detail : details) {
      boolean detailModified = false;
      List<FormFieldDefinition> fields = new ArrayList<>(detail.fields().size());
      for (FormFieldDefinition field : detail.fields()) {
        if (field.storageMode() == FormStorageMode.REFERENCE) {
          // Detail REFERENCE fields require an active FormRelationDefinition in
          // FormDocumentValidator. Convert detached detail references to STORED until rebound.
          fields.add(rebuildField(field, FormStorageMode.STORED, false));
          detailModified = true;
        } else {
          fields.add(field);
        }
      }
      updated.add(
          detailModified
              ? new FormDetailDefinition(
                  detail.detailId(),
                  detail.storageCode(),
                  detail.label(),
                  fields,
                  detail.indexes(),
                  detail.labelLocalization())
              : detail);
    }
    return updated;
  }

  private static FormFieldDefinition rebuildField(
      final FormFieldDefinition field,
      final FormStorageMode storageMode,
      final boolean storageRequired) {
    return new FormFieldDefinition(
        field.fieldId(),
        field.storageCode(),
        field.label(),
        field.storageLabel(),
        field.type(),
        storageMode,
        field.submitRequired(),
        storageRequired,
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

  private Navigation exportNavigation(
      final WorkspaceApplication app,
      final Map<String, String> pageKeyById,
      final List<RebindItem> rebindItems) {
    if (app.getNavigationDefinition() == null || app.getNavigationDefinition().isBlank()) {
      return null;
    }
    ApplicationNavigation stored =
        bundleCodec.decode(app.getNavigationDefinition(), ApplicationNavigation.class);
    Map<String, String> dirKeyById = new LinkedHashMap<>();
    int index = 1;
    for (ApplicationNavigation.Directory dir : stored.directories()) {
      dirKeyById.put(dir.id(), "dir_" + index++);
    }
    List<Directory> directories = new ArrayList<>();
    for (ApplicationNavigation.Directory dir : stored.directories()) {
      String key = dirKeyById.get(dir.id());
      String parentKey = dir.parentId() == null ? null : dirKeyById.get(dir.parentId());
      directories.add(new Directory(key, parentKey, dir.name(), dir.icon(), dir.sort()));
      rebindItems.add(
          new RebindItem(
              RebindKind.NAVIGATION_DIRECTORY,
              TargetScope.SAME_APPLICATION,
              null,
              null,
              key,
              null,
              null,
              null,
              dir.name() == null ? key : dir.name().defaultValue()));
    }
    List<PagePlacement> placements = new ArrayList<>();
    for (ApplicationNavigation.Page page : stored.pages()) {
      String pageKey = pageKeyById.get(page.id());
      if (pageKey == null) {
        continue;
      }
      String dirKey = page.directoryId() == null ? null : dirKeyById.get(page.directoryId());
      placements.add(new PagePlacement(pageKey, dirKey, page.name(), page.sort()));
    }
    return new Navigation(directories, placements);
  }

  private void exportExecutionRuleAdvisories(
      final String tenantId,
      final String applicationId,
      final ExportSource source,
      final Map<String, String> pageKeyById,
      final Map<String, String> formCodeById,
      final List<RebindItem> rebindItems) {
    List<FormExecutionRuleEntity> rules =
        em.createQuery(
                "from FormExecutionRuleEntity r where r.tenantId = :tenant and"
                    + " r.applicationId = :app order by r.pageId asc, r.formId asc,"
                    + " r.version desc",
                FormExecutionRuleEntity.class)
            .setParameter("tenant", tenantId)
            .setParameter("app", applicationId)
            .getResultList();
    Map<String, FormExecutionRuleEntity> latestByBinding = new LinkedHashMap<>();
    for (FormExecutionRuleEntity rule : rules) {
      if (source == ExportSource.PUBLISHED && rule.getVersion() <= 0) {
        continue;
      }
      FormExecutionRuleEntity existing = latestByBinding.get(rule.getBindingId());
      if (existing == null) {
        latestByBinding.put(rule.getBindingId(), rule);
      } else if (source == ExportSource.DRAFT
          && rule.getVersion() == 0
          && existing.getVersion() != 0) {
        latestByBinding.put(rule.getBindingId(), rule);
      }
    }
    for (FormExecutionRuleEntity rule : latestByBinding.values()) {
      FormExecutionRule.Spec spec;
      try {
        spec = bundleCodec.decode(rule.getSpecJson(), FormExecutionRule.Spec.class);
      } catch (ApplicationFormException ignored) {
        continue;
      }
      if (spec == null || (spec.action() == FormExecutionRule.Action.NONE && spec.plan() == null)) {
        continue;
      }
      String summary =
          spec.plan() != null
              ? "PLAN:" + spec.plan().steps().size()
              : spec.action().name();
      rebindItems.add(
          new RebindItem(
              RebindKind.EXECUTION_RULE,
              TargetScope.WORKFLOW_OR_EXTERNAL,
              formCodeById.get(rule.getFormId()),
              pageKeyById.get(rule.getPageId()),
              "rule_" + (rebindItems.size() + 1),
              null,
              null,
              null,
              summary));
    }
  }

  private ValidatedImport validateImport(final ImportCommand command) {
    if (command == null || command.bundle() == null) {
      throw bundleInvalid("Application bundle payload is required");
    }
    Bundle bundle = command.bundle();
    if (!ApplicationBundle.FORMAT_VERSION.equals(bundle.formatVersion())) {
      throw bundleInvalid("Unsupported application bundle format version");
    }
    if (bundle.source() == null) {
      throw bundleInvalid("Application bundle export source is required");
    }
    if (!bundleCodec.verifyChecksum(bundle)) {
      throw bundleInvalid("Application bundle checksum verification failed");
    }
    if (bundle.application() == null) {
      throw bundleInvalid("Application metadata is required");
    }
    if (bundle.pages().isEmpty() || bundle.pages().size() > ApplicationBundle.MAX_PAGES) {
      throw bundleInvalid("Application bundle must contain between 1 and 100 pages");
    }
    if (bundle.forms().size() > ApplicationBundle.MAX_FORMS) {
      throw bundleInvalid("Application bundle cannot contain more than 100 forms");
    }
    if (bundle.rebindItems().size() > ApplicationBundle.MAX_REBIND_ITEMS) {
      throw bundleInvalid("Application bundle exceeds the rebind advisory budget");
    }

    ImportOverrides overrides = command.overrides();
    LocalizedText overriddenLocalization =
        overrides != null && overrides.nameLocalization() != null
            ? overrides.nameLocalization()
            : bundle.application().nameLocalization();
    String rawName =
        overrides != null && overrides.name() != null && !overrides.name().isBlank()
            ? overrides.name()
            : overriddenLocalization != null
                    && overriddenLocalization.defaultValue() != null
                    && !overriddenLocalization.defaultValue().isBlank()
                ? overriddenLocalization.defaultValue()
                : bundle.application().name();
    String appName = requireText(rawName, MAX_NAME_LENGTH, "Application name");
    final LocalizedText appNameLocalization = localizedName(appName, overriddenLocalization);
    final String description =
        optionalText(
            overrides != null && overrides.description() != null
                ? overrides.description()
                : bundle.application().description(),
            MAX_DESCRIPTION_LENGTH,
            "Application description");
    final String icon = validateIcon(bundle.application().icon());
    final boolean navigationGroup =
        overrides != null && overrides.navigationGroup() != null
            ? overrides.navigationGroup()
            : bundle.application().navigationGroup();

    List<RebindItem> rebindItems = new ArrayList<>(bundle.rebindItems());
    Set<String> formCodes = new HashSet<>();
    List<PreparedForm> preparedForms = new ArrayList<>(bundle.forms().size());
    for (Form form : bundle.forms()) {
      if (form == null || form.document() == null) {
        throw bundleInvalid("Each bundled form must include a valid form document");
      }
      String code = requireText(form.code(), 63, "Form code");
      if (!FORM_CODE.matcher(code).matches()) {
        throw bundleInvalid("Form code must use lower-case letters, numbers, and underscores");
      }
      if (!formCodes.add(code)) {
        throw bundleInvalid("Duplicate form code in application bundle");
      }
      String formName = requireText(form.name(), MAX_FORM_NAME_LENGTH, "Form name");
      String formDescription =
          optionalText(form.description(), MAX_DESCRIPTION_LENGTH, "Form description");
      // Defense in depth: re-sanitize imported form documents so a hand-edited bundle can never
      // smuggle foreign tenant/application/resource IDs into drafts.
      ApplicationFormDocument sanitized =
          sanitizeDocumentForExport(null, code, form.document(), Map.of(), rebindItems);
      documentValidator.validate(sanitized);
      EncodedDocument encoded = documentCodec.encode(sanitized);
      preparedForms.add(new PreparedForm(code, formName, formDescription, encoded));
    }

    Set<String> pageKeys = new HashSet<>();
    int mainCount = 0;
    List<Page> validatedPages = new ArrayList<>(bundle.pages().size());
    for (Page page : bundle.pages()) {
      if (page == null) {
        throw bundleInvalid("Page entry cannot be null");
      }
      String pageKey = requireText(page.pageKey(), 64, "Page key");
      if (!PAGE_KEY.matcher(pageKey).matches() || !pageKeys.add(pageKey)) {
        throw bundleInvalid("Page key is invalid or duplicated");
      }
      if (!"MAIN".equals(page.kind()) && !"ATTACHED".equals(page.kind())) {
        throw bundleInvalid("Unsupported page kind");
      }
      if ("MAIN".equals(page.kind())) {
        mainCount++;
      }
      String pageName =
          requireText(
              page.nameLocalization() != null
                      && page.nameLocalization().defaultValue() != null
                      && !page.nameLocalization().defaultValue().isBlank()
                  ? page.nameLocalization().defaultValue()
                  : page.name(),
              MAX_NAME_LENGTH,
              "Page name");
      LocalizedText pageLocalization = localizedName(pageName, page.nameLocalization());
      String pageDescription =
          optionalText(page.description(), MAX_DESCRIPTION_LENGTH, "Page description");
      if (page.formCode() != null && !formCodes.contains(page.formCode())) {
        throw bundleInvalid("Page references an unknown form code");
      }
      validatedPages.add(
          new Page(
              pageKey,
              page.kind(),
              pageName,
              pageLocalization,
              pageDescription,
              page.sortOrder(),
              page.formCode()));
    }
    if (mainCount != 1) {
      throw bundleInvalid("Application bundle must contain exactly one MAIN page");
    }
    validatedPages.sort(
        Comparator.comparingInt((Page page) -> "MAIN".equals(page.kind()) ? 0 : 1)
            .thenComparingInt(Page::sortOrder)
            .thenComparing(Page::pageKey));

    int directoryCount = validateNavigation(bundle.navigation(), pageKeys);
    List<RebindItem> deduplicatedRebinds = deduplicateRebindItems(rebindItems);

    return new ValidatedImport(
        bundle,
        appName,
        appNameLocalization,
        description,
        icon,
        navigationGroup,
        validatedPages,
        preparedForms,
        directoryCount,
        deduplicatedRebinds);
  }

  private static int validateNavigation(
      final Navigation navigation, final Set<String> availablePageKeys) {
    if (navigation == null) {
      return 0;
    }
    if (navigation.directories().size() > ApplicationBundle.MAX_DIRECTORIES
        || navigation.pages().size() > ApplicationBundle.MAX_PAGES) {
      throw bundleInvalid("Navigation definition exceeds directory or page bounds");
    }
    Map<String, Directory> directories = new LinkedHashMap<>();
    for (Directory dir : navigation.directories()) {
      if (dir == null
          || dir.key() == null
          || !DIRECTORY_KEY.matcher(dir.key()).matches()
          || directories.containsKey(dir.key())) {
        throw bundleInvalid("Navigation directory key is invalid or duplicated");
      }
      validateIcon(dir.icon());
      if (dir.name() != null) {
        LocalizedTexts.validate(dir.name(), MAX_NAME_LENGTH, 32);
      }
      if (dir.sort() != null && (dir.sort() < 0 || dir.sort() > 1_000_000)) {
        throw bundleInvalid("Navigation sort order is out of bounds");
      }
      directories.put(dir.key(), dir);
    }
    for (Directory dir : directories.values()) {
      Set<String> visited = new HashSet<>();
      Directory cursor = dir;
      while (cursor != null) {
        if (!visited.add(cursor.key()) || visited.size() > MAX_DIRECTORY_DEPTH) {
          throw bundleInvalid("Navigation directories contain a cycle or exceed max depth");
        }
        if (cursor.parentKey() == null) {
          break;
        }
        cursor = directories.get(cursor.parentKey());
        if (cursor == null) {
          throw bundleInvalid("Navigation directory parent does not exist");
        }
      }
    }
    Set<String> seenPages = new HashSet<>();
    for (PagePlacement placement : navigation.pages()) {
      if (placement == null
          || !availablePageKeys.contains(placement.pageKey())
          || !seenPages.add(placement.pageKey())
          || placement.directoryKey() != null
              && !directories.containsKey(placement.directoryKey())) {
        throw bundleInvalid("Navigation page placement is invalid");
      }
      if (placement.name() != null) {
        LocalizedTexts.validate(placement.name(), MAX_NAME_LENGTH, 32);
      }
      if (placement.sort() != null && (placement.sort() < 0 || placement.sort() > 1_000_000)) {
        throw bundleInvalid("Navigation page sort order is out of bounds");
      }
    }
    return directories.size();
  }

  private static List<RebindItem> deduplicateRebindItems(final List<RebindItem> items) {
    List<RebindItem> unique = new ArrayList<>();
    Set<RebindItem> seen = new HashSet<>();
    for (RebindItem item : items) {
      if (item != null && seen.add(item)) {
        unique.add(item);
        if (unique.size() >= ApplicationBundle.MAX_REBIND_ITEMS) {
          break;
        }
      }
    }
    return unique;
  }

  private static Map<String, String> assignPageKeys(
      final WorkspaceApplication app, final List<WorkspaceApplicationPage> pages) {
    Map<String, String> keys = new LinkedHashMap<>();
    int attachedIndex = 1;
    for (WorkspaceApplicationPage page : pages) {
      if (page.getId().equals(app.getMainPageId()) || "MAIN".equals(page.getKind())) {
        keys.put(page.getId(), "main");
      } else {
        keys.put(page.getId(), "page_" + attachedIndex++);
      }
    }
    return keys;
  }

  private WorkspaceApplication findApplication(
      final String tenantId, final String applicationId) {
    if (applicationId == null || applicationId.isBlank() || applicationId.length() > 36) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.APPLICATION_NOT_FOUND, "Application not found");
    }
    WorkspaceApplication app = em.find(WorkspaceApplication.class, applicationId);
    if (app == null || !tenantId.equals(app.getTenantId())) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.APPLICATION_NOT_FOUND, "Application not found");
    }
    return app;
  }

  private List<WorkspaceApplicationPage> pages(final String tenantId, final String applicationId) {
    return em.createQuery(
            "from WorkspaceApplicationPage p where p.tenantId = :tenant and"
                + " p.applicationId = :app order by p.sortOrder asc, p.id asc",
            WorkspaceApplicationPage.class)
        .setParameter("tenant", tenantId)
        .setParameter("app", applicationId)
        .getResultList();
  }

  private List<ApplicationFormEntity> forms(final String tenantId, final String applicationId) {
    return em.createQuery(
            "from ApplicationFormEntity f where f.tenantId = :tenant and"
                + " f.applicationId = :app order by f.code asc, f.id asc",
            ApplicationFormEntity.class)
        .setParameter("tenant", tenantId)
        .setParameter("app", applicationId)
        .getResultList();
  }

  private String loadDraftJson(final String tenantId, final String formId) {
    ApplicationFormDraftEntity draft = em.find(ApplicationFormDraftEntity.class, formId);
    return draft != null && tenantId.equals(draft.getTenantId()) ? draft.getDocumentJson() : null;
  }

  private String loadVersionJson(
      final String tenantId, final String formId, final int versionNumber) {
    return em.createQuery(
            "select v.documentJson from ApplicationFormVersionEntity v where v.tenantId = :tenant"
                + " and v.formId = :form and v.versionNumber = :version",
            String.class)
        .setParameter("tenant", tenantId)
        .setParameter("form", formId)
        .setParameter("version", versionNumber)
        .setMaxResults(1)
        .getResultStream()
        .findFirst()
        .orElse(null);
  }

  private static String tenantId() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    if (context == null || context.getScopeType() != AuthorizationScopeType.TENANT) {
      throw new AccessDeniedException("Tenant workspace required");
    }
    String tenant = context.getAttribute("X-Tenant-Id");
    if (tenant == null || tenant.isBlank()) {
      throw new AccessDeniedException("Tenant workspace required");
    }
    return tenant.trim();
  }

  private static String actorId() {
    AuthorizationContext context = AuthorizationContextHolder.getContext();
    String userId = context == null ? null : context.getUserId();
    if (userId == null || userId.isBlank()) {
      throw new AccessDeniedException("Authenticated actor required");
    }
    return userId.trim();
  }

  private static void requireExportAccess() {
    if (!allowed(VIEW)) {
      throw new AccessDeniedException("Application workbench view permission required");
    }
  }

  private static void requireImportAccess() {
    if (!allowed(VIEW)
        || !allowed(CREATE_APPLICATION)
        || !allowed(CREATE_PAGE)
        || !allowed(CREATE_FORM)
        || !allowed(EDIT_FORM)) {
      throw new AccessDeniedException("Application import permissions required");
    }
  }

  private static String requireText(final String value, final int max, final String label) {
    String trimmed = value == null ? "" : value.trim();
    if (trimmed.isEmpty() || trimmed.codePointCount(0, trimmed.length()) > max) {
      throw bundleInvalid(label + " must be between 1 and " + max + " characters");
    }
    return trimmed;
  }

  private static String optionalText(final String value, final int max, final String label) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String trimmed = value.trim();
    if (trimmed.codePointCount(0, trimmed.length()) > max) {
      throw bundleInvalid(label + " exceeds " + max + " characters");
    }
    return trimmed;
  }

  private static String validateIcon(final String icon) {
    if (icon == null || icon.isBlank()) {
      return null;
    }
    String trimmed = icon.trim();
    if (!ICON_NAME.matcher(trimmed).matches()) {
      throw bundleInvalid("Icon identifier is invalid");
    }
    return trimmed;
  }

  private static LocalizedText localizedName(
      final String fallback, final LocalizedText localized) {
    if (localized == null) {
      return null;
    }
    try {
      LocalizedText candidate =
          Objects.equals(localized.defaultValue(), fallback)
              ? localized
              : new LocalizedText(fallback, localized.defaultLocale(), localized.translations());
      return LocalizedTexts.validate(candidate, MAX_NAME_LENGTH, 32);
    } catch (IllegalArgumentException failure) {
      throw bundleInvalid("Localized text values are invalid");
    }
  }

  private static ApplicationFormException bundleInvalid(final String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.BUNDLE_INVALID, message);
  }

  private static ApplicationFormException exportUnavailable(final String message) {
    return new ApplicationFormException(
        ApplicationFormErrorCode.BUNDLE_EXPORT_UNAVAILABLE, message);
  }

  private record PreparedForm(
      String code, String name, String description, EncodedDocument encoded) {}

  private record ValidatedImport(
      Bundle bundle,
      String name,
      LocalizedText nameLocalization,
      String description,
      String icon,
      boolean navigationGroup,
      List<Page> pages,
      List<PreparedForm> forms,
      int directoryCount,
      List<RebindItem> rebindItems) {}
}
