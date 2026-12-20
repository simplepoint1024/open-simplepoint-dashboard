package org.simplepoint.plugin.workflow.service;

import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flowable.engine.ProcessEngine;
import org.flowable.spring.SpringProcessEngineConfiguration;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.rbac.tenant.api.service.TenantDirectory;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.CreateDefinitionCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.PublishDefinitionCommand;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.UpdateDraftCommand;
import org.simplepoint.plugin.workflow.config.WorkflowEngineConfiguration;
import org.simplepoint.plugin.workflow.entity.WorkflowActionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowCandidateReadModel;
import org.simplepoint.plugin.workflow.entity.WorkflowDefinitionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowDefinitionVersionEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowDelegationEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowEngineSignalEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowHistoryRemovalBatchEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowHistoryRemovalEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowInboxReadModel;
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceWatcherEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowMatterReadModel;
import org.simplepoint.plugin.workflow.entity.WorkflowNotificationOutboxEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowPersonalArchiveEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowStartableReadModel;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaDialect;
import org.springframework.transaction.support.TransactionTemplate;

/** Shared real JPA/Flowable transaction fixture for workflow runtime contracts. */
abstract class WorkflowEngineFixture {

  protected SessionFactory factory;
  protected ProcessEngine engine;
  private StaticApplicationContext context;
  protected TransactionTemplate transaction;
  protected WorkflowCenterServiceImpl service;
  protected TenantDirectory tenants;
  protected org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory auditIdentities;
  protected JpaTransactionManager manager;
  protected WorkflowSubmissionJournal submissions;
  protected org.simplepoint.events.api.EventPublisher events;
  protected DriverManagerDataSource source;
  private DriverManagerDataSource postgresAdmin;
  private String postgresSchema;

