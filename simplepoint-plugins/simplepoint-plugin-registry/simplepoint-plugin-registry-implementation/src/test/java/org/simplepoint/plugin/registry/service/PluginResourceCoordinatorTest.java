package org.simplepoint.plugin.registry.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.permission.PermissionPageDescriptor;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedNavigationCommand;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedNavigationDirectoryPage;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedTenantResourceCommand;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedTenantResourceView;
import org.simplepoint.plugin.rbac.tenant.api.service.ManagedTenantResourceService;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionDeclaration;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginExtensionView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.RegisterLowCodeExtensionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginActionRequest;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginView;
import org.simplepoint.plugin.registry.repository.PluginCatalogRepository;
import org.simplepoint.plugin.registry.repository.PluginExtensionIndexRepository;
import org.simplepoint.plugin.registry.repository.PluginLifecycleAuditRepository;
import org.simplepoint.plugin.registry.repository.PluginTenantActivationRepository;
import org.simplepoint.plugin.registry.repository.PluginVersionRepository;
import org.simplepoint.security.entity.PermissionPolicyMode;
import org.simplepoint.security.entity.ResourceType;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Verifies unified {@code FEATURE} + {@code ACCESS_ONLY} resource registration for plugins,
 * out-of-transaction RPC execution, grant revocation on offline, and Fail-Closed extension access.
 */
class PluginResourceCoordinatorTest {

  private static AnnotationConfigApplicationContext context;
  private static PluginCatalogRepository catalogRepository;
  private static PluginVersionRepository versionRepository;
  private static PluginExtensionIndexRepository extensionRepository;
  private static PluginTenantActivationRepository activationRepository;
  private static PluginLifecycleAuditRepository auditRepository;
  private static PluginBuiltInCatalogSynchronizer builtInSynchronizer;

  private RecordingManagedResources managedResources;
  private PluginManagementServiceImpl service;

  @BeforeAll
  static void startContext() {
    context = new AnnotationConfigApplicationContext(PluginJpaTestConfiguration.class);
    catalogRepository = context.getBean(PluginCatalogRepository.class);
    versionRepository = context.getBean(PluginVersionRepository.class);
    extensionRepository = context.getBean(PluginExtensionIndexRepository.class);
    activationRepository = context.getBean(PluginTenantActivationRepository.class);
    auditRepository = context.getBean(PluginLifecycleAuditRepository.class);
    builtInSynchronizer = context.getBean(PluginBuiltInCatalogSynchronizer.class);
  }

  @AfterAll
  static void stopContext() {
    if (context != null) {
      context.close();
    }
  }

  @BeforeEach
  void setUp() {
    auditRepository.deleteAll();
    activationRepository.deleteAll();
    extensionRepository.deleteAll();
    versionRepository.deleteAll();
    catalogRepository.deleteAll();
    builtInSynchronizer.resetSyncedForTest();
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    SecurityContextHolder.clearContext();

    managedResources = new RecordingManagedResources();
    PluginResourceCoordinator coordinator =
        new PluginResourceCoordinator(
            managedResources, context.getBean(PluginJsonSupport.class));
    service =
        new PluginManagementServiceImpl(
            catalogRepository,
            versionRepository,
            extensionRepository,
            activationRepository,
            auditRepository,
            context.getBean(PluginPackageVerifier.class),
            context.getBean(PluginPackageBuilder.class),
            context.getBean(PluginEndpointSafetyGuard.class),
            context.getBean(PluginRemoteHealthChecker.class),
            context.getBean(PluginExtensionIndexSupport.class),
            context.getBean(PluginCatalogViewMapper.class),
            context.getBean(PluginTenantQuerySupport.class),
            context.getBean(PluginActorAccess.class),
            context.getBean(PluginJsonSupport.class),
            builtInSynchronizer,
            List.of(),
            coordinator,
            context.getBean(PlatformTransactionManager.class),
            context.getBean(Clock.class));
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
    SecurityContextHolder.clearContext();
  }

