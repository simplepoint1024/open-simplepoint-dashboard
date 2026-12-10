package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.plugin.app.form.api.ApplicationFormApiVersion;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormPageBindingStatus;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormPublicationStatus;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormStatus;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormCommand;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormSceneType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.PrepareApplicationFormDataCommand;
import org.simplepoint.plugin.app.form.api.model.SaveApplicationFormDraftCommand;
import org.simplepoint.plugin.app.form.api.service.ApplicationAccessPort;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormService;
import org.simplepoint.plugin.app.form.configuration.ApplicationFormPublicationProperties;
import org.simplepoint.plugin.app.form.entity.ApplicationFormDraftEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormPageBindingEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormPublicationEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormRemovalEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormSubmissionEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormVersionEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormWritePolicyPublicationEntity;
import org.simplepoint.plugin.app.form.entity.FormFreezeReceipt;
import org.simplepoint.plugin.app.form.service.FormDnaSchemaPublicationCoordinator.PreparedDnaSchema;
import org.simplepoint.plugin.dna.runtime.api.migration.SchemaMigrationStatus;

class ApplicationFormPublicationStateServiceTest {

  private static final String APPLICATION_ID = "69ed957e-2027-451c-8765-231976b6e82a";
  private static final Instant START = Instant.parse("2026-10-13T00:00:00Z");

  private SessionFactory sessionFactory;
  private Session session;
  private FormStorageProjectionCompiler storageCompiler;
  private ApplicationAccessPort applicationAccess;
  private FormRequestContext requestContext;
  private String formId;

  @BeforeEach
  void setUp() {
    var registry =
        new StandardServiceRegistryBuilder()
            .applySetting(
                "hibernate.connection.url", "jdbc:h2:mem:app-publish-" + UUID.randomUUID())
            .applySetting("hibernate.hbm2ddl.auto", "create-drop")
            .build();
    sessionFactory =
        new MetadataSources(registry)
            .addAnnotatedClass(ApplicationFormEntity.class)
            .addAnnotatedClass(ApplicationFormDraftEntity.class)
            .addAnnotatedClass(ApplicationFormVersionEntity.class)
            .addAnnotatedClass(FormFreezeReceipt.class)
            .addAnnotatedClass(ApplicationFormPublicationEntity.class)
            .addAnnotatedClass(ApplicationFormPageBindingEntity.class)
            .addAnnotatedClass(ApplicationFormRemovalEntity.class)
            .addAnnotatedClass(ApplicationFormSubmissionEntity.class)
            .addAnnotatedClass(ApplicationFormWritePolicyPublicationEntity.class)
            .buildMetadata()
            .buildSessionFactory();
    session = sessionFactory.openSession();
    ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    storageCompiler = new FormStorageProjectionCompiler(mapper);
    applicationAccess = applicationAccessPort();
    requestContext = new FormRequestContext();
    authorize();
    inTransaction(
        () -> {
          var forms =
              new ApplicationFormServiceImpl(
                  session,
                  applicationAccess,
                  requestContext,
                  new FormDocumentValidator(new DefaultFormComponentRegistry()),
                  new FormDocumentCodec(mapper),
                  storageCompiler,
                  org.mockito.Mockito.mock(FormRelationTargetResolver.class));
          var form =
              forms.create(
                  new CreateApplicationFormCommand(APPLICATION_ID, "orders", "Orders", null));
          formId = form.id();
          forms.saveDraft(
              APPLICATION_ID,
              formId,
              new SaveApplicationFormDraftCommand(0, document("Order number")));
          forms.createVersion(APPLICATION_ID, formId, 1);
          forms.saveDraft(
              APPLICATION_ID,
              formId,
              new SaveApplicationFormDraftCommand(1, document("Order reference")));
          forms.createVersion(APPLICATION_ID, formId, 2);
        });
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    if (session != null) {
      if (session.getTransaction().isActive()) {
        session.getTransaction().rollback();
      }
      session.close();
    }
    if (sessionFactory != null) {
      sessionFactory.close();
    }
  }