  @BeforeEach
  void setup() throws SQLException {
    source = testDataSource();
    if (postgresSchema != null) {
      var modules =
          org.simplepoint.platform.composition.ModuleCatalog.discover(getClass().getClassLoader())
              .plan(java.util.List.of("workflow"));
      var binding =
          new org.simplepoint.platform.composition.ModuleStorageBindings.Binding(
              "default", "source", "factory", "entityManager", "transactionManager", "jdbc");
      var plan =
          org.simplepoint.data.migration.ModuleMigrationPlan.discover(
              modules,
              new org.simplepoint.platform.composition.ModuleStorageBindings(
                  java.util.Map.of("workflow", binding)));
      new org.simplepoint.data.migration.ModuleMigrationEngine()
          .migrate(plan, java.util.Map.of("default", source));
    }
    if (postgresSchema == null) {
      new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
              new org.springframework.core.io.ClassPathResource(
                  "META-INF/simplepoint/modules/workflow/db/postgresql/V2__member_label_projection.sql"))
          .execute(source);
    }
    factory =
        new MetadataSources(
                new StandardServiceRegistryBuilder()
                    .applySetting("hibernate.connection.datasource", source)
                    .applySetting(
                        "hibernate.hbm2ddl.auto",
                        postgresSchema == null ? "create-drop" : "validate")
                    .applySetting("hibernate.hbm2ddl.halt_on_error", "true")
                    .build())
            .addAnnotatedClass(WorkflowDefinitionEntity.class)
            .addAnnotatedClass(WorkflowDefinitionVersionEntity.class)
            .addAnnotatedClass(WorkflowInstanceEntity.class)
            .addAnnotatedClass(WorkflowInstanceWatcherEntity.class)
            .addAnnotatedClass(WorkflowNotificationOutboxEntity.class)
            .addAnnotatedClass(WorkflowActionEntity.class)
            .addAnnotatedClass(
                org.simplepoint.plugin.workflow.entity.WorkflowOperationReceiptEntity.class)
            .addAnnotatedClass(
                org.simplepoint.plugin.workflow.entity.WorkflowBusinessLinkEntity.class)
            .addAnnotatedClass(
                org.simplepoint.plugin.workflow.entity.WorkflowFormBindingEntity.class)
            .addAnnotatedClass(WorkflowEngineSignalEntity.class)
            .addAnnotatedClass(
                org.simplepoint.plugin.workflow.entity.WorkflowSubmissionRequest.class)
            .addAnnotatedClass(WorkflowInboxReadModel.class)
            .addAnnotatedClass(WorkflowHistoryRemovalBatchEntity.class)
            .addAnnotatedClass(WorkflowHistoryRemovalEntity.class)
            .addAnnotatedClass(WorkflowCandidateReadModel.class)
            .addAnnotatedClass(WorkflowMatterReadModel.class)
            .addAnnotatedClass(WorkflowPersonalArchiveEntity.class)
            .addAnnotatedClass(WorkflowStartableReadModel.class)
            .addAnnotatedClass(WorkflowDelegationEntity.class)
            .buildMetadata()
            .buildSessionFactory();
    manager = new JpaTransactionManager(factory);
    // A native SessionFactory lacks Spring's EntityManagerFactoryInfo; supply the same dialect
    // Spring Boot uses so Flowable JDBC can join the Hibernate-owned connection.
    manager.setJpaDialect(new HibernateJpaDialect());
    manager.setDataSource(source);
    transaction = new TransactionTemplate(manager);
    context = new StaticApplicationContext();
    var configuration = new SpringProcessEngineConfiguration();
    configuration.setDataSource(source);
    configuration.setTransactionManager(manager);
    configuration.setApplicationContext(context);
    configuration.setDatabaseSchemaUpdate(postgresSchema == null ? "true" : "false");
    if (postgresSchema != null) {
      configuration.setDatabaseSchema(postgresSchema);
    }
    configuration.setAsyncExecutorActivate(false);
    new WorkflowEngineConfiguration().workflowExpressionIsolation().configure(configuration);
    var workflowProvider =
        new org.springframework.beans.factory.ObjectProvider<WorkflowCenterServiceImpl>() {
          @Override
          public WorkflowCenterServiceImpl getObject() {
            return service;
          }
        };
    new WorkflowEngineConfiguration()
        .workflowEngineSignals(new WorkflowEngineSignalListener(source, workflowProvider))
        .configure(configuration);
    engine = configuration.buildProcessEngine();
    final var entityManager = SharedEntityManagerCreator.createSharedEntityManager(factory);
    events = mock(org.simplepoint.events.api.EventPublisher.class);
    submissions = new WorkflowSubmissionJournal(entityManager, events);
    tenants = mock(TenantDirectory.class);
    auditIdentities =
        mock(org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory.class);
    when(tenants.resolveActiveMemberIds(eq("tenant"), anyCollection()))
        .thenAnswer(
            invocation -> {
              Collection<String> requested = invocation.getArgument(1);
              return requested.stream().filter("actor"::equals).toList();
            });
    when(tenants.resolveActiveRoleAuthorities(eq("tenant"), anyCollection()))
        .thenAnswer(
            invocation -> {
              Collection<String> requested = invocation.getArgument(1);
              return requested.stream()
                  .filter(role -> List.of("tenant.approver", "部门/审核").contains(role))
                  .toList();
            });
    service =
        new WorkflowCenterServiceImpl(
            entityManager,
            engine.getRepositoryService(),
            engine.getRuntimeService(),
            engine.getTaskService(),
            engine.getHistoryService(),
            new BpmnDefinitionValidator(),
            new ObjectMapper(),
            tenants,
            auditIdentities,
            formProviders(),
            submissions);
    var authorization = new AuthorizationContext();
    authorization.setScopeType(AuthorizationScopeType.TENANT);
    authorization.setUserId("actor");
    authorization.setIsAdministrator(true);
    authorization.setResources(
        List.of(
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.DEFINITIONS_VIEW,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.DEFINITIONS_CREATE,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.DEFINITIONS_EDIT,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.DEFINITIONS_PUBLISH,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.DEFINITIONS_DELETE,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.DEFINITIONS_OFFLINE,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes
                .DEFINITIONS_COPY_VERSION,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.TASKS_HANDLE,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.TASKS_CLAIM,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.TASKS_COMPLETE,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes
                .INSTANCES_PARTICIPATE,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.INSTANCES_VIEW,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.INSTANCES_START,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.INSTANCES_CANCEL,
            org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.INSTANCES_DELETE));
    authorization.setAttributes(Map.of("X-Tenant-Id", "tenant"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, authorization);
  }

  @AfterEach
  void cleanup() throws SQLException {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    try {
      if (engine != null) {
        engine.close();
      }
    } finally {
      try {
        if (factory != null) {
          factory.close();
        }
        if (context != null) {
          context.close();
        }
      } finally {
        // Inline mock answers can retain the fixture and its closed engine/ORM graphs.
        // Release only this fixture's mocks; other tests may own separate mock lifecycles.
        if (auditIdentities != null) {
          org.mockito.Mockito.framework().clearInlineMock(auditIdentities);
        }
        if (tenants != null) {
          org.mockito.Mockito.framework().clearInlineMock(tenants);
        }
        if (postgresAdmin != null && postgresSchema != null) {
          if (!postgresSchema.matches("workflow_test_[0-9a-f]{32}")) {
            throw new IllegalStateException("Invalid disposable test schema");
          }
          try (var connection = postgresAdmin.getConnection();
              var statement = connection.createStatement()) {
            statement.execute("drop schema if exists " + postgresSchema + " cascade");
          }
        }
      }
    }
  }

