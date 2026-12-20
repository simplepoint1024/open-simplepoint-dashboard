package org.simplepoint.plugin.portal.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.mockito.MockedStatic;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.AuthorizationActorRole;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.portal.api.PortalModels;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.CreatePortalCommand;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudience;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDefinitionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalLayoutConfig;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetVisibility;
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
import org.simplepoint.security.entity.ResourceType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** Shared in-memory test harness for enterprise portal service unit tests. */
final class PortalTestHarness {

  static final String TENANT_ID = "tenant-nebula";
  static final String OTHER_TENANT_ID = "tenant-orion";
  static final Instant BASE_TIME = Instant.parse("2026-12-15T10:00:00Z");

  final PortalRepository repository;
  final ContactsDirectory directory;
  final ManagedTenantResourceService managedResources;
  final Map<String, PortalDefinitionEntity> definitions = new LinkedHashMap<>();
  final Map<String, PortalPersonalOverlayEntity> overlays = new LinkedHashMap<>();
  final Map<String, PortalUserPreferenceEntity> preferences = new LinkedHashMap<>();
  final List<PortalRevisionEntity> revisions = new ArrayList<>();
  final Map<String, List<PortalNavDirectoryEntity>> navDirectories = new LinkedHashMap<>();
  final Map<String, PortalNavStateEntity> navStates = new LinkedHashMap<>();
  final AtomicReference<Instant> currentInstant = new AtomicReference<>(BASE_TIME);

  private final PortalServiceImpl service;
  private final PortalServiceImpl unmanagedService;
  private final MockedStatic<AuthorizationContextHolder> holderMock;

  PortalTestHarness() {
    this(List.of());
  }

  PortalTestHarness(final List<PortalWidgetContributor> extraContributors) {
    this.repository = mock(PortalRepository.class);
    this.directory = mock(ContactsDirectory.class);
    this.managedResources = mock(ManagedTenantResourceService.class);
    stubRepository();
    stubManagedResources();
    stubDefaultDirectory();

    List<PortalWidgetContributor> allContributors = new ArrayList<>();
    allContributors.add(new BuiltinPortalWidgetContributor());
    allContributors.add(new InfraPortalWidgetBridgeContributor());
    allContributors.add(new AiPortalWidgetBridgeContributor());
    allContributors.add(contentWidgetsFixture());
    allContributors.add(defaultCustomPlugin());
    if (extraContributors != null) {
      allContributors.addAll(extraContributors);
    }

    Clock mutableClock =
        new Clock() {
          @Override
          public ZoneId getZone() {
            return ZoneOffset.UTC;
          }

          @Override
          public Clock withZone(final ZoneId zone) {
            return this;
          }

          @Override
          public Instant instant() {
            return currentInstant.get();
          }
        };

    this.service =
        new PortalServiceImpl(
            repository,
            directory,
            managedResources,
            allContributors,
            JsonMapper.builder().findAndAddModules().build(),
            mutableClock);
    this.unmanagedService =
        new PortalServiceImpl(
            repository,
            directory,
            allContributors,
            JsonMapper.builder().findAndAddModules().build(),
            mutableClock);
    this.holderMock = mockStatic(AuthorizationContextHolder.class);
  }

  PortalServiceImpl service() {
    return service;
  }

  PortalServiceImpl unmanagedService() {
    return unmanagedService;
  }

  void setNow(final Instant instant) {
    currentInstant.set(instant);
  }

  void close() {
    if (holderMock != null) {
      holderMock.close();
    }
    SecurityContextHolder.clearContext();
  }

  void setOwnerActor() {
    setTenantActor(
        TENANT_ID,
        "owner-1",
        AuthorizationActorRole.TENANT_OWNER,
        List.of("Owner"),
        Set.of("portal.manage", "app.analytics.view"),
        "org-hq");
  }

  void setTenantActor(
      final String userId,
      final AuthorizationActorRole actorRole,
      final List<String> roles,
      final Set<String> resources,
      final String orgId) {
    setTenantActor(TENANT_ID, userId, actorRole, roles, resources, orgId);
  }

