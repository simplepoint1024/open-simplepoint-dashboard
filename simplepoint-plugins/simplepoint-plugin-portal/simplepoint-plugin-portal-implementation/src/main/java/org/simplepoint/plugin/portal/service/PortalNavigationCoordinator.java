package org.simplepoint.plugin.portal.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels.PortalNavDirectoryView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalNavPlacementItem;
import org.simplepoint.plugin.portal.api.PortalModels.PortalNavPlacementView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalNavigationView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalParentDirectoryOption;
import org.simplepoint.plugin.portal.api.PortalModels.PortalParentDirectoryPage;
import org.simplepoint.plugin.portal.api.PortalModels.SavePortalNavigationCommand;
import org.simplepoint.plugin.portal.api.entity.PortalDefinitionEntity;
import org.simplepoint.plugin.portal.api.entity.PortalNavDirectoryEntity;
import org.simplepoint.plugin.portal.api.entity.PortalNavStateEntity;
import org.simplepoint.plugin.portal.repository.PortalRepository;
import org.simplepoint.plugin.portal.service.PortalActorAccess.ActorScope;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedNavigationCommand;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedNavigationDirectoryPage;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedTenantResourceCommand;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedTenantResourceView;
import org.simplepoint.plugin.rbac.tenant.api.service.ManagedTenantResourceService;
import org.simplepoint.security.entity.ResourceType;

/**
 * Coordinates tenant custom portal navigation trees, portal-to-directory placements, parent
 * directory lookup, and lifecycle synchronization with {@link ManagedTenantResourceService}.
 */
final class PortalNavigationCoordinator {

  private static final int MAX_NAV_DIRECTORIES = 50;
  private static final int MAX_NAV_DEPTH = 4;
  private static final String PORTAL_RUNTIME_HOST_CODE = "portal.runtime.host";
  private static final String PORTAL_NAV_ROOT_KEY = "portal:root";
  private static final String PORTAL_NAV_ROOT_CODE = "portal.nav.root";

  private final PortalRepository repository;
  private final ManagedTenantResourceService managedResources;
  private final Clock clock;

  PortalNavigationCoordinator(
      final PortalRepository repository,
      final ManagedTenantResourceService managedResources,
      final Clock clock) {
    this.repository = repository;
    this.managedResources = managedResources;
    this.clock = clock;
  }

  PortalNavigationView getNavigation(final ActorScope actor) {
    requireTenantScopeForNavigation(actor);
    return buildNavigationView(actor.tenantId());
  }

  PortalNavigationView saveNavigation(
      final ActorScope actor, final SavePortalNavigationCommand command) {
    requireTenantScopeForNavigation(actor);
    if (command == null) {
      throw PortalDocumentSupport.badRequest(
          "PORTAL_NAV_INVALID", "portal.error.navInvalid", "门户目录导航配置不能为空");
    }

    final String tenantId = actor.tenantId();
    final Instant now = clock.instant();
    final String rootName =
        PortalDocumentSupport.validateRequiredName(
            command.rootName() != null ? command.rootName() : "企业门户",
            command.rootNameLocalization());
    final LocalizedText rootNameLoc =
        PortalDocumentSupport.normalizeLocalizedText(command.rootNameLocalization(), rootName, 100);
    String parsedRootIcon = PortalDocumentSupport.trimMax(command.rootIcon(), 64);
    final String rootIcon = parsedRootIcon == null ? "LayoutOutlined" : parsedRootIcon;
    final String tenantParentCode = PortalDocumentSupport.trimToNull(command.tenantParentCode());

    Map<String, PortalNavDirectoryEntity> nextDirsById =
        buildValidatedDirectories(tenantId, command.directories(), now);
    validateDirectoryTree(nextDirsById);

    final List<PortalDefinitionEntity> tenantPortals =
        repository.findDefinitionsByTenantAndScope(tenantId, AuthorizationScopeType.TENANT.name());
    final Map<String, Integer> placementSortByPortal =
        applyPortalPlacements(actor, tenantPortals, nextDirsById, command.placements(), now);

    repository.replaceNavDirectories(tenantId, List.copyOf(nextDirsById.values()));

    PortalNavStateEntity state =
        repository
            .findNavState(tenantId)
            .orElseGet(
                () -> {
                  PortalNavStateEntity created = new PortalNavStateEntity();
                  created.setTenantId(tenantId);
                  created.setNavigationRevision(0L);
                  return created;
                });
    long nextRevision = state.getNavigationRevision() + 1L;
    state.setRootName(rootName);
    state.setRootNameLocalization(rootNameLoc);
    state.setRootIcon(rootIcon);
    state.setTenantParentCode(tenantParentCode);
    state.setNavigationRevision(nextRevision);
    state.setUpdatedAt(now);
    state.setUpdatedBy(actor.userId());

    if (managedResources != null) {
      long applied =
          syncManagedNavigation(
              tenantId,
              nextRevision,
              rootName,
              rootNameLoc,
              rootIcon,
              tenantParentCode,
              nextDirsById,
              tenantPortals,
              placementSortByPortal);
      state.setNavigationRevision(applied);
    }

    repository.saveNavState(state);
    return buildNavigationView(tenantId);
  }

