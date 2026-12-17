package org.simplepoint.plugin.app.form.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.events.api.EventMessage;
import org.simplepoint.events.api.EventPublisher;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.event.FormExternalActionEvents;
import org.simplepoint.plugin.app.form.api.event.FormIntegrationEvents;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDocument;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormStatus;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormCalculation;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Kind;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription.Mode;
import org.simplepoint.plugin.app.form.api.model.FormExecutionPlan;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.FormSceneDefinition;
import org.simplepoint.plugin.app.form.api.model.FormSceneType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.model.FormWorkflowSubmissionCheck;
import org.simplepoint.plugin.app.form.api.model.SubmitApplicationFormCommand;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels;
import org.simplepoint.plugin.app.form.configuration.FormIntegrationChannels.Channel;
import org.simplepoint.plugin.app.form.entity.ApplicationFormEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationFormSubmissionEntity;
import org.simplepoint.plugin.app.form.entity.FormApprovalExecution;
import org.simplepoint.plugin.app.form.entity.FormExternalInvocation;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents.Outcome;
import org.simplepoint.plugin.workflow.api.model.WorkflowFormContract;
import org.simplepoint.plugin.workflow.api.model.WorkflowInvocationContext;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.ProcessInstanceSummary;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.RuntimeForm;
import org.simplepoint.plugin.workflow.api.service.WorkflowBusinessRuntimeService;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;

/** Real control-plane commits, leases and restart; remote ports deliberately lose responses. */
class FormSubmissionRecoveryTest {
  private SessionFactory factory;
  private EntityManager manager;
  private FormSubmissionCodec codec;
  private FormSubmissionJournal journal;
  private TransactionTemplate transaction;
  private FormApprovalExecutionJournal approvals;
  private FormExecutionRuleStore rules;
  private FormEventSubscriptionStore subscriptions;
  private FormExternalInvocationJournal invocations;
  private final Channel clientA = new Channel("tenant", "client-a", "client-a", "ext-test-a");
  private final Channel clientB = new Channel("tenant", "client-b", "client-b", "ext-test-b");
  private final Channel foreignClient = new Channel("other", "client-other", "client-other");
  private final FormIntegrationChannels integrationChannels =
      new FormIntegrationChannels(List.of(clientA, clientB, foreignClient));
  private final org.simplepoint.plugin.app.form.api.service.ApplicationPageAccessPort
      executionPages =
          mock(org.simplepoint.plugin.app.form.api.service.ApplicationPageAccessPort.class);
  private final EventPublisher events = mock(EventPublisher.class);
  private final MutableClock clock = new MutableClock();
  private final ApplicationFormRecordServiceImpl records =
      mock(ApplicationFormRecordServiceImpl.class);
  private final WorkflowBusinessRuntimeService workflow =
      mock(WorkflowBusinessRuntimeService.class);
  private final String id = "a".repeat(64);
  private AcceptedFormSubmission accepted;