  @Test
  void claimsCompletesAndReplaysOneFormVersion() {
    ApplicationFormPublicationStateService state = stateAt(START);
    var claim =
        inTransaction(
            () ->
                state.claim(
                    APPLICATION_ID,
                    formId,
                    new PrepareApplicationFormDataCommand(1, "publish-orders-v1")));

    assertThat(claim.execute()).isTrue();
    assertThat(claim.view().status()).isEqualTo(ApplicationFormPublicationStatus.DATA_PREPARING);
    assertThat(claim.view().attempt()).isEqualTo(1);

    var active = new PreparedDnaSchema("model-a", 1, "migration-a", SchemaMigrationStatus.ACTIVE);
    var complete =
        inTransaction(
            () ->
                state.completeData(
                    claim.work().publicationId(), claim.work().executionToken(), active));
    assertThat(complete.status()).isEqualTo(ApplicationFormPublicationStatus.DATA_READY);
    assertThat(complete.dataReady()).isTrue();

    var replay =
        inTransaction(
            () ->
                state.claim(
                    APPLICATION_ID,
                    formId,
                    new PrepareApplicationFormDataCommand(1, "another-click")));
    assertThat(replay.execute()).isFalse();
    assertThat(replay.view().id()).isEqualTo(claim.view().id());

    inTransaction(
        () -> {
          ApplicationFormEntity form = session.find(ApplicationFormEntity.class, formId);
          ApplicationFormVersionEntity version =
              session
                  .createQuery(
                      "from ApplicationFormVersionEntity version where version.formId = :form "
                          + "and version.versionNumber = 1",
                      ApplicationFormVersionEntity.class)
                  .setParameter("form", formId)
                  .getSingleResult();
          assertThat(form.getPhysicalModelId()).isEqualTo("model-a");
          assertThat(version.getPhysicalModelVersion()).isEqualTo(1);
        });
  }

  @Test
  void preservesTheLeaseAndReclaimsOnlyAfterItExpires() {
    var first =
        inTransaction(
            () ->
                stateAt(START)
                    .claim(
                        APPLICATION_ID,
                        formId,
                        new PrepareApplicationFormDataCommand(1, "publish-orders-v1")));
    var concurrent =
        inTransaction(
            () ->
                stateAt(START.plusSeconds(30))
                    .claim(
                        APPLICATION_ID,
                        formId,
                        new PrepareApplicationFormDataCommand(1, "publish-orders-v1")));
    assertThat(concurrent.execute()).isFalse();

    var reclaimed =
        inTransaction(
            () ->
                stateAt(START.plusSeconds(1_201))
                    .claim(
                        APPLICATION_ID,
                        formId,
                        new PrepareApplicationFormDataCommand(1, "publish-orders-v1")));
    assertThat(reclaimed.execute()).isTrue();
    assertThat(reclaimed.view().status()).isEqualTo(ApplicationFormPublicationStatus.RETRYING);
    assertThat(reclaimed.view().attempt()).isEqualTo(2);
    assertThat(reclaimed.work().executionToken()).isNotEqualTo(first.work().executionToken());
    assertThat(reclaimed.work().recoverStaleDna()).isTrue();
  }

