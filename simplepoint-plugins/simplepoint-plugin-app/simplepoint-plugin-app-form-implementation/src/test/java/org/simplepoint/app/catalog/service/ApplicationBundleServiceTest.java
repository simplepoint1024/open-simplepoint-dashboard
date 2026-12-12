package org.simplepoint.app.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.app.form.service.WorkspaceApplicationAccessPort;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.app.form.api.ApplicationFormApiVersion;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Bundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Directory;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ExportSource;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ImportCommand;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ImportOverrides;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ImportResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Navigation;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Preview;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindKind;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.TargetScope;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormStatus;
import org.simplepoint.plugin.app.form.api.model.ApplicationNavigation;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormPresentation;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormSceneType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.relation.FormInverseRelationView;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationCardinality;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationDefinition;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationField;
import org.simplepoint.plugin.app.form.api.model.relation.FormRelationTarget;
import org.simplepoint.plugin.app.form.component.ReferenceComponentContributor;
import org.simplepoint.plugin.app.form.entity.ApplicationFormDraftEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormPageBindingEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormVersionEntity;
import org.simplepoint.plugin.app.form.entity.FormExecutionRuleEntity;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplication;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplicationPage;
import org.simplepoint.plugin.app.form.service.ApplicationFormServiceImpl;
import org.simplepoint.plugin.app.form.service.DefaultFormComponentRegistry;
import org.simplepoint.plugin.app.form.service.FormDocumentCodec;
import org.simplepoint.plugin.app.form.service.FormDocumentValidator;
import org.simplepoint.plugin.app.form.service.FormRequestContext;
import org.springframework.security.access.AccessDeniedException;

/** Verifies portable application bundle export, dry-run preview, and atomic draft import. */
class ApplicationBundleServiceTest {

  private static SessionFactory factory;
  private Session session;
  private ObjectMapper mapper;
  private FormDocumentCodec documentCodec;
  private FormDocumentValidator documentValidator;
  private ApplicationBundleCodec bundleCodec;
  private ApplicationBundleService service;
  private WorkspaceApplicationCatalog catalog;

  @BeforeAll
  static void database() {
    factory =
        new MetadataSources(
                new StandardServiceRegistryBuilder()
                    .applySetting(
                        "hibernate.connection.url", "jdbc:h2:mem:app-bundle;DB_CLOSE_DELAY=-1")
                    .applySetting("hibernate.hbm2ddl.auto", "create-drop")
                    .applySetting(
                        "hibernate.physical_naming_strategy",
                        "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy")
                    .build())
            .addAnnotatedClass(WorkspaceApplication.class)
            .addAnnotatedClass(WorkspaceApplicationPage.class)
            .addAnnotatedClass(ApplicationFormEntity.class)
            .addAnnotatedClass(ApplicationFormDraftEntity.class)
            .addAnnotatedClass(ApplicationFormVersionEntity.class)
            .addAnnotatedClass(ApplicationFormPageBindingEntity.class)
            .addAnnotatedClass(FormExecutionRuleEntity.class)
            .buildMetadata()
            .buildSessionFactory();
  }

  @AfterAll
  static void shutdown() {
    if (factory != null) {
      factory.close();
    }
  }

  @BeforeEach
  void setup() {
    session = factory.openSession();
    session.beginTransaction();
    mapper = new ObjectMapper().registerModule(new JavaTimeModule());
    var registry = new DefaultFormComponentRegistry();
    documentCodec = new FormDocumentCodec(mapper);
    documentValidator = new FormDocumentValidator(registry);
    bundleCodec = new ApplicationBundleCodec(mapper);
    service = new ApplicationBundleService(session, documentCodec, documentValidator, bundleCodec);
    var formService =
        new ApplicationFormServiceImpl(
            session,
            new WorkspaceApplicationAccessPort(session),
            new FormRequestContext(),
            documentValidator,
            documentCodec,
            null,
            null);
    catalog = new WorkspaceApplicationCatalog(session, formService);
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    if (session != null && session.isOpen()) {
      if (session.getTransaction().isActive()) {
        session.getTransaction().rollback();
      }
      session.close();
    }
  }