  protected List<org.simplepoint.plugin.workflow.api.service.WorkflowFormProvider> formProviders() {
    return List.of();
  }

  /**
   * Opt-in real dialect gate, hard-pinned to a disposable localhost database; never accepts a
   * production URL.
   */
  private DriverManagerDataSource testDataSource() throws SQLException {
    if (!"1".equals(System.getenv("WORKFLOW_TEST_POSTGRES"))) {
      return new DriverManagerDataSource(
          "jdbc:h2:mem:assignment-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
    }
    String url =
        System.getenv()
            .getOrDefault(
                "WORKFLOW_TEST_POSTGRES_URL", "jdbc:postgresql://127.0.0.1:45439/workflow_test");
    if (!url.matches(
        "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]{1,5}/(?:workflow_test|dna_runtime)")) {
      throw new IllegalArgumentException(
          "Workflow tests require an isolated localhost test database");
    }
    String user = System.getenv().getOrDefault("WORKFLOW_TEST_POSTGRES_USER", "workflow_test");
    String password =
        System.getenv().getOrDefault("WORKFLOW_TEST_POSTGRES_PASSWORD", "workflow_test");
    postgresAdmin = new DriverManagerDataSource(url, user, password);
    postgresSchema = "workflow_test_" + UUID.randomUUID().toString().replace("-", "");
    try (var connection = postgresAdmin.getConnection();
        var statement = connection.createStatement()) {
      statement.execute("create schema " + postgresSchema);
    }
    return new DriverManagerDataSource(url + "?currentSchema=" + postgresSchema, user, password);
  }

  protected String publishRole(final String candidates) {
    return transaction.execute(
        status -> {
          var initial =
              service.createDefinition(
                  new CreateDefinitionCommand("roleApproval", "Approval", null, null));
          String xml =
              initial
                  .bpmnXml()
                  .replace(
                      "flowable:assignee=\"${initiator}\"",
                      "flowable:candidateGroups=\"" + candidates + "\"");
          service.updateDraft(
              initial.definition().id(),
              new UpdateDraftCommand(1, "Approval", null, null, xml, null));
          service.publish(initial.definition().id(), new PublishDefinitionCommand(2, null));
          return initial.definition().id();
        });
  }

  protected String publish(final String assignee, final String candidates) {
    return transaction.execute(
        status -> {
          var initial =
              service.createDefinition(
                  new CreateDefinitionCommand("approval", "Approval", null, null));
          String xml =
              assignee != null
                  ? initial.bpmnXml().replace("${initiator}", assignee)
                  : initial
                      .bpmnXml()
                      .replace(
                          "flowable:assignee=\"${initiator}\"",
                          "flowable:candidateUsers=\"" + candidates + "\"");
          service.updateDraft(
              initial.definition().id(),
              new UpdateDraftCommand(1, "Approval", null, null, xml, null));
          service.publish(initial.definition().id(), new PublishDefinitionCommand(2, null));
          return initial.definition().id();
        });
  }

  protected long count(final Class<?> type) {
    return transaction.execute(
        status ->
            SharedEntityManagerCreator.createSharedEntityManager(factory)
                .createQuery("select count(e) from " + type.getSimpleName() + " e", Long.class)
                .getSingleResult());
  }

  static final List<String> ALL_WORKFLOW_RESOURCES =
      List.of(
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.DEFINITIONS_VIEW,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.DEFINITIONS_CREATE,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.DEFINITIONS_EDIT,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.DEFINITIONS_PUBLISH,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.DEFINITIONS_DELETE,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.DEFINITIONS_OFFLINE,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes
              .DEFINITIONS_COPY_VERSION,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.TASKS_HANDLE,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.TASKS_CLAIM,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.TASKS_COMPLETE,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes
              .INSTANCES_PARTICIPATE,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.INSTANCES_VIEW,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.INSTANCES_START,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.INSTANCES_CANCEL,
          org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes.INSTANCES_DELETE);

  protected void authorize(
      final String user,
      final String tenant,
      final boolean administrator,
      final Collection<String> resources) {
    var authorization = new AuthorizationContext();
    authorization.setScopeType(AuthorizationScopeType.TENANT);
    authorization.setUserId(user);
    authorization.setIsAdministrator(administrator);
    authorization.setAttributes(Map.of("X-Tenant-Id", tenant));
    authorization.setResources(
        administrator && (resources == null || resources.isEmpty())
            ? ALL_WORKFLOW_RESOURCES
            : resources);
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, authorization);
  }
}
