package org.simplepoint.plugin.rbac.tenant.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.rbac.tenant.api.constants.BuiltInTenantCodes;
import org.simplepoint.plugin.rbac.tenant.api.entity.Application;
import org.simplepoint.plugin.rbac.tenant.api.entity.ApplicationResourceRelevance;
import org.simplepoint.plugin.rbac.tenant.api.entity.Package;
import org.simplepoint.plugin.rbac.tenant.api.entity.PackageApplicationRelevance;
import org.simplepoint.plugin.rbac.tenant.api.entity.Tenant;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantPackageInstance;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantPackageResourceDefinition;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantResource;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantResourceCredit;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantResourceEntitlement;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantResourceKey;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantResourceSetup;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantType;
import org.simplepoint.plugin.rbac.tenant.api.service.ResourceAuthorizationVersionService;
import org.simplepoint.plugin.rbac.tenant.api.service.TenantResourceProvisioningService;
import org.simplepoint.plugin.rbac.tenant.service.properties.BuiltInTenantBootstrapProperties;
import org.simplepoint.security.entity.Resource;
import org.simplepoint.security.entity.ResourceScopeType;
import org.simplepoint.security.entity.ResourceType;
import org.simplepoint.security.entity.RoleResourceGrant;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.ServletRequestAttributes;

class BuiltInSampleOrganizationEntitlementSynchronizerTest {
  private static final Instant NOW = Instant.parse("2026-12-17T10:00:00.123456Z");
  private static final String OWNER_ID = "owner-user-1";

  private TenantEntitlementDatabase database;
  private EntityManager em;
  private JpaTransactionManager transactions;
  private ResourceAuthorizationVersionService authorization;
  private BuiltInTenantBootstrapProperties properties;
  private TenantResourceProvisioningService provisioning;
  private String tenantId;

