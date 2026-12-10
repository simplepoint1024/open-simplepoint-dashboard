package org.simplepoint.platform.composition.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.simplepoint.data.jpa.composition.EnableModulePersistence;
import org.simplepoint.data.migration.ModuleMigrationEngine;
import org.simplepoint.data.migration.ModuleMigrationException;
import org.simplepoint.data.migration.ModuleMigrationPlan;
import org.simplepoint.platform.composition.ModuleCatalog;
import org.simplepoint.platform.composition.ModulePlan;
import org.simplepoint.platform.composition.ModuleStorageBindings;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/** Verifies packaged APP persistence without importing the runnable APP service. */
@EnabledIfEnvironmentVariable(named = "SP_MIGRATIONS_POSTGRES_URL", matches = "jdbc:postgresql:.*")
class AppFormModuleMigrationPostgresTest {
  private final ModuleMigrationEngine migrations = new ModuleMigrationEngine();
  private final ModuleCatalog modules = ModuleCatalog.discover(getClass().getClassLoader());
  private MigrationPostgresDatabase database;

  @BeforeEach
  void setup() {
    database = new MigrationPostgresDatabase();
  }

  @AfterEach
  void cleanup() {
    if (database != null) {
      database.close();
    }
  }

  @Test
  void packagedSchemaValidatesAllFormAndCatalogueEntitiesAndRetainsDataOnRestart() {
    var selection = modules.plan(List.of("app-form"));
    var plan = plan(selection);
    assertTrue(
        plan.schemas().getFirst().tables().contains("simpoint_app_form_approval_executions"));
    assertTrue(plan.schemas().getFirst().tables().contains("simpoint_app_external_form_inputs"));
    assertEquals(
        plan.schemas().getFirst().scripts().get("postgresql").size(),
        migrations.migrate(plan, Map.of("default", database.source())).getFirst().applied());
    seed(database.jdbc());
    var jdbc = database.jdbc();
    jdbc.update(
        """
        insert into simpoint_app_form_submissions
          (id, tenant_id, application_id, page_id, form_id, form_version, actor_id, request_fingerprint,
           intent_json, title, definition_id, definition_version, status, step, process_status,
           next_attempt_at, created_at, updated_at)
        values ('submission', 'tenant-a', 'app', 'page', 'form', 1, 'actor', 'fingerprint',
                '{}', '采购申请', 'definition', 1, 'SUCCEEDED', 'TERMINAL', 'COMPLETED', now(), now(), now())
        """);
    String effect =
        """
        insert into simpoint_app_form_approval_executions (id, tenant_id, submission_id, kind, state, attempts)
        values (?, ?, 'submission', 'CREATE_RECEIPT', 'PENDING', 0)
        """;
    assertThrows(
        DataIntegrityViolationException.class,
        () -> jdbc.update(effect, "foreign-delivery", "tenant-b"));
    jdbc.update(effect, "receipt", "tenant-a");
    assertThrows(
        DataIntegrityViolationException.class, () -> jdbc.update(effect, "duplicate", "tenant-a"));
    assertThrows(
        DataIntegrityViolationException.class,
        () ->
            jdbc.update(
                """
                update simpoint_app_form_approval_executions set state='WAITING_RESULT' where id='receipt'
                """));
    jdbc.update(
        """
        insert into simpoint_app_form_approval_executions (id, tenant_id, submission_id, kind, state, attempts)
        values ('external', 'tenant-a', 'submission', 'REQUEST_EXTERNAL_RESULT', 'WAITING_RESULT', 0)
        """);
    assertThrows(
        DataIntegrityViolationException.class,
        () ->
            jdbc.update(
                """
                update simpoint_app_form_approval_executions set state='QUEUED' where id='external'
                """));
    jdbc.update(
        """
        insert into simpoint_app_external_form_inputs
          (id,tenant_id,producer,client_id,request_id,grant_id,grant_revision,page_id,fingerprint,state,
           attempts,write_started,received_at)
        values ('action','tenant-a','ext-client','client','request','grant',1,'page','digest','ACCEPTED',1,true,now())
        """);
    jdbc.update(
        "update simpoint_app_form_approval_executions set state='SKIPPED' where id='receipt'");
    jdbc.update(
        "update simpoint_app_form_approval_executions set state='PENDING' where id='receipt'");
    jdbc.update(
        """
        insert into simpoint_app_form_versions
          (id,tenant_id,form_id,version_number,document_json,checksum,
           storage_schema_json,storage_checksum,renderer_version,created_at)
        values ('version','tenant-a','form',1,'{}','checksum','{}','storage','1',now())
        """);
    String freeze =
        "insert into simpoint_app_form_freezes"
            + " (tenant_id, form_id, draft_revision, version_number) values (?, 'form', ?, 1)";
    assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(freeze, "tenant-b", 3));
    jdbc.update(freeze, "tenant-a", 3);
    jdbc.update(freeze, "tenant-a", 4);
    assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(freeze, "tenant-a", 3));
    String subscription =
        """
        insert into simpoint_app_form_event_subscriptions
          (id,tenant_id,client_id,application_id,page_id,form_id,form_version,revision,grant_json,changed_at)
        values ('subscription',?,'client','app','page','form',1,1,'{}',now())
        """;
    assertThrows(
        DataIntegrityViolationException.class, () -> jdbc.update(subscription, "tenant-b"));
    jdbc.update(subscription, "tenant-a");
    String delivery =
        """
        insert into simpoint_app_form_event_deliveries
          (id,tenant_id,subscription_id,subscription_revision,submission_id,fact,audience,state)
        values (?,?,'subscription',1,'submission','SUBMITTED','client','QUEUED')
        """;
    assertThrows(
        DataIntegrityViolationException.class, () -> jdbc.update(delivery, "foreign", "tenant-b"));
    jdbc.update(delivery, "delivery", "tenant-a");
    assertThrows(
        DataIntegrityViolationException.class,
        () -> jdbc.update(delivery, "duplicate", "tenant-a"));
    jdbc.update(
        """
        insert into simpoint_app_form_execution_rules
          (id,binding_id,tenant_id,application_id,page_id,form_id,version_number,draft_revision,
           spec_json,modified_at,modified_by)
        values ('rule','binding','tenant-a','app','page','form',1,1,'{}',now(),'author')
        """);
    try (var context = new AnnotationConfigApplicationContext()) {
      context.registerBean(ModulePlan.class, () -> selection);
      context.registerBean("dataSource", javax.sql.DataSource.class, database::source);
      context.register(Persistence.class);
      context.refresh();
      var binding = context.getBean(ModuleStorageBindings.class).require("app-form");
      var manager = context.getBean(binding.entityManager(), EntityManager.class);
      assertEquals(
          "PENDING",
          manager
              .createQuery(
                  "select a.receiptStatus from ApplicationFormSubmissionReadModel a", String.class)
              .getSingleResult());
      assertEquals(
          "WAITING_RESULT",
          manager
              .createQuery(
                  "select a.externalStatus from ApplicationFormSubmissionReadModel a", String.class)
              .getSingleResult());
      assertEquals(
          "客户资料",
          manager
              .createQuery("select a.name from WorkspaceApplicationReadModel a", String.class)
              .getSingleResult());
      assertEquals(
          "客户表单",
          manager
              .createQuery("select f.name from ApplicationFormEntity f", String.class)
              .getSingleResult());
      for (var entity : manager.getMetamodel().getEntities()) {
        manager
            .createQuery("select count(e) from " + entity.getName() + " e", Long.class)
            .getSingleResult();
      }
    }
    assertEquals(
        0, migrations.migrate(plan, Map.of("default", database.source())).getFirst().applied());
    migrations.verify(plan, Map.of("default", database.source()));
    assertEquals(
        1L, database.jdbc().queryForObject("select count(*) from simpoint_app_forms", Long.class));
  }

  @Test
  void collectionBindingUpgradePreservesExistingImmutableVersionsAndAbsence() {
    var current = plan(modules.plan(List.of("app-form")));
    var previous =
        new ModuleMigrationPlan(
            current.schemas().stream()
                .map(
                    owner ->
                        owner.module().equals("app-form")
                            ? new ModuleMigrationPlan.ModuleSchema(
                                owner.module(),
                                owner.store(),
                                owner.historyTable(),
                                owner.tables(),
                                Map.of(
                                    "postgresql", owner.scripts().get("postgresql").subList(0, 3)))
                            : owner)
                .toList());
    migrations.migrate(previous, Map.of("default", database.source()));
    seed(database.jdbc());
    database
        .jdbc()
        .update(
            """
            insert into simpoint_app_form_versions
              (id, tenant_id, form_id, version_number, document_json, checksum,
               storage_schema_json, storage_checksum, renderer_version, created_at)
            values ('old-version', 'tenant-a', 'form', 1, '{"legacy":true}', 'old-checksum',
                    '{"storage":true}', 'old-storage-checksum', '1', now())
            """);
    assertEquals(
        current.schemas().getFirst().scripts().get("postgresql").size() - 3,
        migrations.migrate(current, Map.of("default", database.source())).getFirst().applied());
    var row =
        database
            .jdbc()
            .queryForMap(
                "select document_json, checksum, storage_schema_json, storage_checksum,"
                    + " relation_bindings_json, collection_bindings_json from"
                    + " simpoint_app_form_versions where id='old-version'");
    assertEquals("{\"legacy\":true}", row.get("document_json"));
    assertEquals("old-checksum", row.get("checksum"));
    assertEquals("{\"storage\":true}", row.get("storage_schema_json"));
    assertEquals("old-storage-checksum", row.get("storage_checksum"));
    org.junit.jupiter.api.Assertions.assertNull(row.get("relation_bindings_json"));
    org.junit.jupiter.api.Assertions.assertNull(row.get("collection_bindings_json"));
    assertEquals(
        0, migrations.migrate(current, Map.of("default", database.source())).getFirst().applied());
    migrations.verify(current, Map.of("default", database.source()));
  }

  @Test
  void newBaselineAndRepeatableLegacySchemaHaveTheSamePhysicalContract() {
    migrations.migrate(
        plan(modules.plan(List.of("app-form"))), Map.of("default", database.source()));
    try (var legacy = new MigrationPostgresDatabase()) {
      var initializer =
          new ResourceDatabasePopulator(
              new ClassPathResource("META-INF/simplepoint/modules/app-form/db/legacy.sql"));
      initializer.execute(legacy.source());
      initializer.execute(legacy.source());
      assertEquals(
          legacy.physicalContract("simpoint_app_%"), database.physicalContract("simpoint_app_%"));
      assertEquals(
          "LEGACY_SCHEMA_ADOPTION_REQUIRED",
          assertThrows(
                  ModuleMigrationException.class,
                  () ->
                      migrations.migrate(
                          plan(modules.plan(List.of("app-form"))),
                          Map.of("default", legacy.source())))
              .code());
    }
  }

  @Test
  void baselineEnforcesTenantOwnershipReleaseUniquenessAndPolicyProgress() {
    migrations.migrate(
        plan(modules.plan(List.of("app-form"))), Map.of("default", database.source()));
    var jdbc = database.jdbc();
    seed(jdbc);
    assertThrows(
        DataIntegrityViolationException.class,
        () ->
            jdbc.update(
                """
                insert into simpoint_app_form_drafts
                  (form_id, tenant_id, document_json, checksum, updated_at)
                values ('form', 'tenant-b', '{}', 'checksum', now())
                """));
    jdbc.update(
        """
        insert into simpoint_app_form_versions
          (id, tenant_id, form_id, version_number, document_json, checksum,
           storage_schema_json, storage_checksum, renderer_version, created_at)
        values ('version', 'tenant-a', 'form', 1, '{}', 'checksum', '{}', 'storage', '1', now())
        """);
    jdbc.update(
        """
        insert into simpoint_app_form_page_bindings
          (id, tenant_id, application_id, page_id, form_id, form_version, scene_id,
           idempotency_key, status, generation, resource_managed_key, created_at, updated_at)
        values ('binding', 'tenant-a', 'app', 'page', 'form', 1, 'main',
                'request', 'DATA_PREPARING', 1, 'managed-page', now(), now())
        """);
    jdbc.update(
        """
        insert into simpoint_app_form_release_keys
          (id, tenant_id, request_key, binding_id, created_at)
        values ('key', 'tenant-a', 'request', 'binding', now())
        """);
    assertThrows(
        DataIntegrityViolationException.class,
        () -> jdbc.update("update simpoint_app_form_release_keys set tenant_id='tenant-b'"));
    assertThrows(
        DataIntegrityViolationException.class,
        () ->
            jdbc.update(
                """
                insert into simpoint_app_form_release_keys
                  (id, tenant_id, request_key, binding_id, created_at)
                values ('duplicate', 'tenant-a', 'request', 'binding', now())
                """));
    jdbc.update(
        """
        insert into simpoint_app_form_policy_publications
          (id, tenant_id, application_id, form_id, page_id, binding_id, governing_version,
           expected_version, target_version, command_json, status, created_at, updated_at)
        values ('policy', 'tenant-a', 'app', 'form', 'page', 'binding', 1,
                0, 1, '{}', 'PREPARED', now(), now())
        """);
    assertThrows(
        DataIntegrityViolationException.class,
        () ->
            jdbc.update("update simpoint_app_form_policy_publications set status='TARGET_READY'"));
    jdbc.update("update simpoint_app_form_policy_publications set status='CANCELLING'");
    assertThrows(
        DataIntegrityViolationException.class,
        () ->
            jdbc.update("update simpoint_app_form_policy_publications set cancellation_json='{}'"));
    jdbc.update(
        """
        update simpoint_app_form_policy_publications set cancellation_json=?
        """,
        """
        {"cancelled":false,"version":0,"publicationFingerprint":"%s","targetFingerprint":null,
        "progress":{"contractVersion":1,"phase":"RESTORING","sequence":1,
                    "completedRecords":1,"totalRecords":2}}
        """
            .formatted("a".repeat(64)));
    assertEquals(
        "CANCELLING",
        jdbc.queryForObject(
            "select status from simpoint_app_form_policy_publications", String.class));
  }

  @Test
  void appAndWorkflowCanInstallInTheSameSchemaWithIndependentHistories() {
    var plan = plan(modules.plan(List.of("app-form", "workflow")));
    var outcomes = migrations.migrate(plan, Map.of("default", database.source()));
    assertEquals(4, outcomes.size());
    assertTrue(
        outcomes.stream()
            .allMatch(
                outcome ->
                    outcome.applied()
                        == plan.schemas().stream()
                            .filter(schema -> schema.module().equals(outcome.module()))
                            .findFirst()
                            .orElseThrow()
                            .scripts()
                            .get("postgresql")
                            .size()));
    seed(database.jdbc());
    assertTrue(
        migrations.migrate(plan, Map.of("default", database.source())).stream()
            .allMatch(outcome -> outcome.applied() == 0));
    migrations.verify(plan, Map.of("default", database.source()));
  }

  private static void seed(JdbcTemplate jdbc) {
    jdbc.update(
        """
        insert into simpoint_app_definitions
          (id, tenant_id, name, status, main_page_id, created_at, updated_at)
        values ('app', 'tenant-a', '客户资料', 'DRAFT', 'page', now(), now())
        """);
    jdbc.update(
        """
        insert into simpoint_app_pages
          (id, tenant_id, application_id, kind, name, sort_order, status, created_at, updated_at)
        values ('page', 'tenant-a', 'app', 'MAIN', '客户清单', 0, 'DRAFT', now(), now())
        """);
    jdbc.update(
        """
        insert into simpoint_app_forms
          (id, tenant_id, application_id, code, name, status, created_at, updated_at)
        values ('form', 'tenant-a', 'app', 'customer', '客户表单', 'DRAFT', now(), now())
        """);
  }

  private ModuleMigrationPlan plan(ModulePlan selection) {
    var binding = new ModuleStorageBindings.Binding("default", "source", "emf", "em", "tx", "jdbc");
    var bindings = new java.util.LinkedHashMap<String, ModuleStorageBindings.Binding>();
    selection.modules().forEach(module -> bindings.put(module.id(), binding));
    return ModuleMigrationPlan.discover(selection, new ModuleStorageBindings(bindings));
  }

  @Configuration(proxyBeanMethods = false)
  @EnableModulePersistence
  static class Persistence {}
}