  @Test
  void retriesFailuresAndRejectsKeyReuseForAnotherVersion() {
    var first =
        inTransaction(
            () ->
                stateAt(START)
                    .claim(
                        APPLICATION_ID,
                        formId,
                        new PrepareApplicationFormDataCommand(1, "publish-orders-v1")));
    inTransaction(
        () ->
            stateAt(START)
                .fail(
                    first.work().publicationId(),
                    first.work().executionToken(),
                    ApplicationFormErrorCode.PUBLICATION_FAILED));
    var retry =
        inTransaction(
            () ->
                stateAt(START.plusSeconds(1))
                    .claim(
                        APPLICATION_ID,
                        formId,
                        new PrepareApplicationFormDataCommand(1, "publish-orders-v1")));
    assertThat(retry.execute()).isTrue();
    assertThat(retry.view().attempt()).isEqualTo(2);
    assertThat(retry.work().recoverStaleDna()).isFalse();

    assertThatThrownBy(
            () ->
                inTransaction(
                    () ->
                        stateAt(START)
                            .claim(
                                APPLICATION_ID,
                                formId,
                                new PrepareApplicationFormDataCommand(2, "publish-orders-v1"))))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            exception ->
                assertThat(exception.errorCode())
                    .isEqualTo(ApplicationFormErrorCode.PUBLICATION_IDEMPOTENCY_CONFLICT));
  }

  private ApplicationFormPublicationStateService stateAt(final Instant instant) {
    return stateAt(instant, new FormDocumentValidator(new DefaultFormComponentRegistry()));
  }

  private ApplicationFormPublicationStateService stateAt(
      final Instant instant, final FormDocumentValidator validator) {
    ApplicationFormPublicationProperties properties = new ApplicationFormPublicationProperties();
    return new ApplicationFormPublicationStateService(
        session,
        requestContext,
        storageCompiler,
        validator,
        new FormDocumentCodec(new ObjectMapper()),
        Clock.fixed(instant, ZoneOffset.UTC),
        properties);
  }

  @Test
  void frozenRelationsAreCheckedBeforeReturningExecutableDnaWork() {
    var document = FormRelationPublicationProjectionTest.document();
    var bindings = FormRelationPublicationProjectionTest.bindings(document);
    installSnapshot(document, bindings, bindings, false);
    // Exercise the persistence boundary below the public relation rollout gate.
    var state = stateAt(START, org.mockito.Mockito.mock(FormDocumentValidator.class));
    var claim =
        inTransaction(
            () ->
                state.claim(
                    APPLICATION_ID,
                    formId,
                    new PrepareApplicationFormDataCommand(1, "relation-publication")));
    assertThat(claim.execute()).isTrue();
    assertThat(claim.work().relationBindings()).containsExactlyElementsOf(bindings);
    assertThat(claim.work().schema().references())
        .singleElement()
        .satisfies(reference -> assertThat(reference.targetModelId()).isEqualTo("model-customer"));
  }

  @Test
  void mismatchedFrozenTargetCannotStartPhysicalPreparation() {
    var document = FormRelationPublicationProjectionTest.document();
    var bindings = FormRelationPublicationProjectionTest.bindings(document);
    var first = bindings.getFirst();
    var replaced =
        new FormRelationBinding(
            first.relationId(),
            first.target(),
            first.targetPageId(),
            first.targetResourceCode(),
            "replacement-model");
    installSnapshot(document, List.of(replaced, bindings.getLast()), bindings, false);
    assertSnapshotRejected();
  }

  @Test
  void mismatchedDocumentChecksumCannotStartPhysicalPreparation() {
    installSnapshot(document("Order number"), List.of(), List.of(), true);
    assertSnapshotRejected();
  }

  private void assertSnapshotRejected() {
    var state = stateAt(START, org.mockito.Mockito.mock(FormDocumentValidator.class));
    assertThatThrownBy(
            () ->
                inTransaction(
                    () ->
                        state.claim(
                            APPLICATION_ID,
                            formId,
                            new PrepareApplicationFormDataCommand(1, "invalid-snapshot"))))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            failure ->
                assertThat(failure.errorCode())
                    .isEqualTo(ApplicationFormErrorCode.PERSISTENCE_FAILED));
    session.clear();
    assertThat(
            inTransaction(
                () ->
                    session
                        .createQuery(
                            "select count(p) from ApplicationFormPublicationEntity p", Long.class)
                        .getSingleResult()))
        .isZero();
  }

  private void installSnapshot(
      ApplicationFormDocument document,
      List<FormRelationBinding> frozen,
      List<FormRelationBinding> physical,
      boolean corruptChecksum) {
    var codec = new FormDocumentCodec(new ObjectMapper());
    var encoded = codec.encode(document);
    var projection = storageCompiler.compile(document, physical, true);
    inTransaction(
        () ->
            session
                .createNativeMutationQuery(
                    "update simpoint_app_form_versions set document_json=:document,"
                        + " checksum=:checksum, storage_schema_json=:schema,"
                        + " storage_checksum=:storageChecksum, relation_bindings_json=:bindings"
                        + " where form_id=:form and version_number=1")
                .setParameter("document", encoded.json())
                .setParameter("checksum", corruptChecksum ? "invalid" : encoded.checksum())
                .setParameter("schema", projection.json())
                .setParameter("storageChecksum", projection.checksum())
                .setParameter("bindings", codec.encodeRelationBindings(document, frozen))
                .setParameter("form", formId)
                .executeUpdate());
    session.clear();
  }

  @Test
  void cancelledPageReleasesDoNotPermanentlyBlockTheNextSchemaVersion() {
    var state = stateAt(START);
    var first =
        inTransaction(
            () ->
                state.claim(
                    APPLICATION_ID, formId, new PrepareApplicationFormDataCommand(1, "initial")));
    inTransaction(
        () ->
            state.completeData(
                first.work().publicationId(),
                first.work().executionToken(),
                new PreparedDnaSchema("model-a", 1, "migration-a", SchemaMigrationStatus.ACTIVE)));
    assertNextVersionBlocked(state);
    // A cancellation from another tenant cannot relax this tenant's data preparation lock.
    inTransaction(
        () -> persistBinding("foreign", "tenant-b", ApplicationFormPageBindingStatus.CANCELLED));
    assertNextVersionBlocked(state);
    inTransaction(
        () -> persistBinding("cancelled", "tenant-a", ApplicationFormPageBindingStatus.CANCELLED));
    inTransaction(
        () ->
            persistBinding(
                "still-running", "tenant-a", ApplicationFormPageBindingStatus.RESOURCE_READY));
    assertNextVersionBlocked(state);
    inTransaction(
        () ->
            session
                .find(ApplicationFormPageBindingEntity.class, "still-running")
                .setStatus(ApplicationFormPageBindingStatus.CANCELLED));
    var next =
        inTransaction(
            () ->
                state.claim(
                    APPLICATION_ID, formId, new PrepareApplicationFormDataCommand(2, "next")));
    assertThat(next.execute()).isTrue();
    var old =
        inTransaction(
            () ->
                state.claim(
                    APPLICATION_ID, formId, new PrepareApplicationFormDataCommand(1, "initial")));
    assertThat(old.execute()).isFalse();
    assertThat(old.view().status()).isEqualTo(ApplicationFormPublicationStatus.DATA_READY);
    assertThat(old.view().id()).isEqualTo(first.view().id());
  }

  @Test
  void cancelledBindingDoesNotReleaseAnUnfinishedPhysicalSchemaPreparation() {
    var state = stateAt(START);
    inTransaction(
        () ->
            state.claim(
                APPLICATION_ID, formId, new PrepareApplicationFormDataCommand(1, "initial")));
    inTransaction(
        () -> persistBinding("cancelled", "tenant-a", ApplicationFormPageBindingStatus.CANCELLED));
    assertNextVersionBlocked(state);
  }

  @Test
  void removalIgnoresReusableSchemaOnlyAfterItsPageReleasesHaveClosed() {
    var context = AuthorizationContextHolder.getContext();
    context.setScopeType(AuthorizationScopeType.TENANT);
    context.setResources(
        List.of(ApplicationWorkbenchResources.VIEW, ApplicationWorkbenchResources.DELETE_FORM));
    var state = stateAt(START);
    var preparation =
        inTransaction(
            () ->
                state.claim(
                    APPLICATION_ID, formId, new PrepareApplicationFormDataCommand(1, "prepare")));
    inTransaction(
        () -> {
          state.completeData(
              preparation.work().publicationId(),
              preparation.work().executionToken(),
              new PreparedDnaSchema(
                  UUID.randomUUID().toString(), 1, "migration-a", SchemaMigrationStatus.ACTIVE));
          session
              .find(ApplicationFormEntity.class, formId)
              .setStatus(ApplicationFormStatus.PUBLISHED);
        });
    var events = new ArrayList<EventMessage>();
    var removal =
        new ApplicationFormRemoval(
            session,
            applicationAccess,
            requestContext,
            new FormDocumentCodec(new ObjectMapper()),
            org.mockito.Mockito.mock(ApplicationFormService.class),
            events::add);
    var selection =
        List.of(new ApplicationFormRemoval.Selection(formId, 2, UUID.randomUUID(), null));
    assertRemovalBlocked(removal, selection);
    inTransaction(
        () -> persistBinding("cancelled", "tenant-a", ApplicationFormPageBindingStatus.CANCELLED));
    inTransaction(
        () -> persistBinding("live", "tenant-a", ApplicationFormPageBindingStatus.RESOURCE_READY));
    assertRemovalBlocked(removal, selection);
    assertThat(events).isEmpty();
    inTransaction(
        () ->
            session
                .find(ApplicationFormPageBindingEntity.class, "live")
                .setStatus(ApplicationFormPageBindingStatus.RETIRED));
    assertThat(inTransaction(() -> removal.requestBatch(APPLICATION_ID, selection)))
        .containsExactly(
            new ApplicationFormRemoval.Progress(
                selection.getFirst().id().toString(), formId, 2, false));
    assertThat(events)
        .singleElement()
        .satisfies(event -> assertThat(event.resourceId()).isEqualTo(formId));
  }

  private void assertRemovalBlocked(
      ApplicationFormRemoval removal, List<ApplicationFormRemoval.Selection> selection) {
    assertThatThrownBy(() -> inTransaction(() -> removal.requestBatch(APPLICATION_ID, selection)))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            error ->
                assertThat(error.errorCode())
                    .isEqualTo(ApplicationFormErrorCode.FORM_DELETE_BLOCKED));
  }

  private void assertNextVersionBlocked(final ApplicationFormPublicationStateService state) {
    assertThatThrownBy(
            () ->
                inTransaction(
                    () ->
                        state.claim(
                            APPLICATION_ID,
                            formId,
                            new PrepareApplicationFormDataCommand(2, "next"))))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            error ->
                assertThat(error.errorCode())
                    .isEqualTo(ApplicationFormErrorCode.PUBLICATION_IN_PROGRESS));
  }

  private void persistBinding(
      final String id, final String tenant, final ApplicationFormPageBindingStatus status) {
    var binding = new ApplicationFormPageBindingEntity();
    binding.setId(id);
    binding.setTenantId(tenant);
    binding.setApplicationId(APPLICATION_ID);
    binding.setPageId(id);
    binding.setFormId(formId);
    binding.setFormVersion(1);
    binding.setSceneId("main");
    binding.setIdempotencyKey(id);
    binding.setResourceManagedKey("page:" + id);
    binding.setStatus(status);
    binding.setCreatedAt(START);
    binding.setUpdatedAt(START);
    session.persist(binding);
  }

  private <T> T inTransaction(final java.util.concurrent.Callable<T> work) {
    session.beginTransaction();
    try {
      T result = work.call();
      session.getTransaction().commit();
      return result;
    } catch (RuntimeException exception) {
      session.getTransaction().rollback();
      throw exception;
    } catch (Exception exception) {
      session.getTransaction().rollback();
      throw new IllegalStateException(exception);
    }
  }

  private void inTransaction(final Runnable work) {
    inTransaction(
        () -> {
          work.run();
          return null;
        });
  }

  private static ApplicationFormDocument document(final String label) {
    FormFieldDefinition field =
        new FormFieldDefinition(
            "order_number",
            "order_number",
            label,
            "Order number",
            FormFieldType.STRING,
            FormStorageMode.STORED,
            true,
            false,
            64,
            null,
            null,
            null,
            List.of());
    return new ApplicationFormDocument(
        ApplicationFormApiVersion.DOCUMENT_V1,
        List.of(field),
        List.of(),
        List.of(
            new FormSceneDefinition(
                "main",
                "main",
                "Main",
                FormSceneType.MAIN,
                null,
                new FormComponentDefinition(
                    "root",
                    "layout.form",
                    ApplicationFormApiVersion.RENDERER_V1,
                    null,
                    24,
                    null,
                    null,
                    null,
                    null,
                    false,
                    Map.of(),
                    List.of(
                        new FormComponentDefinition(
                            "order-input",
                            "field.text",
                            "1",
                            field.fieldId(),
                            24,
                            null,
                            null,
                            null,
                            null,
                            false,
                            Map.of(),
                            List.of()))))),
        List.of());
  }

  private static void authorize() {
    AuthorizationContext context = new AuthorizationContext();
    context.setUserId("user-a");
    context.setAttributes(Map.of("X-Tenant-Id", "tenant-a"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, context);
  }

  private static ApplicationAccessPort applicationAccessPort() {
    return (tenantId, applicationId) -> {
      if (!"tenant-a".equals(tenantId) || !APPLICATION_ID.equals(applicationId)) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.APPLICATION_NOT_FOUND, "Application was not found");
      }
    };
  }
}
