package org.simplepoint.plugin.portal.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels;
import org.simplepoint.plugin.portal.api.PortalModels.ActivePortalBundleView;
import org.simplepoint.plugin.portal.api.PortalModels.AudienceScope;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.CreatePortalCommand;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudience;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDefinitionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalLayoutConfig;
import org.simplepoint.plugin.portal.api.PortalModels.PortalNavDirectoryView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalNavPlacementItem;
import org.simplepoint.plugin.portal.api.PortalModels.PortalNavigationView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPersonalOverlayView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalStatus;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.SavePersonalOverlayCommand;
import org.simplepoint.plugin.portal.api.PortalModels.SavePortalNavigationCommand;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetLayoutSpec;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetMobileSpec;
import org.simplepoint.plugin.portal.api.PortalWidgetContributor;
import org.simplepoint.plugin.portal.api.entity.PortalDefinitionEntity;
import org.simplepoint.plugin.portal.api.entity.PortalNavDirectoryEntity;
import org.simplepoint.plugin.portal.api.entity.PortalNavStateEntity;
import org.simplepoint.plugin.portal.api.entity.PortalPersonalOverlayEntity;
import org.simplepoint.plugin.portal.api.entity.PortalRevisionEntity;
import org.simplepoint.plugin.portal.api.entity.PortalUserPreferenceEntity;
import org.simplepoint.plugin.portal.repository.PortalRepository;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedNavigationCommand;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedTenantResourceCommand;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedTenantResourceView;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.ManagedTenantResourceService;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;

class PortalServiceImplTest {

  private static final String TENANT_ID = "tenant-nebula";
  private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

  private PortalRepository repository;
  private ContactsDirectory directory;
  private ManagedTenantResourceService managedResources;
  private Map<String, PortalDefinitionEntity> definitions;
  private Map<String, PortalPersonalOverlayEntity> overlays;
  private Map<String, PortalUserPreferenceEntity> preferences;
  private List<PortalRevisionEntity> revisions;
  private Map<String, List<PortalNavDirectoryEntity>> navDirectories;
  private Map<String, PortalNavStateEntity> navStates;
  private PortalServiceImpl service;
  private MockedStatic<AuthorizationContextHolder> holderMock;

