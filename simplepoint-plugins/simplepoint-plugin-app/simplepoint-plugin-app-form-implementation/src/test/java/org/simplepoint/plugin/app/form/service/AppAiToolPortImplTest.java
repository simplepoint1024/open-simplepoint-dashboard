package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.app.form.api.ApplicationFormApiVersion;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordMutationView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeCapabilities;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormSubmissionView;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription;
import org.simplepoint.plugin.app.form.api.model.FormFieldAccess;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.SubmitApplicationFormCommand;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormRecordService;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormRuntimeService;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormService;
import org.simplepoint.plugin.app.form.entity.FormEventSubscriptionEntity;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplication;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplicationPage;
import org.simplepoint.security.context.AuthorizationContextService;

class AppAiToolPortImplTest {
  private static final String TENANT = "tenant-1";
  private static final String USER = "user-1";
  private static final String SUB_DRAFT_ID = "a".repeat(64);
  private static final String SUB_SUBMIT_ID = "b".repeat(64);

  private final EntityManager em = mock(EntityManager.class);
  private final ApplicationFormRuntimeService runtimeService =
      mock(ApplicationFormRuntimeService.class);
  private final ApplicationFormRecordService recordService =
      mock(ApplicationFormRecordService.class);
  private final ApplicationFormService formService = mock(ApplicationFormService.class);
  private final AuthorizationContextService authService = mock(AuthorizationContextService.class);
  private final ApplicationFormSubmissionService submissionService =
      mock(ApplicationFormSubmissionService.class);
  private final FormSubmissionCodec submissionCodec =
      new FormSubmissionCodec(new ObjectMapper().findAndRegisterModules());

  private AppAiToolPortImpl port;