  @Test
  void exportsAndImportsPortableApplicationAcrossTenantsWithoutLeakingSourceIdentities()
      throws Exception {
    final String sourceTenant = "tenant-source-secret";
    final String sourceActor = "actor-source-secret";
    authenticate(
        sourceTenant,
        sourceActor,
        ApplicationWorkbenchResources.VIEW,
        ApplicationWorkbenchResources.CREATE_APPLICATION,
        ApplicationWorkbenchResources.CREATE_PAGE,
        ApplicationWorkbenchResources.CREATE_FORM,
        ApplicationWorkbenchResources.EDIT_FORM);

    Instant now = Instant.parse("2026-12-01T00:00:00Z");
    final String appId = UUID.randomUUID().toString();
    final String mainPageId = UUID.randomUUID().toString();
    final String secondPageId = UUID.randomUUID().toString();
    final String primaryFormId = UUID.randomUUID().toString();
    final String targetFormId = UUID.randomUUID().toString();
    final String externalAppId = UUID.randomUUID().toString();
    final String externalFormId = UUID.randomUUID().toString();
    final String internalResourceId = "res-internal-secret-1";
    final String externalResourceId = "res-external-secret-2";

    WorkspaceApplication app = new WorkspaceApplication();
    app.setId(appId);
    app.setTenantId(sourceTenant);
    app.setName("通用工单应用");
    app.setNameLocalization(
        new LocalizedText("通用工单应用", "zh-CN", Map.of("en-US", "Generic Ticket App")));
    app.setDescription("跨租户可复用应用");
    app.setIcon("AppstoreOutlined");
    app.setNavigationGroup(true);
    app.setNavigationRevision(2L);
    app.setNavigationDefinition(
        mapper.writeValueAsString(
            new ApplicationNavigation(
                "tenant-parent-secret",
                app.getNameLocalization(),
                List.of(
                    new ApplicationNavigation.Directory(
                        "dir-orig-1",
                        null,
                        new LocalizedText("业务目录", "zh-CN", Map.of("en-US", "Operations")),
                        "FolderOutlined",
                        10)),
                List.of(
                    new ApplicationNavigation.Page(
                        mainPageId,
                        "dir-orig-1",
                        new LocalizedText("工单主页", "zh-CN", Map.of("en-US", "Ticket Home")),
                        10),
                    new ApplicationNavigation.Page(
                        secondPageId,
                        "dir-orig-1",
                        new LocalizedText("客户目录", "zh-CN", Map.of("en-US", "Customers")),
                        20)))));
    app.setStatus("PUBLISHED");
    app.setMainPageId(mainPageId);
    app.setCreatedBy(sourceActor);
    app.setCreatedAt(now);
    app.setUpdatedAt(now);
    session.persist(app);

    WorkspaceApplicationPage mainPage =
        page(
            mainPageId,
            sourceTenant,
            appId,
            "MAIN",
            "工单主页",
            new LocalizedText("工单主页", "zh-CN", Map.of("en-US", "Ticket Home")),
            0,
            primaryFormId,
            1,
            now);
    WorkspaceApplicationPage secondPage =
        page(
            secondPageId,
            sourceTenant,
            appId,
            "ATTACHED",
            "客户目录",
            new LocalizedText("客户目录", "zh-CN", Map.of("en-US", "Customers")),
            10,
            targetFormId,
            1,
            now);
    session.persist(mainPage);
    session.persist(secondPage);

    ApplicationFormDocument targetDoc = simpleDocument("customer_name", "客户名称");
    ApplicationFormDocument primaryDoc =
        documentWithRelations(
            appId, targetFormId, internalResourceId, externalAppId, externalFormId, externalResourceId);
    persistFormWithDraft(
        sourceTenant, sourceActor, appId, primaryFormId, "ticket_form", "工单表单", primaryDoc, now);
    persistFormWithDraft(
        sourceTenant, sourceActor, appId, targetFormId, "customer_form", "客户表单", targetDoc, now);

    FormExecutionRuleEntity rule = new FormExecutionRuleEntity();
    rule.setId(UUID.randomUUID().toString());
    rule.setBindingId("binding-secret-1");
    rule.setTenantId(sourceTenant);
    rule.setApplicationId(appId);
    rule.setPageId(mainPageId);
    rule.setFormId(primaryFormId);
    rule.setVersion(0);
    rule.setDraftRevision(1L);
    rule.setSpecJson(
        mapper.writeValueAsString(
            new FormExecutionRule.Spec(
                FormExecutionRule.Action.REQUEST_EXTERNAL_RESULT,
                null,
                null,
                new FormExecutionRule.External("oauth-client-secret-99"))));
    rule.setModifiedAt(now);
    rule.setModifiedBy(sourceActor);
    session.persist(rule);
    session.flush();

    Bundle exported = service.exportBundle(appId, ExportSource.DRAFT);
    String exportedJson = mapper.writeValueAsString(exported);

    assertThat(exported.formatVersion()).isEqualTo(ApplicationBundle.FORMAT_VERSION);
    assertThat(exported.source()).isEqualTo(ExportSource.DRAFT);
    assertThat(bundleCodec.verifyChecksum(exported)).isTrue();
    assertThat(exported.pages()).hasSize(2);
    assertThat(exported.forms()).hasSize(2);
    assertThat(exported.navigation()).isNotNull();
    assertThat(exported.navigation().directories()).hasSize(1);
    assertThat(exportedJson)
        .doesNotContain(sourceTenant)
        .doesNotContain(sourceActor)
        .doesNotContain(appId)
        .doesNotContain(mainPageId)
        .doesNotContain(secondPageId)
        .doesNotContain(primaryFormId)
        .doesNotContain(targetFormId)
        .doesNotContain(internalResourceId)
        .doesNotContain(externalResourceId)
        .doesNotContain("tenant-parent-secret")
        .doesNotContain("binding-secret-1")
        .doesNotContain("oauth-client-secret-99");

    assertThat(exported.rebindItems())
        .anyMatch(
            item ->
                item.kind() == RebindKind.FORM_RELATION
                    && item.scope() == TargetScope.SAME_APPLICATION
                    && "ticket_form".equals(item.formCode())
                    && "customer_form".equals(item.targetFormCode()))
        .anyMatch(
            item ->
                item.kind() == RebindKind.FORM_RELATION
                    && item.scope() == TargetScope.EXTERNAL_APPLICATION
                    && "ticket_form".equals(item.formCode())
                    && item.targetFormCode() == null)
        .anyMatch(item -> item.kind() == RebindKind.INVERSE_VIEW)
        .anyMatch(item -> item.kind() == RebindKind.EXECUTION_RULE)
        .anyMatch(item -> item.kind() == RebindKind.NAVIGATION_DIRECTORY);

    // Switch to destination tenant and run dry-run preview first (must not write any rows).
    final String destinationTenant = "tenant-destination";
    authenticate(
        destinationTenant,
        "dest-actor",
        ApplicationWorkbenchResources.VIEW,
        ApplicationWorkbenchResources.CREATE_APPLICATION,
        ApplicationWorkbenchResources.CREATE_PAGE,
        ApplicationWorkbenchResources.CREATE_FORM,
        ApplicationWorkbenchResources.EDIT_FORM,
        ApplicationWorkbenchResources.DELETE_APPLICATION,
        ApplicationWorkbenchResources.DELETE_FORM);

    ImportOverrides overrides =
        new ImportOverrides(
            "目标租户工单",
            new LocalizedText("目标租户工单", "zh-CN", Map.of("en-US", "Destination Tickets")),
            "导入后的草稿应用",
            false);
    ImportCommand command = new ImportCommand(exported, overrides);

    Preview preview = service.previewImport(command);
    assertThat(preview.checksumValid()).isTrue();
    assertThat(preview.applicationName()).isEqualTo("目标租户工单");
    assertThat(preview.pageCount()).isEqualTo(2);
    assertThat(preview.formCount()).isEqualTo(2);
    assertThat(preview.navigationDirectoryCount()).isEqualTo(1);
    assertThat(preview.formCodes()).containsExactlyInAnyOrder("customer_form", "ticket_form");
    assertThat(preview.rebindItems()).isNotEmpty();
    Long appsBeforeImport =
        session
            .createQuery(
                "select count(a.id) from WorkspaceApplication a where a.tenantId = :tenant",
                Long.class)
            .setParameter("tenant", destinationTenant)
            .getSingleResult();
    assertThat(appsBeforeImport).isZero();

    ImportResult imported = service.importBundle(command);
    assertThat(imported.status()).isEqualTo("DRAFT");
    assertThat(imported.name()).isEqualTo("目标租户工单");
    assertThat(imported.pageCount()).isEqualTo(2);
    assertThat(imported.formCount()).isEqualTo(2);
    assertThat(imported.applicationId()).isNotEqualTo(appId);

    WorkspaceApplication storedApp =
        session.find(WorkspaceApplication.class, imported.applicationId());
    assertThat(storedApp.getTenantId()).isEqualTo(destinationTenant);
    assertThat(storedApp.getStatus()).isEqualTo("DRAFT");
    assertThat(storedApp.getNavigationDefinition()).isNull();
    assertThat(storedApp.getNavigationRevision()).isZero();
    assertThat(storedApp.isNavigationGroup()).isFalse();

    List<ApplicationFormEntity> importedForms =
        session
            .createQuery(
                "from ApplicationFormEntity f where f.tenantId = :tenant and"
                    + " f.applicationId = :app",
                ApplicationFormEntity.class)
            .setParameter("tenant", destinationTenant)
            .setParameter("app", imported.applicationId())
            .getResultList();
    assertThat(importedForms).hasSize(2);
    for (ApplicationFormEntity form : importedForms) {
      assertThat(form.getStatus()).isEqualTo(ApplicationFormStatus.DRAFT);
      assertThat(form.getDraftRevision()).isZero();
      ApplicationFormDraftEntity draft =
          session.find(ApplicationFormDraftEntity.class, form.getId());
      assertThat(draft).isNotNull();
      ApplicationFormDocument decoded = documentCodec.decode(draft.getDocumentJson());
      documentValidator.validate(decoded);
      assertThat(decoded.relations()).isEmpty();
    }

    // Freshly imported draft application must be cleanly deletable through standard catalog API.
    catalog.deleteApplication(imported.applicationId(), storedApp.getUpdatedAt());
    session.flush();
    assertThat(session.find(WorkspaceApplication.class, imported.applicationId())).isNull();
  }