  @BeforeEach
  void setup() {
    var registry =
        new StandardServiceRegistryBuilder()
            .applySetting(
                "hibernate.connection.url",
                "jdbc:h2:mem:submission-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1")
            .applySetting("hibernate.hbm2ddl.auto", "create-drop")
            .build();
    factory =
        new MetadataSources(registry)
            .addAnnotatedClass(ApplicationFormEntity.class)
            .addAnnotatedClass(
                org.simplepoint.plugin.app.form.entity.ApplicationFormVersionEntity.class)
            .addAnnotatedClass(
                org.simplepoint.plugin.app.form.entity.ApplicationResourceOfflineEntity.class)
            .addAnnotatedClass(
                org.simplepoint.plugin.app.form.entity.ApplicationFormPageBindingEntity.class)
            .addAnnotatedClass(ApplicationFormSubmissionEntity.class)
            .addAnnotatedClass(FormApprovalExecution.class)
            .addAnnotatedClass(FormExternalInvocation.class)
            .addAnnotatedClass(org.simplepoint.plugin.app.form.entity.FormExecutionRuleEntity.class)
            .addAnnotatedClass(
                org.simplepoint.plugin.app.form.entity.FormEventSubscriptionEntity.class)
            .addAnnotatedClass(org.simplepoint.plugin.app.form.entity.FormEventDeliveryEntity.class)
            .addAnnotatedClass(
                org.simplepoint.plugin.app.form.entity.ApplicationRemovedSubmissionEntity.class)
            .buildMetadata()
            .buildSessionFactory();
    manager = SharedEntityManagerCreator.createSharedEntityManager(factory);
    var transactions = new JpaTransactionManager(factory);
    codec = new FormSubmissionCodec(new ObjectMapper().findAndRegisterModules());
    var interceptor =
        new TransactionInterceptor(transactions, new AnnotationTransactionAttributeSource());
    approvals =
        transactional(
            new FormApprovalExecutionJournal(
                manager,
                codec,
                clock,
                events,
                new FormExecutionPlanJournal(manager, codec, clock, events)),
            FormApprovalExecutionJournal.class,
            interceptor);
    rules =
        transactional(
            new FormExecutionRuleStore(
                manager,
                mock(org.simplepoint.plugin.app.form.api.service.ApplicationAccessPort.class),
                executionPages,
                codec,
                clock),
            FormExecutionRuleStore.class,
            interceptor);
    subscriptions =
        transactional(
            new FormEventSubscriptionStore(
                manager,
                codec,
                clock,
                integrationChannels,
                events,
                mock(org.simplepoint.plugin.app.form.api.service.ApplicationAccessPort.class),
                executionPages),
            FormEventSubscriptionStore.class,
            interceptor);
    invocations =
        transactional(
            new FormExternalInvocationJournal(manager, clock, codec, subscriptions, events),
            FormExternalInvocationJournal.class,
            interceptor);
    journal =
        transactional(
            new FormSubmissionJournal(
                manager, codec, clock, events, approvals, rules, subscriptions),
            FormSubmissionJournal.class,
            interceptor);
    transaction = new TransactionTemplate(transactions);
    transaction.executeWithoutResult(
        status -> {
          var form = new ApplicationFormEntity();
          form.setId("form");
          form.setTenantId("tenant");
          form.setApplicationId("app");
          form.setCode("request");
          form.setName("申请");
          form.setStatus(ApplicationFormStatus.PUBLISHED);
          form.setCreatedAt(clock.instant());
          form.setUpdatedAt(clock.instant());
          manager.persist(form);
        });
    var document =
        new ApplicationFormDocument(
            "1",
            List.of(
                new FormFieldDefinition(
                    "name",
                    "name",
                    "名称",
                    "名称",
                    FormFieldType.STRING,
                    FormStorageMode.STORED,
                    true,
                    true,
                    120,
                    null,
                    null,
                    null,
                    List.of())),
            List.of(),
            List.of(
                new FormSceneDefinition(
                    "main",
                    "main",
                    "申请",
                    FormSceneType.MAIN,
                    null,
                    new FormComponentDefinition(
                        "root",
                        "layout.form",
                        "1",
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
                                "name-input",
                                "field.text",
                                "1",
                                "name",
                                24,
                                null,
                                null,
                                null,
                                null,
                                false,
                                Map.of(),
                                List.of()))))),
            List.of());
    var form =
        new PublishedApplicationForm(
            "tenant",
            "app",
            "page",
            "申请",
            "form",
            "申请",
            1,
            "app.page",
            "model",
            1,
            "f".repeat(64),
            document,
            1,
            1,
            List.of());
    var command =
        new SubmitApplicationFormCommand(
            new ApplicationFormRuntimeIdentity("form", 1),
            "request-key",
            null,
            null,
            "definition",
            1,
            null,
            "采购申请",
            Map.of("name", "原始申请"),
            Map.of(),
            List.of());
    var binding =
        new WorkflowFormContract.Binding("simplepoint-app", "form", 1, Map.of("name", "name"));
    var contract =
        new WorkflowFormContract(
            1,
            List.of(new WorkflowFormContract.Variable("name", "名称", "string", "both", true, null)),
            binding,
            Map.of("review", binding));
    accepted =
        new AcceptedFormSubmission(
            form,
            command,
            new DnaInvocationContext(
                "tenant",
                "actor",
                null,
                "app.page",
                false,
                Set.of("app.page", "app.page.records.create"),
                "SELF",
                Set.of(),
                false,
                List.of(),
                Map.of()),
            new WorkflowInvocationContext(
                "tenant", "actor", false, Set.of("workflow.instances.start"), Set.of()),
            new RuntimeForm(1, contract, binding, Map.of("name", "原始申请")),
            null);
    persistVersion(1, accepted.form().document());
    when(records.captureCreate(any(), any(), org.mockito.ArgumentMatchers.isNull()))
        .thenReturn(
            new ApplicationFormRecordView(
                "record", 0, FormRecordState.SUBMITTED, Map.of("name", "提交快照")));
  }

  private static <T> T transactional(T target, Class<T> type, TransactionInterceptor interceptor) {
    var proxy = new ProxyFactory(target);
    proxy.setProxyTargetClass(true);
    proxy.addAdvice(interceptor);
    return type.cast(proxy.getProxy());
  }

  private void persistVersion(int number, ApplicationFormDocument document) {
    new TransactionTemplate(new JpaTransactionManager(factory))
        .executeWithoutResult(
            status -> {
              var encoded = new FormDocumentCodec(new ObjectMapper()).encode(document);
              var version =
                  new org.simplepoint.plugin.app.form.entity.ApplicationFormVersionEntity();
              version.setId("version-" + number);
              version.setTenantId("tenant");
              version.setFormId("form");
              version.setVersionNumber(number);
              version.setDocumentJson(encoded.json());
              version.setChecksum(encoded.checksum());
              version.setStorageSchemaJson("{}");
              version.setStorageChecksum("f".repeat(64));
              version.setPhysicalModelVersion(number);
              version.setRendererVersion("1");
              version.setCreatedAt(clock.instant());
              manager.persist(version);
              var form = manager.find(ApplicationFormEntity.class, "form");
              form.setPublishedVersion(number);
              form.setLatestVersion(number);
              form.setPhysicalModelId("model");
            });
  }

  @AfterEach
  void close() {
    org.simplepoint.core.RequestContextHolder.clearContext(
        org.simplepoint.core.RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    org.springframework.security.core.context.SecurityContextHolder.clearContext();
    if (factory != null) {
      factory.close();
    }
  }

  @Test
  void frozenCaptureRequirementsSurvivePersistenceAndDataResponseLoss() {
    var requirements =
        FormSubmissionMapping.captureRequirements(accepted.form(), accepted.workflow());
    assertThat(requirements)
        .containsExactly(
            new org.simplepoint.plugin.dna.runtime.api.record.RecordSnapshotFieldRequirement(
                "name", true, 4000, null, false, false, false));
    var frozen =
        new AcceptedFormSubmission(
            accepted.form(),
            accepted.command(),
            accepted.dataAuthority(),
            accepted.workflowAuthority(),
            accepted.workflow(),
            accepted.previousInstanceId(),
            requirements);
    journal.accept(id, "frozen-fingerprint", frozen);
    var captured =
        new ApplicationFormRecordView(
            "record", 0, FormRecordState.SUBMITTED, Map.of("name", "最终值"));
    when(records.captureCreate(any(), any(), eq(requirements)))
        .thenThrow(new IllegalStateException("data response lost"))
        .thenReturn(captured);
    new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow)).advance(id);
    assertThat(journal.getOwned(id, "tenant", "actor").step()).isEqualTo("PREPARED");
    clock.advance(6);
    new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow)).advance(id);
    project(new Outcome("RUNNING", "process", null));
    verify(records, times(2)).captureCreate(any(), any(), eq(requirements));
    assertThat(journal.getOwned(id, "tenant", "actor").processStatus()).isEqualTo("RUNNING");
  }

  @Test
  void relatedScopeSurvivesRestartAndCannotBeReadThroughAnotherParent() {
    var original = accepted.command();
    var command =
        new SubmitApplicationFormCommand(
            original.runtime(),
            original.idempotencyKey(),
            "record",
            3L,
            original.definitionId(),
            original.definitionVersion(),
            null,
            original.title(),
            Map.of(),
            original.variables(),
            original.ccUserIds());
    var scope =
        new org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordScope(
            "1",
            "customer",
            "customer-model",
            "aaaaaaaa-1111-2222-3333-000000000001",
            org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordScope.Mode.MAINTAIN,
            null);
    var frozen =
        new AcceptedFormSubmission(
            accepted.form(),
            command,
            accepted.dataAuthority(),
            accepted.workflowAuthority(),
            accepted.workflow(),
            null,
            null,
            scope);
    assertThat(codec.read(codec.write(frozen), AcceptedFormSubmission.class)).isEqualTo(frozen);
    journal.accept(id, "related-fingerprint", frozen);
    assertThat(journal.getOwnedRelated(id, "tenant", "actor", scope).step()).isEqualTo("PREPARED");
    var wrong =
        new org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordScope(
            "1",
            "customer",
            "customer-model",
            "aaaaaaaa-1111-2222-3333-000000000002",
            scope.mode(),
            null);
    assertThatThrownBy(() -> journal.getOwnedRelated(id, "tenant", "actor", wrong))
        .isInstanceOf(ApplicationFormException.class);
    assertThatThrownBy(() -> journal.getOwnedRelated(id, "other", "actor", scope))
        .isInstanceOf(ApplicationFormException.class);
    when(records.captureRelatedUpdate(
            any(), eq("record"), any(), org.mockito.ArgumentMatchers.isNull(), eq(scope)))
        .thenThrow(new IllegalStateException("lost scoped capture response"))
        .thenReturn(
            new ApplicationFormRecordView(
                "record", 4, FormRecordState.SUBMITTED, Map.of("name", "关联快照")));
    new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow)).advance(id);
    assertThat(journal.getOwned(id, "tenant", "actor").step()).isEqualTo("PREPARED");
    clock.advance(6);
    new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow)).advance(id);
    var commands =
        org.mockito.ArgumentCaptor.forClass(
            org.simplepoint.plugin.app.form.api.model.UpdateApplicationFormRecordCommand.class);
    verify(records, times(2))
        .captureRelatedUpdate(
            any(),
            eq("record"),
            commands.capture(),
            org.mockito.ArgumentMatchers.isNull(),
            eq(scope));
    assertThat(commands.getAllValues().get(0)).isEqualTo(commands.getAllValues().get(1));
    assertThat(commands.getValue().values()).isEmpty();
    project(new Outcome("RUNNING", "process", null));
    assertThat(journal.getOwnedRelated(id, "tenant", "actor", scope).processStatus())
        .isEqualTo("RUNNING");
    org.mockito.Mockito.verify(records, org.mockito.Mockito.never())
        .captureUpdate(any(), any(), any(), any());
    org.mockito.Mockito.verify(records, org.mockito.Mockito.never())
        .captureCreate(any(), any(), any());
  }

  @Test
  void relatedSubmissionReplayCannotChangeParentOrDowngradeToAnOrdinarySubmission() {
    var original = accepted.command();
    var command =
        new SubmitApplicationFormCommand(
            original.runtime(),
            original.idempotencyKey(),
            "record",
            3L,
            original.definitionId(),
            original.definitionVersion(),
            null,
            original.title(),
            Map.of(),
            original.variables(),
            original.ccUserIds());
    var scope =
        new org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordScope(
            "1",
            "customer",
            "customer-model",
            "aaaaaaaa-1111-2222-3333-000000000001",
            org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordScope.Mode.MAINTAIN,
            null);
    var frozen =
        new AcceptedFormSubmission(
            accepted.form(),
            command,
            accepted.dataAuthority(),
            accepted.workflowAuthority(),
            accepted.workflow(),
            null,
            null,
            scope);
    String identity = codec.fingerprint(List.of("tenant", "app", "page", command.idempotencyKey()));
    String fingerprint =
        codec.fingerprint(List.of("app.submission.related.v1", "app", "page", command, scope));
    var saved = journal.accept(identity, fingerprint, frozen);
    var resolver = mock(PublishedApplicationFormResolver.class);
    when(resolver.resolve("app", "page")).thenReturn(accepted.form());
    var actors = mock(FormRequestContext.class);
    when(actors.requireActor()).thenReturn(new FormRequestContext.FormActor("tenant", "actor"));
    var contexts = mock(DnaInvocationContextFactory.class);
    var processor = mock(FormSubmissionProcessor.class);
    var service =
        new ApplicationFormSubmissionService(
            resolver,
            records,
            contexts,
            new FormWorkflowGateway(workflow),
            journal,
            processor,
            codec,
            actors);
    assertThat(service.submitRelated(accepted.form(), scope, command)).isEqualTo(saved);
    verify(processor).advance(identity);
    verifyNoInteractions(records, contexts, workflow);
    assertThatThrownBy(() -> service.submit("app", "page", command))
        .isInstanceOf(ApplicationFormException.class);
    var changed =
        new org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordScope(
            "1",
            "customer",
            "customer-model",
            "aaaaaaaa-1111-2222-3333-000000000002",
            scope.mode(),
            null);
    assertThatThrownBy(() -> service.submitRelated(accepted.form(), changed, command))
        .isInstanceOf(ApplicationFormException.class);
    assertThatThrownBy(() -> service.submitRelated(accepted.form(), scope, original))
        .isInstanceOf(ApplicationFormException.class);
  }

  @Test
  void acceptedLegacyShapeKeepsAbsentRequirementsWhileNewMetadataRoundTrips() {
    String legacy = codec.write(accepted);
    assertThat(legacy).doesNotContain("snapshotRequirements", "relatedScope");
    assertThat(codec.read(legacy, AcceptedFormSubmission.class).snapshotRequirements()).isNull();
    var requirements =
        FormSubmissionMapping.captureRequirements(accepted.form(), accepted.workflow());
    var frozen =
        new AcceptedFormSubmission(
            accepted.form(),
            accepted.command(),
            accepted.dataAuthority(),
            accepted.workflowAuthority(),
            accepted.workflow(),
            accepted.previousInstanceId(),
            requirements);
    assertThat(codec.read(codec.write(frozen), AcceptedFormSubmission.class)).isEqualTo(frozen);
    assertThat(codec.fingerprint(frozen)).isNotEqualTo(codec.fingerprint(accepted));
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.EnumSource(
      value = org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode.class,
      names = {"RECORD_OPERATION_REJECTED", "RECORD_REFERENCE_CONFLICT"})
  void onlyDurableDataRejectionEndsAnUncommittedIntentAndRetryCannotReviveIt(
      org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode rejectionCode) {
    journal.accept(id, "fingerprint", accepted);
    when(records.captureCreate(any(), any(), org.mockito.ArgumentMatchers.isNull()))
        .thenThrow(new ApplicationFormException(rejectionCode, "Durable negative receipt"));
    var processor =
        new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow));
    processor.advance(id);
    var failed = journal.getOwned(id, "tenant", "actor");
    assertThat(failed.status()).isEqualTo("FAILED");
    assertThat(failed.step()).isEqualTo("TERMINAL");
    assertThat(failed.recordId()).isNull();
    assertThat(failed.processInstanceId()).isNull();
    assertThat(failed.errorCode()).isEqualTo(rejectionCode.name());
    journal.retry(id, "tenant", "actor");
    clock.advance(600);
    processor.advance(id);
    assertThat(journal.recoverable(20)).doesNotContain(id);
    assertThat(journal.getOwned(id, "tenant", "actor")).isEqualTo(failed);
    verifyNoInteractions(workflow);
    verify(records, times(1)).captureCreate(any(), any(), org.mockito.ArgumentMatchers.isNull());
  }

  @Test
  void rejectionCannotEraseCapturedDataOrUseStaleLeases() {
    journal.accept(id, "fingerprint", accepted);
    var first = journal.claim(id);
    journal.rejected(id, "stale-token");
    assertThat(journal.getOwned(id, "tenant", "actor").step()).isEqualTo("PREPARED");
    journal.captured(
        id,
        first.token(),
        new ApplicationFormRecordView(
            "record", 0, FormRecordState.SUBMITTED, Map.of("name", "frozen")));
    clock.advance(121);
    var next = journal.claim(id);
    assertThatThrownBy(() -> journal.rejected(id, next.token()))
        .isInstanceOf(ApplicationFormException.class);
    assertThat(journal.getOwned(id, "tenant", "actor").step()).isEqualTo("DATA_COMMITTED");
    assertThat(journal.snapshot(id, "tenant").record().values()).containsEntry("name", "frozen");
  }

  @Test
  void failedOutboxWriteRollsBackCaptureAndRetryReusesTheSameDataOperation() {
    journal.accept(id, "fingerprint", accepted);
    org.mockito.Mockito.doThrow(new IllegalStateException("outbox failure"))
        .doNothing()
        .when(events)
        .publish(any());
    new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow)).advance(id);
    assertThat(journal.getOwned(id, "tenant", "actor").step()).isEqualTo("PREPARED");
    clock.advance(6);
    new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow)).advance(id);
    assertThat(journal.getOwned(id, "tenant", "actor").step()).isEqualTo("DATA_COMMITTED");
    assertThat(journal.snapshot(id, "tenant").record().values()).containsEntry("name", "提交快照");
    var emitted =
        org.mockito.ArgumentCaptor.forClass(org.simplepoint.events.api.EventMessage.class);
    verify(events, times(2)).publish(emitted.capture());
    assertThat(emitted.getAllValues())
        .allSatisfy(
            event -> {
              WorkflowSubmissionEvents.START.validate(event);
              assertThat(event.operationId()).isEqualTo("submission:" + id);
              assertThat(event.payload().isEmpty()).isTrue();
            });
    assertThat(emitted.getAllValues().getFirst().eventId()).isEqualTo(emitted.getValue().eventId());
    verifyNoInteractions(workflow);
  }

  @Test
  void terminalFirstAndReplayedRunningResultsPreserveTheFinalDecision() {
    journal.accept(id, "fingerprint", accepted);
    var processor =
        new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow));
    processor.advance(id);
    assertThatThrownBy(
            () ->
                transaction.executeWithoutResult(
                    status ->
                        journal.project("other", id, 1, new Outcome("REJECTED", "process", null))))
        .isInstanceOf(ApplicationFormException.class);
    project(new Outcome("REJECTED", "process", null));
    project(new Outcome("RUNNING", "process", null));
    assertThat(journal.getOwned(id, "tenant", "actor").processStatus()).isEqualTo("REJECTED");
    assertThat(journal.recoverable(20)).isEmpty();
    verifyNoInteractions(workflow);
  }

  @Test
  void reconciliationReadsOnlyAnOverdueOrExplicitlyRetriedProjection() {
    journal.accept(id, "fingerprint", accepted);
    var processor =
        new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow));
    processor.advance(id);
    processor.advance(id);
    verifyNoInteractions(workflow);
    clock.advance(121);
    when(workflow.submissionOutcome("tenant", id, 1))
        .thenReturn(new Outcome("RUNNING", "process", null));
    processor.advance(id);
    clock.advance(600);
    processor.advance(id);
    verify(workflow).submissionOutcome("tenant", id, 1);
    journal.retry(id, "tenant", "actor");
    when(workflow.submissionOutcome("tenant", id, 1))
        .thenReturn(new Outcome("COMPLETED", "process", null));
    processor.advance(id);
    assertThat(journal.getOwned(id, "tenant", "actor").processStatus()).isEqualTo("COMPLETED");
  }

  private void project(Outcome outcome) {
    var message = WorkflowSubmissionEvents.result("tenant", id, 1, outcome, clock.instant());
    transaction.executeWithoutResult(
        status -> new FormWorkflowResultHandler(journal).handle(message));
  }

  @Test
  void workflowCompletionNeedsAnAffirmativeApprovalToNotifySubscribersOrExecuteActions() {
    var fixture = approval();
    var form = fixture.submission().form();
    bindExecutionPage(form);
    var allowed =
        new FormEventSubscription.Selection(
            Set.of(Kind.APPROVED), Set.of("name"), Map.of(), Mode.REFERENCE);
    var grant =
        subscriptions.grant(
            form,
            clientA,
            0,
            new FormEventSubscriptionStore.Authority("owner", null, allowed, null, null));
    subscriptions.select(clientA, grant.id(), grant.revision(), allowed);
    for (Boolean decision : java.util.Arrays.asList(false, null)) {
      var submission = decision == null ? "d".repeat(64) : id;
      journal.accept(submission, "fingerprint", fixture.submission());
      var work = journal.claim(submission);
      journal.captured(submission, work.token(), fixture.snapshot());
      var outcome = new Outcome("COMPLETED", "automatic-process", null, clock.instant(), decision);
      transaction.executeWithoutResult(tx -> journal.project("tenant", submission, 1, outcome));
      assertThat(journal.getOwned(submission, "tenant", "actor").processStatus())
          .isEqualTo("COMPLETED");
    }
    assertThat(approvals.due()).isEmpty();
    var deliveries =
        transaction.execute(
            tx ->
                manager
                    .createQuery("select d.fact from FormEventDeliveryEntity d", String.class)
                    .getResultList());
    assertThat(deliveries).isEmpty();
  }

  @Test
  void approvedReceiptRecoversIndependentlyAndRetainsSourceIdentity() {
    var fixture = approval();
    when(records.captureCreate(any(), any(), org.mockito.ArgumentMatchers.isNull()))
        .thenReturn(fixture.snapshot());
    journal.accept(id, "fingerprint", fixture.submission());
    new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow)).advance(id);
    assertThatThrownBy(
            () ->
                transaction.executeWithoutResult(
                    status -> {
                      journal.project(
                          "tenant",
                          id,
                          1,
                          new Outcome("COMPLETED", "process", null, clock.instant(), true));
                      throw new IllegalStateException("rollback");
                    }))
        .isInstanceOf(IllegalStateException.class);
    assertThat(approvals.due()).isEmpty();
    project(new Outcome("COMPLETED", "process", null, clock.instant(), true));
    project(new Outcome("COMPLETED", "process", null, clock.instant(), true));
    assertThat(approvals.due()).hasSize(1);

    var persisted = new java.util.HashMap<String, CreateApplicationFormRecordCommand>();
    when(records.captureCreate(eq(fixture.target()), any()))
        .thenAnswer(
            call -> {
              CreateApplicationFormRecordCommand command = call.getArgument(1);
              var previous = persisted.putIfAbsent(command.idempotencyKey(), command);
              if (previous == null) {
                throw new IllegalStateException("committed response lost");
              }
              assertThat(previous).isEqualTo(command);
              return new ApplicationFormRecordView(
                  "pending-receipt", 0, FormRecordState.DRAFT, command.values());
            });
    fixture.worker().dispatch();
    verify(events, times(1)).publish(any());

    clock.advance(3);
    fixture.worker().dispatch();
    fixture.worker().dispatch();
    assertThat(persisted.values())
        .singleElement()
        .satisfies(
            command -> {
              assertThat(command.state()).isEqualTo(FormRecordState.DRAFT);
              assertThat(command.values()).containsEntry("source-record", "purchase-1");
              assertThat(command.values())
                  .containsEntry(
                      "receipt-lines",
                      List.of(Map.of("values", Map.of("sku", "item-1", "source-row", "line-1"))));
            });
    assertThat(approvals.due()).isEmpty();
    var effects =
        transaction.execute(
            status ->
                manager
                    .createQuery(
                        "from FormApprovalExecution where submissionId = :id",
                        FormApprovalExecution.class)
                    .setParameter("id", id)
                    .getResultList());
    assertThat(effects)
        .anySatisfy(
            row -> {
              assertThat(row.getState()).isEqualTo("SUCCEEDED");
              assertThat(row.getResultRecordId()).isEqualTo("pending-receipt");
            });
  }

  @Test
  void rejectionDoesNotScheduleEffects() {
    var fixture = approval();
    journal.accept(id, "fingerprint", fixture.submission());
    new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow)).advance(id);
    project(new Outcome("REJECTED", "process", null));
    fixture.worker().dispatch();
    assertThat(approvals.due()).isEmpty();
    verify(events).publish(any());
  }

  @Test
  void publishedExecutionKeepsTheAcceptedVersionAndSkipsUnmatchedConditions() {
    var fixture = approval();
    var source = fixture.submission().form();
    var target = fixture.target();
    bindExecutionPage(source);
    bindExecutionPage(target);
    var scope = executionScope(source);
    var condition =
        new org.simplepoint.plugin.app.form.api.model.FormCondition(
            org.simplepoint.plugin.app.form.api.model.FormConditionOperator.IS_EMPTY,
            "name",
            List.of(),
            List.of());
    var rule =
        executionReceipt(
            target,
            condition,
            "source-record",
            "order-lines",
            "receipt-lines",
            "source-row",
            Map.of("item", "sku"));
    assertThat(rules.save(scope, "actor", 0, rule)).isEqualTo(1);
    assertThat(rules.save(scope, "actor", 0, rule)).isEqualTo(1);
    assertThat(rules.requireDraft(scope, 1)).isEqualTo(rule);
    assertThatThrownBy(() -> rules.requireDraft(scope, 0))
        .isInstanceOf(ApplicationFormException.class);
    assertThatThrownBy(() -> rules.publish(scope, "actor", 0, rule))
        .isInstanceOf(ApplicationFormException.class);
    var published = rules.publish(scope, "actor", 1, rule);
    assertThat(rules.publish(scope, "actor", 1, rule)).isEqualTo(published);
    assertThat(published.version()).isEqualTo(1);

    when(records.captureCreate(any(), any(), org.mockito.ArgumentMatchers.isNull()))
        .thenReturn(fixture.snapshot());
    journal.accept(id, "fingerprint", fixture.submission());
    var processor =
        new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow));
    processor.advance(id);
    var frozen = journal.snapshot(id, "tenant").accepted();
    assertThat(frozen.publishedExecutionVersion()).isEqualTo(1);
    assertThat(frozen.executionCondition()).isEqualTo(condition);

    var disabled =
        new org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Spec(
            org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Action.NONE,
            null,
            null,
            null);
    assertThat(rules.save(scope, "actor", 1, disabled)).isEqualTo(2);
    assertThat(rules.publish(scope, "actor", 2, disabled).version()).isEqualTo(2);
    var nextId = "c".repeat(64);
    journal.accept(nextId, "fingerprint", fixture.submission());
    processor.advance(nextId);
    var later = journal.snapshot(nextId, "tenant").accepted();
    assertThat(later.publishedExecutionVersion()).isEqualTo(2);
    assertThat(later.approvalPlan()).isNull();
    assertThat(journal.snapshot(id, "tenant").accepted().approvalPlan())
        .isEqualTo(frozen.approvalPlan());

    project(new Outcome("COMPLETED", "process", null, clock.instant(), true));
    fixture.worker().dispatch();
    var states =
        transaction.execute(
            status ->
                manager
                    .createQuery(
                        "select e.state from FormApprovalExecution e where e.submissionId = :id",
                        String.class)
                    .setParameter("id", id)
                    .getResultList());
    assertThat(states).containsExactly("SKIPPED");
    verify(records, times(0)).captureCreate(eq(target), any());
    assertThat(rules.workspace(scope).versions().stream().map(item -> item.version()))
        .containsExactly(2, 1);
  }

  @Test
  void executionStepsFollowOnlyTheFrozenPlanAndMatchingBusinessReceipt() {
    var fixture = approval();
    var source = fixture.submission().form();
    bindExecutionPage(source);
    var scope = executionScope(source);
    var writeback =
        new FormExecutionPlan.Writeback(
            null,
            FormExecutionPlan.ConflictPolicy.PROTECT_FIELDS,
            List.of(
                new FormExecutionPlan.Assignment(
                    new FormExecutionPlan.Target(null, "name"),
                    new FormExecutionPlan.Value(
                        FormExecutionPlan.Source.DECISION, null, null, null, null))));
    var spec =
        FormExecutionRule.Spec.plan(
            new FormExecutionPlan(
                List.of(
                    new FormExecutionPlan.Step(
                        "started",
                        "Approved",
                        new FormExecutionPlan.Trigger(FormExecutionPlan.TriggerKind.APPROVED, null),
                        null,
                        writeback,
                        null),
                    new FormExecutionPlan.Step(
                        "confirmed",
                        "Confirmed",
                        new FormExecutionPlan.Trigger(
                            FormExecutionPlan.TriggerKind.STEP_SUCCEEDED, "started"),
                        null,
                        writeback,
                        null),
                    new FormExecutionPlan.Step(
                        "rejected",
                        "Rejected",
                        new FormExecutionPlan.Trigger(
                            FormExecutionPlan.TriggerKind.STEP_FAILED, "started"),
                        null,
                        writeback,
                        null))));
    rules.save(scope, "actor", 0, spec);
    rules.publish(scope, "actor", 1, spec);
    when(records.captureCreate(any(), any(), org.mockito.ArgumentMatchers.isNull()))
        .thenReturn(fixture.snapshot());
    journal.accept(id, "fingerprint", fixture.submission());
    new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow)).advance(id);
    var disabled = new FormExecutionRule.Spec(FormExecutionRule.Action.NONE, null, null, null);
    rules.save(scope, "actor", 1, disabled);
    rules.publish(scope, "actor", 2, disabled);
    var outcome = new Outcome("COMPLETED", "process", null, clock.instant(), true);
    project(outcome);
    project(outcome);
    var pending = approvals.due();
    assertThat(pending).hasSize(1);
    var started = approvals.claim(pending.getFirst());
    assertThat(started.planStep()).isEqualTo("started");
    var receipt =
        new FormExecutionPlanJournal.WritebackReceipt(fixture.snapshot().version(), List.of());
    approvals.written(started, fixture.snapshot().id(), receipt);
    approvals.written(started, fixture.snapshot().id(), receipt);
    var next = approvals.due();
    assertThat(next).hasSize(1);
    var confirmed = approvals.claim(next.getFirst());
    assertThat(confirmed.planStep()).isEqualTo("confirmed");
    var planJournal = new FormExecutionPlanJournal(manager, codec, clock, events);
    transaction.executeWithoutResult(
        status -> {
          assertThat(manager.find(FormApprovalExecution.class, started.id()).getWritebackJson())
              .isNull();
          assertThat(planJournal.priorWrites(confirmed).version()).isNull();
        });
    assertThat(confirmed.signal().receipt().operationId()).isEqualTo(started.id());
    assertThat(confirmed.signal().decidedAt()).isEqualTo(clock.instant());
  }

  @Test
  void executionPublicationRejectsCyclesAndStalePageVersions() {
    var fixture = approval();
    var first = fixture.submission().form();
    var second = fixture.target();
    transaction.executeWithoutResult(
        status -> {
          var form = new ApplicationFormEntity();
          form.setId(second.formId());
          form.setTenantId("tenant");
          form.setApplicationId("app");
          form.setCode("target");
          form.setName("目标表单");
          form.setStatus(ApplicationFormStatus.PUBLISHED);
          form.setCreatedAt(clock.instant());
          form.setUpdatedAt(clock.instant());
          manager.persist(form);
        });
    bindExecutionPage(first);
    bindExecutionPage(second);
    var valid =
        executionReceipt(
            second,
            null,
            "source-record",
            "order-lines",
            "receipt-lines",
            "source-row",
            Map.of("item", "sku"));
    // Unrelated workflow bindings are outside the reachable graph for either proposed edge.
    transaction.executeWithoutResult(
        status -> {
          var unrelated = new org.simplepoint.plugin.app.form.entity.FormExecutionRuleEntity();
          unrelated.setId("e".repeat(64));
          unrelated.setBindingId("f".repeat(64));
          unrelated.setPageId("unrelated");
          unrelated.setFormId("unrelated");
          unrelated.setApplicationId(first.applicationId());
          unrelated.setTenantId(first.tenantId());
          unrelated.setVersion(1);
          unrelated.setDraftRevision(1);
          unrelated.setModifiedAt(clock.instant());
          unrelated.setModifiedBy("actor");
          unrelated.setSpecJson("{\"action\":\"UNRELATED_PROVIDER\"}");
          manager.persist(unrelated);
        });
    var reverse =
        executionReceipt(
            first, null, "name", "receipt-lines", "order-lines", "item", Map.of("sku", "note"));
    rules.save(executionScope(first), "actor", 0, valid);
    rules.publish(executionScope(first), "actor", 1, valid);
    rules.save(executionScope(second), "actor", 0, reverse);
    assertThatThrownBy(() -> rules.publish(executionScope(second), "actor", 1, reverse))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            failure -> assertThat(failure.getMessage()).contains("cycle"));
    when(executionPages.requireActiveBinding("tenant", "app", second.pageId()))
        .thenReturn(
            new org.simplepoint.plugin.app.form.api.model.ApplicationPageBindingTarget(
                second.pageId(), second.pageName(), second.formId(), 2, second.resourceCode()));
    assertThatThrownBy(() -> rules.publish(executionScope(first), "actor", 1, valid))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            failure ->
                assertThat(failure.errorCode())
                    .isEqualTo(
                        org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode
                            .DRAFT_REVISION_CONFLICT));
  }

  @Test
  void downstreamDraftUsesOnlyTheCurrentPublicationOfTheExactBoundWorkflow() {
    var form = approval().submission().form();
    bindExecutionPage(form);
    var scope = executionScope(form);
    var bound =
        new org.simplepoint.plugin.workflow.api.model.WorkflowModels.BoundVersion("definition", 1);
    final var otherVersion =
        new org.simplepoint.plugin.workflow.api.model.WorkflowModels.BoundVersion("definition", 2);
    var original =
        new FormExecutionRule.Spec(
            FormExecutionRule.Action.REQUEST_EXTERNAL_RESULT,
            null,
            null,
            new FormExecutionRule.External("client-a"));
    final var updated =
        new FormExecutionRule.Spec(
            FormExecutionRule.Action.REQUEST_EXTERNAL_RESULT,
            null,
            null,
            new FormExecutionRule.External("client-b"));
    rules.save(scope, "actor", 0, original);
    assertThat(rules.publishedFor(form, List.of(bound))).isEmpty();
    rules.publish(scope, "actor", 1, original);
    rules.save(scope, "actor", 1, updated);
    assertThat(rules.publishedFor(form, List.of(bound))).containsExactly(original);
    rules.publish(scope, "actor", 2, updated);
    assertThat(rules.publishedFor(form, List.of(otherVersion))).isEmpty();
    assertThat(rules.publishedFor(form, List.of(bound, otherVersion))).containsExactly(updated);
  }

  private void bindExecutionPage(PublishedApplicationForm form) {
    when(executionPages.requireActiveBinding(form.tenantId(), form.applicationId(), form.pageId()))
        .thenReturn(
            new org.simplepoint.plugin.app.form.api.model.ApplicationPageBindingTarget(
                form.pageId(),
                form.pageName(),
                form.formId(),
                form.formVersion(),
                form.resourceCode()));
  }

  private FormExecutionRuleStore.Scope executionScope(PublishedApplicationForm form) {
    return new FormExecutionRuleStore.Scope(
        form,
        new org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Binding(
            1, "definition", 1));
  }

  private org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Spec executionReceipt(
      PublishedApplicationForm target,
      org.simplepoint.plugin.app.form.api.model.FormCondition condition,
      String sourceRecord,
      String sourceDetail,
      String targetDetail,
      String sourceRow,
      Map<String, String> detailFields) {
    return new org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Spec(
        org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Action.CREATE_RECEIPT,
        condition,
        new org.simplepoint.plugin.app.form.api.model.FormExecutionRule.Receipt(
            target.pageId(),
            target.formId(),
            target.formVersion(),
            sourceRecord,
            Map.of(),
            sourceDetail,
            targetDetail,
            sourceRow,
            detailFields),
        null);
  }

  @Test
  void twoServicesGetOnlyTheirSelectedEventAndFieldsAndRevocationFencesReplay() {
    var fixture = approval();
    var source = fixture.submission().form();
    var runtime = new ApplicationFormRuntimeIdentity(source.formId(), source.formVersion());
    final var auth = mock(org.simplepoint.security.context.AuthorizationContextService.class);
    var owner = new org.simplepoint.core.AuthorizationContext();
    owner.setUserId("owner");
    owner.setActorRole(org.simplepoint.core.AuthorizationActorRole.TENANT_OWNER);
    owner.setScopeType(org.simplepoint.core.AuthorizationScopeType.TENANT);
    owner.setAttributes(Map.of("X-Tenant-Id", "tenant"));
    owner.setResources(Set.of("app.workbench.view", "app.workbench.forms.publish", "app.page"));
    when(auth.checkedCalculate(eq("tenant"), eq("owner"), any(), any())).thenReturn(owner);
    var forms = mock(PublishedApplicationFormResolver.class);
    when(forms.resolve("app", "page")).thenReturn(source);
    var history = mock(FormSubmissionHistory.class);
    when(history.read(any())).thenReturn(fixture.snapshot());
    var service =
        new FormEventIntegrationService(
            integrationChannels,
            subscriptions,
            forms,
            fixture.contexts(),
            auth,
            journal,
            history,
            codec,
            new ObjectMapper(),
            new FormWorkflowGateway(workflow),
            mock(FormExternalInvocationJournal.class));
    var firstScope =
        new FormEventSubscription.Selection(
            Set.of(Kind.SUBMITTED), Set.of("name"), Map.of(), Mode.INLINE);
    var secondScope =
        new FormEventSubscription.Selection(
            Set.of(Kind.APPROVED), Set.of("note"), Map.of(), Mode.REFERENCE);
    FormEventSubscription.View a;
    FormEventSubscription.View b;
    try (var ignored = new FormSubmissionAuthorization(owner, "app.page")) {
      assertThatThrownBy(
              () ->
                  service.grant(
                      "app",
                      "page",
                      new FormEventSubscription.Grant(
                          clientA.clientId(),
                          0,
                          new ApplicationFormRuntimeIdentity(
                              source.formId(), source.formVersion() + 1),
                          firstScope,
                          null,
                          null)))
          .isInstanceOfSatisfying(
              ApplicationFormException.class,
              failure ->
                  assertThat(failure.errorCode())
                      .isEqualTo(
                          org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode
                              .RUNTIME_VERSION_CONFLICT));
      a =
          service.grant(
              "app",
              "page",
              new FormEventSubscription.Grant(
                  clientA.clientId(), 0, runtime, firstScope, null, null));
      b =
          service.grant(
              "app",
              "page",
              new FormEventSubscription.Grant(
                  clientB.clientId(), 0, runtime, secondScope, null, null));
      assertThatThrownBy(
              () ->
                  service.grant(
                      "app",
                      "page",
                      new FormEventSubscription.Grant(
                          foreignClient.clientId(), 0, runtime, secondScope, null, null)))
          .isInstanceOf(ApplicationFormException.class);
    }
    authenticateApprovalClient("client-a");
    assertThat(service.catalog(null, 50).subscriptions()).containsExactly(a);
    assertThatThrownBy(
            () ->
                service.select(a.id(), new FormEventSubscription.Change(a.revision(), secondScope)))
        .isInstanceOf(ApplicationFormException.class);
    assertThatThrownBy(
            () ->
                service.select(b.id(), new FormEventSubscription.Change(b.revision(), secondScope)))
        .isInstanceOf(ApplicationFormException.class);
    var active = service.select(a.id(), new FormEventSubscription.Change(a.revision(), firstScope));
    authenticateApprovalClient("client-b");
    var activeSecond =
        service.select(b.id(), new FormEventSubscription.Change(b.revision(), secondScope));
    assertThat(service.catalog(null, 50).subscriptions()).containsExactly(activeSecond);

    when(records.captureCreate(any(), any(), org.mockito.ArgumentMatchers.isNull()))
        .thenReturn(fixture.snapshot());
    journal.accept(
        id,
        "fingerprint",
        new AcceptedFormSubmission(
            source,
            accepted.command(),
            accepted.dataAuthority(),
            accepted.workflowAuthority(),
            accepted.workflow(),
            null,
            null,
            null,
            null,
            null));
    new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow)).advance(id);
    project(new Outcome("COMPLETED", "process", null, clock.instant(), true));
    project(new Outcome("COMPLETED", "process", null, clock.instant(), true));
    var messages =
        org.mockito.ArgumentCaptor.forClass(org.simplepoint.events.api.EventMessage.class);
    verify(events, times(3)).publish(messages.capture());
    var targeted =
        messages.getAllValues().stream().filter(FormIntegrationEvents.DELIVERY::accepts).toList();
    assertThat(targeted).hasSize(2);
    var submitted = targeted.get(0);
    var approved = targeted.get(1);
    assertThat(submitted.audience()).isEqualTo(clientA.audience());
    assertThat(submitted.payload().path("event").textValue()).isEqualTo("SUBMITTED");
    assertThat(approved.audience()).isEqualTo(clientB.audience());
    assertThat(approved.payload().path("event").textValue()).isEqualTo("APPROVED");
    assertThat(targeted).allSatisfy(event -> assertThat(event.payload().has("data")).isFalse());

    // The transport rejects the oversized inline envelope before pinning its wire mode.
    assertThat(service.prepare(submitted, ignored -> false)).isEqualTo(submitted);
    assertThat(service.prepare(submitted, ignored -> true)).isEqualTo(submitted);
    assertThat(service.prepare(approved, ignored -> true)).isEqualTo(approved);
    assertThat(service.snapshot(approved.operationId()))
        .containsEntry("fields", Map.of("note", "internal note"));
    assertThatThrownBy(() -> service.snapshot(submitted.operationId()))
        .isInstanceOf(ApplicationFormException.class);
    authenticateApprovalClient("client-a");
    assertThat(service.snapshot(submitted.operationId()))
        .containsEntry("fields", Map.of("name", "supplier"));
    try (var ignored = new FormSubmissionAuthorization(owner, "app.page")) {
      service.grant(
          "app",
          "page",
          new FormEventSubscription.Grant(
              "client-a", active.revision(), runtime, null, null, null));
    }
    assertThat(service.prepare(submitted, ignored -> true)).isNull();
    assertThatThrownBy(() -> service.snapshot(submitted.operationId()))
        .isInstanceOf(ApplicationFormException.class);
    transaction.executeWithoutResult(status -> subscriptions.revokePage("tenant", "page"));
    assertThat(service.prepare(approved, ignored -> true)).isNull();
    authenticateApprovalClient("client-b");
    assertThat(service.catalog(null, 50).subscriptions()).isEmpty();
  }

  @Test
  void externalRequestUsesGrantedMappingsAndRetainsOneReceiptAcrossRedelivery() {
    var fixture = approval();
    var form = fixture.submission().form();
    var grant =
        subscriptions.grant(
            form,
            clientA,
            0,
            new FormEventSubscriptionStore.Authority(
                "owner",
                null,
                null,
                null,
                new FormEventSubscription.Inbound(
                    new FormEventSubscription.Invocation(
                        FormEventSubscription.Action.CREATE_DRAFT,
                        Map.of("company", "name"),
                        Map.of(
                            "items",
                            new FormEventSubscription.DetailInput(
                                "order-lines", Map.of("product", "item"))),
                        null,
                        null),
                    false)));
    var request =
        externalMessage(
            clientA,
            "request-1",
            grant.id(),
            grant.revision(),
            """
            {"kind":"INVOKE","input":{"company":"Example","items":[{"product":"Part"}]}}
            """);
    var ingressBinding =
        FormExternalActionEvents.subscription(clientA.externalProducer(), clientA.tenantId());
    ingressBinding.validate(request);
    assertThatThrownBy(
            () ->
                ingressBinding.validate(
                    externalMessage(
                        clientB,
                        "request-1",
                        grant.id(),
                        grant.revision(),
                        request.payload().toString())))
        .isInstanceOf(IllegalArgumentException.class);
    acceptExternal(clientA, request);
    acceptExternal(
        clientA,
        externalMessage(
            clientA,
            "request-1",
            grant.id(),
            grant.revision(),
            """
            {"input":{"items":[{"product":"Part"}],"company":"Example"},"kind":"INVOKE"}
            """));
    assertThat(invocations.due()).hasSize(1);
    var work = invocations.claim(invocations.due().getFirst());
    assertThat(work.command().values())
        .isEqualTo(
            Map.of(
                "name",
                "Example",
                "order-lines",
                List.of(Map.of("values", Map.of("item", "Part")))));
    assertThat(invocations.markStarted(work, clientA)).isTrue();
    clock.advance(240);
    var recovered = invocations.claim(work.id());
    assertThat(recovered.token()).isNotEqualTo(work.token());
    invocations.complete(work, clientA, "CREATED", "stale-lease");
    invocations.complete(recovered, clientA, "CREATED", "record");
    acceptExternal(clientA, request);
    assertThat(invocations.due()).isEmpty();
    assertThatThrownBy(
            () ->
                acceptExternal(
                    clientA,
                    request.withPayload(
                        codec.read(
                            """
                            {"kind":"INVOKE","input":{"company":"Changed"}}
                            """,
                            com.fasterxml.jackson.databind.JsonNode.class))))
        .isInstanceOf(IllegalArgumentException.class);

    acceptExternal(
        clientB,
        externalMessage(
            clientB, "request-1", grant.id(), grant.revision(), request.payload().toString()));
    var progress =
        invocations.progress(
            clientA.tenantId(), form.pageId(), List.of(clientA.clientId(), clientB.clientId()));
    assertThat(progress).containsOnlyKeys(clientA.clientId(), clientB.clientId());
    assertThat(progress.get(clientA.clientId()).accepted()).isEqualTo(1);
    assertThat(progress.get(clientA.clientId()).pending()).isZero();
    assertThat(invocations.progress(clientA.tenantId(), "other-page", List.of(clientA.clientId())))
        .isEmpty();
    assertThat(progress.get(clientB.clientId()).rejected()).isEqualTo(1);
    assertThat(invocations.progress("other-tenant", form.pageId(), List.of(clientB.clientId())))
        .isEmpty();
    var messages = org.mockito.ArgumentCaptor.forClass(EventMessage.class);
    verify(events, times(2)).publish(messages.capture());
    var published = messages.getAllValues();
    assertThat(published.getFirst().audience()).isEqualTo(clientA.audience());
    assertReceiptRecipient(clientA, published.getFirst());
    assertThat(published.getFirst().payload().path("reference").asText()).isEqualTo("record");
    assertThat(published.getLast().audience()).isEqualTo(clientB.audience());
    assertThat(published.getLast().payload().path("code").asText())
        .isEqualTo("RESOURCE_ACCESS_DENIED");
    assertThat(published.getLast().payload().has("reference")).isFalse();

    var replacement =
        new Channel(clientA.tenantId(), clientA.clientId(), clientA.audience(), "ext-replacement");
    acceptExternal(
        replacement,
        externalMessage(
            replacement,
            request.operationId(),
            request.correlationId(),
            request.generation(),
            request.payload().toString()));
    var newWork = invocations.claim(invocations.due().getFirst());
    invocations.complete(newWork, replacement, "CREATED", "new-record");
    var allReceipts = org.mockito.ArgumentCaptor.forClass(EventMessage.class);
    verify(events, times(3)).publish(allReceipts.capture());
    var newReceipt = allReceipts.getValue();
    var oldReceipt = published.getFirst();
    assertThat(newReceipt.eventId()).isNotEqualTo(oldReceipt.eventId());
    assertThat(prepareReceipt(replacement, oldReceipt)).isNull();
    assertThat(prepareReceipt(clientA, newReceipt)).isNull();
    assertThat(prepareReceipt(replacement, newReceipt)).isSameAs(newReceipt);
  }

  @Test
  void externalResultSettlesOnlyTheOriginalOperationAndGrant() {
    var fixture = approval();
    var form = fixture.submission().form();
    var allowed =
        new FormEventSubscription.Selection(
            Set.of(Kind.APPROVED), Set.of("name"), Map.of(), Mode.REFERENCE);
    var authority =
        new FormEventSubscriptionStore.Authority(
            "owner", null, allowed, null, new FormEventSubscription.Inbound(null, true));
    var grant = subscriptions.grant(form, clientA, 0, authority);
    transaction.executeWithoutResult(status -> approvals.enqueueExternal("tenant", id, 1));
    var work = approvals.claim(approvals.due().getFirst());
    String digest = "e".repeat(64);
    approvals.dispatchExternal(
        work,
        new FormApprovalExecutionJournal.ExternalExpectation(
            form.pageId(),
            grant.id(),
            grant.revision(),
            clientA.clientId(),
            clientA.externalProducer(),
            digest),
        FormExternalActionEvents.requested(
            "tenant",
            form.pageId(),
            grant.revision(),
            work.id(),
            id,
            clientA.audience(),
            digest,
            clock.instant()));
    assertThat(approvals.externalRequest("tenant", work.id())).isNotNull();
    var report =
        externalMessage(
            clientA,
            work.id(),
            id,
            grant.revision(),
            """
            {"kind":"REPORT","inputFingerprint":"%s","status":"SUCCEEDED"}
            """
                .formatted(digest));
    reportExternal(
        clientB,
        externalMessage(clientB, work.id(), id, grant.revision(), report.payload().toString()));
    reportExternal(
        clientA,
        externalMessage(clientA, work.id(), id, grant.revision() + 1, report.payload().toString()));
    reportExternal(
        clientA,
        externalMessage(
            clientA,
            work.id(),
            id,
            grant.revision(),
            report.payload().toString().replace(digest, "b".repeat(64))));
    assertThat(approvals.externalRequest("tenant", work.id())).isNotNull();
    clock.advance(172800);
    approvals.expireOutstandingResults();
    assertThat(approvals.externalRequest("tenant", work.id())).isNull();
    assertThat(approvals.due()).isEmpty();
    transaction.executeWithoutResult(status -> approvals.retry("tenant", id));
    assertThat(approvals.due()).isEmpty();
    reportExternal(clientA, report);
    reportExternal(
        clientA,
        externalMessage(clientA, work.id(), id, grant.revision(), report.payload().toString()));

    transaction.executeWithoutResult(
        status -> {
          var completed = manager.find(FormApprovalExecution.class, work.id());
          assertThat(completed.getState()).isEqualTo("SUCCEEDED");
        });
    var messages = org.mockito.ArgumentCaptor.forClass(EventMessage.class);
    verify(events, times(2)).publish(messages.capture());
    assertThat(messages.getAllValues())
        .allSatisfy(message -> assertThat(message.audience()).isEqualTo(clientA.audience()));
    assertThat(messages.getValue().payload().path("kind").asText()).isEqualTo("RESULT_RECEIPT");
    assertReceiptRecipient(clientA, messages.getValue());
    transaction.executeWithoutResult(
        status -> manager.find(FormApprovalExecution.class, work.id()).setCommandJson(null));
    assertThat(prepareReceipt(clientA, messages.getValue())).isNull();
  }

  private void assertReceiptRecipient(Channel original, EventMessage receipt) {
    assertThat(prepareReceipt(original, receipt)).isSameAs(receipt);
    assertThat(
            prepareReceipt(
                new Channel(
                    original.tenantId(),
                    "new-client",
                    original.audience(),
                    original.externalProducer()),
                receipt))
        .isNull();
    assertThat(
            prepareReceipt(
                new Channel(
                    original.tenantId(),
                    original.clientId(),
                    original.audience(),
                    "ext-replacement"),
                receipt))
        .isNull();
    var payload = (com.fasterxml.jackson.databind.node.ObjectNode) receipt.payload();
    assertThat(prepareReceipt(original, receipt.withPayload(payload.put("kind", "UNKNOWN"))))
        .isNull();
  }

  private EventMessage prepareReceipt(Channel channel, EventMessage receipt) {
    return new FormExternalResultService(
            new FormIntegrationChannels(List.of(channel)),
            subscriptions,
            null,
            approvals,
            null,
            null,
            null,
            null,
            codec,
            clock,
            null,
            invocations)
        .prepare(receipt, message -> true);
  }

  private EventMessage externalMessage(
      Channel channel, String operation, String correlation, long revision, String payload) {
    return new EventMessage(
        UUID.randomUUID(),
        FormExternalActionEvents.INGRESS.eventType(),
        1,
        channel.externalProducer(),
        channel.tenantId(),
        "page",
        revision,
        operation,
        correlation,
        clock.instant(),
        codec.read(payload, com.fasterxml.jackson.databind.JsonNode.class));
  }

  private void acceptExternal(Channel channel, EventMessage request) {
    transaction.executeWithoutResult(
        status ->
            invocations.accept(channel, request, FormExternalActionEvents.readInvoke(request)));
  }

  private void reportExternal(Channel channel, EventMessage request) {
    transaction.executeWithoutResult(
        status ->
            approvals.externalResult(
                request, FormExternalActionEvents.readReport(request), subscriptions, channel));
  }

  private ApprovalFixture approval() {
    var source =
        approvedForm(
            "tenant",
            "page",
            "form",
            List.of(approvalField("name"), approvalField("note")),
            List.of(
                new FormDetailDefinition(
                    "order-lines", "lines", "采购明细", List.of(approvalField("item")), List.of())));
    bindExecutionPage(source);
    final var target =
        approvedForm(
            "tenant",
            "receipt-page",
            "receipt",
            List.of(approvalField("supplier"), approvalField("source-record")),
            List.of(
                new FormDetailDefinition(
                    "receipt-lines",
                    "lines",
                    "待收货明细",
                    List.of(approvalField("sku"), approvalField("source-row")),
                    List.of())));
    var plan =
        new FormExecutionRules.ReceiptPlan(
            1,
            "tenant",
            "app",
            "page",
            "form",
            1,
            "definition",
            1,
            "receipt-page",
            "receipt",
            1,
            "source-record",
            Map.of("name", "supplier"),
            new FormExecutionRules.ReceiptDetail(
                "order-lines", "receipt-lines", "source-row", Map.of("item", "sku")));
    final var submission =
        new AcceptedFormSubmission(
            source,
            accepted.command(),
            accepted.dataAuthority(),
            accepted.workflowAuthority(),
            accepted.workflow(),
            null,
            null,
            null,
            null,
            plan);
    final var snapshot =
        new ApplicationFormRecordView(
            "purchase-1",
            4,
            FormRecordState.SUBMITTED,
            Map.of(
                "name",
                "supplier",
                "note",
                "internal note",
                "order-lines",
                List.of(Map.of("id", "line-1", "version", 0, "values", Map.of("item", "item-1")))));
    final var authorization =
        mock(org.simplepoint.security.context.AuthorizationContextService.class);
    var policy = new org.simplepoint.core.AuthorizationContext();
    policy.setUserId("actor");
    policy.setScopeType(org.simplepoint.core.AuthorizationScopeType.TENANT);
    policy.setAttributes(Map.of("X-Tenant-Id", "tenant"));
    policy.setResources(Set.of("app.page", "app.receipt-page.records.create"));
    when(authorization.checkedCalculate(eq("tenant"), eq("actor"), any(), any()))
        .thenReturn(policy);
    var forms = mock(PublishedApplicationFormResolver.class);
    when(forms.resolveVersion("app", "receipt-page", "receipt", 1)).thenReturn(target);
    var contexts = mock(DnaInvocationContextFactory.class);
    when(contexts.forForm(source)).thenReturn(accepted.dataAuthority());
    var history = mock(FormSubmissionHistory.class);
    when(history.read(any())).thenReturn(snapshot);
    return new ApprovalFixture(
        submission,
        snapshot,
        target,
        policy,
        contexts,
        new FormApprovalWorker(
            approvals,
            journal,
            authorization,
            forms,
            contexts,
            history,
            records,
            codec,
            mock(FormExternalResultService.class),
            mock(FormWritebackExecutor.class)));
  }

  private static PublishedApplicationForm approvedForm(
      String tenant,
      String page,
      String form,
      List<FormFieldDefinition> fields,
      List<FormDetailDefinition> details) {
    var document =
        new ApplicationFormDocument("1", fields, List.of(), List.of(), List.of(), details);
    var bindings =
        details.stream()
            .map(
                detail ->
                    new FormDetailBinding(
                        detail.detailId(), detail.detailId() + "-model", 1, "f".repeat(64)))
            .toList();
    return new PublishedApplicationForm(
        tenant,
        "app",
        page,
        page,
        form,
        form,
        1,
        "app." + page,
        "model",
        1,
        "f".repeat(64),
        document,
        1,
        1,
        bindings);
  }

  private static FormFieldDefinition approvalField(String id) {
    return new FormFieldDefinition(
        id,
        id,
        id,
        id,
        FormFieldType.STRING,
        FormStorageMode.STORED,
        true,
        true,
        120,
        null,
        null,
        null,
        List.of());
  }

  private static void authenticateApprovalClient(String clientId) {
    var identity =
        new org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal(
            clientId, Map.of("client_id", clientId, "grant_type", "client_credentials"), List.of());
    org.springframework.security.core.context.SecurityContextHolder.getContext()
        .setAuthentication(
            new org.springframework.security.authentication.TestingAuthenticationToken(
                identity, null, "SCOPE_service-router.invoke"));
  }

  private record ApprovalFixture(
      AcceptedFormSubmission submission,
      ApplicationFormRecordView snapshot,
      PublishedApplicationForm target,
      org.simplepoint.core.AuthorizationContext policy,
      DnaInvocationContextFactory contexts,
      FormApprovalWorker worker) {}

  @Test
  void workflowLoadsOnlyTheCommittedProjectionAndReevaluatesStartPermissions() {
    journal.accept(id, "fingerprint", accepted);
    new FormSubmissionProcessor(journal, records, new FormWorkflowGateway(workflow)).advance(id);
    final var authorization =
        mock(org.simplepoint.security.context.AuthorizationContextService.class);
    final var contexts = mock(DnaInvocationContextFactory.class);
    final var history = mock(FormSubmissionHistory.class);
    var policy = new org.simplepoint.core.AuthorizationContext();
    policy.setUserId("actor");
    policy.setScopeType(org.simplepoint.core.AuthorizationScopeType.TENANT);
    policy.setAttributes(Map.of("X-Tenant-Id", "tenant"));
    policy.setResources(Set.of("app.page", "app.page.process.start", "workflow.instances.start"));
    when(authorization.checkedCalculate(eq("tenant"), eq("actor"), any(), any()))
        .thenReturn(policy);
    when(contexts.forForm(accepted.form())).thenReturn(accepted.dataAuthority());
    when(history.read(any())).thenReturn(journal.snapshot(id, "tenant").record());
    var properties =
        new org.simplepoint.plugin.app.form.configuration.ApplicationFormWorkflowRemoteProperties();
    properties.setAllowedCallers(Set.of("workflow"));
    var provider =
        new ApplicationFormWorkflowPortImpl(
            manager,
            new FormDocumentCodec(new ObjectMapper()),
            codec,
            properties,
            journal,
            authorization,
            contexts,
            history);

    assertThatThrownBy(() -> provider.startInput("tenant", id, 1))
        .isInstanceOf(ApplicationFormException.class);
    var identity =
        new org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal(
            "workflow",
            Map.of("client_id", "workflow", "grant_type", "client_credentials"),
            List.of());
    org.springframework.security.core.context.SecurityContextHolder.getContext()
        .setAuthentication(
            new org.springframework.security.authentication.TestingAuthenticationToken(
                identity, null, "SCOPE_service-router.invoke"));
    assertThatThrownBy(() -> provider.startInput("tenant", id, 2))
        .isInstanceOf(ApplicationFormException.class);
    var input = provider.startInput("tenant", id, 1);
    assertThat(input.actorId()).isEqualTo("actor");
    assertThat(input.variables()).containsExactlyEntriesOf(Map.of("name", "提交快照"));
    assertThat(AuthorizationContextHolder.getContext()).isNull();
    var revoked = new org.simplepoint.core.AuthorizationContext();
    revoked.setUserId("actor");
    revoked.setScopeType(org.simplepoint.core.AuthorizationScopeType.TENANT);
    revoked.setAttributes(Map.of("X-Tenant-Id", "tenant"));
    revoked.setResources(Set.of("app.page", "workflow.instances.start"));
    when(authorization.checkedCalculate(eq("tenant"), eq("actor"), any(), any()))
        .thenReturn(revoked);
    assertThatThrownBy(() -> provider.startInput("tenant", id, 1))
        .isInstanceOfSatisfying(
            ApplicationFormException.class,
            error ->
                assertThat(error.errorCode())
                    .isEqualTo(
                        org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode
                            .RESOURCE_ACCESS_DENIED));
    verify(history).read(any());
  }

  @Test
  void engineCallbacksMustReferenceTheCommittedOriginalIntentAndCannotOverrideMappedFacts() {
    journal.accept(id, "fingerprint", accepted);
    var properties =
        new org.simplepoint.plugin.app.form.configuration.ApplicationFormWorkflowRemoteProperties();
    properties.setAllowedCallers(Set.of("workflow"));
    var provider =
        new ApplicationFormWorkflowPortImpl(
            manager,
            new FormDocumentCodec(new ObjectMapper()),
            codec,
            properties,
            journal,
            null,
            null,
            null);
    var principal =
        new org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal(
            "workflow",
            Map.of("client_id", "workflow", "grant_type", "client_credentials"),
            List.of());
    org.springframework.security.core.context.SecurityContextHolder.getContext()
        .setAuthentication(
            new org.springframework.security.authentication.TestingAuthenticationToken(
                principal, null, "SCOPE_service-router.invoke"));
    var check =
        new FormWorkflowSubmissionCheck(
            "tenant",
            "actor",
            "definition",
            1,
            null,
            "app-form:" + id,
            "form",
            1,
            "start",
            null,
            Map.of("name", "提交快照"),
            false,
            Set.of("app.page"));
    assertThatThrownBy(() -> provider.validateSubmission(check))
        .isInstanceOf(org.simplepoint.plugin.app.form.api.error.ApplicationFormException.class);
    var lease = journal.claim(id);
    journal.captured(
        id,
        lease.token(),
        new ApplicationFormRecordView(
            "record", 0, FormRecordState.SUBMITTED, Map.of("name", "提交快照")));
    provider.validateSubmission(check);
    assertThatThrownBy(
            () ->
                provider.validateSubmission(
                    new FormWorkflowSubmissionCheck(
                        "tenant",
                        "actor",
                        "definition",
                        1,
                        null,
                        "app-form:" + id,
                        "form",
                        1,
                        "start",
                        null,
                        Map.of("name", "伪造值"),
                        false,
                        Set.of("app.page"))))
        .isInstanceOf(org.simplepoint.plugin.app.form.api.error.ApplicationFormException.class);
    assertThatThrownBy(
            () ->
                provider.validateSubmission(
                    new FormWorkflowSubmissionCheck(
                        "tenant",
                        "another",
                        "definition",
                        1,
                        null,
                        "app-form:" + id,
                        "form",
                        1,
                        "start",
                        null,
                        Map.of("name", "提交快照"),
                        false,
                        Set.of("app.page"))))
        .isInstanceOf(org.simplepoint.plugin.app.form.api.error.ApplicationFormException.class);
    assertThatThrownBy(
            () ->
                provider.validateSubmission(
                    new FormWorkflowSubmissionCheck(
                        "other-tenant",
                        "actor",
                        "definition",
                        1,
                        null,
                        "app-form:" + id,
                        "form",
                        1,
                        "start",
                        null,
                        Map.of("name", "提交快照"),
                        false,
                        Set.of("app.page"))))
        .isInstanceOf(org.simplepoint.plugin.app.form.api.error.ApplicationFormException.class);
    provider.validateSubmission(
        new FormWorkflowSubmissionCheck(
            "tenant",
            "approver",
            "definition",
            1,
            "process",
            "app-form:" + id,
            "form",
            1,
            "task",
            "review",
            Map.of(),
            false,
            Set.of("app.page")));
    org.springframework.security.core.context.SecurityContextHolder.getContext()
        .setAuthentication(
            new org.springframework.security.authentication.TestingAuthenticationToken(
                "workflow", null, "SCOPE_service-router.invoke"));
    assertThatThrownBy(() -> provider.validateSubmission(check))
        .isInstanceOf(org.simplepoint.plugin.app.form.api.error.ApplicationFormException.class);
  }

  @Test
  void taskSnapshotStillRequiresCurrentPagePermissionAndReappliesFieldVisibility() {
    journal.accept(id, "fingerprint", accepted);
    var lease = journal.claim(id);
    journal.captured(
        id,
        lease.token(),
        new ApplicationFormRecordView(
            "record", 0, FormRecordState.SUBMITTED, Map.of("name", "敏感名称")));
    var actors = new FormRequestContext();
    var resolver =
        new PublishedApplicationFormResolver(
            manager,
            actors,
            mock(org.simplepoint.plugin.app.form.api.service.ApplicationPageAccessPort.class),
            new FormDocumentCodec(new ObjectMapper()));
    var recordReader =
        mock(org.simplepoint.plugin.app.form.api.service.ApplicationFormRecordService.class);
    var historyReader = mock(FormSubmissionHistory.class);
    when(historyReader.read(any()))
        .thenAnswer(call -> ((FormSubmissionJournal.Snapshot) call.getArgument(0)).record());
    final var snapshots =
        new FormSubmissionSnapshotService(
            new FormWorkflowGateway(workflow),
            journal,
            resolver,
            new FormRuntimeDocumentCompiler(),
            new DnaInvocationContextFactory(
                actors, org.mockito.Mockito.mock(FormRelationTargetResolver.class)),
            actors,
            new FormRecordIdentityLabels(
                mock(org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory.class)),
            historyReader,
            recordReader);
    when(workflow.taskForm(any(), eq("task")))
        .thenReturn(
            new RuntimeForm(
                1,
                accepted.workflow().formContract(),
                accepted.workflow().binding(),
                Map.of(),
                "process",
                "app-form:" + id,
                "definition",
                Set.of("name")));
    when(workflow.instance(any(), eq("process"))).thenReturn(process("COMPLETED"));
    var denied = new org.simplepoint.core.AuthorizationContext();
    denied.setUserId("approver");
    denied.setScopeType(org.simplepoint.core.AuthorizationScopeType.TENANT);
    denied.setAttributes(Map.of("X-Tenant-Id", "tenant"));
    denied.setResources(Set.of());
    org.simplepoint.core.RequestContextHolder.setContext(
        org.simplepoint.core.RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, denied);
    assertThatThrownBy(() -> snapshots.task("task"))
        .isInstanceOf(org.simplepoint.plugin.app.form.api.error.ApplicationFormException.class);
    assertThatThrownBy(() -> snapshots.instance("process"))
        .isInstanceOf(org.simplepoint.plugin.app.form.api.error.ApplicationFormException.class);
    for (String policy : List.of("HIDDEN", "MASKED", "VISIBLE")) {
      var reader = new org.simplepoint.core.AuthorizationContext();
      reader.setUserId("approver");
      reader.setScopeType(org.simplepoint.core.AuthorizationScopeType.TENANT);
      reader.setAttributes(Map.of("X-Tenant-Id", "tenant"));
      reader.setResources(Set.of("app.page"));
      reader.setResourceFieldPermissions(
          Map.of(
              "app.page",
              Map.of(
                  org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel.key("model")
                      + "#name",
                  policy)));
      org.simplepoint.core.RequestContextHolder.setContext(
          org.simplepoint.core.RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, reader);
      var result = snapshots.task("task");
      var history = snapshots.instance("process");
      assertThat(
              snapshots
                  .forRecord(
                      accepted.form().applicationId(), accepted.form().pageId(), "record", id)
                  .record()
                  .values())
          .isEqualTo(history.record().values());
      assertThatThrownBy(
              () ->
                  snapshots.forRecord(
                      accepted.form().applicationId(),
                      accepted.form().pageId(),
                      "wrong-record",
                      id))
          .isInstanceOf(org.simplepoint.plugin.app.form.api.error.ApplicationFormException.class);
      assertThatThrownBy(
              () -> snapshots.forRecord("wrong-app", accepted.form().pageId(), "record", id))
          .isInstanceOf(org.simplepoint.plugin.app.form.api.error.ApplicationFormException.class);
      assertThat(history.record().values()).isEqualTo(result.record().values());
      assertThat(history.form().document()).isEqualTo(result.form().document());
      assertThat(history.form().formVersion()).isEqualTo(1);
      if ("HIDDEN".equals(policy)) {
        assertThat(result.record().values()).doesNotContainKey("name");
        assertThat(result.form().document().fields()).isEmpty();
      } else {
        assertThat(result.record().values())
            .containsEntry("name", "MASKED".equals(policy) ? "***" : "敏感名称");
      }
    }
    // A new formula can introduce a protected dependency absent from the frozen submission
    // document.
    var capturedDocument = accepted.form().document();
    var computed =
        new FormFieldDefinition(
            "name",
            "name",
            "New label",
            "Name",
            FormFieldType.STRING,
            FormStorageMode.COMPUTED,
            false,
            false,
            120,
            null,
            null,
            null,
            List.of(),
            null,
            null,
            null,
            new FormCalculation("1", "UPPER([private-source])"));
    var secret =
        new FormFieldDefinition(
            "private-source",
            "private_source",
            "Private",
            "Private",
            FormFieldType.STRING,
            FormStorageMode.STORED,
            false,
            false,
            120,
            null,
            null,
            null,
            List.of());
    persistVersion(
        2,
        new ApplicationFormDocument(
            "1", List.of(computed, secret), List.of(), capturedDocument.scenes(), List.of()));
    var reader = new org.simplepoint.core.AuthorizationContext();
    reader.setUserId("approver");
    reader.setScopeType(org.simplepoint.core.AuthorizationScopeType.TENANT);
    reader.setAttributes(Map.of("X-Tenant-Id", "tenant"));
    reader.setResources(Set.of("app.page"));
    reader.setResourceFieldPermissions(
        Map.of(
            "app.page",
            Map.of(
                org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel.key("model")
                    + "#"
                    + org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel.field(
                        "private-source"),
                "MASKED")));
    org.simplepoint.core.RequestContextHolder.setContext(
        org.simplepoint.core.RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, reader);
    assertThat(snapshots.instance("process").record().values()).doesNotContainKey("name");
    assertThat(snapshots.task("task").form().document().fields()).isEmpty();
    var unrestricted = new org.simplepoint.core.AuthorizationContext();
    unrestricted.setUserId("approver");
    unrestricted.setScopeType(org.simplepoint.core.AuthorizationScopeType.TENANT);
    unrestricted.setAttributes(Map.of("X-Tenant-Id", "tenant"));
    unrestricted.setResources(Set.of("app.page"));
    org.simplepoint.core.RequestContextHolder.setContext(
        org.simplepoint.core.RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, unrestricted);
    var restored = snapshots.instance("process");
    assertThat(restored.record().values()).containsEntry("name", "敏感名称");
    assertThat(restored.form().formVersion()).isEqualTo(1);
    assertThat(restored.form().document().fields().getFirst().label()).isEqualTo("名称");
    assertThat(restored.form().document().fields())
        .noneMatch(field -> field.fieldId().equals("private-source"));

    for (var binding :
        List.of(
            new WorkflowFormContract.Binding("simplepoint-app", "form", 2, Map.of()),
            new WorkflowFormContract.Binding("simplepoint-app", "other-form", 1, Map.of()),
            new WorkflowFormContract.Binding("other-provider", "form", 1, Map.of()),
            new WorkflowFormContract.Binding(
                "simplepoint-app", "form", 1, Map.of(), "missing-scene"))) {
      when(workflow.taskForm(any(), eq("task")))
          .thenReturn(
              new RuntimeForm(
                  1,
                  accepted.workflow().formContract(),
                  binding,
                  Map.of(),
                  "process",
                  "app-form:" + id,
                  "definition",
                  Set.of("name")));
      assertThatThrownBy(() -> snapshots.task("task")).isInstanceOf(ApplicationFormException.class);
    }
  }

  @Test
  void operationIdentityAndTenantActorRemainBoundAcrossRetries() {
    var original = journal.accept(id, "fingerprint", accepted);
    assertThat(journal.accept(id, "fingerprint", accepted)).isEqualTo(original);
    assertThatThrownBy(() -> journal.findExact(id, "other", "actor", "fingerprint"))
        .isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> journal.findExact(id, "tenant", "other", "fingerprint"))
        .isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> journal.findExact(id, "tenant", "actor", "changed"))
        .isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> journal.getOwned(id, "other", "actor"))
        .isInstanceOf(RuntimeException.class);
  }

  @Test
  void staleWorkersCannotOverwriteTheNewLeaseOrTheCommittedSnapshot() {
    journal.accept(id, "fingerprint", accepted);
    final var first = journal.claim(id);
    assertThat(journal.claim(id)).isNull();
    clock.advance(91);
    clock.advance(121);
    var next = journal.claim(id);
    journal.captured(
        id,
        first.token(),
        new ApplicationFormRecordView("wrong", 99, FormRecordState.SUBMITTED, Map.of()));
    assertThat(journal.getOwned(id, "tenant", "actor").step()).isEqualTo("PREPARED");
    journal.captured(
        id,
        next.token(),
        new ApplicationFormRecordView(
            "record", 0, FormRecordState.SUBMITTED, Map.of("name", "saved")));
    journal.failed(id, first.token(), "LATE_FAILURE", true);
    assertThat(journal.getOwned(id, "tenant", "actor").step()).isEqualTo("DATA_COMMITTED");
    assertThat(journal.getOwned(id, "tenant", "actor").errorCode()).isNull();
  }

  @Test
  void concurrentWorkersAcquireOnlyOneLease() throws Exception {
    journal.accept(id, "fingerprint", accepted);
    try (var workers = Executors.newFixedThreadPool(2)) {
      var first = workers.submit(() -> journal.claim(id));
      var second = workers.submit(() -> journal.claim(id));
      var results =
          java.util.Arrays.asList(
              first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
      assertThat(results.stream().filter(java.util.Objects::nonNull).count()).isEqualTo(1);
    }
  }

  @Test
  void transientInvoiceSettlementFailureEntersSettlementRetryAndRecoversViaWorkerAndOperatorRetry() {
    var invoiceDocument =
        new ApplicationFormDocument(
            "1",
            List.of(
                new FormFieldDefinition(
                    "name",
                    "name",
                    "名称",
                    "名称",
                    FormFieldType.STRING,
                    FormStorageMode.STORED,
                    true,
                    true,
                    120,
                    null,
                    null,
                    null,
                    List.of()),
                new FormFieldDefinition(
                    "invoice_bundle",
                    "invoice_bundle",
                    "关联发票",
                    "关联发票",
                    FormFieldType.JSON,
                    FormStorageMode.STORED,
                    false,
                    false,
                    null,
                    null,
                    null,
                    null,
                    List.of())),
            List.of(),
            List.of(
                new FormSceneDefinition(
                    "main",
                    "main",
                    "申请",
                    FormSceneType.MAIN,
                    null,
                    new FormComponentDefinition(
                        "root",
                        "layout.form",
                        "1",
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
                                "name-input",
                                "field.text",
                                "1",
                                "name",
                                24,
                                null,
                                null,
                                null,
                                null,
                                false,
                                Map.of(),
                                List.of()),
                            new FormComponentDefinition(
                                "invoice-input",
                                org.simplepoint.plugin.app.form.component.InvoiceComponentContributor
                                    .INVOICE_TYPE,
                                "1",
                                "invoice_bundle",
                                24,
                                "关联发票",
                                null,
                                null,
                                null,
                                false,
                                Map.of(),
                                List.of()))))),
            List.of());
    var invoiceForm =
        new PublishedApplicationForm(
            "tenant",
            "app",
            "page",
            "报销申请",
            "form",
            "报销申请",
            1,
            "app.page",
            "model",
            1,
            "f".repeat(64),
            invoiceDocument,
            1,
            1,
            List.of());
    var invoiceAccepted =
        new AcceptedFormSubmission(
            invoiceForm,
            accepted.command(),
            accepted.dataAuthority(),
            accepted.workflowAuthority(),
            accepted.workflow(),
            null);

    // Scenario 1: Transient settlement error transitions to SETTLEMENT_RETRY/RETRY,
    // is picked up by journal.recoverable(), and settles back to TERMINAL/SUCCEEDED.
    var invoicePort =
        mock(org.simplepoint.plugin.invoice.api.service.InvoiceAllocationPort.class);
    when(invoicePort.prePaymentReverify(eq("tenant"), eq("actor"), any()))
        .thenThrow(new IllegalStateException("transient rpc timeout"))
        .thenReturn(
            new org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport(
                "PASS", List.of()));
    var coordinator =
        new FormInvoiceLifecycleCoordinator(null, invoicePort, new ObjectMapper());
    var processor =
        new FormSubmissionProcessor(
            journal, records, new FormWorkflowGateway(workflow), coordinator);

    journal.accept(id, "invoice-fp-1", invoiceAccepted);
    processor.advance(id);
    var approvedOutcome = new Outcome("COMPLETED", "process", null, clock.instant(), Boolean.TRUE);
    var resultHandler = new FormWorkflowResultHandler(journal, coordinator);
    var resultMessage =
        WorkflowSubmissionEvents.result("tenant", id, 1, approvedOutcome, clock.instant());

    assertThatThrownBy(
            () -> transaction.executeWithoutResult(status -> resultHandler.handle(resultMessage)))
        .isInstanceOf(IllegalStateException.class);

    var retrying = journal.getOwned(id, "tenant", "actor");
    assertThat(retrying.step()).isEqualTo(FormSubmissionJournal.STEP_SETTLEMENT_RETRY);
    assertThat(retrying.status()).isEqualTo("RETRY");
    assertThat(retrying.processStatus()).isEqualTo("COMPLETED");
    assertThat(retrying.errorCode()).isEqualTo("INVOICE_SETTLEMENT_FAILED");
    assertThat(journal.recoverable(20)).doesNotContain(id);

    // Advance past backoff window; worker picks up SETTLEMENT_RETRY and completes settlement
    clock.advance(10);
    assertThat(journal.recoverable(20)).contains(id);
    when(workflow.submissionOutcome("tenant", id, 1)).thenReturn(approvedOutcome);
    processor.advance(id);

    var settled = journal.getOwned(id, "tenant", "actor");
    assertThat(settled.step()).isEqualTo("TERMINAL");
    assertThat(settled.status()).isEqualTo("SUCCEEDED");
    assertThat(settled.processStatus()).isEqualTo("COMPLETED");
    assertThat(settled.errorCode()).isNull();
    assertThat(journal.recoverable(20)).doesNotContain(id);
    verify(invoicePort, times(2)).consumeAllocations(any());

    // Scenario 2: Permanent risk block sets SETTLEMENT_RETRY/ATTENTION (skipped by automatic
    // recovery), then explicit operator retry resumes settlement once risk is resolved.
    String blockedId = "b".repeat(64);
    var blockedPort =
        mock(org.simplepoint.plugin.invoice.api.service.InvoiceAllocationPort.class);
    when(blockedPort.prePaymentReverify(eq("tenant"), eq("actor"), any()))
        .thenReturn(
            new org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport(
                "BLOCKED", List.of()))
        .thenReturn(
            new org.simplepoint.plugin.invoice.api.model.InvoiceModels.InvoiceComplianceReport(
                "PASS", List.of()));
    var blockedCoordinator =
        new FormInvoiceLifecycleCoordinator(null, blockedPort, new ObjectMapper());
    var blockedProcessor =
        new FormSubmissionProcessor(
            journal, records, new FormWorkflowGateway(workflow), blockedCoordinator);
    var blockedHandler = new FormWorkflowResultHandler(journal, blockedCoordinator);

    journal.accept(blockedId, "invoice-fp-2", invoiceAccepted);
    blockedProcessor.advance(blockedId);
    var blockedOutcome =
        new Outcome("COMPLETED", "process-2", null, clock.instant(), Boolean.TRUE);
    var blockedMsg =
        WorkflowSubmissionEvents.result("tenant", blockedId, 1, blockedOutcome, clock.instant());

    assertThatThrownBy(
            () -> transaction.executeWithoutResult(status -> blockedHandler.handle(blockedMsg)))
        .isInstanceOf(org.simplepoint.plugin.invoice.api.InvoiceException.class);

    var attention = journal.getOwned(blockedId, "tenant", "actor");
    assertThat(attention.step()).isEqualTo(FormSubmissionJournal.STEP_SETTLEMENT_RETRY);
    assertThat(attention.status()).isEqualTo("ATTENTION");
    assertThat(attention.errorCode())
        .isEqualTo(org.simplepoint.plugin.invoice.api.InvoiceErrorCode.INVOICE_RISK_BLOCKED.code());
    clock.advance(600);
    assertThat(journal.recoverable(20)).doesNotContain(blockedId);

    // Operator resolves risk and triggers explicit retry
    journal.retry(blockedId, "tenant", "actor");
    assertThat(journal.recoverable(20)).contains(blockedId);
    when(workflow.submissionOutcome("tenant", blockedId, 1)).thenReturn(blockedOutcome);
    blockedProcessor.advance(blockedId);

    var recovered = journal.getOwned(blockedId, "tenant", "actor");
    assertThat(recovered.step()).isEqualTo("TERMINAL");
    assertThat(recovered.status()).isEqualTo("SUCCEEDED");
    assertThat(recovered.errorCode()).isNull();
    verify(blockedPort, times(2)).consumeAllocations(any());

    // Scenario 3: START_REJECTED releases reserved invoices and recovers cleanly via fallback
    // outcome after a transient release failure (null decidedAt + valid uppercase errorCode).
    String startRejectedId = "c".repeat(64);
    var startRejPort =
        mock(org.simplepoint.plugin.invoice.api.service.InvoiceAllocationPort.class);
    when(startRejPort.releaseAllocations(any()))
        .thenThrow(new IllegalStateException("transient release timeout"))
        .thenReturn(0);
    var startRejCoordinator =
        new FormInvoiceLifecycleCoordinator(null, startRejPort, new ObjectMapper());
    var startRejProcessor =
        new FormSubmissionProcessor(
            journal, records, new FormWorkflowGateway(workflow), startRejCoordinator);
    var startRejHandler = new FormWorkflowResultHandler(journal, startRejCoordinator);

    journal.accept(startRejectedId, "invoice-fp-3", invoiceAccepted);
    startRejProcessor.advance(startRejectedId);
    var startRejectedOutcome =
        new Outcome(WorkflowSubmissionEvents.REJECTED_START, null, "PROCESS_START_DENIED");
    var startRejMsg =
        WorkflowSubmissionEvents.result(
            "tenant", startRejectedId, 1, startRejectedOutcome, clock.instant());

    assertThatThrownBy(
            () -> transaction.executeWithoutResult(status -> startRejHandler.handle(startRejMsg)))
        .isInstanceOf(IllegalStateException.class);
    var startRejRetry = journal.getOwned(startRejectedId, "tenant", "actor");
    assertThat(startRejRetry.step()).isEqualTo(FormSubmissionJournal.STEP_SETTLEMENT_RETRY);
    assertThat(startRejRetry.status()).isEqualTo("RETRY");

    // Remote workflow store has no instance -> recovery must use findFallbackTerminalOutcome
    when(workflow.submissionOutcome("tenant", startRejectedId, 1)).thenReturn(null);
    clock.advance(60);
    assertThat(journal.recoverable(20)).contains(startRejectedId);
    startRejProcessor.advance(startRejectedId);

    var startRejSettled = journal.getOwned(startRejectedId, "tenant", "actor");
    assertThat(startRejSettled.step()).isEqualTo("TERMINAL");
    assertThat(startRejSettled.status()).isEqualTo("FAILED");
    verify(startRejPort, times(3)).releaseAllocations(any());

    // Scenario 4: REJECTED terminal fallback outcome clears row.errorCode ("INVOICE_SETTLEMENT_FAILED")
    // before constructing Outcome so automatic SETTLEMENT_RETRY recovery succeeds.
    String rejectedId = "d".repeat(64);
    var rejPort = mock(org.simplepoint.plugin.invoice.api.service.InvoiceAllocationPort.class);
    when(rejPort.releaseAllocations(any()))
        .thenThrow(new IllegalStateException("transient release error"))
        .thenReturn(0);
    var rejCoordinator = new FormInvoiceLifecycleCoordinator(null, rejPort, new ObjectMapper());
    var rejProcessor =
        new FormSubmissionProcessor(
            journal, records, new FormWorkflowGateway(workflow), rejCoordinator);
    var rejHandler = new FormWorkflowResultHandler(journal, rejCoordinator);

    journal.accept(rejectedId, "invoice-fp-4", invoiceAccepted);
    rejProcessor.advance(rejectedId);
    var rejectedOutcome = new Outcome("REJECTED", "process-4", null, clock.instant(), null);
    var rejMsg =
        WorkflowSubmissionEvents.result("tenant", rejectedId, 1, rejectedOutcome, clock.instant());

    assertThatThrownBy(
            () -> transaction.executeWithoutResult(status -> rejHandler.handle(rejMsg)))
        .isInstanceOf(IllegalStateException.class);
    var rejRetry = journal.getOwned(rejectedId, "tenant", "actor");
    assertThat(rejRetry.step()).isEqualTo(FormSubmissionJournal.STEP_SETTLEMENT_RETRY);
    assertThat(rejRetry.errorCode()).isEqualTo("INVOICE_SETTLEMENT_FAILED");

    when(workflow.submissionOutcome("tenant", rejectedId, 1)).thenReturn(null);
    clock.advance(60);
    rejProcessor.advance(rejectedId);

    var rejSettled = journal.getOwned(rejectedId, "tenant", "actor");
    assertThat(rejSettled.step()).isEqualTo("TERMINAL");
    assertThat(rejSettled.status()).isEqualTo("SUCCEEDED");
    verify(rejPort, times(3)).releaseAllocations(any());
  }

  private ProcessInstanceSummary process(String status) {
    return new ProcessInstanceSummary(
        "process",
        "definition",
        "request",
        "申请",
        1,
        "app-form:" + id,
        "采购申请",
        "actor",
        status,
        Instant.EPOCH,
        "RUNNING".equals(status) ? null : clock.instant());
  }

  private static final class MutableClock extends Clock {
    private Instant now = Instant.parse("2026-10-14T00:00:00Z");

    void advance(long seconds) {
      now = now.plusSeconds(seconds);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