  @BeforeEach
  void setUp() {
    repository = mock(PortalRepository.class);
    directory = mock(ContactsDirectory.class);
    managedResources = mock(ManagedTenantResourceService.class);
    definitions = new LinkedHashMap<>();
    overlays = new LinkedHashMap<>();
    preferences = new LinkedHashMap<>();
    revisions = new ArrayList<>();
    navDirectories = new LinkedHashMap<>();
    navStates = new LinkedHashMap<>();

    when(repository.findDefinitionsByTenant(any()))
        .thenAnswer(
            inv -> {
              String tid = inv.getArgument(0);
              return definitions.values().stream()
                  .filter(e -> tid.equals(e.getTenantId()) && e.getDeletedAt() == null)
                  .toList();
            });
    when(repository.findDefinitionsByTenantAndScope(any(), any()))
        .thenAnswer(
            inv -> {
              String tid = inv.getArgument(0);
              String scope = inv.getArgument(1);
              return definitions.values().stream()
                  .filter(
                      e ->
                          tid.equals(e.getTenantId())
                              && scope.equalsIgnoreCase(e.getScopeType())
                              && e.getDeletedAt() == null)
                  .toList();
            });
    when(repository.findPublishedDefinitionsByTenantAndScope(any(), any()))
        .thenAnswer(
            inv -> {
              String tid = inv.getArgument(0);
              String scope = inv.getArgument(1);
              return definitions.values().stream()
                  .filter(
                      e ->
                          tid.equals(e.getTenantId())
                              && scope.equalsIgnoreCase(e.getScopeType())
                              && "PUBLISHED".equals(e.getStatus())
                              && e.getDeletedAt() == null)
                  .toList();
            });
    when(repository.findPublishedDefinitionsByTenant(any()))
        .thenAnswer(
            inv -> {
              String tid = inv.getArgument(0);
              return definitions.values().stream()
                  .filter(
                      e ->
                          tid.equals(e.getTenantId())
                              && "PUBLISHED".equals(e.getStatus())
                              && e.getDeletedAt() == null)
                  .toList();
            });
    when(repository.findDefinition(any(), any()))
        .thenAnswer(
            inv -> {
              String tid = inv.getArgument(0);
              String id = inv.getArgument(1);
              PortalDefinitionEntity entity = definitions.get(id);
              return entity != null && tid.equals(entity.getTenantId()) && entity.getDeletedAt() == null
                  ? Optional.of(entity)
                  : Optional.empty();
            });
    when(repository.findDefinitionByCode(any(), any()))
        .thenAnswer(
            inv -> {
              String tid = inv.getArgument(0);
              String code = inv.getArgument(1);
              return definitions.values().stream()
                  .filter(
                      e ->
                          tid.equals(e.getTenantId())
                              && e.getDeletedAt() == null
                              && e.getCode().equalsIgnoreCase(code))
                  .findFirst();
            });
    when(repository.countDefinitionsByTenant(any()))
        .thenAnswer(
            inv -> {
              String tid = inv.getArgument(0);
              return definitions.values().stream()
                  .filter(e -> tid.equals(e.getTenantId()) && e.getDeletedAt() == null)
                  .count();
            });
    when(repository.saveDefinition(any()))
        .thenAnswer(
            inv -> {
              PortalDefinitionEntity entity = inv.getArgument(0);
              entity.setVersion(entity.getVersion() == null ? 0L : entity.getVersion() + 1L);
              definitions.put(entity.getId(), entity);
              return entity;
            });
    when(repository.findNavDirectories(any()))
        .thenAnswer(inv -> navDirectories.getOrDefault(inv.getArgument(0), List.of()));
    when(repository.replaceNavDirectories(any(), any()))
        .thenAnswer(
            inv -> {
              String tid = inv.getArgument(0);
              List<PortalNavDirectoryEntity> dirs = inv.getArgument(1);
              navDirectories.put(tid, new ArrayList<>(dirs));
              return dirs;
            });
    when(repository.findNavState(any()))
        .thenAnswer(inv -> Optional.ofNullable(navStates.get(inv.getArgument(0))));
    when(repository.saveNavState(any()))
        .thenAnswer(
            inv -> {
              PortalNavStateEntity s = inv.getArgument(0);
              navStates.put(s.getTenantId(), s);
              return s;
            });

    when(managedResources.prepare(any()))
        .thenAnswer(
            inv -> {
              ManagedTenantResourceCommand cmd = inv.getArgument(0);
              return new ManagedTenantResourceView(
                  "res-" + cmd.managedKey(),
                  cmd.tenantId(),
                  "portal",
                  cmd.managedKey(),
                  cmd.resourceCode(),
                  cmd.name(),
                  cmd.type(),
                  null,
                  cmd.path(),
                  "common/portal/PortalView",
                  "item",
                  false,
                  true,
                  NOW);
            });
    when(managedResources.activate(any(), any()))
        .thenAnswer(
            inv ->
                new ManagedTenantResourceView(
                    "res-" + inv.getArgument(1),
                    inv.getArgument(0),
                    "portal",
                    inv.getArgument(1),
                    "portal.nav.root",
                    "企业门户",
                    org.simplepoint.security.entity.ResourceType.GROUP,
                    null,
                    null,
                    null,
                    "submenu",
                    true,
                    false,
                    NOW));
    when(managedResources.activateGeneration(any(), any(), any(Long.class)))
        .thenAnswer(
            inv -> {
              String tenantId = inv.getArgument(0);
              String key = inv.getArgument(1);
              String portalId = key.startsWith("portal:") ? key.substring("portal:".length()) : key;
              String code =
                  "portal.page."
                      + java.util.UUID.nameUUIDFromBytes(portalId.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                          .toString()
                          .replace("-", "");
              return new ManagedTenantResourceView(
                  "res-" + portalId,
                  tenantId,
                  "portal",
                  key,
                  code,
                  "Portal",
                  org.simplepoint.security.entity.ResourceType.PAGE,
                  null,
                  "/portal/view/" + portalId,
                  "common/portal/PortalView",
                  "item",
                  true,
                  true,
                  NOW);
            });
    when(managedResources.applyNavigation(any()))
        .thenAnswer(inv -> ((ManagedNavigationCommand) inv.getArgument(0)).revision());

    when(repository.findOverlay(any(), any(), any()))
        .thenAnswer(
            inv ->
                Optional.ofNullable(
                    overlays.get(inv.getArgument(0) + "|" + inv.getArgument(1) + "|" + inv.getArgument(2))));
    when(repository.saveOverlay(any()))
        .thenAnswer(
            inv -> {
              PortalPersonalOverlayEntity e = inv.getArgument(0);
              e.setVersion(e.getVersion() == null ? 0L : e.getVersion() + 1L);
              overlays.put(e.getWorkspace() + "|" + e.getUserId() + "|" + e.getPortalId(), e);
              return e;
            });
    when(repository.deleteOverlay(any(), any(), any()))
        .thenAnswer(
            inv ->
                overlays.remove(
                            inv.getArgument(0) + "|" + inv.getArgument(1) + "|" + inv.getArgument(2))
                        != null
                    ? 1
                    : 0);

    when(repository.findUserPreference(any(), any()))
        .thenAnswer(
            inv -> Optional.ofNullable(preferences.get(inv.getArgument(0) + "|" + inv.getArgument(1))));
    when(repository.saveUserPreference(any()))
        .thenAnswer(
            inv -> {
              PortalUserPreferenceEntity p = inv.getArgument(0);
              preferences.put(p.getWorkspace() + "|" + p.getUserId(), p);
              return p;
            });

    when(repository.saveRevision(any()))
        .thenAnswer(
            inv -> {
              PortalRevisionEntity r = inv.getArgument(0);
              revisions.add(r);
              return r;
            });
    when(repository.findRevisions(eq(TENANT_ID), any()))
        .thenAnswer(
            inv -> {
              String pid = inv.getArgument(1);
              return revisions.stream()
                  .filter(r -> pid.equals(r.getPortalId()))
                  .sorted((a, b) -> Integer.compare(b.getRevisionNumber(), a.getRevisionNumber()))
                  .toList();
            });
    when(repository.findRevision(eq(TENANT_ID), any(), any()))
        .thenAnswer(
            inv -> {
              String pid = inv.getArgument(1);
              String rid = inv.getArgument(2);
              return revisions.stream()
                  .filter(r -> pid.equals(r.getPortalId()) && rid.equals(r.getId()))
                  .findFirst();
            });

    when(directory.findTenant(TENANT_ID))
        .thenReturn(Optional.of(new TenantSummary(TENANT_ID, "Nebula Tech", "ORGANIZATION", null, "owner-1")));
    when(directory.listEnabledOrganizations(TENANT_ID))
        .thenReturn(
            List.of(
                new OrganizationNode("org-hq", "HQ", "HQ", null, "COMPANY", null, 1, null, 2),
                new OrganizationNode("org-sales", "Sales Center", "SALES", "org-hq", "DEPT", null, 2, null, 3),
                new OrganizationNode("org-sales-east", "East China Sales", "SALES_E", "org-sales", "TEAM", null, 3, null, 4)));

    PortalWidgetContributor customPlugin =
        () ->
            List.of(
                new PortalWidgetDefinition(
                    "custom.erp-kpi",
                    "1",
                    WidgetCategory.EXTENSION,
                    "ERP 定制指标",
                    new LocalizedText("ERP 定制指标", "zh-CN", Map.of("zh-CN", "ERP 定制指标", "en-US", "Custom ERP KPI")),
                    "第三方扩展组件",
                    null,
                    "ApiOutlined",
                    new WidgetLayoutSpec(8, 200, 0),
                    new WidgetMobileSpec(true, 0, MobileDisplayMode.COMPACT),
                    Map.of(),
                    Map.of(),
                    List.of(),
                    "erp/PortalWidgets/Kpi",
                    List.of(ClientType.WEB, ClientType.MOBILE),
                    true,
                    true,
                    false));

    service =
        new PortalServiceImpl(
            repository,
            directory,
            List.of(new BuiltinPortalWidgetContributor(), customPlugin),
            JsonMapper.builder().findAndAddModules().build(),
            Clock.fixed(NOW, ZoneOffset.UTC));
    holderMock = mockStatic(AuthorizationContextHolder.class);
  }

  @AfterEach
  void tearDown() {
    if (holderMock != null) {
      holderMock.close();
    }
    SecurityContextHolder.clearContext();
  }

  private void setActor(
      final String userId,
      final AuthorizationActorRole actorRole,
      final List<String> roles,
      final Set<String> resources,
      final String orgId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setActorRole(actorRole);
    ctx.setIsAdministrator(false);
    ctx.setRoles(roles);
    ctx.setResources(resources);
    ctx.setAttributes(Map.of("X-Tenant-Id", TENANT_ID));
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
    when(directory.findActiveMember(TENANT_ID, userId))
        .thenReturn(
            Optional.of(
                new MemberSnapshot(
                    userId, userId, userId, null, userId + "@nebula.test", null, orgId, "Dept", "EMPLOYEE")));
  }

  @Test
  void matchesAudienceByRoleDepartmentAndSubDepartmentOrderedByPriorityDesc() {
    setActor("owner-1", AuthorizationActorRole.TENANT_OWNER, List.of("Owner"), Set.of("portal.manage", "app.analytics.view"), "org-hq");

    PortalDefinitionView defaultPortal =
        service.createDefinition(
            new CreatePortalCommand(
                "portal_default",
                "全员默认门户",
                null,
                null,
                null,
                "HomeOutlined",
                10,
                PortalAudience.all(),
                sampleDoc("w_welcome", "platform.welcome", true, "w_overview", "personal.overview", false),
                true));
    service.publishDefinition(defaultPortal.id());

    PortalDefinitionView salesDeptPortal =
        service.createDefinition(
            new CreatePortalCommand(
                "portal_sales",
                "营销中心门户",
                null,
                null,
                null,
                "FundOutlined",
                80,
                new PortalAudience(AudienceScope.TARGETED, List.of(), List.of("org-sales"), true),
                sampleDoc("w_welcome", "platform.welcome", true, "w_analytics", "analytics.dashboard", false),
                true));
    service.publishDefinition(salesDeptPortal.id());

    PortalDefinitionView execPortal =
        service.createDefinition(
            new CreatePortalCommand(
                "portal_exec",
                "高管经营门户",
                null,
                null,
                null,
                "DashboardOutlined",
                100,
                new PortalAudience(AudienceScope.TARGETED, List.of("Sales_director"), List.of(), true),
                sampleDoc("w_welcome", "platform.welcome", true, "w_overview", "personal.overview", false),
                true));
    service.publishDefinition(execPortal.id());

    // Sales director in East China Sales matches ALL THREE: exec (100) > sales (80) > default (10)
    setActor(
        "sales-dir",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Sales_director"),
        Set.of("app.analytics.view", "portal.runtime.switch", "portal.runtime.customize", "portal.runtime.reset"),
        "org-sales-east");
    ActivePortalBundleView bundle = service.activePortal(ClientType.WEB, null);
    assertFalse(bundle.fallback());
    assertEquals("portal_exec", bundle.activePortal().code());
    assertEquals(
        List.of("portal_exec", "portal_sales", "portal_default"),
        bundle.availablePortals().stream().map(PortalModels.PortalSwitchOptionView::code).toList());

    // Switch preferred portal to portal_sales and confirm persistence
    ActivePortalBundleView switched = service.savePreferredPortal(ClientType.WEB, salesDeptPortal.id());
    assertEquals("portal_sales", switched.activePortal().code());
    ActivePortalBundleView reloaded = service.activePortal(ClientType.WEB, null);
    assertEquals("portal_sales", reloaded.activePortal().code());

    // Regular sales rep without analytics authority matches portal_sales + portal_default,
    // and Fail-Closed strips analytics.dashboard!
    setActor(
        "sales-rep",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Sales_rep"),
        Set.of("portal.runtime.switch"),
        "org-sales-east");
    ActivePortalBundleView repBundle = service.activePortal(ClientType.WEB, null);
    assertEquals("portal_sales", repBundle.activePortal().code());
    assertEquals(
        List.of("portal_sales", "portal_default"),
        repBundle.availablePortals().stream().map(PortalModels.PortalSwitchOptionView::code).toList());
    assertTrue(
        repBundle.effectiveDocument().widgets().stream()
            .noneMatch(w -> "analytics.dashboard".equals(w.widgetType())),
        "Fail-Closed must strip analytics.dashboard when actor lacks app.analytics.view");

    // Unauthorized switch attempt to execPortal must fail with 403
    PortalException denied =
        assertThrows(
            PortalException.class,
            () -> service.savePreferredPortal(ClientType.WEB, execPortal.id()));
    assertEquals(403, denied.httpStatus());
    assertEquals("portal.error.switchForbidden", denied.messageKey());
  }

  @Test
  void personalOverlayCannotHideOrResizeLockedWidgetsAndPreservesCrossClientTweaks() {
    setActor("owner-1", AuthorizationActorRole.TENANT_OWNER, List.of("Owner"), Set.of("portal.manage"), "org-hq");
    PortalDefinitionView portal =
        service.createDefinition(
            new CreatePortalCommand(
                "portal_main",
                "主门户",
                null,
                null,
                null,
                null,
                50,
                PortalAudience.all(),
                sampleDoc("w_locked_banner", "platform.welcome", true, "w_unlocked_tasks", "personal.overview", false),
                true));
    service.publishDefinition(portal.id());

    setActor(
        "emp-1",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Employee"),
        Set.of("portal.runtime.customize", "portal.runtime.reset"),
        "org-hq");
    PortalPersonalOverlayView saved =
        service.savePersonalOverlay(
            portal.id(),
            new SavePersonalOverlayCommand(
                List.of("w_locked_banner", "w_unlocked_tasks"),
                List.of("w_unlocked_tasks", "w_locked_banner"),
                Map.of("w_locked_banner", 8, "w_unlocked_tasks", 24),
                List.of("w_locked_banner"),
                List.of("w_locked_banner", "w_unlocked_tasks"),
                null));

    // Locked widget must be stripped from hidden and spans!
    assertEquals(List.of("w_unlocked_tasks"), saved.hiddenInstanceIds());
    assertEquals(Map.of("w_unlocked_tasks", 24), saved.widgetSpans());
    assertEquals(List.of(), saved.mobileHiddenInstanceIds());

    ActivePortalBundleView active = service.activePortal(ClientType.WEB, null);
    assertEquals(1, active.effectiveDocument().widgets().size());
    assertEquals("w_locked_banner", active.effectiveDocument().widgets().get(0).instanceId());
    assertEquals(24, active.effectiveDocument().widgets().get(0).layout().span());

    // Mobile-only partial update preserves desktop hidden list
    PortalPersonalOverlayView mobileUpdate =
        service.savePersonalOverlay(
            portal.id(),
            new SavePersonalOverlayCommand(
                null, null, null, List.of("w_unlocked_tasks"), List.of("w_locked_banner"), null));
    assertEquals(List.of("w_unlocked_tasks"), mobileUpdate.hiddenInstanceIds());
    assertEquals(List.of("w_unlocked_tasks"), mobileUpdate.mobileHiddenInstanceIds());

    // Reset restores both widgets
    service.resetPersonalOverlay(portal.id());
    verify(repository).deleteOverlay("TENANT:" + TENANT_ID, "emp-1", portal.id());
    ActivePortalBundleView restored = service.activePortal(ClientType.WEB, null);
    assertEquals(2, restored.effectiveDocument().widgets().size());
  }

  @Test
  void rejectsUnsafeMarkdownAndUnsafeQuickLinkUrlsAndSupportsPluginWidgetCatalog() {
    setActor("owner-1", AuthorizationActorRole.TENANT_OWNER, List.of("Owner"), Set.of("portal.manage"), "org-hq");

    // Verify plugin SPI widget is registered in catalog
    assertTrue(
        service.widgetCatalog().stream().anyMatch(w -> "custom.erp-kpi".equals(w.widgetType())));

    PortalDocument unsafeMd =
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                new PortalWidgetInstance(
                    "w_md",
                    "content.markdown",
                    "1",
                    "公告",
                    null,
                    null,
                    null,
                    new WidgetLayoutSpec(12, 200, 0),
                    WidgetMobileSpec.defaults(0),
                    false,
                    Map.of("content", "Hello <script>alert(1)</script>"))));