  PortalParentDirectoryPage searchParentDirectories(
      final ActorScope actor, final String keyword, final int offset, final int limit) {
    requireTenantScopeForNavigation(actor);
    if (managedResources == null) {
      return new PortalParentDirectoryPage(List.of(), 0L);
    }
    int safeOffset = Math.max(0, offset);
    int safeLimit = Math.max(1, Math.min(100, limit <= 0 ? 50 : limit));
    ManagedNavigationDirectoryPage page =
        managedResources.navigationDirectories(
            actor.tenantId(),
            PORTAL_NAV_ROOT_KEY,
            PortalDocumentSupport.trimToNull(keyword),
            safeOffset,
            safeLimit);
    return new PortalParentDirectoryPage(
        page.content().stream()
            .map(
                d ->
                    new PortalParentDirectoryOption(
                        d.id(), d.code(), d.name(), d.nameLocalization()))
            .toList(),
        page.totalElements());
  }

  void syncPublishedPortalResource(final String tenantId, final PortalDefinitionEntity entity) {
    if (managedResources == null) {
      return;
    }
    final String managedKey =
        entity.getManagedKey() != null ? entity.getManagedKey() : "portal:" + entity.getId();
    final String resourceCode =
        entity.getResourceCode() != null
            ? entity.getResourceCode()
            : "portal.page." + stableSuffix(entity.getId());
    final String path = "/portal/view/" + entity.getId();
    final long nextGen = entity.getLifecycleGeneration() + 1L;

    PortalNavStateEntity navState = repository.findNavState(tenantId).orElse(null);
    long navRev = navState == null ? 0L : navState.getNavigationRevision();
    String parentManagedKey;
    String navRootKey = null;
    Long navRevision = null;
    if (navRev > 0L) {
      parentManagedKey = resolveNavParentKey(tenantId, entity.getNavDirectoryId());
      navRootKey = PORTAL_NAV_ROOT_KEY;
      navRevision = navRev;
    } else {
      ensureRootDirectoryPrepared(tenantId);
      parentManagedKey = PORTAL_NAV_ROOT_KEY;
    }

    ManagedTenantResourceView preparedPage =
        managedResources.prepare(
            new ManagedTenantResourceCommand(
                tenantId,
                managedKey,
                resourceCode,
                entity.getName(),
                ResourceType.PAGE,
                parentManagedKey,
                null,
                PORTAL_RUNTIME_HOST_CODE,
                path,
                entity.getIcon() == null ? "LayoutOutlined" : entity.getIcon(),
                Math.max(0, 10000 - entity.getPriority()),
                PortalDocumentSupport.trimMax(entity.getDescription(), 255),
                entity.getNameLocalization(),
                navRootKey,
                navRevision));

    preparePortalAction(
        tenantId,
        managedKey + ":view",
        resourceCode + ".view",
        "查看门户",
        managedKey,
        "EyeOutlined",
        0,
        PortalDocumentSupport.zhEn("查看门户", "View Portal"));
    preparePortalAction(
        tenantId,
        managedKey + ":customize",
        resourceCode + ".customize",
        "个性化微调",
        managedKey,
        "SlidersOutlined",
        10,
        PortalDocumentSupport.zhEn("个性化微调", "Customize Portal"));

    ManagedTenantResourceView activated =
        managedResources.activateGeneration(tenantId, managedKey, nextGen);

    entity.setResourceId(activated != null ? activated.id() : preparedPage.id());
    entity.setResourceCode(activated != null ? activated.resourceCode() : resourceCode);
    entity.setManagedKey(managedKey);
    entity.setLifecycleGeneration(nextGen);
  }

  void offlinePortalResource(final String tenantId, final PortalDefinitionEntity entity) {
    if (managedResources == null
        || entity.getManagedKey() == null
        || entity.getLifecycleGeneration() <= 0L) {
      return;
    }
    managedResources.offlineGeneration(
        tenantId, entity.getManagedKey(), entity.getLifecycleGeneration());
  }