  @BeforeEach
  void setup() throws Exception {
    database = new TenantEntitlementDatabase();
    var factory =
        database.create(
            Tenant.class,
            TenantResource.class,
            TenantResourceSetup.class,
            TenantPackageInstance.class,
            TenantPackageResourceDefinition.class,
            TenantResourceCredit.class,
            TenantResourceEntitlement.class,
            Resource.class,
            Application.class,
            ApplicationResourceRelevance.class,
            Package.class,
            PackageApplicationRelevance.class,
            RoleResourceGrant.class);
    em = SharedEntityManagerCreator.createSharedEntityManager(factory);
    transactions = new JpaTransactionManager(factory);
    authorization = mock(ResourceAuthorizationVersionService.class);
    properties = new BuiltInTenantBootstrapProperties();
    provisioning =
        transactional(
            TenantResourceProvisioningService.class,
            new TenantResourceProvisioningServiceImpl(em, authorization, fixedClock(NOW)));

    tenantId =
        transaction(
            () -> {
              var tenant = new Tenant();
              tenant.setName(properties.getOrganizationName());
              tenant.setOwnerId(OWNER_ID);
              tenant.setTenantType(TenantType.ORGANIZATION);
              tenant.setAuthorizationVersion(0L);
              em.persist(tenant);

              for (String appCode :
                  List.of(
                      BuiltInTenantCodes.CORE_APPLICATION,
                      BuiltInTenantCodes.STORAGE_APPLICATION,
                      BuiltInTenantCodes.AI_APPLICATION,
                      BuiltInTenantCodes.APP_APPLICATION,
                      BuiltInTenantCodes.WORKFLOW_APPLICATION,
                      BuiltInTenantCodes.SCHEDULER_APPLICATION)) {
                var app = new Application();
                app.setCode(appCode);
                app.setName(appCode);
                app.setEnabled(true);
                em.persist(app);
              }

              var pkg = new Package();
              pkg.setCode(BuiltInTenantCodes.ORGANIZATION_PACKAGE);
              pkg.setName("组织标准版");
              pkg.setEnabled(true);
              pkg.setDurationDays(null);
              em.persist(pkg);

              for (String appCode :
                  List.of(
                      BuiltInTenantCodes.CORE_APPLICATION,
                      BuiltInTenantCodes.STORAGE_APPLICATION,
                      BuiltInTenantCodes.AI_APPLICATION,
                      BuiltInTenantCodes.APP_APPLICATION,
                      BuiltInTenantCodes.WORKFLOW_APPLICATION,
                      BuiltInTenantCodes.SCHEDULER_APPLICATION)) {
                var link = new PackageApplicationRelevance();
                link.setPackageCode(BuiltInTenantCodes.ORGANIZATION_PACKAGE);
                link.setApplicationCode(appCode);
                em.persist(link);
              }

              // Core + Storage baseline resources (including hidden runtime host page)
              moduleNode("core-mod", "core.module", Set.of(ResourceScopeType.TENANT));
              pageNode("dashboard", "dashboard.view", "core-mod", true, true, "item");
              pageNode("portal-host", "portal.runtime.host", "core-mod", false, false, "hidden");
              pageNode("invoice-wallet", "invoice.wallet.view", "core-mod", false, true, "item");
              pageNode("invoice-settings", "invoice.settings.manage", "core-mod", true, false, "item");
              pageNode("plugins-tenant", "plugins.tenant.view", "core-mod", true, false, "item");
              pageNode("attendance", "attendance.my.view", "core-mod", true, false, "item");
              pageNode("contacts", "contacts.directory.view", "core-mod", true, false, "item");
              pageNode("storage-objects", "storage.objects.view", "core-mod", true, false, "item");

              // Non-baseline standard-package application resources
              moduleNode("ai-mod", "ai.workbench.view", Set.of(ResourceScopeType.TENANT));
              pageNode("ai-providers", "ai.workbench.providers.view", "ai-mod", true, false, "item");

              moduleNode("app-mod", "app.platform.view", Set.of(ResourceScopeType.TENANT));
              pageNode("app-workbench", "app.workbench.view", "app-mod", true, false, "item");
              pageNode("dna-runtime", "dna.runtime.models.view", "app-mod", true, false, "item");

              moduleNode("wf-mod", "workflow.center.view", Set.of(ResourceScopeType.TENANT));
              pageNode("wf-tasks", "workflow.tasks.handle", "wf-mod", true, false, "item");

              moduleNode("sched-mod", "scheduler.center.view", Set.of(ResourceScopeType.TENANT));
              pageNode("sched-jobs", "scheduler.jobs.view", "sched-mod", true, false, "item");

              // SYSTEM-only resource must never enter tenant catalog
              var systemOnly = new Resource();
              systemOnly.setId("sys-accounts");
              systemOnly.setCode("system.accounts.view");
              systemOnly.setName("系统身份管理");
              systemOnly.setType(ResourceType.PAGE);
              systemOnly.setRouteKind("item");
              systemOnly.setDisabled(false);
              systemOnly.setGrantable(false);
              systemOnly.setPublicAccess(false);
              systemOnly.setScopeTypes(Set.of(ResourceScopeType.SYSTEM));
              em.persist(systemOnly);

              linkApp(BuiltInTenantCodes.CORE_APPLICATION, "dashboard.view");
              linkApp(BuiltInTenantCodes.CORE_APPLICATION, "portal.runtime.host");
              linkApp(BuiltInTenantCodes.CORE_APPLICATION, "invoice.wallet.view");
              linkApp(BuiltInTenantCodes.CORE_APPLICATION, "invoice.settings.manage");
              linkApp(BuiltInTenantCodes.CORE_APPLICATION, "plugins.tenant.view");
              linkApp(BuiltInTenantCodes.CORE_APPLICATION, "attendance.my.view");
              linkApp(BuiltInTenantCodes.CORE_APPLICATION, "contacts.directory.view");
              linkApp(BuiltInTenantCodes.CORE_APPLICATION, "system.accounts.view");
              linkApp(BuiltInTenantCodes.STORAGE_APPLICATION, "storage.objects.view");
              linkApp(BuiltInTenantCodes.AI_APPLICATION, "ai.workbench.providers.view");
              linkApp(BuiltInTenantCodes.APP_APPLICATION, "app.workbench.view");
              linkApp(BuiltInTenantCodes.APP_APPLICATION, "dna.runtime.models.view");
              linkApp(BuiltInTenantCodes.WORKFLOW_APPLICATION, "workflow.tasks.handle");
              linkApp(BuiltInTenantCodes.SCHEDULER_APPLICATION, "scheduler.jobs.view");

              return tenant.getId();
            });
  }

  @AfterEach
  void cleanup() throws Exception {
    org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    SecurityContextHolder.clearContext();
    database.close();
  }