  @Test
  void exportsPublishedSnapshotsAndRejectsDraftOnlyApplicationForPublishedSource() {
    authenticate(
        "tenant-pub",
        "actor-pub",
        ApplicationWorkbenchResources.VIEW,
        ApplicationWorkbenchResources.CREATE_APPLICATION,
        ApplicationWorkbenchResources.CREATE_PAGE,
        ApplicationWorkbenchResources.CREATE_FORM,
        ApplicationWorkbenchResources.EDIT_FORM);

    Instant now = Instant.parse("2026-12-01T00:00:00Z");
    final String appId = UUID.randomUUID().toString();
    final String pageId = UUID.randomUUID().toString();
    final String formId = UUID.randomUUID().toString();

    WorkspaceApplication app = new WorkspaceApplication();
    app.setId(appId);
    app.setTenantId("tenant-pub");
    app.setName("版本测试应用");
    app.setStatus("DRAFT");
    app.setMainPageId(pageId);
    app.setCreatedBy("actor-pub");
    app.setCreatedAt(now);
    app.setUpdatedAt(now);
    session.persist(app);
    session.persist(page(pageId, "tenant-pub", appId, "MAIN", "首页", null, 0, null, null, now));

    final ApplicationFormEntity form =
        persistFormWithDraft(
            "tenant-pub",
            "actor-pub",
            appId,
            formId,
            "order_form",
            "订单表单",
            simpleDocument("title", "草稿标题"),
            now);
    session.flush();

    assertThatThrownBy(() -> service.exportBundle(appId, ExportSource.PUBLISHED))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.BUNDLE_EXPORT_UNAVAILABLE);