  private Map<String, PortalNavDirectoryEntity> buildValidatedDirectories(
      final String tenantId, final List<PortalNavDirectoryView> rawDirs, final Instant now) {
    if (rawDirs.size() > MAX_NAV_DIRECTORIES) {
      throw PortalDocumentSupport.badRequest(
          "PORTAL_NAV_DIR_LIMIT",
          "portal.error.navDirLimit",
          "租户最多可配置 " + MAX_NAV_DIRECTORIES + " 个自定义门户目录");
    }

    Map<String, PortalNavDirectoryEntity> existingById = new LinkedHashMap<>();
    for (PortalNavDirectoryEntity existing : repository.findNavDirectories(tenantId)) {
      existingById.put(existing.getId(), existing);
    }

    Map<String, PortalNavDirectoryEntity> nextDirsById = new LinkedHashMap<>();
    Set<String> seenCodes = new HashSet<>();
    for (int i = 0; i < rawDirs.size(); i++) {
      PortalNavDirectoryView raw = rawDirs.get(i);
      if (raw == null) {
        continue;
      }
      String dirId = PortalDocumentSupport.trimToNull(raw.id());
      if (dirId == null) {
        dirId = UUID.randomUUID().toString();
      } else if (dirId.length() > 64) {
        throw PortalDocumentSupport.badRequest(
            "PORTAL_NAV_INVALID", "portal.error.navInvalid", "目录标识长度无效");
      }
      if (nextDirsById.containsKey(dirId)) {
        throw PortalDocumentSupport.badRequest(
            "PORTAL_NAV_INVALID", "portal.error.navInvalid", "目录标识重复: " + dirId);
      }
      String dirCode =
          PortalDocumentSupport.validateCode(raw.code() != null ? raw.code() : "dir_" + (i + 1));
      if (!seenCodes.add(dirCode.toLowerCase(Locale.ROOT))) {
        throw PortalDocumentSupport.badRequest(
            "PORTAL_NAV_DUPLICATE_CODE", "portal.error.navDuplicateCode", "门户目录编码重复: " + dirCode);
      }
      String dirName =
          PortalDocumentSupport.validateRequiredName(raw.name(), raw.nameLocalization());
      final LocalizedText dirNameLoc =
          PortalDocumentSupport.normalizeLocalizedText(raw.nameLocalization(), dirName, 100);
      final String dirIcon = PortalDocumentSupport.trimMax(raw.icon(), 64);
      final PortalNavDirectoryEntity prev = existingById.get(dirId);

      PortalNavDirectoryEntity entity = new PortalNavDirectoryEntity();
      entity.setId(dirId);
      entity.setTenantId(tenantId);
      entity.setParentId(PortalDocumentSupport.trimToNull(raw.parentId()));
      entity.setCode(dirCode);
      entity.setName(dirName);
      entity.setNameLocalization(dirNameLoc);
      entity.setIcon(dirIcon == null ? "FolderOutlined" : dirIcon);
      entity.setSortOrder(raw.sortOrder());
      entity.setManagedKey(prev != null ? prev.getManagedKey() : "portal:dir:" + dirId);
      entity.setCreatedAt(prev != null ? prev.getCreatedAt() : now);
      entity.setUpdatedAt(now);
      nextDirsById.put(dirId, entity);
    }
    return nextDirsById;
  }

  private static void validateDirectoryTree(
      final Map<String, PortalNavDirectoryEntity> nextDirsById) {
    for (PortalNavDirectoryEntity dir : nextDirsById.values()) {
      String cursor = dir.getParentId();
      Set<String> visited = new HashSet<>();
      visited.add(dir.getId());
      int depth = 1;
      while (cursor != null) {
        if (!nextDirsById.containsKey(cursor)) {
          throw PortalDocumentSupport.badRequest(
              "PORTAL_NAV_INVALID_PARENT", "portal.error.navInvalidParent", "上级门户目录不存在");
        }
        if (!visited.add(cursor)) {
          throw PortalDocumentSupport.badRequest(
              "PORTAL_NAV_CYCLE", "portal.error.navCycle", "门户目录层级不能存在循环引用");
        }
        if (++depth > MAX_NAV_DEPTH) {
          throw PortalDocumentSupport.badRequest(
              "PORTAL_NAV_MAX_DEPTH",
              "portal.error.navMaxDepth",
              "门户目录层级最多支持 " + MAX_NAV_DEPTH + " 层");
        }
        cursor = nextDirsById.get(cursor).getParentId();
      }
    }
  }