  @Test
  void freshSampleOrgReceivesAllSixBuiltInApplicationsAndIsIdempotent() {
    initializeBaseline();
    // Baseline initialization itself now includes hidden runtime host pages (portal.runtime.host).
    assertThat(tenantResource("portal-host")).isNotNull();
    assertThat(tenantResource("portal-host").isBaselineEntitled()).isTrue();
    // Before synchronizer runs, non-baseline apps are not yet in the sample org.
    assertThat(tenantResource("ai-providers")).isNull();
    assertThat(tenantResource("sched-jobs")).isNull();
    clearInvocations(authorization);

    var synchronizer = synchronizerAt(NOW);
    var first = synchronizer.synchronize();
    assertThat(first.baselineAdded()).isZero();
    assertThat(first.packageAdded()).isEqualTo(13);
    verify(authorization).refreshTenant(tenantId);

    // Verify ACTIVE perpetual simplepoint-standard package instance and receipt integrity.
    var instances =
        transaction(
            () ->
                em.createQuery(
                        "select i from TenantPackageInstance i where i.tenantId = :t",
                        TenantPackageInstance.class)
                    .setParameter("t", tenantId)
                    .getResultList());
    assertThat(instances).hasSize(1);
    TenantPackageInstance instance = instances.getFirst();
    assertThat(instance.getPackageCode()).isEqualTo(BuiltInTenantCodes.ORGANIZATION_PACKAGE);
    assertThat(instance.getState()).isEqualTo(TenantPackageInstance.State.ACTIVE);
    assertThat(instance.getAcquisition()).isEqualTo(TenantPackageInstance.Acquisition.ASSIGNED);
    assertThat(instance.getDurationDays()).isNull();
    transaction(
        () -> {
          var managed = em.find(TenantPackageInstance.class, instance.getId());
          var receipt = new TenantPackageReceipts(em).activation(managed);
          assertThat(receipt.resources()).hasSize(13);
          return null;
        });

    // Owner sees all 6 built-in applications' executable resources and zero SYSTEM-only entries,
    // while hidden runtime host pages (portal.runtime.host) are active in the tenant directory.
    var activeCodes =
        transaction(
            () ->
                new TenantResourceReadQuery(em, tenantId, NOW).activeResources().stream()
                    .map(TenantResource::getCode)
                    .toList());
    assertThat(activeCodes).contains("portal.runtime.host");
    var ownerAuth =
        transaction(
            () -> new TenantResourceReadQuery(em, tenantId, NOW).authorization(Set.of(), true));
    assertThat(ownerAuth.resourceCodes())
        .contains(
            "dashboard.view",
            "invoice.wallet.view",
            "invoice.settings.manage",
            "plugins.tenant.view",
            "attendance.my.view",
            "contacts.directory.view",
            "storage.objects.view",
            "ai.workbench.providers.view",
            "app.workbench.view",
            "dna.runtime.models.view",
            "workflow.tasks.handle",
            "scheduler.jobs.view")
        .doesNotContain("system.accounts.view");
    assertThat(tenantResource("sys-accounts")).isNull();
    assertThat(count(RoleResourceGrant.class)).isZero();

    // Second run is a 100% idempotent no-op with zero unnecessary version refreshes.
    clearInvocations(authorization);
    long creditsBefore = count(TenantResourceCredit.class);
    long definitionsBefore = count(TenantPackageResourceDefinition.class);
    var second = synchronizerAt(NOW.plusSeconds(30)).synchronize();
    assertThat(second.totalAdded()).isZero();
    assertThat(count(TenantPackageInstance.class)).isEqualTo(1L);
    assertThat(count(TenantResourceCredit.class)).isEqualTo(creditsBefore);
    assertThat(count(TenantPackageResourceDefinition.class)).isEqualTo(definitionsBefore);
    verify(authorization, never()).refreshTenant(any());
  }