  void setTenantActor(
      final String tenantId,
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
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId));
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
    SecurityContextHolder.clearContext();
    if (orgId != null) {
      when(directory.findActiveMember(tenantId, userId))
          .thenReturn(
              Optional.of(
                  new MemberSnapshot(
                      userId,
                      userId,
                      userId,
                      null,
                      userId + "@nebula.test",
                      null,
                      orgId,
                      "Dept",
                      "EMPLOYEE")));
    } else {
      when(directory.findActiveMember(tenantId, userId)).thenReturn(Optional.empty());
    }
  }

  void setScopedActor(
      final String userId,
      final AuthorizationScopeType scopeType,
      final AuthorizationActorRole actorRole,
      final boolean isAdmin,
      final List<String> roles,
      final Set<String> resources) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(scopeType);
    ctx.setActorRole(actorRole);
    ctx.setIsAdministrator(isAdmin);
    ctx.setRoles(roles);
    ctx.setResources(resources);
    ctx.setAttributes(
        scopeType == AuthorizationScopeType.TENANT || scopeType == AuthorizationScopeType.PERSONAL
            ? Map.of("X-Tenant-Id", TENANT_ID)
            : Map.of());
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
    SecurityContextHolder.clearContext();
  }

  void setNullContext() {
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(null);
    SecurityContextHolder.clearContext();
  }

  void setContextMissingTenantId(final String userId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId(userId);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setActorRole(AuthorizationActorRole.TENANT_MEMBER);
    ctx.setAttributes(Map.of());
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
    SecurityContextHolder.clearContext();
  }

  void setSpringSecurityAuthorities(final String... authorities) {
    TestingAuthenticationToken auth =
        new TestingAuthenticationToken("principal", "credentials", authorities);
    SecurityContextHolder.getContext().setAuthentication(auth);
  }

  PortalDefinitionView createAndPublish(
      final String code,
      final String name,
      final int priority,
      final PortalAudience audience,
      final PortalDocument document) {
    return createAndPublish(code, name, priority, audience, document, true, true, null, null);
  }

  PortalDefinitionView createAndPublish(
      final String code,
      final String name,
      final int priority,
      final PortalAudience audience,
      final PortalDocument document,
      final boolean allowUserCustomization,
      final boolean showInHomeSwitcher,
      final Instant effectiveFrom,
      final Instant effectiveTo) {
    PortalDefinitionView created =
        service.createDefinition(
            new CreatePortalCommand(
                code,
                name,
                null,
                "Desc for " + code,
                null,
                "AppstoreOutlined",
                priority,
                audience,
                document,
                allowUserCustomization,
                effectiveFrom,
                effectiveTo,
                showInHomeSwitcher,
                null));
    return service.publishDefinition(created.id());
  }

  static PortalDocument doc(final PortalWidgetInstance... widgets) {
    return new PortalDocument(
        PortalModels.CONTRACT_VERSION, PortalLayoutConfig.defaults(), Arrays.asList(widgets));
  }

  static PortalWidgetInstance widget(final String id, final String type, final boolean locked) {
    return widget(id, type, locked, Map.of(), null, null);
  }

  static PortalWidgetInstance widget(
      final String id,
      final String type,
      final boolean locked,
      final Map<String, Object> config) {
    return widget(id, type, locked, config, null, null);
  }

  static PortalWidgetInstance widget(
      final String id,
      final String type,
      final boolean locked,
      final Map<String, Object> config,
      final PortalWidgetVisibility visibility,
      final Integer refreshSeconds) {
    return new PortalWidgetInstance(
        id,
        type,
        "1",
        "Widget " + id,
        null,
        null,
        null,
        new WidgetLayoutSpec(12, 220, 0),
        WidgetMobileSpec.defaults(0),
        locked,
        config,
        visibility,
        refreshSeconds);
  }

  private void stubRepository() {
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
    when(repository.findDefinition(any(), any()))
        .thenAnswer(
            inv -> {
              String tid = inv.getArgument(0);
              String id = inv.getArgument(1);
              PortalDefinitionEntity entity = definitions.get(id);
              return entity != null
                      && tid.equals(entity.getTenantId())
                      && entity.getDeletedAt() == null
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
    doAnswer(
            inv -> {
              String tid = inv.getArgument(0);
              String id = inv.getArgument(1);
              String userId = inv.getArgument(2);
              Instant now = inv.getArgument(3);
              PortalDefinitionEntity entity = definitions.get(id);
              if (entity != null && tid.equals(entity.getTenantId())) {
                entity.setDeletedAt(now);
                entity.setUpdatedAt(now);
                entity.setUpdatedBy(userId);
                entity.setStatus("ARCHIVED");
              }
              return null;
            })
        .when(repository)
        .softDeleteDefinition(any(), any(), any(), any());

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

    when(repository.findOverlay(any(), any(), any()))
        .thenAnswer(
            inv ->
                Optional.ofNullable(
                    overlays.get(
                        inv.getArgument(0) + "|" + inv.getArgument(1) + "|" + inv.getArgument(2))));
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
                            inv.getArgument(0)
                                + "|"
                                + inv.getArgument(1)
                                + "|"
                                + inv.getArgument(2))
                        != null
                    ? 1
                    : 0);

    when(repository.findUserPreference(any(), any()))
        .thenAnswer(
            inv ->
                Optional.ofNullable(
                    preferences.get(inv.getArgument(0) + "|" + inv.getArgument(1))));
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
    when(repository.findRevisions(any(), any()))
        .thenAnswer(
            inv -> {
              String tid = inv.getArgument(0);
              String pid = inv.getArgument(1);
              return revisions.stream()
                  .filter(r -> tid.equals(r.getTenantId()) && pid.equals(r.getPortalId()))
                  .sorted((a, b) -> Integer.compare(b.getRevisionNumber(), a.getRevisionNumber()))
                  .toList();
            });
    when(repository.findRevision(any(), any(), any()))
        .thenAnswer(
            inv -> {
              String tid = inv.getArgument(0);
              String pid = inv.getArgument(1);
              String rid = inv.getArgument(2);
              return revisions.stream()
                  .filter(
                      r ->
                          tid.equals(r.getTenantId())
                              && pid.equals(r.getPortalId())
                              && rid.equals(r.getId()))
                  .findFirst();
            });
  }

  private void stubManagedResources() {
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
                  currentInstant.get());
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
                    ResourceType.GROUP,
                    null,
                    null,
                    null,
                    "submenu",
                    true,
                    false,
                    currentInstant.get()));
    when(managedResources.activateGeneration(any(), any(), any(Long.class)))
        .thenAnswer(
            inv -> {
              String tenantId = inv.getArgument(0);
              String key = inv.getArgument(1);
              String portalId = key.startsWith("portal:") ? key.substring("portal:".length()) : key;
              String code =
                  "portal.page."
                      + UUID.nameUUIDFromBytes(portalId.getBytes(StandardCharsets.UTF_8))
                          .toString()
                          .replace("-", "");
              return new ManagedTenantResourceView(
                  "res-" + portalId,
                  tenantId,
                  "portal",
                  key,
                  code,
                  "Portal",
                  ResourceType.PAGE,
                  null,
                  "/portal/view/" + portalId,
                  "common/portal/PortalView",
                  "item",
                  true,
                  true,
                  currentInstant.get());
            });
    when(managedResources.applyNavigation(any()))
        .thenAnswer(inv -> ((ManagedNavigationCommand) inv.getArgument(0)).revision());
  }

  private void stubDefaultDirectory() {
    when(directory.findTenant(TENANT_ID))
        .thenReturn(
            Optional.of(new TenantSummary(TENANT_ID, "Nebula Tech", "ORGANIZATION", null, "owner-1")));
    when(directory.findTenant(OTHER_TENANT_ID))
        .thenReturn(
            Optional.of(
                new TenantSummary(OTHER_TENANT_ID, "Orion Corp", "ORGANIZATION", null, "orion-owner")));
    when(directory.listEnabledOrganizations(TENANT_ID))
        .thenReturn(
            List.of(
                new OrganizationNode("org-hq", "HQ", "HQ", null, "COMPANY", null, 1, null, 2),
                new OrganizationNode(
                    "org-sales", "Sales Center", "SALES", "org-hq", "DEPT", null, 2, null, 3),
                new OrganizationNode(
                    "org-sales-east",
                    "East China Sales",
                    "SALES_E",
                    "org-sales",
                    "TEAM",
                    null,
                    3,
                    null,
                    4),
                new OrganizationNode(
                    "org-rd", "R&D Center", "RD", "org-hq", "DEPT", null, 4, null, 3)));
  }

  private static PortalWidgetContributor contentWidgetsFixture() {
    return () ->
        List.of(
            new PortalWidgetDefinition(
                "content.announcements",
                "1",
                WidgetCategory.CONTENT,
                "企业通知公告",
                new LocalizedText(
                    "企业通知公告", "zh-CN", Map.of("zh-CN", "企业通知公告", "en-US", "Announcements")),
                "通知公告组件",
                null,
                "NotificationOutlined",
                new WidgetLayoutSpec(12, 300, 12),
                new WidgetMobileSpec(true, 12, MobileDisplayMode.FULL),
                Map.of(),
                Map.of(),
                List.of("content.announcements.view"),
                null,
                List.of(ClientType.WEB, ClientType.MOBILE),
                List.of("PLATFORM", "TENANT"),
                true,
                true,
                false),
            new PortalWidgetDefinition(
                "content.policies",
                "1",
                WidgetCategory.CONTENT,
                "规章制度速查",
                new LocalizedText(
                    "规章制度速查", "zh-CN", Map.of("zh-CN", "规章制度速查", "en-US", "Policies")),
                "规章制度组件",
                null,
                "BookOutlined",
                new WidgetLayoutSpec(12, 300, 13),
                new WidgetMobileSpec(true, 13, MobileDisplayMode.FULL),
                Map.of(),
                Map.of(),
                List.of("content.policies.view"),
                null,
                List.of(ClientType.WEB, ClientType.MOBILE),
                List.of("PLATFORM", "TENANT"),
                true,
                true,
                false),
            new PortalWidgetDefinition(
                "content.news-feed",
                "1",
                WidgetCategory.CONTENT,
                "企业新闻动态",
                new LocalizedText(
                    "企业新闻动态", "zh-CN", Map.of("zh-CN", "企业新闻动态", "en-US", "Company News")),
                "新闻动态组件",
                null,
                "ReadOutlined",
                new WidgetLayoutSpec(12, 320, 14),
                new WidgetMobileSpec(true, 14, MobileDisplayMode.FULL),
                Map.of(),
                Map.of(),
                List.of("content.news.view"),
                null,
                List.of(ClientType.WEB, ClientType.MOBILE),
                List.of("PLATFORM", "TENANT"),
                true,
                true,
                false));
  }

  private static PortalWidgetContributor defaultCustomPlugin() {
    return () ->
        List.of(
            new PortalWidgetDefinition(
                "custom.erp-kpi",
                "1",
                WidgetCategory.EXTENSION,
                "ERP 定制指标",
                new LocalizedText(
                    "ERP 定制指标", "zh-CN", Map.of("zh-CN", "ERP 定制指标", "en-US", "Custom ERP KPI")),
                "第三方扩展组件",
                null,
                "ApiOutlined",
                new WidgetLayoutSpec(8, 200, 0),
                new WidgetMobileSpec(true, 0, MobileDisplayMode.COMPACT),
                Map.of(),
                Map.of(),
                List.of("erp.kpi.view"),
                "erp/PortalWidgets/Kpi",
                List.of(ClientType.WEB, ClientType.MOBILE),
                List.of("TENANT"),
                true,
                true,
                false));
  }
}