  @Test
  void pluginLifecycleRegistersAccessOnlyFeatureOutsideTxAndRevokesOnSuspendAndUninstall() {
    asPlatformAdmin();
    service.syncBuiltInCatalog();

    asTenantAdmin("tenant-r", "owner-r");
    TenantPluginView installed =
        service.installForTenant(
            "com.simplepoint.invoice", new TenantPluginActionRequest("开通发票插件", null));

    assertEquals("plugin.com.simplepoint.invoice", installed.resourceCode());
    assertFalse(
        managedResources.sawActiveTransaction.get(),
        "ManagedTenantResourceService RPC must never run inside a local DB transaction");
    assertTrue(
        managedResources.preparedCommands.stream()
            .anyMatch(
                cmd ->
                    "plugin:root".equals(cmd.managedKey())
                        && cmd.type() == ResourceType.GROUP
                        && cmd.permissionPolicyMode() == PermissionPolicyMode.ACCESS_ONLY));
    ManagedTenantResourceCommand pluginCmd =
        managedResources.preparedCommands.stream()
            .filter(cmd -> "plugin:com.simplepoint.invoice".equals(cmd.managedKey()))
            .findFirst()
            .orElseThrow();
    assertEquals(ResourceType.FEATURE, pluginCmd.type());
    assertEquals(PermissionPolicyMode.ACCESS_ONLY, pluginCmd.permissionPolicyMode());
    assertEquals("plugin:root", pluginCmd.parentManagedKey());
    assertEquals("plugin.com.simplepoint.invoice", pluginCmd.resourceCode());
    assertTrue(
        managedResources.preparedCommands.stream()
            .noneMatch(cmd -> cmd.type() == ResourceType.ACTION),
        "ACCESS_ONLY plugin resource must never create ACTION child resources");
    assertEquals(List.of("tenant-r|plugin:com.simplepoint.invoice|1"), managedResources.activations);

    service.suspendForTenant(
        "com.simplepoint.invoice", new TenantPluginActionRequest("暂停", null));
    assertEquals(List.of("tenant-r|plugin:com.simplepoint.invoice|1"), managedResources.offlines);

    service.resumeForTenant("com.simplepoint.invoice", new TenantPluginActionRequest("恢复", null));
    assertEquals(
        List.of(
            "tenant-r|plugin:com.simplepoint.invoice|1",
            "tenant-r|plugin:com.simplepoint.invoice|2"),
        managedResources.activations);

    service.uninstallForTenant(
        "com.simplepoint.invoice", new TenantPluginActionRequest("卸载", null));
    assertEquals(
        List.of(
            "tenant-r|plugin:com.simplepoint.invoice|1",
            "tenant-r|plugin:com.simplepoint.invoice|2"),
        managedResources.offlines);
  }

  @Test
  void extensionWithoutExplicitAuthorityFallsBackToPluginAccessOnlyResourceCode() {
    asTenantAdmin("tenant-r", "owner-r");
    TenantPluginView lowCode =
        service.registerTenantLowCodeExtension(
            new RegisterLowCodeExtensionRequest(
                "Acme 扩展包",
                null,
                "tenant.acme.widgets",
                "1.0.0",
                "自建低代码扩展包",
                null,
                "AppstoreOutlined",
                List.of(
                    new ExtensionDeclaration(
                        ExtensionType.PORTAL_WIDGET,
                        "acme.summary@1",
                        "1.0.0",
                        "Acme 摘要卡片",
                        "无细粒度操作码，直接跟随插件访问权限",
                        null,
                        null,
                        Map.of())),
                "{}",
                Boolean.TRUE));
    assertEquals("plugin.tenant.acme.widgets", lowCode.resourceCode());
    assertNotNull(managedResources.resources.get("plugin:tenant.acme.widgets"));

    // Member without plugin.tenant.acme.widgets gets Fail-Closed empty list
    asTenantMember("tenant-r", "member-1", Set.of("workspace.home"));
    assertTrue(
        service.listActiveExtensionsForCurrentTenant(ExtensionType.PORTAL_WIDGET).isEmpty());

    // Member granted the plugin's ACCESS_ONLY resource receives the extension
    asTenantMember("tenant-r", "member-1", Set.of("plugin.tenant.acme.widgets"));
    List<PluginExtensionView> visible =
        service.listActiveExtensionsForCurrentTenant(ExtensionType.PORTAL_WIDGET);
    assertEquals(1, visible.size());
    assertEquals("acme.summary@1", visible.get(0).extensionKey());
  }