  @BeforeEach
  void setUp() {
    port =
        new AppAiToolPortImpl(
            em,
            runtimeService,
            recordService,
            formService,
            authService,
            submissionService,
            submissionCodec);
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  @SuppressWarnings("unchecked")
  void listExternalActionsReturnsAuthorizedSubscriptionAndPageActionsExcludingHiddenFields() {
    stubCallerAuth(Set.of("app.expense.page"), false);

    WorkspaceApplication app = new WorkspaceApplication();
    app.setId("app-1");
    app.setTenantId(TENANT);
    app.setName("费用管理");

    final WorkspaceApplicationPage allowedPage =
        publishedPage("page-1", "app-1", "报销单", "app.expense.page");
    final WorkspaceApplicationPage deniedPage =
        publishedPage("page-2", "app-1", "薪资单", "app.payroll.page");
    final WorkspaceApplicationPage draftPage =
        publishedPage("page-3", "app-1", "草稿页", "app.expense.page");
    draftPage.setStatus("DRAFT");

    FormEventSubscriptionEntity subDraft =
        subscriptionEntity(
            SUB_DRAFT_ID,
            TENANT,
            "erp-client",
            "app-1",
            "page-1",
            new FormEventSubscription.Invocation(
                FormEventSubscription.Action.CREATE_DRAFT,
                Map.of("vendor", "vendor_field", "hiddenAlias", "hidden_field"),
                Map.of(),
                null,
                null));
    FormEventSubscriptionEntity subDeniedPage =
        subscriptionEntity(
            SUB_SUBMIT_ID,
            TENANT,
            "hr-client",
            "app-1",
            "page-2",
            new FormEventSubscription.Invocation(
                FormEventSubscription.Action.CREATE_DRAFT,
                Map.of("salary", "salary_field"),
                Map.of(),
                null,
                null));

    TypedQuery<WorkspaceApplication> appQuery = mock(TypedQuery.class);
    when(appQuery.setParameter(anyString(), any())).thenReturn(appQuery);
    when(appQuery.setMaxResults(anyInt())).thenReturn(appQuery);
    when(appQuery.getResultList()).thenReturn(List.of(app));
    when(em.createQuery(anyString(), eq(WorkspaceApplication.class))).thenReturn(appQuery);

    TypedQuery<WorkspaceApplicationPage> pageQuery = mock(TypedQuery.class);
    when(pageQuery.setParameter(anyString(), any())).thenReturn(pageQuery);
    when(pageQuery.setMaxResults(anyInt())).thenReturn(pageQuery);
    when(pageQuery.getResultList()).thenReturn(List.of(allowedPage, deniedPage, draftPage));
    when(em.createQuery(anyString(), eq(WorkspaceApplicationPage.class))).thenReturn(pageQuery);

    TypedQuery<FormEventSubscriptionEntity> subQuery = mock(TypedQuery.class);
    when(subQuery.setParameter(anyString(), any())).thenReturn(subQuery);
    when(subQuery.setMaxResults(anyInt())).thenReturn(subQuery);
    when(subQuery.getResultList()).thenReturn(List.of(subDraft, subDeniedPage));
    when(em.createQuery(anyString(), eq(FormEventSubscriptionEntity.class))).thenReturn(subQuery);

    when(runtimeService.page("app-1", "page-1"))
        .thenReturn(runtimeView("app-1", "page-1", "报销单", true, true));

    List<Map<String, Object>> actions = port.listExternalActions(TENANT, USER, null, null, 20);
    assertThat(actions).hasSize(2);
    assertThat(actions.get(0))
        .containsEntry("actionKey", "ext:" + SUB_DRAFT_ID)
        .containsEntry("source", "EXTERNAL_ACTION")
        .containsEntry("actionType", "CREATE_DRAFT")
        .containsEntry("clientId", "erp-client");
    List<Map<String, Object>> inputFields = (List<Map<String, Object>>) actions.get(0).get("inputFields");
    assertThat(inputFields)
        .extracting(m -> m.get("alias"))
        .containsExactly("vendor");
    assertThat(actions.get(1))
        .containsEntry("actionKey", "page:app-1:page-1:submit")
        .containsEntry("source", "PUBLISHED_PAGE");
  }

  @Test
  void invokeExternalActionDispatchesSubscriptionCreateDraftAndWorkflowSubmit() {
    stubCallerAuth(Set.of("app.expense.page"), false);
    WorkspaceApplicationPage page = publishedPage("page-1", "app-1", "报销单", "app.expense.page");
    when(em.find(WorkspaceApplicationPage.class, "page-1")).thenReturn(page);
    when(runtimeService.page("app-1", "page-1"))
        .thenReturn(runtimeView("app-1", "page-1", "报销单", true, true));

    // 1. Subscription CREATE_DRAFT with detail mapping
    FormEventSubscriptionEntity draftSub =
        subscriptionEntity(
            SUB_DRAFT_ID,
            TENANT,
            "erp-client",
            "app-1",
            "page-1",
            new FormEventSubscription.Invocation(
                FormEventSubscription.Action.CREATE_DRAFT,
                Map.of("vendor", "vendor_field"),
                Map.of(
                    "items",
                    new FormEventSubscription.DetailInput("lines", Map.of("sku", "sku_field"))),
                null,
                null));
    when(em.find(FormEventSubscriptionEntity.class, SUB_DRAFT_ID)).thenReturn(draftSub);
    when(recordService.create(eq("app-1"), eq("page-1"), any()))
        .thenReturn(new ApplicationFormRecordMutationView("rec-100", 1, FormRecordState.DRAFT, null));

    Map<String, Object> draftResult =
        port.invokeExternalAction(
            TENANT,
            USER,
            null,
            "ext:" + SUB_DRAFT_ID,
            Map.of("vendor", "Acme", "items", List.of(Map.of("sku", "SKU-1"))));
    assertThat(draftResult)
        .containsEntry("status", "CREATED")
        .containsEntry("recordId", "rec-100")
        .containsEntry("actionType", "CREATE_DRAFT");
    ArgumentCaptor<CreateApplicationFormRecordCommand> createCaptor =
        ArgumentCaptor.forClass(CreateApplicationFormRecordCommand.class);
    verify(recordService).create(eq("app-1"), eq("page-1"), createCaptor.capture());
    assertThat(createCaptor.getValue().state()).isEqualTo(FormRecordState.DRAFT);
    assertThat(createCaptor.getValue().values())
        .containsEntry("vendor_field", "Acme")
        .containsEntry("lines", List.of(Map.of("values", Map.of("sku_field", "SKU-1"))));

    // 2. Subscription SUBMIT (workflow)
    FormEventSubscriptionEntity submitSub =
        subscriptionEntity(
            SUB_SUBMIT_ID,
            TENANT,
            "erp-client",
            "app-1",
            "page-1",
            new FormEventSubscription.Invocation(
                FormEventSubscription.Action.SUBMIT,
                Map.of("vendor", "vendor_field"),
                Map.of(),
                "wf-expense",
                2));
    when(em.find(FormEventSubscriptionEntity.class, SUB_SUBMIT_ID)).thenReturn(submitSub);
    when(submissionService.submit(eq("app-1"), eq("page-1"), any()))
        .thenReturn(
            new ApplicationFormSubmissionView(
                "sub-1",
                "差旅报销",
                "app-1",
                "page-1",
                "form-1",
                1,
                "rec-200",
                1L,
                "wf-expense",
                2,
                null,
                "proc-9",
                "RUNNING",
                "ACCEPTED",
                "DONE",
                null,
                1,
                Instant.now(),
                Instant.now()));

    Map<String, Object> submitResult =
        port.invokeExternalAction(
            TENANT,
            USER,
            null,
            "ext:" + SUB_SUBMIT_ID,
            Map.of("title", "差旅报销", "vendor", "Acme"));
    assertThat(submitResult)
        .containsEntry("status", "ACCEPTED")
        .containsEntry("submissionId", "sub-1")
        .containsEntry("recordId", "rec-200")
        .containsEntry("processInstanceId", "proc-9");
    ArgumentCaptor<SubmitApplicationFormCommand> submitCaptor =
        ArgumentCaptor.forClass(SubmitApplicationFormCommand.class);
    verify(submissionService).submit(eq("app-1"), eq("page-1"), submitCaptor.capture());
    assertThat(submitCaptor.getValue().definitionId()).isEqualTo("wf-expense");
    assertThat(submitCaptor.getValue().definitionVersion()).isEqualTo(2);
    assertThat(submitCaptor.getValue().title()).isEqualTo("差旅报销");
    assertThat(submitCaptor.getValue().values()).containsEntry("vendor_field", "Acme");
  }

  @Test
  void invokeExternalActionEnforcesTenantIsolationCapabilitiesAndWhitelist() {
    stubCallerAuth(Set.of("app.expense.page"), false);

    // Cross-tenant subscription must be denied.
    FormEventSubscriptionEntity otherTenantSub =
        subscriptionEntity(
            SUB_DRAFT_ID,
            "tenant-other",
            "erp-client",
            "app-1",
            "page-1",
            new FormEventSubscription.Invocation(
                FormEventSubscription.Action.CREATE_DRAFT,
                Map.of("vendor", "vendor_field"),
                Map.of(),
                null,
                null));
    when(em.find(FormEventSubscriptionEntity.class, SUB_DRAFT_ID)).thenReturn(otherTenantSub);
    assertThatThrownBy(
            () ->
                port.invokeExternalAction(
                    TENANT, USER, null, "ext:" + SUB_DRAFT_ID, Map.of("vendor", "X")))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED);

    // Unmapped field key must be rejected.
    FormEventSubscriptionEntity sameTenantSub =
        subscriptionEntity(
            SUB_SUBMIT_ID,
            TENANT,
            "erp-client",
            "app-1",
            "page-1",
            new FormEventSubscription.Invocation(
                FormEventSubscription.Action.CREATE_DRAFT,
                Map.of("vendor", "vendor_field"),
                Map.of(),
                null,
                null));
    when(em.find(FormEventSubscriptionEntity.class, SUB_SUBMIT_ID)).thenReturn(sameTenantSub);
    when(em.find(WorkspaceApplicationPage.class, "page-1"))
        .thenReturn(publishedPage("page-1", "app-1", "报销单", "app.expense.page"));
    when(runtimeService.page("app-1", "page-1"))
        .thenReturn(runtimeView("app-1", "page-1", "报销单", true, false));

    assertThatThrownBy(
            () ->
                port.invokeExternalAction(
                    TENANT, USER, null, "ext:" + SUB_SUBMIT_ID, Map.of("forged", "bad")))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.RECORD_INVALID);

