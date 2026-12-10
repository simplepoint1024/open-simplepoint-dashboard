package org.simplepoint.app.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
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
import org.simplepoint.app.catalog.service.WorkspaceApplicationCatalog.ApplicationSummary;
import org.simplepoint.app.catalog.service.WorkspaceApplicationCatalog.CreateApplication;
import org.simplepoint.app.catalog.service.WorkspaceApplicationCatalog.CreatePage;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.platform.resource.ApplicationCatalogRemovalEvents;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormService;
import org.simplepoint.plugin.app.form.entity.ApplicationFormEntity;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplication;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplicationPage;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplicationReadModel;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplicationRemovalEntity;
import org.simplepoint.plugin.app.form.service.ApplicationFormRemoval;
import org.simplepoint.plugin.app.form.service.FormRequestContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;

/** Executes read-model joins and aggregate filters against a real database before pagination. */
class WorkspaceApplicationQueriesTest {
  private static SessionFactory factory;
  private Session session;
  private WorkspaceApplicationCatalog catalog;

  @BeforeAll
  static void database() {
    factory =
        new MetadataSources(
                new StandardServiceRegistryBuilder()
                    .applySetting(
                        "hibernate.connection.url", "jdbc:h2:mem:app-query;DB_CLOSE_DELAY=-1")
                    .applySetting("hibernate.hbm2ddl.auto", "create-drop")
                    .applySetting(
                        "hibernate.physical_naming_strategy",
                        "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy")
                    .build())
            .addAnnotatedClass(WorkspaceApplication.class)
            .addAnnotatedClass(WorkspaceApplicationPage.class)
            .addAnnotatedClass(WorkspaceApplicationReadModel.class)
            .addAnnotatedClass(ApplicationFormEntity.class)
            .addAnnotatedClass(WorkspaceApplicationRemovalEntity.class)
            .buildMetadata()
            .buildSessionFactory();
  }

  @BeforeEach
  void data() {
    session = factory.openSession();
    session.beginTransaction();
    catalog =
        new WorkspaceApplicationCatalog(
            session,
            org.mockito.Mockito.mock(
                org.simplepoint.plugin.app.form.api.service.ApplicationFormService.class));
    context("a", Map.of());
    for (int index = 0; index < 28; index++) {
      var app =
          catalog.create(
              new CreateApplication(
                  "App %02d".formatted(index), "Description", "Page %02d".formatted(index)));
      for (int page = 0; page < index % 4; page++) {
        catalog.addPage(app.application().id(), new CreatePage("Child " + page, null));
      }
      session
          .find(WorkspaceApplication.class, app.application().id())
          .setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
    }
    catalog.create(new CreateApplication("Literal %_!", null, "Literal Home"));
    context("b", Map.of());
    var foreign =
        catalog.create(new CreateApplication("App foreign", "Description", "Page foreign"));
    for (int index = 0; index < 3; index++) {
      catalog.addPage(foreign.application().id(), new CreatePage("Foreign Child", null));
    }
    session.flush();
    session.clear();
    context("a", Map.of());
  }