  private Map<String, Integer> applyPortalPlacements(
      final ActorScope actor,
      final List<PortalDefinitionEntity> tenantPortals,
      final Map<String, PortalNavDirectoryEntity> nextDirsById,
      final List<PortalNavPlacementItem> placements,
      final Instant now) {
    Map<String, PortalDefinitionEntity> portalById = new LinkedHashMap<>();
    for (PortalDefinitionEntity portal : tenantPortals) {
      portalById.put(portal.getId(), portal);
    }
    Map<String, Integer> placementSortByPortal = new HashMap<>();
    for (PortalNavPlacementItem placement : placements) {
      if (placement == null || PortalDocumentSupport.trimToNull(placement.portalId()) == null) {
        continue;
      }
      PortalDefinitionEntity portal = portalById.get(placement.portalId().trim());
      if (portal == null) {
        continue;
      }
      String targetDirId = PortalDocumentSupport.trimToNull(placement.directoryId());
      if (targetDirId != null && !nextDirsById.containsKey(targetDirId)) {
        throw PortalDocumentSupport.badRequest(
            "PORTAL_NAV_INVALID_PARENT", "portal.error.navInvalidParent", "门户挂载目标目录不存在");
      }
      portal.setNavDirectoryId(targetDirId);
      portal.setUpdatedAt(now);
      portal.setUpdatedBy(actor.userId());
      repository.saveDefinition(portal);
      if (placement.sortOrder() != null) {
        placementSortByPortal.put(portal.getId(), placement.sortOrder());
      }
    }
    // Clear dangling directory references on portals whose directory was removed.
    for (PortalDefinitionEntity portal : tenantPortals) {
      if (portal.getNavDirectoryId() != null
          && !nextDirsById.containsKey(portal.getNavDirectoryId())) {
        portal.setNavDirectoryId(null);
        portal.setUpdatedAt(now);
        portal.setUpdatedBy(actor.userId());
        repository.saveDefinition(portal);
      }
    }
    return placementSortByPortal;
  }

  private long syncManagedNavigation(
      final String tenantId,
      final long nextRevision,
      final String rootName,
      final LocalizedText rootNameLoc,
      final String rootIcon,
      final String tenantParentCode,
      final Map<String, PortalNavDirectoryEntity> nextDirsById,
      final List<PortalDefinitionEntity> tenantPortals,
      final Map<String, Integer> placementSortByPortal) {
    List<ManagedNavigationCommand.Directory> navDirs = new ArrayList<>();
    navDirs.add(
        new ManagedNavigationCommand.Directory(
            PORTAL_NAV_ROOT_KEY,
            PORTAL_NAV_ROOT_CODE,
            null,
            rootName,
            rootNameLoc,
            rootIcon,
            80));
    // Topological order so parents always precede children.
    for (PortalNavDirectoryEntity dir : topologicalOrder(nextDirsById)) {
      String parentKey =
          dir.getParentId() == null
              ? PORTAL_NAV_ROOT_KEY
              : nextDirsById.get(dir.getParentId()).getManagedKey();
      navDirs.add(
          new ManagedNavigationCommand.Directory(
              dir.getManagedKey(),
              "portal.nav.dir." + stableSuffix(dir.getId()),
              parentKey,
              dir.getName(),
              dir.getNameLocalization(),
              dir.getIcon(),
              dir.getSortOrder()));
    }
    List<ManagedNavigationCommand.Page> navPages = new ArrayList<>();
    for (PortalDefinitionEntity portal : tenantPortals) {
      if (portal.getManagedKey() == null) {
        continue;
      }
      String parentKey =
          portal.getNavDirectoryId() == null
              ? PORTAL_NAV_ROOT_KEY
              : nextDirsById.get(portal.getNavDirectoryId()).getManagedKey();
      int sortOrder =
          placementSortByPortal.getOrDefault(
              portal.getId(), Math.max(0, 10000 - portal.getPriority()));
      navPages.add(
          new ManagedNavigationCommand.Page(
              portal.getManagedKey(),
              parentKey,
              portal.getName(),
              portal.getNameLocalization(),
              sortOrder));
    }
    ManagedNavigationCommand navCmd =
        new ManagedNavigationCommand(
            tenantId, PORTAL_NAV_ROOT_KEY, nextRevision, tenantParentCode, navDirs, navPages);
    return managedResources.applyNavigation(navCmd);
  }