    PortalException mdErr =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "bad_md", "不安全公告", null, null, null, null, 50, PortalAudience.all(), unsafeMd, true)));
    assertEquals("portal.error.markdownUnsafe", mdErr.messageKey());

    PortalDocument unsafeLink =
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                new PortalWidgetInstance(
                    "w_links",
                    "platform.quick-links",
                    "1",
                    "链接",
                    null,
                    null,
                    null,
                    new WidgetLayoutSpec(12, 180, 0),
                    WidgetMobileSpec.defaults(0),
                    false,
                    Map.of("items", List.of(Map.of("title", "XSS", "url", "javascript:alert(1)"))))));

    PortalException linkErr =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "bad_link", "不安全链接", null, null, null, null, 50, PortalAudience.all(), unsafeLink, true)));
    assertEquals("portal.error.unsafeUrl", linkErr.messageKey());
  }

  @Test
  void returnsPlatformFallbackPortalWhenNoPublishedPortalMatches() {
    setActor("emp-2", AuthorizationActorRole.TENANT_MEMBER, List.of("Employee"), Set.of(), "org-hq");
    ActivePortalBundleView bundle = service.activePortal(ClientType.WEB, null);
    assertTrue(bundle.fallback());
    assertEquals(PortalModels.FALLBACK_PORTAL_ID, bundle.activePortal().id());
    assertFalse(bundle.effectiveDocument().widgets().isEmpty());
    assertNotNull(bundle.personalOverlay());
  }

  @Test
  void supportsV2WidgetVisibilityScheduleRevisionsRollbackPreviewTemplatesAndSecurityValidation() {
    setActor("owner-1", AuthorizationActorRole.TENANT_OWNER, List.of("Owner"), Set.of("portal.manage"), "org-hq");

    // 1. Catalog exposes all 23 built-in widgets + 1 plugin SPI widget = 24
    assertTrue(service.widgetCatalog().size() >= 24);
    assertTrue(service.widgetCatalog().stream().anyMatch(w -> "workflow.approval-center".equals(w.widgetType())));
    assertTrue(service.widgetCatalog().stream().anyMatch(w -> "app.form-quick-create".equals(w.widgetType())));
    assertTrue(service.widgetCatalog().stream().anyMatch(w -> "app.metric-card".equals(w.widgetType())));
    assertTrue(service.widgetCatalog().stream().anyMatch(w -> "layout.tabs".equals(w.widgetType())));
    assertTrue(service.widgetCatalog().stream().anyMatch(w -> "ai.assistant-entry".equals(w.widgetType())));
    assertTrue(service.widgetCatalog().stream().anyMatch(w -> "content.banner-carousel".equals(w.widgetType())));
    assertTrue(service.widgetCatalog().stream().anyMatch(w -> "extension.trusted-embed".equals(w.widgetType())));
    assertEquals(5, service.templates().size());

    // 2. Reject nested layout.tabs
    PortalDocument nestedTabs =
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                new PortalWidgetInstance(
                    "w_tabs",
                    "layout.tabs",
                    "1",
                    "多页签",
                    null,
                    null,
                    null,
                    new WidgetLayoutSpec(24, 320, 0),
                    WidgetMobileSpec.defaults(0),
                    false,
                    Map.of("tabs", List.of(Map.of("tabId", "t1", "title", "嵌套", "widgetType", "layout.tabs", "config", Map.of()))))));
    PortalException nestErr =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "bad_tabs", "嵌套容器", null, null, null, null, 50, PortalAudience.all(), nestedTabs, true)));
    assertEquals("portal.error.tabsNestingForbidden", nestErr.messageKey());

    // 3. Reject non-HTTPS or non-allowlisted extension.trusted-embed
    PortalDocument badEmbed =
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                new PortalWidgetInstance(
                    "w_embed",
                    "extension.trusted-embed",
                    "1",
                    "外部BI",
                    null,
                    null,
                    null,
                    new WidgetLayoutSpec(12, 360, 0),
                    WidgetMobileSpec.defaults(0),
                    false,
                    Map.of("url", "https://evil.example.com/bi", "allowedHosts", List.of("bi.nebula.internal")))));
    PortalException embedErr =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "bad_embed", "非法嵌入", null, null, null, null, 50, PortalAudience.all(), badEmbed, true)));
    assertEquals("portal.error.embedHostNotAllowed", embedErr.messageKey());

    // 4. Widget-level visibility + revisions + rollback + perspective preview
    PortalDocument v1Doc =
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                new PortalWidgetInstance(
                    "w_welcome",
                    "platform.welcome",
                    "1",
                    "欢迎",
                    null,
                    null,
                    null,
                    new WidgetLayoutSpec(24, 108, 0),
                    WidgetMobileSpec.defaults(0),
                    true,
                    Map.of("showSearch", true),
                    null,
                    null),
                new PortalWidgetInstance(
                    "w_sales_only",
                    "workflow.approval-center",
                    "1",
                    "销售审批",
                    null,
                    null,
                    null,
                    new WidgetLayoutSpec(12, 320, 1),
                    WidgetMobileSpec.defaults(1),
                    false,
                    Map.of("defaultTab", "pending", "limit", 6, "allowQuickActions", true),
                    new PortalModels.PortalWidgetVisibility(List.of("Sales_director"), List.of(), true, null, null),
                    60)));

    PortalDefinitionView created =
        service.createDefinition(
            new CreatePortalCommand(
                "portal_v2",
                "V2 协同门户",
                null,
                null,
                null,
                "AppstoreOutlined",
                70,
                PortalAudience.all(),
                v1Doc,
                true,
                Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2027-01-01T00:00:00Z")));
    PortalDefinitionView pub1 = service.publishDefinition(created.id(), "首次发布 V1");
    assertEquals(1, pub1.publishedVersion());

    // Publish v2 with updated title
    PortalDocument v2Doc =
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(v1Doc.widgets().get(0)));
    service.updateDefinition(
        created.id(),
        new PortalModels.UpdatePortalCommand(
            null, null, null, null, null, null, 75, null, v2Doc, null, pub1.version()));
    PortalDefinitionView pub2 = service.publishDefinition(created.id(), "精简为单区块 V2");
    assertEquals(2, pub2.publishedVersion());

    List<PortalModels.PortalRevisionView> history = service.listRevisions(created.id());
    assertEquals(2, history.size());
    assertEquals(2, history.get(0).revisionNumber());
    assertEquals(1, history.get(1).revisionNumber());

    // Rollback to v1 and publish immediately -> creates v3 matching v1's 2 widgets!
    PortalDefinitionView rolledBack = service.rollbackRevision(created.id(), history.get(1).id(), true);
    assertEquals(3, rolledBack.publishedVersion());
    assertEquals(2, rolledBack.publishedDocument().widgets().size());

    // Perspective preview: Employee role should NOT see w_sales_only; Sales_director SHOULD see it
    PortalModels.PortalPreviewResultView empPreview =
        service.previewDefinition(
            created.id(), new PortalModels.PortalPreviewCommand(List.of("Employee"), "org-hq", ClientType.WEB, false));
    assertTrue(empPreview.portalEligible());
    assertEquals(1, empPreview.resolvedDocument().widgets().size());

    PortalModels.PortalPreviewResultView dirPreview =
        service.previewDefinition(
            created.id(),
            new PortalModels.PortalPreviewCommand(List.of("Sales_director"), "org-sales", ClientType.WEB, false));
    assertTrue(dirPreview.portalEligible());
    assertEquals(2, dirPreview.resolvedDocument().widgets().size());

    // Runtime check for actual employee: widget-level visibility strips w_sales_only!
    setActor("emp-3", AuthorizationActorRole.TENANT_MEMBER, List.of("Employee"), Set.of(), "org-hq");
    ActivePortalBundleView empLive = service.activePortal(ClientType.WEB, created.id());
    assertEquals(1, empLive.effectiveDocument().widgets().size());
  }

  @Test
  void systemAndPlatformScopesIsolatePortalsWidgetsAndTemplates() {
    setScopedActor("sys-admin", AuthorizationScopeType.SYSTEM, AuthorizationActorRole.SYSTEM_ADMIN, true, Set.of("portal.manage"));
    // SYSTEM catalog must exclude tenant-only widgets like app.form-list and attendance.quick-punch
    List<PortalWidgetDefinition> sysCatalog = service.widgetCatalog();
    assertTrue(sysCatalog.stream().anyMatch(w -> "ops.admin-health".equals(w.widgetType())));
    assertTrue(sysCatalog.stream().noneMatch(w -> "app.form-list".equals(w.widgetType())));
    assertTrue(sysCatalog.stream().noneMatch(w -> "attendance.quick-punch".equals(w.widgetType())));
    assertTrue(service.templates().stream().allMatch(t -> "SYSTEM".equals(t.scopeType())));

    // Attempting to save a tenant-only widget inside SYSTEM portal must fail with PORTAL_WIDGET_SCOPE_UNSUPPORTED
    PortalDocument illegalSystemDoc = sampleDoc("w1", "platform.welcome", true, "w2", "app.form-list", false);
    PortalException scopeErr =
        assertThrows(
            PortalException.class,
            () ->
                service.createDefinition(
                    new CreatePortalCommand(
                        "sys_illegal", "非法系统门户", null, null, null, null, 50, PortalAudience.all(), illegalSystemDoc, true)));
    assertEquals("portal.error.widgetScopeUnsupported", scopeErr.messageKey());

    // Valid SYSTEM portal publishes cleanly and is visible ONLY in SYSTEM scope (not PLATFORM)
    PortalDocument validSystemDoc = sampleDoc("w1", "platform.welcome", true, "w2", "ops.admin-health", false);
    PortalDefinitionView sysPortal =
        service.createDefinition(
            new CreatePortalCommand(
                "sys_ops", "系统运维门户", null, null, null, "ControlOutlined", 100, PortalAudience.all(), validSystemDoc, true));
    service.publishDefinition(sysPortal.id());
    assertEquals("SYSTEM", sysPortal.scopeType());
    assertEquals("sys_ops", service.activePortal(ClientType.WEB, null).activePortal().code());

    // Switching to PLATFORM must NOT see SYSTEM portals and gets PLATFORM templates/fallback
    setScopedActor("plat-admin", AuthorizationScopeType.PLATFORM, AuthorizationActorRole.PLATFORM_ADMIN, true, Set.of("portal.manage"));
    assertTrue(service.templates().stream().allMatch(t -> "PLATFORM".equals(t.scopeType())));
    assertTrue(service.activePortal(ClientType.WEB, null).fallback());
    assertTrue(service.listDefinitions(null, null, 0, 50).content().isEmpty());
  }

  @Test
  void enforcesGranularPortalManageAndRuntimePermissions() {
    setActor("owner-1", AuthorizationActorRole.TENANT_OWNER, List.of("Owner"), Set.of("portal.manage"), "org-hq");
    PortalDefinitionView portal =
        service.createDefinition(
            new CreatePortalCommand(
                "portal_perm", "权限测试门户", null, null, null, null, 60, PortalAudience.all(),
                sampleDoc("w1", "platform.welcome", true, "w2", "personal.overview", false), true));
    service.publishDefinition(portal.id());

    // Role with ONLY portal.manage.view + portal.manage.edit CANNOT publish or delete!
    setActor(
        "editor-1",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Editor"),
        Set.of("portal.manage.view", "portal.manage.edit"),
        "org-hq");
    assertEquals(1, service.listDefinitions(null, null, 0, 50).content().size());
    assertThrows(AccessDeniedException.class, () -> service.publishDefinition(portal.id()));
    assertThrows(AccessDeniedException.class, () -> service.deleteDefinition(portal.id()));
    assertFalse(service.capabilities().managePublish());
    assertTrue(service.capabilities().manageEdit());

    // Employee without portal.runtime.switch / customize / reset gets 403 on mutations and canCustomize=false
    setActor("restricted-emp", AuthorizationActorRole.TENANT_MEMBER, List.of("Guest"), Set.of("portal.runtime.view"), "org-hq");
    ActivePortalBundleView restricted = service.activePortal(ClientType.WEB, null);
    assertFalse(restricted.canCustomize());
    assertFalse(restricted.capabilities().runtimeSwitch());
    assertThrows(PortalException.class, () -> service.savePreferredPortal(ClientType.WEB, portal.id()));
    assertThrows(
        PortalException.class,
        () -> service.savePersonalOverlay(portal.id(), new SavePersonalOverlayCommand(List.of("w2"), null, null, null, null, null)));
    assertThrows(PortalException.class, () -> service.resetPersonalOverlay(portal.id()));
  }

  @Test
  void publishesManagedResourceOfflinesOnArchiveAndSyncsCustomNavigation() {
    PortalServiceImpl managedService =
        new PortalServiceImpl(
            repository,
            directory,
            managedResources,
            List.of(new BuiltinPortalWidgetContributor()),
            JsonMapper.builder().findAndAddModules().build(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    setActor("owner-1", AuthorizationActorRole.TENANT_OWNER, List.of("Owner"), Set.of("portal.manage"), "org-hq");
    PortalDefinitionView created =
        managedService.createDefinition(
            new CreatePortalCommand(
                "portal_rbac_3a",
                "财务专属门户",
                null,
                null,
                null,
                "AccountBookOutlined",
                90,
                new PortalAudience(AudienceScope.TARGETED, List.of(), List.of(), true),
                sampleDoc("w1", "platform.welcome", true, "w2", "personal.overview", false),
                true,
                null,
                null,
                false,
                null));
    PortalDefinitionView published = managedService.publishDefinition(created.id());
    assertNotNull(published.resourceCode());
    assertTrue(published.resourceCode().startsWith("portal.page."));
    verify(managedResources).activateGeneration(eq(TENANT_ID), eq("portal:" + created.id()), eq(1L));

    // 3A: Employee WITHOUT the portal's RBAC resource code is denied standalone view
    setActor("emp-no-grant", AuthorizationActorRole.TENANT_MEMBER, List.of("Employee"), Set.of("portal.runtime.view"), "org-hq");
    PortalException forbidden =
        assertThrows(PortalException.class, () -> managedService.viewPortal(ClientType.WEB, created.id()));
    assertEquals(403, forbidden.httpStatus());

    // 3A: Employee WITH the portal's RBAC resource code succeeds on standalone view (even though showInHomeSwitcher=false!)
    setActor(
        "emp-granted",
        AuthorizationActorRole.TENANT_MEMBER,
        List.of("Finance"),
        Set.of("portal.runtime.view", published.resourceCode()),
        "org-hq");
    ActivePortalBundleView standalone = managedService.viewPortal(ClientType.WEB, created.id());
    assertEquals(created.id(), standalone.activePortal().id());
    assertTrue(managedService.activePortal(ClientType.WEB, null).fallback());

    // Custom portal directory navigation syncs cleanly via ManagedTenantResourceService.applyNavigation
    setActor("owner-1", AuthorizationActorRole.TENANT_OWNER, List.of("Owner"), Set.of("portal.manage"), "org-hq");
    PortalNavigationView nav =
        managedService.saveNavigation(
            new SavePortalNavigationCommand(
                "企业门户中心",
                null,
                "LayoutOutlined",
                null,
                List.of(new PortalNavDirectoryView("dir-fin", null, "finance_portals", "财务门户组", null, "FolderOutlined", 10)),
                List.of(new PortalNavPlacementItem(created.id(), "dir-fin", 1))));
    assertEquals(1L, nav.navigationRevision());
    assertEquals(1, nav.directories().size());
    verify(managedResources).applyNavigation(any(ManagedNavigationCommand.class));

    // Archiving formally offlines the managed resource and revokes grants under generation fence
    managedService.archiveDefinition(created.id());
    verify(managedResources).offlineGeneration(eq(TENANT_ID), eq("portal:" + created.id()), eq(1L));
  }

  private void setScopedActor(
      final String userId,
      final AuthorizationScopeType scopeType,
      final AuthorizationActorRole actorRole,
      final boolean isAdmin,
      final Set<String> resources) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(scopeType);
    ctx.setActorRole(actorRole);
    ctx.setIsAdministrator(isAdmin);
    ctx.setRoles(List.of());
    ctx.setResources(resources);
    ctx.setAttributes(
        scopeType == AuthorizationScopeType.TENANT ? Map.of("X-Tenant-Id", TENANT_ID) : Map.of());
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
  }

  private static PortalDocument sampleDoc(
      final String id1,
      final String type1,
      final boolean locked1,
      final String id2,
      final String type2,
      final boolean locked2) {
    Map<String, Object> cfg2 =
        "analytics.dashboard".equals(type2) ? Map.of("dashboardId", "dash-1") : Map.of();
    return new PortalDocument(
        PortalModels.CONTRACT_VERSION,
        PortalLayoutConfig.defaults(),
        List.of(
            new PortalWidgetInstance(
                id1,
                type1,
                "1",
                "Banner",
                null,
                null,
                null,
                new WidgetLayoutSpec(24, 104, 0),
                WidgetMobileSpec.defaults(0),
                locked1,
                Map.of()),
            new PortalWidgetInstance(
                id2,
                type2,
                "1",
                "Second",
                null,
                null,
                null,
                new WidgetLayoutSpec(12, 220, 1),
                WidgetMobileSpec.defaults(1),
                locked2,
                cfg2)));
  }
}
