package org.simplepoint.platform.composition.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.simplepoint.events.composition.ModuleEventPlan;
import org.simplepoint.platform.composition.ModuleCatalog;
import org.simplepoint.platform.composition.ModuleDefaults;
import org.simplepoint.platform.resource.ResourceLifecycleEvents;
import org.simplepoint.plugin.app.form.api.event.FormExternalActionEvents;
import org.simplepoint.plugin.app.form.api.event.FormIntegrationEvents;
import org.simplepoint.plugin.workflow.api.event.WorkflowSubmissionEvents;

class PackagedEventDeclarationsTest {
  @Test
  void auditOnlyStorageContributesOneSharedLedgerWithoutIdentityTables() {
    var modules =
        ModuleCatalog.discover(getClass().getClassLoader()).plan(List.of("authorization-audit"));
    var storage =
        org.simplepoint.data.jpa.composition.ModulePersistencePlan.discover(
            modules,
            new org.springframework.core.env.StandardEnvironment(),
            new org.springframework.core.io.DefaultResourceLoader());
    assertEquals(1, storage.stores().size());
    org.junit.jupiter.api.Assertions.assertTrue(storage.entityOwners().isEmpty());
    var migrations =
        org.simplepoint.data.migration.ModuleMigrationPlan.discover(modules, storage.bindings());
    assertEquals(
        List.of("platform-events"),
        migrations.schemas().stream().map(schema -> schema.module()).toList());
  }

  @Test
  void selectedAuthorizationReusesItsHistoricalAuditIdentityWithoutOwningBusinessTables() {
    var modules =
        ModuleCatalog.discover(getClass().getClassLoader()).plan(List.of("authorization-http"));
    var plan = ModuleEventPlan.from(modules);
    assertEquals("authorization", plan.channels().get("authorization-audit").identity());
    assertEquals(
        List.of(org.simplepoint.plugin.auditing.logging.api.event.LoginAuditContract.PUBLICATION),
        plan.channels().get("authorization-audit").publications());
    org.junit.jupiter.api.Assertions.assertFalse(plan.channels().containsKey("authorization-http"));
    org.junit.jupiter.api.Assertions.assertTrue(
        modules.modules().stream()
            .filter(module -> module.id().equals("authorization-http"))
            .findFirst()
            .orElseThrow()
            .requires()
            .containsKey("authorization-audit"));
  }

  @Test
  void actualDomainArtifactsKeepHistoricalEventIdentitiesAndDeclaredDefaultEnablement() {
    var catalog = ModuleCatalog.discover(getClass().getClassLoader());
    var modules =
        catalog.plan(List.of("app-form", "identity", "dna-runtime", "audit-logging", "workflow"));
    var plan = ModuleEventPlan.from(modules);
    assertEquals(
        Map.of(
            "app-form",
            "app",
            "identity",
            "common",
            "dna-runtime",
            "dna",
            "audit-logging",
            "auditing",
            "workflow",
            "workflow"),
        plan.channels().entrySet().stream()
            .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().identity())));
    assertEquals(
        "true",
        ModuleDefaults.load(modules, getClass().getClassLoader())
            .get("simplepoint.events.enabled"));
    var app = plan.channels().get("app-form");
    assertTrue(app.publications().contains(WorkflowSubmissionEvents.REQUEST));
    assertTrue(app.publications().contains(FormIntegrationEvents.DELIVERY));
    assertTrue(app.publications().contains(FormExternalActionEvents.DELIVERY));
    assertTrue(app.ingress().contains(FormExternalActionEvents.INGRESS));
    assertTrue(app.subscriptions().contains(WorkflowSubmissionEvents.PROJECT));
    var workflow = plan.channels().get("workflow");
    assertTrue(workflow.publications().contains(WorkflowSubmissionEvents.RESULT));
    assertTrue(workflow.subscriptions().contains(WorkflowSubmissionEvents.START));
    assertTrue(
        ResourceLifecycleEvents.REQUIRED_PARTICIPANTS.stream()
            .map(ResourceLifecycleEvents::completionSubscription)
            .allMatch(app.subscriptions()::contains));
    assertTrue(
        plan.channels()
            .get("identity")
            .subscriptions()
            .contains(ResourceLifecycleEvents.GRANTS_SUBSCRIPTION));
    assertTrue(
        plan.channels()
            .get("dna-runtime")
            .subscriptions()
            .contains(ResourceLifecycleEvents.PROJECTION_SUBSCRIPTION));
    assertEquals(2, plan.channels().get("audit-logging").subscriptions().size());
    assertTrue(
        workflow
            .subscriptions()
            .contains(
                org.simplepoint.plugin.rbac.tenant.api.event.MemberLabelEvents
                    .WORKFLOW_SUBSCRIPTION));
    org.junit.jupiter.api.Assertions.assertTrue(
        plan.channels()
            .get("identity")
            .publications()
            .contains(org.simplepoint.plugin.rbac.tenant.api.event.MemberLabelEvents.PUBLICATION));
    var identityOnly = ModuleEventPlan.from(catalog.plan(List.of("identity")));
    assertEquals(plan.channels().get("identity"), identityOnly.channels().get("identity"));
  }
}
