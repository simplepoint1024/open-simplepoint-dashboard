package org.simplepoint.app.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Application;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Bundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Directory;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ExportSource;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Form;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Navigation;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Page;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.PagePlacement;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindItem;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindKind;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindStatus;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.TargetScope;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormStatus;
import org.simplepoint.plugin.app.form.api.model.ApplicationNavigation;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormSceneType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.component.ReferenceComponentContributor;
import org.simplepoint.plugin.app.form.entity.ApplicationFormDraftEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormEntity;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplication;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplicationPage;
import org.simplepoint.plugin.app.form.service.DefaultFormComponentRegistry;
import org.simplepoint.plugin.app.form.service.FormDocumentCodec;
import org.simplepoint.plugin.app.form.service.FormDocumentValidator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class ApplicationBundleRebindServiceTest {
  private static final String TENANT = "tenant-1";
  private static final String APP_ID = "app-new";

  private ObjectMapper mapper;
  private FormDocumentCodec docCodec;
  private FormDocumentValidator docValidator;
  private ApplicationBundleCodec bundleCodec;

  @BeforeEach
  void setUp() {
    mapper = new ObjectMapper().findAndRegisterModules();
    docCodec = new FormDocumentCodec(mapper);
    docValidator = new FormDocumentValidator(new DefaultFormComponentRegistry());
    bundleCodec = new ApplicationBundleCodec(mapper);

    var auth = new AuthorizationContext();
    auth.setUserId("user-1");
    auth.setScopeType(AuthorizationScopeType.TENANT);
    auth.setIsAdministrator(true);
    auth.setResources(
        Set.of(
            ApplicationWorkbenchResources.VIEW,
            ApplicationWorkbenchResources.CREATE_APPLICATION,
            ApplicationWorkbenchResources.CREATE_PAGE,
            ApplicationWorkbenchResources.CREATE_FORM,
            ApplicationWorkbenchResources.EDIT_FORM));
    auth.setAttributes(Map.of("X-Tenant-Id", TENANT));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, auth);
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void previewsWaitingVsReadyAndRestoresSameAppRelationsAndNavigation() {
    final var em = mock(EntityManager.class);
    final var navService = mock(ApplicationNavigationService.class);
    final var txManager = mock(PlatformTransactionManager.class);
    when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

    final var app = new WorkspaceApplication();
    app.setId(APP_ID);
    app.setTenantId(TENANT);
    app.setName("Procurement");
    app.setStatus("PUBLISHED");

    final var formOrders = formEntity("form-orders", "orders", "Orders");
    final var formContracts = formEntity("form-contracts", "contracts", "Contracts");

    final var pageOrders =
        pageEntity("page-orders", "MAIN", "Orders", "form-orders", "DRAFT", null);
    final var pageContracts =
        pageEntity(
            "page-contracts", "ATTACHED", "Contracts", "form-contracts", "PUBLISHED", "res-c-1");

    var contractRefField =
        new FormFieldDefinition(
            "contractId",
            "contract_id",
            "Contract",
            "Contract",
            FormFieldType.UUID,
            FormStorageMode.STORED,
            false,
            false,
            null,
            null,
            null,
            null,
            List.of());
    var root =
        new FormComponentDefinition(
            "root",
            "layout.form",
            "1",
            null,
            12,
            null,
            null,
            null,
            null,
            false,
            Map.of(),
            List.of(
                new FormComponentDefinition(
                    "c_contract",
                    ReferenceComponentContributor.TYPE,
                    "1",
                    "contractId",
                    12,
                    "Contract",
                    null,
                    null,
                    null,
                    false,
                    Map.of(),
                    List.of())));
    var scene = new FormSceneDefinition("main", "main", "Main", FormSceneType.MAIN, null, root);
    var ordersDoc =
        new ApplicationFormDocument(
            "1", List.of(contractRefField), List.of(), List.of(scene), List.of(), List.of());
    var ordersDraft = new ApplicationFormDraftEntity();
    ordersDraft.setFormId("form-orders");
    ordersDraft.setTenantId(TENANT);
    ordersDraft.setRevision(0L);
    ordersDraft.setDocumentJson(docCodec.encode(ordersDoc).json());

    var contractsDraft = new ApplicationFormDraftEntity();
    contractsDraft.setFormId("form-contracts");
    contractsDraft.setTenantId(TENANT);
    contractsDraft.setRevision(0L);
    contractsDraft.setDocumentJson(docCodec.encode(ordersDoc).json());

    when(em.find(WorkspaceApplication.class, APP_ID)).thenReturn(app);
    when(em.find(ApplicationFormDraftEntity.class, "form-orders")).thenReturn(ordersDraft);
    when(em.find(ApplicationFormDraftEntity.class, "form-contracts")).thenReturn(contractsDraft);
    when(em.find(ApplicationFormEntity.class, "form-orders", LockModeType.PESSIMISTIC_WRITE))
        .thenReturn(formOrders);
    when(em.find(ApplicationFormDraftEntity.class, "form-orders", LockModeType.PESSIMISTIC_WRITE))
        .thenReturn(ordersDraft);

    mockPagesQuery(em, List.of(pageOrders, pageContracts));
    mockFormsQuery(em, List.of(formOrders, formContracts));

    when(navService.view(APP_ID))
        .thenReturn(new ApplicationNavigationState.View(0L, false, null));

    var unsigned =
        new Bundle(
            ApplicationBundle.FORMAT_VERSION,
            ExportSource.DRAFT,
            Instant.parse("2026-12-10T10:00:00Z"),
            null,
            new Application("Procurement", null, null, null, true),
            List.of(
                new Page("p_orders", "MAIN", "Orders", null, null, 0, "orders"),
                new Page("p_contracts", "ATTACHED", "Contracts", null, null, 1, "contracts")),
            new Navigation(
                List.of(
                    new Directory(
                        "d_core", null, new LocalizedText("Core", null, Map.of()), "FolderOutlined", 0)),
                List.of(
                    new PagePlacement(
                        "p_orders", "d_core", new LocalizedText("Orders", null, Map.of()), 0),
                    new PagePlacement(
                        "p_contracts", "d_core", new LocalizedText("Contracts", null, Map.of()), 1))),
            List.of(new Form("orders", "Orders", null, ordersDoc)),
            List.of(
                new RebindItem(
                    RebindKind.FORM_RELATION,
                    TargetScope.SAME_APPLICATION,
                    "orders",
                    null,
                    "rel_contract",
                    "contractId",
                    null,
                    "contracts",
                    "MANY_TO_ONE"),
                new RebindItem(
                    RebindKind.NAVIGATION_DIRECTORY,
                    TargetScope.SAME_APPLICATION,
                    null,
                    null,
                    "d_core",
                    null,
                    null,
                    null,
                    "1 directory"),
                new RebindItem(
                    RebindKind.EXECUTION_RULE,
                    TargetScope.WORKFLOW_OR_EXTERNAL,
                    "orders",
                    "p_orders",
                    "rule_1",
                    null,
                    null,
                    null,
                    "PLAN:2")));
    var bundle =
        new Bundle(
            unsigned.formatVersion(),
            unsigned.source(),
            unsigned.exportedAt(),
            bundleCodec.computeChecksum(unsigned),
            unsigned.application(),
            unsigned.pages(),
            unsigned.navigation(),
            unsigned.forms(),
            unsigned.rebindItems());

    var service =
        new ApplicationBundleRebindService(
            em, bundleCodec, docCodec, docValidator, navService, txManager);

    var preview = service.previewRebind(APP_ID, bundle);
    assertThat(preview.readyCount()).isEqualTo(2);
    assertThat(preview.manualCount()).isEqualTo(1);
    assertThat(preview.items())
        .extracting(item -> item.status())
        .containsExactly(RebindStatus.READY, RebindStatus.READY, RebindStatus.MANUAL_REQUIRED);

    var result = service.applyRebind(APP_ID, bundle);
    assertThat(result.relationsRestored()).isEqualTo(1);
    assertThat(result.navigationRestored()).isEqualTo(1);
    assertThat(formOrders.getDraftRevision()).isEqualTo(1L);

    var decoded = docCodec.decode(ordersDraft.getDocumentJson());
    assertThat(decoded.relations()).hasSize(1);
    assertThat(decoded.relations().getFirst().relationId()).isEqualTo("rel_contract");
    assertThat(decoded.relations().getFirst().target().accessResourceId()).isEqualTo("res-c-1");
    assertThat(decoded.fields().getFirst().storageMode()).isEqualTo(FormStorageMode.REFERENCE);

    var navCaptor = ArgumentCaptor.forClass(ApplicationNavigationState.Update.class);
    verify(navService).update(eq(APP_ID), navCaptor.capture());
    ApplicationNavigation nav = navCaptor.getValue().configuration();
    assertThat(nav.directories()).hasSize(1);
    assertThat(nav.pages()).hasSize(2);
    ApplicationNavigation validated =
        ApplicationNavigationState.validate(nav, List.of(pageOrders, pageContracts));
    assertThat(validated.name().defaultLocale()).isEqualTo("zh-CN");
    assertThat(validated.directories().getFirst().name().defaultLocale()).isEqualTo("zh-CN");
  }

  private interface PageQuery extends TypedQuery<WorkspaceApplicationPage> {}

  private interface FormQuery extends TypedQuery<ApplicationFormEntity> {}

  private static void mockPagesQuery(EntityManager em, List<WorkspaceApplicationPage> rows) {
    PageQuery query = mock(PageQuery.class);
    when(em.createQuery(any(String.class), eq(WorkspaceApplicationPage.class))).thenReturn(query);
    when(query.setParameter(any(String.class), any())).thenReturn(query);
    when(query.getResultList()).thenReturn(rows);
  }

  private static void mockFormsQuery(EntityManager em, List<ApplicationFormEntity> rows) {
    FormQuery query = mock(FormQuery.class);
    when(em.createQuery(any(String.class), eq(ApplicationFormEntity.class))).thenReturn(query);
    when(query.setParameter(any(String.class), any())).thenReturn(query);
    when(query.getResultList()).thenReturn(rows);
  }

  private static ApplicationFormEntity formEntity(String id, String code, String name) {
    var form = new ApplicationFormEntity();
    form.setId(id);
    form.setTenantId(TENANT);
    form.setApplicationId(APP_ID);
    form.setCode(code);
    form.setName(name);
    form.setStatus(ApplicationFormStatus.DRAFT);
    form.setDraftRevision(0L);
    return form;
  }

  private static WorkspaceApplicationPage pageEntity(
      String id, String kind, String name, String formId, String status, String resourceId) {
    var page = new WorkspaceApplicationPage();
    page.setId(id);
    page.setTenantId(TENANT);
    page.setApplicationId(APP_ID);
    page.setKind(kind);
    page.setName(name);
    page.setFormId(formId);
    page.setStatus(status);
    page.setResourceId(resourceId);
    page.setSortOrder(0);
    return page;
  }
}
