package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.simplepoint.events.api.EventPublisher;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationPageBindingTarget;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Kind;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Mode;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Selection;
import org.simplepoint.plugin.app.form.api.service.ApplicationAccessPort;
import org.simplepoint.plugin.app.form.api.service.ApplicationPageAccessPort;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels;
import org.simplepoint.plugin.app.form.entity.FormEventSubscriptionEntity;
import org.simplepoint.plugin.app.form.entity.FormExternalInvocation;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;

class FormEventSubscriptionBoundaryTest {
  @Test
  void selectionsRequireAnEventAndAtLeastOneMainOrDetailField() {
    assertThatThrownBy(() -> new Selection(Set.of(), Set.of("name"), Map.of(), Mode.INLINE))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new Selection(Set.of(Kind.APPROVED), Set.of(), Map.of(), Mode.REFERENCE))
        .isInstanceOf(IllegalArgumentException.class);
    var detailOnly =
        new Selection(
            Set.of(Kind.APPROVED), Set.of(), Map.of("items", Set.of("sku")), Mode.REFERENCE);
    assertThat(detailOnly.details()).containsKey("items");
    assertThat(new FormEventSubscription.Change(1, null).selection()).isNull();
  }

  @Test
  void inboundScalarMappingsAcceptNullAndRejectNestedValuesInTheHeaderAndDetail() throws Exception {
    var mapper = new ObjectMapper();
    var codec = new FormSubmissionCodec(mapper);
    var invocation =
        new FormEventSubscription.Invocation(
            FormEventSubscription.Action.CREATE_DRAFT,
            Map.of("amount", "total"),
            Map.of(
                "lines", new FormEventSubscription.DetailInput("items", Map.of("qty", "quantity"))),
            null,
            null);
    assertThat(
            FormExternalInvocationInput.map(
                invocation, mapper.readTree("{\"amount\":null,\"lines\":[{\"qty\":5}]}"), codec))
        .containsEntry("total", null)
        .containsEntry("items", List.of(Map.of("values", Map.of("quantity", 5))));
    for (var invalid : List.of("{\"amount\":{}}", "{\"lines\":[{\"qty\":[2]}]}")) {
      assertThatThrownBy(
              () -> FormExternalInvocationInput.map(invocation, mapper.readTree(invalid), codec))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Test
  void definiteFailureAfterEarlierLeaseStartedWritingRequiresReconciliation() {
    var em = mock(EntityManager.class);
    final var journal =
        new FormExternalInvocationJournal(
            em,
            Clock.systemUTC(),
            new FormSubmissionCodec(new ObjectMapper()),
            mock(FormEventSubscriptionStore.class),
            mock(EventPublisher.class));
    final var channel =
        new FormIntegrationChannels.Channel("tenant", "client", "client", "ext-client");
    var work =
        new FormExternalInvocationJournal.Work(
            "request", "lease", "tenant", "ext-client", "client", "page", "grant", 1, null);
    var row = new FormExternalInvocation();
    row.setId(work.id());
    row.setTenantId(work.tenant());
    row.setPageId(work.page());
    row.setGrantRevision(work.revision());
    row.setGrantId(work.grant());
    row.setRequestId("external-request");
    when(em.find(FormExternalInvocation.class, work.id(), LockModeType.PESSIMISTIC_WRITE))
        .thenReturn(row);
    row.setExecutionToken(work.token());
    journal.failed(work, channel, "RECORD_INVALID", true);
    assertThat(row.getState()).isEqualTo("REJECTED");

    row.setExecutionToken(work.token());
    row.setWriteStarted(true);
    journal.failed(work, channel, "RESOURCE_ACCESS_DENIED", true);
    assertThat(row.getState()).isEqualTo("ATTENTION");
    assertThat(row.getNextAttemptAt()).isNull();
  }

  @Test
  void historicalRevocationIsScopedRevisionCheckedAndRepeatableAfterTheServiceWasUninstalled() {
    var registry =
        new StandardServiceRegistryBuilder()
            .applySetting(
                "hibernate.connection.url", "jdbc:h2:mem:subscription-" + UUID.randomUUID())
            .applySetting("hibernate.hbm2ddl.auto", "create-drop")
            .build();
    try (var factory =
            new MetadataSources(registry)
                .addAnnotatedClass(FormEventSubscriptionEntity.class)
                .buildMetadata()
                .buildSessionFactory();
        var em = factory.createEntityManager()) {
      em.getTransaction().begin();
      em.persist(grant("old", "tenant", "page", 1));
      em.persist(grant("active", "tenant", "page", 2));
      em.persist(grant("other-tenant", "other", "page", 1));
      em.persist(grant("other-page", "tenant", "other-page", 1));
      em.getTransaction().commit();
      var pages = mock(ApplicationPageAccessPort.class);
      var active = new ApplicationPageBindingTarget("page", "Application", "form", 2, "page");
      when(pages.requireActiveBinding("tenant", "app", "page")).thenReturn(active);
      var store =
          new FormEventSubscriptionStore(
              em,
              new FormSubmissionCodec(new ObjectMapper()),
              Clock.systemUTC(),
              new FormIntegrationChannels(List.of()),
              null,
              mock(ApplicationAccessPort.class),
              pages);
      var form = mock(PublishedApplicationForm.class);
      when(form.tenantId()).thenReturn("tenant");
      when(form.applicationId()).thenReturn("app");
      when(form.pageId()).thenReturn("page");
      when(form.formId()).thenReturn("form");
      when(form.formVersion()).thenReturn(2);
      assertThat(store.history(form, 0, 50).content())
          .extracting(FormEventSubscription.HistoricalGrant::id)
          .containsExactly("old");
      em.getTransaction().begin();
      for (var unavailable : List.of("other-page", "other-tenant", "active")) {
        assertThatThrownBy(() -> store.revokeHistorical(form, unavailable, 4))
            .isInstanceOfSatisfying(
                ApplicationFormException.class,
                failure ->
                    assertThat(failure.errorCode())
                        .isEqualTo(ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED));
      }
      assertThatThrownBy(() -> store.revokeHistorical(form, "old", 3))
          .isInstanceOfSatisfying(
              ApplicationFormException.class,
              failure ->
                  assertThat(failure.errorCode())
                      .isEqualTo(ApplicationFormErrorCode.RECORD_CONFLICT));
      when(pages.requireActiveBinding("tenant", "app", "page"))
          .thenReturn(new ApplicationPageBindingTarget("page", "Application", "form", 1, "page"));
      assertThatThrownBy(() -> store.revokeHistorical(form, "old", 4))
          .isInstanceOfSatisfying(
              ApplicationFormException.class,
              failure ->
                  assertThat(failure.errorCode())
                      .isEqualTo(ApplicationFormErrorCode.RECORD_CONFLICT));
      when(pages.requireActiveBinding("tenant", "app", "page")).thenReturn(active);
      store.revokeHistorical(form, "old", 4);
      store.revokeHistorical(form, "old", 4);
      em.getTransaction().commit();
      em.clear();
      assertThat(store.history(form, 0, 50).totalElements()).isZero();
      var old = em.find(FormEventSubscriptionEntity.class, "old");
      assertThat(old.getRevision()).isEqualTo(5);
      assertThat(old.getSelectionJson()).isNull();
      assertThat(em.find(FormEventSubscriptionEntity.class, "active").getGrantJson()).isNotNull();
    } finally {
      StandardServiceRegistryBuilder.destroy(registry);
    }
  }

  private static FormEventSubscriptionEntity grant(
      String id, String tenant, String page, int version) {
    var grant = new FormEventSubscriptionEntity();
    grant.setId(id);
    grant.setClientId("uninstalled");
    grant.setTenantId(tenant);
    grant.setApplicationId("app");
    grant.setPageId(page);
    grant.setFormId("form");
    grant.setFormVersion(version);
    grant.setRevision(4);
    grant.setChangedAt(Instant.EPOCH);
    grant.setGrantJson("{}");
    grant.setSelectionJson("{}");
    return grant;
  }
}