  private void context(String tenant, Map<String, String> fields) {
    var context = new AuthorizationContext();
    context.setScopeType(AuthorizationScopeType.TENANT);
    context.setUserId("user");
    context.setResources(List.of("app.workbench.view", "app.workbench.apps.delete"));
    context.setAttributes(Map.of("X-Tenant-Id", tenant));
    context.setFieldPermissions(fields);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, context);
  }

  @AfterEach
  void cleanup() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    session.getTransaction().rollback();
    session.close();
  }

  @AfterAll
  static void close() {
    factory.close();
  }

  @Test
  void batchApplicationRemovalChecksTenantAndWaitsForAuthorizationCleanup() {
    var outbox = new ArrayList<EventMessage>();
    final var removal =
        new WorkspaceApplicationRemoval(
            session,
            new FormRequestContext(),
            org.mockito.Mockito.mock(ApplicationFormService.class),
            org.mockito.Mockito.mock(ApplicationFormRemoval.class),
            outbox::add,
            org.mockito.Mockito.mock(
                org.springframework.transaction.PlatformTransactionManager.class));
    var first = catalog.create(new CreateApplication("First to remove", null, "Main"));
    var second = catalog.create(new CreateApplication("Second to remove", null, "Main"));
    for (var app : List.of(first, second)) {
      var page = session.find(WorkspaceApplicationPage.class, app.application().mainPageId());
      page.setStatus("OFFLINE");
      session.find(WorkspaceApplication.class, app.application().id()).setStatus("OFFLINE");
    }
    session.flush();
    session.clear();
    var selections =
        List.of(first, second).stream()
            .map(
                app ->
                    new WorkspaceApplicationRemoval.Selection(
                        app.application().id(),
                        catalog.detail(app.application().id()).application().updatedAt(),
                        UUID.randomUUID()))
            .toList();
    assertThat(removal.request(selections))
        .extracting(WorkspaceApplicationRemoval.Progress::phase)
        .containsExactly("AUTHORIZATION", "AUTHORIZATION");
    assertThat(removal.request(selections)).hasSize(2);
    assertThat(outbox).hasSize(2);
    assertThatThrownBy(
            () -> catalog.addPage(first.application().id(), new CreatePage("Late", null)))
        .isInstanceOf(ApplicationFormException.class);
    assertThat(outbox)
        .allSatisfy(event -> assertThat(ApplicationCatalogRemovalEvents.pages(event)).hasSize(1));
    context("b", Map.of());
    assertThat(
            removal.progress(
                selections.stream()
                    .map(WorkspaceApplicationRemoval.Selection::applicationId)
                    .toList()))
        .isEmpty();
    assertThatThrownBy(() -> removal.request(selections))
        .isInstanceOf(ApplicationFormException.class);
    context("a", Map.of());
    for (var event : outbox) {
      var completion = ApplicationCatalogRemovalEvents.completed(event);
      removal.handle(completion);
      removal.handle(completion);
    }
    session.flush();
    assertThat(removal.request(selections))
        .extracting(WorkspaceApplicationRemoval.Progress::phase)
        .containsExactly("COMPLETED", "COMPLETED");
    for (var app : List.of(first, second)) {
      assertThat(session.find(WorkspaceApplication.class, app.application().id())).isNull();
      assertThat(session.find(WorkspaceApplicationPage.class, app.application().mainPageId()))
          .isNull();
    }
  }

  @Test
  void pageDesignEntryCarriesTheBoundFormIdentitySeparatelyFromTheRuntimeRoute() {
    var created = catalog.create(new CreateApplication("Design entry", null, "Selected page"));
    var page = session.find(WorkspaceApplicationPage.class, created.application().mainPageId());
    page.setFormId("form-selected");
    page.setFormVersion(3);
    page.setResourceId("resource-selected");
    page.setStatus("PUBLISHED");
    session.flush();

    var summary = catalog.detail(created.application().id()).pages().getFirst();
    assertThat(summary.formId()).isEqualTo("form-selected");
    assertThat(summary.resourceRegistered()).isTrue();
    assertThat(summary.runtimePath())
        .isEqualTo("/app/runtime/" + created.application().id() + "/" + page.getId());

    var draft = catalog.addPage(created.application().id(), new CreatePage("Unbound page", null));
    assertThat(draft.formId()).isNull();
    assertThat(draft.runtimePath()).isNull();
  }

  @Test
  void aggregateAndJoinedTextFiltersAreAppliedBeforeBothCountAndPagination() {
    var filters = Map.of("attachedPageCount", "than:equal:greater:2", "mainPageName", "like:PAGE");
    var first =
        catalog.list(filters, PageRequest.of(0, 5, Sort.by(Sort.Direction.DESC, "mainPageName")));
    assertThat(first.getTotalElements()).isEqualTo(14);
    assertThat(first.getContent())
        .extracting(ApplicationSummary::mainPageName)
        .containsExactly("Page 27", "Page 26", "Page 23", "Page 22", "Page 19");
    var second =
        catalog.list(filters, PageRequest.of(1, 5, Sort.by(Sort.Direction.DESC, "mainPageName")));
    assertThat(second.getTotalElements()).isEqualTo(14);
    assertThat(second.getContent())
        .extracting(ApplicationSummary::mainPageName)
        .containsExactly("Page 18", "Page 15", "Page 14", "Page 11", "Page 10");
    var numeric =
        catalog.list(Map.of(), PageRequest.of(0, 10, Sort.by("attachedPageCount", "name")));
    assertThat(numeric.getContent())
        .extracting(ApplicationSummary::attachedPageCount)
        .containsExactly(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 1L, 1L);
  }

  @Test
  void publicationDestinationsArePagedFilteredAndOwnedByTheApplicationAndTenant() {
    var app = catalog.create(new CreateApplication("Publication", null, "Main"));
    for (int index = 0; index < 26; index++) {
      catalog.addPage(app.application().id(), new CreatePage("Destination " + index, null));
    }
    var first = catalog.publicationPages(app.application().id(), Map.of(), PageRequest.of(0, 10));
    var second = catalog.publicationPages(app.application().id(), Map.of(), PageRequest.of(1, 10));
    assertThat(first.getTotalElements()).isEqualTo(27);
    assertThat(first.getContent()).hasSize(10).doesNotContainAnyElementsOf(second.getContent());
    var exact =
        catalog.publicationPages(
            app.application().id(),
            Map.of("id", "equals:" + first.getContent().getFirst().id()),
            PageRequest.of(0, 10));
    assertThat(exact.getContent()).hasSize(1);
    context("b", Map.of());
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> catalog.publicationPages(app.application().id(), Map.of(), PageRequest.of(0, 10)))
        .isInstanceOf(org.simplepoint.plugin.app.form.api.error.ApplicationFormException.class);
  }

  @Test
  void legacyKeywordIsLiteralAndCombinesWithHeaderFilters() {
    assertThat(catalog.list("%_!", 0, 20).getContent())
        .extracting(ApplicationSummary::name)
        .containsExactly("Literal %_!");
    assertThat(
            catalog
                .list(
                    Map.of("keyword", "APP", "attachedPageCount", "equals:3"),
                    PageRequest.of(0, 20))
                .getTotalElements())
        .isEqualTo(7);
    assertThat(
            catalog.list(Map.of("name", "like:foreign"), PageRequest.of(0, 20)).getTotalElements())
        .isZero();
  }

  @Test
  void equalValuesHaveStableNonOverlappingPagesAndUnknownFieldsFailClosed() {
    var first = catalog.list(Map.of("name", "like:App"), PageRequest.of(0, 10)).getContent();
    var next = catalog.list(Map.of("name", "like:App"), PageRequest.of(1, 10)).getContent();
    assertThat(first)
        .extracting(ApplicationSummary::id)
        .doesNotContainAnyElementsOf(next.stream().map(ApplicationSummary::id).toList());
    assertThat(catalog.list(Map.of("name", "like:App"), PageRequest.of(0, 10)).getContent())
        .isEqualTo(first);
    assertThatThrownBy(() -> catalog.list(Map.of("tenantId", "equals:b"), PageRequest.of(0, 20)))
        .isInstanceOf(InvalidQueryException.class);
    assertThatThrownBy(() -> catalog.list(Map.of(), PageRequest.of(0, 501)))
        .isInstanceOf(InvalidQueryException.class);
  }

  @Test
  void querySchemaAndFieldPermissionsAgreeAndMissingScopeNeverListsAllTenants() {
    var json = new com.fasterxml.jackson.databind.ObjectMapper();
    var schema = json.valueToTree(catalog.schema());
    assertThat(schema.at("/schema/properties/attachedPageCount/type").asText())
        .isEqualTo("integer");
    assertThat(schema.at("/schema/properties/mainPageName/title").asText())
        .isEqualTo("i18n:app.application.mainPageName");
    assertThat(schema.at("/schema/properties/createdBy").isMissingNode()).isTrue();
    context("a", Map.of("ApplicationSummary#description", "HIDDEN"));
    assertThat(
            json.valueToTree(catalog.schema()).at("/schema/properties/description").isMissingNode())
        .isTrue();
    assertThatThrownBy(
            () -> catalog.list(Map.of("description", "like:Description"), PageRequest.of(0, 20)))
        .isInstanceOf(InvalidQueryException.class);
    assertThatThrownBy(() -> catalog.list("Description", 0, 20))
        .isInstanceOf(InvalidQueryException.class);
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    assertThatThrownBy(() -> catalog.list(Map.of(), PageRequest.of(0, 20)))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void mainPageAndChildCountCannotJoinForeignTenantOrAnotherApplication() {
    var own = catalog.list("App 00", 0, 20).getContent().getFirst();
    context("b", Map.of());
    var foreign = catalog.list("foreign", 0, 20).getContent().getFirst();
    var wrongMain = session.find(WorkspaceApplication.class, own.id());
    wrongMain.setMainPageId(foreign.mainPageId());
    var child =
        session
            .createQuery(
                "from WorkspaceApplicationPage p where p.applicationId = :id and p.kind ="
                    + " 'ATTACHED'",
                WorkspaceApplicationPage.class)
            .setParameter("id", foreign.id())
            .getResultList()
            .getFirst();
    // Deliberately corrupt old data at the SQL boundary; joins must still enforce ownership.
    session.flush();
    session
        .createNativeMutationQuery(
            "update simpoint_app_pages set application_id = :own where id = :child")
        .setParameter("own", own.id())
        .setParameter("child", child.getId())
        .executeUpdate();
    session.clear();
    context("a", Map.of());
    var result = catalog.list("App 00", 0, 20).getContent().getFirst();
    assertThat(result.mainPageName()).isNull();
    assertThat(result.attachedPageCount()).isZero();
  }
}