    // Publish version 1 with a distinct label while leaving draft edited.
    var publishedEncoded = documentCodec.encode(simpleDocument("title", "已发布标题"));
    ApplicationFormVersionEntity version = new ApplicationFormVersionEntity();
    version.setId(UUID.randomUUID().toString());
    version.setTenantId("tenant-pub");
    version.setFormId(formId);
    version.setVersionNumber(1);
    version.setDocumentJson(publishedEncoded.json());
    version.setChecksum(publishedEncoded.checksum());
    version.setStorageSchemaJson("{}");
    version.setStorageChecksum("0".repeat(64));
    version.setRendererVersion(ApplicationFormApiVersion.RENDERER_V1);
    version.setCreatedBy("actor-pub");
    version.setCreatedAt(now);
    form.setPublishedVersion(1);
    form.setLatestVersion(1);
    form.setStatus(ApplicationFormStatus.PUBLISHED);
    session.persist(version);
    session.flush();

    Bundle publishedBundle = service.exportBundle(appId, ExportSource.PUBLISHED);
    assertThat(publishedBundle.source()).isEqualTo(ExportSource.PUBLISHED);
    assertThat(publishedBundle.forms()).hasSize(1);
    assertThat(publishedBundle.forms().getFirst().document().fields().getFirst().label())
        .isEqualTo("已发布标题");
    assertThat(bundleCodec.verifyChecksum(publishedBundle)).isTrue();
  }

  @Test
  void rejectsTamperedChecksumInvalidStructureAndInsufficientPermissions() {
    authenticate(
        "tenant-sec",
        "actor-sec",
        ApplicationWorkbenchResources.VIEW,
        ApplicationWorkbenchResources.CREATE_APPLICATION,
        ApplicationWorkbenchResources.CREATE_PAGE,
        ApplicationWorkbenchResources.CREATE_FORM,
        ApplicationWorkbenchResources.EDIT_FORM);

    Instant now = Instant.parse("2026-12-01T00:00:00Z");
    final String appId = UUID.randomUUID().toString();
    final String pageId = UUID.randomUUID().toString();
    WorkspaceApplication app = new WorkspaceApplication();
    app.setId(appId);
    app.setTenantId("tenant-sec");
    app.setName("安全校验应用");
    app.setStatus("DRAFT");
    app.setMainPageId(pageId);
    app.setCreatedBy("actor-sec");
    app.setCreatedAt(now);
    app.setUpdatedAt(now);
    session.persist(app);
    session.persist(page(pageId, "tenant-sec", appId, "MAIN", "首页", null, 0, null, null, now));
    session.flush();

    Bundle valid = service.exportBundle(appId, ExportSource.DRAFT);

    // Tamper application name without updating checksum -> rejected.
    Bundle tampered =
        new Bundle(
            valid.formatVersion(),
            valid.source(),
            valid.exportedAt(),
            valid.checksum(),
            new ApplicationBundle.Application("被篡改名称", null, null, null, false),
            valid.pages(),
            valid.navigation(),
            valid.forms(),
            valid.rebindItems());
    assertThatThrownBy(() -> service.previewImport(new ImportCommand(tampered, null)))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.BUNDLE_INVALID);

    // Unsupported formatVersion -> rejected.
    Bundle badVersion =
        new Bundle(
            "simplepoint.app.bundle/v99",
            valid.source(),
            valid.exportedAt(),
            valid.checksum(),
            valid.application(),
            valid.pages(),
            valid.navigation(),
            valid.forms(),
            valid.rebindItems());
    assertThatThrownBy(() -> service.importBundle(new ImportCommand(badVersion, null)))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.BUNDLE_INVALID);

    // Cyclic navigation directories with valid checksum -> rejected.
    Navigation cyclicNav =
        new Navigation(
            List.of(
                new Directory("dir_1", "dir_2", null, null, 0),
                new Directory("dir_2", "dir_1", null, null, 1)),
            List.of());
    Bundle cyclicUnsigned =
        new Bundle(
            valid.formatVersion(),
            valid.source(),
            valid.exportedAt(),
            null,
            valid.application(),
            valid.pages(),
            cyclicNav,
            valid.forms(),
            valid.rebindItems());
    Bundle cyclic =
        new Bundle(
            cyclicUnsigned.formatVersion(),
            cyclicUnsigned.source(),
            cyclicUnsigned.exportedAt(),
            bundleCodec.computeChecksum(cyclicUnsigned),
            cyclicUnsigned.application(),
            cyclicUnsigned.pages(),
            cyclicUnsigned.navigation(),
            cyclicUnsigned.forms(),
            cyclicUnsigned.rebindItems());
    assertThatThrownBy(() -> service.previewImport(new ImportCommand(cyclic, null)))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.BUNDLE_INVALID);

    // Viewer-only context cannot preview or import.
    authenticate("tenant-sec", "viewer-only", ApplicationWorkbenchResources.VIEW);
    assertThatThrownBy(() -> service.previewImport(new ImportCommand(valid, null)))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.importBundle(new ImportCommand(valid, null)))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void exportsPlanStepAdvisoriesForPermissionAndScheduleWithoutLeakingTenantIds() throws Exception {
    final String sourceTenant = "tenant-hr-secret";
    final String sourceActor = "actor-hr-secret";
    final String staticRoleSecret = "role-secret-uuid-999";
    final String staticUserSecret = "user-secret-uuid-888";
    authenticate(
        sourceTenant,
        sourceActor,
        ApplicationWorkbenchResources.VIEW,
        ApplicationWorkbenchResources.CREATE_APPLICATION,
        ApplicationWorkbenchResources.CREATE_PAGE,
        ApplicationWorkbenchResources.CREATE_FORM,
        ApplicationWorkbenchResources.EDIT_FORM);

    Instant now = Instant.parse("2026-12-12T00:00:00Z");
    final String appId = UUID.randomUUID().toString();
    final String mainPageId = UUID.randomUUID().toString();
    final String posPageId = UUID.randomUUID().toString();
    final String onboardFormId = UUID.randomUUID().toString();
    final String posFormId = UUID.randomUUID().toString();

    WorkspaceApplication app = new WorkspaceApplication();
    app.setId(appId);
    app.setTenantId(sourceTenant);
    app.setName("人事自动化包");
    app.setStatus("DRAFT");
    app.setMainPageId(mainPageId);
    app.setCreatedBy(sourceActor);
    app.setCreatedAt(now);
    app.setUpdatedAt(now);
    session.persist(app);
    session.persist(
        page(
            mainPageId,
            sourceTenant,
            appId,
            "MAIN",
            "入职申请",
            new LocalizedText("入职申请", "zh-CN", Map.of()),
            10,
            onboardFormId,
            null,
            now));
    session.persist(
        page(
            posPageId,
            sourceTenant,
            appId,
            "ATTACHED",
            "岗位目录",
            new LocalizedText("岗位目录", "zh-CN", Map.of()),
            20,
            posFormId,
            null,
            now));
    persistFormWithDraft(
        sourceTenant,
        sourceActor,
        appId,
        onboardFormId,
        "onboarding_form",
        "入职表单",
        simpleDocument("emp_name", "员工"),
        now);
    persistFormWithDraft(
        sourceTenant,
        sourceActor,
        appId,
        posFormId,
        "position_form",
        "岗位表单",
        simpleDocument("pos_name", "岗位"),
        now);

    FormExecutionPlan plan =
        new FormExecutionPlan(
            List.of(
                new FormExecutionPlan.Step(
                    "grant_pos_roles",
                    "按岗位自动授权",
                    new FormExecutionPlan.Trigger(
                        FormExecutionPlan.TriggerKind.APPROVED, null),
                    null,
                    null,
                    null,
                    null,
                    new FormExecutionPlan.PermissionChangeSpec(
                        null,
                        FormExecutionPlan.PermissionOperation.GRANT_ROLES,
                        FormExecutionPlan.PermissionUserMode.USER_FIELD,
                        "emp_user",
                        null,
                        true,
                        "emp_org",
                        new FormExecutionPlan.PermissionRoleBinding(
                            FormExecutionPlan.PermissionRoleSource.RELATED_FORM_ROLE_FIELD,
                            null,
                            new FormExecutionPlan.RelatedTarget(
                                "rel_pos", "pos_ref", appId, posPageId, posFormId, 1),
                            "default_roles",
                            null),
                        null),
                    null),
                new FormExecutionPlan.Step(
                    "static_role_grant",
                    "静态角色兜底",
                    new FormExecutionPlan.Trigger(
                        FormExecutionPlan.TriggerKind.APPROVED, null),
                    null,
                    null,
                    null,
                    null,
                    new FormExecutionPlan.PermissionChangeSpec(
                        null,
                        FormExecutionPlan.PermissionOperation.GRANT_ROLES,
                        FormExecutionPlan.PermissionUserMode.STATIC_USER,
                        null,
                        staticUserSecret,
                        false,
                        null,
                        new FormExecutionPlan.PermissionRoleBinding(
                            FormExecutionPlan.PermissionRoleSource.STATIC_ROLES,
                            null,
                            null,
                            null,
                            List.of(staticRoleSecret)),
                        null),
                    null),
                new FormExecutionPlan.Step(
                    "schedule_probation",
                    "试用期提醒调度",
                    new FormExecutionPlan.Trigger(
                        FormExecutionPlan.TriggerKind.APPROVED, null),
                    null,
                    null,
                    null,
                    null,
                    null,
                    new FormExecutionPlan.ScheduleSpec(
                        null,
                        FormExecutionPlan.ScheduleAction.UPSERT,
                        "probation_remind",
                        FormExecutionPlan.ScheduleSource.STATIC_CRON,
                        null,
                        null,
                        null,
                        "0 0 9 * * ?",
                        "Asia/Shanghai",
                        "CN_LEGAL",
                        "NEXT_WORKDAY",
                        "试用期转正提醒"))));

    FormExecutionRuleEntity rule = new FormExecutionRuleEntity();
    rule.setId(UUID.randomUUID().toString());
    rule.setBindingId("binding-hr-secret");
    rule.setTenantId(sourceTenant);
    rule.setApplicationId(appId);
    rule.setPageId(mainPageId);
    rule.setFormId(onboardFormId);
    rule.setVersion(0);
    rule.setDraftRevision(1L);
    rule.setSpecJson(mapper.writeValueAsString(FormExecutionRule.Spec.plan(plan)));
    rule.setModifiedAt(now);
    rule.setModifiedBy(sourceActor);
    session.persist(rule);
    session.flush();

    Bundle exported = service.exportBundle(appId, ExportSource.DRAFT);
    String json = mapper.writeValueAsString(exported);
    assertThat(json)
        .doesNotContain(staticRoleSecret)
        .doesNotContain(staticUserSecret)
        .doesNotContain(posFormId)
        .doesNotContain(posPageId);

    assertThat(exported.rebindItems())
        .anyMatch(
            item ->
                item.kind() == RebindKind.EXECUTION_RULE
                    && item.scope() == TargetScope.SAME_APPLICATION
                    && "position_form".equals(item.targetFormCode())
                    && item.summary().contains("PERMISSION:GRANT_ROLES")
                    && item.summary().contains("AUTO_JOIN_TENANT"))
        .anyMatch(
            item ->
                item.kind() == RebindKind.EXECUTION_RULE
                    && item.scope() == TargetScope.WORKFLOW_OR_EXTERNAL
                    && item.summary().contains("STATIC_USER_REBIND_REQUIRED")
                    && item.summary().contains("GRANT:STATIC_ROLES(1_REQUIRE_TENANT_REBIND)"))
        .anyMatch(
            item ->
                item.kind() == RebindKind.EXECUTION_RULE
                    && item.summary().contains("SCHEDULE:UPSERT")
                    && item.summary().contains("trigger=probation_remind")
                    && item.summary().contains("calendar=CN_LEGAL"));
  }

  private WorkspaceApplicationPage page(
      final String id,
      final String tenantId,
      final String appId,
      final String kind,
      final String name,
      final LocalizedText localization,
      final int sortOrder,
      final String formId,
      final Integer formVersion,
      final Instant now) {
    WorkspaceApplicationPage entity = new WorkspaceApplicationPage();
    entity.setId(id);
    entity.setTenantId(tenantId);
    entity.setApplicationId(appId);
    entity.setKind(kind);
    entity.setName(name);
    entity.setNameLocalization(localization);
    entity.setSortOrder(sortOrder);
    entity.setStatus(formId == null ? "DRAFT" : "PUBLISHED");
    entity.setFormId(formId);
    entity.setFormVersion(formVersion);
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    return entity;
  }

  private ApplicationFormEntity persistFormWithDraft(
      final String tenantId,
      final String actorId,
      final String appId,
      final String formId,
      final String code,
      final String name,
      final ApplicationFormDocument document,
      final Instant now) {
    final var encoded = documentCodec.encode(document);
    ApplicationFormEntity form = new ApplicationFormEntity();
    form.setId(formId);
    form.setTenantId(tenantId);
    form.setApplicationId(appId);
    form.setCode(code);
    form.setName(name);
    form.setStatus(ApplicationFormStatus.DRAFT);
    form.setDraftRevision(0L);
    form.setLatestVersion(0);
    form.setCreatedBy(actorId);
    form.setCreatedAt(now);
    form.setUpdatedAt(now);

    ApplicationFormDraftEntity draft = new ApplicationFormDraftEntity();
    draft.setFormId(formId);
    draft.setTenantId(tenantId);
    draft.setRevision(0L);
    draft.setDocumentJson(encoded.json());
    draft.setChecksum(encoded.checksum());
    draft.setUpdatedBy(actorId);
    draft.setUpdatedAt(now);

    session.persist(form);
    session.persist(draft);
    return form;
  }

  private static ApplicationFormDocument simpleDocument(final String fieldId, final String label) {
    FormFieldDefinition field =
        new FormFieldDefinition(
            fieldId,
            fieldId,
            label,
            label,
            FormFieldType.STRING,
            FormStorageMode.STORED,
            true,
            false,
            120,
            null,
            null,
            null,
            List.of());
    FormComponentDefinition input = component("comp_1", "field.text", fieldId, "字段", List.of());
    FormComponentDefinition root = component("root", "layout.form", null, null, List.of(input));
    FormSceneDefinition scene =
        new FormSceneDefinition("main", "main", "主表单", FormSceneType.MAIN, null, root);
    return new ApplicationFormDocument(
        ApplicationFormApiVersion.DOCUMENT_V1,
        List.of(field),
        List.of(),
        List.of(scene),
        List.of(),
        List.of(),
        List.of(),
        new FormPresentation(List.of(fieldId), 120));
  }

  private static ApplicationFormDocument documentWithRelations(
      final String appId,
      final String targetFormId,
      final String internalResourceId,
      final String externalAppId,
      final String externalFormId,
      final String externalResourceId) {
    FormFieldDefinition title =
        new FormFieldDefinition(
            "title",
            "title",
            "工单标题",
            "工单标题",
            FormFieldType.STRING,
            FormStorageMode.STORED,
            true,
            false,
            120,
            null,
            null,
            null,
            List.of());
    FormFieldDefinition customerRef =
        new FormFieldDefinition(
            "customer_id",
            "customer_id",
            "关联客户",
            "关联客户",
            FormFieldType.UUID,
            FormStorageMode.REFERENCE,
            true,
            true,
            null,
            null,
            null,
            null,
            List.of());
    FormFieldDefinition detailRef =
        new FormFieldDefinition(
            "ext_item_id",
            "ext_item_id",
            "外部引用",
            "外部引用",
            FormFieldType.UUID,
            FormStorageMode.REFERENCE,
            true,
            true,
            null,
            null,
            null,
            null,
            List.of());
    FormDetailDefinition detail =
        new FormDetailDefinition("items", "items", "明细项", List.of(detailRef), List.of(), null);
    FormComponentDefinition root =
        component(
            "root",
            "layout.form",
            null,
            null,
            List.of(
                component("c_title", "field.text", "title", "工单标题", List.of()),
                component(
                    "c_customer",
                    ReferenceComponentContributor.TYPE,
                    "customer_id",
                    "关联客户",
                    List.of())));
    FormSceneDefinition scene =
        new FormSceneDefinition("main", "main", "主表单", FormSceneType.MAIN, null, root);

    FormRelationDefinition sameAppRelation =
        new FormRelationDefinition(
            "1",
            "rel_customer",
            FormRelationCardinality.MANY_TO_ONE,
            new FormRelationField(null, "customer_id"),
            new FormRelationTarget(appId, targetFormId, internalResourceId));
    FormRelationDefinition externalRelation =
        new FormRelationDefinition(
            "1",
            "rel_external",
            FormRelationCardinality.MANY_TO_ONE,
            new FormRelationField("items", "ext_item_id"),
            new FormRelationTarget(externalAppId, externalFormId, externalResourceId));
    FormInverseRelationView inverse =
        new FormInverseRelationView(
            "inv_tickets",
            "关联记录",
            new FormRelationTarget(externalAppId, externalFormId, externalResourceId),
            "rel_back",
            false,
            false,
            false,
            false,
            null);

    return new ApplicationFormDocument(
        ApplicationFormApiVersion.DOCUMENT_V1,
        List.of(title, customerRef),
        List.of(),
        List.of(scene),
        List.of(),
        List.of(detail),
        List.of(),
        new FormPresentation(List.of("title", "customer_id"), 120, List.of(inverse)),
        List.of(sameAppRelation, externalRelation));
  }

  private static FormComponentDefinition component(
      final String id,
      final String type,
      final String fieldId,
      final String label,
      final List<FormComponentDefinition> children) {
    return new FormComponentDefinition(
        id, type, "1", fieldId, 12, label, null, null, null, false, Map.of(), children);
  }

  private static void authenticate(
      final String tenantId, final String actorId, final String... resources) {
    AuthorizationContext context = new AuthorizationContext();
    context.setUserId(actorId);
    context.setScopeType(AuthorizationScopeType.TENANT);
    context.setAttributes(Map.of("X-Tenant-Id", tenantId));
    context.setResources(List.of(resources));
    context.setIsAdministrator(false);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, context);
  }
}