  private PortalNavigationView buildNavigationView(final String tenantId) {
    final PortalNavStateEntity state = repository.findNavState(tenantId).orElse(null);
    final List<PortalNavDirectoryView> dirs =
        repository.findNavDirectories(tenantId).stream()
            .map(
                d ->
                    new PortalNavDirectoryView(
                        d.getId(),
                        d.getParentId(),
                        d.getCode(),
                        d.getName(),
                        d.getNameLocalization(),
                        d.getIcon(),
                        d.getSortOrder()))
            .toList();
    final List<PortalNavPlacementView> placements =
        repository.findDefinitionsByTenantAndScope(tenantId, AuthorizationScopeType.TENANT.name())
            .stream()
            .map(
                p ->
                    new PortalNavPlacementView(
                        p.getId(),
                        p.getCode(),
                        p.getName(),
                        p.getNameLocalization(),
                        p.getStatus(),
                        p.getResourceCode(),
                        p.getNavDirectoryId(),
                        Math.max(0, 10000 - p.getPriority()),
                        p.isShowInHomeSwitcher()))
            .toList();
    String rootName = state == null ? "企业门户" : state.getRootName();
    LocalizedText rootNameLoc =
        state != null && state.getRootNameLocalization() != null
            ? state.getRootNameLocalization()
            : PortalDocumentSupport.zhEn("企业门户", "Enterprise Portals");
    String rootIcon =
        state == null || state.getRootIcon() == null ? "LayoutOutlined" : state.getRootIcon();
    return new PortalNavigationView(
        rootName,
        rootNameLoc,
        rootIcon,
        state == null ? null : state.getTenantParentCode(),
        state == null ? 0L : state.getNavigationRevision(),
        dirs,
        placements);
  }

  private void ensureRootDirectoryPrepared(final String tenantId) {
    ManagedTenantResourceView rootDir =
        managedResources.prepare(
            new ManagedTenantResourceCommand(
                tenantId,
                PORTAL_NAV_ROOT_KEY,
                PORTAL_NAV_ROOT_CODE,
                "企业门户",
                ResourceType.GROUP,
                null,
                null,
                null,
                null,
                "LayoutOutlined",
                80,
                null,
                PortalDocumentSupport.zhEn("企业门户", "Enterprise Portals"),
                null,
                null));
    if (!rootDir.enabled()) {
      managedResources.activate(tenantId, PORTAL_NAV_ROOT_KEY);
    }
  }

  private void preparePortalAction(
      final String tenantId,
      final String managedKey,
      final String resourceCode,
      final String name,
      final String parentManagedKey,
      final String icon,
      final int sortOrder,
      final LocalizedText nameLocalization) {
    managedResources.prepare(
        new ManagedTenantResourceCommand(
            tenantId,
            managedKey,
            resourceCode,
            name,
            ResourceType.ACTION,
            parentManagedKey,
            null,
            null,
            null,
            icon,
            sortOrder,
            null,
            nameLocalization,
            null,
            null));
  }

  private String resolveNavParentKey(final String tenantId, final String navDirectoryId) {
    if (navDirectoryId == null) {
      return PORTAL_NAV_ROOT_KEY;
    }
    for (PortalNavDirectoryEntity dir : repository.findNavDirectories(tenantId)) {
      if (navDirectoryId.equals(dir.getId())) {
        return dir.getManagedKey();
      }
    }
    return PORTAL_NAV_ROOT_KEY;
  }

  static List<PortalNavDirectoryEntity> topologicalOrder(
      final Map<String, PortalNavDirectoryEntity> byId) {
    List<PortalNavDirectoryEntity> ordered = new ArrayList<>(byId.size());
    Set<String> placed = new HashSet<>();
    ArrayDeque<PortalNavDirectoryEntity> queue = new ArrayDeque<>(byId.values());
    int guard = byId.size() * byId.size() + 10;
    while (!queue.isEmpty() && guard-- > 0) {
      PortalNavDirectoryEntity next = queue.removeFirst();
      if (next.getParentId() == null || placed.contains(next.getParentId())) {
        ordered.add(next);
        placed.add(next.getId());
      } else {
        queue.addLast(next);
      }
    }
    return ordered;
  }

  static String stableSuffix(final String id) {
    return UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8))
        .toString()
        .replace("-", "");
  }

  static void requireTenantScopeForNavigation(final ActorScope actor) {
    if (actor.scopeType() != AuthorizationScopeType.TENANT) {
      throw new PortalException(
          403,
          "PORTAL_TENANT_REQUIRED",
          "portal.error.tenantRequired",
          "自定义门户目录与菜单配置仅支持在组织租户工作空间中管理");
    }
  }
}