  @Test
  void upgradeAddsNewSplitMenusWithoutOverwritingManualDisablesOverridesOrRoleGrants() {
    initializeBaseline();
    synchronizerAt(NOW).synchronize();

    // Admin manually disables invoice.settings.manage, customizes contacts.directory.view name,
    // and grants only dashboard.view to an ordinary role.
    transaction(
        () -> {
          var settings =
              em.find(TenantResource.class, new TenantResourceKey(tenantId, "invoice-settings"));
          settings.setManualDisabled(true);
          settings.setEnabled(false);

          var contacts =
              em.find(TenantResource.class, new TenantResourceKey(tenantId, "contacts"));
          contacts.setName("企业通讯录（自定义）");
          contacts.setLocalModified(true);

          var grant = new RoleResourceGrant();
          grant.setTenantId(tenantId);
          grant.setRoleId("role-member");
          grant.setResourceCode("dashboard.view");
          em.persist(grant);
          return null;
        });

    // Simulate platform upgrade adding newly split invoice menus + a new AI resource.
    transaction(
        () -> {
          pageNode("invoice-entities", "invoice.entities.view", "core-mod", true, false, "item");
          actionNode("invoice-entities-manage", "invoice.entities.manage", "invoice-entities");
          pageNode("invoice-providers", "invoice.providers.view", "core-mod", true, false, "item");
          actionNode("invoice-providers-manage", "invoice.providers.manage", "invoice-providers");
          pageNode("ai-quotas", "ai.workbench.quotas.view", "ai-mod", true, false, "item");
          linkApp(BuiltInTenantCodes.CORE_APPLICATION, "invoice.entities.view");
          linkApp(BuiltInTenantCodes.CORE_APPLICATION, "invoice.entities.manage");
          linkApp(BuiltInTenantCodes.CORE_APPLICATION, "invoice.providers.view");
          linkApp(BuiltInTenantCodes.CORE_APPLICATION, "invoice.providers.manage");
          linkApp(BuiltInTenantCodes.AI_APPLICATION, "ai.workbench.quotas.view");
          return null;
        });

    clearInvocations(authorization);
    Instant upgradeTime = NOW.plusSeconds(120);
    var upgraded = synchronizerAt(upgradeTime).synchronize();
    assertThat(upgraded.baselineAdded()).isGreaterThanOrEqualTo(4);
    assertThat(upgraded.packageAdded()).isEqualTo(5);
    verify(authorization).refreshTenant(tenantId);

    // Still a single active simplepoint-standard instance, valid receipts, supplemental defs added.
    assertThat(count(TenantPackageInstance.class)).isEqualTo(1L);
    transaction(
        () -> {
          var instance =
              em.createQuery(
                      "select i from TenantPackageInstance i where i.tenantId = :t",
                      TenantPackageInstance.class)
                  .setParameter("t", tenantId)
                  .getSingleResult();
          new TenantPackageReceipts(em).activation(instance);
          assertThat(instance.getResources().get("invoice-entities").isSupplemental()).isTrue();
          assertThat(instance.getResources().get("ai-quotas").isSupplemental()).isTrue();
          assertThat(instance.getResources().get("dashboard").isSupplemental()).isFalse();
          return null;
        });

    // Manual disable, local display override, and existing role grants are all preserved intact.
    TenantResource settingsAfter = tenantResource("invoice-settings");
    assertThat(settingsAfter.isManualDisabled()).isTrue();
    assertThat(settingsAfter.isEnabled()).isFalse();

    TenantResource contactsAfter = tenantResource("contacts");
    assertThat(contactsAfter.isLocalModified()).isTrue();
    assertThat(contactsAfter.getName()).isEqualTo("企业通讯录（自定义）");

    List<String> roleGrants =
        transaction(
            () ->
                em.createQuery(
                        "select g.resourceCode from RoleResourceGrant g where g.tenantId = :t",
                        String.class)
                    .setParameter("t", tenantId)
                    .getResultList());
    assertThat(roleGrants).containsExactly("dashboard.view");

    // Newly split menus are active and entitled for the owner.
    var ownerAuth =
        transaction(
            () ->
                new TenantResourceReadQuery(em, tenantId, upgradeTime)
                    .authorization(Set.of(), true));
    assertThat(ownerAuth.resourceCodes())
        .contains(
            "invoice.entities.view",
            "invoice.entities.manage",
            "invoice.providers.view",
            "invoice.providers.manage",
            "ai.workbench.quotas.view")
        .doesNotContain("invoice.settings.manage");

    // Re-running after upgrade is idempotent.
    clearInvocations(authorization);
    assertThat(synchronizerAt(upgradeTime.plusSeconds(30)).synchronize().totalAdded()).isZero();
    verify(authorization, never()).refreshTenant(any());
  }