    // Published page action when user lacks canCreate must be denied.
    when(runtimeService.page("app-1", "page-1"))
        .thenReturn(runtimeView("app-1", "page-1", "报销单", false, false));
    assertThatThrownBy(
            () ->
                port.invokeExternalAction(
                    TENANT,
                    USER,
                    null,
                    "page:app-1:page-1:create_draft",
                    Map.of("vendor_field", "Acme")))
        .isInstanceOf(ApplicationFormException.class)
        .extracting(ex -> ((ApplicationFormException) ex).errorCode())
        .isEqualTo(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED);

    verifyNoInteractions(recordService, submissionService);
  }

  @Test
  void invokePublishedPageActionMapsFieldLabelAndSubmitsRecord() {
    stubCallerAuth(Set.of("app.expense.page"), false);
    when(runtimeService.page("app-1", "page-1"))
        .thenReturn(runtimeView("app-1", "page-1", "报销单", true, false));
    when(recordService.create(eq("app-1"), eq("page-1"), any()))
        .thenReturn(
            new ApplicationFormRecordMutationView("rec-300", 1, FormRecordState.SUBMITTED, null));

    Map<String, Object> result =
        port.invokeExternalAction(
            TENANT, USER, null, "page:app-1:page-1:submit", Map.of("供应商", "Beta Corp"));
    assertThat(result)
        .containsEntry("source", "PUBLISHED_PAGE")
        .containsEntry("status", "SUBMITTED")
        .containsEntry("recordId", "rec-300");
    ArgumentCaptor<CreateApplicationFormRecordCommand> captor =
        ArgumentCaptor.forClass(CreateApplicationFormRecordCommand.class);
    verify(recordService).create(eq("app-1"), eq("page-1"), captor.capture());
    assertThat(captor.getValue().values()).containsEntry("vendor_field", "Beta Corp");
  }

  private void stubCallerAuth(final Set<String> resources, final boolean admin) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(USER);
    ctx.setIsAdministrator(admin);
    ctx.setResources(resources);
    ctx.setAttributes(Map.of("X-Tenant-Id", TENANT));
    when(authService.calculate(eq(TENANT), eq(USER), any(), any())).thenReturn(ctx);
  }

  private static WorkspaceApplicationPage publishedPage(
      final String id, final String appId, final String name, final String resourceCode) {
    WorkspaceApplicationPage page = new WorkspaceApplicationPage();
    page.setId(id);
    page.setTenantId(TENANT);
    page.setApplicationId(appId);
    page.setName(name);
    page.setStatus("PUBLISHED");
    page.setResourceCode(resourceCode);
    page.setFormId("form-1");
    page.setFormVersion(1);
    return page;
  }

  private FormEventSubscriptionEntity subscriptionEntity(
      final String id,
      final String tenantId,
      final String clientId,
      final String appId,
      final String pageId,
      final FormEventSubscription.Invocation invocation) {
    FormEventSubscriptionEntity entity = new FormEventSubscriptionEntity();
    entity.setId(id);
    entity.setTenantId(tenantId);
    entity.setClientId(clientId);
    entity.setApplicationId(appId);
    entity.setPageId(pageId);
    entity.setFormId("form-1");
    entity.setFormVersion(1);
    entity.setRevision(1);
    entity.setChangedAt(Instant.now());
    entity.setGrantJson(
        submissionCodec.write(
            new FormEventSubscriptionStore.Authority(
                "admin",
                "role-1",
                null,
                null,
                new FormEventSubscription.Inbound(invocation, false))));
    return entity;
  }

  private static ApplicationFormRuntimeView runtimeView(
      final String appId,
      final String pageId,
      final String pageName,
      final boolean canCreate,
      final boolean canStartProcess) {
    var vendorField =
        new ApplicationFormRuntimeFieldDefinition(
            "vendor_field",
            "供应商",
            FormFieldType.STRING,
            true,
            120,
            null,
            null,
            null,
            List.of());
    var hiddenField =
        new ApplicationFormRuntimeFieldDefinition(
            "hidden_field",
            "内部成本",
            FormFieldType.STRING,
            false,
            120,
            null,
            null,
            null,
            List.of(),
            null,
            null,
            new FormFieldAccess(
                false, FormFieldAccess.CreateMode.HIDDEN, FormFieldAccess.EditMode.HIDDEN));
    var skuField =
        new ApplicationFormRuntimeFieldDefinition(
            "sku_field",
            "SKU",
            FormFieldType.STRING,
            false,
            64,
            null,
            null,
            null,
            List.of());
    var detail =
        new ApplicationFormRuntimeDetailDefinition("lines", "明细", List.of(skuField), List.of(), null);
    var doc =
        new ApplicationFormRuntimeDocument(
            ApplicationFormApiVersion.DOCUMENT_V1,
            List.of(vendorField, hiddenField),
            List.of(),
            List.of(),
            List.of(detail));
    return new ApplicationFormRuntimeView(
        appId,
        pageId,
        pageName,
        "form-1",
        pageName,
        1,
        "main",
        "app.expense.page",
        new ApplicationFormRuntimeCapabilities(canCreate, true, false, canStartProcess),
        doc);
  }
}