  private static void asPlatformAdmin() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("platform-admin");
    ctx.setScopeType(AuthorizationScopeType.PLATFORM);
    ctx.setIsAdministrator(Boolean.TRUE);
    ctx.setAttributes(Map.of("X-User-Name", "Platform Admin"));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static void asTenantAdmin(final String tenantId, final String userId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setActorRole(AuthorizationActorRole.TENANT_OWNER);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-User-Name", userId));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static void asTenantMember(
      final String tenantId, final String userId, final Set<String> authorities) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setActorRole(AuthorizationActorRole.TENANT_MEMBER);
    ctx.setResources(authorities);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId, "X-User-Name", userId));
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);
  }

  private static final class RecordingManagedResources implements ManagedTenantResourceService {
    final List<ManagedTenantResourceCommand> preparedCommands = new ArrayList<>();
    final List<String> activations = new ArrayList<>();
    final List<String> offlines = new ArrayList<>();
    final Map<String, ManagedTenantResourceView> resources = new LinkedHashMap<>();
    final AtomicBoolean sawActiveTransaction = new AtomicBoolean(false);

    private void recordTxState() {
      if (TransactionSynchronizationManager.isActualTransactionActive()) {
        sawActiveTransaction.set(true);
      }
    }

    @Override
    public ManagedTenantResourceView prepare(final ManagedTenantResourceCommand command) {
      recordTxState();
      preparedCommands.add(command);
      ManagedTenantResourceView view =
          new ManagedTenantResourceView(
              "res-" + command.managedKey(),
              command.tenantId(),
              "plugin",
              command.managedKey(),
              command.resourceCode(),
              command.name(),
              command.type(),
              command.parentManagedKey(),
              command.path(),
              null,
              null,
              false,
              command.type() != ResourceType.GROUP,
              Instant.now());
      resources.put(command.managedKey(), view);
      return view;
    }

    @Override
    public ManagedTenantResourceView activate(final String tenantId, final String managedKey) {
      recordTxState();
      ManagedTenantResourceView existing = resources.get(managedKey);
      ManagedTenantResourceView updated =
          new ManagedTenantResourceView(
              existing.id(),
              existing.tenantId(),
              existing.owner(),
              existing.managedKey(),
              existing.resourceCode(),
              existing.name(),
              existing.type(),
              existing.parentId(),
              existing.path(),
              existing.component(),
              existing.routeKind(),
              true,
              existing.grantable(),
              Instant.now());
      resources.put(managedKey, updated);
      return updated;
    }

    @Override
    public ManagedTenantResourceView deactivate(final String tenantId, final String managedKey) {
      recordTxState();
      return resources.get(managedKey);
    }

    @Override
    public ManagedTenantResourceView offlineGeneration(
        final String tenantId, final String managedKey, final long generation) {
      recordTxState();
      offlines.add(tenantId + "|" + managedKey + "|" + generation);
      return resources.get(managedKey);
    }

    @Override
    public ManagedTenantResourceView activateGeneration(
        final String tenantId, final String managedKey, final long generation) {
      recordTxState();
      activations.add(tenantId + "|" + managedKey + "|" + generation);
      return activate(tenantId, managedKey);
    }

    @Override
    public ManagedTenantResourceView activateWithPermissions(
        final String tenantId,
        final String managedKey,
        final long generation,
        final PermissionPageDescriptor permissions) {
      throw new AssertionError("ACCESS_ONLY plugin resource must not call activateWithPermissions");
    }

    @Override
    public ManagedTenantResourceView refreshPermissions(
        final String tenantId,
        final String managedKey,
        final long generation,
        final PermissionPageDescriptor permissions) {
      throw new AssertionError("ACCESS_ONLY plugin resource must not call refreshPermissions");
    }

    @Override
    public ManagedTenantResourceView get(final String tenantId, final String managedKey) {
      recordTxState();
      return resources.get(managedKey);
    }

    @Override
    public ManagedNavigationDirectoryPage navigationDirectories(
        final String tenantId,
        final String rootKey,
        final String keyword,
        final int offset,
        final int limit) {
      return new ManagedNavigationDirectoryPage(List.of(), 0L);
    }

    @Override
    public long applyNavigation(final ManagedNavigationCommand command) {
      return command.revision();
    }

    @Override
    public boolean cancelNavigation(final ManagedNavigationCommand command) {
      return true;
    }
  }
}