  @Test
  void respectsFeatureFlagsPendingStateRevokedInstanceAndRequestGuard() {
    // 1. Not READY yet -> skipped cleanly.
    assertThat(synchronizerAt(NOW).synchronize().totalAdded()).isZero();
    assertThat(count(TenantPackageInstance.class)).isZero();

    initializeBaseline();

    // 2. syncStandardPackage = false -> skipped cleanly.
    properties.setSyncStandardPackage(false);
    assertThat(synchronizerAt(NOW).synchronize().totalAdded()).isZero();
    assertThat(count(TenantPackageInstance.class)).isZero();
    properties.setSyncStandardPackage(true);

    // 3. enabled = false -> skipped cleanly.
    properties.setEnabled(false);
    assertThat(synchronizerAt(NOW).synchronize().totalAdded()).isZero();
    properties.setEnabled(true);

    // 4. Web request context is rejected.
    org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(new MockHttpServletRequest()));
    assertThatThrownBy(() -> synchronizerAt(NOW).synchronize())
        .isInstanceOf(AccessDeniedException.class);
    org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();

    // 5. Revoked standard package instance is never resurrected.
    synchronizerAt(NOW).synchronize();
    transaction(
        () -> {
          var instance =
              em.createQuery(
                      "select i from TenantPackageInstance i where i.tenantId = :t",
                      TenantPackageInstance.class)
                  .setParameter("t", tenantId)
                  .getSingleResult();
          instance.setState(TenantPackageInstance.State.REVOKED);
          instance.setRevokedAt(NOW.plusSeconds(10));
          instance.setRevokedBy(OWNER_ID);
          return null;
        });
    clearInvocations(authorization);
    assertThat(synchronizerAt(NOW.plusSeconds(20)).synchronize().packageAdded()).isZero();
    assertThat(count(TenantPackageInstance.class)).isEqualTo(1L);
    verify(authorization, never()).refreshTenant(any());
  }

  @Test
  void skipsDescendantsOfFormallyOfflineOrManagedAncestorsWithoutAbortingOtherApps() {
    initializeBaseline();
    synchronizerAt(NOW).synchronize();

    // Mark ai-mod as formallyOffline and wf-mod as managed in this tenant.
    transaction(
        () -> {
          var aiMod = em.find(TenantResource.class, new TenantResourceKey(tenantId, "ai-mod"));
          aiMod.setFormallyOffline(true);
          aiMod.setEnabled(false);

          var wfMod = em.find(TenantResource.class, new TenantResourceKey(tenantId, "wf-mod"));
          wfMod.setManagedOwner("custom-app");
          return null;
        });

    // Platform upgrade introduces new children under ai-mod (offline), wf-mod (managed),
    // and sched-mod (healthy), plus a new baseline child under a formallyOffline page.
    transaction(
        () -> {
          var invWallet =
              em.find(TenantResource.class, new TenantResourceKey(tenantId, "invoice-wallet"));
          invWallet.setFormallyOffline(true);
          invWallet.setEnabled(false);

          actionNode("invoice-wallet-new", "invoice.wallet.new", "invoice-wallet");
          pageNode("ai-new-child", "ai.workbench.new.view", "ai-mod", true, false, "item");
          pageNode("wf-new-child", "workflow.new.view", "wf-mod", true, false, "item");
          pageNode("sched-new-child", "scheduler.new.view", "sched-mod", true, false, "item");
          linkApp(BuiltInTenantCodes.CORE_APPLICATION, "invoice.wallet.new");
          linkApp(BuiltInTenantCodes.AI_APPLICATION, "ai.workbench.new.view");
          linkApp(BuiltInTenantCodes.WORKFLOW_APPLICATION, "workflow.new.view");
          linkApp(BuiltInTenantCodes.SCHEDULER_APPLICATION, "scheduler.new.view");
          return null;
        });

    clearInvocations(authorization);
    Instant upgradeTime = NOW.plusSeconds(60);
    var result = synchronizerAt(upgradeTime).synchronize();
    assertThat(result.baselineAdded()).isZero();
    assertThat(result.packageAdded()).isEqualTo(1);
    verify(authorization).refreshTenant(tenantId);

    // Descendants under formallyOffline / managed ancestors were cleanly skipped,
    // while healthy sibling app (sched-new-child) synchronized and committed intact.
    assertThat(tenantResource("invoice-wallet-new")).isNull();
    assertThat(tenantResource("ai-new-child")).isNull();
    assertThat(tenantResource("wf-new-child")).isNull();
    assertThat(tenantResource("sched-new-child")).isNotNull();
    assertThat(tenantResource("sched-new-child").isEnabled()).isTrue();
  }

  @Test
  void builtInWorkspaceWriterSkipsCleanlyWhenBootstrapDisabled() {
    var disabled = new BuiltInTenantBootstrapProperties();
    disabled.setEnabled(false);
    var users = mock(org.simplepoint.plugin.rbac.core.api.service.UserManagementService.class);
    var writer =
        new BuiltInTenantWorkspaceWriter(
            mock(org.simplepoint.plugin.rbac.tenant.api.repository.ApplicationRepository.class),
            mock(org.simplepoint.plugin.rbac.tenant.api.repository.PackageRepository.class),
            mock(org.simplepoint.plugin.rbac.tenant.api.repository.TenantRepository.class),
            mock(
                org.simplepoint.plugin.rbac.tenant.api.repository
                    .PackageApplicationRelevanceRepository.class),
            mock(
                org.simplepoint.plugin.rbac.tenant.api.repository.TenantUserRelevanceRepository
                    .class),
            mock(org.simplepoint.plugin.rbac.core.api.repository.RoleRepository.class),
            mock(org.simplepoint.plugin.rbac.core.api.repository.UserRepository.class),
            mock(org.simplepoint.plugin.rbac.core.api.repository.UserRoleRelevanceRepository.class),
            users,
            disabled,
            mock(BuiltInTenantResourcePreparation.class));
    writer.initializeWorkspace();
    verifyNoInteractions(users);
  }

  private void initializeBaseline() {
    transaction(
        () -> {
          provisioning.initialize(tenantId);
          return null;
        });
  }

  private BuiltInSampleOrganizationEntitlementSynchronizer synchronizerAt(Instant instant) {
    return transactional(
        BuiltInSampleOrganizationEntitlementSynchronizer.class,
        new BuiltInSampleOrganizationEntitlementSynchronizer(
            em, properties, authorization, fixedClock(instant)));
  }

  private static Clock fixedClock(Instant instant) {
    return Clock.fixed(instant, ZoneOffset.UTC);
  }

  private void moduleNode(String id, String code, Set<ResourceScopeType> scopes) {
    var resource = new Resource();
    resource.setId(id);
    resource.setCode(code);
    resource.setName(id);
    resource.setType(ResourceType.MODULE);
    resource.setRouteKind("submenu");
    resource.setDisabled(false);
    resource.setGrantable(false);
    resource.setPublicAccess(false);
    resource.setScopeTypes(scopes);
    em.persist(resource);
  }

  private void pageNode(
      String id,
      String code,
      String parentId,
      boolean grantable,
      boolean publicAccess,
      String routeKind) {
    var resource = new Resource();
    resource.setId(id);
    resource.setCode(code);
    resource.setName(id);
    resource.setParentId(parentId);
    resource.setType(ResourceType.PAGE);
    resource.setPath("/" + id);
    resource.setComponent("common/" + id);
    resource.setRouteKind(routeKind);
    resource.setDisabled(false);
    resource.setGrantable(grantable);
    resource.setPublicAccess(publicAccess);
    resource.setScopeTypes(Set.of(ResourceScopeType.TENANT));
    em.persist(resource);
  }

  private void actionNode(String id, String code, String parentId) {
    var resource = new Resource();
    resource.setId(id);
    resource.setCode(code);
    resource.setName(id);
    resource.setParentId(parentId);
    resource.setType(ResourceType.ACTION);
    resource.setDisabled(false);
    resource.setGrantable(true);
    resource.setPublicAccess(false);
    resource.setScopeTypes(Set.of(ResourceScopeType.TENANT));
    em.persist(resource);
  }

  private void linkApp(String appCode, String resourceCode) {
    var rel = new ApplicationResourceRelevance();
    rel.setApplicationCode(appCode);
    rel.setResourceCode(resourceCode);
    em.persist(rel);
  }

  private TenantResource tenantResource(String id) {
    return transaction(() -> em.find(TenantResource.class, new TenantResourceKey(tenantId, id)));
  }

  private long count(Class<?> type) {
    return transaction(
        () -> em.createQuery("select count(x) from " + type.getSimpleName() + " x", Long.class)
            .getSingleResult());
  }

  private <T> T transaction(Supplier<T> work) {
    return new TransactionTemplate(transactions).execute(status -> work.get());
  }

  @SuppressWarnings("unchecked")
  private <T> T transactional(Class<T> type, T target) {
    var factory = new ProxyFactory(target);
    factory.setProxyTargetClass(!type.isInterface());
    factory.addAdvice(
        new TransactionInterceptor(transactions, new AnnotationTransactionAttributeSource()));
    return (T) factory.getProxy();
  }
}
